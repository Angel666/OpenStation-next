package com.openstation.launcher.ui.home

import android.content.pm.ApplicationInfo
import android.os.Build
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.animateScrollBy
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.Equalizer
import androidx.compose.material.icons.rounded.Gamepad
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material.icons.rounded.Lightbulb
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.RssFeed
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.SettingsRemote
import androidx.compose.material.icons.rounded.Speaker
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.SurfaceDefaults
import androidx.tv.material3.Text
import com.openstation.launcher.BuildConfig
import com.openstation.launcher.station.HomeRssItem
import com.openstation.launcher.station.OtaUiGuard
import com.openstation.launcher.station.ScreensaverIdlePolicy
import com.openstation.launcher.station.ScreensaverScenes
import com.openstation.launcher.station.SetupAddress
import com.openstation.launcher.station.StationAppsPolicy
import com.openstation.launcher.station.StationCapabilities
import com.openstation.launcher.ui.components.AliceOrbCanvas
import com.openstation.launcher.ui.components.TvActionButton
import com.openstation.launcher.ui.components.TvButtonTone
import com.openstation.launcher.ui.components.TvCardContainer
import com.openstation.launcher.ui.components.TvDialogOverlay
import com.openstation.launcher.ui.components.TvPill
import com.openstation.launcher.ui.components.TvProgressTrack
import com.openstation.launcher.ui.components.TvSettingActionRow
import com.openstation.launcher.ui.components.TvSettingSwitchRow
import com.openstation.launcher.ui.components.TvTextInputField
import com.openstation.launcher.ui.components.rememberDrawableBitmap
import com.openstation.launcher.ui.components.rememberUrlImageBitmap
import com.openstation.launcher.ui.overlay.LiveOrbState
import com.openstation.launcher.ui.theme.LiquidGlassKit
import com.openstation.launcher.ui.theme.LocalOpenStationPalette
import com.openstation.launcher.util.QrGenerator
import com.openstation.launcher.voice.AssistantPersonalities
import java.io.File
import java.util.Locale

@Composable
fun HomeTopBar(
    state: HomeUiState,
    onSelectPage: (Int) -> Unit,
    onOpenWeather: () -> Unit,
    onOpenAssistantTab: () -> Unit,
    onToggleSettings: () -> Unit
) {
    val palette = LocalOpenStationPalette.current
    val orderedPages = remember { HomePageOrder.orderedPages() }
    val onMainHomeHero = (state.currentPage == 0 && state.subScreen == HomeSubScreen.NONE)
    val inSettings = (state.subScreen == HomeSubScreen.SETTINGS)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Left slot: On Home main screen show Assistant badge; otherwise show Clock + Date + Weather
        Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (onMainHomeHero) {
                val effName = state.assistantName.ifBlank { "Алиса" }
                val readyTxt = if (state.micMuted) "$effName · Мик выкл" else "$effName · ${LiveOrbState.readyWord()}"
                TvPill(
                    text = readyTxt,
                    selected = (state.assistantState != "idle"),
                    onClick = onOpenAssistantTab,
                    badgeColor = if (state.micMuted) palette.danger else palette.accent
                )
            } else {
                Text(
                    text = state.topClock,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = palette.textPrimary,
                    maxLines = 1
                )
                if (state.topDate.isNotBlank()) {
                    Text(
                        text = state.topDate,
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (state.weatherValid) {
                    val sign = if (state.weatherTemp > 0) "+" else ""
                    TvPill(
                        text = "$sign${state.weatherTemp}°",
                        selected = false,
                        onClick = onOpenWeather,
                        badgeColor = palette.accent
                    )
                }
            }
        }

        Spacer(Modifier.width(12.dp))

        // Center slot: Page Tabs (never overlapped)
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            orderedPages.forEach { page ->
                TvPill(
                    text = HomePageOrder.label(page),
                    selected = (!inSettings && state.currentPage == page),
                    onClick = { onSelectPage(page) }
                )
            }
        }

        Spacer(Modifier.width(12.dp))

        // Right slot: Compact Volume/Daemon Status + Settings Button
        Row(
            modifier = Modifier.weight(1f),
            horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End),
            verticalAlignment = Alignment.CenterVertically
        ) {
            val statusTxt = if (state.daemonOnline) {
                if (state.micMuted) "${state.volumePct}% · Мик выкл" else "${state.volumePct}%"
            } else {
                "Offline"
            }
            TvPill(
                text = statusTxt,
                selected = false,
                badgeColor = if (state.daemonOnline) {
                    if (state.micMuted) palette.danger else palette.success
                } else {
                    palette.warning
                }
            )

            Surface(
                onClick = onToggleSettings,
                shape = ClickableSurfaceDefaults.shape(shape = RoundedCornerShape(999.dp)),
                scale = ClickableSurfaceDefaults.scale(focusedScale = 1.06f),
                colors = ClickableSurfaceDefaults.colors(
                    containerColor = if (inSettings) palette.accent.copy(alpha = 0.24f) else palette.surface2,
                    contentColor = if (inSettings) palette.textPrimary else palette.textSecondary,
                    focusedContainerColor = if (inSettings) palette.accent else palette.surface3,
                    focusedContentColor = if (inSettings) Color(0xFF07111F) else palette.textPrimary
                ),
                border = ClickableSurfaceDefaults.border(
                    border = Border(BorderStroke(1.dp, if (inSettings) palette.accent else palette.border)),
                    focusedBorder = Border(BorderStroke(2.dp, palette.focusBorder))
                )
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(7.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Settings,
                        contentDescription = "Настройки",
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = "Настройки",
                        style = MaterialTheme.typography.labelLarge,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

@Composable
fun HomeAssistantDock(
    state: HomeUiState,
    onTriggerAlice: () -> Unit,
    onGoHomeOrb: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalOpenStationPalette.current
    val st = state.assistantState
    val effName = state.assistantName.ifBlank { "Алиса" }.uppercase()
    val stateLabel = when (st) {
        "connecting" -> "$effName · ПОДКЛЮЧЕНИЕ"
        "listening" -> "$effName · СЛУШАЮ"
        "thinking" -> "$effName · ДУМАЮ"
        "speaking" -> "$effName · ОТВЕЧАЮ"
        "error" -> "$effName · ОШИБКА"
        else -> effName
    }
    val tr = state.musicSnap.currentTrack

    Surface(
        onClick = onTriggerAlice,
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 10.dp),
        shape = ClickableSurfaceDefaults.shape(shape = RoundedCornerShape(18.dp)),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = palette.surface1,
            contentColor = palette.textPrimary,
            focusedContainerColor = palette.surface2,
            focusedContentColor = palette.textPrimary
        ),
        border = ClickableSurfaceDefaults.border(
            border = Border(BorderStroke(1.dp, palette.accent.copy(alpha = 0.7f))),
            focusedBorder = Border(BorderStroke(2.dp, palette.focusBorder))
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            AliceOrbCanvas(
                modifier = Modifier.size(48.dp),
                animate = true
            )
            Spacer(Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = stateLabel,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = palette.accent
                    )
                    if (tr != null) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = if (state.musicSnap.playing) Icons.Rounded.MusicNote else Icons.Rounded.Pause,
                                contentDescription = null,
                                tint = palette.textSecondary,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = "${tr.artists} — ${tr.title}",
                                style = MaterialTheme.typography.labelSmall,
                                color = palette.textSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
                Spacer(Modifier.height(2.dp))
                Text(
                    text = state.orbDisplayText.ifBlank { "Слушаю ваш запрос..." },
                    style = MaterialTheme.typography.bodyMedium,
                    color = palette.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.width(14.dp))
            TvActionButton(
                text = "Сфера",
                onClick = onGoHomeOrb,
                tone = TvButtonTone.Secondary
            )
        }
    }
}

@Composable
fun AppsDrawerOverlay(
    state: HomeUiState,
    onLaunchApp: (HomeAppEntry) -> Unit,
    onOpenAppContextMenu: (HomeAppEntry) -> Unit,
    onMoveReorderingApp: (Int) -> Unit,
    onFinishReorder: () -> Unit,
    onOpenCustomization: () -> Unit,
    onOpenHiddenApps: () -> Unit,
    onOpenMarket: () -> Unit,
    onClose: () -> Unit
) {
    val palette = LocalOpenStationPalette.current
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.background)
            .onPreviewKeyEvent { ev ->
                if (ev.type == KeyEventType.KeyUp && (ev.key == Key.Back || ev.key == Key.Escape)) {
                    if (state.reorderingPkg != null) onFinishReorder() else onClose()
                    true
                } else false
            }
    ) {
        AllAppsScreen(
            state = state,
            onLaunchApp = onLaunchApp,
            onOpenAppContextMenu = onOpenAppContextMenu,
            onMoveReorderingApp = onMoveReorderingApp,
            onFinishReorder = onFinishReorder,
            onOpenCustomization = onOpenCustomization,
            onOpenHiddenApps = onOpenHiddenApps,
            onOpenMarket = onOpenMarket,
            onBackToHome = onClose
        )
    }
}

@Composable
fun HomeCustomizationModal(
    state: HomeUiState,
    onCycleSaverMinutes: () -> Unit,
    onCycleSaverScene: () -> Unit,
    onOpenScreensaverNow: () -> Unit,
    onSelectTheme: (String) -> Unit,
    onToggleWidget: (String) -> Unit,
    onToggleTvChannel: (String, Boolean) -> Unit,
    onRefreshTvChannels: () -> Unit,
    onOpenHiddenApps: () -> Unit,
    onOpenMarket: () -> Unit,
    onOpenDrawer: () -> Unit,
    onClose: () -> Unit
) {
    val palette = LocalOpenStationPalette.current
    val context = LocalContext.current
    val firstFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { firstFocus.requestFocus() } }

    TvDialogOverlay(onDismiss = onClose, maxWidth = 880.dp) {
        Text(
            text = "НАСТРОЙКА ГЛАВНОГО ЭКРАНА",
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Bold,
            color = palette.textPrimary
        )
        Text(
            text = "Тема оформления, заставка экрана и модульные виджеты рабочего стола",
            style = MaterialTheme.typography.bodySmall,
            color = palette.textSecondary
        )

        Spacer(Modifier.height(14.dp))

        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 430.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val delayText = if (state.screensaverMinutes == 0) {
                        "Автозаставка: выкл"
                    } else {
                        "Заставка: ${state.screensaverMinutes} мин"
                    }
                    TvActionButton(
                        text = delayText,
                        onClick = onCycleSaverMinutes,
                        tone = TvButtonTone.Secondary,
                        modifier = Modifier
                            .weight(1f)
                            .focusRequester(firstFocus)
                    )
                    TvActionButton(
                        text = "Мир: ${ScreensaverScenes.preferenceLabel(state.screensaverScene)}",
                        onClick = onCycleSaverScene,
                        tone = TvButtonTone.Secondary,
                        modifier = Modifier.weight(1f)
                    )
                    TvActionButton(
                        text = "Включить сейчас",
                        onClick = onOpenScreensaverNow,
                        tone = TvButtonTone.Primary
                    )
                }
            }

            item {
                Text(
                    text = "ТЕМА И ФОН РАБОЧЕГО СТОЛА",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = palette.accent,
                    modifier = Modifier.padding(top = 6.dp)
                )
            }

            items(LiquidGlassKit.THEMES.chunked(3)) { rowThemes ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    rowThemes.forEach { theme ->
                        val selected = theme.id == state.themeId
                        val thumb = remember(theme.id) {
                            LiquidGlassKit.loadThumbnail(context, theme.id, 112, 68)?.asImageBitmap()
                        }
                        TvCardContainer(
                            modifier = Modifier.weight(1f),
                            onClick = { onSelectTheme(theme.id) },
                            selected = selected,
                            cornerRadius = 14.dp,
                            contentPadding = PaddingValues(10.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                if (thumb != null) {
                                    Image(
                                        bitmap = thumb,
                                        contentDescription = theme.title,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier
                                            .size(width = 56.dp, height = 36.dp)
                                            .clip(RoundedCornerShape(8.dp))
                                    )
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = theme.title,
                                        style = MaterialTheme.typography.labelLarge,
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
                }
            }

            item {
                Text(
                    text = "ВИДЖЕТЫ НА ГЛАВНОМ ЭКРАНЕ",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = palette.accent,
                    modifier = Modifier.padding(top = 6.dp)
                )
            }

            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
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
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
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

            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "КАНАЛЫ И ПОЛКИ НА ГЛАВНОМ",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = palette.accent
                        )
                        Text(
                            text = "Выберите, какие ряды карточек от приложений показывать на главном экране",
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.textSecondary
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    TvActionButton(
                        text = if (state.tvChannelsRefreshing) "Обновляю..." else "Обновить каналы",
                        enabled = !state.tvChannelsRefreshing,
                        onClick = onRefreshTvChannels,
                        tone = TvButtonTone.Secondary,
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)
                    )
                }
            }

            if (state.tvChannelShelves.isEmpty()) {
                item {
                    TvCardContainer(
                        modifier = Modifier.fillMaxWidth(),
                        cornerRadius = 14.dp,
                        contentPadding = PaddingValues(14.dp)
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
                items(state.tvChannelShelves, key = { "cfg_tv_${it.key}" }) { shelf ->
                    val chLogoBmp = rememberUrlImageBitmap(shelf.logoUri)
                    val appIconBmp = rememberDrawableBitmap(appIconByPkg[shelf.packageName]?.icon, sizePx = 64)
                    val badgeBmp = chLogoBmp ?: appIconBmp
                    val cardsLabel = if (shelf.items.isNotEmpty()) {
                        "${shelf.items.size} карт."
                    } else {
                        "пока нет карточек"
                    }
                    val sub = buildString {
                        if (shelf.appLabel.isNotBlank()) append(shelf.appLabel).append(" · ")
                        append(cardsLabel)
                    }
                    TvSettingSwitchRow(
                        title = shelf.title,
                        subtitle = sub,
                        checked = shelf.enabled,
                        onToggle = { onToggleTvChannel(shelf.key, !shelf.enabled) },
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
            }
        }

        Spacer(Modifier.height(16.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (state.hiddenApps.isNotEmpty()) {
                TvActionButton(
                    text = "Скрытые (${state.hiddenApps.size})",
                    onClick = onOpenHiddenApps,
                    tone = TvButtonTone.Secondary
                )
                Spacer(Modifier.width(10.dp))
            }
            TvActionButton(text = "Маркет", onClick = onOpenMarket, tone = TvButtonTone.Secondary)
            Spacer(Modifier.width(10.dp))
            TvActionButton(text = "Приложения", onClick = onOpenDrawer, tone = TvButtonTone.Secondary)
            Spacer(Modifier.width(10.dp))
            TvActionButton(text = "Готово", onClick = onClose, tone = TvButtonTone.Primary)
        }
    }
}

private data class SettingTileSpec(
    val icon: ImageVector,
    val title: String,
    val value: String,
    val activeHighlight: Boolean = false,
    val onClick: () -> Unit
)

@Composable
fun StationSettingsModal(
    state: HomeUiState,
    onCycleRoute: () -> Unit,
    onCycleEq: () -> Unit,
    onToggleMute: () -> Unit,
    onCycleRing: () -> Unit,
    onCycleVisualizer: () -> Unit,
    onOpenPersona: () -> Unit,
    onOpenTimers: () -> Unit,
    onOpenBlindControls: () -> Unit,
    onOpenRemoteSetup: () -> Unit,
    onOpenKeyboard: () -> Unit,
    onToggleCec: () -> Unit,
    onOpenOta: () -> Unit,
    onOpenWizard: () -> Unit,
    onOpenMiscRepair: () -> Unit,
    onOpenAndroidSettings: () -> Unit,
    onClose: () -> Unit
) {
    val palette = LocalOpenStationPalette.current
    val firstFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { firstFocus.requestFocus() } }

    val timersSub = when {
        state.ringingAlarmIsTimer == true -> "Сработал таймер!"
        state.ringingAlarmIsTimer == false -> "Звонит будильник!"
        state.timersCount > 0 && state.alarmsEnabledCount > 0 -> "Таймеров: ${state.timersCount} · будильников: ${state.alarmsEnabledCount}"
        state.timersCount > 0 -> "Активных таймеров: ${state.timersCount}"
        state.alarmsEnabledCount > 0 -> "Будильников: ${state.alarmsEnabledCount}"
        else -> "Нет активных"
    }

    val soundRow = listOf(
        SettingTileSpec(Icons.Rounded.Speaker, "Выход звука", homeRouteLabel(state.outputRoute), onClick = onCycleRoute),
        SettingTileSpec(Icons.Rounded.Equalizer, "Эквалайзер", homeEqLabel(state.eqPreset), onClick = onCycleEq),
        SettingTileSpec(
            icon = if (state.micMuted) Icons.Rounded.MicOff else Icons.Rounded.Mic,
            title = "Микрофон",
            value = if (state.micMuted) "Выключен" else "Включён",
            activeHighlight = state.micMuted,
            onClick = onToggleMute
        ),
        SettingTileSpec(Icons.Rounded.Lightbulb, "Кольцо", homeRingLabel(state.ringMode), onClick = onCycleRing),
        SettingTileSpec(Icons.Rounded.GraphicEq, "Экранчик", homeVisualizerLabel(state.visualizerStyle), onClick = onCycleVisualizer)
    )
    val assistantRow = listOf(
        SettingTileSpec(Icons.Rounded.AutoAwesome, "Ассистент", state.assistantName.ifBlank { "Алиса" }, onClick = onOpenPersona),
        SettingTileSpec(Icons.Rounded.Timer, "Таймеры", timersSub, activeHighlight = state.ringingAlarmIsTimer != null, onClick = onOpenTimers),
        SettingTileSpec(Icons.Rounded.Gamepad, "Жесты и кнопки", "Без экрана", onClick = onOpenBlindControls),
        SettingTileSpec(Icons.Rounded.SettingsRemote, "Пульт", "BLE-подключение", onClick = onOpenRemoteSetup),
        SettingTileSpec(Icons.Rounded.Keyboard, "Клавиатура", "Ввод текста", onClick = onOpenKeyboard)
    )
    val systemRow = listOf(
        SettingTileSpec(
            Icons.Rounded.Tv,
            "Телевизор",
            if (state.cecStandbySent) "Выключение отправлено" else "Вкл/выкл по HDMI",
            onClick = onToggleCec
        ),
        SettingTileSpec(Icons.Rounded.SystemUpdate, "Обновления", "Версия ${BuildConfig.VERSION_NAME}", onClick = onOpenOta),
        SettingTileSpec(Icons.Rounded.AutoAwesome, "Мастер", "Первая настройка", onClick = onOpenWizard),
        SettingTileSpec(Icons.Rounded.Memory, "Диагностика", "Wi-Fi и Bluetooth", onClick = onOpenMiscRepair),
        SettingTileSpec(Icons.Rounded.Settings, "Android", "Настройки ТВ", onClick = onOpenAndroidSettings)
    )

    TvDialogOverlay(onDismiss = onClose, maxWidth = 980.dp) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column {
                Text(
                    text = "Настройки OpenStation",
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold,
                    color = palette.textPrimary
                )
                Text(
                    text = "То же самое доступно в веб-пульте на телефоне",
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.textSecondary
                )
            }
            TvActionButton(text = "Закрыть", onClick = onClose, tone = TvButtonTone.Secondary)
        }

        Spacer(Modifier.height(14.dp))

        SettingTilesRow("ЗВУК И СВЕТ", soundRow, firstTileFocus = firstFocus)
        Spacer(Modifier.height(12.dp))
        SettingTilesRow("АЛИСА И УПРАВЛЕНИЕ", assistantRow)
        Spacer(Modifier.height(12.dp))
        SettingTilesRow("СИСТЕМА", systemRow)
    }
}

@Composable
private fun SettingTilesRow(
    sectionTitle: String,
    items: List<SettingTileSpec>,
    firstTileFocus: FocusRequester? = null
) {
    val palette = LocalOpenStationPalette.current
    Column {
        Text(
            text = sectionTitle,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Bold,
            color = palette.textSecondary
        )
        Spacer(Modifier.height(6.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            items.forEachIndexed { idx, item ->
                TvCardContainer(
                    modifier = Modifier
                        .weight(1f)
                        .then(if (idx == 0 && firstTileFocus != null) Modifier.focusRequester(firstTileFocus) else Modifier),
                    onClick = item.onClick,
                    selected = item.activeHighlight,
                    cornerRadius = 14.dp,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(32.dp)
                                .clip(RoundedCornerShape(9.dp))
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
                                modifier = Modifier.size(17.dp)
                            )
                        }
                        Spacer(Modifier.width(9.dp))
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
        }
    }
}

@Composable
fun WebRemoteQrModal(
    localIp: String,
    onClose: () -> Unit
) {
    val palette = LocalOpenStationPalette.current
    val url = remember(localIp) { SetupAddress.webUrl(localIp) }
    val qrBitmap = remember(url) { url?.let { QrGenerator.generateBitmap(it, 360)?.asImageBitmap() } }
    val closeFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { closeFocus.requestFocus() } }

    TvDialogOverlay(onDismiss = onClose, maxWidth = 480.dp) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = "Веб-пульт OpenStation",
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
                color = palette.textPrimary
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = if (url != null) "Отсканируйте QR-код камерой телефона" else "Подключите станцию к Wi-Fi или Ethernet",
                style = MaterialTheme.typography.bodyMedium,
                color = palette.textSecondary
            )
            Spacer(Modifier.height(18.dp))
            if (qrBitmap != null && url != null) {
                Box(
                    modifier = Modifier
                        .size(220.dp)
                        .clip(RoundedCornerShape(18.dp))
                        .background(Color(0xFFF8FAFC))
                        .padding(12.dp)
                ) {
                    Image(
                        bitmap = qrBitmap,
                        contentDescription = "QR веб-пульта",
                        modifier = Modifier.fillMaxSize()
                    )
                }
                Spacer(Modifier.height(14.dp))
                Text(
                    text = url,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = palette.accent
                )
                Text(
                    text = "или http://station-max.local:8080",
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.textSecondary
                )
                Spacer(Modifier.height(18.dp))
            }
            TvActionButton(
                text = "Закрыть",
                onClick = onClose,
                tone = TvButtonTone.Primary,
                modifier = Modifier.focusRequester(closeFocus)
            )
        }
    }
}

@Composable
fun AssistantPersonaModal(
    state: HomeUiState,
    onSetName: (String) -> Unit,
    onSetWakePhrase: (String) -> Unit,
    onSetVoice: (String) -> Unit,
    onSetPrompt: (String) -> Unit,
    onClose: () -> Unit
) {
    val palette = LocalOpenStationPalette.current
    val firstFocus = remember { FocusRequester() }
    var editingCustomName by remember { mutableStateOf(false) }
    var customNameDraft by remember(state.assistantName) { mutableStateOf(state.assistantName) }

    LaunchedEffect(editingCustomName) {
        if (!editingCustomName) runCatching { firstFocus.requestFocus() }
    }

    val presetNames = remember { listOf("Алиса", "Джарвис", "Пятница", "Макс") }
    val matchedPreset = presetNames.firstOrNull { it.equals(state.assistantName, ignoreCase = true) }
    val isAlisa = state.assistantName.equals("Алиса", ignoreCase = true) ||
        state.assistantName.equals("Alisa", ignoreCase = true)
    val showWakeRow = isAlisa && state.assistantWakeAvailablePhrases.isNotEmpty()
    val curPromptKey = AssistantPersonalities.keyForPrompt(state.assistantPrompt)

    TvDialogOverlay(onDismiss = {
        if (editingCustomName) editingCustomName = false else onClose()
    }, maxWidth = 820.dp) {
        if (editingCustomName) {
            Text(
                text = "Своё имя ассистента",
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
                color = palette.textPrimary
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = "Ключевое слово Wake Word и фразы приветствия автоматически перестроятся.",
                style = MaterialTheme.typography.bodySmall,
                color = palette.textSecondary
            )
            Spacer(Modifier.height(16.dp))
            TvTextInputField(
                value = customNameDraft,
                onValueChange = { customNameDraft = it },
                placeholder = "Например: Алиса, Джарвис, Ника...",
                onSubmit = {
                    val clean = customNameDraft.trim()
                    if (clean.isNotEmpty()) onSetName(clean)
                    editingCustomName = false
                }
            )
            Spacer(Modifier.height(16.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                TvActionButton(
                    text = "Отмена",
                    onClick = { editingCustomName = false },
                    tone = TvButtonTone.Secondary
                )
                Spacer(Modifier.width(10.dp))
                TvActionButton(
                    text = "Сохранить",
                    onClick = {
                        val clean = customNameDraft.trim()
                        if (clean.isNotEmpty()) onSetName(clean)
                        editingCustomName = false
                    },
                    tone = TvButtonTone.Primary
                )
            }
        } else {
            Text(
                text = "ИМЯ, ГОЛОС И ХАРАКТЕР АССИСТЕНТА",
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
                color = palette.textPrimary
            )
            Text(
                text = "Выберите имя для офлайн-распознавания (Wake Word), тембр голоса и стиль ответов.",
                style = MaterialTheme.typography.bodySmall,
                color = palette.textSecondary
            )
            Spacer(Modifier.height(14.dp))

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "КЛЮЧЕВОЕ СЛОВО ОТКЛИКА (WAKE WORD)",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = palette.accent
                )
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(presetNames) { name ->
                        TvPill(
                            text = name,
                            selected = name == matchedPreset,
                            onClick = { onSetName(name) },
                            modifier = if (name == presetNames.first()) Modifier.focusRequester(firstFocus) else Modifier
                        )
                    }
                    item {
                        TvPill(
                            text = if (matchedPreset == null) state.assistantName else "Своё имя",
                            selected = (matchedPreset == null),
                            onClick = {
                                customNameDraft = state.assistantName
                                editingCustomName = true
                            }
                        )
                    }
                }

                if (showWakeRow) {
                    Text(
                        text = "СЛОВО АКТИВАЦИИ (ШТАТНЫЙ СПОТТЕР, ДЛЯ ИМЕНИ «АЛИСА»)",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = palette.accent
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("alisa" to "Алиса", "yandex" to "Яндекс").forEach { (id, lbl) ->
                            val phraseRu = if (id == "yandex") "яндекс" else "алиса"
                            val avail = state.assistantWakeAvailablePhrases.contains(phraseRu)
                            TvPill(
                                text = if (avail) lbl else "$lbl (недоступно)",
                                selected = avail && (id == state.assistantWakePhrase),
                                onClick = if (avail) { { onSetWakePhrase(id) } } else null
                            )
                        }
                    }
                }

                Text(
                    text = "ГОЛОС АССИСТЕНТА (GEMINI LIVE TTS)",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = palette.accent
                )
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(StationCapabilities.voices) { (id, lbl) ->
                        TvPill(
                            text = lbl,
                            selected = (id == state.assistantVoice),
                            onClick = { onSetVoice(id) }
                        )
                    }
                }

                Text(
                    text = "ХАРАКТЕР ОТВЕТОВ",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = palette.accent
                )
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(AssistantPersonalities.presets) { (key, label, fullPrompt) ->
                        TvPill(
                            text = label,
                            selected = (key == curPromptKey),
                            onClick = { onSetPrompt(fullPrompt) }
                        )
                    }
                }
            }

            Spacer(Modifier.height(16.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                TvActionButton(text = "Готово", onClick = onClose, tone = TvButtonTone.Primary)
            }
        }
    }
}

@Composable
fun BlindControlsModal(
    state: HomeUiState,
    onToggleEchoGuard: () -> Unit,
    onToggleFreeBargeIn: () -> Unit,
    onCycleBinding: (field: String, nextValue: String) -> Unit,
    onClose: () -> Unit
) {
    val palette = LocalOpenStationPalette.current
    val firstFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { firstFocus.requestFocus() } }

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
    val baseCycle = StationCapabilities.inputActions
    val longCycle = remember {
        (StationCapabilities.inputActions.filter { it != "none" } + listOf("push_to_talk", "none")).distinct()
    }

    val bindings = listOf(
        Triple("Пульт: Алиса (1 нажатие)", "remoteShort", state.remoteShort to baseCycle),
        Triple("Пульт: Алиса (2x тап)", "remoteDouble", state.remoteDouble to baseCycle),
        Triple("Пульт: Алиса (удержание)", "remoteLong", state.remoteLong to longCycle),
        Triple("Пульт: Play/Pause (2x тап)", "remotePlayDouble", state.remotePlayDouble to baseCycle),
        Triple("Пульт: ← (удержание)", "remoteLeftLong", state.remoteLeftLong to baseCycle),
        Triple("Пульт: → (удержание)", "remoteRightLong", state.remoteRightLong to baseCycle),
        Triple("Пульт: Назад (удержание)", "remoteBackLong", state.remoteBackLong to baseCycle)
    )

    TvDialogOverlay(onDismiss = onClose, maxWidth = 760.dp) {
        Text(
            text = "УПРАВЛЕНИЕ В СЛЕПУЮ И ГОЛОС",
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Bold,
            color = palette.textPrimary
        )
        Text(
            text = "Жесты пульта работают в фоне и при выключенном ТВ, а любое нажатие глушит звонящий таймер или будильник.",
            style = MaterialTheme.typography.bodySmall,
            color = palette.textSecondary
        )
        Spacer(Modifier.height(14.dp))

        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 400.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            item {
                TvSettingSwitchRow(
                    title = "Защита от эха (игнорировать свой голос)",
                    subtitle = if (state.echoGuard) "Включена (реакция по имени)" else "Выключена (открытый микрофон)",
                    checked = state.echoGuard,
                    onToggle = onToggleEchoGuard,
                    modifier = Modifier.focusRequester(firstFocus)
                )
            }
            item {
                TvSettingSwitchRow(
                    title = "Перебивание без «Алисы» (бета)",
                    checked = state.freeBargeIn,
                    onToggle = onToggleFreeBargeIn
                )
            }
            items(bindings) { (title, field, curAndOpts) ->
                val (cur, opts) = curAndOpts
                TvSettingActionRow(
                    title = title,
                    trailingText = actionLabels[cur] ?: cur,
                    onClick = {
                        val next = opts[(opts.indexOf(cur) + 1) % opts.size]
                        onCycleBinding(field, next)
                    }
                )
            }
        }

        Spacer(Modifier.height(14.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End
        ) {
            TvActionButton(text = "Готово", onClick = onClose, tone = TvButtonTone.Primary)
        }
    }
}

@Composable
fun KeyboardImeModal(
    ime: HomeImeStatus,
    onActivateIme: () -> Unit,
    onOpenSystemImeSettings: () -> Unit,
    onClose: () -> Unit
) {
    val palette = LocalOpenStationPalette.current
    val firstFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { firstFocus.requestFocus() } }

    val statusText = when {
        ime.loading -> "Проверяю состояние клавиатуры…"
        ime.fallbackText.isNotBlank() -> ime.fallbackText
        !ime.installed -> "OpenStation Клавиатура не найдена (нажмите «Включить» или обновите прошивку через OTA)"
        ime.selected && ime.enabled && ime.showWithHardKeyboard ->
            "Активна: OpenStation Клавиатура (отображается с пультом и виртуальным пультом)"
        else -> "Установлена, но требует активации (сейчас: ${ime.defaultIme.ifBlank { "не выбрана" }})"
    }

    TvDialogOverlay(onDismiss = onClose, maxWidth = 780.dp) {
        Text(
            text = "ВИРТУАЛЬНАЯ КЛАВИАТУРА",
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Bold,
            color = palette.textPrimary
        )
        Text(
            text = "Экранная клавиатура OpenStation для поиска и ввода текста с пульта ДУ в любом ТВ-приложении.",
            style = MaterialTheme.typography.bodySmall,
            color = palette.textSecondary
        )
        Spacer(Modifier.height(14.dp))

        TvCardContainer(
            modifier = Modifier.fillMaxWidth(),
            cornerRadius = 14.dp,
            contentPadding = PaddingValues(14.dp)
        ) {
            Text(
                text = statusText,
                style = MaterialTheme.typography.bodyMedium,
                color = palette.textPrimary
            )
            if (!ime.loading && ime.fallbackText.isBlank()) {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "Включена: ${if (ime.enabled) "да" else "нет"} · По умолчанию: ${if (ime.selected) "да" else "нет"} · При пульте: ${if (ime.showWithHardKeyboard) "да" else "нет"}",
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.textSecondary
                )
            }
        }

        Spacer(Modifier.height(16.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            TvActionButton(
                text = "Включить OpenStation Клавиатуру",
                onClick = onActivateIme,
                tone = TvButtonTone.Primary,
                modifier = Modifier.focusRequester(firstFocus)
            )
            TvActionButton(
                text = "Язык и ввод ТВ",
                onClick = onOpenSystemImeSettings,
                tone = TvButtonTone.Secondary
            )
            Spacer(Modifier.weight(1f))
            TvActionButton(text = "Готово", onClick = onClose, tone = TvButtonTone.Ghost)
        }
    }
}

@Composable
fun PluginDetailsModal(
    plugin: HomePluginItem,
    localIp: String = "127.0.0.1",
    onTogglePlugin: (HomePluginItem) -> Unit,
    onRunAction: (HomePluginItem, String, String) -> Unit,
    onClose: () -> Unit
) {
    val palette = LocalOpenStationPalette.current
    val firstFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { firstFocus.requestFocus() } }

    TvDialogOverlay(onDismiss = onClose, maxWidth = 640.dp) {
        Text(
            text = plugin.name,
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Bold,
            color = palette.textPrimary
        )
        if (plugin.description.isNotBlank()) {
            Spacer(Modifier.height(6.dp))
            Text(
                text = plugin.description,
                style = MaterialTheme.typography.bodySmall,
                color = palette.textSecondary
            )
        }
        Spacer(Modifier.height(8.dp))
        Text(
            text = "Полная настройка источников и параметров — в веб-пульте (http://$localIp:8080), раздел «Плагины».",
            style = MaterialTheme.typography.labelMedium,
            color = palette.accent
        )
        Spacer(Modifier.height(14.dp))

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            TvSettingActionRow(
                title = if (plugin.enabled) "Выключить плагин" else "Включить плагин",
                trailingText = if (plugin.enabled) "Сейчас Вкл" else "Сейчас Выкл",
                onClick = {
                    onClose()
                    onTogglePlugin(plugin)
                },
                modifier = Modifier.focusRequester(firstFocus)
            )
            if (plugin.actions.isNotEmpty()) {
                val visibleActions = if (plugin.id == "rss") {
                    plugin.actions.filter { it.first == "refresh" || it.first == "reset_sources" }
                } else {
                    plugin.actions
                }
                if (visibleActions.isNotEmpty()) {
                    Text(
                        text = "ДЕЙСТВИЯ",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = palette.accent,
                        modifier = Modifier.padding(top = 6.dp)
                    )
                    visibleActions.forEach { (aid, label) ->
                        TvSettingActionRow(
                            title = label,
                            trailingText = "Выполнить",
                            onClick = {
                                onClose()
                                onRunAction(plugin, aid, label)
                            }
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(16.dp))
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            TvActionButton(text = "Закрыть", onClick = onClose, tone = TvButtonTone.Secondary)
        }
    }
}

@Composable
fun RssReaderModal(
    items: List<HomeRssItem>,
    refreshing: Boolean,
    localIp: String,
    enabledSourcesCount: Int,
    totalSourcesCount: Int,
    onSelectItem: (HomeRssItem) -> Unit,
    onRefresh: () -> Unit,
    onOpenPluginSettings: () -> Unit,
    onClose: () -> Unit
) {
    val palette = LocalOpenStationPalette.current
    val firstFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { firstFocus.requestFocus() } }

    TvDialogOverlay(onDismiss = onClose, maxWidth = 860.dp) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.weight(1f)
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(palette.accent.copy(alpha = 0.16f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.RssFeed,
                        contentDescription = null,
                        tint = palette.accent,
                        modifier = Modifier.size(22.dp)
                    )
                }
                Column {
                    Text(
                        text = "RSS Новости",
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Bold,
                        color = palette.textPrimary
                    )
                    Text(
                        text = if (totalSourcesCount > 0) {
                            "Источников: $enabledSourcesCount из $totalSourcesCount · OK — открыть новость полностью"
                        } else {
                            "OK — открыть новость полностью · настройка источников в веб-пульте ($localIp:8080)"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Spacer(Modifier.width(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TvActionButton(
                    text = if (refreshing) "Обновление..." else "Обновить",
                    onClick = onRefresh,
                    enabled = !refreshing,
                    modifier = Modifier.focusRequester(firstFocus),
                    tone = TvButtonTone.Primary,
                    leading = { Icon(Icons.Rounded.Refresh, null, modifier = Modifier.size(16.dp)) }
                )
                TvActionButton(
                    text = "Плагины",
                    onClick = onOpenPluginSettings,
                    tone = TvButtonTone.Secondary,
                    leading = { Icon(Icons.Rounded.Tune, null, modifier = Modifier.size(16.dp)) }
                )
                TvActionButton(text = "Закрыть", onClick = onClose, tone = TvButtonTone.Ghost)
            }
        }

        Spacer(Modifier.height(16.dp))

        if (items.isEmpty()) {
            TvCardContainer(
                modifier = Modifier.fillMaxWidth(),
                cornerRadius = 14.dp,
                contentPadding = PaddingValues(18.dp)
            ) {
                Text(
                    text = if (refreshing) {
                        "Загрузка заголовков из подключённых RSS-источников..."
                    } else {
                        "Новостей пока нет. Нажмите «Обновить» или добавьте RSS-источники в веб-пульте ($localIp:8080 → Плагины)."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = palette.textSecondary
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 410.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(items, key = { "${it.sourceId}_${it.title}_${it.pubTs}" }) { item ->
                    val previewSummary = remember(item.summary) {
                        item.summary.replace(Regex("\\s+"), " ").trim()
                    }
                    TvCardContainer(
                        modifier = Modifier.fillMaxWidth(),
                        onClick = { onSelectItem(item) },
                        cornerRadius = 14.dp,
                        focusedScale = 1.015f,
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            TvPill(
                                text = item.sourceName.ifBlank { item.sourceId.ifBlank { "RSS" } },
                                selected = true
                            )
                            if (item.pubDate.isNotBlank()) {
                                Text(
                                    text = item.pubDate,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = palette.textMuted
                                )
                            }
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = item.title,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = palette.textPrimary
                        )
                        if (previewSummary.isNotBlank()) {
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = previewSummary,
                                style = MaterialTheme.typography.bodySmall,
                                color = palette.textSecondary,
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun RssArticleModal(
    item: HomeRssItem,
    articleText: String,
    loading: Boolean,
    error: String,
    onBackToList: () -> Unit,
    onRetry: () -> Unit,
    onClose: () -> Unit
) {
    val palette = LocalOpenStationPalette.current
    val backFocus = remember { FocusRequester() }
    val scrollState = rememberScrollState()
    val scope = rememberCoroutineScope()
    LaunchedEffect(item.link, item.title) {
        scrollState.scrollTo(0)
        runCatching { backFocus.requestFocus() }
    }

    val paragraphs = remember(articleText) {
        articleText
            .split(Regex("\\n{2,}"))
            .map { it.trim() }
            .filter { it.isNotEmpty() }
    }

    TvDialogOverlay(onDismiss = onBackToList, maxWidth = 900.dp) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.weight(1f)
            ) {
                TvPill(
                    text = item.sourceName.ifBlank { item.sourceId.ifBlank { "RSS" } },
                    selected = true
                )
                if (item.pubDate.isNotBlank()) {
                    Text(
                        text = item.pubDate,
                        style = MaterialTheme.typography.labelLarge,
                        color = palette.textSecondary
                    )
                }
                if (loading) {
                    TvPill(text = "Загрузка текста...", selected = false)
                }
            }
            Spacer(Modifier.width(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TvActionButton(
                    text = "← К списку",
                    onClick = onBackToList,
                    tone = TvButtonTone.Primary,
                    modifier = Modifier.focusRequester(backFocus)
                )
                if (!loading && item.link.isNotBlank()) {
                    TvActionButton(
                        text = "Обновить",
                        onClick = onRetry,
                        tone = TvButtonTone.Secondary,
                        leading = { Icon(Icons.Rounded.Refresh, null, modifier = Modifier.size(16.dp)) }
                    )
                }
                TvActionButton(
                    text = "Закрыть",
                    onClick = onClose,
                    tone = TvButtonTone.Ghost
                )
            }
        }

        Spacer(Modifier.height(14.dp))

        Text(
            text = item.title,
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
            color = palette.textPrimary,
            lineHeight = 30.sp
        )

        Spacer(Modifier.height(14.dp))

        TvCardContainer(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 160.dp, max = 360.dp)
                .onPreviewKeyEvent { ev ->
                    if (ev.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    when (ev.key) {
                        Key.DirectionDown -> {
                            scope.launch { scrollState.animateScrollBy(140f) }
                            true
                        }
                        Key.DirectionUp -> {
                            if (scrollState.value > 0) {
                                scope.launch { scrollState.animateScrollBy(-140f) }
                                true
                            } else {
                                false
                            }
                        }
                        Key.PageDown -> {
                            scope.launch { scrollState.animateScrollBy(280f) }
                            true
                        }
                        Key.PageUp -> {
                            scope.launch { scrollState.animateScrollBy(-280f) }
                            true
                        }
                        else -> false
                    }
                },
            onClick = { scope.launch { scrollState.animateScrollBy(140f) } },
            cornerRadius = 14.dp,
            focusedScale = 1.0f,
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(scrollState),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                when {
                    paragraphs.isNotEmpty() -> {
                        paragraphs.forEach { para ->
                            Text(
                                text = para,
                                style = MaterialTheme.typography.bodyLarge,
                                color = palette.textPrimary,
                                lineHeight = 25.sp
                            )
                        }
                    }
                    loading -> {
                        Text(
                            text = "Загружаем полный текст новости с сайта источника...",
                            style = MaterialTheme.typography.bodyLarge,
                            color = palette.textSecondary
                        )
                    }
                    error.isNotBlank() -> {
                        Text(
                            text = "Не удалось загрузить полный текст: $error",
                            style = MaterialTheme.typography.bodyLarge,
                            color = palette.warning
                        )
                    }
                    else -> {
                        Text(
                            text = "Источник не передал текст статьи в ленте и на странице.",
                            style = MaterialTheme.typography.bodyLarge,
                            color = palette.textSecondary
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "↓↑ — прокрутить текст   ·   Назад — к списку новостей",
                style = MaterialTheme.typography.labelMedium,
                color = palette.textMuted
            )
            if (item.link.isNotBlank()) {
                Spacer(Modifier.width(16.dp))
                Text(
                    text = item.link,
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.textMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
            }
        }
    }
}

@Composable
fun AppContextMenuModal(
    app: HomeAppEntry,
    isFavorite: Boolean,
    onLaunch: (HomeAppEntry) -> Unit,
    onToggleFavorite: (HomeAppEntry) -> Unit,
    onStartReorder: (HomeAppEntry) -> Unit,
    onHide: (HomeAppEntry) -> Unit,
    onUninstall: (HomeAppEntry) -> Unit,
    onOpenSystemDetails: (HomeAppEntry) -> Unit,
    onShowInfo: (HomeAppEntry) -> Unit,
    onClose: () -> Unit
) {
    val palette = LocalOpenStationPalette.current
    val context = LocalContext.current
    val iconBmp = rememberDrawableBitmap(app.icon, sizePx = 96)
    val firstFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { firstFocus.requestFocus() } }

    val isPinned = isPinnedMarket(app.pkg)
    val isSysPkg = remember(app.pkg, app.isVirtual) {
        !app.isVirtual && runCatching {
            val ai = context.packageManager.getApplicationInfo(app.pkg, 0)
            (ai.flags and ApplicationInfo.FLAG_SYSTEM) != 0
        }.getOrDefault(false)
    }

    TvDialogOverlay(onDismiss = onClose, maxWidth = 480.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (iconBmp != null) {
                Image(
                    bitmap = iconBmp,
                    contentDescription = app.label,
                    modifier = Modifier
                        .size(44.dp)
                        .clip(RoundedCornerShape(10.dp))
                )
                Spacer(Modifier.width(12.dp))
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = app.label,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = palette.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = when {
                        isPinned -> "Закреплено первым (#1)"
                        app.isVirtual -> "Встроенный модуль"
                        isSysPkg -> "Системное приложение"
                        else -> app.pkg
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        Spacer(Modifier.height(16.dp))

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            TvSettingActionRow(
                title = "Открыть",
                onClick = { onClose(); onLaunch(app) },
                modifier = Modifier.focusRequester(firstFocus)
            )
            TvSettingActionRow(
                title = if (isFavorite) "Убрать из избранных APK" else "Добавить в избранные APK",
                trailingText = if (isFavorite) "★ В избранном" else "На Главную",
                onClick = { onClose(); onToggleFavorite(app) }
            )
            if (!isPinned) {
                TvSettingActionRow(
                    title = "Изменить место (переместить)",
                    onClick = { onClose(); onStartReorder(app) }
                )
                TvSettingActionRow(
                    title = "Скрыть приложение",
                    onClick = { onClose(); onHide(app) }
                )
            }
            if (!app.isVirtual) {
                if (!isSysPkg) {
                    TvSettingActionRow(
                        title = "Удалить приложение",
                        trailingText = "Удалить",
                        onClick = { onClose(); onUninstall(app) }
                    )
                } else {
                    TvSettingActionRow(
                        title = "Параметры пакета",
                        onClick = { onClose(); onOpenSystemDetails(app) }
                    )
                }
            }
            TvSettingActionRow(
                title = "О приложении",
                onClick = { onShowInfo(app) }
            )
        }

        Spacer(Modifier.height(14.dp))
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            TvActionButton(text = "Отмена", onClick = onClose, tone = TvButtonTone.Ghost)
        }
    }
}

@Composable
fun AppInfoModal(
    app: HomeAppEntry,
    fwVer: String,
    onOpenSystemDetails: (HomeAppEntry) -> Unit,
    onClose: () -> Unit
) {
    val palette = LocalOpenStationPalette.current
    val context = LocalContext.current
    val iconBmp = rememberDrawableBitmap(app.icon, sizePx = 112)
    val closeFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { closeFocus.requestFocus() } }

    val details = remember(app.pkg, fwVer) {
        val list = ArrayList<Pair<String, String>>()
        when (app.pkg) {
            StationAppsPolicy.PKG_OPENSTATION_APPS -> {
                list.add("Модуль" to "Маркет приложений (OPENSTATION APPS · Каталог ТВ и APK)")
                list.add("Версия" to fwVer)
                list.add("Позиция" to "Закреплён #1 в списке приложений")
            }
            StationAppsPolicy.PKG_YANDEX_MUSIC -> {
                list.add("Модуль" to "Нативный Hi-Fi плеер Яндекс Музыки")
                list.add("Версия" to fwVer)
                list.add("Режим" to "Винил · Моя волна · DSP 10-band")
            }
            StationAppsPolicy.PKG_RADIO -> {
                list.add("Модуль" to "Встроенный плеер Интернет-радио")
                list.add("Версия" to fwVer)
                list.add("Режим" to "ICY метаданные · Каталог Radio-Browser · Свои URL")
            }
            else -> {
                runCatching {
                    val pm = context.packageManager
                    val pi = pm.getPackageInfo(app.pkg, 0)
                    val ai = pm.getApplicationInfo(app.pkg, 0)
                    val isSys = (ai.flags and ApplicationInfo.FLAG_SYSTEM) != 0
                    val apkMb = runCatching {
                        val f = File(ai.sourceDir)
                        if (f.exists()) String.format(Locale.US, "%.1f МБ", f.length() / (1024f * 1024f)) else "—"
                    }.getOrDefault("—")
                    @Suppress("DEPRECATION")
                    val vCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) pi.longVersionCode else pi.versionCode.toLong()
                    list.add("Версия" to "${pi.versionName ?: "—"} ($vCode)")
                    list.add("Тип" to if (isSys) "Системный пакет" else "Установленное APK")
                    list.add("Формат" to if (app.leanback) "Android TV (Leanback)" else "Обычное Android")
                    list.add("Target SDK" to "API ${ai.targetSdkVersion}")
                    list.add("Размер APK" to apkMb)
                }.onFailure {
                    list.add("Пакет" to app.pkg)
                }
            }
        }
        list
    }

    TvDialogOverlay(onDismiss = onClose, maxWidth = 560.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (iconBmp != null) {
                Image(
                    bitmap = iconBmp,
                    contentDescription = app.label,
                    modifier = Modifier
                        .size(56.dp)
                        .clip(RoundedCornerShape(12.dp))
                )
                Spacer(Modifier.width(14.dp))
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = app.label,
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold,
                    color = palette.textPrimary
                )
                Text(
                    text = if (app.isVirtual) "Встроенный модуль OpenStation Max" else app.pkg,
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.accent
                )
            }
        }

        Spacer(Modifier.height(16.dp))

        TvCardContainer(
            modifier = Modifier.fillMaxWidth(),
            cornerRadius = 14.dp,
            contentPadding = PaddingValues(14.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                details.forEach { (k, v) ->
                    Row(modifier = Modifier.fillMaxWidth()) {
                        Text(
                            text = k,
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.textSecondary,
                            modifier = Modifier.width(130.dp)
                        )
                        Text(
                            text = v,
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Medium,
                            color = palette.textPrimary,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(18.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End
        ) {
            if (!app.isVirtual) {
                TvActionButton(
                    text = "В системе",
                    onClick = { onClose(); onOpenSystemDetails(app) },
                    tone = TvButtonTone.Secondary
                )
                Spacer(Modifier.width(10.dp))
            }
            TvActionButton(
                text = "Закрыть",
                onClick = onClose,
                tone = TvButtonTone.Primary,
                modifier = Modifier.focusRequester(closeFocus)
            )
        }
    }
}

@Composable
fun HiddenAppsModal(
    hiddenPackages: Set<String>,
    onUnhide: (String) -> Unit,
    onClose: () -> Unit
) {
    val palette = LocalOpenStationPalette.current
    val context = LocalContext.current
    val firstFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { firstFocus.requestFocus() } }

    val sorted = remember(hiddenPackages) { hiddenPackages.toList().sorted() }

    TvDialogOverlay(onDismiss = onClose, maxWidth = 540.dp) {
        Text(
            text = "СКРЫТЫЕ ПРИЛОЖЕНИЯ",
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Bold,
            color = palette.textPrimary
        )
        Text(
            text = "Нажмите на приложение, чтобы вернуть его в список",
            style = MaterialTheme.typography.bodySmall,
            color = palette.textSecondary
        )
        Spacer(Modifier.height(14.dp))

        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 320.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(sorted) { pkg ->
                val label = when (pkg) {
                    StationAppsPolicy.PKG_YANDEX_MUSIC -> "Музыка"
                    StationAppsPolicy.PKG_RADIO -> "Радио"
                    else -> runCatching {
                        val pm = context.packageManager
                        pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
                    }.getOrDefault(pkg)
                }
                TvSettingActionRow(
                    title = "Вернуть: $label",
                    subtitle = pkg,
                    trailingText = "Показать",
                    onClick = { onUnhide(pkg) },
                    modifier = if (pkg == sorted.first()) Modifier.focusRequester(firstFocus) else Modifier
                )
            }
        }

        Spacer(Modifier.height(14.dp))
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            TvActionButton(text = "Закрыть", onClick = onClose, tone = TvButtonTone.Primary)
        }
    }
}

@Composable
fun OtaUpdateModal(
    state: HomeUiState,
    onCheckUpdates: () -> Unit,
    onInstallUpdate: (force: Boolean) -> Unit,
    onClose: () -> Unit
) {
    val palette = LocalOpenStationPalette.current
    val checkFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { checkFocus.requestFocus() } }

    val o = state.otaJson
    val instVer = o?.optString("installedVersion", BuildConfig.VERSION_NAME) ?: BuildConfig.VERSION_NAME
    val latVer = o?.optString("latestVersion", "").orEmpty()
    val repo = o?.optString("repo", "Angel666/OpenStation-next") ?: "Angel666/OpenStation-next"
    val st = o?.optString("state", "idle") ?: "idle"
    val busy = o?.optBoolean("busy", false) == true
    val avail = o?.optBoolean("updateAvailable", false) == true
    val pct = o?.optInt("progressPct", 0) ?: 0
    val ptxt = o?.optString("progressText", "").orEmpty()
    val err = o?.optString("error", "").orEmpty().ifBlank { o?.optString("lastError", "").orEmpty() }
    val mismatch = OtaUiGuard.isVersionMismatch(BuildConfig.VERSION_NAME, instVer)
    val changelog = o?.optString("changelog", "").orEmpty()

    val comps = remember(o) {
        val arr = o?.optJSONArray("changedComponents")
        if (arr == null || arr.length() == 0) ""
        else (0 until arr.length()).joinToString(", ") { idx ->
            when (val raw = arr.optString(idx)) {
                "daemon" -> "система"
                "launcher" -> "ТВ-экран"
                "ime" -> "клавиатура"
                "bootanimation" -> "заставка"
                else -> raw
            }
        }
    }

    val statusLine = when {
        o == null -> "Проверка обновлений..."
        st == "error" -> "Ошибка: ${err.ifBlank { ptxt }}"
        busy -> "$pct% — $ptxt"
        avail -> "Доступно обновление! Ваши настройки, ключи и аккаунт сохранятся."
        st == "up_to_date" -> ptxt.ifBlank { "Установлена актуальная версия" }
        else -> "Нажмите «Проверить обновления» для поиска новой версии."
    }

    val canInstall = o != null && !busy && (avail || st == "up_to_date" || mismatch || (st == "error" && latVer.isNotBlank()))
    val installText = when {
        busy -> "Обновление ($pct%)..."
        avail && latVer.isNotBlank() -> "Установить v$latVer"
        mismatch -> "Восстановить / переустановить"
        else -> "Переустановить с GitHub"
    }

    TvDialogOverlay(onDismiss = onClose, maxWidth = 780.dp) {
        Text(
            text = "Обновление прошивки",
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Bold,
            color = palette.textPrimary
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = "Установлена версия: v$instVer",
            style = MaterialTheme.typography.bodyMedium,
            color = palette.textSecondary
        )
        if (mismatch) {
            Spacer(Modifier.height(4.dp))
            Text(
                text = "ТВ-лаунчер v${BuildConfig.VERSION_NAME} отличается от службы v$instVer — требуется обновление",
                style = MaterialTheme.typography.bodySmall,
                color = palette.warning
            )
        }
        if (latVer.isNotBlank()) {
            Spacer(Modifier.height(4.dp))
            Text(
                text = buildString {
                    append("Доступно на GitHub ($repo): v$latVer")
                    if (comps.isNotBlank()) append(" — $comps")
                },
                style = MaterialTheme.typography.bodySmall,
                color = palette.accent
            )
        }

        Spacer(Modifier.height(14.dp))

        TvCardContainer(
            modifier = Modifier.fillMaxWidth(),
            cornerRadius = 14.dp,
            contentPadding = PaddingValues(14.dp)
        ) {
            Text(
                text = statusLine,
                style = MaterialTheme.typography.bodyMedium,
                color = if (st == "error") palette.danger else palette.textPrimary
            )
            if (busy) {
                Spacer(Modifier.height(10.dp))
                TvProgressTrack(progress = (pct / 100f).coerceIn(0f, 1f), height = 8.dp)
            }
            if (changelog.isNotBlank()) {
                Spacer(Modifier.height(10.dp))
                Text(
                    text = "Что нового:\n$changelog",
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.accent,
                    modifier = Modifier.heightIn(max = 160.dp)
                )
            }
        }

        Spacer(Modifier.height(16.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            TvActionButton(
                text = "Проверить обновления",
                onClick = onCheckUpdates,
                tone = TvButtonTone.Secondary,
                modifier = Modifier.focusRequester(checkFocus)
            )
            TvActionButton(
                text = installText,
                onClick = { onInstallUpdate(!avail) },
                enabled = canInstall,
                tone = TvButtonTone.Primary
            )
            Spacer(Modifier.weight(1f))
            TvActionButton(text = "Закрыть", onClick = onClose, tone = TvButtonTone.Ghost)
        }
    }
}
