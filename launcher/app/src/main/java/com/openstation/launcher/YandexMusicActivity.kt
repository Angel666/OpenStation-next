package com.openstation.launcher

import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import android.net.ConnectivityManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Base64
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.automirrored.rounded.TrendingUp
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.NightsStay
import androidx.compose.material.icons.rounded.OpenInBrowser
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SentimentDissatisfied
import androidx.compose.material.icons.rounded.SentimentSatisfied
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.ThumbDown
import androidx.compose.material.icons.rounded.ZoomIn
import androidx.compose.material.icons.rounded.ZoomOut
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.SurfaceDefaults
import androidx.tv.material3.Text
import com.openstation.launcher.music.YandexMusicApi
import com.openstation.launcher.music.YandexMusicPlayer
import com.openstation.launcher.music.YmPlayerSnapshot
import com.openstation.launcher.music.YmTrack
import com.openstation.launcher.music.YmWaveMood
import com.openstation.launcher.station.SetupAddress
import com.openstation.launcher.ui.components.TvActionButton
import com.openstation.launcher.ui.components.TvButtonTone
import com.openstation.launcher.ui.components.TvCardContainer
import com.openstation.launcher.ui.components.TvDialogOverlay
import com.openstation.launcher.ui.components.TvPill
import com.openstation.launcher.ui.components.TvProgressTrack
import com.openstation.launcher.ui.components.TvScreenBackground
import com.openstation.launcher.ui.components.TvTextInputField
import com.openstation.launcher.ui.overlay.LiveOrbState
import com.openstation.launcher.ui.theme.LiquidGlassKit
import com.openstation.launcher.ui.theme.LocalOpenStationPalette
import com.openstation.launcher.ui.theme.OpenStationTvTheme
import com.openstation.launcher.util.LocalNetworkAddress
import com.openstation.launcher.util.QrGenerator
import com.openstation.launcher.util.registerReceiverCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors
import kotlin.concurrent.thread
import kotlin.math.max
import kotlin.math.min

class YandexMusicActivity : ComponentActivity() {

    companion object {
        private const val TAG = "YandexMusicAct"
        private const val MUSIC_API = "http://127.0.0.1:8080/api/music/provider"
        const val ACTION_MUSIC_CMD = "com.openstation.launcher.MUSIC_CMD"
    }

    private data class MoodOption(
        val mood: YmWaveMood,
        val label: String,
        val icon: ImageVector,
        val tint: Color
    )

    private val moodOptions = listOf(
        MoodOption(YmWaveMood.ANY, "Моя волна", Icons.Rounded.GraphicEq, Color(0xFFF59E0B)),
        MoodOption(YmWaveMood.ENERGETIC, "Бодрая", Icons.Rounded.Bolt, Color(0xFFF97316)),
        MoodOption(YmWaveMood.FUN, "Весёлая", Icons.Rounded.SentimentSatisfied, Color(0xFFEC4899)),
        MoodOption(YmWaveMood.CALM, "Спокойная", Icons.Rounded.NightsStay, Color(0xFF38BDF8)),
        MoodOption(YmWaveMood.SAD, "Грустная", Icons.Rounded.SentimentDissatisfied, Color(0xFF818CF8))
    )

    private val handler = Handler(Looper.getMainLooper())
    private val providerWorker = Executors.newSingleThreadExecutor()

    private var spotifyView: WebView? = null
    private var selectedProvider by mutableStateOf("yandex")
    private var providerChange = 0
    private var explicitYandex = false
    private var activeTab by mutableStateOf("wave") // "wave", "search", "collection", "auth"
    private var collectionMode by mutableStateOf("likes") // "likes", "playlists", "chart"

    private var lastSnapshot by mutableStateOf(YmPlayerSnapshot())
    private var searchQuery by mutableStateOf("")
    private var searchStatus by mutableStateOf("")
    private var searchTracks by mutableStateOf<List<YmTrack>>(emptyList())

    private var collectionStatus by mutableStateOf("Загрузка...")
    private var collectionTracks by mutableStateOf<List<YmTrack>>(emptyList())
    private var userPlaylists by mutableStateOf<List<YandexMusicApi.YmPlaylistInfo>>(emptyList())
    private var collectionRequestId = 0

    private var webQrUrl by mutableStateOf<String?>(null)
    private var webQrBitmap by mutableStateOf<ImageBitmap?>(null)
    private var showTokenDialog by mutableStateOf(false)
    private var showPassportDialog by mutableStateOf(false)
    private var tokenInput by mutableStateOf("")

    private val stateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val jsonStr = intent?.getStringExtra(YandexMusicPlayer.EXTRA_SNAPSHOT_JSON) ?: return
            try {
                lastSnapshot = YmPlayerSnapshot.fromJson(JSONObject(jsonStr))
            } catch (_: Throwable) {
            }
        }
    }

    private val networkReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            updateWebQrInfo()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        StationAudioService.ensureStarted(this)
        LiquidGlassKit.ensureInitialized(this)
        searchStatus = "Введите запрос или скажите «${LiveOrbState.effectiveName()}, включи Кино»"

        handleIntentExtras(intent)
        updateWebQrInfo()

        setContent {
            OpenStationTvTheme {
                YandexMusicTvScreen()
            }
        }

        try {
            registerReceiverCompat(stateReceiver, IntentFilter(YandexMusicPlayer.ACTION_MUSIC_STATE), exported = false)
        } catch (_: Throwable) {
        }
        try {
            registerReceiverCompat(networkReceiver, IntentFilter(ConnectivityManager.CONNECTIVITY_ACTION), exported = true)
        } catch (_: Throwable) {
        }

        refreshFromService()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntentExtras(intent)
        if (!explicitYandex) refreshProvider()
    }

    override fun onResume() {
        super.onResume()
        StationAudioService.ensureStarted(this)
        refreshFromService()
        if (!explicitYandex) refreshProvider()
        if (selectedProvider == "spotify") {
            spotifyView?.onResume()
            spotifyView?.evaluateJavascript("window.spotifyVisible && window.spotifyVisible(true)", null)
        }
    }

    override fun onPause() {
        spotifyView?.evaluateJavascript("window.spotifyVisible && window.spotifyVisible(false)", null)
        spotifyView?.onPause()
        super.onPause()
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        providerWorker.shutdownNow()
        spotifyView?.let { view ->
            (view.parent as? ViewGroup)?.removeView(view)
            view.destroy()
        }
        spotifyView = null
        try {
            unregisterReceiver(stateReceiver)
        } catch (_: Throwable) {
        }
        try {
            unregisterReceiver(networkReceiver)
        } catch (_: Throwable) {
        }
        super.onDestroy()
    }

    private fun handleIntentExtras(intent: Intent?) {
        val tok = intent?.getStringExtra("oauth_token")
        if (!tok.isNullOrBlank()) {
            player()?.setOAuthToken(tok, autoResumeMyWave = false)
        }
        val tab = intent?.getStringExtra("tab")
        val explicitProvider = intent?.getStringExtra("provider")?.trim()?.lowercase()
        val hasProv = explicitProvider == "yandex" || explicitProvider == "spotify"
        explicitYandex = hasProv || !tok.isNullOrBlank() || !tab.isNullOrBlank() || intent?.getBooleanExtra("open_login", false) == true
        if (hasProv) {
            selectProvider(explicitProvider!!, persist = true)
        } else if (explicitYandex) {
            selectProvider("yandex", persist = false)
        }
        if (!tab.isNullOrBlank() && tab in listOf("wave", "search", "collection", "auth")) {
            switchTab(tab)
        }
        if (intent?.getBooleanExtra("open_login", false) == true) {
            intent.removeExtra("open_login")
            switchTab("auth")
            showPassportDialog = true
        }
    }

    private fun player(): YandexMusicPlayer? = StationAudioService.instance?.musicPlayer

    private fun refreshFromService() {
        val p = player()
        if (p != null) {
            lastSnapshot = p.getSnapshot()
        } else {
            handler.postDelayed({
                player()?.let { lastSnapshot = it.getSnapshot() }
            }, 350L)
        }
    }

    private fun sendServiceCmd(cmd: String, extras: (Intent.() -> Unit)? = null) {
        val i = Intent(this, StationAudioService::class.java).apply {
            action = StationAudioService.ACTION_MUSIC_CMD
            putExtra("cmd", cmd)
            extras?.invoke(this)
        }
        try {
            startForegroundService(i)
        } catch (_: Throwable) {
        }
    }

    private fun providerRequest(value: String? = null): JSONObject {
        val connection = (URL(MUSIC_API).openConnection() as HttpURLConnection).apply {
            connectTimeout = 3000
            readTimeout = 3000
            if (value != null) {
                requestMethod = "POST"
                setRequestProperty("Content-Type", "application/json")
                doOutput = true
            }
        }
        try {
            if (value != null) {
                connection.outputStream.use { stream ->
                    stream.write(JSONObject().put("provider", value).toString().toByteArray(Charsets.UTF_8))
                }
            }
            return connection.inputStream.bufferedReader().use { JSONObject(it.readText()) }
        } finally {
            connection.disconnect()
        }
    }

    private fun refreshProvider() {
        val change = providerChange
        providerWorker.execute {
            val current = runCatching { providerRequest().optString("provider", "yandex") }.getOrNull()
            handler.post {
                if (!isDestroyed && !explicitYandex && change == providerChange && current != null) {
                    selectProvider(current, persist = false)
                }
            }
        }
    }

    private fun selectProvider(value: String, persist: Boolean) {
        val spotify = value == "spotify"
        selectedProvider = if (spotify) "spotify" else "yandex"
        if (spotify) {
            spotifyView?.onResume()
            spotifyView?.evaluateJavascript("window.spotifyVisible && window.spotifyVisible(true)", null)
        } else {
            spotifyView?.evaluateJavascript("window.spotifyVisible && window.spotifyVisible(false)", null)
            spotifyView?.onPause()
        }
        if (!persist) return
        explicitYandex = false
        val choice = ++providerChange
        val provider = selectedProvider
        providerWorker.execute {
            if (runCatching { providerRequest(provider) }.isFailure) {
                handler.post {
                    if (!isDestroyed && choice == providerChange) {
                        Toast.makeText(this, "Не удалось сохранить выбор сервиса", Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun obtainSpotifyView(context: Context, qrSizePx: Int): WebView {
        spotifyView?.let { return it }
        return WebView(context).apply {
            setBackgroundColor(AndroidColor.TRANSPARENT)
            settings.javaScriptEnabled = true
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            isFocusable = true
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                    val uri = request.url
                    if (uri.scheme == "http" && uri.host == "127.0.0.1" && uri.port == 8080) return false
                    if (uri.scheme == "https" && uri.host in setOf("open.spotify.com", "developer.spotify.com")) {
                        runCatching { startActivity(Intent(Intent.ACTION_VIEW, uri)) }.onFailure {
                            Toast.makeText(this@YandexMusicActivity, "Откройте эту ссылку в веб-пульте", Toast.LENGTH_SHORT).show()
                        }
                    }
                    return true
                }

                override fun onPageFinished(view: WebView, url: String) {
                    val home = SetupAddress.webUrl(LocalNetworkAddress.find(this@YandexMusicActivity)) ?: return
                    val link = "$home/?music=spotify"
                    val image = QrGenerator.generateBitmap(link, qrSizePx) ?: return
                    val buffer = ByteArrayOutputStream()
                    image.compress(Bitmap.CompressFormat.PNG, 100, buffer)
                    val png = Base64.encodeToString(buffer.toByteArray(), Base64.NO_WRAP)
                    view.evaluateJavascript(
                        "window.setSpotifySetupQr && window.setSpotifySetupQr(${JSONObject.quote(link)},${JSONObject.quote(png)})",
                        null
                    )
                }
            }
            loadUrl("http://127.0.0.1:8080/spotify.html?tv=1")
            spotifyView = this
        }
    }

    @SuppressLint("RestrictedApi")
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
            if (selectedProvider == "spotify") {
                val transport = when (event.keyCode) {
                    KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> "toggle"
                    KeyEvent.KEYCODE_MEDIA_PLAY -> "resume"
                    KeyEvent.KEYCODE_MEDIA_STOP, KeyEvent.KEYCODE_MEDIA_PAUSE -> "pause"
                    KeyEvent.KEYCODE_MEDIA_NEXT, KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> "next"
                    KeyEvent.KEYCODE_MEDIA_PREVIOUS, KeyEvent.KEYCODE_MEDIA_REWIND -> "previous"
                    else -> null
                }
                if (transport != null) {
                    spotifyView?.evaluateJavascript("window.spotifyTransport && window.spotifyTransport('$transport')", null)
                    return true
                }
                return super.dispatchKeyEvent(event)
            }
            when (event.keyCode) {
                KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,
                KeyEvent.KEYCODE_MEDIA_PLAY,
                KeyEvent.KEYCODE_MEDIA_PAUSE -> {
                    doPlayerAction("PLAY_PAUSE")
                    return true
                }
                KeyEvent.KEYCODE_MEDIA_NEXT,
                KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> {
                    doPlayerAction("NEXT")
                    return true
                }
                KeyEvent.KEYCODE_MEDIA_PREVIOUS,
                KeyEvent.KEYCODE_MEDIA_REWIND -> {
                    doPlayerAction("PREV")
                    return true
                }
                KeyEvent.KEYCODE_MEDIA_STOP -> {
                    doPlayerAction("STOP")
                    return true
                }
            }
        }
        return super.dispatchKeyEvent(event)
    }

    @Composable
    private fun YandexMusicTvScreen() {
        val palette = LocalOpenStationPalette.current
        val waveHeroFocus = remember { FocusRequester() }
        val density = LocalDensity.current
        val qrPx = remember(density) { with(density) { 152.dp.roundToPx() } }

        LaunchedEffect(Unit) {
            if (selectedProvider == "yandex") {
                runCatching { waveHeroFocus.requestFocus() }
            }
        }

        val s = lastSnapshot
        val accountBadgeText = when {
            s.account.loggedIn && s.account.login.isNotBlank() ->
                "@${s.account.login}" + if (s.account.hasPlus) " · Плюс" else ""
            s.account.loggedIn -> "Аккаунт подключён"
            else -> "Войти"
        }

        TvScreenBackground {
            Box(modifier = Modifier.fillMaxSize()) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 48.dp, vertical = 22.dp)
                ) {
                    // Top bar
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            TvPill(
                                text = "Яндекс Музыка",
                                selected = (selectedProvider == "yandex"),
                                badgeColor = if (selectedProvider == "yandex") Color(0xFFF59E0B) else null,
                                onClick = { selectProvider("yandex", persist = true) }
                            )
                            TvPill(
                                text = "Spotify",
                                selected = (selectedProvider == "spotify"),
                                badgeColor = if (selectedProvider == "spotify") Color(0xFF22C55E) else null,
                                onClick = { selectProvider("spotify", persist = true) }
                            )
                            TvPill(
                                text = "Радио",
                                selected = false,
                                onClick = {
                                    try {
                                        startActivity(Intent(this@YandexMusicActivity, RadioActivity::class.java).apply {
                                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                                        })
                                        finish()
                                    } catch (_: Throwable) {
                                    }
                                }
                            )
                            if (selectedProvider != "spotify") {
                                TvPill(
                                    text = accountBadgeText,
                                    selected = s.account.loggedIn,
                                    badgeColor = if (s.account.loggedIn) palette.success else palette.textMuted,
                                    onClick = { switchTab("auth") }
                                )
                            }
                        }

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            if (selectedProvider != "spotify") {
                                MusicNavTabPill(
                                    label = "Моя волна",
                                    icon = Icons.Rounded.GraphicEq,
                                    selected = (activeTab == "wave"),
                                    onClick = { switchTab("wave") }
                                )
                                MusicNavTabPill(
                                    label = "Поиск",
                                    icon = Icons.Rounded.Search,
                                    selected = (activeTab == "search"),
                                    onClick = { switchTab("search") }
                                )
                                MusicNavTabPill(
                                    label = "Коллекция",
                                    icon = Icons.Rounded.Favorite,
                                    selected = (activeTab == "collection"),
                                    onClick = { switchTab("collection") }
                                )
                                MusicNavTabPill(
                                    label = "Вход",
                                    icon = Icons.Rounded.Settings,
                                    selected = (activeTab == "auth"),
                                    onClick = { switchTab("auth") }
                                )
                            }
                            TvActionButton(
                                text = "Домой",
                                tone = TvButtonTone.Ghost,
                                onClick = { finish() },
                                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 9.dp),
                                leading = {
                                    Icon(
                                        imageVector = Icons.Rounded.Home,
                                        contentDescription = null,
                                        modifier = Modifier.size(17.dp)
                                    )
                                }
                            )
                        }
                    }

                    if (selectedProvider == "spotify") {
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f),
                            shape = RoundedCornerShape(20.dp),
                            colors = SurfaceDefaults.colors(containerColor = palette.surface1),
                            border = Border(BorderStroke(1.dp, palette.border))
                        ) {
                            AndroidView(
                                factory = { ctx -> obtainSpotifyView(ctx, qrPx) },
                                modifier = Modifier
                                    .fillMaxSize()
                                    .clip(RoundedCornerShape(20.dp))
                            )
                        }
                    } else {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f),
                            horizontalArrangement = Arrangement.spacedBy(20.dp)
                        ) {
                            HeroPlayerPanel(
                                snapshot = s,
                                waveFocusRequester = waveHeroFocus,
                                modifier = Modifier
                                    .weight(0.41f)
                                    .fillMaxHeight()
                            )

                            TvCardContainer(
                                modifier = Modifier
                                    .weight(0.59f)
                                    .fillMaxHeight(),
                                cornerRadius = 22.dp,
                                contentPadding = PaddingValues(20.dp)
                            ) {
                                when (activeTab) {
                                    "wave" -> WaveTabContent(s)
                                    "search" -> SearchTabContent(s)
                                    "collection" -> CollectionTabContent(s)
                                    "auth" -> AuthTabContent(s)
                                }
                            }
                        }
                    }
                }

                if (showTokenDialog) {
                    OAuthTokenModal(
                        onDismiss = { showTokenDialog = false },
                        onSubmit = { raw ->
                            if (raw.isNotEmpty()) {
                                val p = player()
                                if (p != null) {
                                    p.setOAuthToken(raw, autoResumeMyWave = false)
                                } else {
                                    sendServiceCmd("oauth") { putExtra("token", raw) }
                                }
                                Toast.makeText(this@YandexMusicActivity, "Проверяем токен...", Toast.LENGTH_SHORT).show()
                            }
                            showTokenDialog = false
                        }
                    )
                }

                if (showPassportDialog) {
                    PassportOAuthModal(
                        onTokenFound = { tok ->
                            player()?.setOAuthToken(tok, autoResumeMyWave = false)
                            handler.post {
                                Toast.makeText(
                                    this@YandexMusicActivity,
                                    "Авторизация Яндекс Музыки успешна!",
                                    Toast.LENGTH_SHORT
                                ).show()
                                showPassportDialog = false
                            }
                        },
                        onDismiss = { showPassportDialog = false }
                    )
                }
            }
        }
    }

    @Composable
    private fun MusicNavTabPill(
        label: String,
        icon: ImageVector,
        selected: Boolean,
        onClick: () -> Unit
    ) {
        val palette = LocalOpenStationPalette.current
        Surface(
            onClick = onClick,
            shape = ClickableSurfaceDefaults.shape(shape = RoundedCornerShape(999.dp)),
            scale = ClickableSurfaceDefaults.scale(focusedScale = 1.05f),
            colors = ClickableSurfaceDefaults.colors(
                containerColor = if (selected) palette.accent.copy(alpha = 0.22f) else palette.surface2,
                contentColor = if (selected) palette.textPrimary else palette.textSecondary,
                focusedContainerColor = if (selected) palette.accent else palette.surface3,
                focusedContentColor = if (selected) Color(0xFF07111F) else palette.textPrimary
            ),
            border = ClickableSurfaceDefaults.border(
                border = Border(BorderStroke(1.dp, if (selected) palette.accent else palette.border)),
                focusedBorder = Border(BorderStroke(2.dp, palette.focusBorder))
            )
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp)
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1
                )
            }
        }
    }

    @Composable
    private fun HeroPlayerPanel(
        snapshot: YmPlayerSnapshot,
        waveFocusRequester: FocusRequester,
        modifier: Modifier = Modifier
    ) {
        val palette = LocalOpenStationPalette.current
        val tr = snapshot.currentTrack
        val coverUrl = tr?.coverUrl(400).orEmpty()
        val coverBitmap by produceState<ImageBitmap?>(initialValue = null, coverUrl) {
            value = if (coverUrl.isBlank()) {
                null
            } else {
                withContext(Dispatchers.IO) {
                    runCatching {
                        (player()?.api ?: YandexMusicApi(this@YandexMusicActivity)).loadCoverBitmap(coverUrl, 400)?.asImageBitmap()
                    }.getOrNull()
                }
            }
        }

        val dur = max(0L, snapshot.durationMs)
        val pos = max(0L, snapshot.positionMs).coerceAtMost(max(1L, dur))
        val progress = if (dur > 0L) (pos.toFloat() / dur.toFloat()).coerceIn(0f, 1f) else 0f
        val liked = tr?.liked == true

        TvCardContainer(
            modifier = modifier,
            cornerRadius = 22.dp,
            contentPadding = PaddingValues(22.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TvPill(
                        text = snapshot.sourceLabel.uppercase(),
                        selected = true,
                        badgeColor = palette.secondaryAccent
                    )
                    if (snapshot.codecLabel.isNotBlank()) {
                        Spacer(Modifier.width(8.dp))
                        TvPill(
                            text = snapshot.codecLabel,
                            selected = false,
                            badgeColor = Color(0xFFE8C686)
                        )
                    }
                }

                Spacer(Modifier.height(16.dp))

                Surface(
                    shape = RoundedCornerShape(18.dp),
                    colors = SurfaceDefaults.colors(containerColor = palette.surface2),
                    border = Border(BorderStroke(1.dp, palette.border)),
                    modifier = Modifier.size(180.dp)
                ) {
                    if (coverBitmap != null) {
                        Image(
                            bitmap = coverBitmap!!,
                            contentDescription = tr?.title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(
                                    Brush.linearGradient(
                                        listOf(Color(0xFFF59E0B), Color(0xFFBE185D))
                                    )
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                painter = painterResource(id = R.drawable.ic_wave),
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(84.dp)
                            )
                        }
                    }
                }

                Spacer(Modifier.height(16.dp))

                Text(
                    text = when {
                        tr != null -> tr.title
                        snapshot.buffering -> "Загрузка..."
                        else -> "Готово к воспроизведению"
                    },
                    style = MaterialTheme.typography.titleLarge,
                    color = palette.textPrimary,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )

                Spacer(Modifier.height(4.dp))

                Text(
                    text = when {
                        tr != null -> if (tr.album.isNotBlank()) "${tr.artists} · ${tr.album}" else tr.artists
                        snapshot.account.loggedIn -> "Нажмите «Моя волна» или выберите трек"
                        else -> "Войдите в Яндекс Музыку во вкладке «Вход»"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.textSecondary,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )

                Spacer(Modifier.height(16.dp))

                TvProgressTrack(
                    progress = progress,
                    height = 6.dp,
                    fillColor = Color(0xFFE8C686)
                )

                Spacer(Modifier.height(6.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = formatMs(pos),
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.textSecondary
                    )
                    Text(
                        text = formatMs(dur),
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.textSecondary
                    )
                }

                Spacer(Modifier.height(14.dp))

                // Transport buttons
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    MusicControlIconButton(
                        icon = Icons.Rounded.SkipPrevious,
                        contentDescription = "Предыдущий трек",
                        onClick = { doPlayerAction("PREV") }
                    )
                    MusicControlIconButton(
                        icon = when {
                            snapshot.buffering -> Icons.Rounded.Refresh
                            snapshot.playing -> Icons.Rounded.Pause
                            else -> Icons.Rounded.PlayArrow
                        },
                        contentDescription = if (snapshot.playing) "Пауза" else "Воспроизвести",
                        size = 50.dp,
                        highlighted = true,
                        tint = Color(0xFF07111F),
                        onClick = { doPlayerAction("PLAY_PAUSE") }
                    )
                    MusicControlIconButton(
                        icon = Icons.Rounded.SkipNext,
                        contentDescription = "Следующий трек",
                        onClick = { doPlayerAction("NEXT") }
                    )
                    MusicControlIconButton(
                        icon = if (liked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                        contentDescription = "Нравится",
                        selected = liked,
                        activeColor = Color(0xFFF43F5E),
                        tint = if (liked) Color(0xFFF43F5E) else palette.textPrimary,
                        onClick = { doPlayerAction("LIKE") }
                    )
                    MusicControlIconButton(
                        icon = Icons.Rounded.ThumbDown,
                        contentDescription = "Не нравится",
                        tint = palette.textSecondary,
                        onClick = { doPlayerAction("DISLIKE") }
                    )
                    MusicControlIconButton(
                        icon = Icons.Rounded.Shuffle,
                        contentDescription = "Перемешать",
                        selected = snapshot.shuffle,
                        tint = if (snapshot.shuffle) Color(0xFFE8C686) else palette.textSecondary,
                        onClick = { doPlayerAction("SHUFFLE") }
                    )
                }

                Spacer(Modifier.height(16.dp))

                TvActionButton(
                    text = "МОЯ ВОЛНА",
                    tone = TvButtonTone.Primary,
                    onClick = { startMyWave(snapshot.waveMood) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(waveFocusRequester),
                    leading = {
                        Icon(
                            imageVector = Icons.Rounded.GraphicEq,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                )

                if (snapshot.lastError.isNotBlank()) {
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = snapshot.lastError.removePrefix("AUTH_REQUIRED:").trim(),
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.danger,
                        textAlign = TextAlign.Center
                    )
                }
            }
        }
    }

    @Composable
    private fun MusicControlIconButton(
        icon: ImageVector,
        contentDescription: String,
        onClick: () -> Unit,
        size: Dp = 42.dp,
        highlighted: Boolean = false,
        selected: Boolean = false,
        activeColor: Color? = null,
        tint: Color? = null
    ) {
        val palette = LocalOpenStationPalette.current
        val resolvedActive = activeColor ?: palette.accent
        val bg = when {
            highlighted -> Color(0xFFE8C686)
            selected -> resolvedActive.copy(alpha = 0.22f)
            else -> palette.surface2
        }
        Surface(
            onClick = onClick,
            modifier = Modifier.size(size),
            shape = ClickableSurfaceDefaults.shape(shape = CircleShape),
            scale = ClickableSurfaceDefaults.scale(focusedScale = 1.08f),
            colors = ClickableSurfaceDefaults.colors(
                containerColor = bg,
                contentColor = tint ?: palette.textPrimary,
                focusedContainerColor = if (highlighted) Color(0xFFF8FAFC) else palette.surface3,
                focusedContentColor = if (highlighted) Color(0xFF07111F) else (tint ?: palette.textPrimary)
            ),
            border = ClickableSurfaceDefaults.border(
                border = Border(BorderStroke(1.dp, if (selected) resolvedActive else palette.border)),
                focusedBorder = Border(BorderStroke(2.dp, palette.focusBorder))
            )
        ) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = icon,
                    contentDescription = contentDescription,
                    modifier = Modifier.size(if (highlighted) 24.dp else 19.dp)
                )
            }
        }
    }

    @OptIn(ExperimentalComposeUiApi::class)
    @Composable
    private fun WaveTabContent(s: YmPlayerSnapshot) {
        val palette = LocalOpenStationPalette.current
        Column(modifier = Modifier.fillMaxSize()) {
            Text(
                text = "НАСТРОЕНИЕ ВОЛНЫ",
                style = MaterialTheme.typography.labelMedium,
                color = palette.textSecondary
            )
            Spacer(Modifier.height(10.dp))

            LazyRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRestorer(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(moodOptions, key = { it.mood.key }) { opt ->
                    val isMoodSelected = (s.sourceType == "my_wave" && s.waveMood == opt.mood.key)
                    Surface(
                        onClick = { startMyWave(opt.mood.key) },
                        shape = ClickableSurfaceDefaults.shape(shape = RoundedCornerShape(12.dp)),
                        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.05f),
                        colors = ClickableSurfaceDefaults.colors(
                            containerColor = if (isMoodSelected) opt.tint.copy(alpha = 0.22f) else palette.surface2,
                            contentColor = palette.textPrimary,
                            focusedContainerColor = palette.surface3,
                            focusedContentColor = palette.textPrimary
                        ),
                        border = ClickableSurfaceDefaults.border(
                            border = Border(BorderStroke(1.dp, if (isMoodSelected) opt.tint else palette.border)),
                            focusedBorder = Border(BorderStroke(2.dp, palette.focusBorder))
                        )
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 13.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(7.dp)
                        ) {
                            Icon(
                                imageVector = opt.icon,
                                contentDescription = null,
                                tint = opt.tint,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = opt.label,
                                style = MaterialTheme.typography.labelLarge,
                                maxLines = 1
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(16.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = if (s.queuePreview.isEmpty()) {
                        "Очередь пуста — нажмите «Моя волна»"
                    } else {
                        "${s.sourceLabel} · в очереди ${s.queueSize} треков"
                    },
                    style = MaterialTheme.typography.titleMedium,
                    color = palette.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Spacer(Modifier.width(12.dp))
                TvActionButton(
                    text = "Перезапустить",
                    tone = TvButtonTone.Secondary,
                    onClick = { startMyWave(s.waveMood) },
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                    leading = {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = null,
                            tint = Color(0xFFE8C686),
                            modifier = Modifier.size(16.dp)
                        )
                    }
                )
            }

            Spacer(Modifier.height(10.dp))

            TrackLazyList(
                tracks = s.queuePreview,
                activeTrackId = s.currentTrack?.id,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
            ) { idx ->
                val globalIdx = max(0, s.currentIndex) + idx
                player()?.playQueueIndex(globalIdx)
            }
        }
    }

    @Composable
    private fun SearchTabContent(s: YmPlayerSnapshot) {
        val palette = LocalOpenStationPalette.current
        val searchFocus = remember { FocusRequester() }
        LaunchedEffect(Unit) {
            runCatching { searchFocus.requestFocus() }
        }

        Column(modifier = Modifier.fillMaxSize()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                TvTextInputField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = "Исполнитель, трек или настроение...",
                    onSubmit = { performSearch() },
                    imeAction = ImeAction.Search,
                    modifier = Modifier
                        .weight(1f)
                        .focusRequester(searchFocus)
                )
                TvActionButton(
                    text = "Найти",
                    tone = TvButtonTone.Primary,
                    onClick = { performSearch() },
                    leading = {
                        Icon(
                            imageVector = Icons.Rounded.Search,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                )
            }

            Spacer(Modifier.height(10.dp))

            Text(
                text = searchStatus,
                style = MaterialTheme.typography.bodySmall,
                color = palette.textSecondary
            )

            Spacer(Modifier.height(10.dp))

            TrackLazyList(
                tracks = searchTracks,
                activeTrackId = s.currentTrack?.id,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
            ) { idx ->
                val q = searchQuery.trim()
                player()?.playTrackList(searchTracks, idx, "search", "Поиск: $q")
            }
        }
    }

    @Composable
    private fun CollectionTabContent(s: YmPlayerSnapshot) {
        val palette = LocalOpenStationPalette.current
        Column(modifier = Modifier.fillMaxSize()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                MusicNavTabPill(
                    label = "Мне нравится",
                    icon = Icons.Rounded.Favorite,
                    selected = (collectionMode == "likes"),
                    onClick = {
                        collectionMode = "likes"
                        loadCollection()
                    }
                )
                MusicNavTabPill(
                    label = "Плейлисты",
                    icon = Icons.AutoMirrored.Rounded.QueueMusic,
                    selected = (collectionMode == "playlists"),
                    onClick = {
                        collectionMode = "playlists"
                        loadCollection()
                    }
                )
                MusicNavTabPill(
                    label = "Топ Чарт",
                    icon = Icons.AutoMirrored.Rounded.TrendingUp,
                    selected = (collectionMode == "chart"),
                    onClick = {
                        collectionMode = "chart"
                        loadCollection()
                    }
                )
                Spacer(Modifier.weight(1f))
                if (collectionMode != "playlists" && collectionTracks.isNotEmpty()) {
                    TvActionButton(
                        text = "Включить список",
                        tone = TvButtonTone.Secondary,
                        onClick = {
                            val lbl = if (collectionMode == "chart") "Топ Чарт" else "Мне нравится"
                            player()?.playTrackList(collectionTracks, 0, collectionMode, lbl)
                            switchTab("wave")
                        },
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                        leading = {
                            Icon(
                                imageVector = Icons.Rounded.PlayArrow,
                                contentDescription = null,
                                tint = Color(0xFFE8C686),
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    )
                }
            }

            Spacer(Modifier.height(10.dp))

            Text(
                text = collectionStatus,
                style = MaterialTheme.typography.bodySmall,
                color = palette.textSecondary
            )

            Spacer(Modifier.height(10.dp))

            if (collectionMode == "playlists") {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(userPlaylists, key = { "${it.uid}_${it.kind}" }) { pl ->
                        Surface(
                            onClick = { playUserPlaylist(pl) },
                            shape = ClickableSurfaceDefaults.shape(shape = RoundedCornerShape(14.dp)),
                            scale = ClickableSurfaceDefaults.scale(focusedScale = 1.02f),
                            colors = ClickableSurfaceDefaults.colors(
                                containerColor = palette.surface2,
                                contentColor = palette.textPrimary,
                                focusedContainerColor = palette.surface3,
                                focusedContentColor = palette.textPrimary
                            ),
                            border = ClickableSurfaceDefaults.border(
                                border = Border(BorderStroke(1.dp, palette.border.copy(alpha = 0.7f))),
                                focusedBorder = Border(BorderStroke(2.dp, palette.focusBorder))
                            ),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Album,
                                    contentDescription = null,
                                    tint = palette.accent,
                                    modifier = Modifier.size(22.dp)
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = pl.title,
                                        style = MaterialTheme.typography.titleMedium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "${pl.trackCount} треков",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = palette.textSecondary
                                    )
                                }
                            }
                        }
                    }
                }
            } else {
                val srcLbl = if (collectionMode == "chart") "Топ Чарт" else "Мне нравится"
                TrackLazyList(
                    tracks = collectionTracks,
                    activeTrackId = s.currentTrack?.id,
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                ) { idx ->
                    player()?.playTrackList(collectionTracks, idx, collectionMode, srcLbl)
                }
            }
        }
    }

    @Composable
    private fun AuthTabContent(s: YmPlayerSnapshot) {
        val palette = LocalOpenStationPalette.current
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text(
                text = "АККАУНТ ЯНДЕКС МУЗЫКИ",
                style = MaterialTheme.typography.labelMedium,
                color = Color(0xFFE8C686)
            )
            Text(
                text = if (s.account.loggedIn) {
                    "Вход выполнен: ${s.account.fullName.ifBlank { s.account.login }} (@${s.account.login}, uid=${s.account.uid})" +
                        if (s.account.hasPlus) "\nСтатус: Яндекс Плюс активен (доступна Моя волна и полные треки)" else "\nСтатус: Базовый аккаунт"
                } else {
                    "Аккаунт не подключён.\nЧтобы работала персональная «Моя волна» и «Мне нравится», войдите через Яндекс (QR/пароль) или вставьте OAuth-токен."
                },
                style = MaterialTheme.typography.bodyMedium,
                color = palette.textPrimary
            )

            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                TvActionButton(
                    text = "Войти через Яндекс",
                    tone = TvButtonTone.Primary,
                    onClick = { showPassportDialog = true },
                    leading = {
                        Icon(
                            imageVector = Icons.Rounded.OpenInBrowser,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                )
                TvActionButton(
                    text = "OAuth токен",
                    tone = TvButtonTone.Secondary,
                    onClick = {
                        tokenInput = ""
                        showTokenDialog = true
                    },
                    leading = {
                        Icon(
                            imageVector = Icons.Rounded.Key,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                )
                if (s.account.loggedIn) {
                    TvActionButton(
                        text = "Выйти",
                        tone = TvButtonTone.Danger,
                        onClick = {
                            player()?.logout()
                            Toast.makeText(this@YandexMusicActivity, "Вышли из аккаунта Яндекс Музыки", Toast.LENGTH_SHORT).show()
                        },
                        leading = {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.Logout,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    )
                }
            }

            Spacer(Modifier.height(4.dp))

            Text(
                text = "КАЧЕСТВО АУДИО",
                style = MaterialTheme.typography.labelMedium,
                color = Color(0xFFE8C686)
            )
            Row {
                TvPill(
                    text = "Стандарт (MP3/AAC)",
                    selected = true,
                    onClick = {
                        player()?.let {
                            it.api.setPreferredQuality("normal")
                            it.emitSnapshot(forceDaemon = false)
                        }
                        Toast.makeText(this@YandexMusicActivity, "Качество: Стандарт (MP3/AAC)", Toast.LENGTH_SHORT).show()
                    }
                )
            }

            TvCardContainer(
                cornerRadius = 16.dp,
                contentPadding = PaddingValues(16.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    if (webQrBitmap != null) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .background(Color.White)
                                .padding(6.dp)
                        ) {
                            Image(
                                bitmap = webQrBitmap!!,
                                contentDescription = "QR веб-пульта",
                                modifier = Modifier.size(92.dp)
                            )
                        }
                    }
                    Text(
                        text = if (webQrUrl == null) {
                            "Подключите станцию к сети, чтобы открыть веб-пульт на телефоне или ПК."
                        } else {
                            "Быстрый вход через веб-пульт ($webQrUrl):\nНа телефоне или ПК откройте вкладку «Пульт, Музыка & ТВ» и вставьте OAuth-токен — плеер сразу подхватит аккаунт."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.textSecondary,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }

    @Composable
    private fun TrackLazyList(
        tracks: List<YmTrack>,
        activeTrackId: String?,
        modifier: Modifier = Modifier,
        onSelect: (Int) -> Unit
    ) {
        val palette = LocalOpenStationPalette.current
        LazyColumn(
            modifier = modifier,
            verticalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = PaddingValues(bottom = 4.dp)
        ) {
            itemsIndexed(
                items = tracks,
                key = { idx, tr -> "${idx}_${tr.id}" }
            ) { idx, tr ->
                val isActive = (tr.id == activeTrackId)
                Surface(
                    onClick = { onSelect(idx) },
                    modifier = Modifier.fillMaxWidth(),
                    shape = ClickableSurfaceDefaults.shape(shape = RoundedCornerShape(14.dp)),
                    scale = ClickableSurfaceDefaults.scale(focusedScale = 1.02f),
                    colors = ClickableSurfaceDefaults.colors(
                        containerColor = if (isActive) palette.accent.copy(alpha = 0.16f) else palette.surface2,
                        contentColor = palette.textPrimary,
                        focusedContainerColor = palette.surface3,
                        focusedContentColor = palette.textPrimary
                    ),
                    border = ClickableSurfaceDefaults.border(
                        border = Border(
                            BorderStroke(
                                1.dp,
                                if (isActive) palette.accent.copy(alpha = 0.8f) else palette.border.copy(alpha = 0.65f)
                            )
                        ),
                        focusedBorder = Border(BorderStroke(2.dp, palette.focusBorder))
                    )
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 11.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Box(
                            modifier = Modifier.width(26.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            if (isActive) {
                                Icon(
                                    imageVector = Icons.Rounded.PlayArrow,
                                    contentDescription = null,
                                    tint = Color(0xFFE8C686),
                                    modifier = Modifier.size(18.dp)
                                )
                            } else {
                                Text(
                                    text = "${idx + 1}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = palette.textMuted
                                )
                            }
                        }

                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = tr.title,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = if (isActive) FontWeight.Bold else FontWeight.Medium,
                                color = if (isActive) Color(0xFFE8C686) else palette.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = if (tr.album.isNotBlank()) "${tr.artists} · ${tr.album}" else tr.artists,
                                style = MaterialTheme.typography.bodySmall,
                                color = palette.textSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        if (tr.liked) {
                            Icon(
                                imageVector = Icons.Rounded.Favorite,
                                contentDescription = null,
                                tint = Color(0xFFF472B6),
                                modifier = Modifier.size(15.dp)
                            )
                        }

                        Text(
                            text = formatMs(tr.durationMs),
                            style = MaterialTheme.typography.labelSmall,
                            color = if (tr.liked) Color(0xFFF472B6) else palette.textSecondary
                        )
                    }
                }
            }
        }
    }

    @Composable
    private fun OAuthTokenModal(
        onDismiss: () -> Unit,
        onSubmit: (String) -> Unit
    ) {
        val palette = LocalOpenStationPalette.current
        TvDialogOverlay(onDismiss = onDismiss, maxWidth = 640.dp) {
            Text(
                text = "Вход по OAuth токену Яндекс Музыки",
                style = MaterialTheme.typography.headlineMedium,
                color = palette.textPrimary
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = "Вставьте OAuth-токен (y0_...) или URL после входа. Токен также можно отправить с телефона через Веб-пульт колонки.",
                style = MaterialTheme.typography.bodyMedium,
                color = palette.textSecondary
            )
            Spacer(Modifier.height(16.dp))
            TvTextInputField(
                value = tokenInput,
                onValueChange = { tokenInput = it },
                placeholder = "y0_... или URL после входа",
                onSubmit = { onSubmit(tokenInput.trim()) },
                imeAction = ImeAction.Done
            )
            Spacer(Modifier.height(18.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.End)
            ) {
                TvActionButton(
                    text = "Отмена",
                    tone = TvButtonTone.Ghost,
                    onClick = onDismiss
                )
                TvActionButton(
                    text = "Войти",
                    tone = TvButtonTone.Primary,
                    onClick = { onSubmit(tokenInput.trim()) }
                )
            }
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    @Composable
    private fun PassportOAuthModal(
        onTokenFound: (String) -> Unit,
        onDismiss: () -> Unit
    ) {
        val palette = LocalOpenStationPalette.current
        var containerSize by remember { mutableStateOf(IntSize(960, 540)) }
        var cursorEnabled by remember { mutableStateOf(true) }
        var cursorX by mutableFloatStateOf(480f)
        var cursorY by mutableFloatStateOf(270f)
        var downTime by remember { mutableLongStateOf(0L) }
        var webViewRef by remember { mutableStateOf<WebView?>(null) }

        DisposableEffect(Unit) {
            onDispose {
                runCatching {
                    webViewRef?.stopLoading()
                    webViewRef?.destroy()
                }
                webViewRef = null
            }
        }

        val rootFocus = remember { FocusRequester() }
        LaunchedEffect(Unit) {
            runCatching { rootFocus.requestFocus() }
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xFF0B0F17))
                .focusRequester(rootFocus)
                .onSizeChanged { size ->
                    if (size.width > 0 && size.height > 0 && size != containerSize) {
                        containerSize = size
                        cursorX = size.width * 0.5f
                        cursorY = size.height * 0.5f
                    }
                }
                .onPreviewKeyEvent { ev ->
                    val native = ev.nativeKeyEvent
                    val keyCode = native.keyCode
                    val act = native.action
                    if (keyCode == KeyEvent.KEYCODE_BACK && act == KeyEvent.ACTION_UP) {
                        onDismiss()
                        return@onPreviewKeyEvent true
                    }
                    if (keyCode == KeyEvent.KEYCODE_MENU && act == KeyEvent.ACTION_DOWN && native.repeatCount == 0) {
                        cursorEnabled = !cursorEnabled
                        Toast.makeText(
                            this@YandexMusicActivity,
                            if (cursorEnabled) "Курсор: ВКЛ" else "Режим ввода: ВКЛ",
                            Toast.LENGTH_SHORT
                        ).show()
                        return@onPreviewKeyEvent true
                    }
                    if (cursorEnabled) {
                        val w = max(1f, containerSize.width.toFloat())
                        val h = max(1f, containerSize.height.toFloat())
                        val step = when {
                            native.repeatCount > 2 -> 42f
                            native.repeatCount > 0 -> 26f
                            else -> 16f
                        }
                        when (keyCode) {
                            KeyEvent.KEYCODE_DPAD_LEFT -> {
                                if (act == KeyEvent.ACTION_DOWN) cursorX = max(4f, cursorX - step)
                                return@onPreviewKeyEvent true
                            }
                            KeyEvent.KEYCODE_DPAD_RIGHT -> {
                                if (act == KeyEvent.ACTION_DOWN) cursorX = min(w - 4f, cursorX + step)
                                return@onPreviewKeyEvent true
                            }
                            KeyEvent.KEYCODE_DPAD_UP -> {
                                if (act == KeyEvent.ACTION_DOWN) cursorY = max(4f, cursorY - step)
                                return@onPreviewKeyEvent true
                            }
                            KeyEvent.KEYCODE_DPAD_DOWN -> {
                                if (act == KeyEvent.ACTION_DOWN) cursorY = min(h - 4f, cursorY + step)
                                return@onPreviewKeyEvent true
                            }
                            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
                                val wv = webViewRef
                                if (wv != null) {
                                    if (act == KeyEvent.ACTION_DOWN && native.repeatCount == 0) {
                                        downTime = SystemClock.uptimeMillis()
                                        val motion = MotionEvent.obtain(downTime, downTime, MotionEvent.ACTION_DOWN, cursorX, cursorY, 0)
                                        wv.dispatchTouchEvent(motion)
                                        motion.recycle()
                                    } else if (act == KeyEvent.ACTION_UP) {
                                        val motion = MotionEvent.obtain(downTime, SystemClock.uptimeMillis(), MotionEvent.ACTION_UP, cursorX, cursorY, 0)
                                        wv.dispatchTouchEvent(motion)
                                        motion.recycle()
                                    }
                                }
                                return@onPreviewKeyEvent true
                            }
                        }
                    }
                    false
                }
        ) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    WebView(ctx).apply {
                        val cm = CookieManager.getInstance()
                        cm.setAcceptCookie(true)
                        cm.setAcceptThirdPartyCookies(this, true)
                        setInitialScale(66)
                        settings.apply {
                            javaScriptEnabled = true
                            domStorageEnabled = true
                            databaseEnabled = true
                            useWideViewPort = true
                            loadWithOverviewMode = true
                            setSupportZoom(true)
                            builtInZoomControls = true
                            displayZoomControls = false
                            textZoom = 78
                        }
                        fun tryExtractToken(urlStr: String?): Boolean {
                            if (urlStr.isNullOrBlank()) return false
                            if (urlStr.contains("access_token=")) {
                                val tok = YandexMusicApi.normalizeOAuthToken(urlStr)
                                if (tok.isNotEmpty()) {
                                    runCatching { CookieManager.getInstance().flush() }
                                    onTokenFound(tok)
                                    return true
                                }
                            }
                            return false
                        }
                        webChromeClient = WebChromeClient()
                        webViewClient = object : WebViewClient() {
                            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                                val u = request?.url?.toString() ?: return false
                                if (tryExtractToken(u)) return true
                                return u.lowercase().startsWith(YandexMusicApi.OAUTH_REDIRECT_PREFIX)
                            }

                            @Deprecated("Deprecated in Java")
                            override fun shouldOverrideUrlLoading(view: WebView?, url: String?): Boolean {
                                if (tryExtractToken(url)) return true
                                return url?.lowercase()?.startsWith(YandexMusicApi.OAUTH_REDIRECT_PREFIX) == true
                            }

                            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                                super.onPageStarted(view, url, favicon)
                                tryExtractToken(url)
                            }

                            override fun onPageFinished(view: WebView?, url: String?) {
                                super.onPageFinished(view, url)
                                tryExtractToken(url)
                                view?.evaluateJavascript(
                                    "(function(){try{var m=document.querySelector('meta[name=viewport]');if(!m){m=document.createElement('meta');m.name='viewport';document.head.appendChild(m);}m.content='width=1120,initial-scale=0.66,minimum-scale=0.4,maximum-scale=2.0,user-scalable=yes';if(!window.__osZoom){window.__osZoom=0.76;}document.documentElement.style.zoom=String(window.__osZoom);}catch(e){}})();",
                                    null
                                )
                            }
                        }
                        webViewRef = this
                        loadUrl(YandexMusicApi.OAUTH_AUTHORIZE_URL)
                    }
                }
            )

            // Virtual D-pad cursor
            if (cursorEnabled) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    drawCircle(
                        color = Color(0xCCE8C686),
                        radius = 14f,
                        center = Offset(cursorX, cursorY),
                        style = Stroke(width = 4f)
                    )
                    drawCircle(
                        color = Color.White,
                        radius = 5f,
                        center = Offset(cursorX, cursorY)
                    )
                }
            }

            // Top overlay toolbar
            Surface(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(16.dp),
                shape = RoundedCornerShape(14.dp),
                colors = SurfaceDefaults.colors(containerColor = palette.surface1),
                border = Border(BorderStroke(1.dp, palette.border))
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = if (cursorEnabled) "MENU: курсор ВКЛ · BACK: закрыть" else "MENU: ввод ВКЛ · BACK: закрыть",
                        style = MaterialTheme.typography.labelMedium,
                        color = palette.textSecondary
                    )
                    TvActionButton(
                        text = "−",
                        tone = TvButtonTone.Secondary,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                        onClick = {
                            webViewRef?.evaluateJavascript(
                                "(function(){window.__osZoom=Math.max(0.45,(window.__osZoom||0.76)-0.1);document.documentElement.style.zoom=String(window.__osZoom);})();",
                                null
                            )
                        },
                        leading = {
                            Icon(Icons.Rounded.ZoomOut, contentDescription = "Уменьшить", modifier = Modifier.size(16.dp))
                        }
                    )
                    TvActionButton(
                        text = "+",
                        tone = TvButtonTone.Secondary,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                        onClick = {
                            webViewRef?.evaluateJavascript(
                                "(function(){window.__osZoom=Math.min(1.3,(window.__osZoom||0.76)+0.1);document.documentElement.style.zoom=String(window.__osZoom);})();",
                                null
                            )
                        },
                        leading = {
                            Icon(Icons.Rounded.ZoomIn, contentDescription = "Увеличить", modifier = Modifier.size(16.dp))
                        }
                    )
                    TvActionButton(
                        text = "Закрыть",
                        tone = TvButtonTone.Danger,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        onClick = onDismiss,
                        leading = {
                            Icon(Icons.Rounded.Close, contentDescription = null, modifier = Modifier.size(16.dp))
                        }
                    )
                }
            }
        }
    }

    private fun switchTab(tab: String) {
        activeTab = tab
        when (tab) {
            "collection" -> loadCollection()
            "auth" -> updateWebQrInfo()
        }
    }

    private fun startMyWave(moodKey: String) {
        val p = player()
        if (p != null) {
            p.playMyWave(moodKey, "", openUiOnAuthNeeded = false)
        } else {
            sendServiceCmd("play_my_wave") { putExtra("mood", moodKey) }
        }
        switchTab("wave")
    }

    private fun doPlayerAction(act: String) {
        val svc = StationAudioService.instance
        if (svc != null) {
            svc.dispatchMusicAction(act)
        } else {
            sendServiceCmd("action") { putExtra("action", act) }
        }
    }

    private fun performSearch() {
        val q = searchQuery.trim()
        if (q.isEmpty()) return
        searchStatus = "Ищем «$q»..."
        searchTracks = emptyList()
        thread(isDaemon = true) {
            try {
                val api = player()?.api ?: YandexMusicApi(this)
                val res = api.searchTracks(q, limit = 30)
                handler.post {
                    if (isFinishing || isDestroyed) return@post
                    searchTracks = res
                    searchStatus = if (res.isEmpty()) "По запросу «$q» ничего не найдено" else "Найдено треков: ${res.size}"
                }
            } catch (t: Throwable) {
                handler.post {
                    if (!isFinishing && !isDestroyed) {
                        searchStatus = "Ошибка поиска: ${t.message}"
                    }
                }
            }
        }
    }

    private fun loadCollection() {
        val requestedMode = collectionMode
        val requestId = ++collectionRequestId
        collectionStatus = when (requestedMode) {
            "chart" -> "Загружаем Чарт..."
            "playlists" -> "Загружаем ваши плейлисты..."
            else -> "Загружаем «Мне нравится»..."
        }
        collectionTracks = emptyList()
        userPlaylists = emptyList()

        if (requestedMode == "playlists") {
            loadPlaylists(requestId)
            return
        }

        thread(isDaemon = true) {
            try {
                val api = player()?.api ?: YandexMusicApi(this)
                val tracks: List<YmTrack>
                val title: String
                if (requestedMode == "chart") {
                    val pair = api.getChartTracks()
                    title = "${pair.first} (${pair.second.size} треков)"
                    tracks = pair.second
                } else {
                    if (!api.hasToken()) {
                        handler.post {
                            if (requestId != collectionRequestId) return@post
                            collectionTracks = emptyList()
                            collectionStatus = "Войдите в аккаунт во вкладке «Вход», чтобы видеть «Мне нравится» (или откройте Топ Чарт)."
                        }
                        return@thread
                    }
                    var acct = api.getCachedAccount()
                    if (!acct.loggedIn) acct = api.refreshAccount()
                    val collection = api.getLikedCollection(acct.uid)
                    tracks = collection.tracks
                    title = when {
                        collection.total == 0 -> "Список «Мне нравится» пуст"
                        collection.total == null -> "Загружено треков: ${tracks.size}"
                        collection.total == tracks.size -> "Мне нравится · ${collection.total} треков"
                        else -> "Всего: ${collection.total} · загружено: ${tracks.size}"
                    }
                }
                handler.post {
                    if (requestId != collectionRequestId) return@post
                    collectionTracks = tracks
                    collectionStatus = title
                }
            } catch (t: Throwable) {
                handler.post {
                    if (requestId != collectionRequestId) return@post
                    collectionStatus = "Ошибка: ${t.message}"
                }
            }
        }
    }

    private fun loadPlaylists(requestId: Int) {
        thread(isDaemon = true) {
            try {
                val api = player()?.api ?: YandexMusicApi(this)
                if (!api.hasToken()) {
                    handler.post {
                        if (requestId != collectionRequestId) return@post
                        collectionStatus = "Войдите в аккаунт во вкладке «Вход», чтобы видеть свои плейлисты."
                    }
                    return@thread
                }
                var acct = api.getCachedAccount()
                if (!acct.loggedIn) acct = api.refreshAccount()
                val lists = api.getUserPlaylists(acct.uid)
                handler.post {
                    if (requestId != collectionRequestId) return@post
                    userPlaylists = lists
                    collectionStatus = if (lists.isEmpty()) "Плейлистов пока нет" else "Ваши плейлисты · ${lists.size}"
                }
            } catch (t: Throwable) {
                handler.post {
                    if (requestId != collectionRequestId) return@post
                    collectionStatus = "Ошибка: ${t.message}"
                }
            }
        }
    }

    private fun playUserPlaylist(pl: YandexMusicApi.YmPlaylistInfo) {
        collectionStatus = "Загружаем «${pl.title}»..."
        val api = player()?.api ?: YandexMusicApi(this)
        thread(isDaemon = true) {
            val tracks = try {
                api.getPlaylistTracks(pl.uid, pl.kind)
            } catch (_: Throwable) {
                emptyList()
            }
            handler.post {
                if (tracks.isEmpty()) {
                    collectionStatus = "В плейлисте «${pl.title}» нет доступных треков"
                } else {
                    player()?.playTrackList(tracks, 0, "playlist", pl.title)
                    switchTab("wave")
                }
            }
        }
    }

    private fun updateWebQrInfo() {
        val ip = LocalNetworkAddress.find(this)
        val url = SetupAddress.webUrl(ip)
        webQrUrl = url
        if (url == null) {
            webQrBitmap = null
        } else {
            val px = (92 * resources.displayMetrics.density).toInt().coerceAtLeast(92)
            webQrBitmap = QrGenerator.generateBitmap(url, px)?.asImageBitmap()
        }
    }

    private fun formatMs(ms: Long): String {
        val tot = max(0L, ms / 1000L)
        val m = tot / 60L
        val s = tot % 60L
        return "%d:%02d".format(m, s)
    }
}
