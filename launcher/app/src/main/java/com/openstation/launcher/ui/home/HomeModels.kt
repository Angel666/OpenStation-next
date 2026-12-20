package com.openstation.launcher.ui.home

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.drawable.Drawable
import com.openstation.launcher.BuildConfig
import com.openstation.launcher.music.YmPlayerSnapshot
import com.openstation.launcher.station.HomeRssItem
import com.openstation.launcher.station.ScreensaverIdlePolicy
import com.openstation.launcher.station.ScreensaverScenes
import com.openstation.launcher.station.StationAppsPolicy
import com.openstation.launcher.station.TvChannelShelf
import com.openstation.launcher.ui.theme.LiquidGlassKit
import org.json.JSONObject
import java.util.Locale

data class HomeAppEntry(
    val pkg: String,
    val label: String,
    val icon: Drawable,
    val intent: Intent,
    val leanback: Boolean,
    val isVirtual: Boolean = false,
    val subtitle: String? = null
)

data class HomePluginItem(
    val id: String,
    val name: String,
    val category: String,
    val description: String,
    val enabled: Boolean,
    val lastError: String,
    val actions: List<Pair<String, String>>
)

data class HomeRadioStationItem(
    val id: String,
    val name: String,
    val genre: String,
    val url: String,
    val codec: String,
    val bitrate: Int,
    val favorite: Boolean
)

data class HomePlaylistItem(
    val uid: String,
    val kind: String,
    val title: String,
    val trackCount: Int
)

enum class HomeSubScreen {
    NONE,
    FULL_AUDIO_PLAYER,
    ALL_APPS,
    SETTINGS
}

enum class SettingsTab(val title: String) {
    GENERAL("Станция"),
    APPEARANCE("Оформление"),
    SOUND_LIGHT("Звук и свет"),
    REMOTE_INPUT("Пульт и ТВ"),
    PLUGINS("Плагины")
}

enum class HomeModal {
    NONE,
    APPS_DRAWER,
    HOME_CUSTOMIZATION,
    STATION_SETTINGS,
    WEB_REMOTE_QR,
    ASSISTANT_PERSONA,
    BLIND_CONTROLS,
    KEYBOARD_IME,
    TIMERS,
    APP_CONTEXT_MENU,
    APP_INFO,
    HIDDEN_APPS,
    PLUGIN_DETAILS,
    RSS_READER,
    RSS_ARTICLE,
    OTA_UPDATE
}

data class HomeWidgetsConfig(
    val eq: Boolean = false,
    val bt: Boolean = false,
    val weather: Boolean = false,
    val remote: Boolean = false
)

data class HomeImeStatus(
    val loading: Boolean = true,
    val installed: Boolean = false,
    val enabled: Boolean = false,
    val selected: Boolean = false,
    val showWithHardKeyboard: Boolean = false,
    val defaultIme: String = "",
    val fallbackText: String = ""
)

data class HomeUiState(
    val currentPage: Int = 0, // 0 = Главная, 1 = Музыка, 2 = Ассистент
    val subScreen: HomeSubScreen = HomeSubScreen.NONE,
    val settingsTab: SettingsTab = SettingsTab.GENERAL,
    val themeId: String = LiquidGlassKit.currentThemeId,
    val topClock: String = "--:--",
    val topDate: String = "",
    val fullDate: String = "",
    val weatherTemp: Int = 0,
    val weatherCondition: String = "",
    val weatherConditionText: String = "",
    val weatherCity: String = "",
    val weatherValid: Boolean = false,
    val daemonOnline: Boolean = false,
    val fwVer: String = BuildConfig.VERSION_NAME,
    val volumePct: Int = 50,
    val micMuted: Boolean = false,
    val ringMode: String = "music",
    val outputRoute: String = "auto",
    val eqPreset: String = "balanced",
    val eqBands10: List<Float> = listOf(1f, 1.5f, 1f, 0.5f, 0f, 0f, 0.5f, 1f, 1.5f, 1.5f),
    val bassBoost: Int = 20,
    val visualizerStyle: String = "pulse_bars",
    val cecStandbySent: Boolean = false,
    val assistantState: String = "idle",
    val assistantEnabled: Boolean = true,
    val assistantName: String = "Алиса",
    val assistantWakePhrase: String = "alisa",
    val assistantWakeAvailablePhrases: Set<String> = emptySet(),
    val assistantVoice: String = "Aoede",
    val assistantPrompt: String = "",
    val assistantRouting: String = "offline",
    val assistantLocalReplyVoice: String = "screen",
    val assistantLiveCommandReply: String = "voice",
    val assistantQuickCommands: Boolean = true,
    val assistantChimeEnabled: Boolean = true,
    val geminiApiKeySet: Boolean = false,
    val liveUserText: String = "",
    val orbDisplayText: String = "",
    val startupShowActive: Boolean = false,
    val echoGuard: Boolean = true,
    val freeBargeIn: Boolean = false,
    val remoteShort: String = "assistant",
    val remoteDouble: String = "play_pause",
    val remoteLong: String = "next",
    val remotePlayDouble: String = "next",
    val remoteLeftLong: String = "prev",
    val remoteRightLong: String = "next",
    val remoteBackLong: String = "stop_alarm",
    val btEnabled: Boolean = false,
    val btDiscoverable: Boolean = false,
    val remoteBonded: Boolean = false,
    val remoteName: String = "",
    val remoteBatteryPct: Int = -1,
    val widgets: HomeWidgetsConfig = HomeWidgetsConfig(),
    val screensaverMinutes: Int = ScreensaverIdlePolicy.DEFAULT_MINUTES,
    val screensaverScene: String = ScreensaverScenes.SCENE_AUTO,
    val localIp: String = "127.0.0.1",
    val musicSnap: YmPlayerSnapshot = YmPlayerSnapshot(),
    val coverBitmap: Bitmap? = null,
    val musicSourceTab: String = "yandex", // "yandex", "radio", "spotify"
    val daemonMusicProvider: String = "yandex",
    val spotifyTvInstalled: Boolean = false,
    val radioStationsPreview: List<HomeRadioStationItem> = emptyList(),
    val radioStationsLoading: Boolean = false,
    val ymPlaylistsPreview: List<HomePlaylistItem> = emptyList(),
    val ymPlaylistsLoading: Boolean = false,
    val apps: List<HomeAppEntry> = emptyList(),
    val favoriteAppPkgs: Set<String> = emptySet(),
    val hiddenApps: Set<String> = emptySet(),
    val reorderingPkg: String? = null,
    val tvChannelShelves: List<TvChannelShelf> = emptyList(),
    val tvChannelsRefreshing: Boolean = false,
    val plugins: List<HomePluginItem> = emptyList(),
    val pluginsLoading: Boolean = true,
    val pluginsOffline: Boolean = false,
    val rssEnabled: Boolean = true,
    val rssLoading: Boolean = false,
    val rssRefreshing: Boolean = false,
    val rssItems: List<HomeRssItem> = emptyList(),
    val rssShowSource: Boolean = true,
    val rssTickerSpeed: String = "normal",
    val rssUpdatedAt: Long = 0L,
    val rssEnabledSourcesCount: Int = 0,
    val rssTotalSourcesCount: Int = 0,
    val otaJson: JSONObject? = null,
    val timersCount: Int = 0,
    val alarmsEnabledCount: Int = 0,
    val ringingAlarmIsTimer: Boolean? = null,
    val activeModal: HomeModal = HomeModal.NONE,
    val selectedApp: HomeAppEntry? = null,
    val selectedPlugin: HomePluginItem? = null,
    val selectedRssItem: HomeRssItem? = null,
    val rssArticleLoading: Boolean = false,
    val rssArticleText: String = "",
    val rssArticleError: String = "",
    val imeStatus: HomeImeStatus = HomeImeStatus()
)

val HOME_VISUALIZER_STYLES = listOf(
    "stock_wave" to "Волна Макс",
    "stock_pads" to "Плитки Макс",
    "stock_bricks" to "Кирпичики Макс",
    "stock_fluid" to "Жидкость Макс",
    "pulse_bars" to "Эквалайзер",
    "beat_wave" to "Аудио-волна",
    "bass_nova" to "Бас-нова",
    "mirror_meter" to "Зеркало",
    "spark_burst" to "Искры",
    "vu_plasma" to "VU-плазма",
    "track_title" to "Трек"
)

fun homeVisualizerLabel(style: String): String =
    HOME_VISUALIZER_STYLES.firstOrNull { it.first == style }?.second ?: "Эквалайзер"

fun homeRingLabel(mode: String): String = when (mode) {
    "rainbow" -> "Радуга"
    "solid" -> "Свет"
    "breathe" -> "Дыхание"
    "spinner" -> "Круг"
    "spectrum", "music" -> "Спектр"
    "off" -> "Выкл"
    else -> mode
}

fun homeRouteLabel(route: String): String = when (route) {
    "speakers" -> "Колонка"
    "headphones" -> "Наушники"
    "hdmi" -> "HDMI"
    "both" -> "Вместе"
    else -> "Авто"
}

fun homeEqLabel(preset: String): String = when (preset) {
    "bass_boost" -> "Бас+"
    "vocal" -> "Вокал"
    "night" -> "Ночь"
    "rock" -> "Рок"
    "electronic" -> "Клуб"
    "flat" -> "Обычный"
    "custom" -> "Кастом"
    else -> "Баланс"
}

fun homeRoutingLabel(routing: String): String = when (routing) {
    "live" -> "Gemini Live"
    "hybrid" -> "Гибрид"
    "pc" -> "ПК (Ollama)"
    "cloud" -> "Облако LLM"
    else -> "Офлайн"
}

fun homeLocalReplyVoiceLabel(mode: String): String = when (mode) {
    "clips" -> "Фразы"
    "tts" -> "Голос TTS"
    else -> "Экран"
}

fun homeLiveCommandReplyLabel(mode: String): String = when (mode) {
    "screen" -> "Только экран"
    "screen_chime" -> "Экран + звук"
    "silent" -> "Тихо"
    else -> "Голосом"
}

fun formatDurationMs(ms: Long): String {
    val secTotal = (ms / 1000L).coerceAtLeast(0L)
    val m = secTotal / 60L
    val s = secTotal % 60L
    return String.format(Locale.US, "%02d:%02d", m, s)
}

fun appsCountLabel(n: Int): String {
    val m100 = n % 100
    val m10 = n % 10
    val word = when {
        m100 in 11..14 -> "приложений"
        m10 == 1 -> "приложение"
        m10 in 2..4 -> "приложения"
        else -> "приложений"
    }
    return "$n $word"
}

fun isPinnedMarket(pkg: String): Boolean = pkg == StationAppsPolicy.PKG_OPENSTATION_APPS
