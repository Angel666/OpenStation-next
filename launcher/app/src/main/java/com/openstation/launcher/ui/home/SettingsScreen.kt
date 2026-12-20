package com.openstation.launcher.ui.home

import android.graphics.BitmapFactory
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Equalizer
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.InstallMobile
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material.icons.rounded.Lightbulb
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.RssFeed
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.SettingsRemote
import androidx.compose.material.icons.rounded.Speaker
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import com.openstation.launcher.R
import com.openstation.launcher.station.ScreensaverScenes
import com.openstation.launcher.station.SetupAddress
import com.openstation.launcher.station.StationCapabilities
import com.openstation.launcher.ui.components.HomeEqWidget
import com.openstation.launcher.ui.components.TvActionButton
import com.openstation.launcher.ui.components.TvButtonTone
import com.openstation.launcher.ui.components.TvCardContainer
import com.openstation.launcher.ui.components.TvPill
import com.openstation.launcher.ui.components.TvSectionHeader
import com.openstation.launcher.ui.components.TvSettingActionRow
import com.openstation.launcher.ui.components.TvSettingSwitchRow
import com.openstation.launcher.ui.components.rememberDrawableBitmap
import com.openstation.launcher.ui.components.rememberUrlImageBitmap
import com.openstation.launcher.ui.theme.LiquidGlassKit
import com.openstation.launcher.ui.theme.LocalOpenStationPalette
import com.openstation.launcher.util.QrGenerator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private data class SettingsTileSpec(
    val icon: ImageVector,
    val title: String,
    val value: String,
    val activeHighlight: Boolean = false,
    val onClick: () -> Unit
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    state: HomeUiState,
    onSelectTab: (SettingsTab) -> Unit,
    onBack: () -> Unit,
    // General & System
    onOpenOtaDialog: () -> Unit,
    onOpenWebRemoteQr: () -> Unit,
    onOpenTimers: () -> Unit,
    onOpenWizard: () -> Unit,
    onOpenMiscRepair: () -> Unit,
    onOpenAndroidSettings: () -> Unit,
    // Appearance & Home
    onCycleSaverMinutes: () -> Unit,
    onCycleSaverScene: () -> Unit,
    onOpenScreensaverNow: () -> Unit,
    onSelectTheme: (String) -> Unit,
    onToggleWidget: (String) -> Unit,
    onToggleTvChannel: (String, Boolean) -> Unit,
    onRefreshTvChannels: () -> Unit,
    onOpenAllApps: () -> Unit,
    onOpenHiddenApps: () -> Unit,
    onOpenMarket: () -> Unit,
    // Sound & Light
    onCycleRoute: () -> Unit,
    onCycleEq: () -> Unit,
    onStepEqChannel: (Int, Int) -> Unit,
    onEqAdjustingChanged: (Boolean) -> Unit,
    onToggleMute: () -> Unit,
    onCycleRing: () -> Unit,
    onCycleVisualizer: () -> Unit,
    onToggleBt: () -> Unit,
    // Remote & TV
    onToggleCec: () -> Unit,
    onFindRemote: () -> Unit,
    onOpenRemoteSetup: () -> Unit,
    onOpenKeyboard: () -> Unit,
    onCycleRemoteBinding: (field: String, nextValue: String) -> Unit,
    // Plugins
    onRefreshPlugins: () -> Unit,
    onTogglePlugin: (HomePluginItem) -> Unit,
    onOpenPluginDetails: (HomePluginItem) -> Unit
) {
    val palette = LocalOpenStationPalette.current
    val context = LocalContext.current
    val listState = rememberLazyListState()
    val tabRequesters = remember {
        SettingsTab.entries.associateWith { FocusRequester() }
    }

    LaunchedEffect(state.subScreen, state.activeModal) {
        if (state.subScreen == HomeSubScreen.SETTINGS && state.activeModal == HomeModal.NONE) {
            runCatching { tabRequesters[state.settingsTab]?.requestFocus() }
        }
    }

    LaunchedEffect(state.settingsTab) {
        listState.scrollToItem(0)
        if (state.settingsTab == SettingsTab.PLUGINS) {
            onRefreshPlugins()
        } else if (state.settingsTab == SettingsTab.APPEARANCE && state.tvChannelShelves.isEmpty()) {
            onRefreshTvChannels()
        }
    }

    val stationHeroBitmap by produceState<ImageBitmap?>(initialValue = null) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                BitmapFactory.decodeResource(
                    context.resources,
                    R.drawable.sprite_station_hero,
                    BitmapFactory.Options().apply { inSampleSize = 2 }
                )?.asImageBitmap()
            }.getOrNull()
        }
    }

    val setupUrl = remember(state.localIp) { SetupAddress.webUrl(state.localIp) }
    val qrBitmap = remember(setupUrl) {
        setupUrl?.let { QrGenerator.generateBitmap(it, 200)?.asImageBitmap() }
    }
    val actionLabels = remember {
        mapOf(
            "assistant" to "Алиса",
            "play_pause" to "Пауза / Воспроизведение",
            "next" to "Следующий трек",
            "prev" to "Предыдущий трек",
            "mic_mute" to "Микрофон вкл/выкл",
            "stop_alarm" to "Стоп таймера/будильника",
            "led_cycle" to "Сменить подсветку",
            "bt_toggle" to "Bluetooth колонка",
            "vol_up" to "Громче",
            "vol_down" to "Тише",
            "push_to_talk" to "Рация (пока держат)",
            "launcher" to "Домой (ТВ)",
            "none" to "Ничего"
        )
    }
    val longCycle = remember(StationCapabilities.inputActions) {
        (StationCapabilities.inputActions.filter { it != "none" } + listOf("push_to_talk", "none")).distinct()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(top = 6.dp)
    ) {
        // Settings Subheader: Back button + Tab pills
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            TvActionButton(
                text = "Назад",
                onClick = onBack,
                tone = TvButtonTone.Secondary,
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 9.dp),
                leading = {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = null,
                        modifier = Modifier.size(17.dp)
                    )
                }
            )

            LazyRow(
                modifier = Modifier.weight(1f),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(horizontal = 4.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                items(SettingsTab.entries, key = { it.name }) { tab ->
                    TvPill(
                        text = tab.title,
                        selected = (state.settingsTab == tab),
                        onClick = { onSelectTab(tab) },
                        modifier = Modifier.focusRequester(tabRequesters.getValue(tab))
                    )
                }
            }
        }

        // Scrollable Content per Tab
        LazyColumn(
            state = listState,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentPadding = PaddingValues(top = 10.dp, bottom = 36.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            when (state.settingsTab) {
                SettingsTab.GENERAL -> {
                    val otaAvail = state.otaJson?.optBoolean("updateAvailable", false) == true
                    val otaBusy = state.otaJson?.optBoolean("busy", false) == true
                    val otaPct = state.otaJson?.optInt("progressPct", 0) ?: 0
                    val otaLatestVer = state.otaJson?.optString("latestVersion", "").orEmpty()
                    val otaButtonLabel = when {
                        otaBusy -> "OTA $otaPct%"
                        otaAvail && otaLatestVer.isNotBlank() -> "Обновить до v$otaLatestVer"
                        otaAvail -> "Доступно обновление"
                        else -> "Обновления (OTA)"
                    }
                    val timersSub = when {
                        state.ringingAlarmIsTimer == true -> "Сработал таймер!"
                        state.ringingAlarmIsTimer == false -> "Звонит будильник!"
                        state.timersCount > 0 && state.alarmsEnabledCount > 0 ->
                            "Таймеров: ${state.timersCount} · будильников: ${state.alarmsEnabledCount}"
                        state.timersCount > 0 -> "Активных таймеров: ${state.timersCount}"
                        state.alarmsEnabledCount > 0 -> "Будильников: ${state.alarmsEnabledCount}"
                        else -> "Нет активных"
                    }

                    item(key = "gen_station_hero") {
                        TvCardContainer(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 24.dp),
                            cornerRadius = 20.dp,
                            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                if (stationHeroBitmap != null) {
                                    Image(
                                        bitmap = stationHeroBitmap!!,
                                        contentDescription = "Яндекс Станция Макс",
                                        contentScale = ContentScale.Fit,
                                        modifier = Modifier.size(width = 96.dp, height = 108.dp)
                                    )
                                    Spacer(Modifier.width(16.dp))
                                }

                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "Яндекс Станция Макс",
                                        style = MaterialTheme.typography.headlineSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = palette.textPrimary
                                    )
                                    Spacer(Modifier.height(6.dp))
                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        TvPill(
                                            text = if (state.daemonOnline) "Система онлайн · v${state.fwVer}" else "Ожидание службы...",
                                            selected = false,
                                            badgeColor = if (state.daemonOnline) palette.success else palette.warning
                                        )
                                        TvPill(text = "IP ${state.localIp}", selected = false)
                                        TvPill(text = "Громкость ${state.volumePct}%", selected = false)
                                    }
                                    Spacer(Modifier.height(14.dp))
                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        TvActionButton(
                                            text = otaButtonLabel,
                                            onClick = onOpenOtaDialog,
                                            tone = if (otaAvail && !otaBusy) TvButtonTone.Primary else TvButtonTone.Secondary,
                                            leading = {
                                                Icon(Icons.Rounded.SystemUpdate, null, modifier = Modifier.size(17.dp))
                                            }
                                        )
                                        TvActionButton(
                                            text = "Таймеры и будильники ($timersSub)",
                                            onClick = onOpenTimers,
                                            tone = if (state.ringingAlarmIsTimer != null) TvButtonTone.Danger else TvButtonTone.Secondary,
                                            leading = {
                                                Icon(Icons.Rounded.Timer, null, modifier = Modifier.size(17.dp))
                                            }
                                        )
                                    }
                                }

                                Spacer(Modifier.width(14.dp))

                                // Web Remote QR Card
                                Surface(
                                    onClick = onOpenWebRemoteQr,
                                    shape = ClickableSurfaceDefaults.shape(shape = RoundedCornerShape(16.dp)),
                                    scale = ClickableSurfaceDefaults.scale(focusedScale = 1.05f),
                                    colors = ClickableSurfaceDefaults.colors(
                                        containerColor = palette.surface2,
                                        contentColor = palette.textPrimary,
                                        focusedContainerColor = palette.surface3,
                                        focusedContentColor = palette.textPrimary
                                    ),
                                    border = ClickableSurfaceDefaults.border(
                                        border = Border(BorderStroke(1.dp, palette.border.copy(alpha = 0.7f))),
                                        focusedBorder = Border(BorderStroke(2.dp, palette.focusBorder))
                                    )
                                ) {
                                    Column(
                                        modifier = Modifier.padding(10.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally
                                    ) {
                                        if (qrBitmap != null) {
                                            Box(
                                                modifier = Modifier
                                                    .size(84.dp)
                                                    .clip(RoundedCornerShape(10.dp))
                                                    .background(Color(0xFFF8FAFC))
                                                    .padding(5.dp)
                                            ) {
                                                Image(
                                                    bitmap = qrBitmap,
                                                    contentDescription = "QR веб-пульта",
                                                    modifier = Modifier.fillMaxSize()
                                                )
                                            }
                                        } else {
                                            Box(
                                                modifier = Modifier
                                                    .size(84.dp)
                                                    .clip(RoundedCornerShape(10.dp))
                                                    .background(palette.surface3),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Rounded.QrCode2,
                                                    contentDescription = null,
                                                    tint = palette.textSecondary,
                                                    modifier = Modifier.size(38.dp)
                                                )
                                            }
                                        }
                                        Spacer(Modifier.height(6.dp))
                                        Text(
                                            text = "Веб-пульт",
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.Bold,
                                            color = palette.textPrimary
                                        )
                                        Text(
                                            text = if (setupUrl != null) "${state.localIp}:8080" else "Нет сети",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = palette.accent,
                                            maxLines = 1
                                        )
                                    }
                                }
                            }
                        }
                    }

                    item(key = "gen_system_tiles") {
                        val tiles = listOf(
                            SettingsTileSpec(
                                Icons.Rounded.AutoAwesome,
                                "Мастер настройки",
                                "Первичная конфигурация",
                                onClick = onOpenWizard
                            ),
                            SettingsTileSpec(
                                Icons.Rounded.Memory,
                                "Диагностика",
                                "Wi-Fi, Bluetooth и сеть",
                                onClick = onOpenMiscRepair
                            ),
                            SettingsTileSpec(
                                Icons.Rounded.Settings,
                                "Android ТВ",
                                "Системные параметры ОС",
                                onClick = onOpenAndroidSettings
                            )
                        )
                        Column(
                            modifier = Modifier.padding(horizontal = 24.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            TvSectionHeader(
                                title = "Система и обслуживание",
                                subtitle = "Диагностика модулей станции, мастер и системные настройки"
                            )
                            SettingsTilesRow(tiles, columns = 3)
                        }
                    }
                }

                SettingsTab.APPEARANCE -> {
                    item(key = "app_themes") {
                        Column(
                            modifier = Modifier.padding(horizontal = 24.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            TvSectionHeader(
                                title = "Тема и фон рабочего стола",
                                subtitle = "Меняет обои, поверхности карточек и акценты всего ТВ-лаунчера"
                            )
                            LiquidGlassKit.THEMES.chunked(3).forEach { rowThemes ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    rowThemes.forEach { theme ->
                                        val selected = theme.id == state.themeId
                                        val thumb = remember(theme.id) {
                                            LiquidGlassKit.loadThumbnail(context, theme.id, 128, 76)?.asImageBitmap()
                                        }
                                        TvCardContainer(
                                            modifier = Modifier.weight(1f),
                                            onClick = { onSelectTheme(theme.id) },
                                            selected = selected,
                                            cornerRadius = 14.dp,
                                            focusedScale = 1.03f,
                                            contentPadding = PaddingValues(12.dp)
                                        ) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                                            ) {
                                                if (thumb != null) {
                                                    Image(
                                                        bitmap = thumb,
                                                        contentDescription = theme.title,
                                                        contentScale = ContentScale.Crop,
                                                        modifier = Modifier
                                                            .size(width = 64.dp, height = 40.dp)
                                                            .clip(RoundedCornerShape(8.dp))
                                                    )
                                                }
                                                Column(modifier = Modifier.weight(1f)) {
                                                    Text(
                                                        text = theme.title,
                                                        style = MaterialTheme.typography.titleSmall,
                                                        fontWeight = FontWeight.Bold,
                                                        color = palette.textPrimary,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                    Text(
                                                        text = theme.subtitle,
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = palette.textSecondary,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                }
                                                if (selected) {
                                                    Icon(
                                                        imageVector = Icons.Rounded.Check,
                                                        contentDescription = "Выбрано",
                                                        tint = palette.accent,
                                                        modifier = Modifier.size(18.dp)
                                                    )
                                                }
                                            }
                                        }
                                    }
                                    repeat((3 - rowThemes.size).coerceAtLeast(0)) {
                                        Spacer(Modifier.weight(1f))
                                    }
                                }
                            }
                        }
                    }

                    item(key = "app_screensaver") {
                        Column(
                            modifier = Modifier.padding(horizontal = 24.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            TvSectionHeader(
                                title = "Заставка экрана",
                                subtitle = "Автозапуск при бездействии, сцена и ручной запуск заставки"
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                val delayText = if (state.screensaverMinutes == 0) {
                                    "Автозаставка: выкл"
                                } else {
                                    "Автозаставка: ${state.screensaverMinutes} мин"
                                }
                                TvActionButton(
                                    text = delayText,
                                    onClick = onCycleSaverMinutes,
                                    tone = TvButtonTone.Secondary,
                                    modifier = Modifier.weight(1f)
                                )
                                TvActionButton(
                                    text = "Сцена: ${ScreensaverScenes.preferenceLabel(state.screensaverScene)}",
                                    onClick = onCycleSaverScene,
                                    tone = TvButtonTone.Secondary,
                                    modifier = Modifier.weight(1f)
                                )
                                TvActionButton(
                                    text = "Включить сейчас",
                                    onClick = onOpenScreensaverNow,
                                    tone = TvButtonTone.Primary,
                                    leading = {
                                        Icon(Icons.Rounded.Bedtime, null, modifier = Modifier.size(17.dp))
                                    }
                                )
                            }
                        }
                    }

                    item(key = "app_widgets") {
                        Column(
                            modifier = Modifier.padding(horizontal = 24.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            TvSectionHeader(
                                title = "Виджеты на Главном экране",
                                subtitle = "Дополнительные карточки быстрого доступа под часами"
                            )
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    TvSettingSwitchRow(
                                        title = "Эквалайзер (Live EQ)",
                                        subtitle = "Полосы БАС · 60Hz–14kHz",
                                        checked = state.widgets.eq,
                                        onToggle = { onToggleWidget("widget_eq") },
                                        modifier = Modifier.weight(1f)
                                    )
                                    TvSettingSwitchRow(
                                        title = "Bluetooth колонка",
                                        subtitle = "Быстрое подключение телефона",
                                        checked = state.widgets.bt,
                                        onToggle = { onToggleWidget("widget_bt") },
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    TvSettingSwitchRow(
                                        title = "Поиск BLE-пульта",
                                        subtitle = "Заряд и звуковой сигнал",
                                        checked = state.widgets.remote,
                                        onToggle = { onToggleWidget("widget_remote") },
                                        modifier = Modifier.weight(1f)
                                    )
                                    Spacer(Modifier.weight(1f))
                                }
                            }
                        }
                    }

                    item(key = "app_tv_channels_header") {
                        TvSectionHeader(
                            title = "Каналы и полки на Главном",
                            subtitle = "Выберите, какие подборки от ТВ-приложений показывать на Главном экране",
                            modifier = Modifier.padding(horizontal = 24.dp),
                            trailing = {
                                TvActionButton(
                                    text = if (state.tvChannelsRefreshing) "Обновляю..." else "Обновить каналы",
                                    enabled = !state.tvChannelsRefreshing,
                                    onClick = onRefreshTvChannels,
                                    tone = TvButtonTone.Secondary,
                                    leading = {
                                        Icon(Icons.Rounded.Refresh, null, modifier = Modifier.size(16.dp))
                                    }
                                )
                            }
                        )
                    }

                    if (state.tvChannelShelves.isEmpty()) {
                        item(key = "app_tv_channels_empty") {
                            TvCardContainer(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 24.dp),
                                cornerRadius = 14.dp,
                                contentPadding = PaddingValues(16.dp)
                            ) {
                                Text(
                                    text = "Пока нет опубликованных каналов. Откройте TorWall, Televizor или другое ТВ-приложение и нажмите «Обновить каналы».",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = palette.textSecondary
                                )
                            }
                        }
                    } else {
                        val appIconByPkg = state.apps.associateBy { it.pkg }
                        items(state.tvChannelShelves.chunked(2), key = { pair -> "chs_${pair.first().key}" }) { pair ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 24.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                pair.forEach { shelf ->
                                    val chLogoBmp = rememberUrlImageBitmap(shelf.logoUri)
                                    val appIconBmp = rememberDrawableBitmap(appIconByPkg[shelf.packageName]?.icon, sizePx = 64)
                                    val badgeBmp = chLogoBmp ?: appIconBmp
                                    val cardsLabel = if (shelf.items.isNotEmpty()) "${shelf.items.size} карт." else "нет карточек"
                                    val sub = buildString {
                                        if (shelf.appLabel.isNotBlank()) append(shelf.appLabel).append(" · ")
                                        append(cardsLabel)
                                    }
                                    TvSettingSwitchRow(
                                        title = shelf.title,
                                        subtitle = sub,
                                        checked = shelf.enabled,
                                        onToggle = { onToggleTvChannel(shelf.key, !shelf.enabled) },
                                        modifier = Modifier.weight(1f),
                                        leadingContent = if (badgeBmp != null) {
                                            {
                                                Image(
                                                    bitmap = badgeBmp,
                                                    contentDescription = null,
                                                    contentScale = ContentScale.Crop,
                                                    modifier = Modifier
                                                        .size(34.dp)
                                                        .clip(RoundedCornerShape(9.dp))
                                                )
                                            }
                                        } else null
                                    )
                                }
                                if (pair.size == 1) Spacer(Modifier.weight(1f))
                            }
                        }
                    }

                    item(key = "app_apps_shortcuts") {
                        Column(
                            modifier = Modifier.padding(horizontal = 24.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            TvSectionHeader(
                                title = "Приложения и Маркет",
                                subtitle = "Управление установленными и скрытыми ТВ-приложениями"
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                TvActionButton(
                                    text = "Все приложения (${state.apps.size})",
                                    onClick = onOpenAllApps,
                                    tone = TvButtonTone.Secondary,
                                    leading = {
                                        Icon(Icons.Rounded.Apps, null, modifier = Modifier.size(17.dp))
                                    }
                                )
                                TvActionButton(
                                    text = "Маркет APK",
                                    onClick = onOpenMarket,
                                    tone = TvButtonTone.Secondary,
                                    leading = {
                                        Icon(Icons.Rounded.InstallMobile, null, modifier = Modifier.size(17.dp))
                                    }
                                )
                                if (state.hiddenApps.isNotEmpty()) {
                                    TvActionButton(
                                        text = "Скрытые приложения (${state.hiddenApps.size})",
                                        onClick = onOpenHiddenApps,
                                        tone = TvButtonTone.Secondary,
                                        leading = {
                                            Icon(Icons.Rounded.VisibilityOff, null, modifier = Modifier.size(17.dp))
                                        }
                                    )
                                }
                            }
                        }
                    }
                }

                SettingsTab.SOUND_LIGHT -> {
                    val soundTiles = listOf(
                        SettingsTileSpec(Icons.Rounded.Speaker, "Выход звука", homeRouteLabel(state.outputRoute), onClick = onCycleRoute),
                        SettingsTileSpec(Icons.Rounded.Equalizer, "Пресет EQ", homeEqLabel(state.eqPreset), onClick = onCycleEq),
                        SettingsTileSpec(
                            icon = if (state.micMuted) Icons.Rounded.MicOff else Icons.Rounded.Mic,
                            title = "Микрофон",
                            value = if (state.micMuted) "Выключен" else "Включён",
                            activeHighlight = state.micMuted,
                            onClick = onToggleMute
                        ),
                        SettingsTileSpec(Icons.Rounded.Lightbulb, "Кольцо LED", homeRingLabel(state.ringMode), onClick = onCycleRing),
                        SettingsTileSpec(Icons.Rounded.GraphicEq, "Экранчик", homeVisualizerLabel(state.visualizerStyle), onClick = onCycleVisualizer)
                    )

                    item(key = "snd_tiles") {
                        Column(
                            modifier = Modifier.padding(horizontal = 24.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            TvSectionHeader(
                                title = "Звук и подсветка",
                                subtitle = "Выход аудио, профиль эквалайзера, LED-кольцо и матрица станции"
                            )
                            soundTiles.chunked(3).forEach { rowTiles ->
                                SettingsTilesRow(rowTiles, columns = 3)
                            }
                        }
                    }

                    item(key = "snd_eq_and_bt") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 24.dp),
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                            verticalAlignment = Alignment.Top
                        ) {
                            Box(modifier = Modifier.weight(1.35f)) {
                                HomeEqWidget(
                                    preset = state.eqPreset,
                                    bands10 = state.eqBands10.toFloatArray(),
                                    bassBoost = state.bassBoost,
                                    focusRequester = remember { FocusRequester() },
                                    onCyclePreset = onCycleEq,
                                    onStepChannel = onStepEqChannel,
                                    onAdjustingChanged = onEqAdjustingChanged
                                )
                            }

                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                val btDotColor = when {
                                    state.btDiscoverable -> Color(0xFF38BDF8)
                                    state.btEnabled -> Color(0xFF34D399)
                                    else -> palette.textMuted
                                }
                                val btSub = when {
                                    state.btDiscoverable -> "Поиск пары: OpenStation Max"
                                    state.btEnabled -> "Включена · Готова к музыке"
                                    else -> "Выключена · Нажмите для сопряжения"
                                }
                                TvCardContainer(
                                    modifier = Modifier.fillMaxWidth(),
                                    onClick = onToggleBt,
                                    selected = state.btEnabled || state.btDiscoverable,
                                    cornerRadius = 16.dp,
                                    focusedScale = 1.02f,
                                    contentPadding = PaddingValues(16.dp)
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(8.dp)
                                                .clip(CircleShape)
                                                .background(btDotColor)
                                        )
                                        Icon(Icons.Rounded.Bluetooth, null, tint = Color(0xFFC084FC), modifier = Modifier.size(18.dp))
                                        Text(
                                            text = "BLUETOOTH КОЛОНКА",
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.Bold,
                                            color = Color(0xFFC084FC)
                                        )
                                    }
                                    Spacer(Modifier.height(6.dp))
                                    Text(
                                        text = btSub,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = palette.textPrimary,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }

                                TvCardContainer(
                                    modifier = Modifier.fillMaxWidth(),
                                    cornerRadius = 16.dp,
                                    contentPadding = PaddingValues(16.dp)
                                ) {
                                    Text(
                                        text = "ТЕКУЩИЕ ПАРАМЕТРЫ",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = palette.accent
                                    )
                                    Spacer(Modifier.height(6.dp))
                                    Text(
                                        text = "Громкость: ${state.volumePct}% · Выход: ${homeRouteLabel(state.outputRoute)}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = palette.textPrimary
                                    )
                                    Spacer(Modifier.height(2.dp))
                                    Text(
                                        text = "Экранчик: ${homeVisualizerLabel(state.visualizerStyle)} · Кольцо: ${homeRingLabel(state.ringMode)}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = palette.textSecondary
                                    )
                                }
                            }
                        }
                    }
                }

                SettingsTab.REMOTE_INPUT -> {
                    val baseCycle = StationCapabilities.inputActions
                    val bindings = listOf(
                        Triple("Алиса · 1 нажатие", "remoteShort", state.remoteShort to baseCycle),
                        Triple("Алиса · двойной тап", "remoteDouble", state.remoteDouble to baseCycle),
                        Triple("Алиса · удержание", "remoteLong", state.remoteLong to longCycle),
                        Triple("Play/Pause · двойной тап", "remotePlayDouble", state.remotePlayDouble to baseCycle),
                        Triple("Стрелка ← · удержание", "remoteLeftLong", state.remoteLeftLong to baseCycle),
                        Triple("Стрелка → · удержание", "remoteRightLong", state.remoteRightLong to baseCycle),
                        Triple("Назад · удержание", "remoteBackLong", state.remoteBackLong to baseCycle)
                    )

                    val remoteTiles = listOf(
                        SettingsTileSpec(
                            Icons.Rounded.Tv,
                            "Телевизор HDMI-CEC",
                            if (state.cecStandbySent) "Выключение отправлено" else "Вкл/выкл по HDMI",
                            onClick = onToggleCec
                        ),
                        SettingsTileSpec(
                            Icons.Rounded.SettingsRemote,
                            "Найти пульт",
                            if (state.remoteBonded) {
                                val bat = if (state.remoteBatteryPct >= 0) " · ${state.remoteBatteryPct}%" else ""
                                "${state.remoteName}$bat"
                            } else "BLE-зуммер",
                            onClick = onFindRemote
                        ),
                        SettingsTileSpec(
                            Icons.Rounded.SettingsRemote,
                            "BLE-пульт",
                            "Подключение и привязка",
                            onClick = onOpenRemoteSetup
                        ),
                        SettingsTileSpec(
                            Icons.Rounded.Keyboard,
                            "Клавиатура IME",
                            "OpenStation Клавиатура",
                            onClick = onOpenKeyboard
                        )
                    )

                    item(key = "rem_hw_tiles") {
                        Column(
                            modifier = Modifier.padding(horizontal = 24.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            TvSectionHeader(
                                title = "ТВ, пульт и ввод текста",
                                subtitle = "HDMI-CEC управление телевизором, поиск пульта и экранная клавиатура"
                            )
                            SettingsTilesRow(remoteTiles, columns = 4)
                        }
                    }

                    item(key = "rem_bindings_header") {
                        TvSectionHeader(
                            title = "Жесты и кнопки пульта",
                            subtitle = "Работают в фоне и при выключенном ТВ; любое нажатие глушит звонящий будильник",
                            modifier = Modifier.padding(horizontal = 24.dp)
                        )
                    }

                    items(bindings.chunked(2), key = { pair -> "rb_${pair.first().second}" }) { pair ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 24.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            pair.forEach { spec ->
                                val title = spec.first
                                val field = spec.second
                                val (cur, opts) = spec.third
                                TvSettingActionRow(
                                    title = title,
                                    trailingText = actionLabels[cur] ?: cur,
                                    onClick = {
                                        val next = opts[(opts.indexOf(cur) + 1) % opts.size]
                                        onCycleRemoteBinding(field, next)
                                    },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            if (pair.size == 1) Spacer(Modifier.weight(1f))
                        }
                    }
                }

                SettingsTab.PLUGINS -> {
                    val enabledCount = state.plugins.count { it.enabled }
                    item(key = "plg_header") {
                        TvSectionHeader(
                            title = "Плагины OpenStation",
                            subtitle = if (state.plugins.isNotEmpty()) {
                                "Включено $enabledCount из ${state.plugins.size} · OK — вкл/выкл · удерж. OK — действия"
                            } else {
                                "Модули расширения в openstationd"
                            },
                            modifier = Modifier.padding(horizontal = 24.dp),
                            trailing = {
                                TvActionButton(
                                    text = "Обновить",
                                    onClick = onRefreshPlugins,
                                    tone = TvButtonTone.Secondary,
                                    leading = {
                                        Icon(Icons.Rounded.Refresh, null, modifier = Modifier.size(16.dp))
                                    }
                                )
                            }
                        )
                    }

                    if (state.plugins.isEmpty()) {
                        item(key = "plg_empty") {
                            TvCardContainer(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 24.dp),
                                cornerRadius = 16.dp,
                                contentPadding = PaddingValues(18.dp)
                            ) {
                                Text(
                                    text = when {
                                        state.pluginsLoading -> "Загрузка плагинов..."
                                        state.pluginsOffline -> "Служба openstationd недоступна"
                                        else -> "Плагины не установлены. Каталог доступен в веб-пульте (${state.localIp}:8080), раздел «Плагины»."
                                    },
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = palette.textSecondary
                                )
                            }
                        }
                    } else {
                        items(state.plugins.chunked(2), key = { pair -> "plg_${pair.first().id}" }) { pair ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 24.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                pair.forEach { plugin ->
                                    val pluginIcon = when (plugin.id) {
                                        "rss" -> Icons.Rounded.RssFeed
                                        "dsp" -> Icons.Rounded.GraphicEq
                                        "alerts" -> Icons.Rounded.NotificationsActive
                                        "live-personas" -> Icons.Rounded.AutoAwesome
                                        "volume-curve" -> Icons.Rounded.Equalizer
                                        else -> Icons.Rounded.Bolt
                                    }
                                    TvCardContainer(
                                        modifier = Modifier.weight(1f),
                                        onClick = { onTogglePlugin(plugin) },
                                        onLongClick = { onOpenPluginDetails(plugin) },
                                        selected = plugin.enabled,
                                        cornerRadius = 14.dp,
                                        focusedScale = 1.02f,
                                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp)
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .size(38.dp)
                                                    .clip(RoundedCornerShape(10.dp))
                                                    .background(
                                                        if (plugin.enabled) palette.success.copy(alpha = 0.2f)
                                                        else palette.accent.copy(alpha = 0.14f)
                                                    ),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Icon(
                                                    imageVector = pluginIcon,
                                                    contentDescription = null,
                                                    tint = if (plugin.enabled) palette.success else palette.accent,
                                                    modifier = Modifier.size(19.dp)
                                                )
                                            }
                                            Spacer(Modifier.width(12.dp))
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = plugin.name,
                                                    style = MaterialTheme.typography.titleSmall,
                                                    fontWeight = FontWeight.Bold,
                                                    color = palette.textPrimary,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                val sub = when {
                                                    plugin.lastError.isNotBlank() -> "Ошибка: ${plugin.lastError}"
                                                    plugin.id == "rss" && !plugin.enabled -> "Отключён · источники в ${state.localIp}:8080"
                                                    plugin.id == "rss" && state.rssItems.isNotEmpty() ->
                                                        "${state.rssItems.size} заголовков · ${state.localIp}:8080"
                                                    plugin.id == "rss" && state.rssRefreshing -> "Обновляется лента..."
                                                    plugin.id == "rss" -> "Источники: ${state.localIp}:8080"
                                                    plugin.category.isNotBlank() -> plugin.category
                                                    else -> "Плагин"
                                                }
                                                Text(
                                                    text = sub,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = if (plugin.lastError.isNotBlank()) palette.danger else palette.textSecondary,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                            Spacer(Modifier.width(10.dp))
                                            TvPill(
                                                text = if (plugin.enabled) "Вкл" else "Выкл",
                                                selected = plugin.enabled,
                                                badgeColor = if (plugin.enabled) palette.success else palette.textMuted
                                            )
                                        }
                                    }
                                }
                                if (pair.size == 1) Spacer(Modifier.weight(1f))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsTilesRow(
    items: List<SettingsTileSpec>,
    columns: Int = items.size
) {
    val palette = LocalOpenStationPalette.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        items.forEach { item ->
            TvCardContainer(
                modifier = Modifier.weight(1f),
                onClick = item.onClick,
                selected = item.activeHighlight,
                cornerRadius = 14.dp,
                focusedScale = 1.03f,
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 14.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(
                                if (item.activeHighlight) palette.danger.copy(alpha = 0.22f)
                                else palette.accent.copy(alpha = 0.16f)
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = item.icon,
                            contentDescription = null,
                            tint = if (item.activeHighlight) palette.danger else palette.accent,
                            modifier = Modifier.size(19.dp)
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = item.title,
                            style = MaterialTheme.typography.labelLarge,
                            color = palette.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = item.value,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (item.activeHighlight) palette.danger else palette.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
        repeat((columns - items.size).coerceAtLeast(0)) {
            Spacer(Modifier.weight(1f))
        }
    }
}
