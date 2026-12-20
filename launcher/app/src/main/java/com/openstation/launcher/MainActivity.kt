package com.openstation.launcher

import android.Manifest
import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.view.GestureDetector
import android.view.KeyEvent
import android.view.MotionEvent
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import com.openstation.launcher.market.MarketInstaller
import com.openstation.launcher.market.MarketPrefs
import com.openstation.launcher.music.YandexMusicApi
import com.openstation.launcher.music.YandexMusicPlayer
import com.openstation.launcher.music.YmPlayerSnapshot
import com.openstation.launcher.music.YmTrack
import com.openstation.launcher.station.FavoriteAppsPolicy
import com.openstation.launcher.station.HomeRssItem
import com.openstation.launcher.station.HomeRssPolicy
import com.openstation.launcher.station.OtaUiGuard
import com.openstation.launcher.station.RssFeedSnapshot
import com.openstation.launcher.station.ScreensaverIdlePolicy
import com.openstation.launcher.station.ScreensaverScenes
import com.openstation.launcher.station.StationAppsPolicy
import com.openstation.launcher.station.StationCapabilities
import com.openstation.launcher.station.TvChannelShelf
import com.openstation.launcher.station.TvChannelsRepository
import com.openstation.launcher.station.TvRecommendationItem
import com.openstation.launcher.ui.components.ScreensaverModal
import com.openstation.launcher.ui.components.TimersModal
import com.openstation.launcher.ui.components.TimersModalState
import com.openstation.launcher.ui.components.TvScreenBackground
import com.openstation.launcher.ui.components.WeatherOverlayData
import com.openstation.launcher.ui.components.WeatherOverlayModal
import com.openstation.launcher.ui.home.AllAppsScreen
import com.openstation.launcher.ui.home.AppContextMenuModal
import com.openstation.launcher.ui.home.AppInfoModal
import com.openstation.launcher.ui.home.AppsDrawerOverlay
import com.openstation.launcher.ui.home.AssistantPersonaModal
import com.openstation.launcher.ui.home.AssistantSettingsScreen
import com.openstation.launcher.ui.home.BlindControlsModal
import com.openstation.launcher.ui.home.FullAudioPlayerScreen
import com.openstation.launcher.ui.home.HOME_VISUALIZER_STYLES
import com.openstation.launcher.ui.home.HiddenAppsModal
import com.openstation.launcher.ui.home.HomeAliceScreen
import com.openstation.launcher.ui.home.HomeAppEntry
import com.openstation.launcher.ui.home.HomeAssistantDock
import com.openstation.launcher.ui.home.HomeCustomizationModal
import com.openstation.launcher.ui.home.HomeImeStatus
import com.openstation.launcher.ui.home.HomeModal
import com.openstation.launcher.ui.home.HomeMusicScreen
import com.openstation.launcher.ui.home.HomePageOrder
import com.openstation.launcher.ui.home.HomePlaylistItem
import com.openstation.launcher.ui.home.HomePluginItem
import com.openstation.launcher.ui.home.HomeRadioStationItem
import com.openstation.launcher.ui.home.HomeSubScreen
import com.openstation.launcher.ui.home.HomeTopBar
import com.openstation.launcher.ui.home.HomeUiState
import com.openstation.launcher.ui.home.HomeWidgetsConfig
import com.openstation.launcher.ui.home.KeyboardImeModal
import com.openstation.launcher.ui.home.OtaUpdateModal
import com.openstation.launcher.ui.home.PluginDetailsModal
import com.openstation.launcher.ui.home.RssArticleModal
import com.openstation.launcher.ui.home.RssReaderModal
import com.openstation.launcher.ui.home.SettingsScreen
import com.openstation.launcher.ui.home.SettingsTab
import com.openstation.launcher.ui.home.StationSettingsModal
import com.openstation.launcher.ui.home.WebRemoteQrModal
import com.openstation.launcher.ui.home.homeLiveCommandReplyLabel
import com.openstation.launcher.ui.home.homeLocalReplyVoiceLabel
import com.openstation.launcher.ui.home.homeRoutingLabel
import com.openstation.launcher.ui.overlay.AliceOrbFrames
import com.openstation.launcher.ui.overlay.LiveOrbState
import com.openstation.launcher.ui.overlay.MiscRepairDialogHelper
import com.openstation.launcher.ui.overlay.MiscRepairModal
import com.openstation.launcher.ui.theme.LiquidGlassKit
import com.openstation.launcher.ui.theme.OpenStationTvTheme
import com.openstation.launcher.util.LocalNetworkAddress
import com.openstation.launcher.util.registerReceiverCompat
import com.openstation.launcher.voice.AssistantPersonalities
import org.json.JSONArray
import org.json.JSONObject
import java.lang.ref.WeakReference
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlin.math.abs
import kotlin.math.roundToInt

class MainActivity : ComponentActivity() {

    companion object {
        private const val PKG_OPENSTATION_APPS = StationAppsPolicy.PKG_OPENSTATION_APPS
        private const val PKG_YANDEX_MUSIC = StationAppsPolicy.PKG_YANDEX_MUSIC
        private const val PKG_RADIO = StationAppsPolicy.PKG_RADIO

        @Volatile
        private var activeInstance: WeakReference<MainActivity>? = null

        fun showWeatherOverlay(temp: Int, condition: String, conditionText: String, city: String) {
            val act = activeInstance?.get() ?: return
            act.runOnUiThread {
                if (act.isDestroyed || act.isFinishing) return@runOnUiThread
                act.weatherOverlayData = WeatherOverlayData(
                    visible = true,
                    temp = temp,
                    condition = condition,
                    conditionText = conditionText,
                    city = city
                )
            }
        }

        fun refreshPanelFromService(theme: String) {
            val act = activeInstance?.get() ?: return
            act.runOnUiThread {
                if (act.isDestroyed || act.isFinishing) return@runOnUiThread
                if (act.uiState.activeModal == HomeModal.HOME_CUSTOMIZATION) {
                    act.uiState = act.uiState.copy(activeModal = HomeModal.NONE)
                }
                if (theme != LiquidGlassKit.currentThemeId) {
                    act.applyWallpaperTheme(theme, persist = false)
                }
                act.loadWidgetsPrefs()
                act.loadScreensaverPrefs()
                act.syncRemoteStatusToUi()
                act.loadAndRenderApps()
            }
        }

        fun refreshAppsFromService() {
            val act = activeInstance?.get() ?: return
            act.runOnUiThread {
                act.loadAndRenderApps()
            }
        }

        fun triggerStartupShow() {
            val act = activeInstance?.get() ?: return
            act.runOnUiThread {
                act.runStartupOrbShow()
            }
        }

        fun refreshRssFromService() {
            val act = activeInstance?.get() ?: return
            act.runOnUiThread {
                if (act.isDestroyed || act.isFinishing) return@runOnUiThread
                act.refreshRssAsync()
            }
        }
    }

    private val handler = Handler(Looper.getMainLooper())
    private val miscRepairHelper by lazy { MiscRepairDialogHelper(this, handler) }

    private var uiState by mutableStateOf(HomeUiState())
    private var timersModalState by mutableStateOf(TimersModalState())
    private var weatherOverlayData by mutableStateOf(WeatherOverlayData())
    private var screensaverOpen by mutableStateOf(false)
    private var activityResumed by mutableStateOf(false)
    private var infoOpenedFromContextMenu = false
    private var eqWidgetAdjusting = false

    private var lastTouchEqEditMs = 0L
    private val eqBandsBuffer = floatArrayOf(1f, 1.5f, 1f, 0.5f, 0f, 0f, 0.5f, 1f, 1.5f, 1.5f)
    private val pendingEqPushRunnable = Runnable {
        val body = JSONObject()
            .put("preset", uiState.eqPreset)
            .put("bassBoost", uiState.bassBoost)
            .put("bands", JSONArray().apply { eqBandsBuffer.forEach { put(it.toDouble()) } })
            .toString()
        postAsync("http://127.0.0.1:8080/api/audio/eq", body)
    }

    private val orbFocusRequester = FocusRequester()
    private val musicPlayPauseFocusRequester = FocusRequester()
    private val stationFirstFocusRequester = FocusRequester()

    private lateinit var swipeDetector: GestureDetector

    // Cover artwork loader
    private var lastHomeCoverUrl = ""
    private var homeCoverLoading = false
    private var homeCoverGeneration = 0
    private var homeCoverRetryAfterMs = 0L
    private val homeArtworkApi by lazy { YandexMusicApi(applicationContext) }
    private val homeCoverExecutor = ThreadPoolExecutor(1, 1, 0L, TimeUnit.MILLISECONDS, LinkedBlockingQueue()) { work ->
        Thread(work, "music-artwork").apply { isDaemon = true }
    }

    // Live polling & system state
    @Volatile private var daemonOnline = false
    @Volatile private var cachedAppsJson = ""
    @Volatile private var cachedLocalIp = "127.0.0.1"
    @Volatile private var lastIpDetectMs = 0L
    @Volatile private var lastRssPollMs = 0L
    @Volatile private var bootRevealStarted = false
    private var setupCompletedState: Boolean? = null
    private var wizardAutoOpenedThisRun = false
    private var stalePostOtaDismissedThisRun = false
    private var appInfoOriginModal: HomeModal = HomeModal.NONE
    private var hiddenAppsOriginModal: HomeModal = HomeModal.HOME_CUSTOMIZATION
    private var userPickedMusicTab = false

    private val ruLocale = Locale("ru")
    private val timeFmt by lazy { SimpleDateFormat("HH:mm", Locale.getDefault()) }
    private val fullDateFmt by lazy { SimpleDateFormat("EEEE, d MMMM yyyy", ruLocale) }
    private val shortDateFmt by lazy { SimpleDateFormat("EEE, d MMM", ruLocale) }
    private val clockDate = Date()

    private val orbStateListener = LiveOrbState.StateListener {
        syncOrbStateToUi()
    }

    private val saverIdleRunnable = Runnable {
        if (!screensaverOpen) {
            val blocked = uiState.activeModal != HomeModal.NONE ||
                weatherOverlayData.visible ||
                LiveOrbState.assistantState in setOf("connecting", "listening", "thinking", "speaking")
            if (blocked) {
                scheduleScreensaver()
            } else {
                openScreensaver()
            }
        }
    }

    private val pkgReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            loadAndRenderApps()
            refreshTvShelvesAsync()
        }
    }

    private val musicStateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val raw = intent?.getStringExtra(YandexMusicPlayer.EXTRA_SNAPSHOT_JSON) ?: return
            try {
                renderMusicSnapshot(YmPlayerSnapshot.fromJson(JSONObject(raw)))
            } catch (_: Throwable) {}
        }
    }

    private val clockRunnable = object : Runnable {
        override fun run() {
            updateClock()
            handler.postDelayed(this, 10_000L)
        }
    }

    private val clockReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            updateClock()
        }
    }

    private val pollRunnable = object : Runnable {
        override fun run() {
            pollDaemonStatus()
            val active = (uiState.assistantState != "idle") ||
                (LiveOrbState.assistantState != "idle") ||
                uiState.musicSnap.playing ||
                (uiState.currentPage == 2)
            handler.postDelayed(this, if (active) 2000L else 5000L)
        }
    }

    private val otaPollRunnable = object : Runnable {
        override fun run() {
            if (uiState.activeModal != HomeModal.OTA_UPDATE) return
            thread(isDaemon = true) {
                try {
                    val conn = (URL("http://127.0.0.1:8080/api/ota/status").openConnection() as HttpURLConnection).apply {
                        connectTimeout = 900
                        readTimeout = 1200
                    }
                    if (conn.responseCode == 200) {
                        val txt = conn.inputStream.bufferedReader().use { it.readText() }
                        val obj = JSONObject(txt)
                        handler.post { applyOtaUi(obj) }
                    }
                    conn.disconnect()
                } catch (_: Throwable) {}
            }
            handler.postDelayed(this, 1000L)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        activeInstance = WeakReference(this)
        LiquidGlassKit.ensureInitialized(this)

        val requiredPermissions = mutableListOf(Manifest.permission.RECORD_AUDIO)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            requiredPermissions.add(Manifest.permission.BLUETOOTH_CONNECT)
            requiredPermissions.add(Manifest.permission.BLUETOOTH_SCAN)
        }
        val missing = requiredPermissions.filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
        if (missing.isNotEmpty()) requestPermissions(missing.toTypedArray(), 101)

        StationAudioService.ensureStarted(this)
        AliceOrbFrames.preloadAsync(this)

        swipeDetector = GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onFling(
                e1: MotionEvent?,
                e2: MotionEvent,
                velocityX: Float,
                velocityY: Float
            ): Boolean {
                if (e1 == null || uiState.activeModal != HomeModal.NONE || screensaverOpen) return false
                val dx = e2.x - e1.x
                val dy = e2.y - e1.y
                if (abs(dx) > 120f && abs(dx) > abs(dy) * 1.35f && abs(velocityX) > 250f) {
                    val next = HomePageOrder.adjacent(uiState.currentPage, if (dx < 0) 1 else -1)
                    if (next != null) {
                        switchToPage(next)
                        return true
                    }
                }
                return false
            }
        })

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                handleBackAction()
            }
        })

        uiState = uiState.copy(themeId = LiquidGlassKit.loadSavedThemeId(this))
        loadWidgetsPrefs()
        loadScreensaverPrefs()
        loadAndRenderApps()
        refreshTvShelvesAsync()
        updateNetworkHeader()
        updateClock()
        refreshMusicSnapshotFromService()
        refreshMusicProviderAsync()
        refreshRadioStationsPreviewAsync()
        refreshYmPlaylistsAsync()
        syncOrbStateToUi()
        refreshPluginsAsync()
        refreshRssAsync()
        startBootRevealFlow()

        setContent {
            OpenStationTvTheme(themeId = uiState.themeId) {
                TvScreenBackground(themeId = uiState.themeId, showArtwork = true) {
                    val state = uiState
                    val animateOrb = activityResumed && !screensaverOpen && state.activeModal == HomeModal.NONE

                    Column(modifier = Modifier.fillMaxSize()) {
                        HomeTopBar(
                            state = state,
                            onSelectPage = { switchToPage(it) },
                            onOpenWeather = { openWeatherOrHint() },
                            onOpenAssistantTab = { switchToPage(2) },
                            onToggleSettings = {
                                if (uiState.subScreen == HomeSubScreen.SETTINGS) {
                                    uiState = uiState.copy(subScreen = HomeSubScreen.NONE)
                                } else {
                                    refreshTvShelvesAsync()
                                    refreshPluginsAsync()
                                    updateNetworkHeader(force = true)
                                    uiState = uiState.copy(
                                        subScreen = HomeSubScreen.SETTINGS,
                                        activeModal = HomeModal.NONE,
                                        reorderingPkg = null
                                    )
                                }
                            }
                        )

                        Box(modifier = Modifier.weight(1f)) {
                            Crossfade(
                                targetState = state.currentPage to state.subScreen,
                                animationSpec = tween(220),
                                label = "HomePages"
                            ) { (page, subScreen) ->
                                when {
                                    subScreen == HomeSubScreen.SETTINGS -> SettingsScreen(
                                        state = state,
                                        onSelectTab = { tab -> uiState = uiState.copy(settingsTab = tab) },
                                        onBack = { uiState = uiState.copy(subScreen = HomeSubScreen.NONE) },
                                        onOpenOtaDialog = { openOtaModal() },
                                        onOpenWebRemoteQr = {
                                            uiState = uiState.copy(activeModal = HomeModal.WEB_REMOTE_QR)
                                        },
                                        onOpenTimers = { openTimersModal() },
                                        onOpenWizard = { openSetupWizard(manual = true) },
                                        onOpenMiscRepair = { miscRepairHelper.showManual() },
                                        onOpenAndroidSettings = { launchPackageName("com.android.tv.settings") },
                                        onCycleSaverMinutes = { cycleScreensaverMinutes() },
                                        onCycleSaverScene = { cycleScreensaverScene() },
                                        onOpenScreensaverNow = { openScreensaver() },
                                        onSelectTheme = { themeId ->
                                            applyWallpaperTheme(themeId, persist = true)
                                            val title = LiquidGlassKit.THEMES.firstOrNull { it.id == themeId }?.title ?: themeId
                                            Toast.makeText(this@MainActivity, "Обои: $title", Toast.LENGTH_SHORT).show()
                                        },
                                        onToggleWidget = { toggleWidgetPref(it) },
                                        onToggleTvChannel = { key, enabled -> toggleTvChannelShelf(key, enabled) },
                                        onRefreshTvChannels = { refreshTvProvidersNow() },
                                        onOpenAllApps = {
                                            uiState = uiState.copy(
                                                currentPage = 0,
                                                subScreen = HomeSubScreen.ALL_APPS,
                                                reorderingPkg = null
                                            )
                                        },
                                        onOpenHiddenApps = {
                                            hiddenAppsOriginModal = HomeModal.NONE
                                            uiState = uiState.copy(activeModal = HomeModal.HIDDEN_APPS)
                                        },
                                        onOpenMarket = { launchMarket() },
                                        onCycleRoute = { cycleOutputRoute() },
                                        onCycleEq = { cycleEqPreset() },
                                        onStepEqChannel = { ch, dir -> stepEqChannel(ch, dir) },
                                        onEqAdjustingChanged = { eqWidgetAdjusting = it },
                                        onToggleMute = { toggleMute() },
                                        onCycleRing = { cycleRingMode() },
                                        onCycleVisualizer = { cycleVisualizerStyle() },
                                        onToggleBt = { toggleBtFromWidget() },
                                        onToggleCec = { toggleCec() },
                                        onFindRemote = { findRemoteFromWidget() },
                                        onOpenRemoteSetup = {
                                            startActivity(Intent(this@MainActivity, RemoteSetupActivity::class.java))
                                        },
                                        onOpenKeyboard = { openKeyboardImeModal() },
                                        onCycleRemoteBinding = { field, next -> updateRemoteBinding(field, next) },
                                        onRefreshPlugins = { refreshPluginsAsync() },
                                        onTogglePlugin = { togglePlugin(it) },
                                        onOpenPluginDetails = { plugin ->
                                            uiState = uiState.copy(
                                                selectedPlugin = plugin,
                                                activeModal = HomeModal.PLUGIN_DETAILS
                                            )
                                        }
                                    )
                                    page == 1 && subScreen == HomeSubScreen.FULL_AUDIO_PLAYER -> FullAudioPlayerScreen(
                                        state = state,
                                        onMusicAction = { sendMusicAction(it) },
                                        onPlayQueueIndex = { playQueueIndex(it) },
                                        onCycleEqPreset = { cycleEqPreset() },
                                        onOpenSourceFullActivity = { openFullMusicSourceActivity() },
                                        onBackToMusicSources = {
                                            uiState = uiState.copy(subScreen = HomeSubScreen.NONE)
                                        }
                                    )
                                    page == 1 -> HomeMusicScreen(
                                        state = state,
                                        firstFocusRequester = musicPlayPauseFocusRequester,
                                        onSelectSourceTab = { tab ->
                                            userPickedMusicTab = true
                                            uiState = uiState.copy(musicSourceTab = tab)
                                            when (tab) {
                                                "radio" -> if (state.radioStationsPreview.isEmpty()) refreshRadioStationsPreviewAsync()
                                                "yandex" -> if (state.ymPlaylistsPreview.isEmpty()) refreshYmPlaylistsAsync()
                                                "spotify" -> refreshMusicProviderAsync()
                                            }
                                        },
                                        onMusicAction = { sendMusicAction(it) },
                                        onPlayWaveMood = { playWaveMood(it) },
                                        onPlayLiked = {
                                            StationAudioService.instance?.musicPlayer?.playLikedTracks(openUiOnAuthNeeded = true)
                                                ?: sendMusicServiceCmd("action", "PLAY_LIKED")
                                        },
                                        onPlayChart = {
                                            StationAudioService.instance?.musicPlayer?.playChartTracks()
                                                ?: sendMusicServiceCmd("action", "PLAY_CHART")
                                        },
                                        onPlayPlaylist = { playYmPlaylist(it) },
                                        onPlayQueueIndex = { playQueueIndex(it) },
                                        onPlayRadioStation = { playRadioStationPreview(it) },
                                        onRefreshRadioStations = { refreshRadioStationsPreviewAsync() },
                                        onOpenYandexMusicFull = { tab -> openYandexMusicTab(tab) },
                                        onOpenRadioFull = { launchRadio() },
                                        onOpenSpotifyBuiltIn = { openSpotifyBuiltIn() },
                                        onSetSpotifyDefaultProvider = { setDaemonMusicProvider("spotify") },
                                        onLaunchSpotifyTvApp = { launchSpotifyTvApp() },
                                        onOpenFullAudioPlayer = {
                                            uiState = uiState.copy(subScreen = HomeSubScreen.FULL_AUDIO_PLAYER)
                                        },
                                        onSwitchToHome = { switchToPage(0) }
                                    )
                                    page == 2 -> AssistantSettingsScreen(
                                        state = state,
                                        firstFocusRequester = stationFirstFocusRequester,
                                        animateOrb = animateOrb,
                                        onTriggerAlice = { triggerAlice() },
                                        onToggleEnabled = { toggleAssistantEnabled() },
                                        onToggleMic = { toggleMute() },
                                        onToggleEchoGuard = { toggleEchoGuard() },
                                        onToggleFreeBargeIn = { toggleFreeBargeIn() },
                                        onToggleQuickCommands = { toggleQuickCommands() },
                                        onToggleChime = { toggleAssistantChime() },
                                        onSetRouting = { applyAssistantRouting(it) },
                                        onSetLocalReplyVoice = { applyLocalReplyVoice(it) },
                                        onSetLiveCommandReply = { applyLiveCommandReply(it) },
                                        onSetName = { applyAssistantName(it) },
                                        onSetWakePhrase = { applyWakePhrase(it) },
                                        onSetVoice = { applyAssistantVoice(it) },
                                        onSetPrompt = { applyAssistantPrompt(it) },
                                        onSwitchToHome = { switchToPage(0) }
                                    )
                                    page == 0 && subScreen == HomeSubScreen.ALL_APPS -> AllAppsScreen(
                                        state = state,
                                        onLaunchApp = { launchApp(it) },
                                        onOpenAppContextMenu = { app ->
                                            appInfoOriginModal = HomeModal.NONE
                                            uiState = uiState.copy(
                                                selectedApp = app,
                                                activeModal = HomeModal.APP_CONTEXT_MENU
                                            )
                                        },
                                        onMoveReorderingApp = { moveReorderingApp(it) },
                                        onFinishReorder = { finishReorderMode() },
                                        onOpenCustomization = {
                                            refreshTvShelvesAsync()
                                            uiState = uiState.copy(
                                                reorderingPkg = null,
                                                subScreen = HomeSubScreen.SETTINGS,
                                                settingsTab = SettingsTab.APPEARANCE
                                            )
                                        },
                                        onOpenHiddenApps = {
                                            hiddenAppsOriginModal = HomeModal.NONE
                                            uiState = uiState.copy(
                                                reorderingPkg = null,
                                                activeModal = HomeModal.HIDDEN_APPS
                                            )
                                        },
                                        onOpenMarket = { launchMarket() },
                                        onBackToHome = {
                                            uiState = uiState.copy(
                                                subScreen = HomeSubScreen.NONE,
                                                reorderingPkg = null
                                            )
                                        }
                                    )
                                    else -> HomeAliceScreen(
                                        state = state,
                                        firstFocusRequester = orbFocusRequester,
                                        animateOrb = animateOrb,
                                        onTriggerAlice = { triggerAlice() },
                                        onOpenAllApps = {
                                            uiState = uiState.copy(
                                                subScreen = HomeSubScreen.ALL_APPS,
                                                reorderingPkg = null
                                            )
                                        },
                                        onOpenChannelSettings = {
                                            refreshTvShelvesAsync()
                                            uiState = uiState.copy(
                                                subScreen = HomeSubScreen.SETTINGS,
                                                settingsTab = SettingsTab.APPEARANCE
                                            )
                                        },
                                        onOpenTimers = { openTimersModal() },
                                        onOpenAssistantTab = { switchToPage(2) },
                                        onLaunchApp = { launchApp(it) },
                                        onOpenAppContextMenu = { app ->
                                            appInfoOriginModal = HomeModal.NONE
                                            uiState = uiState.copy(
                                                selectedApp = app,
                                                activeModal = HomeModal.APP_CONTEXT_MENU
                                            )
                                        },
                                        onLaunchRecommendation = { launchTvRecommendation(it) },
                                        onOpenChannelLink = { openTvChannelLink(it) },
                                        onSwitchPage = { switchToPage(it) },
                                        onCycleEqPreset = { cycleEqPreset() },
                                        onStepEqChannel = { ch, dir -> stepEqChannel(ch, dir) },
                                        onEqAdjustingChanged = { eqWidgetAdjusting = it },
                                        onToggleBt = { toggleBtFromWidget() },
                                        onOpenWeather = { openWeatherOrHint() },
                                        onOpenRssReader = {
                                            refreshRssAsync()
                                            uiState = uiState.copy(activeModal = HomeModal.RSS_READER)
                                        },
                                        onFindRemote = { findRemoteFromWidget() }
                                    )
                                }
                            }
                        }
                    }

                    // Persistent Bottom Assistant Dock when assistant is active (except on Assistant page)
                    if (state.assistantState != "idle" &&
                        state.activeModal == HomeModal.NONE &&
                        !(state.currentPage == 2 && state.subScreen == HomeSubScreen.NONE)
                    ) {
                        Box(modifier = Modifier.align(Alignment.BottomCenter)) {
                            HomeAssistantDock(
                                state = state,
                                onTriggerAlice = { triggerAlice() },
                                onGoHomeOrb = { switchToPage(2) }
                            )
                        }
                    }

                    // Active Modals & Overlays
                    when (state.activeModal) {
                        HomeModal.APPS_DRAWER -> AppsDrawerOverlay(
                            state = state,
                            onLaunchApp = { launchApp(it) },
                            onOpenAppContextMenu = { app ->
                                appInfoOriginModal = HomeModal.APPS_DRAWER
                                uiState = uiState.copy(
                                    selectedApp = app,
                                    activeModal = HomeModal.APP_CONTEXT_MENU
                                )
                            },
                            onMoveReorderingApp = { moveReorderingApp(it) },
                            onFinishReorder = { finishReorderMode() },
                            onOpenCustomization = {
                                refreshTvShelvesAsync()
                                uiState = uiState.copy(
                                    reorderingPkg = null,
                                    activeModal = HomeModal.NONE,
                                    subScreen = HomeSubScreen.SETTINGS,
                                    settingsTab = SettingsTab.APPEARANCE
                                )
                            },
                            onOpenHiddenApps = {
                                hiddenAppsOriginModal = HomeModal.APPS_DRAWER
                                uiState = uiState.copy(
                                    reorderingPkg = null,
                                    activeModal = HomeModal.HIDDEN_APPS
                                )
                            },
                            onOpenMarket = {
                                uiState = uiState.copy(activeModal = HomeModal.NONE)
                                launchMarket()
                            },
                            onClose = {
                                uiState = uiState.copy(
                                    reorderingPkg = null,
                                    activeModal = HomeModal.NONE
                                )
                            }
                        )
                        HomeModal.HOME_CUSTOMIZATION -> HomeCustomizationModal(
                            state = state,
                            onCycleSaverMinutes = { cycleScreensaverMinutes() },
                            onCycleSaverScene = { cycleScreensaverScene() },
                            onOpenScreensaverNow = {
                                uiState = uiState.copy(activeModal = HomeModal.NONE)
                                handler.postDelayed({ openScreensaver() }, 120L)
                            },
                            onSelectTheme = { themeId ->
                                applyWallpaperTheme(themeId, persist = true)
                                val title = LiquidGlassKit.THEMES.firstOrNull { it.id == themeId }?.title ?: themeId
                                Toast.makeText(this@MainActivity, "Обои: $title", Toast.LENGTH_SHORT).show()
                            },
                            onToggleWidget = { toggleWidgetPref(it) },
                            onToggleTvChannel = { key, enabled -> toggleTvChannelShelf(key, enabled) },
                            onRefreshTvChannels = { refreshTvProvidersNow() },
                            onOpenHiddenApps = {
                                hiddenAppsOriginModal = HomeModal.HOME_CUSTOMIZATION
                                uiState = uiState.copy(activeModal = HomeModal.HIDDEN_APPS)
                            },
                            onOpenMarket = {
                                uiState = uiState.copy(activeModal = HomeModal.NONE)
                                launchMarket()
                            },
                            onOpenDrawer = {
                                uiState = uiState.copy(
                                    currentPage = 0,
                                    subScreen = HomeSubScreen.ALL_APPS,
                                    activeModal = HomeModal.NONE
                                )
                            },
                            onClose = { uiState = uiState.copy(activeModal = HomeModal.NONE) }
                        )
                        HomeModal.STATION_SETTINGS -> StationSettingsModal(
                            state = state,
                            onCycleRoute = { cycleOutputRoute() },
                            onCycleEq = { cycleEqPreset() },
                            onToggleMute = { toggleMute() },
                            onCycleRing = { cycleRingMode() },
                            onCycleVisualizer = { cycleVisualizerStyle() },
                            onOpenPersona = {
                                uiState = uiState.copy(
                                    currentPage = 2,
                                    subScreen = HomeSubScreen.NONE,
                                    activeModal = HomeModal.NONE
                                )
                            },
                            onOpenTimers = { openTimersModal() },
                            onOpenBlindControls = {
                                uiState = uiState.copy(activeModal = HomeModal.BLIND_CONTROLS)
                            },
                            onOpenRemoteSetup = {
                                uiState = uiState.copy(activeModal = HomeModal.NONE)
                                startActivity(Intent(this@MainActivity, RemoteSetupActivity::class.java))
                            },
                            onOpenKeyboard = { openKeyboardImeModal() },
                            onToggleCec = { toggleCec() },
                            onOpenOta = { openOtaModal() },
                            onOpenWizard = {
                                uiState = uiState.copy(activeModal = HomeModal.NONE)
                                openSetupWizard(manual = true)
                            },
                            onOpenMiscRepair = {
                                uiState = uiState.copy(activeModal = HomeModal.NONE)
                                miscRepairHelper.showManual()
                            },
                            onOpenAndroidSettings = {
                                uiState = uiState.copy(activeModal = HomeModal.NONE)
                                launchPackageName("com.android.tv.settings")
                            },
                            onClose = { uiState = uiState.copy(activeModal = HomeModal.NONE) }
                        )
                        HomeModal.WEB_REMOTE_QR -> WebRemoteQrModal(
                            localIp = state.localIp,
                            onClose = { uiState = uiState.copy(activeModal = HomeModal.NONE) }
                        )
                        HomeModal.ASSISTANT_PERSONA -> AssistantPersonaModal(
                            state = state,
                            onSetName = { applyAssistantName(it) },
                            onSetWakePhrase = { applyWakePhrase(it) },
                            onSetVoice = { applyAssistantVoice(it) },
                            onSetPrompt = { applyAssistantPrompt(it) },
                            onClose = { uiState = uiState.copy(activeModal = HomeModal.NONE) }
                        )
                        HomeModal.BLIND_CONTROLS -> BlindControlsModal(
                            state = state,
                            onToggleEchoGuard = { toggleEchoGuard() },
                            onToggleFreeBargeIn = { toggleFreeBargeIn() },
                            onCycleBinding = { field, next -> updateRemoteBinding(field, next) },
                            onClose = { uiState = uiState.copy(activeModal = HomeModal.NONE) }
                        )
                        HomeModal.KEYBOARD_IME -> KeyboardImeModal(
                            ime = state.imeStatus,
                            onActivateIme = { queryImeStatus(activate = true) },
                            onOpenSystemImeSettings = {
                                uiState = uiState.copy(activeModal = HomeModal.NONE)
                                openSettingsIntent(Settings.ACTION_INPUT_METHOD_SETTINGS, "com.android.tv.settings")
                            },
                            onClose = { uiState = uiState.copy(activeModal = HomeModal.NONE) }
                        )
                        HomeModal.TIMERS -> TimersModal(
                            state = timersModalState,
                            onPost = { path, body ->
                                thread(isDaemon = true) {
                                    httpPostJson("http://127.0.0.1:8080$path", body)
                                    pollDaemonStatus()
                                }
                            },
                            onUpdateAlarmsLocal = { newAlarms ->
                                timersModalState = timersModalState.copy(alarms = newAlarms)
                            },
                            onClose = {
                                timersModalState = timersModalState.copy(visible = false)
                                uiState = uiState.copy(activeModal = HomeModal.NONE)
                            }
                        )
                        HomeModal.APP_CONTEXT_MENU -> {
                            val app = state.selectedApp
                            if (app != null) {
                                AppContextMenuModal(
                                    app = app,
                                    isFavorite = app.pkg in state.favoriteAppPkgs,
                                    onLaunch = { launchApp(it) },
                                    onToggleFavorite = { toggleFavoriteApp(it) },
                                    onStartReorder = { startReorderMode(it) },
                                    onHide = { hideAppPackage(it) },
                                    onUninstall = { uninstallAppEntry(it) },
                                    onOpenSystemDetails = { openAppSystemDetails(it) },
                                    onShowInfo = {
                                        infoOpenedFromContextMenu = true
                                        uiState = uiState.copy(
                                            selectedApp = it,
                                            activeModal = HomeModal.APP_INFO
                                        )
                                    },
                                    onClose = {
                                        val backTo = if (appInfoOriginModal == HomeModal.APPS_DRAWER) {
                                            HomeModal.APPS_DRAWER
                                        } else HomeModal.NONE
                                        appInfoOriginModal = HomeModal.NONE
                                        uiState = uiState.copy(activeModal = backTo)
                                    }
                                )
                            }
                        }
                        HomeModal.APP_INFO -> {
                            val app = state.selectedApp
                            if (app != null) {
                                AppInfoModal(
                                    app = app,
                                    fwVer = state.fwVer,
                                    onOpenSystemDetails = { openAppSystemDetails(it) },
                                    onClose = {
                                        val backTo = if (infoOpenedFromContextMenu) {
                                            infoOpenedFromContextMenu = false
                                            HomeModal.APP_CONTEXT_MENU
                                        } else HomeModal.NONE
                                        uiState = uiState.copy(activeModal = backTo)
                                    }
                                )
                            }
                        }
                        HomeModal.HIDDEN_APPS -> HiddenAppsModal(
                            hiddenPackages = state.hiddenApps,
                            onUnhide = { pkg ->
                                unhideAppPackage(pkg)
                                Toast.makeText(this@MainActivity, "Приложение возвращено в список", Toast.LENGTH_SHORT).show()
                                if (uiState.hiddenApps.isEmpty()) {
                                    uiState = uiState.copy(activeModal = hiddenAppsOriginModal)
                                }
                            },
                            onClose = { uiState = uiState.copy(activeModal = hiddenAppsOriginModal) }
                        )
                        HomeModal.PLUGIN_DETAILS -> {
                            val plugin = state.selectedPlugin
                            if (plugin != null) {
                                PluginDetailsModal(
                                    plugin = plugin,
                                    localIp = state.localIp,
                                    onTogglePlugin = { togglePlugin(it) },
                                    onRunAction = { p, aid, lbl -> runPluginAction(p, aid, lbl) },
                                    onClose = { uiState = uiState.copy(activeModal = HomeModal.NONE) }
                                )
                            }
                        }
                        HomeModal.RSS_READER -> RssReaderModal(
                            items = state.rssItems,
                            refreshing = state.rssRefreshing || state.rssLoading,
                            localIp = state.localIp,
                            enabledSourcesCount = state.rssEnabledSourcesCount,
                            totalSourcesCount = state.rssTotalSourcesCount,
                            onSelectItem = { openRssArticle(it) },
                            onRefresh = { refreshRssNowFromModal() },
                            onOpenPluginSettings = {
                                refreshPluginsAsync()
                                uiState = uiState.copy(
                                    activeModal = HomeModal.NONE,
                                    subScreen = HomeSubScreen.SETTINGS,
                                    settingsTab = SettingsTab.PLUGINS
                                )
                            },
                            onClose = { uiState = uiState.copy(activeModal = HomeModal.NONE) }
                        )
                        HomeModal.RSS_ARTICLE -> {
                            val item = state.selectedRssItem
                            if (item != null) {
                                RssArticleModal(
                                    item = item,
                                    articleText = state.rssArticleText,
                                    loading = state.rssArticleLoading,
                                    error = state.rssArticleError,
                                    onBackToList = {
                                        uiState = uiState.copy(
                                            activeModal = HomeModal.RSS_READER,
                                            selectedRssItem = null,
                                            rssArticleLoading = false,
                                            rssArticleText = "",
                                            rssArticleError = ""
                                        )
                                    },
                                    onRetry = { openRssArticle(item) },
                                    onClose = { closeAllModals() }
                                )
                            }
                        }
                        HomeModal.OTA_UPDATE -> OtaUpdateModal(
                            state = state,
                            onCheckUpdates = {
                                postAsync("http://127.0.0.1:8080/api/ota/check", "{}")
                                Toast.makeText(this@MainActivity, "Проверка GitHub...", Toast.LENGTH_SHORT).show()
                                handler.removeCallbacks(otaPollRunnable)
                                handler.postDelayed(otaPollRunnable, 250L)
                            },
                            onInstallUpdate = { force ->
                                postAsync("http://127.0.0.1:8080/api/ota/install", JSONObject().put("force", force).toString())
                                Toast.makeText(this@MainActivity, "Запуск OTA с GitHub...", Toast.LENGTH_SHORT).show()
                                handler.removeCallbacks(otaPollRunnable)
                                handler.postDelayed(otaPollRunnable, 350L)
                            },
                            onClose = {
                                handler.removeCallbacks(otaPollRunnable)
                                uiState = uiState.copy(activeModal = HomeModal.NONE)
                            }
                        )
                        HomeModal.NONE -> Unit
                    }

                    // Topmost Hardware Repair / Weather / Screensaver Overlays
                    MiscRepairModal(helper = miscRepairHelper)

                    WeatherOverlayModal(
                        data = weatherOverlayData,
                        onDismiss = {
                            weatherOverlayData = weatherOverlayData.copy(visible = false)
                        }
                    )

                    ScreensaverModal(
                        visible = screensaverOpen,
                        musicSnapshot = state.musicSnap,
                        musicCoverBitmap = state.coverBitmap,
                        onDismiss = {
                            screensaverOpen = false
                            scheduleScreensaver()
                        }
                    )
                }
            }
        }

        val pf = IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addAction(Intent.ACTION_PACKAGE_CHANGED)
            addDataScheme("package")
        }
        registerReceiverCompat(pkgReceiver, pf, exported = true)
        try {
            registerReceiverCompat(musicStateReceiver, IntentFilter(YandexMusicPlayer.ACTION_MUSIC_STATE), exported = false)
        } catch (_: Throwable) {}
        try {
            val tf = IntentFilter().apply {
                addAction(Intent.ACTION_TIME_TICK)
                addAction(Intent.ACTION_TIME_CHANGED)
                addAction(Intent.ACTION_TIMEZONE_CHANGED)
            }
            registerReceiverCompat(clockReceiver, tf, exported = true)
        } catch (_: Throwable) {}
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.getBooleanExtra("go_home", false) || intent.hasCategory(Intent.CATEGORY_HOME)) {
            intent.removeExtra("go_home")
            closeAllModals()
            weatherOverlayData = weatherOverlayData.copy(visible = false)
            switchToPage(0)
            handler.post { runCatching { orbFocusRequester.requestFocus() } }
        }
    }

    override fun onResume() {
        super.onResume()
        activityResumed = true
        scheduleScreensaver()
        StationAudioService.setLauncherForegroundState(true)
        StationAudioService.ensureStarted(this)
        LiveOrbState.addListener(orbStateListener)

        val savedWall = LiquidGlassKit.loadSavedThemeId(this)
        if (savedWall != uiState.themeId) {
            applyWallpaperTheme(savedWall, persist = false)
        }
        if (intent?.getBooleanExtra("go_home", false) == true) {
            intent.removeExtra("go_home")
            closeAllModals()
            switchToPage(0)
        }

        updateNetworkHeader()
        updateClock()
        loadAndRenderApps()
        refreshTvShelvesAsync()
        refreshMusicSnapshotFromService()
        refreshMusicProviderAsync()
        refreshYmPlaylistsAsync()
        syncOrbStateToUi()
        syncRemoteStatusToUi()
        refreshRssAsync()

        handler.removeCallbacks(clockRunnable)
        handler.removeCallbacks(pollRunnable)
        handler.post(clockRunnable)
        handler.post(pollRunnable)
    }

    override fun onPause() {
        activityResumed = false
        handler.removeCallbacks(saverIdleRunnable)
        LiveOrbState.removeListener(orbStateListener)
        StationAudioService.setLauncherForegroundState(false)
        handler.removeCallbacks(clockRunnable)
        handler.removeCallbacks(pollRunnable)
        handler.removeCallbacks(otaPollRunnable)
        super.onPause()
    }

    override fun onDestroy() {
        if (activeInstance?.get() === this) activeInstance = null
        handler.removeCallbacksAndMessages(null)
        LiveOrbState.removeListener(orbStateListener)
        homeCoverGeneration++
        homeCoverExecutor.shutdownNow()
        miscRepairHelper.dismissIfShowing()
        try { unregisterReceiver(pkgReceiver) } catch (_: Throwable) {}
        try { unregisterReceiver(musicStateReceiver) } catch (_: Throwable) {}
        try { unregisterReceiver(clockReceiver) } catch (_: Throwable) {}
        super.onDestroy()
    }

    override fun dispatchTouchEvent(ev: MotionEvent?): Boolean {
        if (ev?.action == MotionEvent.ACTION_DOWN) scheduleScreensaver()
        if (ev != null && swipeDetector.onTouchEvent(ev)) return true
        return super.dispatchTouchEvent(ev)
    }

    @SuppressLint("RestrictedApi")
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN) scheduleScreensaver()

        if (event.keyCode == KeyEvent.KEYCODE_HOME && event.action == KeyEvent.ACTION_DOWN) {
            closeAllModals()
            weatherOverlayData = weatherOverlayData.copy(visible = false)
            screensaverOpen = false
            switchToPage(0)
            handler.post { runCatching { orbFocusRequester.requestFocus() } }
            return true
        }

        if (event.action == KeyEvent.ACTION_DOWN &&
            !screensaverOpen &&
            !weatherOverlayData.visible &&
            uiState.activeModal == HomeModal.NONE &&
            uiState.subScreen == HomeSubScreen.NONE &&
            uiState.reorderingPkg == null
        ) {
            when (event.keyCode) {
                KeyEvent.KEYCODE_CHANNEL_UP, KeyEvent.KEYCODE_PAGE_DOWN -> {
                    HomePageOrder.adjacent(uiState.currentPage, 1)?.let { switchToPage(it); return true }
                }
                KeyEvent.KEYCODE_CHANNEL_DOWN, KeyEvent.KEYCODE_PAGE_UP -> {
                    HomePageOrder.adjacent(uiState.currentPage, -1)?.let { switchToPage(it); return true }
                }
            }
        }
        return super.dispatchKeyEvent(event)
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (keyCode == KeyEvent.KEYCODE_MENU || keyCode == KeyEvent.KEYCODE_INFO) {
            loadAndRenderApps()
            Toast.makeText(this, "Список приложений обновлён", Toast.LENGTH_SHORT).show()
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    private fun handleBackAction() {
        if (weatherOverlayData.visible) {
            weatherOverlayData = weatherOverlayData.copy(visible = false)
            return
        }
        if (screensaverOpen) {
            screensaverOpen = false
            scheduleScreensaver()
            return
        }
        if (uiState.reorderingPkg != null) {
            finishReorderMode()
            return
        }
        when (uiState.activeModal) {
            HomeModal.APP_INFO -> {
                val backTo = if (infoOpenedFromContextMenu) {
                    infoOpenedFromContextMenu = false
                    HomeModal.APP_CONTEXT_MENU
                } else HomeModal.NONE
                uiState = uiState.copy(activeModal = backTo)
            }
            HomeModal.APP_CONTEXT_MENU -> {
                val backTo = if (appInfoOriginModal == HomeModal.APPS_DRAWER) {
                    HomeModal.APPS_DRAWER
                } else HomeModal.NONE
                appInfoOriginModal = HomeModal.NONE
                uiState = uiState.copy(activeModal = backTo)
            }
            HomeModal.HIDDEN_APPS -> {
                uiState = uiState.copy(activeModal = hiddenAppsOriginModal)
            }
            HomeModal.RSS_ARTICLE -> {
                uiState = uiState.copy(
                    activeModal = HomeModal.RSS_READER,
                    selectedRssItem = null,
                    rssArticleLoading = false,
                    rssArticleText = "",
                    rssArticleError = ""
                )
            }
            HomeModal.ASSISTANT_PERSONA,
            HomeModal.BLIND_CONTROLS,
            HomeModal.KEYBOARD_IME -> {
                uiState = uiState.copy(activeModal = HomeModal.NONE)
            }
            HomeModal.TIMERS -> {
                timersModalState = timersModalState.copy(visible = false)
                uiState = uiState.copy(activeModal = HomeModal.NONE)
            }
            HomeModal.OTA_UPDATE -> {
                handler.removeCallbacks(otaPollRunnable)
                uiState = uiState.copy(activeModal = HomeModal.NONE)
            }
            HomeModal.NONE -> {
                if (uiState.subScreen != HomeSubScreen.NONE) {
                    uiState = uiState.copy(subScreen = HomeSubScreen.NONE)
                } else if (uiState.currentPage != 0) {
                    switchToPage(0)
                }
            }
            else -> {
                uiState = uiState.copy(activeModal = HomeModal.NONE)
            }
        }
    }

    private fun closeAllModals() {
        handler.removeCallbacks(otaPollRunnable)
        timersModalState = timersModalState.copy(visible = false)
        appInfoOriginModal = HomeModal.NONE
        infoOpenedFromContextMenu = false
        uiState = uiState.copy(
            reorderingPkg = null,
            activeModal = HomeModal.NONE,
            selectedRssItem = null,
            rssArticleLoading = false,
            rssArticleText = "",
            rssArticleError = ""
        )
    }

    private fun switchToPage(page: Int) {
        val clamped = page.coerceIn(0, 2)
        if (uiState.currentPage == clamped && uiState.subScreen == HomeSubScreen.NONE) return
        uiState = uiState.copy(
            currentPage = clamped,
            subScreen = HomeSubScreen.NONE,
            reorderingPkg = null
        )
        when (clamped) {
            1 -> {
                refreshMusicProviderAsync()
                refreshRadioStationsPreviewAsync()
                refreshYmPlaylistsAsync()
            }
            2 -> {
                refreshPluginsAsync()
                updateNetworkHeader(force = true)
            }
        }
    }

    private fun scheduleScreensaver() {
        handler.removeCallbacks(saverIdleRunnable)
        val minutes = getSharedPreferences("openstation_ui", MODE_PRIVATE)
            .getInt("screensaver_idle_minutes", ScreensaverIdlePolicy.DEFAULT_MINUTES)
        ScreensaverIdlePolicy.delayMillis(minutes)?.let { handler.postDelayed(saverIdleRunnable, it) }
    }

    private fun openScreensaver() {
        handler.removeCallbacks(saverIdleRunnable)
        screensaverOpen = true
    }

    private fun startBootRevealFlow() {
        if (bootRevealStarted) return
        bootRevealStarted = true
        thread(isDaemon = true, name = "BootRevealSync") {
            var coldFirstBoot = false
            try {
                val conn = (URL("http://127.0.0.1:8080/api/system/startup_show").openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    doOutput = true
                    connectTimeout = 750
                    readTimeout = 750
                    setRequestProperty("Content-Type", "application/json")
                }
                conn.outputStream.use { it.write("{}".toByteArray(Charsets.UTF_8)) }
                if (conn.responseCode == 200) {
                    val body = conn.inputStream.bufferedReader().use { it.readText() }
                    val obj = JSONObject(body)
                    coldFirstBoot = obj.optBoolean("ok", false) && !obj.optBoolean("alreadyShown", true)
                }
                conn.disconnect()
            } catch (_: Throwable) {}

            if (coldFirstBoot) {
                handler.post { runStartupOrbShow() }
            }
        }
    }

    private fun runStartupOrbShow() {
        uiState = uiState.copy(currentPage = 0, startupShowActive = true)
        handler.postDelayed({
            uiState = uiState.copy(startupShowActive = false)
        }, 4400L)
    }

    // -----------------------------------------------------------------------------------------
    // CLOCK, NETWORK & LIVE TELEMETRY
    // -----------------------------------------------------------------------------------------
    private fun updateClock() {
        val tz = TimeZone.getDefault()
        timeFmt.timeZone = tz
        shortDateFmt.timeZone = tz
        fullDateFmt.timeZone = tz
        clockDate.time = System.currentTimeMillis()

        val timeStr = when (LiveOrbState.clockStyle) {
            "seconds" -> SimpleDateFormat("HH:mm:ss", ruLocale).apply { timeZone = tz }.format(clockDate)
            "binary" -> {
                val cal = java.util.Calendar.getInstance(tz)
                val h = cal.get(java.util.Calendar.HOUR_OF_DAY)
                val m = cal.get(java.util.Calendar.MINUTE)
                Integer.toBinaryString(h).padStart(5, '0') + " : " + Integer.toBinaryString(m).padStart(6, '0')
            }
            else -> timeFmt.format(clockDate)
        }
        val shortDate = shortDateFmt.format(clockDate).replaceFirstChar { it.uppercase() }
        val fullDate = fullDateFmt.format(clockDate).replaceFirstChar { it.uppercase() }

        uiState = uiState.copy(
            topClock = timeStr,
            topDate = shortDate,
            fullDate = fullDate,
            weatherValid = LiveOrbState.weatherValid,
            weatherTemp = LiveOrbState.weatherTemp,
            weatherCondition = LiveOrbState.weatherCondition,
            weatherConditionText = LiveOrbState.weatherConditionText,
            weatherCity = LiveOrbState.weatherCity
        )
    }

    private fun detectLocalIp(force: Boolean = false): String {
        val nowMs = SystemClock.elapsedRealtime()
        if (!force && cachedLocalIp != "127.0.0.1" && (nowMs - lastIpDetectMs) < 5_000L) {
            return cachedLocalIp
        }
        val result = LocalNetworkAddress.find(this).ifEmpty { "127.0.0.1" }
        cachedLocalIp = result
        lastIpDetectMs = nowMs
        return result
    }

    private fun updateNetworkHeader(ipOverride: String? = null, force: Boolean = false) {
        val ip = ipOverride ?: detectLocalIp(force)
        if (ip != uiState.localIp) {
            uiState = uiState.copy(localIp = ip)
        }
    }

    private fun syncOrbStateToUi() {
        uiState = uiState.copy(
            assistantState = LiveOrbState.assistantState,
            assistantName = LiveOrbState.effectiveName(),
            assistantVoice = LiveOrbState.assistantVoice,
            liveUserText = LiveOrbState.liveUserText,
            orbDisplayText = LiveOrbState.bestDisplayText(),
            weatherValid = LiveOrbState.weatherValid,
            weatherTemp = LiveOrbState.weatherTemp,
            weatherCondition = LiveOrbState.weatherCondition,
            weatherConditionText = LiveOrbState.weatherConditionText,
            weatherCity = LiveOrbState.weatherCity
        )
    }

    private fun syncRemoteStatusToUi() {
        val st = StationAudioService.instance?.bleRemoteManager?.getRemoteStatus()
        if (st != null && st.bonded) {
            uiState = uiState.copy(
                remoteBonded = true,
                remoteName = st.name,
                remoteBatteryPct = st.batteryPct
            )
        }
    }

    private fun loadWidgetsPrefs() {
        val prefs = getSharedPreferences("openstation_widgets", MODE_PRIVATE)
        if (!prefs.getBoolean("widgets_v2_initialized", false)) {
            prefs.edit()
                .putBoolean("widgets_v2_initialized", true)
                .putBoolean("widget_eq", false)
                .putBoolean("widget_bt", false)
                .putBoolean("widget_weather", false)
                .putBoolean("widget_remote", false)
                .apply()
        }
        uiState = uiState.copy(
            widgets = HomeWidgetsConfig(
                eq = prefs.getBoolean("widget_eq", false),
                bt = prefs.getBoolean("widget_bt", false),
                weather = false,
                remote = prefs.getBoolean("widget_remote", false)
            )
        )
    }

    private fun toggleWidgetPref(key: String) {
        val prefs = getSharedPreferences("openstation_widgets", MODE_PRIVATE)
        val next = !prefs.getBoolean(key, false)
        prefs.edit()
            .putBoolean("widgets_v2_initialized", true)
            .putBoolean(key, next)
            .apply()
        loadWidgetsPrefs()
        syncRemoteStatusToUi()
    }

    private fun loadScreensaverPrefs() {
        val prefs = getSharedPreferences("openstation_ui", MODE_PRIVATE)
        val minutes = prefs.getInt("screensaver_idle_minutes", ScreensaverIdlePolicy.DEFAULT_MINUTES)
        val scene = ScreensaverScenes.normalizePreference(
            prefs.getString(ScreensaverScenes.PREF_KEY_SCENE, ScreensaverScenes.SCENE_AUTO)
        )
        uiState = uiState.copy(screensaverMinutes = minutes, screensaverScene = scene)
    }

    private fun cycleScreensaverMinutes() {
        val prefs = getSharedPreferences("openstation_ui", MODE_PRIVATE)
        val cur = prefs.getInt("screensaver_idle_minutes", ScreensaverIdlePolicy.DEFAULT_MINUTES)
        val next = ScreensaverIdlePolicy.nextMinutes(cur)
        prefs.edit().putInt("screensaver_idle_minutes", next).apply()
        uiState = uiState.copy(screensaverMinutes = next)
        scheduleScreensaver()
    }

    private fun cycleScreensaverScene() {
        val prefs = getSharedPreferences("openstation_ui", MODE_PRIVATE)
        val cur = prefs.getString(ScreensaverScenes.PREF_KEY_SCENE, ScreensaverScenes.SCENE_AUTO)
        val next = ScreensaverScenes.nextPreference(cur)
        prefs.edit().putString(ScreensaverScenes.PREF_KEY_SCENE, next).apply()
        uiState = uiState.copy(screensaverScene = next)
    }

    private fun applyWallpaperTheme(themeId: String, persist: Boolean) {
        LiquidGlassKit.setWallpaper(this, themeId, persist)
        uiState = uiState.copy(themeId = LiquidGlassKit.currentThemeId)
    }

    private fun pollDaemonStatus() {
        thread(isDaemon = true) {
            var conn: HttpURLConnection? = null
            try {
                conn = (URL("http://127.0.0.1:8080/api/status").openConnection() as HttpURLConnection).apply {
                    connectTimeout = 800
                    readTimeout = 800
                }
                val code = conn.responseCode
                if (code == 200) {
                    val txt = conn.inputStream.bufferedReader().use { it.readText() }
                    val root = JSONObject(txt)
                    StationCapabilities.syncFromDaemonOnce()
                    val cfg = root.optJSONObject("config")
                    val audio = root.optJSONObject("audio")
                    val ringCfg = cfg?.optJSONObject("ledRing")
                    val audioCfg = cfg?.optJSONObject("audio")
                    val ast = root.optJSONObject("assistant")
                    val astCfg = cfg?.optJSONObject("assistant")

                    val fwVer = root.optString("firmwareVersion", uiState.fwVer).ifBlank { uiState.fwVer }
                    val postOtaPendingRaw = root.optBoolean("postOtaWizardPending", false)
                    val postOtaVer = root.optString("postOtaWizardVersion", "").trim()
                    val postOtaPending = OtaUiGuard.shouldLaunchUpdateComplete(postOtaPendingRaw, postOtaVer, fwVer)
                    if (postOtaPendingRaw && !postOtaPending && !stalePostOtaDismissedThisRun) {
                        stalePostOtaDismissedThisRun = true
                        postAsync("http://127.0.0.1:8080/api/setup/dismiss_ota_wizard", "{}")
                    }
                    val postOtaNotes = root.optString("postOtaChangelog", "").trim()

                    val ringMode = ringCfg?.optString("mode", uiState.ringMode) ?: uiState.ringMode
                    val micMuted = audioCfg?.optBoolean("micMuted", uiState.micMuted) ?: uiState.micMuted
                    val outputRoute = audioCfg?.optString("outputRoute", uiState.outputRoute) ?: uiState.outputRoute
                    val eqPreset = audioCfg?.optString("eqPreset", uiState.eqPreset) ?: uiState.eqPreset
                    val eqBandsJson = audioCfg?.optJSONArray("eqBands") ?: audio?.optJSONArray("eqBands")
                    val eqBassBoost: Int? = when {
                        audioCfg?.has("bassBoost") == true -> audioCfg.optInt("bassBoost")
                        audio?.has("bassBoost") == true -> audio.optInt("bassBoost")
                        else -> null
                    }
                    val volumePct = audio?.optInt("volumePercent", uiState.volumePct) ?: uiState.volumePct
                    val assistantState = ast?.optString("state", "idle") ?: "idle"
                    val assistantEnabled = astCfg?.optBoolean("enabled", true) ?: true
                    val pName = (astCfg?.optString("name", "") ?: "").trim().ifEmpty { "Алиса" }
                    val pVoice = (astCfg?.optString("voiceName", "") ?: "").trim().ifEmpty { "Aoede" }
                    val pPrompt = astCfg?.optString("systemPrompt", "") ?: ""
                    val wakePhrase = astCfg?.optString("wakePhrase", "alisa") ?: "alisa"
                    val availArr = ast?.optJSONObject("wakeWord")?.optJSONArray("availablePhrases")
                    val availSet = LinkedHashSet<String>()
                    if (availArr != null) {
                        for (i in 0 until availArr.length()) {
                            val ph = availArr.optString(i, "").trim().lowercase()
                            if (ph.isNotEmpty()) availSet.add(ph)
                        }
                    }
                    val echoGuard = astCfg?.optBoolean("echoGuard", true) ?: true
                    val freeBargeIn = astCfg?.optBoolean("freeBargeIn", false) ?: false
                    val assistantRouting = (astCfg?.optString("routing", uiState.assistantRouting) ?: uiState.assistantRouting)
                        .trim().ifEmpty { "offline" }
                    val localReplyVoice = (astCfg?.optString("localReplyVoice", uiState.assistantLocalReplyVoice) ?: uiState.assistantLocalReplyVoice)
                        .trim().ifEmpty { "screen" }
                    val liveCommandReply = (astCfg?.optString("liveCommandReply", uiState.assistantLiveCommandReply) ?: uiState.assistantLiveCommandReply)
                        .trim().ifEmpty { "voice" }
                    val quickCommands = astCfg?.optBoolean("quickCommands", uiState.assistantQuickCommands) ?: uiState.assistantQuickCommands
                    val chimeEnabled = astCfg?.optBoolean("chimeEnabled", uiState.assistantChimeEnabled) ?: uiState.assistantChimeEnabled
                    val geminiKeySet = (astCfg?.optBoolean("geminiApiKeySet", false) == true) ||
                        !astCfg?.optString("geminiApiKey", "").isNullOrBlank()

                    val inpCfg = cfg?.optJSONObject("input")
                    val rShort = inpCfg?.optString("remoteShort", "assistant")?.ifBlank { "assistant" } ?: uiState.remoteShort
                    val rDouble = inpCfg?.optString("remoteDouble", "play_pause")?.ifBlank { "play_pause" } ?: uiState.remoteDouble
                    val rLong = inpCfg?.optString("remoteLong", "next")?.ifBlank { "next" } ?: uiState.remoteLong
                    val rLeftLong = inpCfg?.optString("remoteLeftLong", "prev")?.ifBlank { "prev" } ?: uiState.remoteLeftLong
                    val rRightLong = inpCfg?.optString("remoteRightLong", "next")?.ifBlank { "next" } ?: uiState.remoteRightLong
                    val rBackLong = inpCfg?.optString("remoteBackLong", "stop_alarm")?.ifBlank { "stop_alarm" } ?: uiState.remoteBackLong
                    val rPlayDouble = inpCfg?.optString("remotePlayDouble", "next")?.ifBlank { "next" } ?: uiState.remotePlayDouble

                    LiveOrbState.updateAssistantPersona(pName, pVoice)

                    val timersArr = root.optJSONArray("timers") ?: JSONArray()
                    val alarmsArr = root.optJSONArray("alarms") ?: JSONArray()
                    val ringingObj = root.optJSONObject("ringingAlarm")
                    val fetchedNowMs = SystemClock.elapsedRealtime()

                    val setupDone = cfg?.optBoolean("setupCompleted", false) ?: false
                    val wasOffline = !daemonOnline
                    daemonOnline = true
                    if (wasOffline) {
                        if (cachedAppsJson.isNotEmpty()) {
                            httpPostJson("http://127.0.0.1:8080/api/apps/cache", cachedAppsJson)
                        }
                        refreshPluginsAsync()
                        refreshRssAsync()
                    } else if ((fetchedNowMs - lastRssPollMs) >= 60_000L) {
                        refreshRssAsync()
                    }

                    val daemonMusic = root.optJSONObject("music")
                    val daemonOta = root.optJSONObject("ota")
                    val miscRepairObj = root.optJSONObject("miscRepair")
                    val screenVisStyle = cfg?.optJSONObject("ledScreen")?.optString("visualizerStyle", "") ?: ""
                    if (screenVisStyle.isNotEmpty() && HOME_VISUALIZER_STYLES.any { it.first == screenVisStyle }) {
                        LiveOrbState.updateStyles(null, screenVisStyle, null)
                    }
                    val btObj = root.optJSONObject("bluetooth")
                    val btEnabled = btObj?.optBoolean("enabled", uiState.btEnabled) ?: uiState.btEnabled
                    val btDiscoverable = btObj?.optBoolean("discoverable", uiState.btDiscoverable) ?: uiState.btDiscoverable

                    val lw = root.optJSONObject("lastWeather")
                    if (lw != null) {
                        val lwEpoch = lw.optLong("updatedEpoch", 0L)
                        val lwTemp = if (lw.has("tempNum")) lw.optInt("tempNum", Int.MIN_VALUE)
                        else lw.optInt("tempC", Int.MIN_VALUE)
                        if (lwTemp != Int.MIN_VALUE &&
                            (!LiveOrbState.weatherValid || lwEpoch > LiveOrbState.weatherUpdatedEpoch)
                        ) {
                            val condCode = lw.optString("conditionCode", "").ifBlank {
                                lw.optString("condition", "clear")
                            }
                            val condText = lw.optString("conditionText", "").ifBlank {
                                lw.optString("condition", "")
                            }
                            LiveOrbState.updateWeather(
                                valid = true,
                                temp = lwTemp,
                                cond = condCode,
                                text = condText,
                                city = lw.optString("city", ""),
                                updatedEpoch = lwEpoch
                            )
                        }
                    }

                    if (ast != null) {
                        val nowElapsed = SystemClock.elapsedRealtime()
                        val staleOrb = (LiveOrbState.lastActiveAtMs == 0L && LiveOrbState.lastReplyAtMs == 0L) ||
                            (assistantState == "idle" && LiveOrbState.assistantState != "idle" &&
                                (nowElapsed - LiveOrbState.lastActiveAtMs) > 3000L)
                        if (staleOrb) {
                            LiveOrbState.updateAssistantEvent(
                                state = assistantState,
                                liveUser = ast.optString("liveUserText", ""),
                                liveModel = ast.optString("liveModelText", ""),
                                lastModel = ast.optString("lastModelText", ""),
                                error = ast.optString("lastError", "")
                            )
                        }
                    }

                    val ip = detectLocalIp()
                    val alarmsEnabledCount = (0 until alarmsArr.length()).count {
                        alarmsArr.optJSONObject(it)?.optBoolean("enabled", false) == true
                    }
                    val ringingIsTimer = ringingObj?.optBoolean("isTimer", false)

                    handler.post {
                        if (isFinishing || isDestroyed) return@post

                        val canSyncEq = !eqWidgetAdjusting && (System.currentTimeMillis() - lastTouchEqEditMs) >= 1500L
                        if (canSyncEq) {
                            if (eqBandsJson != null && eqBandsJson.length() >= 10) {
                                for (i in 0 until 10) {
                                    eqBandsBuffer[i] = eqBandsJson.optDouble(i, eqBandsBuffer[i].toDouble()).toFloat().coerceIn(-12f, 12f)
                                }
                            }
                        }

                        uiState = uiState.copy(
                            daemonOnline = true,
                            localIp = ip,
                            fwVer = fwVer,
                            volumePct = volumePct,
                            micMuted = micMuted,
                            ringMode = ringMode,
                            outputRoute = outputRoute,
                            eqPreset = if (canSyncEq && eqPreset.isNotBlank()) eqPreset else uiState.eqPreset,
                            eqBands10 = if (canSyncEq) eqBandsBuffer.toList() else uiState.eqBands10,
                            bassBoost = if (canSyncEq && eqBassBoost != null) eqBassBoost.coerceIn(0, 100) else uiState.bassBoost,
                            visualizerStyle = LiveOrbState.visualizerStyle,
                            assistantEnabled = assistantEnabled,
                            assistantName = pName,
                            assistantWakePhrase = wakePhrase,
                            assistantWakeAvailablePhrases = availSet,
                            assistantVoice = pVoice,
                            assistantPrompt = pPrompt,
                            assistantRouting = assistantRouting,
                            assistantLocalReplyVoice = localReplyVoice,
                            assistantLiveCommandReply = liveCommandReply,
                            assistantQuickCommands = quickCommands,
                            assistantChimeEnabled = chimeEnabled,
                            geminiApiKeySet = geminiKeySet,
                            echoGuard = echoGuard,
                            freeBargeIn = freeBargeIn,
                            remoteShort = rShort,
                            remoteDouble = rDouble,
                            remoteLong = rLong,
                            remotePlayDouble = rPlayDouble,
                            remoteLeftLong = rLeftLong,
                            remoteRightLong = rRightLong,
                            remoteBackLong = rBackLong,
                            btEnabled = btEnabled,
                            btDiscoverable = btDiscoverable,
                            timersCount = timersArr.length(),
                            alarmsEnabledCount = alarmsEnabledCount,
                            ringingAlarmIsTimer = ringingIsTimer,
                            weatherValid = LiveOrbState.weatherValid,
                            weatherTemp = LiveOrbState.weatherTemp,
                            weatherCondition = LiveOrbState.weatherCondition,
                            weatherConditionText = LiveOrbState.weatherConditionText,
                            weatherCity = LiveOrbState.weatherCity
                        )

                        syncOrbStateToUi()
                        syncRemoteStatusToUi()

                        timersModalState = timersModalState.copy(
                            timers = timersArr,
                            timersFetchedAtMs = fetchedNowMs,
                            alarms = alarmsArr,
                            ringingAlarm = ringingObj
                        )

                        val svcSnap = StationAudioService.instance?.activeMusicSnapshot()
                        if (svcSnap != null) {
                            val curSnap = uiState.musicSnap
                            if (svcSnap.seq != curSnap.seq ||
                                svcSnap.playing != curSnap.playing ||
                                svcSnap.sourceType != curSnap.sourceType ||
                                svcSnap.currentTrack?.id != curSnap.currentTrack?.id
                            ) {
                                renderMusicSnapshot(svcSnap)
                            }
                        } else if (daemonMusic != null && daemonMusic.optLong("seq", 0L) > 0L) {
                            renderMusicSnapshot(YmPlayerSnapshot.fromJson(daemonMusic))
                        }

                        applyOtaUi(daemonOta)
                        miscRepairHelper.handleDaemonState(miscRepairObj)

                        val prevSetupDone = setupCompletedState
                        if (prevSetupDone == true && !setupDone) {
                            getSharedPreferences(SetupWizardActivity.PREFS_NAME, MODE_PRIVATE)
                                .edit()
                                .remove(SetupWizardActivity.KEY_WIZARD_DISMISSED_VER)
                                .apply()
                            wizardAutoOpenedThisRun = false
                        }
                        setupCompletedState = setupDone
                        if (!wizardAutoOpenedThisRun) {
                            if (postOtaPending) {
                                wizardAutoOpenedThisRun = true
                                startActivity(Intent(this@MainActivity, UpdateCompleteActivity::class.java).apply {
                                    putExtra("version", postOtaVer)
                                    putExtra("changelog", postOtaNotes)
                                    putExtra(
                                        "announce",
                                        assistantEnabled && assistantState == "idle" &&
                                            astCfg?.optBoolean("geminiApiKeySet", false) == true &&
                                            daemonMusic?.optBoolean("playing", false) != true
                                    )
                                })
                            } else if (!setupDone) {
                                val prefs = getSharedPreferences(SetupWizardActivity.PREFS_NAME, MODE_PRIVATE)
                                val dismissedVer = prefs.getInt(SetupWizardActivity.KEY_WIZARD_DISMISSED_VER, 0)
                                if (dismissedVer < SetupWizardActivity.CURRENT_WIZARD_VER) {
                                    wizardAutoOpenedThisRun = true
                                    openSetupWizard(manual = false)
                                }
                            }
                        }
                    }
                } else {
                    markDaemonOffline()
                }
            } catch (_: Throwable) {
                markDaemonOffline()
            } finally {
                try { conn?.disconnect() } catch (_: Throwable) {}
            }
        }
    }

    private fun markDaemonOffline() {
        daemonOnline = false
        handler.post {
            if (!isFinishing && !isDestroyed) {
                uiState = uiState.copy(daemonOnline = false)
            }
        }
    }

    // -----------------------------------------------------------------------------------------
    // MUSIC SNAPSHOT & ARTWORK
    // -----------------------------------------------------------------------------------------
    private fun refreshMusicSnapshotFromService() {
        val svc = StationAudioService.instance
        if (svc != null) {
            renderMusicSnapshot(svc.activeMusicSnapshot())
        } else {
            handler.postDelayed({
                StationAudioService.instance?.let { renderMusicSnapshot(it.activeMusicSnapshot()) }
            }, 350L)
        }
    }

    private fun renderMusicSnapshot(snap: YmPlayerSnapshot) {
        uiState = uiState.copy(musicSnap = snap)
        LiveOrbState.musicPlaying = snap.playing
        updateMusicArtwork(snap.currentTrack)
    }

    private fun updateMusicArtwork(track: YmTrack?) {
        if (isFinishing || isDestroyed) return
        val url = track?.coverUrl(400).orEmpty()
        if (url != lastHomeCoverUrl) {
            lastHomeCoverUrl = url
            homeCoverGeneration++
            homeCoverExecutor.queue.clear()
            homeCoverLoading = false
            homeCoverRetryAfterMs = 0L
            uiState = uiState.copy(coverBitmap = null)
        }
        if (url.isEmpty() || uiState.coverBitmap != null || homeCoverLoading ||
            SystemClock.elapsedRealtime() < homeCoverRetryAfterMs
        ) return

        val api = StationAudioService.instance?.musicPlayer?.api ?: homeArtworkApi
        val generation = homeCoverGeneration
        homeCoverLoading = true
        homeCoverExecutor.execute {
            val bmp: Bitmap? = api.loadCoverBitmap(url, 400)
            handler.post {
                if (isFinishing || isDestroyed || generation != homeCoverGeneration) return@post
                homeCoverLoading = false
                if (bmp != null) {
                    uiState = uiState.copy(coverBitmap = bmp)
                } else {
                    homeCoverRetryAfterMs = SystemClock.elapsedRealtime() + 15_000L
                    handler.postDelayed({
                        if (!isFinishing && !isDestroyed && generation == homeCoverGeneration) {
                            updateMusicArtwork(uiState.musicSnap.currentTrack)
                        }
                    }, 15_100L)
                }
            }
        }
    }

    // -----------------------------------------------------------------------------------------
    // APPS MANAGEMENT
    // -----------------------------------------------------------------------------------------
    private fun getHiddenAppPackages(): MutableSet<String> {
        val prefs = getSharedPreferences("openstation_apps_prefs", MODE_PRIVATE)
        val raw = prefs.getStringSet("hidden_apps", emptySet()) ?: emptySet()
        return StationAppsPolicy.sanitizeHiddenPackages(raw)
    }

    private fun saveHiddenAppPackages(set: Set<String>) {
        val clean = StationAppsPolicy.sanitizeHiddenPackages(set)
        getSharedPreferences("openstation_apps_prefs", MODE_PRIVATE)
            .edit()
            .putStringSet("hidden_apps", clean)
            .apply()
    }

    private fun getSavedAppOrder(): MutableList<String> {
        val prefs = getSharedPreferences("openstation_apps_prefs", MODE_PRIVATE)
        val raw = prefs.getString("app_order", null) ?: return ArrayList()
        return try {
            val arr = JSONArray(raw)
            val list = ArrayList<String>(arr.length())
            for (i in 0 until arr.length()) {
                val p = arr.optString(i, "")
                if (p.isNotBlank()) list.add(p)
            }
            StationAppsPolicy.sanitizeSavedOrder(list)
        } catch (_: Throwable) {
            ArrayList()
        }
    }

    private fun saveAppOrder(order: List<String>) {
        val arr = JSONArray()
        StationAppsPolicy.sanitizeSavedOrder(order).forEach { arr.put(it) }
        getSharedPreferences("openstation_apps_prefs", MODE_PRIVATE)
            .edit()
            .putString("app_order", arr.toString())
            .apply()
    }

    private fun loadAndRenderApps() {
        val pm = packageManager
        val found = LinkedHashMap<String, HomeAppEntry>()

        fun collect(category: String, isLeanback: Boolean) {
            try {
                val qi = Intent(Intent.ACTION_MAIN).addCategory(category)
                val list = pm.queryIntentActivities(qi, 0)
                for (ri in list) {
                    try {
                        val pkg = ri.activityInfo?.packageName ?: continue
                        if (StationAppsPolicy.shouldSkipDiscoveredPackage(pkg, packageName)) continue
                        val existing = found[pkg]
                        if (existing != null && existing.leanback) continue

                        val launch = if (isLeanback) {
                            pm.getLeanbackLaunchIntentForPackage(pkg)
                        } else {
                            pm.getLaunchIntentForPackage(pkg)
                        } ?: Intent(Intent.ACTION_MAIN).setComponent(ComponentName(pkg, ri.activityInfo.name))
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

                        val lbl = try { ri.loadLabel(pm).toString() } catch (_: Throwable) { pkg }
                        val ico = try { ri.loadIcon(pm) } catch (_: Throwable) { applicationInfo.loadIcon(pm) }
                        found[pkg] = HomeAppEntry(pkg, lbl, ico, launch, isLeanback)
                    } catch (_: Throwable) {}
                }
            } catch (_: Throwable) {}
        }

        collect(Intent.CATEGORY_LEANBACK_LAUNCHER, true)
        collect(Intent.CATEGORY_LAUNCHER, false)

        val baseEntries = found.values.sortedWith(
            compareByDescending<HomeAppEntry> { it.leanback }
                .thenBy { it.label.lowercase(Locale.getDefault()) }
        )

        val fallbackIcon = getDrawable(R.drawable.ic_launcher_open) ?: applicationInfo.loadIcon(pm)
        val appsEntry = HomeAppEntry(
            pkg = PKG_OPENSTATION_APPS,
            label = StationAppsPolicy.MARKET_LABEL,
            icon = getDrawable(R.drawable.ic_market_app) ?: fallbackIcon,
            intent = Intent(this, MarketActivity::class.java),
            leanback = true,
            isVirtual = true,
            subtitle = StationAppsPolicy.MARKET_SUBTITLE
        )
        val ymEntry = HomeAppEntry(
            pkg = PKG_YANDEX_MUSIC,
            label = "Музыка",
            icon = getDrawable(R.drawable.ic_music_app) ?: fallbackIcon,
            intent = Intent(this, YandexMusicActivity::class.java),
            leanback = true,
            isVirtual = true,
            subtitle = "Яндекс Музыка · Spotify"
        )
        val radioEntry = HomeAppEntry(
            pkg = PKG_RADIO,
            label = "Радио",
            icon = getDrawable(R.drawable.ic_radio_app) ?: fallbackIcon,
            intent = Intent(this, RadioActivity::class.java),
            leanback = true,
            isVirtual = true,
            subtitle = "Онлайн-радиостанции"
        )

        val savedOrder = getSavedAppOrder()
        val hiddenSet = getHiddenAppPackages()
        val visible = StationAppsPolicy.buildVisibleEntries(
            marketEntry = appsEntry,
            extraPinnedAfterMarket = listOf(ymEntry, radioEntry),
            installedEntries = baseEntries,
            savedOrder = savedOrder,
            hiddenPackages = hiddenSet,
            pkgOf = { it.pkg }
        )
        val favorites = FavoriteAppsPolicy.resolveFavorites(
            availablePackages = visible.map { it.pkg },
            savedFavorites = getSavedFavoritePackages(),
            hasUserCustomized = hasUserCustomizedFavorites()
        )
        val spotifyTvInstalled = runCatching {
            @Suppress("DEPRECATION")
            packageManager.getPackageInfo("com.spotify.tv.android", 0)
            true
        }.getOrDefault(false)

        uiState = uiState.copy(
            apps = visible,
            favoriteAppPkgs = favorites,
            hiddenApps = hiddenSet,
            spotifyTvInstalled = spotifyTvInstalled
        )

        val arr = JSONArray()
        for (a in baseEntries) {
            arr.put(
                JSONObject()
                    .put("package", a.pkg)
                    .put("label", a.label)
                    .put("leanback", a.leanback)
            )
        }
        val appsJson = arr.toString()
        cachedAppsJson = appsJson
        postAsync("http://127.0.0.1:8080/api/apps/cache", appsJson)
    }

    private fun hasUserCustomizedFavorites(): Boolean =
        getSharedPreferences("openstation_apps_prefs", MODE_PRIVATE)
            .getBoolean("favorite_apps_customized", false)

    private fun getSavedFavoritePackages(): Set<String>? =
        getSharedPreferences("openstation_apps_prefs", MODE_PRIVATE)
            .getStringSet("favorite_apps", null)

    private fun toggleFavoriteApp(app: HomeAppEntry) {
        val next = FavoriteAppsPolicy.toggleFavorite(uiState.favoriteAppPkgs, app.pkg)
        getSharedPreferences("openstation_apps_prefs", MODE_PRIVATE)
            .edit()
            .putBoolean("favorite_apps_customized", true)
            .putStringSet("favorite_apps", next)
            .apply()
        uiState = uiState.copy(favoriteAppPkgs = next)
        val added = app.pkg in next
        Toast.makeText(
            this,
            if (added) "«${app.label}» добавлено в избранное" else "«${app.label}» убрано из избранного",
            Toast.LENGTH_SHORT
        ).show()
    }

    private fun refreshTvShelvesAsync(forceRefresh: Boolean = false) {
        thread(name = "TvShelvesFetch", isDaemon = true) {
            val shelves = runCatching {
                TvChannelsRepository.loadChannelShelves(this, forceRefresh = forceRefresh)
            }.getOrNull() ?: return@thread
            handler.post {
                if (isFinishing || isDestroyed) return@post
                uiState = uiState.copy(
                    tvChannelShelves = shelves,
                    tvChannelsRefreshing = false
                )
            }
        }
    }

    private fun toggleTvChannelShelf(key: String, enabled: Boolean) {
        val optimistic = uiState.tvChannelShelves.map { shelf ->
            if (shelf.key == key) shelf.copy(enabled = enabled) else shelf
        }
        uiState = uiState.copy(tvChannelShelves = optimistic)
        thread(name = "TvShelfToggle", isDaemon = true) {
            val updated = runCatching {
                TvChannelsRepository.setChannelEnabled(this, key, enabled)
            }.getOrNull()
            handler.post {
                if (isFinishing || isDestroyed) return@post
                if (updated != null) {
                    uiState = uiState.copy(tvChannelShelves = updated)
                }
            }
        }
    }

    private fun refreshTvProvidersNow() {
        if (uiState.tvChannelsRefreshing) return
        uiState = uiState.copy(tvChannelsRefreshing = true)
        thread(name = "TvProvidersRefresh", isDaemon = true) {
            val immediate = runCatching { TvChannelsRepository.refreshProviders(this) }.getOrNull()
            if (immediate != null) {
                handler.post {
                    if (!isFinishing && !isDestroyed) {
                        uiState = uiState.copy(tvChannelShelves = immediate)
                    }
                }
            }
            // Give apps like TorWall a moment to handle INITIALIZE_PROGRAMS and write to tv.db
            runCatching { Thread.sleep(950L) }
            val refreshed = runCatching {
                TvChannelsRepository.loadChannelShelves(this, forceRefresh = true)
            }.getOrNull()
            handler.post {
                if (isFinishing || isDestroyed) return@post
                uiState = uiState.copy(
                    tvChannelShelves = refreshed ?: uiState.tvChannelShelves,
                    tvChannelsRefreshing = false
                )
            }
        }
    }

    private fun openTvChannelLink(shelf: TvChannelShelf) {
        val intent = TvChannelsRepository.buildChannelLinkIntent(this, shelf)
        if (intent != null) {
            runCatching { startActivity(intent) }.onFailure { t ->
                Toast.makeText(this, "Не удалось открыть «${shelf.title}»: ${t.message}", Toast.LENGTH_SHORT).show()
            }
        } else {
            Toast.makeText(this, "Приложение для «${shelf.title}» недоступно", Toast.LENGTH_SHORT).show()
        }
    }

    private fun launchTvRecommendation(item: TvRecommendationItem) {
        val intent = TvChannelsRepository.buildLaunchIntent(this, item)
        if (intent != null) {
            runCatching { startActivity(intent) }.onFailure { t ->
                Toast.makeText(this, "Не удалось открыть «${item.title}»: ${t.message}", Toast.LENGTH_SHORT).show()
            }
        } else {
            Toast.makeText(this, "Приложение для «${item.title}» недоступно", Toast.LENGTH_SHORT).show()
        }
    }

    private fun startReorderMode(app: HomeAppEntry) {
        if (app.pkg == PKG_OPENSTATION_APPS) {
            Toast.makeText(this, "Маркет приложений всегда закреплён первым", Toast.LENGTH_SHORT).show()
            return
        }
        val restoreTo = if (appInfoOriginModal == HomeModal.APPS_DRAWER) HomeModal.APPS_DRAWER else HomeModal.NONE
        val nextSub = if (restoreTo == HomeModal.NONE) HomeSubScreen.ALL_APPS else uiState.subScreen
        appInfoOriginModal = HomeModal.NONE
        uiState = uiState.copy(
            subScreen = nextSub,
            reorderingPkg = app.pkg,
            activeModal = restoreTo
        )
        Toast.makeText(this, "Перемещение: стрелки сдвинуть · OK сохранить", Toast.LENGTH_SHORT).show()
    }

    private fun moveReorderingApp(delta: Int) {
        val targetPkg = uiState.reorderingPkg ?: return
        val movable = uiState.apps.drop(1).map { it.pkg }.toMutableList()
        val idx = movable.indexOf(targetPkg)
        if (idx < 0 || movable.size < 2) return
        val newIdx = (idx + delta).coerceIn(0, movable.lastIndex)
        if (newIdx == idx) return

        val moving = movable.removeAt(idx)
        movable.add(newIdx, moving)
        saveAppOrder(movable)
        loadAndRenderApps()
    }

    private fun finishReorderMode() {
        if (uiState.reorderingPkg == null) return
        uiState = uiState.copy(reorderingPkg = null)
        Toast.makeText(this, "Расположение сохранено", Toast.LENGTH_SHORT).show()
    }

    private fun hideAppPackage(app: HomeAppEntry) {
        if (app.pkg == PKG_OPENSTATION_APPS) {
            Toast.makeText(this, "Нельзя скрыть Маркет приложений", Toast.LENGTH_SHORT).show()
            return
        }
        val hidden = getHiddenAppPackages()
        hidden.add(app.pkg)
        saveHiddenAppPackages(hidden)
        loadAndRenderApps()
        Toast.makeText(this, "«${app.label}» скрыто (вернуть можно через удерж. OK на главном экране)", Toast.LENGTH_SHORT).show()
    }

    private fun unhideAppPackage(pkg: String) {
        val hidden = getHiddenAppPackages()
        hidden.remove(pkg)
        saveHiddenAppPackages(hidden)
        loadAndRenderApps()
    }

    private fun uninstallAppEntry(app: HomeAppEntry) {
        if (app.isVirtual) return
        Toast.makeText(this, "Удаление ${app.label}...", Toast.LENGTH_SHORT).show()
        MarketInstaller.uninstallPackage(this, app.pkg, MarketPrefs.isPreferDaemonRoot(this)) { ok, msg ->
            runOnUiThread {
                Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
                if (ok) loadAndRenderApps()
            }
        }
    }

    private fun openAppSystemDetails(app: HomeAppEntry) {
        try {
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                data = Uri.parse("package:${app.pkg}")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            })
        } catch (_: Throwable) {}
    }

    // -----------------------------------------------------------------------------------------
    // LAUNCHERS & INTENTS
    // -----------------------------------------------------------------------------------------
    private fun launchApp(app: HomeAppEntry) {
        when (app.pkg) {
            PKG_OPENSTATION_APPS -> launchMarket()
            PKG_YANDEX_MUSIC -> launchYandexMusic()
            PKG_RADIO -> launchRadio()
            else -> {
                try {
                    app.intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    startActivity(app.intent)
                } catch (t: Throwable) {
                    Toast.makeText(this, "Не удалось запустить ${app.label}: ${t.message}", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    private fun launchPackageName(pkg: String) {
        when (pkg) {
            PKG_OPENSTATION_APPS -> launchMarket()
            PKG_YANDEX_MUSIC -> launchYandexMusic()
            PKG_RADIO -> launchRadio()
            else -> {
                try {
                    val i = packageManager.appLaunchIntent(pkg)
                    if (i != null) {
                        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        startActivity(i)
                        return
                    }
                } catch (_: Throwable) {}
                Toast.makeText(this, "Пакет $pkg недоступен", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun openSettingsIntent(action: String, fallbackPkg: String) {
        try {
            startActivity(Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: Throwable) {
            launchPackageName(fallbackPkg)
        }
    }

    private fun launchRadio() {
        try {
            startActivity(Intent(this, RadioActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            })
        } catch (t: Throwable) {
            Toast.makeText(this, "Не удалось открыть Радио: ${t.message}", Toast.LENGTH_SHORT).show()
        }
    }

    private fun launchYandexMusic() {
        try {
            startActivity(Intent(this, YandexMusicActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            })
        } catch (t: Throwable) {
            Toast.makeText(this, "Не удалось открыть Яндекс Музыку: ${t.message}", Toast.LENGTH_SHORT).show()
        }
    }

    private fun launchMarket() {
        try {
            startActivity(Intent(this, MarketActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            })
        } catch (t: Throwable) {
            Toast.makeText(this, "Не удалось открыть Маркет приложений: ${t.message}", Toast.LENGTH_SHORT).show()
        }
    }

    private fun openSetupWizard(manual: Boolean, postOtaVer: String = "") {
        try {
            startActivity(Intent(this, SetupWizardActivity::class.java).apply {
                putExtra(SetupWizardActivity.EXTRA_MANUAL, manual)
                if (postOtaVer.isNotEmpty()) putExtra(SetupWizardActivity.EXTRA_POST_OTA_VER, postOtaVer)
                addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
            })
        } catch (t: Throwable) {
            Toast.makeText(this, "Не удалось открыть мастер: ${t.message}", Toast.LENGTH_SHORT).show()
        }
    }

    // -----------------------------------------------------------------------------------------
    // STATION CONTROLS, PLUGINS, MODALS & MUSIC ACTIONS
    // -----------------------------------------------------------------------------------------
    private fun triggerAlice() {
        val activeNow = (LiveOrbState.assistantState != "idle" && LiveOrbState.assistantState != "error") ||
            (uiState.assistantState != "idle" && uiState.assistantState != "error")
        if (activeNow) {
            postAsync("http://127.0.0.1:8080/api/assistant/stop", "{}")
        } else {
            postAsync("http://127.0.0.1:8080/api/assistant/trigger", """{"reason":"launcher"}""")
        }
    }

    private fun openWeatherOrHint() {
        if (LiveOrbState.weatherValid) {
            weatherOverlayData = WeatherOverlayData(
                visible = true,
                temp = LiveOrbState.weatherTemp,
                condition = LiveOrbState.weatherCondition,
                conditionText = LiveOrbState.weatherConditionText,
                city = LiveOrbState.weatherCity
            )
        } else {
            Toast.makeText(this, "Спросите «${LiveOrbState.effectiveName()}»: «Какая погода?»", Toast.LENGTH_SHORT).show()
        }
    }

    private fun toggleBtFromWidget() {
        val next = !uiState.btEnabled
        uiState = uiState.copy(btEnabled = next, btDiscoverable = next)
        postAsync("http://127.0.0.1:8080/api/bluetooth/toggle", "{}")
    }

    private fun findRemoteFromWidget() {
        postAsync("http://127.0.0.1:8080/api/remote/find", "{}")
        Toast.makeText(this, "Отправлен BLE-сигнал поиска пульта", Toast.LENGTH_SHORT).show()
    }

    private fun playWaveMood(moodKey: String) {
        val p = StationAudioService.instance?.musicPlayer
        if (p != null) {
            p.playMyWave(moodKey, "", openUiOnAuthNeeded = true)
        } else {
            sendMusicServiceCmd("play_my_wave")
        }
    }

    private fun playQueueIndex(index: Int) {
        val p = StationAudioService.instance?.musicPlayer
        if (p != null) {
            p.playQueueIndex(index)
        } else {
            Toast.makeText(this, "Аудиосервис ещё запускается", Toast.LENGTH_SHORT).show()
        }
    }

    private fun refreshYmPlaylistsAsync() {
        if (uiState.ymPlaylistsLoading) return
        uiState = uiState.copy(ymPlaylistsLoading = true)
        thread(name = "YmPlaylistsPreview", isDaemon = true) {
            val items = runCatching {
                val api = StationAudioService.instance?.musicPlayer?.api ?: homeArtworkApi
                if (!api.hasToken()) return@runCatching emptyList()
                val uid = uiState.musicSnap.account.uid.ifBlank {
                    runCatching { api.refreshAccount().uid }.getOrDefault("")
                }
                if (uid.isBlank()) return@runCatching emptyList()
                api.getUserPlaylists(uid).take(12).map {
                    HomePlaylistItem(
                        uid = it.uid,
                        kind = it.kind,
                        title = it.title,
                        trackCount = it.trackCount
                    )
                }
            }.getOrDefault(emptyList())
            handler.post {
                if (isFinishing || isDestroyed) return@post
                uiState = uiState.copy(ymPlaylistsPreview = items, ymPlaylistsLoading = false)
            }
        }
    }

    private fun playYmPlaylist(pl: HomePlaylistItem) {
        Toast.makeText(this, "Загружаю «${pl.title}»...", Toast.LENGTH_SHORT).show()
        thread(name = "PlayYmPlaylist", isDaemon = true) {
            val api = StationAudioService.instance?.musicPlayer?.api ?: homeArtworkApi
            val tracks = runCatching { api.getPlaylistTracks(pl.uid, pl.kind) }.getOrDefault(emptyList())
            handler.post {
                if (isFinishing || isDestroyed) return@post
                if (tracks.isEmpty()) {
                    Toast.makeText(this, "Плейлист «${pl.title}» пуст или недоступен", Toast.LENGTH_SHORT).show()
                } else {
                    StationAudioService.instance?.musicPlayer?.playTrackList(tracks, 0, "playlist", pl.title)
                        ?: launchYandexMusic()
                }
            }
        }
    }

    private fun refreshRadioStationsPreviewAsync() {
        if (uiState.radioStationsLoading) return
        uiState = uiState.copy(radioStationsLoading = true)
        thread(name = "RadioStationsPreview", isDaemon = true) {
            val list = runCatching {
                val conn = (URL("http://127.0.0.1:8080/api/radio/state").openConnection() as HttpURLConnection).apply {
                    connectTimeout = 1500
                    readTimeout = 2500
                }
                val body = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                conn.disconnect()
                val arr = JSONObject(body).optJSONArray("stations") ?: JSONArray()
                (0 until arr.length()).mapNotNull { i ->
                    val o = arr.optJSONObject(i) ?: return@mapNotNull null
                    val id = o.optString("id")
                    val name = o.optString("name")
                    val url = o.optString("url")
                    if (id.isBlank() || name.isBlank() || url.isBlank()) return@mapNotNull null
                    HomeRadioStationItem(
                        id = id,
                        name = name,
                        genre = o.optString("genre"),
                        url = url,
                        codec = o.optString("codec"),
                        bitrate = o.optInt("bitrate", 0),
                        favorite = o.optBoolean("favorite", false)
                    )
                }.sortedByDescending { it.favorite }
            }.getOrDefault(emptyList())
            handler.post {
                if (isFinishing || isDestroyed) return@post
                uiState = uiState.copy(radioStationsPreview = list, radioStationsLoading = false)
            }
        }
    }

    private fun playRadioStationPreview(st: HomeRadioStationItem) {
        thread(name = "PlayRadioPreview", isDaemon = true) {
            val body = JSONObject()
                .put("id", st.id)
                .put("url", st.url)
                .put("name", st.name)
                .put("genre", st.genre)
                .toString()
            httpPostJson("http://127.0.0.1:8080/api/radio/play", body)
            handler.postDelayed({ refreshMusicSnapshotFromService() }, 300L)
        }
        Toast.makeText(this, "Включаю ${st.name}", Toast.LENGTH_SHORT).show()
    }

    private fun refreshMusicProviderAsync() {
        thread(name = "MusicProviderFetch", isDaemon = true) {
            val prov = runCatching {
                val conn = (URL("http://127.0.0.1:8080/api/music/provider").openConnection() as HttpURLConnection).apply {
                    connectTimeout = 1200
                    readTimeout = 1800
                }
                val body = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                conn.disconnect()
                JSONObject(body).optString("provider", "yandex").trim().lowercase()
            }.getOrDefault("yandex").let { if (it == "spotify") "spotify" else "yandex" }

            handler.post {
                if (isFinishing || isDestroyed) return@post
                val nextTab = if (!userPickedMusicTab) {
                    when {
                        uiState.musicSnap.sourceType == "radio" -> "radio"
                        prov == "spotify" -> "spotify"
                        else -> "yandex"
                    }
                } else {
                    uiState.musicSourceTab
                }
                uiState = uiState.copy(
                    daemonMusicProvider = prov,
                    musicSourceTab = nextTab
                )
            }
        }
    }

    @Suppress("SameParameterValue")
    private fun setDaemonMusicProvider(provider: String) {
        val clean = if (provider == "spotify") "spotify" else "yandex"
        uiState = uiState.copy(daemonMusicProvider = clean)
        postAsync("http://127.0.0.1:8080/api/music/provider", JSONObject().put("provider", clean).toString())
        Toast.makeText(
            this,
            if (clean == "spotify") "Spotify выбран основным источником музыки" else "Яндекс Музыка выбрана основным источником",
            Toast.LENGTH_SHORT
        ).show()
    }

    private fun openYandexMusicTab(tab: String?) {
        try {
            startActivity(Intent(this, YandexMusicActivity::class.java).apply {
                putExtra("provider", "yandex")
                if (!tab.isNullOrBlank()) putExtra("tab", tab)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            })
        } catch (t: Throwable) {
            Toast.makeText(this, "Не удалось открыть Яндекс Музыку: ${t.message}", Toast.LENGTH_SHORT).show()
        }
    }

    private fun openSpotifyBuiltIn() {
        try {
            startActivity(Intent(this, YandexMusicActivity::class.java).apply {
                putExtra("provider", "spotify")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            })
        } catch (t: Throwable) {
            Toast.makeText(this, "Не удалось открыть Spotify: ${t.message}", Toast.LENGTH_SHORT).show()
        }
    }

    private fun launchSpotifyTvApp() {
        launchPackageName("com.spotify.tv.android")
    }

    private fun openFullMusicSourceActivity() {
        when {
            uiState.musicSnap.sourceType == "radio" -> launchRadio()
            uiState.musicSourceTab == "spotify" || uiState.daemonMusicProvider == "spotify" -> openSpotifyBuiltIn()
            else -> launchYandexMusic()
        }
    }

    private fun sendMusicAction(action: String) {
        val svc = StationAudioService.instance
        if (svc != null) {
            svc.dispatchMusicAction(action)
        } else {
            sendMusicServiceCmd("action", action)
        }
    }

    private fun sendMusicServiceCmd(cmd: String, extraAction: String = "") {
        try {
            startForegroundService(Intent(this, StationAudioService::class.java).apply {
                action = StationAudioService.ACTION_MUSIC_CMD
                putExtra("cmd", cmd)
                if (extraAction.isNotEmpty()) putExtra("action", extraAction)
            })
        } catch (t: Throwable) {
            Toast.makeText(this, "Ошибка музыки: ${t.message}", Toast.LENGTH_SHORT).show()
        }
    }

    private fun cycleRingMode() {
        val order = StationCapabilities.ringModes
        val next = order[(order.indexOf(uiState.ringMode) + 1) % order.size]
        uiState = uiState.copy(ringMode = next)
        postAsync("http://127.0.0.1:8080/api/config", JSONObject().put("ledRing", JSONObject().put("mode", next)).toString())
    }

    private fun toggleMute() {
        val next = !uiState.micMuted
        uiState = uiState.copy(micMuted = next)
        postAsync("http://127.0.0.1:8080/api/config", JSONObject().put("audio", JSONObject().put("micMuted", next)).toString())
    }

    private fun cycleOutputRoute() {
        val order = StationCapabilities.audioRoutes
        val next = order[(order.indexOf(uiState.outputRoute) + 1) % order.size]
        uiState = uiState.copy(outputRoute = next)
        postAsync("http://127.0.0.1:8080/api/audio/route", JSONObject().put("route", next).toString())
    }

    private fun cycleEqPreset() {
        val order = StationCapabilities.eqPresets
        val next = order[(order.indexOf(uiState.eqPreset) + 1) % order.size]
        when (next) {
            "flat" -> eqBandsBuffer.fill(0f)
            "bass_boost" -> floatArrayOf(4.5f, 4f, 3f, 1.5f, 0f, -0.5f, 0f, 0.5f, 1f, 1f).copyInto(eqBandsBuffer)
            "vocal" -> floatArrayOf(-2f, -1f, 0f, 1.5f, 3f, 3.5f, 2f, 1f, 0.5f, -0.5f).copyInto(eqBandsBuffer)
            "night" -> floatArrayOf(-3f, -2.5f, -1.5f, 0f, 1f, 1f, 0.5f, -0.5f, -2f, -3f).copyInto(eqBandsBuffer)
            "rock" -> floatArrayOf(3.5f, 2.5f, 1f, -0.5f, -1f, 0f, 1.5f, 2.5f, 3.5f, 3.5f).copyInto(eqBandsBuffer)
            "electronic" -> floatArrayOf(4f, 3.5f, 2f, 0.5f, -0.5f, 0f, 1f, 2f, 3.5f, 4f).copyInto(eqBandsBuffer)
            else -> floatArrayOf(1f, 1.5f, 1f, 0.5f, 0f, 0f, 0.5f, 1f, 1.5f, 1.5f).copyInto(eqBandsBuffer)
        }
        uiState = uiState.copy(eqPreset = next, eqBands10 = eqBandsBuffer.toList())
        try {
            startForegroundService(Intent(this, StationAudioService::class.java).apply {
                action = StationAudioService.ACTION_SET_EQ
                putExtra(StationAudioService.EXTRA_PRESET, next)
            })
        } catch (_: Throwable) {}
        postAsync("http://127.0.0.1:8080/api/config", JSONObject().put("audio", JSONObject().put("eqPreset", next)).toString())
    }

    private fun stepEqChannel(ch: Int, dir: Int) {
        lastTouchEqEditMs = System.currentTimeMillis()
        var nextBass = uiState.bassBoost
        if (ch == 0) {
            nextBass = (nextBass + dir * 10).coerceIn(0, 100)
        } else {
            val b0 = (ch - 1) * 2
            val b1 = b0 + 1
            val curAvg = (eqBandsBuffer[b0] + eqBandsBuffer[b1]) * 0.5f
            val next = ((curAvg + dir * 1.5f).coerceIn(-12f, 12f) * 2f).roundToInt() / 2f
            eqBandsBuffer[b0] = next
            eqBandsBuffer[b1] = next
        }
        uiState = uiState.copy(
            eqPreset = "custom",
            bassBoost = nextBass,
            eqBands10 = eqBandsBuffer.toList()
        )
        try {
            StationAudioService.instance?.applyEq("custom", eqBandsBuffer.copyOf(), nextBass)
        } catch (_: Throwable) {}
        handler.removeCallbacks(pendingEqPushRunnable)
        handler.postDelayed(pendingEqPushRunnable, 220L)
    }

    private fun toggleCec() {
        val next = !uiState.cecStandbySent
        val cmd = if (next) "standby" else "wake"
        uiState = uiState.copy(cecStandbySent = next)
        postAsync("http://127.0.0.1:8080/api/remote/cec", JSONObject().put("cmd", cmd).toString())
        Toast.makeText(
            this,
            if (cmd == "standby") "Выключение ТВ отправлено" else "Включение ТВ отправлено",
            Toast.LENGTH_SHORT
        ).show()
    }

    private fun cycleVisualizerStyle() {
        val cur = LiveOrbState.visualizerStyle
        val curIdx = HOME_VISUALIZER_STYLES.indexOfFirst { it.first == cur }.takeIf { it >= 0 } ?: 0
        val (next, name) = HOME_VISUALIZER_STYLES[(curIdx + 1) % HOME_VISUALIZER_STYLES.size]
        LiveOrbState.visualizerStyle = next
        LiveOrbState.previewUntilMs = System.currentTimeMillis() + 8000L
        uiState = uiState.copy(visualizerStyle = next)
        Toast.makeText(this, "Визуализация экранчика: $name", Toast.LENGTH_SHORT).show()
        postAsync("http://127.0.0.1:8080/api/config", JSONObject().put("ledScreen", JSONObject().put("visualizerStyle", next)).toString())
    }

    private fun applyAssistantName(newName: String) {
        val clean = newName.trim().ifEmpty { "Алиса" }
        val patch = JSONObject().put("name", clean)
        var voice = uiState.assistantVoice
        val wantMale = AssistantPersonalities.isLikelyMaleName(clean)
        val curIsMale = AssistantPersonalities.isMaleVoice(voice)
        if (wantMale != curIsMale) {
            voice = AssistantPersonalities.defaultVoiceForName(clean)
            patch.put("voiceName", voice)
        }
        LiveOrbState.updateAssistantPersona(clean, voice)
        uiState = uiState.copy(assistantName = clean, assistantVoice = voice)
        syncOrbStateToUi()
        postAsync("http://127.0.0.1:8080/api/config", JSONObject().put("assistant", patch).toString())
        Toast.makeText(this, "Имя ассистента: «$clean»", Toast.LENGTH_SHORT).show()
    }

    private fun applyWakePhrase(id: String) {
        uiState = uiState.copy(assistantWakePhrase = id)
        postAsync("http://127.0.0.1:8080/api/config", JSONObject().put("assistant", JSONObject().put("wakePhrase", id)).toString())
        Toast.makeText(this, "Слово активации: ${if (id == "yandex") "Яндекс" else "Алиса"}", Toast.LENGTH_SHORT).show()
    }

    private fun applyAssistantVoice(voiceId: String) {
        LiveOrbState.updateAssistantPersona(uiState.assistantName, voiceId)
        uiState = uiState.copy(assistantVoice = voiceId)
        syncOrbStateToUi()
        postAsync("http://127.0.0.1:8080/api/config", JSONObject().put("assistant", JSONObject().put("voiceName", voiceId)).toString())
        val lbl = StationCapabilities.voices.firstOrNull { it.first == voiceId }?.second ?: voiceId
        Toast.makeText(this, "Голос: $lbl", Toast.LENGTH_SHORT).show()
    }

    private fun applyAssistantPrompt(fullPrompt: String) {
        uiState = uiState.copy(assistantPrompt = fullPrompt)
        postAsync("http://127.0.0.1:8080/api/config", JSONObject().put("assistant", JSONObject().put("systemPrompt", fullPrompt)).toString())
        val lbl = AssistantPersonalities.presets.firstOrNull { it.third == fullPrompt }?.second ?: "Характер"
        Toast.makeText(this, "Характер: $lbl", Toast.LENGTH_SHORT).show()
    }

    private fun toggleEchoGuard() {
        val next = !uiState.echoGuard
        uiState = uiState.copy(echoGuard = next)
        postAsync("http://127.0.0.1:8080/api/config", JSONObject().put("assistant", JSONObject().put("echoGuard", next)).toString())
    }

    private fun toggleFreeBargeIn() {
        val next = !uiState.freeBargeIn
        uiState = uiState.copy(freeBargeIn = next)
        postAsync("http://127.0.0.1:8080/api/config", JSONObject().put("assistant", JSONObject().put("freeBargeIn", next)).toString())
    }

    private fun toggleAssistantEnabled() {
        val next = !uiState.assistantEnabled
        uiState = uiState.copy(assistantEnabled = next)
        postAsync("http://127.0.0.1:8080/api/config", JSONObject().put("assistant", JSONObject().put("enabled", next)).toString())
        Toast.makeText(
            this,
            if (next) "Голосовой ассистент включён" else "Голосовой ассистент выключен",
            Toast.LENGTH_SHORT
        ).show()
    }

    private fun toggleQuickCommands() {
        val next = !uiState.assistantQuickCommands
        uiState = uiState.copy(assistantQuickCommands = next)
        postAsync("http://127.0.0.1:8080/api/config", JSONObject().put("assistant", JSONObject().put("quickCommands", next)).toString())
    }

    private fun toggleAssistantChime() {
        val next = !uiState.assistantChimeEnabled
        uiState = uiState.copy(assistantChimeEnabled = next)
        postAsync("http://127.0.0.1:8080/api/config", JSONObject().put("assistant", JSONObject().put("chimeEnabled", next)).toString())
    }

    private fun applyAssistantRouting(routing: String) {
        uiState = uiState.copy(assistantRouting = routing)
        postAsync("http://127.0.0.1:8080/api/config", JSONObject().put("assistant", JSONObject().put("routing", routing)).toString())
        Toast.makeText(this, "Режим: ${homeRoutingLabel(routing)}", Toast.LENGTH_SHORT).show()
    }

    private fun applyLocalReplyVoice(mode: String) {
        uiState = uiState.copy(assistantLocalReplyVoice = mode)
        postAsync("http://127.0.0.1:8080/api/config", JSONObject().put("assistant", JSONObject().put("localReplyVoice", mode)).toString())
        Toast.makeText(this, "Локальный ответ: ${homeLocalReplyVoiceLabel(mode)}", Toast.LENGTH_SHORT).show()
    }

    private fun applyLiveCommandReply(mode: String) {
        uiState = uiState.copy(assistantLiveCommandReply = mode)
        postAsync("http://127.0.0.1:8080/api/config", JSONObject().put("assistant", JSONObject().put("liveCommandReply", mode)).toString())
        Toast.makeText(this, "Ответ на команду: ${homeLiveCommandReplyLabel(mode)}", Toast.LENGTH_SHORT).show()
    }

    private fun updateRemoteBinding(field: String, nextValue: String) {
        uiState = when (field) {
            "remoteShort" -> uiState.copy(remoteShort = nextValue)
            "remoteDouble" -> uiState.copy(remoteDouble = nextValue)
            "remoteLong" -> uiState.copy(remoteLong = nextValue)
            "remotePlayDouble" -> uiState.copy(remotePlayDouble = nextValue)
            "remoteLeftLong" -> uiState.copy(remoteLeftLong = nextValue)
            "remoteRightLong" -> uiState.copy(remoteRightLong = nextValue)
            "remoteBackLong" -> uiState.copy(remoteBackLong = nextValue)
            else -> uiState
        }
        postAsync("http://127.0.0.1:8080/api/config", JSONObject().put("input", JSONObject().put(field, nextValue)).toString())
    }

    private fun openTimersModal() {
        timersModalState = timersModalState.copy(visible = true)
        uiState = uiState.copy(activeModal = HomeModal.TIMERS)
        thread(isDaemon = true) { pollDaemonStatus() }
    }

    private fun openKeyboardImeModal() {
        uiState = uiState.copy(
            imeStatus = HomeImeStatus(loading = true),
            activeModal = HomeModal.KEYBOARD_IME
        )
        queryImeStatus(activate = false)
    }

    private fun queryImeStatus(activate: Boolean) {
        thread(isDaemon = true) {
            var parsed: JSONObject? = null
            try {
                val conn = (URL("http://127.0.0.1:8080/api/system/ime").openConnection() as HttpURLConnection).apply {
                    connectTimeout = 1500
                    readTimeout = if (activate) 8000 else 2000
                    requestMethod = if (activate) "POST" else "GET"
                    if (activate) {
                        doOutput = true
                        setRequestProperty("Content-Type", "application/json")
                        outputStream.use { it.write("{}".toByteArray()) }
                    }
                }
                val code = conn.responseCode
                val body = (if (code in 200..299) conn.inputStream else conn.errorStream)?.bufferedReader()?.use { it.readText() }
                conn.disconnect()
                if (!body.isNullOrBlank()) parsed = JSONObject(body)
            } catch (_: Throwable) {}

            runOnUiThread {
                if (parsed == null) {
                    val cur = runCatching {
                        Settings.Secure.getString(contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD).orEmpty()
                    }.getOrDefault("")
                    uiState = uiState.copy(
                        imeStatus = HomeImeStatus(
                            loading = false,
                            fallbackText = "Текущая клавиатура: ${cur.ifBlank { "не выбрана" }}\nПоказ с пультом: локальная проверка"
                        )
                    )
                } else {
                    uiState = uiState.copy(
                        imeStatus = HomeImeStatus(
                            loading = false,
                            installed = parsed.optBoolean("installed", false),
                            enabled = parsed.optBoolean("enabled", false),
                            selected = parsed.optBoolean("selected", false),
                            showWithHardKeyboard = parsed.optBoolean("showWithHardKeyboard", false),
                            defaultIme = parsed.optString("defaultIme", "")
                        )
                    )
                    if (activate) {
                        val ok = parsed.optBoolean("ok", false)
                        Toast.makeText(
                            this,
                            if (ok) "Клавиатура OpenStation активирована" else "OpenStationIME не установлена — запустите OTA-восстановление",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                }
            }
        }
    }

    private fun openOtaModal() {
        uiState = uiState.copy(activeModal = HomeModal.OTA_UPDATE)
        handler.removeCallbacks(otaPollRunnable)
        handler.post(otaPollRunnable)
    }

    private fun applyOtaUi(ota: JSONObject?) {
        if (ota == null) return
        uiState = uiState.copy(otaJson = ota)
        val otaState = ota.optString("state")
        if (otaState in setOf("downloading", "verifying", "installing", "restarting") && !isFinishing) {
            try {
                if (uiState.activeModal == HomeModal.OTA_UPDATE) {
                    handler.removeCallbacks(otaPollRunnable)
                    uiState = uiState.copy(activeModal = HomeModal.NONE)
                }
                startActivity(Intent(this, OtaProgressActivity::class.java).apply {
                    putExtra("targetVersion", ota.optString("latestVersion", ""))
                    addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
                })
            } catch (_: Exception) {}
        }
    }

    // -----------------------------------------------------------------------------------------
    // PLUGINS & RSS API
    // -----------------------------------------------------------------------------------------
    private fun applyRssSnapshot(snap: RssFeedSnapshot?) {
        if (snap == null) return
        uiState = uiState.copy(
            rssEnabled = snap.enabled,
            rssLoading = false,
            rssRefreshing = snap.refreshing,
            rssItems = snap.items,
            rssShowSource = snap.showSource,
            rssTickerSpeed = snap.tickerSpeed,
            rssUpdatedAt = snap.updatedAt,
            rssEnabledSourcesCount = snap.enabledSourcesCount,
            rssTotalSourcesCount = snap.totalSourcesCount
        )
    }

    private fun refreshRssAsync() {
        lastRssPollMs = SystemClock.elapsedRealtime()
        thread(name = "RssFetch", isDaemon = true) {
            var snap: RssFeedSnapshot? = null
            var disabled = false
            try {
                val conn = (URL("http://127.0.0.1:8080/api/plugins/rss/feed").openConnection() as HttpURLConnection).apply {
                    connectTimeout = 1500
                    readTimeout = 4000
                }
                val code = conn.responseCode
                if (code == 200) {
                    val body = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                    snap = HomeRssPolicy.parseFeedJson(body)
                } else if (code == 409) {
                    disabled = true
                }
                conn.disconnect()
            } catch (_: Throwable) {}
            handler.post {
                if (isFinishing || isDestroyed) return@post
                if (disabled) {
                    uiState = uiState.copy(rssEnabled = false, rssLoading = false, rssRefreshing = false)
                } else if (snap != null) {
                    applyRssSnapshot(snap)
                } else {
                    uiState = uiState.copy(rssLoading = false)
                }
            }
        }
    }

    private fun refreshRssNowFromModal() {
        uiState = uiState.copy(rssRefreshing = true)
        thread(name = "RssRefreshNow", isDaemon = true) {
            val res = postPluginApi(
                "/api/plugins/action",
                JSONObject().put("id", "rss").put("actionId", "refresh")
            )
            val snap = res?.let { HomeRssPolicy.parseFeedObject(it, fallbackEnabled = true) }
            handler.post {
                if (isFinishing || isDestroyed) return@post
                if (snap != null) {
                    applyRssSnapshot(snap)
                } else {
                    uiState = uiState.copy(rssRefreshing = false)
                }
                val msg = res?.optString("message").takeUnless { it.isNullOrBlank() }
                    ?: res?.optString("error").takeUnless { it.isNullOrBlank() }
                    ?: if (res?.optBoolean("ok", false) == true) "Лента обновлена" else "Не удалось обновить RSS"
                Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun openRssArticle(item: HomeRssItem) {
        val canFetch = item.link.isNotBlank()
        uiState = uiState.copy(
            activeModal = HomeModal.RSS_ARTICLE,
            selectedRssItem = item,
            rssArticleLoading = canFetch,
            rssArticleText = item.summary,
            rssArticleError = ""
        )
        if (!canFetch) return
        thread(name = "RssArticleFetch", isDaemon = true) {
            var fetchedText = ""
            var errMsg = ""
            try {
                val encoded = URLEncoder.encode(item.link, "UTF-8")
                val conn = (URL("http://127.0.0.1:8080/api/plugins/rss/article?url=$encoded")
                    .openConnection() as HttpURLConnection).apply {
                    connectTimeout = 2000
                    readTimeout = 9000
                }
                val code = conn.responseCode
                val stream = if (code in 200..299) conn.inputStream else conn.errorStream
                val body = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
                conn.disconnect()
                val parsed = HomeRssPolicy.parseArticleJson(body)
                if (parsed != null && parsed.ok && parsed.text.isNotBlank()) {
                    fetchedText = parsed.text
                } else {
                    errMsg = parsed?.error?.ifBlank { "HTTP $code" } ?: "HTTP $code"
                }
            } catch (t: Throwable) {
                errMsg = t.message ?: "Нет связи со службой"
            }
            handler.post {
                if (isFinishing || isDestroyed) return@post
                val cur = uiState.selectedRssItem ?: return@post
                if (uiState.activeModal != HomeModal.RSS_ARTICLE || cur.link != item.link || cur.title != item.title) {
                    return@post
                }
                val best = HomeRssPolicy.pickBestArticleText(item.summary, fetchedText)
                uiState = uiState.copy(
                    rssArticleLoading = false,
                    rssArticleText = best,
                    rssArticleError = if (best.isBlank()) errMsg else ""
                )
            }
        }
    }

    private fun refreshPluginsAsync() {
        thread(name = "PluginsFetch", isDaemon = true) {
            var rssSnap: RssFeedSnapshot? = null
            val items = try {
                val conn = (URL("http://127.0.0.1:8080/api/plugins").openConnection() as HttpURLConnection).apply {
                    connectTimeout = 1500
                    readTimeout = 4000
                }
                val body = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                conn.disconnect()
                rssSnap = HomeRssPolicy.parseFromPluginsListJson(body)
                val arr = JSONObject(body).optJSONArray("plugins") ?: JSONArray()
                (0 until arr.length()).mapNotNull { i ->
                    val o = arr.optJSONObject(i) ?: return@mapNotNull null
                    val acts = o.optJSONArray("actions") ?: JSONArray()
                    HomePluginItem(
                        id = o.optString("id"),
                        name = o.optString("name", o.optString("id")),
                        category = o.optString("category"),
                        description = o.optString("description"),
                        enabled = o.optBoolean("enabled", false),
                        lastError = o.optString("lastError"),
                        actions = (0 until acts.length()).mapNotNull { j ->
                            val a = acts.optJSONObject(j) ?: return@mapNotNull null
                            a.optString("id") to a.optString("label", a.optString("id"))
                        }
                    )
                }.filter { it.id.isNotBlank() }
            } catch (_: Throwable) {
                null
            }
            handler.post {
                if (isFinishing || isDestroyed) return@post
                uiState = if (items == null) {
                    uiState.copy(plugins = emptyList(), pluginsLoading = false, pluginsOffline = true)
                } else {
                    uiState.copy(plugins = items, pluginsLoading = false, pluginsOffline = false)
                }
                applyRssSnapshot(rssSnap)
            }
        }
    }

    private fun postPluginApi(path: String, body: JSONObject): JSONObject? {
        return try {
            val conn = (URL("http://127.0.0.1:8080$path").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                connectTimeout = 1500
                readTimeout = 30000
                setRequestProperty("Content-Type", "application/json")
            }
            conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            val stream = if (conn.responseCode in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            conn.disconnect()
            JSONObject(text)
        } catch (_: Throwable) {
            null
        }
    }

    private fun togglePlugin(p: HomePluginItem) {
        thread(name = "PluginToggle", isDaemon = true) {
            val nextEnabled = !p.enabled
            val res = postPluginApi("/api/plugins/toggle", JSONObject().put("id", p.id).put("enabled", nextEnabled))
            handler.post {
                if (res == null || !res.optBoolean("ok", false)) {
                    Toast.makeText(
                        this,
                        "Не удалось переключить «${p.name}»: ${res?.optString("error") ?: "нет связи"}",
                        Toast.LENGTH_SHORT
                    ).show()
                } else {
                    if (p.id == "rss") {
                        uiState = uiState.copy(rssEnabled = nextEnabled, rssLoading = nextEnabled && uiState.rssItems.isEmpty())
                        if (nextEnabled) refreshRssAsync()
                    }
                    Toast.makeText(
                        this,
                        "«${p.name}» ${if (nextEnabled) "включён" else "выключен"}",
                        Toast.LENGTH_SHORT
                    ).show()
                }
                refreshPluginsAsync()
            }
        }
    }

    private fun runPluginAction(p: HomePluginItem, actionId: String, label: String) {
        thread(name = "PluginAction", isDaemon = true) {
            val res = postPluginApi("/api/plugins/action", JSONObject().put("id", p.id).put("actionId", actionId))
            handler.post {
                val ok = res?.optBoolean("ok", false) == true
                val msg = res?.optString("message").takeUnless { it.isNullOrBlank() }
                    ?: res?.optString("error").takeUnless { it.isNullOrBlank() }
                    ?: if (ok) "Готово" else "Нет связи с openstationd"
                Toast.makeText(this, "$label: $msg", Toast.LENGTH_LONG).show()
                refreshPluginsAsync()
                if (p.id == "rss") refreshRssAsync()
            }
        }
    }

    private fun postAsync(url: String, jsonBody: String) {
        thread(isDaemon = true) { httpPostJson(url, jsonBody) }
    }

    private fun httpPostJson(url: String, jsonBody: String) {
        try {
            val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                connectTimeout = 900
                readTimeout = 900
                setRequestProperty("Content-Type", "application/json")
            }
            conn.outputStream.use { it.write(jsonBody.toByteArray(Charsets.UTF_8)) }
            conn.responseCode
            conn.disconnect()
        } catch (_: Throwable) {}
    }
}
