package com.openstation.launcher.radio

import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.net.wifi.WifiManager
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.audio.DefaultAudioTrackBufferSizeProvider
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.source.LoadEventInfo
import androidx.media3.exoplayer.source.MediaLoadData
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.extractor.DefaultExtractorsFactory
import com.openstation.launcher.music.YandexMusicPlayer
import com.openstation.launcher.music.YmAccount
import com.openstation.launcher.music.YmPlayerSnapshot
import com.openstation.launcher.music.YmTrack
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

@OptIn(UnstableApi::class)
class RadioPlayer(
    private val context: Context,
    private val onTransportAction: (String) -> Unit
) {
    companion object {
        private const val TAG = "RadioPlayer"
        private const val USER_AGENT = "OpenStationMax/1.6"
        private const val TRANSIENT_RESUME_WINDOW_MS = 120_000L
    }

    data class Station(
        val id: String,
        val name: String,
        val genre: String,
        val url: String,
        val codec: String = "STREAM",
        val bitrate: Int = 0,
        val favorite: Boolean = false
    )

    private val audioManager = context.getSystemService(AudioManager::class.java)
    private val wifiLock: WifiManager.WifiLock? = try {
        val wm = context.applicationContext.getSystemService(WifiManager::class.java)
        @Suppress("DEPRECATION")
        wm?.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "OpenStation:Radio")?.apply {
            setReferenceCounted(false)
        }
    } catch (_: Throwable) {
        null
    }
    private val mainHandler = Handler(Looper.getMainLooper())
    private val exoThread = HandlerThread("RadioExoPlayer").apply { start() }
    private val exoHandler = Handler(exoThread.looper)
    private val worker = Executors.newSingleThreadExecutor()
    private val netPool = Executors.newCachedThreadPool()

    private val lock = Any()
    // Accessed strictly on exoThread:
    private var exoPlayer: ExoPlayer? = null
    private var exoPlayerGen: Long = 0L
    // Shadow state guarded by `lock`:
    private var hasExoPlayer = false
    private var mediaSession: MediaSession? = null
    private var focusRequest: AudioFocusRequest? = null

    private var currentStation: Station? = null
    private var liveArtist = ""
    private var liveTitle = ""
    private var activeProxyToken = ""
    private var lastError = ""
    private var isPlaying = false
    private var isPaused = false
    private var isBuffering = false
    private var assistantDucked = false
    private var focusDucked = false
    private var pausedByTransientFocus = false
    private var transientLossAtMs = 0L
    private var userStoppedOrPaused = true
    private var streamStartedElapsed = 0L

    private val playGen = AtomicLong(0L)
    private val snapshotSeq = AtomicLong(1L)
    private val retryCount = AtomicInteger(0)
    @Volatile
    private var lastDaemonPushMs = 0L
    @Volatile
    private var released = false
    @Volatile
    private var yieldedToExternal = true
    @Volatile
    private var fastPlaying = false
    @Volatile
    var onActivationRequested: (() -> Unit)? = null

    fun isPlayingNow(): Boolean = fastPlaying && !released && !yieldedToExternal

    private fun acquireWifiLock() {
        try {
            wifiLock?.let { if (!it.isHeld) it.acquire() }
        } catch (_: Throwable) {}
    }

    private fun releaseWifiLock() {
        try {
            wifiLock?.let { if (it.isHeld) it.release() }
        } catch (_: Throwable) {}
    }

    private fun updateLiveMetadata(token: String, artist: String, title: String) {
        var changed = false
        synchronized(lock) {
            if (!released && !yieldedToExternal && token == activeProxyToken && currentStation != null) {
                val stName = currentStation?.name ?: ""
                liveArtist = artist.ifBlank { stName }
                liveTitle = title
                changed = true
            }
        }
        if (changed) {
            emitSnapshot(forceDaemon = true)
        }
    }

    private val proxy = RadioStreamProxy { token, artist, title ->
        updateLiveMetadata(token, artist, title)
    }

    private val ticker = object : Runnable {
        override fun run() {
            if (released || yieldedToExternal) return
            val playingNow = synchronized(lock) { isPlaying && !isPaused }
            if (playingNow) {
                emitSnapshot(forceDaemon = false)
                mainHandler.postDelayed(this, 3000L)
            }
        }
    }

    private val focusListener = AudioManager.OnAudioFocusChangeListener { change ->
        when (change) {
            AudioManager.AUDIOFOCUS_LOSS -> {
                synchronized(lock) {
                    focusDucked = false
                    pausedByTransientFocus = false
                }
                val shouldPause = synchronized(lock) { isPlaying || isBuffering }
                if (shouldPause) pause()
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> {
                val wasPlaying = synchronized(lock) { isPlaying && !isPaused }
                if (wasPlaying) {
                    synchronized(lock) {
                        pausedByTransientFocus = true
                        transientLossAtMs = SystemClock.elapsedRealtime()
                    }
                    pause()
                }
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {
                synchronized(lock) {
                    focusDucked = true
                    applyVolumeLocked()
                }
            }
            AudioManager.AUDIOFOCUS_GAIN -> {
                val resumeAfter = synchronized(lock) {
                    focusDucked = false
                    val r = pausedByTransientFocus &&
                        SystemClock.elapsedRealtime() - transientLossAtMs <= TRANSIENT_RESUME_WINDOW_MS
                    pausedByTransientFocus = false
                    applyVolumeLocked()
                    r
                }
                if (resumeAfter) resume()
            }
        }
    }

    init {
        setupMediaSession()
    }

    private fun setupMediaSession() {
        try {
            val ms = MediaSession(context, "OpenStationRadio")
            ms.setCallback(object : MediaSession.Callback() {
                override fun onPlay() { resume() }
                override fun onPause() { pause() }
                override fun onStop() { stop() }
                override fun onSkipToNext() { onTransportAction("NEXT") }
                override fun onSkipToPrevious() { onTransportAction("PREV") }
                override fun onFastForward() { onTransportAction("NEXT") }
                override fun onRewind() { onTransportAction("PREV") }
            }, mainHandler)
            @Suppress("DEPRECATION")
            ms.setFlags(
                MediaSession.FLAG_HANDLES_MEDIA_BUTTONS or
                    MediaSession.FLAG_HANDLES_TRANSPORT_CONTROLS
            )
            mediaSession = ms
        } catch (t: Throwable) {
            Log.w(TAG, "MediaSession init failed: ${t.message}")
        }
    }

    private fun submitWorker(task: () -> Unit) {
        if (released) return
        try {
            worker.submit { task() }
        } catch (_: RejectedExecutionException) {}
    }

    private fun submitNet(task: () -> Unit) {
        if (released) return
        try {
            netPool.submit { task() }
        } catch (_: RejectedExecutionException) {}
    }

    fun isActiveOwner(): Boolean = synchronized(lock) {
        !yieldedToExternal && (isPlaying || isPaused || isBuffering)
    }

    fun currentStationId(): String = synchronized(lock) {
        if (yieldedToExternal) "" else (currentStation?.id ?: "")
    }

    fun setDuck(ducked: Boolean) {
        synchronized(lock) {
            if (assistantDucked == ducked) return
            assistantDucked = ducked
            applyVolumeLocked()
        }
    }

    private fun currentGainLocked(): Float =
        (if (assistantDucked) 0.16f else 1.0f) * (if (focusDucked) 0.25f else 1.0f)

    private fun applyVolumeLocked() {
        if (!hasExoPlayer) return
        val g = currentGainLocked()
        val gen = playGen.get()
        exoHandler.post {
            if (exoPlayerGen == gen) {
                try { exoPlayer?.volume = g } catch (_: Throwable) {}
            }
        }
    }

    private fun requestFocusLocked(): Boolean {
        return try {
            val attrs = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                .build()
            val req = focusRequest ?: AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                .setAudioAttributes(attrs)
                .setAcceptsDelayedFocusGain(true)
                .setWillPauseWhenDucked(false)
                .setOnAudioFocusChangeListener(focusListener)
                .build().also { focusRequest = it }
            audioManager.requestAudioFocus(req) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        } catch (_: Throwable) {
            true
        }
    }

    private fun abandonFocusLocked() {
        try {
            focusRequest?.let { audioManager.abandonAudioFocusRequest(it) }
        } catch (_: Throwable) {}
    }

    fun playStation(station: Station) {
        retryCount.set(0)
        startStationInternal(station)
    }

    private fun startStationInternal(station: Station) {
        yieldedToExternal = false
        onActivationRequested?.invoke()
        val gen = playGen.incrementAndGet()
        stopTicker()
        submitWorker {
            if (released || playGen.get() != gen) return@submitWorker
            synchronized(lock) {
                releaseMediaPlayerLocked()
                proxy.invalidateStreams()
                currentStation = station
                activeProxyToken = ""
                liveArtist = station.name
                liveTitle = "Подключение к эфиру..."
                isBuffering = true
                isPlaying = false
                isPaused = false
                fastPlaying = false
                pausedByTransientFocus = false
                userStoppedOrPaused = false
                lastError = ""
                updateMediaSessionLocked()
            }
            emitSnapshot(forceDaemon = true)

            submitNet {
                if (released || playGen.get() != gen) return@submitNet
                try {
                    val prepared = proxy.prepareStream(station.url, station.name)
                    if (released || playGen.get() != gen) return@submitNet

                    val initialGain: Float
                    synchronized(lock) {
                        if (released || playGen.get() != gen || yieldedToExternal) return@submitNet
                        activeProxyToken = prepared.token
                        requestFocusLocked()
                        acquireWifiLock()
                        hasExoPlayer = true
                        initialGain = currentGainLocked()
                    }

                    exoHandler.post {
                        startExoPlayerOnExoThread(
                            gen = gen,
                            station = station,
                            prepared = prepared,
                            initialGain = initialGain
                        )
                    }
                } catch (t: Throwable) {
                    Log.w(TAG, "Radio prepare failed (${station.name}): ${t.message}")
                    if (playGen.get() == gen) {
                        handleUnexpectedDrop(station, gen, t.message ?: "Не удалось подключиться к радио")
                    }
                }
            }
        }
    }

    private fun startExoPlayerOnExoThread(
        gen: Long,
        station: Station,
        prepared: RadioStreamProxy.PreparedTarget,
        initialGain: Float
    ) {
        if (playGen.get() != gen || released || yieldedToExternal) return
        releaseExoPlayerOnExoThread()

        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                15_000, // minBufferMs
                50_000, // maxBufferMs
                1_500,  // bufferForPlaybackMs
                3_000   // bufferForPlaybackAfterRebufferMs
            )
            .setBackBuffer(0, false)
            .build()

        val bufferSizeProvider = DefaultAudioTrackBufferSizeProvider.Builder()
            .setMinPcmBufferDurationUs(750_000)
            .setMaxPcmBufferDurationUs(1_500_000)
            .build()

        val renderersFactory = object : DefaultRenderersFactory(context) {
            override fun buildAudioSink(
                context: Context,
                enableFloatOutput: Boolean,
                enableAudioTrackPlaybackParams: Boolean
            ): AudioSink {
                return DefaultAudioSink.Builder(context)
                    .setEnableFloatOutput(enableFloatOutput)
                    .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
                    .setAudioTrackBufferSizeProvider(bufferSizeProvider)
                    .build()
            }
        }

        val player = ExoPlayer.Builder(context, renderersFactory)
            .setLooper(exoThread.looper)
            .setLoadControl(loadControl)
            .build()

        exoPlayer = player
        exoPlayerGen = gen

        val exoAttrs = androidx.media3.common.AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .build()
        player.setAudioAttributes(exoAttrs, /* handleAudioFocus = */ false)
        player.setWakeMode(C.WAKE_MODE_NETWORK)
        player.volume = initialGain

        var readyReported = false

        player.addAnalyticsListener(object : AnalyticsListener {
            override fun onAudioUnderrun(
                eventTime: AnalyticsListener.EventTime,
                bufferSize: Int,
                bufferSizeMs: Long,
                elapsedSinceLastFeedMs: Long
            ) {
                if (exoPlayer !== player) return
                // Media3 reports elapsedRealtime (~device uptime) before the very first write.
                if (elapsedSinceLastFeedMs > 60_000L) return
                Log.w(
                    TAG,
                    "Audio underrun: buf=${bufferSize}B (${bufferSizeMs}ms), " +
                        "elapsedSinceLastFeed=${elapsedSinceLastFeedMs}ms, station=${station.id}"
                )
            }

            override fun onAudioDecoderInitialized(
                eventTime: AnalyticsListener.EventTime,
                decoderName: String,
                initializedTimestampMs: Long,
                initializationDurationMs: Long
            ) {
                if (exoPlayer !== player) return
                Log.i(
                    TAG,
                    "Decoder initialized: $decoderName (${initializationDurationMs}ms) " +
                        "codec=${station.codec} station=${station.id} hls=${prepared.isHls} aac=${prepared.isAac}"
                )
            }

            override fun onLoadError(
                eventTime: AnalyticsListener.EventTime,
                loadEventInfo: LoadEventInfo,
                mediaLoadData: MediaLoadData,
                error: IOException,
                wasCanceled: Boolean
            ) {
                if (!wasCanceled && exoPlayer === player) {
                    Log.w(TAG, "Upstream load error for ${station.id}: ${error.message}")
                }
            }
        })

        player.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playGen.get() != gen || released || yieldedToExternal || exoPlayer !== player) return
                when (playbackState) {
                    Player.STATE_BUFFERING -> {
                        if (readyReported) {
                            Log.w(TAG, "Rebuffering radio stream for ${station.id}")
                            synchronized(lock) {
                                if (playGen.get() != gen || exoPlayer !== player) return
                                isBuffering = true
                                updateMediaSessionLocked()
                            }
                            emitSnapshot(forceDaemon = false)
                        }
                    }
                    Player.STATE_READY -> {
                        val firstReady = !readyReported
                        readyReported = true
                        if (firstReady) {
                            retryCount.set(0)
                            synchronized(lock) {
                                if (playGen.get() != gen || released || yieldedToExternal || exoPlayer !== player) return
                                markStreamPreparedLocked(station)
                            }
                            startTicker()
                            emitSnapshot(forceDaemon = true)
                        } else {
                            synchronized(lock) {
                                if (playGen.get() != gen || released || yieldedToExternal || exoPlayer !== player) return
                                isBuffering = false
                                val active = player.playWhenReady && !isPaused
                                isPlaying = active
                                fastPlaying = active
                                updateMediaSessionLocked()
                            }
                            emitSnapshot(forceDaemon = false)
                        }
                    }
                    Player.STATE_ENDED -> {
                        handleUnexpectedDrop(station, gen, "Поток прервался")
                    }
                    Player.STATE_IDLE -> Unit
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                Log.w(
                    TAG,
                    "ExoPlayer radio error (${error.errorCodeName}) url=${station.url}: ${error.message}",
                    error
                )
                if (playGen.get() != gen || released || yieldedToExternal || exoPlayer !== player) return
                handleUnexpectedDrop(station, gen, "Ошибка потока (${error.errorCodeName})")
            }
        })

        val httpFactory = DefaultHttpDataSource.Factory()
            .setUserAgent(USER_AGENT)
            .setConnectTimeoutMs(8_000)
            .setReadTimeoutMs(12_000)
            .setAllowCrossProtocolRedirects(true)
        val loadErrorPolicy = DefaultLoadErrorHandlingPolicy(/* minimumLoadableRetryCount = */ 4)

        val mediaSource = if (prepared.isHls) {
            HlsMediaSource.Factory(httpFactory)
                .setAllowChunklessPreparation(true)
                .setLoadErrorHandlingPolicy(loadErrorPolicy)
                .createMediaSource(MediaItem.fromUri(prepared.playableUrl))
        } else {
            val extractorsFactory = DefaultExtractorsFactory()
            ProgressiveMediaSource.Factory(httpFactory, extractorsFactory)
                .setLoadErrorHandlingPolicy(loadErrorPolicy)
                .createMediaSource(MediaItem.fromUri(prepared.playableUrl))
        }

        player.setMediaSource(mediaSource)
        player.playWhenReady = true
        player.prepare()
    }

    private fun markStreamPreparedLocked(station: Station) {
        isBuffering = false
        isPlaying = true
        isPaused = false
        fastPlaying = true
        lastError = ""
        streamStartedElapsed = SystemClock.elapsedRealtime()
        if (liveTitle == "Подключение к эфиру..." || liveTitle == "Переподключение...") {
            liveArtist = station.name
            liveTitle = if (station.genre.isNotBlank()) "Прямой эфир · ${station.genre}" else "Прямой эфир"
        }
        updateMediaSessionLocked()
    }

    private fun handleUnexpectedDrop(station: Station, gen: Long, fallbackError: String) {
        val stopRetry = synchronized(lock) {
            userStoppedOrPaused || released || yieldedToExternal || playGen.get() != gen
        }
        if (stopRetry) return
        val attempt = retryCount.incrementAndGet()
        if (attempt <= 2) {
            val delayMs = attempt * 1500L
            Log.i(TAG, "Reconnecting radio ${station.name} (attempt $attempt) in ${delayMs}ms")
            synchronized(lock) {
                if (playGen.get() != gen) return
                releaseMediaPlayerLocked()
                releaseWifiLock()
                isPlaying = false
                fastPlaying = false
                isBuffering = true
                liveTitle = "Переподключение..."
                updateMediaSessionLocked()
            }
            emitSnapshot(forceDaemon = true)
            mainHandler.postDelayed({
                if (!released && !userStoppedOrPaused && !yieldedToExternal && playGen.get() == gen) {
                    startStationInternal(station)
                }
            }, delayMs)
            return
        }
        synchronized(lock) {
            if (playGen.get() != gen) return
            releaseMediaPlayerLocked()
            abandonFocusLocked()
            releaseWifiLock()
            proxy.invalidateStreams()
            isBuffering = false
            isPlaying = false
            isPaused = false
            fastPlaying = false
            lastError = fallbackError
            liveTitle = station.name
            updateMediaSessionLocked()
        }
        stopTicker()
        emitSnapshot(forceDaemon = true)
    }

    fun pause() {
        val hadStation = synchronized(lock) { currentStation != null && !yieldedToExternal }
        if (!hadStation) return
        playGen.incrementAndGet()
        stopTicker()
        submitWorker {
            synchronized(lock) {
                userStoppedOrPaused = true
                releaseMediaPlayerLocked()
                abandonFocusLocked()
                releaseWifiLock()
                proxy.invalidateStreams()
                isPlaying = false
                isBuffering = false
                isPaused = currentStation != null
                fastPlaying = false
                pausedByTransientFocus = false
                if (liveTitle == "Подключение к эфиру..." || liveTitle == "Переподключение...") {
                    liveTitle = "На паузе"
                }
                updateMediaSessionLocked()
            }
            emitSnapshot(forceDaemon = true)
        }
    }

    fun resume() {
        val st = synchronized(lock) { currentStation } ?: return
        playStation(st)
    }

    fun togglePlayPause() {
        val playing = synchronized(lock) { (isPlaying || isBuffering) && !isPaused }
        if (playing) pause() else resume()
    }

    fun stop() {
        playGen.incrementAndGet()
        stopTicker()
        submitWorker {
            synchronized(lock) {
                userStoppedOrPaused = true
                releaseMediaPlayerLocked()
                abandonFocusLocked()
                releaseWifiLock()
                proxy.invalidateStreams()
                isPlaying = false
                isPaused = false
                isBuffering = false
                fastPlaying = false
                pausedByTransientFocus = false
                activeProxyToken = ""
                liveTitle = ""
                liveArtist = ""
                lastError = ""
                updateMediaSessionLocked()
            }
            if (!yieldedToExternal) emitSnapshot(forceDaemon = true)
        }
    }

    fun stopSilently() {
        yieldedToExternal = true
        playGen.incrementAndGet()
        stopTicker()
        synchronized(lock) {
            userStoppedOrPaused = true
            releaseMediaPlayerLocked()
            abandonFocusLocked()
            releaseWifiLock()
            proxy.invalidateStreams()
            isPlaying = false
            isPaused = false
            isBuffering = false
            fastPlaying = false
            pausedByTransientFocus = false
            activeProxyToken = ""
            mediaSession?.isActive = false
            updateMediaSessionLocked()
        }
    }

    fun updateFavoriteState(stationId: String, favorite: Boolean) {
        var changed = false
        synchronized(lock) {
            val st = currentStation
            if (st != null && st.id == stationId && st.favorite != favorite) {
                currentStation = st.copy(favorite = favorite)
                changed = !yieldedToExternal
            }
        }
        if (changed) emitSnapshot(forceDaemon = true)
    }

    fun getSnapshot(): YmPlayerSnapshot = synchronized(lock) {
        val st = currentStation
        val codecStr = if (st != null) {
            if (st.bitrate > 0) "${st.codec} ${st.bitrate}" else st.codec
        } else ""
        val tr = if (st != null) {
            YmTrack(
                id = "radio:${st.id}",
                realId = st.id,
                title = liveTitle.ifBlank { if (st.genre.isNotBlank()) "Прямой эфир · ${st.genre}" else "Прямой эфир" },
                artists = liveArtist.ifBlank { st.name },
                album = st.genre,
                albumId = "",
                coverUri = "",
                durationMs = 0L,
                liked = st.favorite
            )
        } else null

        val posMs = if (isPlaying && !isPaused && streamStartedElapsed > 0L) {
            (SystemClock.elapsedRealtime() - streamStartedElapsed).coerceAtLeast(0L)
        } else 0L

        YmPlayerSnapshot(
            playing = isPlaying && !isPaused,
            paused = isPaused,
            buffering = isBuffering,
            ducked = assistantDucked || focusDucked,
            sourceType = "radio",
            sourceLabel = st?.name ?: "Интернет-радио",
            waveMood = st?.genre ?: "",
            quality = st?.codec ?: "STREAM",
            codecLabel = codecStr,
            currentTrack = tr,
            positionMs = posMs,
            durationMs = 0L,
            account = YmAccount(loggedIn = true, login = "radio", fullName = "Радио"),
            lastError = lastError,
            seq = snapshotSeq.get()
        )
    }

    private fun emitSnapshot(forceDaemon: Boolean) {
        if (released || yieldedToExternal) return
        snapshotSeq.incrementAndGet()
        val snap = getSnapshot()
        val jsonStr = snap.toJson().toString()
        try {
            context.sendBroadcast(intentPackageBroadcast(jsonStr))
        } catch (_: Throwable) {}
        val now = SystemClock.elapsedRealtime()
        if (forceDaemon || (now - lastDaemonPushMs) >= 3000L) {
            lastDaemonPushMs = now
            submitNet { postJsonToDaemon("http://127.0.0.1:8080/api/music/state", jsonStr) }
        }
    }

    private fun intentPackageBroadcast(jsonStr: String) =
        Intent(YandexMusicPlayer.ACTION_MUSIC_STATE).apply {
            setPackage(context.packageName)
            putExtra(YandexMusicPlayer.EXTRA_SNAPSHOT_JSON, jsonStr)
        }

    private fun updateMediaSessionLocked() {
        val ms = mediaSession ?: return
        try {
            val stCode = when {
                yieldedToExternal -> PlaybackState.STATE_STOPPED
                isBuffering -> PlaybackState.STATE_BUFFERING
                isPlaying && !isPaused -> PlaybackState.STATE_PLAYING
                isPaused -> PlaybackState.STATE_PAUSED
                else -> PlaybackState.STATE_STOPPED
            }
            val pb = PlaybackState.Builder()
                .setActions(
                    PlaybackState.ACTION_PLAY or
                        PlaybackState.ACTION_PAUSE or
                        PlaybackState.ACTION_PLAY_PAUSE or
                        PlaybackState.ACTION_SKIP_TO_NEXT or
                        PlaybackState.ACTION_SKIP_TO_PREVIOUS or
                        PlaybackState.ACTION_STOP
                )
                .setState(stCode, 0L, if (stCode == PlaybackState.STATE_PLAYING) 1.0f else 0f)
                .build()
            ms.setPlaybackState(pb)
            ms.isActive = (!yieldedToExternal && stCode != PlaybackState.STATE_STOPPED)
            val st = currentStation
            if (st != null && !yieldedToExternal) {
                ms.setMetadata(
                    MediaMetadata.Builder()
                        .putString(MediaMetadata.METADATA_KEY_TITLE, liveTitle.ifBlank { st.name })
                        .putString(MediaMetadata.METADATA_KEY_ARTIST, liveArtist.ifBlank { st.name })
                        .putString(MediaMetadata.METADATA_KEY_ALBUM, st.genre)
                        .build()
                )
            }
        } catch (_: Throwable) {}
    }

    private fun startTicker() {
        mainHandler.removeCallbacks(ticker)
        if (!released && !yieldedToExternal) mainHandler.postDelayed(ticker, 3000L)
    }

    private fun stopTicker() {
        mainHandler.removeCallbacks(ticker)
    }

    private fun releaseExoPlayerOnExoThread() {
        val p = exoPlayer
        exoPlayer = null
        exoPlayerGen = 0L
        if (p != null) {
            try { p.stop() } catch (_: Throwable) {}
            try { p.release() } catch (_: Throwable) {}
        }
    }

    private fun releaseMediaPlayerLocked() {
        hasExoPlayer = false
        try {
            exoHandler.post { releaseExoPlayerOnExoThread() }
        } catch (_: Throwable) {}
    }

    private fun postJsonToDaemon(urlStr: String, body: String) {
        try {
            val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                connectTimeout = 500
                readTimeout = 600
                setRequestProperty("Content-Type", "application/json")
            }
            conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            conn.responseCode
            conn.disconnect()
        } catch (_: Throwable) {}
    }

    fun release() {
        released = true
        fastPlaying = false
        playGen.incrementAndGet()
        stopTicker()
        synchronized(lock) {
            hasExoPlayer = false
            abandonFocusLocked()
            releaseWifiLock()
            try { mediaSession?.isActive = false } catch (_: Throwable) {}
            try { mediaSession?.release() } catch (_: Throwable) {}
            mediaSession = null
        }
        val latch = CountDownLatch(1)
        val posted = try {
            exoHandler.post {
                releaseExoPlayerOnExoThread()
                latch.countDown()
            }
        } catch (_: Throwable) {
            false
        }
        if (posted) {
            try { latch.await(600, TimeUnit.MILLISECONDS) } catch (_: InterruptedException) {}
        }
        try { exoThread.quitSafely() } catch (_: Throwable) {}
        proxy.stop()
        worker.shutdownNow()
        netPool.shutdownNow()
    }
}
