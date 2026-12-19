package com.openstation.launcher.music

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.net.Uri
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
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.audio.DefaultAudioTrackBufferSizeProvider
import androidx.media3.exoplayer.source.LoadEventInfo
import androidx.media3.exoplayer.source.MediaLoadData
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.mp3.Mp3Extractor
import com.openstation.launcher.YandexMusicActivity
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

@OptIn(UnstableApi::class)
class YandexMusicPlayer(private val context: Context) {

    companion object {
        private const val TRANSIENT_RESUME_WINDOW_MS = 3 * 60_000L
        private const val TAG = "YmExoPlayer"
        const val ACTION_MUSIC_STATE = "com.openstation.launcher.MUSIC_STATE"
        const val EXTRA_SNAPSHOT_JSON = "snapshot_json"

        internal fun shuffleQueuePreservingAnchor(
            tracks: List<YmTrack>,
            anchorIndex: Int
        ): Pair<List<YmTrack>, Int> {
            if (tracks.size <= 1) return tracks.toList() to (if (tracks.isEmpty()) -1 else 0)
            if (anchorIndex in tracks.indices) {
                val anchor = tracks[anchorIndex]
                val rest = ArrayList<YmTrack>(tracks.size - 1)
                for (i in tracks.indices) if (i != anchorIndex) rest.add(tracks[i])
                rest.shuffle()
                val out = ArrayList<YmTrack>(tracks.size)
                out.add(anchor)
                out.addAll(rest)
                return out to 0
            }
            val copy = tracks.toMutableList()
            copy.shuffle()
            return copy to 0
        }

        internal fun newWaveTracks(queue: List<YmTrack>, index: Int, batch: List<YmTrack>): List<YmTrack> {
            val seen = queue.subList(index.coerceIn(0, queue.size), queue.size).mapTo(HashSet()) { it.id }
            return batch.filter { seen.add(it.id) }
        }

        internal fun restoreQueuePreservingTrack(
            unshuffled: List<YmTrack>,
            currentQueue: List<YmTrack>,
            currentTrackId: String?
        ): Pair<List<YmTrack>, Int> {
            val likedMap = HashMap<String, Boolean>(currentQueue.size)
            for (t in currentQueue) likedMap[t.id] = t.liked
            val out = ArrayList<YmTrack>(unshuffled.size)
            for (t in unshuffled) {
                val l = likedMap[t.id]
                out.add(if (l != null && l != t.liked) t.copy(liked = l) else t)
            }
            val idx = if (!currentTrackId.isNullOrEmpty()) out.indexOfFirst { it.id == currentTrackId } else -1
            return out to idx
        }
    }

    val api = YandexMusicApi(context)
    private val audioManager = context.getSystemService(AudioManager::class.java)
    private val wifiLock: WifiManager.WifiLock? = try {
        val wm = context.applicationContext.getSystemService(WifiManager::class.java)
        @Suppress("DEPRECATION")
        wm?.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "OpenStation:YandexMusic")?.apply {
            setReferenceCounted(false)
        }
    } catch (_: Throwable) { null }
    private val mainHandler = Handler(Looper.getMainLooper())
    private val exoThread = HandlerThread("YmExoPlayer").apply { start() }
    private val exoHandler = Handler(exoThread.looper)
    private val worker = Executors.newSingleThreadExecutor()
    private val netPool = Executors.newCachedThreadPool()

    private val lock = Any()
    // Accessed strictly on exoThread:
    private var exoPlayer: ExoPlayer? = null
    private var exoPlayerToken: Long = 0L
    // Shadow state guarded by `lock` for non-blocking cross-thread snapshots:
    private var hasExoPlayer = false
    private var exoAnchorPosMs = 0L
    private var exoAnchorElapsedMs = 0L
    private var exoAnchorPlaying = false
    private var exoKnownDurationMs = 0L
    private var mediaSession: MediaSession? = null
    private var focusRequest: AudioFocusRequest? = null

    private var isPlaying = false
    private var isPaused = false
    private var isBuffering = false
    private var assistantDucked = false
    private var focusDucked = false
    private var pausedByTransientFocus = false
    // When the transient loss began: a resume is only automatic right after a short interruption
    // (a notification, a dialog); hours later it would look like music starting by itself.
    private var transientLossAtMs = 0L

    private var sourceType = "idle"
    private var sourceLabel = "Яндекс Музыка"
    private var waveMood = "any"
    private var waveSeeds: List<String> = listOf("user:onyourwave")
    private var rotorSessionId = ""
    private var radioStartedSent = false
    private var refillSession: String? = null
    private var consecutivePlaybackErrors = 0
    private val pendingFeedbacks = ArrayList<JSONObject>()

    private val queue = ArrayList<YmTrack>()
    private val unshuffledQueue = ArrayList<YmTrack>()
    private var shuffleEnabled = false
    private var currentIndex = -1
    private var currentTrack: YmTrack? = null
    private var currentTrackStartElapsed = 0L
    private var currentCodecLabel = ""
    private var currentAccount = api.getCachedAccount()
    private var lastError = ""
    private var lastReportedDurMs = 0L

    private val playTokenGen = AtomicLong(0L)
    private val snapshotSeq = AtomicLong(1L)
    private var lastDaemonPushMs = 0L
    private var lastTickerTrackId = ""
    private var savedPausedPosMs = 0L
    private var savedPausedTrackId = ""
    @Volatile private var released = false
    @Volatile
    private var yieldedToExternal = false
    @Volatile
    private var fastPlaying = false
    @Volatile
    var onActivationRequested: (() -> Unit)? = null
    @Volatile
    var onFeedbackToast: ((title: String, subtitle: String, accentHex: String) -> Unit)? = null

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

    private fun notifyFeedback(title: String, subtitle: String, accentHex: String = "#38BDF8") {
        val cb = onFeedbackToast
        if (cb != null) {
            cb(title, subtitle, accentHex)
        } else {
            mainHandler.post {
                val msg = if (subtitle.isNotBlank()) "$title: $subtitle" else title
                android.widget.Toast.makeText(context, msg, android.widget.Toast.LENGTH_SHORT).show()
            }
        }
    }

    private val progressTicker = object : Runnable {
        override fun run() {
            if (released) return
            val playingNow = synchronized(lock) { isPlaying && !isPaused }
            if (playingNow) {
                emitSnapshot(forceDaemon = false)
                mainHandler.postDelayed(this, 1000L)
            }
        }
    }

    private val exoAnchorSyncRunnable = object : Runnable {
        override fun run() {
            if (released) return
            val p = exoPlayer ?: return
            val tok = exoPlayerToken
            val pos = p.currentPosition.coerceAtLeast(0L)
            val dur = p.duration.takeIf { it != C.TIME_UNSET && it > 0L } ?: 0L
            val playing = p.isPlaying
            val now = SystemClock.elapsedRealtime()
            synchronized(lock) {
                if (playTokenGen.get() == tok && hasExoPlayer) {
                    exoAnchorPosMs = pos
                    exoAnchorElapsedMs = now
                    exoAnchorPlaying = playing
                    if (dur > 0L) {
                        exoKnownDurationMs = dur
                        lastReportedDurMs = dur
                    }
                }
            }
            if (playing && !released) {
                exoHandler.postDelayed(this, 500L)
            }
        }
    }

    private fun currentPositionLocked(): Long {
        if (isPaused && currentTrack?.id == savedPausedTrackId && !exoAnchorPlaying) {
            return savedPausedPosMs.coerceAtLeast(0L)
        }
        if (isBuffering && !isPlaying) {
            return if (currentTrack?.id == savedPausedTrackId) savedPausedPosMs.coerceAtLeast(0L) else 0L
        }
        if (!hasExoPlayer && !isPaused) return 0L
        val raw = if (exoAnchorPlaying) {
            exoAnchorPosMs + (SystemClock.elapsedRealtime() - exoAnchorElapsedMs).coerceAtLeast(0L)
        } else {
            exoAnchorPosMs
        }
        val maxDur = exoKnownDurationMs.takeIf { it > 0L } ?: (currentTrack?.durationMs ?: 0L)
        return if (maxDur > 0L) raw.coerceIn(0L, maxDur) else raw.coerceAtLeast(0L)
    }

    private fun currentDurationLocked(): Long {
        val d = exoKnownDurationMs
        return if (d > 0L) d else (currentTrack?.durationMs ?: lastReportedDurMs)
    }

    private val pauseReleaseRunnable = Runnable {
        if (released) return@Runnable
        submitWorker {
            val releasedIdle = synchronized(lock) {
                if (hasExoPlayer && isPaused && !isPlaying && !isBuffering) {
                    val curPos = currentPositionLocked()
                    savedPausedPosMs = curPos
                    savedPausedTrackId = currentTrack?.id ?: ""
                    exoAnchorPlaying = false
                    exoAnchorPosMs = curPos
                    fastPlaying = false
                    releaseMediaPlayerLocked()
                    abandonFocusLocked()
                    releaseWifiLock()
                    updateMediaSessionLocked()
                    true
                } else {
                    false
                }
            }
            if (releasedIdle) {
                Log.i(TAG, "Released idle paused ExoPlayer to cool audio HAL (savedPos=${savedPausedPosMs}ms)")
                emitSnapshot(forceDaemon = true)
            }
        }
    }

    private fun schedulePauseRelease() {
        mainHandler.removeCallbacks(pauseReleaseRunnable)
        if (!released) {
            mainHandler.postDelayed(pauseReleaseRunnable, 25_000L)
        }
    }

    private fun cancelPauseRelease() {
        mainHandler.removeCallbacks(pauseReleaseRunnable)
    }

    private fun submitWorker(task: () -> Unit) {
        if (released) return
        try {
            worker.submit(Runnable { task() })
        } catch (_: RejectedExecutionException) {
        }
    }

    private fun submitNet(task: () -> Unit) {
        if (released) return
        try {
            netPool.submit(Runnable { task() })
        } catch (_: RejectedExecutionException) {
        }
    }

    init {
        setupMediaSession()
        submitNet {
            if (api.hasToken()) {
                try {
                    val acct = api.refreshAccount()
                    synchronized(lock) { currentAccount = acct }
                } catch (t: Throwable) {
                    Log.w(TAG, "Initial account refresh failed: ${t.message}")
                }
            }
            emitSnapshot(forceDaemon = true)
        }
    }

    fun release() {
        released = true
        fastPlaying = false
        playTokenGen.incrementAndGet()
        mainHandler.removeCallbacks(progressTicker)
        mainHandler.removeCallbacks(pauseReleaseRunnable)
        synchronized(lock) {
            savedPausedPosMs = 0L
            savedPausedTrackId = ""
            hasExoPlayer = false
            exoAnchorPlaying = false
            exoAnchorPosMs = 0L
            exoKnownDurationMs = 0L
            abandonFocusLocked()
            releaseWifiLock()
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
        try {
            mediaSession?.isActive = false
            mediaSession?.release()
        } catch (_: Throwable) {}
        worker.shutdownNow()
        netPool.shutdownNow()
    }

    fun getSnapshot(): YmPlayerSnapshot {
        synchronized(lock) {
            val pos = currentPositionLocked()
            val dur = currentDurationLocked()
            if (dur > 0L) lastReportedDurMs = dur

            val startIdx = currentIndex.coerceIn(0, queue.size)
            val preview = queue.subList(startIdx, minOf(queue.size, startIdx + 15)).toList()
            return YmPlayerSnapshot(
                playing = isPlaying && !isPaused,
                paused = isPaused,
                buffering = isBuffering,
                ducked = assistantDucked,
                sourceType = sourceType,
                sourceLabel = sourceLabel,
                waveMood = waveMood,
                quality = api.getPreferredQuality(),
                codecLabel = currentCodecLabel,
                currentTrack = currentTrack,
                positionMs = pos.coerceAtLeast(0L),
                durationMs = dur.coerceAtLeast(0L),
                queueSize = queue.size,
                currentIndex = currentIndex,
                shuffle = shuffleEnabled,
                queuePreview = preview,
                account = currentAccount,
                lastError = lastError,
                seq = snapshotSeq.get()
            )
        }
    }

    private fun setupMediaSession() {
        try {
            val ms = MediaSession(context, "OpenStationMusic")
            ms.setCallback(object : MediaSession.Callback() {
                override fun onPlay() { play() }
                override fun onPause() { pause() }
                override fun onSkipToNext() { next() }
                override fun onSkipToPrevious() { prev() }
                override fun onFastForward() { next() }
                override fun onRewind() { prev() }
                override fun onStop() { stop() }
                override fun onSeekTo(pos: Long) { seekTo(pos) }
            }, mainHandler)
            ms.setFlags(
                MediaSession.FLAG_HANDLES_MEDIA_BUTTONS or
                    MediaSession.FLAG_HANDLES_TRANSPORT_CONTROLS
            )
            mediaSession = ms
        } catch (t: Throwable) {
            Log.w(TAG, "MediaSession init failed: ${t.message}")
        }
    }

    private fun updateMediaSessionLocked(coverBmp: Bitmap? = null) {
        val ms = mediaSession ?: return
        try {
            val st = when {
                isBuffering -> PlaybackState.STATE_BUFFERING
                isPlaying && !isPaused -> PlaybackState.STATE_PLAYING
                isPaused -> PlaybackState.STATE_PAUSED
                else -> PlaybackState.STATE_STOPPED
            }
            val pos = currentPositionLocked()
            val pb = PlaybackState.Builder()
                .setActions(
                    PlaybackState.ACTION_PLAY or
                        PlaybackState.ACTION_PAUSE or
                        PlaybackState.ACTION_PLAY_PAUSE or
                        PlaybackState.ACTION_SKIP_TO_NEXT or
                        PlaybackState.ACTION_SKIP_TO_PREVIOUS or
                        PlaybackState.ACTION_FAST_FORWARD or
                        PlaybackState.ACTION_REWIND or
                        PlaybackState.ACTION_STOP or
                        PlaybackState.ACTION_SEEK_TO
                )
                .setState(st, pos, if (st == PlaybackState.STATE_PLAYING) 1.0f else 0f)
                .build()
            ms.setPlaybackState(pb)
            ms.isActive = (st != PlaybackState.STATE_STOPPED)

            val tr = currentTrack
            if (tr != null) {
                val mb = MediaMetadata.Builder()
                    .putString(MediaMetadata.METADATA_KEY_TITLE, tr.title)
                    .putString(MediaMetadata.METADATA_KEY_ARTIST, tr.artists)
                    .putString(MediaMetadata.METADATA_KEY_ALBUM, tr.album)
                    .putLong(MediaMetadata.METADATA_KEY_DURATION, tr.durationMs)
                if (coverBmp != null) {
                    mb.putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, coverBmp)
                }
                ms.setMetadata(mb.build())
            }
        } catch (_: Throwable) {}
    }

    private val focusListener = AudioManager.OnAudioFocusChangeListener { change ->
        when (change) {
            AudioManager.AUDIOFOCUS_LOSS -> {
                synchronized(lock) {
                    focusDucked = false
                    pausedByTransientFocus = false
                }
                pause()
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> {
                val shouldResume = synchronized(lock) { isPlaying && !isPaused }
                if (shouldResume) {
                    synchronized(lock) {
                        pausedByTransientFocus = true
                        transientLossAtMs = SystemClock.elapsedRealtime()
                    }
                    pauseInternal()
                }
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {
                synchronized(lock) {
                    focusDucked = true
                    applyPlayerVolumeLocked()
                }
            }
            AudioManager.AUDIOFOCUS_GAIN -> {
                val resume = synchronized(lock) {
                    focusDucked = false
                    val r = pausedByTransientFocus &&
                        SystemClock.elapsedRealtime() - transientLossAtMs <= TRANSIENT_RESUME_WINDOW_MS
                    pausedByTransientFocus = false
                    applyPlayerVolumeLocked()
                    r
                }
                if (resume) play()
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

    private fun currentGainLocked(): Float =
        (if (assistantDucked) 0.16f else 1.0f) * (if (focusDucked) 0.25f else 1.0f)

    private fun applyPlayerVolumeLocked() {
        if (!hasExoPlayer) return
        val g = currentGainLocked()
        val tok = playTokenGen.get()
        exoHandler.post {
            if (exoPlayerToken == tok) {
                try { exoPlayer?.volume = g } catch (_: Throwable) {}
            }
        }
    }

    fun setDuck(ducked: Boolean) {
        synchronized(lock) {
            if (assistantDucked == ducked) return
            assistantDucked = ducked
            applyPlayerVolumeLocked()
        }
    }

    fun playMyWave(moodKey: String = "any", extraSeed: String = "", openUiOnAuthNeeded: Boolean = true) {
        activatePlayer()
        submitWorker {
            val mood = YmWaveMood.fromKey(moodKey)
            val seeds = ArrayList<String>()
            seeds.add("user:onyourwave")
            mood.seed?.let { seeds.add(it) }
            if (extraSeed.isNotBlank() && !seeds.contains(extraSeed)) seeds.add(extraSeed)

            val recentPlayed = synchronized(lock) {
                lastError = ""
                sourceType = "my_wave"
                waveMood = mood.key
                waveSeeds = seeds
                sourceLabel = if (mood == YmWaveMood.ANY) "Моя волна" else "Моя волна · ${mood.label}"
                isBuffering = true
                queue.take(maxOf(0, currentIndex + 1)).takeLast(12).map { it.rotorTrackKey }
            }
            emitSnapshot(forceDaemon = true)

            try {
                if (!api.hasToken()) {
                    throw YandexMusicApi.AuthException(401, "Требуется вход в аккаунт Яндекс")
                }
                if (!api.getCachedAccount().loggedIn) {
                    val acct = api.refreshAccount()
                    synchronized(lock) { currentAccount = acct }
                }
                val batch = api.startMyWave(seeds, recentPlayed)
                if (batch.promoBan) {
                    throw Exception("Моя волна временно ограничена для аккаунта (теневой бан). Попробуйте поиск или Мне нравится.")
                }
                if (batch.tracks.isEmpty()) {
                    throw Exception("Моя волна вернула пустую очередь")
                }
                synchronized(lock) {
                    rotorSessionId = batch.sessionId
                    radioStartedSent = false
                    pendingFeedbacks.clear()
                    setFiniteQueueLocked(batch.tracks, 0)
                    lastError = ""
                }
                // Send radioStarted feedback async
                val startFb = api.buildFeedbackPayload("radioStarted", null, null)
                submitNet { api.sendFeedback(batch.sessionId, startFb) }
                synchronized(lock) { radioStartedSent = true }

                startTrackAtLocked(0)
            } catch (ae: YandexMusicApi.AuthException) {
                handleAuthFailure(ae.message ?: "Нужна авторизация в Яндекс Музыке", openUiOnAuthNeeded)
            } catch (t: Throwable) {
                Log.w(TAG, "playMyWave error: ${t.message}")
                synchronized(lock) {
                    isBuffering = false
                    isPlaying = false
                    lastError = t.message ?: "Не удалось запустить Мою волну"
                }
                emitSnapshot(forceDaemon = true)
            }
        }
    }

    fun playQuery(
        query: String,
        openUiOnAuthNeeded: Boolean = true,
        trackTitle: String = "",
        artist: String = ""
    ) {
        val q = YandexMusicSearchPolicy.buildStructuredQuery(query, trackTitle, artist)
        if (q.isEmpty()) {
            playMyWave("any", "", openUiOnAuthNeeded)
            return
        }
        if (YandexMusicSearchPolicy.isLikedTracksQuery(q, trackTitle, artist)) {
            playLikedTracks(openUiOnAuthNeeded)
            return
        }
        activatePlayer()
        submitWorker {
            synchronized(lock) {
                lastError = ""
                isBuffering = true
                sourceType = "search"
                sourceLabel = "Поиск: $q"
                rotorSessionId = ""
            }
            emitSnapshot(forceDaemon = true)
            try {
                val tracks = api.searchTracks(q, limit = 25, trackTitle = trackTitle, artist = artist)
                if (tracks.isEmpty()) {
                    throw Exception("По запросу «$q» ничего не найдено")
                }
                val startIdx = synchronized(lock) {
                    lastError = ""
                    setFiniteQueueLocked(tracks, 0)
                }
                startTrackAtLocked(startIdx)
            } catch (ae: YandexMusicApi.AuthException) {
                handleAuthFailure(ae.message ?: "Нужна авторизация в Яндекс Музыке", openUiOnAuthNeeded)
            } catch (t: Throwable) {
                Log.w(TAG, "playQuery($q) error: ${t.message}")
                synchronized(lock) {
                    isBuffering = false
                    isPlaying = false
                    lastError = t.message ?: "Ошибка поиска"
                }
                emitSnapshot(forceDaemon = true)
            }
        }
    }

    fun playQueueIndex(index: Int) {
        activatePlayer()
        submitWorker {
            val valid = synchronized(lock) { index in queue.indices }
            if (valid) startTrackAtLocked(index)
        }
    }

    fun playLocalLibrary(query: String) {
        val generation = playTokenGen.get()
        submitWorker {
            val root = android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_MUSIC)
            val tracks = try { LocalMusic.find(root, query) } catch (_: Exception) { emptyList() }
            if (released || generation != playTokenGen.get()) return@submitWorker
            if (tracks.isEmpty()) {
                synchronized(lock) { lastError = "В папке Music нет подходящих файлов или нет доступа к ним" }
                emitSnapshot(forceDaemon = true)
                mainHandler.post { android.widget.Toast.makeText(context, "В папке Music ничего не найдено", android.widget.Toast.LENGTH_SHORT).show() }
                return@submitWorker
            }
            activatePlayer()
            val index = synchronized(lock) {
                lastError = ""
                rotorSessionId = ""
                sourceType = "local"
                sourceLabel = "Музыка на станции"
                setFiniteQueueLocked(tracks, 0)
            }
            startTrackAtLocked(index)
        }
    }

    fun playTrackList(tracks: List<YmTrack>, startIndex: Int, srcType: String, srcLabel: String) {
        if (tracks.isEmpty()) return
        activatePlayer()
        submitWorker {
            val idx = startIndex.coerceIn(0, tracks.size - 1)
            val startIdx = synchronized(lock) {
                lastError = ""
                sourceType = srcType
                sourceLabel = srcLabel
                rotorSessionId = if (srcType == "my_wave") rotorSessionId else ""
                setFiniteQueueLocked(tracks, idx)
            }
            startTrackAtLocked(startIdx)
        }
    }

    fun playLikedTracks(openUiOnAuthNeeded: Boolean = true) {
        activatePlayer()
        submitWorker {
            synchronized(lock) {
                lastError = ""
                isBuffering = true
                sourceType = "likes"
                sourceLabel = "Мне нравится"
                rotorSessionId = ""
            }
            emitSnapshot(forceDaemon = true)
            try {
                if (!api.hasToken()) throw YandexMusicApi.AuthException(401, "Требуется вход в Яндекс Музыку")
                var acct = api.getCachedAccount()
                if (!acct.loggedIn) {
                    acct = api.refreshAccount()
                    synchronized(lock) { currentAccount = acct }
                }
                val tracks = api.getLikedCollection(acct.uid).tracks
                if (tracks.isEmpty()) throw Exception("Список «Мне нравится» пуст")
                val startIdx = synchronized(lock) {
                    lastError = ""
                    setFiniteQueueLocked(tracks, 0)
                }
                startTrackAtLocked(startIdx)
            } catch (ae: YandexMusicApi.AuthException) {
                handleAuthFailure(ae.message ?: "Нужна авторизация в Яндекс Музыке", openUiOnAuthNeeded)
            } catch (t: Throwable) {
                synchronized(lock) {
                    isBuffering = false
                    lastError = t.message ?: "Не удалось загрузить Мне нравится"
                }
                emitSnapshot(forceDaemon = true)
            }
        }
    }

    fun playChartTracks() {
        activatePlayer()
        submitWorker {
            synchronized(lock) {
                lastError = ""
                isBuffering = true
                sourceType = "chart"
                sourceLabel = "Топ Чарт"
                rotorSessionId = ""
            }
            emitSnapshot(forceDaemon = true)
            try {
                val (title, tracks) = api.getChartTracks()
                if (tracks.isEmpty()) throw Exception("Чарт пуст")
                val startIdx = synchronized(lock) {
                    sourceLabel = title
                    lastError = ""
                    setFiniteQueueLocked(tracks, 0)
                }
                startTrackAtLocked(startIdx)
            } catch (t: Throwable) {
                synchronized(lock) {
                    isBuffering = false
                    lastError = t.message ?: "Не удалось загрузить Чарт"
                }
                emitSnapshot(forceDaemon = true)
            }
        }
    }

    fun setOAuthToken(rawToken: String, autoResumeMyWave: Boolean = false) {
        submitWorker {
            val tok = YandexMusicApi.normalizeOAuthToken(rawToken)
            if (tok.isEmpty()) {
                synchronized(lock) { lastError = "Пустой OAuth токен" }
                emitSnapshot(forceDaemon = true)
                return@submitWorker
            }
            api.saveToken(tok)
            try {
                val acct = api.refreshAccount()
                synchronized(lock) {
                    currentAccount = acct
                    lastError = ""
                }
                emitSnapshot(forceDaemon = true)
                if (autoResumeMyWave) {
                    playMyWave(waveMood, "", openUiOnAuthNeeded = false)
                }
            } catch (t: Throwable) {
                synchronized(lock) {
                    currentAccount = YmAccount(loggedIn = false)
                    lastError = t.message ?: "Токен не принят Яндексом"
                }
                emitSnapshot(forceDaemon = true)
            }
        }
    }

    fun logout() {
        submitWorker {
            stopInternalLocked()
            api.clearAuth()
            synchronized(lock) {
                currentAccount = YmAccount(loggedIn = false)
                unshuffledQueue.clear()
                queue.clear()
                currentTrack = null
                currentIndex = -1
                rotorSessionId = ""
                lastError = ""
            }
            emitSnapshot(forceDaemon = true)
        }
    }

    private fun activatePlayer() {
        yieldedToExternal = false
        onActivationRequested?.invoke()
    }

    fun yieldToOtherPlayer() {
        yieldedToExternal = true
        fastPlaying = false
        cancelPauseRelease()
        playTokenGen.incrementAndGet()
        stopProgressTicker()
        submitWorker {
            synchronized(lock) {
                releaseMediaPlayerLocked()
                abandonFocusLocked()
                releaseWifiLock()
                isPlaying = false
                isPaused = false
                isBuffering = false
                fastPlaying = false
                savedPausedPosMs = 0L
                savedPausedTrackId = ""
                mediaSession?.isActive = false
                updateMediaSessionLocked()
            }
        }
    }

    fun play() {
        activatePlayer()
        cancelPauseRelease()
        submitWorker {
            var resumeIdx = -1
            var resumePosMs = 0L
            val action = synchronized(lock) {
                if (isBuffering) {
                    0
                } else if (hasExoPlayer && isPaused) {
                    requestFocusLocked()
                    acquireWifiLock()
                    val tok = playTokenGen.get()
                    val gain = currentGainLocked()
                    isPlaying = true
                    isPaused = false
                    fastPlaying = true
                    exoAnchorElapsedMs = SystemClock.elapsedRealtime()
                    exoAnchorPlaying = true
                    savedPausedPosMs = 0L
                    savedPausedTrackId = ""
                    updateMediaSessionLocked()
                    exoHandler.post {
                        if (exoPlayerToken == tok && !released) {
                            exoPlayer?.let { p ->
                                p.volume = gain
                                p.play()
                            }
                        }
                    }
                    1
                } else if (currentTrack != null && currentIndex in queue.indices && !hasExoPlayer) {
                    resumeIdx = currentIndex
                    resumePosMs = if (isPaused && currentTrack?.id == savedPausedTrackId && savedPausedPosMs > 0L) {
                        savedPausedPosMs
                    } else {
                        0L
                    }
                    2
                } else if (queue.isEmpty()) {
                    3
                } else {
                    0
                }
            }
            when (action) {
                1 -> {
                    startProgressTicker()
                    emitSnapshot(forceDaemon = true)
                }
                2 -> startTrackAtLocked(resumeIdx, resumeSeekMs = resumePosMs)
                3 -> playMyWave("any", "", openUiOnAuthNeeded = true)
            }
        }
    }

    fun pause() {
        // An explicit pause (voice, remote, panel) wins over a pending auto-resume.
        synchronized(lock) { pausedByTransientFocus = false }
        pauseInternal()
    }

    private fun pauseInternal() {
        submitWorker {
            val changed = synchronized(lock) {
                if (isBuffering && !isPlaying && currentTrack != null) {
                    // Pause must also cancel a pending URL lookup or prepare().
                    playTokenGen.incrementAndGet()
                    releaseMediaPlayerLocked()
                    abandonFocusLocked()
                    releaseWifiLock()
                    isBuffering = false
                    isPaused = true
                    fastPlaying = false
                    updateMediaSessionLocked()
                    true
                } else if (hasExoPlayer && isPlaying && !isPaused) {
                    val tok = playTokenGen.get()
                    val curPos = currentPositionLocked()
                    savedPausedPosMs = curPos
                    savedPausedTrackId = currentTrack?.id ?: ""
                    exoAnchorPlaying = false
                    exoAnchorPosMs = curPos
                    isPlaying = false
                    isPaused = true
                    fastPlaying = false
                    releaseWifiLock()
                    updateMediaSessionLocked()
                    exoHandler.post {
                        if (exoPlayerToken == tok) {
                            exoPlayer?.let { p ->
                                p.pause()
                                val exactPos = p.currentPosition.coerceAtLeast(0L)
                                synchronized(lock) {
                                    if (playTokenGen.get() == tok && isPaused && currentTrack?.id == savedPausedTrackId) {
                                        savedPausedPosMs = exactPos
                                        exoAnchorPosMs = exactPos
                                    }
                                }
                            }
                        }
                    }
                    true
                } else {
                    false
                }
            }
            if (changed) {
                stopProgressTicker()
                schedulePauseRelease()
                emitSnapshot(forceDaemon = true)
            }
        }
    }

    fun togglePlayPause() {
        val activePlaying = synchronized(lock) { (isPlaying || isBuffering) && !isPaused }
        if (activePlaying) pause() else play()
    }

    fun stop() {
        synchronized(lock) { pausedByTransientFocus = false }
        cancelPauseRelease()
        submitWorker {
            stopInternalLocked()
            emitSnapshot(forceDaemon = true)
        }
    }

    private fun stopInternalLocked() {
        cancelPauseRelease()
        playTokenGen.incrementAndGet()
        stopProgressTicker()
        synchronized(lock) {
            releaseMediaPlayerLocked()
            abandonFocusLocked()
            releaseWifiLock()
            isPlaying = false
            isPaused = false
            isBuffering = false
            fastPlaying = false
            savedPausedPosMs = 0L
            savedPausedTrackId = ""
            lastReportedDurMs = 0L
            updateMediaSessionLocked()
        }
    }

    fun next() = advanceQueue()

    private fun advanceQueue(expectedGeneration: Long? = null, skipped: Boolean = true) {
        submitWorker {
            if (released || yieldedToExternal ||
                (expectedGeneration != null && playTokenGen.get() != expectedGeneration)) return@submitWorker
            cancelPauseRelease()
            val prevTrack: YmTrack?
            val sid: String
            val playedSec: Double
            val nextIdx: Int
            synchronized(lock) {
                prevTrack = currentTrack
                sid = rotorSessionId
                playedSec = ((SystemClock.elapsedRealtime() - currentTrackStartElapsed).coerceAtLeast(0L)) / 1000.0
                if (queue.isEmpty()) {
                    nextIdx = -1
                } else if (currentIndex + 1 < queue.size) {
                    nextIdx = currentIndex + 1
                } else {
                    nextIdx = -1
                }
            }
            if (skipped && prevTrack != null && sid.isNotEmpty()) {
                enqueueRotorFeedback(sid, "skip", prevTrack, playedSec = playedSec)
            }
            if (nextIdx >= 0) {
                startTrackAtLocked(nextIdx)
            } else if (synchronized(lock) { sourceType == "my_wave" }) {
                // Force refill or restart wave
                playMyWave(synchronized(lock) { waveMood }, "", openUiOnAuthNeeded = true)
            } else if (synchronized(lock) { queue.isNotEmpty() }) {
                startTrackAtLocked(0)
            }
        }
    }

    fun prev() {
        cancelPauseRelease()
        submitWorker {
            val curPos = synchronized(lock) { currentPositionLocked() }
            if (curPos > 4500L) {
                seekTo(0L)
                return@submitWorker
            }
            val prevIdx = synchronized(lock) {
                if (currentIndex > 0) currentIndex - 1 else -1
            }
            if (prevIdx >= 0) {
                startTrackAtLocked(prevIdx)
            } else {
                seekTo(0L)
            }
        }
    }

    fun seekTo(posMs: Long) = seek(posMs, relative = false)

    fun seekBy(deltaMs: Long) = seek(deltaMs, relative = true)

    fun toggleShuffle() {
        submitWorker {
            synchronized(lock) {
                setShuffleLocked(!shuffleEnabled)
            }
            emitSnapshot(forceDaemon = true)
        }
    }

    fun setShuffle(enabled: Boolean) {
        submitWorker {
            synchronized(lock) {
                setShuffleLocked(enabled)
            }
            emitSnapshot(forceDaemon = true)
        }
    }

    private fun setFiniteQueueLocked(tracks: List<YmTrack>, startIndex: Int): Int {
        consecutivePlaybackErrors = 0
        unshuffledQueue.clear()
        queue.clear()
        if (shuffleEnabled) unshuffledQueue.addAll(tracks)
        if (shuffleEnabled && tracks.size > 1) {
            val (shuffled, idx) = shuffleQueuePreservingAnchor(tracks, startIndex.coerceIn(0, tracks.size - 1))
            queue.addAll(shuffled)
            currentIndex = idx
            return idx
        }
        queue.addAll(tracks)
        currentIndex = startIndex.coerceIn(0, queue.size - 1)
        return currentIndex
    }

    private fun setShuffleLocked(enabled: Boolean) {
        if (shuffleEnabled == enabled) return
        shuffleEnabled = enabled
        if (enabled) {
            unshuffledQueue.clear()
            unshuffledQueue.addAll(queue)
        }
        if (queue.size > 1) {
            if (enabled) {
                val (shuffled, idx) = shuffleQueuePreservingAnchor(queue, currentIndex)
                queue.clear()
                queue.addAll(shuffled)
                if (currentIndex in shuffled.indices) currentIndex = idx
            } else if (unshuffledQueue.isNotEmpty()) {
                val (restored, idx) = restoreQueuePreservingTrack(unshuffledQueue, queue, currentTrack?.id)
                queue.clear()
                queue.addAll(restored)
                unshuffledQueue.clear()
                if (idx >= 0) currentIndex = idx
            }
        } else if (!enabled) {
            unshuffledQueue.clear()
        }
    }

    private fun seek(posMs: Long, relative: Boolean) {
        submitWorker {
            var updated = false
            synchronized(lock) {
                if (hasExoPlayer && !isBuffering) {
                    val tok = playTokenGen.get()
                    val dur = currentDurationLocked()
                    val requested = if (relative) currentPositionLocked() + posMs else posMs
                    val tgt = if (dur > 0L) requested.coerceIn(0L, dur) else requested.coerceAtLeast(0L)
                    exoAnchorPosMs = tgt
                    exoAnchorElapsedMs = SystemClock.elapsedRealtime()
                    if (isPaused) {
                        savedPausedPosMs = tgt
                        savedPausedTrackId = currentTrack?.id ?: ""
                    }
                    updateMediaSessionLocked()
                    exoHandler.post {
                        if (exoPlayerToken == tok) {
                            exoPlayer?.seekTo(tgt)
                        }
                    }
                    updated = true
                } else if (isPaused && currentTrack != null) {
                    val dur = lastReportedDurMs.coerceAtLeast(currentTrack?.durationMs ?: 0L)
                    val requested = if (relative) savedPausedPosMs + posMs else posMs
                    savedPausedPosMs = if (dur > 0L) requested.coerceIn(0L, dur) else requested.coerceAtLeast(0L)
                    savedPausedTrackId = currentTrack?.id ?: ""
                    exoAnchorPosMs = savedPausedPosMs
                    updateMediaSessionLocked()
                    updated = true
                }
            }
            if (updated) {
                emitSnapshot(forceDaemon = true)
            }
        }
    }

    fun toggleLikeCurrent() {
        submitWorker {
            val tr: YmTrack?
            val sid: String
            var uid: String
            synchronized(lock) {
                tr = currentTrack
                sid = rotorSessionId
                uid = currentAccount.uid
            }
            if (tr == null) {
                notifyFeedback("НЕТ АКТИВНОГО ТРЕКА", "Сначала включите музыку или Мою волну", "#94A3B8")
                return@submitWorker
            }
            if (tr.localPath != null) {
                notifyFeedback("ЛОКАЛЬНЫЙ ТРЕК", "Лайк доступен только для Яндекс Музыки", "#94A3B8")
                return@submitWorker
            }
            if (!api.hasToken()) {
                notifyFeedback("НУЖЕН ВХОД", "Авторизуйтесь в Яндекс Музыке", "#F59E0B")
                handleAuthFailure("Войдите в аккаунт для оценки треков", openUiOnAuthNeeded = true)
                return@submitWorker
            }
            if (uid.isBlank()) {
                try {
                    val acct = api.refreshAccount()
                    synchronized(lock) { currentAccount = acct }
                    uid = acct.uid
                } catch (t: Throwable) {
                    Log.w(TAG, "refreshAccount before like failed: ${t.message}")
                }
            }
            if (uid.isBlank()) {
                notifyFeedback("ОШИБКА АККАУНТА", "Не удалось определить профиль Яндекса", "#F87171")
                return@submitWorker
            }
            val newLiked = !tr.liked
            val ok = try {
                api.setTrackLiked(uid, tr.id, newLiked)
            } catch (t: Throwable) {
                Log.w(TAG, "setTrackLiked(${tr.id}, $newLiked) error: ${t.message}")
                false
            }
            if (ok) {
                val updated = tr.copy(liked = newLiked)
                synchronized(lock) {
                    currentTrack = updated
                    for (i in queue.indices) {
                        if (queue[i].id == updated.id) queue[i] = queue[i].copy(liked = newLiked)
                    }
                }
                if (sid.isNotEmpty()) {
                    enqueueRotorFeedback(sid, if (newLiked) "like" else "unlike", updated)
                }
                pushTickerToDaemon(if (newLiked) "ЛАЙК: ${updated.artists} - ${updated.title}" else "ЛАЙК СНЯТ")
                emitSnapshot(forceDaemon = true)
                notifyFeedback(
                    title = if (newLiked) "МНЕ НРАВИТСЯ" else "ЛАЙК СНЯТ",
                    subtitle = "${updated.artists} — ${updated.title}",
                    accentHex = if (newLiked) "#F43F5E" else "#94A3B8"
                )
            } else {
                notifyFeedback(
                    title = "ОШИБКА ОЦЕНКИ",
                    subtitle = "Не удалось ${if (newLiked) "добавить в «Мне нравится»" else "убрать лайк"}",
                    accentHex = "#F87171"
                )
            }
        }
    }

    fun dislikeCurrent() {
        submitWorker {
            val tr: YmTrack?
            val sid: String
            var uid: String
            val playedSec: Double
            synchronized(lock) {
                tr = currentTrack
                sid = rotorSessionId
                uid = currentAccount.uid
                playedSec = ((SystemClock.elapsedRealtime() - currentTrackStartElapsed).coerceAtLeast(0L)) / 1000.0
            }
            if (tr == null) {
                notifyFeedback("НЕТ АКТИВНОГО ТРЕКА", "Сначала включите музыку или Мою волну", "#94A3B8")
                return@submitWorker
            }
            if (tr.localPath != null) {
                notifyFeedback("ЛОКАЛЬНЫЙ ТРЕК", "Дизлайк доступен только для Яндекс Музыки", "#94A3B8")
                return@submitWorker
            }
            if (!api.hasToken()) {
                notifyFeedback("НУЖЕН ВХОД", "Авторизуйтесь в Яндекс Музыке", "#F59E0B")
                handleAuthFailure("Войдите в аккаунт для настройки волны", openUiOnAuthNeeded = true)
                return@submitWorker
            }
            if (uid.isBlank()) {
                try {
                    val acct = api.refreshAccount()
                    synchronized(lock) { currentAccount = acct }
                    uid = acct.uid
                } catch (t: Throwable) {
                    Log.w(TAG, "refreshAccount before dislike failed: ${t.message}")
                }
            }
            val ok = if (uid.isNotBlank()) {
                try {
                    api.dislikeTrack(uid, tr.id)
                } catch (t: Throwable) {
                    Log.w(TAG, "dislikeTrack(${tr.id}) error: ${t.message}")
                    false
                }
            } else {
                false
            }
            if (sid.isNotEmpty()) {
                enqueueRotorFeedback(sid, "dislike", tr, playedSec = playedSec)
            }
            pushTickerToDaemon("ДИЗЛАЙК: ${tr.artists} - ${tr.title}")
            notifyFeedback(
                title = "НЕ НРАВИТСЯ",
                subtitle = if (ok) "${tr.artists} — ${tr.title}" else "${tr.title} · пропущено",
                accentHex = if (ok) "#F59E0B" else "#F87171"
            )
            val shouldStopSingleFinite = synchronized(lock) {
                for (i in queue.indices) {
                    if (queue[i].id == tr.id && queue[i].liked) {
                        queue[i] = queue[i].copy(liked = false)
                    }
                }
                sourceType != "my_wave" && queue.size <= 1
            }
            if (shouldStopSingleFinite) {
                stopInternalLocked()
                emitSnapshot(forceDaemon = true)
            } else {
                advanceQueue(playTokenGen.get(), skipped = false)
            }
        }
    }

    private fun startTrackAtLocked(
        index: Int,
        forceNormalQuality: Boolean = false,
        resumeSeekMs: Long = 0L
    ) {
        if (released || yieldedToExternal) return
        cancelPauseRelease()
        val tok = playTokenGen.incrementAndGet()
        val track: YmTrack
        val sid: String
        val needMore: Boolean
        val queueTailIds: List<String>

        synchronized(lock) {
            if (index !in queue.indices) {
                isPlaying = false
                isPaused = false
                isBuffering = false
                savedPausedPosMs = 0L
                savedPausedTrackId = ""
                return
            }
            track = queue[index]
            currentIndex = index
            currentTrack = track
            isPlaying = false
            fastPlaying = false
            currentTrackStartElapsed = SystemClock.elapsedRealtime()
            lastReportedDurMs = track.durationMs
            savedPausedPosMs = resumeSeekMs
            savedPausedTrackId = if (resumeSeekMs > 0) track.id else ""
            currentCodecLabel = ""
            lastError = ""
            isBuffering = true
            isPaused = false
            releaseMediaPlayerLocked()
            sid = rotorSessionId
            needMore = (sourceType == "my_wave" && sid.isNotEmpty() && (queue.size - 1 - index) <= 2 && refillSession != sid)
            if (needMore) refillSession = sid
            queueTailIds = queue.drop(index).map { it.rotorTrackKey }
            updateMediaSessionLocked()
        }

        emitSnapshot(forceDaemon = true)

        if (needMore) {
            submitNet { refillRotorQueue(sid, queueTailIds) }
        }

        submitNet {
            try {
                if (playTokenGen.get() != tok || released) return@submitNet
                val stream = if (track.localPath == null) api.resolveStream(track.id, forceNormalQuality = forceNormalQuality) else null
                if (playTokenGen.get() != tok || released) return@submitNet

                val initialGain: Float
                synchronized(lock) {
                    if (playTokenGen.get() != tok || released || yieldedToExternal) return@submitNet
                    currentCodecLabel = stream?.label ?: track.localPath.orEmpty().substringAfterLast('.').uppercase()
                    requestFocusLocked()
                    if (track.localPath == null) acquireWifiLock() else releaseWifiLock()
                    hasExoPlayer = true
                    exoAnchorPosMs = resumeSeekMs.coerceAtLeast(0L)
                    exoAnchorElapsedMs = SystemClock.elapsedRealtime()
                    exoAnchorPlaying = false
                    exoKnownDurationMs = track.durationMs
                    initialGain = currentGainLocked()
                }

                exoHandler.post {
                    startExoPlayerOnExoThread(
                        tok = tok,
                        track = track,
                        stream = stream,
                        forceNormalQuality = forceNormalQuality,
                        resumeSeekMs = resumeSeekMs,
                        sid = sid,
                        initialGain = initialGain
                    )
                }
            } catch (ae: YandexMusicApi.AuthException) {
                if (playTokenGen.get() == tok) {
                    handleAuthFailure(ae.message ?: "Нужен вход в Яндекс Музыку", openUiOnAuthNeeded = false, expectedGeneration = tok)
                }
            } catch (t: Throwable) {
                Log.w(TAG, "resolveStream(${track.id}) failed: ${t.message}")
                synchronized(lock) {
                    if (playTokenGen.get() != tok || released) return@submitNet
                    releaseMediaPlayerLocked()
                    abandonFocusLocked()
                    releaseWifiLock()
                    isBuffering = false
                    isPlaying = false
                    fastPlaying = false
                    lastError = t.message ?: "Ошибка загрузки трека"
                    updateMediaSessionLocked()
                }
                emitSnapshot(forceDaemon = true)
            }
        }
    }

    private fun startExoPlayerOnExoThread(
        tok: Long,
        track: YmTrack,
        stream: YmStreamInfo?,
        forceNormalQuality: Boolean,
        resumeSeekMs: Long,
        sid: String,
        initialGain: Float
    ) {
        if (playTokenGen.get() != tok || released || yieldedToExternal) return
        releaseExoPlayerOnExoThread()

        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                15_000, // minBufferMs
                50_000, // maxBufferMs
                1_500,  // bufferForPlaybackMs
                3_000   // bufferForPlaybackAfterRebufferMs
            )
            .setBackBuffer(10_000, true)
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
        exoPlayerToken = tok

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
                        "elapsedSinceLastFeed=${elapsedSinceLastFeedMs}ms, track=${track.id}"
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
                        "codec=$currentCodecLabel track=${track.id}"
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
                    Log.w(TAG, "Upstream load error for ${track.id}: ${error.message}")
                }
            }
        })

        player.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playTokenGen.get() != tok || released || yieldedToExternal || exoPlayer !== player) return
                when (playbackState) {
                    Player.STATE_BUFFERING -> {
                        if (readyReported) {
                            Log.w(TAG, "Rebuffering mid-track for ${track.id} at ${player.currentPosition}ms")
                        }
                        val pos = player.currentPosition.coerceAtLeast(0L)
                        synchronized(lock) {
                            if (playTokenGen.get() != tok || exoPlayer !== player) return
                            exoAnchorPosMs = pos
                            exoAnchorElapsedMs = SystemClock.elapsedRealtime()
                            exoAnchorPlaying = false
                            if (readyReported) {
                                isBuffering = true
                                updateMediaSessionLocked()
                            }
                        }
                        if (readyReported) emitSnapshot(forceDaemon = false)
                    }
                    Player.STATE_READY -> {
                        val rawDur = player.duration
                        val durMs = if (rawDur != C.TIME_UNSET && rawDur > 0L) rawDur else track.durationMs
                        val pos = player.currentPosition.coerceAtLeast(0L)
                        val now = SystemClock.elapsedRealtime()
                        val firstReady = !readyReported
                        readyReported = true
                        synchronized(lock) {
                            if (playTokenGen.get() != tok || released || yieldedToExternal || exoPlayer !== player) return
                            isBuffering = false
                            val activePlaying = player.playWhenReady && !isPaused
                            isPlaying = activePlaying
                            fastPlaying = activePlaying
                            if (firstReady) {
                                currentTrackStartElapsed = now
                                savedPausedPosMs = 0L
                                savedPausedTrackId = ""
                                consecutivePlaybackErrors = 0
                            }
                            exoKnownDurationMs = durMs
                            lastReportedDurMs = durMs
                            exoAnchorPosMs = pos
                            exoAnchorElapsedMs = now
                            exoAnchorPlaying = player.isPlaying
                            updateMediaSessionLocked()
                        }
                        if (firstReady) {
                            startProgressTicker()
                            emitSnapshot(forceDaemon = true)
                            lastTickerTrackId = track.id
                            if (sid.isNotEmpty()) {
                                enqueueRotorFeedback(sid, "trackStarted", track)
                            }
                            loadCoverForMediaSession(track, tok)
                        } else {
                            emitSnapshot(forceDaemon = false)
                        }
                    }
                    Player.STATE_ENDED -> {
                        exoHandler.removeCallbacks(exoAnchorSyncRunnable)
                        synchronized(lock) {
                            if (playTokenGen.get() != tok || released || exoPlayer !== player) return
                            exoAnchorPlaying = false
                            isPlaying = false
                            fastPlaying = false
                        }
                        val playedSec = ((SystemClock.elapsedRealtime() - currentTrackStartElapsed).coerceAtLeast(0L)) / 1000.0
                        val totalSec = track.durationMs / 1000.0
                        if (sid.isNotEmpty()) {
                            enqueueRotorFeedback(sid, "trackFinished", track, playedSec = playedSec, totalSec = totalSec)
                        }
                        advanceQueue(tok, skipped = false)
                    }
                    Player.STATE_IDLE -> Unit
                }
            }

            override fun onIsPlayingChanged(isPlayingNow: Boolean) {
                if (playTokenGen.get() != tok || released || exoPlayer !== player) return
                val pos = player.currentPosition.coerceAtLeast(0L)
                val now = SystemClock.elapsedRealtime()
                synchronized(lock) {
                    if (playTokenGen.get() != tok) return
                    exoAnchorPosMs = pos
                    exoAnchorElapsedMs = now
                    exoAnchorPlaying = isPlayingNow
                }
                exoHandler.removeCallbacks(exoAnchorSyncRunnable)
                if (isPlayingNow && !released) {
                    exoHandler.postDelayed(exoAnchorSyncRunnable, 500L)
                }
            }

            override fun onPositionDiscontinuity(
                oldPosition: Player.PositionInfo,
                newPosition: Player.PositionInfo,
                reason: Int
            ) {
                if (playTokenGen.get() != tok || released || exoPlayer !== player) return
                val pos = newPosition.positionMs.coerceAtLeast(0L)
                val now = SystemClock.elapsedRealtime()
                synchronized(lock) {
                    if (playTokenGen.get() != tok) return
                    exoAnchorPosMs = pos
                    exoAnchorElapsedMs = now
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                Log.w(TAG, "ExoPlayer error (${error.errorCodeName}) for ${track.id}: ${error.message}", error)
                if (playTokenGen.get() != tok || released || exoPlayer !== player) return
                submitWorker {
                    val retryIndex = synchronized(lock) {
                        if (playTokenGen.get() != tok || released) return@submitWorker
                        currentIndex
                    }
                    if (!forceNormalQuality && track.localPath == null) {
                        startTrackAtLocked(retryIndex, forceNormalQuality = true, resumeSeekMs = resumeSeekMs)
                    } else {
                        val tryNext = synchronized(lock) {
                            if (playTokenGen.get() != tok || released) return@submitWorker
                            isBuffering = false
                            isPlaying = false
                            isPaused = false
                            fastPlaying = false
                            releaseMediaPlayerLocked()
                            abandonFocusLocked()
                            releaseWifiLock()
                            lastError = "Ошибка воспроизведения (${track.title})"
                            updateMediaSessionLocked()
                            ++consecutivePlaybackErrors < queue.size
                        }
                        emitSnapshot(forceDaemon = true)
                        if (tryNext) advanceQueue(tok, skipped = false)
                    }
                }
            }
        })

        val extractorsFactory = DefaultExtractorsFactory()
            .setConstantBitrateSeekingEnabled(true)
            .setMp3ExtractorFlags(Mp3Extractor.FLAG_ENABLE_INDEX_SEEKING)
        val loadErrorPolicy = DefaultLoadErrorHandlingPolicy(/* minimumLoadableRetryCount = */ 4)

        val mediaSource = if (track.localPath != null) {
            ProgressiveMediaSource.Factory(DefaultDataSource.Factory(context), extractorsFactory)
                .setLoadErrorHandlingPolicy(loadErrorPolicy)
                .createMediaSource(MediaItem.fromUri(Uri.fromFile(File(track.localPath))))
        } else {
            val dsFactory = YandexAesCtrDataSource.Factory(stream!!.keyHex)
            ProgressiveMediaSource.Factory(dsFactory, extractorsFactory)
                .setLoadErrorHandlingPolicy(loadErrorPolicy)
                .createMediaSource(MediaItem.fromUri(stream.url))
        }

        val startPosMs = if (resumeSeekMs > 0L) {
            if (track.durationMs > 1200L) resumeSeekMs.coerceIn(0L, track.durationMs - 1000L) else resumeSeekMs
        } else {
            C.TIME_UNSET
        }
        player.setMediaSource(mediaSource, startPosMs)
        player.playWhenReady = true
        player.prepare()
    }

    private fun releaseExoPlayerOnExoThread() {
        exoHandler.removeCallbacks(exoAnchorSyncRunnable)
        val p = exoPlayer
        exoPlayer = null
        exoPlayerToken = 0L
        if (p != null) {
            try { p.stop() } catch (_: Throwable) {}
            try { p.release() } catch (_: Throwable) {}
        }
    }

    private fun releaseMediaPlayerLocked() {
        hasExoPlayer = false
        exoAnchorPlaying = false
        exoAnchorPosMs = 0L
        exoKnownDurationMs = 0L
        try {
            exoHandler.post { releaseExoPlayerOnExoThread() }
        } catch (_: Throwable) {}
    }

    private fun refillRotorQueue(sessionId: String, currentTailIds: List<String>) {
        try {
            val fbs = synchronized(lock) {
                if (rotorSessionId != sessionId) {
                    if (refillSession == sessionId) refillSession = null
                    return
                }
                val copy = ArrayList(pendingFeedbacks)
                pendingFeedbacks.clear()
                copy
            }
            val batch = api.nextWaveTracks(sessionId, currentTailIds, fbs)
            synchronized(lock) {
                if (rotorSessionId == sessionId && batch.tracks.isNotEmpty()) {
                    val additions = newWaveTracks(queue, currentIndex, batch.tracks)
                    if (shuffleEnabled) unshuffledQueue.addAll(additions)
                    queue.addAll(if (shuffleEnabled) additions.shuffled() else additions)
                }
                if (refillSession == sessionId) refillSession = null
            }
            emitSnapshot(forceDaemon = false)
        } catch (t: Throwable) {
            Log.w(TAG, "refillRotorQueue failed: ${t.message}")
            synchronized(lock) { if (refillSession == sessionId) refillSession = null }
        }
    }

    private fun enqueueRotorFeedback(
        sessionId: String,
        type: String,
        track: YmTrack,
        playedSec: Double? = null,
        totalSec: Double? = null
    ) {
        val fb = api.buildFeedbackPayload(type, track.batchId, track.rotorTrackKey, playedSec, totalSec)
        synchronized(lock) {
            if (rotorSessionId != sessionId) return
            pendingFeedbacks.add(fb)
            if (pendingFeedbacks.size > 20) pendingFeedbacks.removeAt(0)
        }
        submitNet {
            api.sendFeedback(sessionId, fb)
        }
    }

    private fun handleAuthFailure(msg: String, openUiOnAuthNeeded: Boolean, expectedGeneration: Long? = null) {
        // A rejected track or stream may be unavailable even when the account token is valid.
        val checkedToken = api.getToken()
        val outcome = classifyMusicAuthFailure(checkedToken, { api.getToken() }) {
            api.isTokenRejected()
        }
        if (outcome == MusicAuthFailure.STALE || (expectedGeneration != null && playTokenGen.get() != expectedGeneration)) return
        if (outcome == MusicAuthFailure.STREAM_ERROR) {
            Log.w(TAG, "Track or stream access failed; preserving account state")
            synchronized(lock) {
                isBuffering = false
                if (expectedGeneration != null) {
                    isPlaying = false
                    isPaused = false
                    fastPlaying = false
                    releaseWifiLock()
                    updateMediaSessionLocked()
                }
                lastError = msg
            }
            emitSnapshot(forceDaemon = true)
            return
        }
        synchronized(lock) {
            isBuffering = false
            isPlaying = false
            isPaused = false
            fastPlaying = false
            releaseWifiLock()
            currentAccount = currentAccount.copy(loggedIn = false)
            lastError = "AUTH_REQUIRED: $msg"
        }
        pushTickerToDaemon("Войдите в Я.Музыку")
        emitSnapshot(forceDaemon = true)
        if (openUiOnAuthNeeded) {
            try {
                val i = Intent(context, YandexMusicActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                    putExtra("tab", "auth")
                }
                context.startActivity(i)
            } catch (t: Throwable) {
                Log.w(TAG, "Cannot open YandexMusicActivity for auth: ${t.message}")
            }
        }
    }

    private fun loadCoverForMediaSession(track: YmTrack, tok: Long) {
        val url = track.coverUrl(300)
        if (url.isBlank()) return
        submitNet {
            val bmp = api.loadCoverBitmap(url, 300) ?: return@submitNet
            synchronized(lock) {
                if (playTokenGen.get() == tok && !released) updateMediaSessionLocked(bmp)
            }
        }
    }

    private fun startProgressTicker() {
        mainHandler.removeCallbacks(progressTicker)
        mainHandler.postDelayed(progressTicker, 1000L)
    }

    private fun stopProgressTicker() {
        mainHandler.removeCallbacks(progressTicker)
    }

    fun emitSnapshot(forceDaemon: Boolean) {
        if (released || yieldedToExternal) return
        snapshotSeq.incrementAndGet()
        val snap = getSnapshot()
        val jsonStr = snap.toJson().toString()

        try {
            context.sendBroadcast(Intent(ACTION_MUSIC_STATE).apply {
                setPackage(context.packageName)
                putExtra(EXTRA_SNAPSHOT_JSON, jsonStr)
            })
        } catch (_: Throwable) {}

        val now = SystemClock.elapsedRealtime()
        if (forceDaemon || (now - lastDaemonPushMs) >= 3000L) {
            lastDaemonPushMs = now
            submitNet { postJsonToDaemon("http://127.0.0.1:8080/api/music/state", jsonStr) }
        }
    }

    private fun pushTickerToDaemon(text: String) {
        if (text.isBlank()) return
        submitNet {
            val payload = JSONObject()
                .put("text", text)
                .put("durationMs", 4800)
                .put("r", 0)
                .put("g", 220)
                .put("b", 255)
                .toString()
            postJsonToDaemon("http://127.0.0.1:8080/api/screen/text", payload)
        }
    }

    private fun postJsonToDaemon(urlStr: String, jsonBody: String) {
        try {
            val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                connectTimeout = 500
                readTimeout = 600
                setRequestProperty("Content-Type", "application/json")
            }
            conn.outputStream.use { it.write(jsonBody.toByteArray(Charsets.UTF_8)) }
            conn.responseCode
            conn.disconnect()
        } catch (_: Throwable) {}
    }
}
