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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AcUnit
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.Equalizer
import androidx.compose.material.icons.rounded.Gamepad
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Lightbulb
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.SettingsRemote
import androidx.compose.material.icons.rounded.Speaker
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.Thunderstorm
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material.icons.rounded.WaterDrop
import androidx.compose.material.icons.rounded.WbSunny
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
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import com.openstation.launcher.BuildConfig
import com.openstation.launcher.R
import com.openstation.launcher.station.SetupAddress
import com.openstation.launcher.station.StationCapabilities
import com.openstation.launcher.ui.components.AliceOrbCanvas
import com.openstation.launcher.ui.components.HomeEqWidget
import com.openstation.launcher.ui.components.TvActionButton
import com.openstation.launcher.ui.components.TvButtonTone
import com.openstation.launcher.ui.components.TvCardContainer
import com.openstation.launcher.ui.components.TvPill
import com.openstation.launcher.ui.components.TvSectionHeader
import com.openstation.launcher.ui.overlay.LiveOrbState
import com.openstation.launcher.ui.theme.LocalOpenStationPalette
import com.openstation.launcher.util.QrGenerator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private data class StationSettingTile(
    val icon: ImageVector,
    val title: String,
    val value: String,
    val activeHighlight: Boolean = false,
    val onClick: () -> Unit
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HomeStationScreen(
    state: HomeUiState,
    firstFocusRequester: FocusRequester,
    animateOrb: Boolean,
    onOpenAssistantSettings: () -> Unit,
    onOpenOtaDialog: () -> Unit,
    onOpenWebRemoteQr: () -> Unit,
    onOpenScreensaver: () -> Unit,
    onOpenCustomization: () -> Unit,
    onCycleRoute: () -> Unit,
    onCycleEq: () -> Unit,
    onStepEqChannel: (Int, Int) -> Unit,
    onEqAdjustingChanged: (Boolean) -> Unit,
    onToggleMute: () -> Unit,
    onCycleRing: () -> Unit,
    onCycleVisualizer: () -> Unit,
    onOpenTimers: () -> Unit,
    onOpenBlindControls: () -> Unit,
    onOpenRemoteSetup: () -> Unit,
    onOpenKeyboard: () -> Unit,
    onToggleCec: () -> Unit,
    onOpenWizard: () -> Unit,
    onOpenMiscRepair: () -> Unit,
    onOpenAndroidSettings: () -> Unit,
    onToggleBt: () -> Unit,
    onOpenWeather: () -> Unit,
    onFindRemote: () -> Unit,
    onTogglePlugin: (HomePluginItem) -> Unit,
    onOpenPluginDetails: (HomePluginItem) -> Unit,
    onSwitchToHome: () -> Unit
) {
    val palette = LocalOpenStationPalette.current
    val context = LocalContext.current
    val listState = rememberLazyListState()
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

    LaunchedEffect(state.currentPage, state.subScreen, state.activeModal) {
        if (state.currentPage == 2 && state.subScreen == HomeSubScreen.NONE && state.activeModal == HomeModal.NONE) {
            listState.scrollToItem(0)
            runCatching { firstFocusRequester.requestFocus() }
        }
    }

    val effName = state.assistantName.ifBlank { "Алиса" }
    val voiceLabel = StationCapabilities.voices.firstOrNull { it.first == state.assistantVoice }?.second ?: state.assistantVoice
    val telemetryText = if (state.daemonOnline) {
        val astState = if (state.assistantState != "idle") {
            "$effName ${LiveOrbState.activeWord()}"
        } else {
            "$effName ${LiveOrbState.readyWord()}"
        }
        "$astState · Прошивка v${state.fwVer}"
    } else {
        "Ожидание системы..."
    }

    val otaAvail = state.otaJson?.optBoolean("updateAvailable", false) == true
    val otaBusy = state.otaJson?.optBoolean("busy", false) == true
    val otaPct = state.otaJson?.optInt("progressPct", 0) ?: 0
    val otaLatestVer = state.otaJson?.optString("latestVersion", "").orEmpty()
    val otaButtonLabel = when {
        otaBusy -> "OTA $otaPct%"
        otaAvail && otaLatestVer.isNotBlank() -> "Обновить v$otaLatestVer"
        otaAvail -> "Обновить"
        else -> "Обновления (OTA)"
    }

    val timersSub = when {
        state.ringingAlarmIsTimer == true -> "Сработал таймер!"
        state.ringingAlarmIsTimer == false -> "Звонит будильник!"
        state.timersCount > 0 && state.alarmsEnabledCount > 0 -> "Таймеров: ${state.timersCount} · будильников: ${state.alarmsEnabledCount}"
        state.timersCount > 0 -> "Активных таймеров: ${state.timersCount}"
        state.alarmsEnabledCount > 0 -> "Будильников: ${state.alarmsEnabledCount}"
        else -> "Нет активных"
    }

    val soundTiles = listOf(
        StationSettingTile(Icons.Rounded.Speaker, "Выход звука", homeRouteLabel(state.outputRoute), onClick = onCycleRoute),
        StationSettingTile(Icons.Rounded.Equalizer, "Пресет EQ", homeEqLabel(state.eqPreset), onClick = onCycleEq),
        StationSettingTile(
            icon = if (state.micMuted) Icons.Rounded.MicOff else Icons.Rounded.Mic,
            title = "Микрофон",
            value = if (state.micMuted) "Выключен" else "Включён",
            activeHighlight = state.micMuted,
            onClick = onToggleMute
        ),
        StationSettingTile(Icons.Rounded.Lightbulb, "Кольцо LED", homeRingLabel(state.ringMode), onClick = onCycleRing),
        StationSettingTile(Icons.Rounded.GraphicEq, "Экранчик", homeVisualizerLabel(state.visualizerStyle), onClick = onCycleVisualizer)
    )

    val systemTiles = listOf(
        StationSettingTile(Icons.Rounded.Timer, "Таймеры и будильники", timersSub, activeHighlight = state.ringingAlarmIsTimer != null, onClick = onOpenTimers),
        StationSettingTile(Icons.Rounded.SettingsRemote, "BLE-пульт", "Подключение и настройка", onClick = onOpenRemoteSetup),
        StationSettingTile(Icons.Rounded.Gamepad, "Кнопки пульта", "Жесты и действия", onClick = onOpenBlindControls),
        StationSettingTile(Icons.Rounded.Keyboard, "Клавиатура", "OpenStation IME", onClick = onOpenKeyboard),
        StationSettingTile(
            Icons.Rounded.Tv,
            "Телевизор HDMI",
            if (state.cecStandbySent) "Выключение отправлено" else "Вкл/выкл по CEC",
            onClick = onToggleCec
        ),
        StationSettingTile(Icons.Rounded.AutoAwesome, "Мастер", "Первая настройка", onClick = onOpenWizard),
        StationSettingTile(Icons.Rounded.Memory, "Диагностика", "Wi-Fi и Bluetooth", onClick = onOpenMiscRepair),
        StationSettingTile(Icons.Rounded.Settings, "Android ТВ", "Системные настройки", onClick = onOpenAndroidSettings)
    )

    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(top = 6.dp, bottom = 36.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // 1. Station Hardware Info Card + QR + OTA + Screensaver
        item(key = "station_info_hero") {
            TvCardContainer(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp),
                cornerRadius = 20.dp,
                contentPadding = PaddingValues(horizontal = 18.dp, vertical = 14.dp)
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
                        Spacer(Modifier.width(14.dp))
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
                                text = telemetryText,
                                selected = false,
                                badgeColor = if (state.daemonOnline) palette.success else palette.warning
                            )
                            TvPill(
                                text = "IP ${state.localIp}",
                                selected = false
                            )
                            TvPill(
                                text = "Громкость ${state.volumePct}%",
                                selected = false
                            )
                        }
                        Spacer(Modifier.height(12.dp))
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            TvActionButton(
                                text = otaButtonLabel,
                                onClick = onOpenOtaDialog,
                                tone = if (otaAvail && !otaBusy) TvButtonTone.Primary else TvButtonTone.Secondary,
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 9.dp),
                                modifier = Modifier
                                    .focusRequester(firstFocusRequester)
                                    .onPreviewKeyEvent { ev ->
                                        if (ev.type == KeyEventType.KeyDown && ev.key == Key.DirectionLeft) {
                                            onSwitchToHome()
                                            true
                                        } else false
                                    },
                                leading = {
                                    Icon(Icons.Rounded.SystemUpdate, null, modifier = Modifier.size(17.dp))
                                }
                            )
                            TvActionButton(
                                text = "Оформление",
                                onClick = onOpenCustomization,
                                tone = TvButtonTone.Secondary,
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 9.dp),
                                leading = {
                                    Icon(Icons.Rounded.Tune, null, modifier = Modifier.size(17.dp))
                                }
                            )
                            TvActionButton(
                                text = "Заставка",
                                onClick = onOpenScreensaver,
                                tone = TvButtonTone.Secondary,
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 9.dp),
                                leading = {
                                    Icon(Icons.Rounded.Bedtime, null, modifier = Modifier.size(17.dp))
                                }
                            )
                        }
                    }

                    Spacer(Modifier.width(12.dp))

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
                            modifier = Modifier.padding(8.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            if (qrBitmap != null) {
                                Box(
                                    modifier = Modifier
                                        .size(78.dp)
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
                                        .size(78.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(palette.surface3),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.QrCode2,
                                        contentDescription = null,
                                        tint = palette.textSecondary,
                                        modifier = Modifier.size(36.dp)
                                    )
                                }
                            }
                            Spacer(Modifier.height(5.dp))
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

        // 2. Prominent Down Transition Card -> Assistant Settings & Live Orb
        item(key = "assistant_transition_card") {
            TvCardContainer(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp)
                    .onPreviewKeyEvent { ev ->
                        if (ev.type == KeyEventType.KeyDown && ev.key == Key.DirectionLeft) {
                            onSwitchToHome()
                            true
                        } else false
                    },
                onClick = onOpenAssistantSettings,
                cornerRadius = 18.dp,
                contentPadding = PaddingValues(horizontal = 18.dp, vertical = 12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        AliceOrbCanvas(
                            modifier = Modifier.size(48.dp),
                            animate = animateOrb
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Настройки ассистента и Сфера",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = palette.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "Имя: $effName · Голос: $voiceLabel · Wake Word · Эхо и перебивание",
                                style = MaterialTheme.typography.bodySmall,
                                color = palette.textSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    Spacer(Modifier.width(12.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        TvPill(text = "Открыть Сферу", selected = true)
                        Icon(
                            imageVector = Icons.Rounded.KeyboardArrowDown,
                            contentDescription = null,
                            tint = palette.accent,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
            }
        }

        // 3. Sound & Light Settings Section
        item(key = "sound_light_settings") {
            Column(
                modifier = Modifier.padding(horizontal = 24.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                TvSectionHeader(
                    title = "Звук и подсветка",
                    subtitle = "Маршрутизация звука, эквалайзер и матрица/кольцо станции"
                )
                soundTiles.chunked(3).forEach { rowTiles ->
                    StationTilesRow(
                        items = rowTiles,
                        columns = 3,
                        onLeftFromFirst = onSwitchToHome
                    )
                }
            }
        }

        // 4. Interactive Live EQ + Hardware Quick Widgets (BT, Weather, BLE Remote Finder)
        item(key = "hardware_controls_widgets") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalAlignment = Alignment.Top
            ) {
                Box(modifier = Modifier.weight(1.25f)) {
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
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    val btDotColor = when {
                        state.btDiscoverable -> Color(0xFF38BDF8)
                        state.btEnabled -> Color(0xFF34D399)
                        else -> palette.textMuted
                    }
                    val btSub = when {
                        state.btDiscoverable -> "Поиск пары: OpenStation Max"
                        state.btEnabled -> "Включена · Готова к музыке"
                        else -> "Выключена · Нажмите для пары"
                    }
                    TvCardContainer(
                        modifier = Modifier.fillMaxWidth(),
                        onClick = onToggleBt,
                        cornerRadius = 15.dp,
                        contentPadding = PaddingValues(14.dp)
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
                            Icon(Icons.Rounded.Bluetooth, null, tint = Color(0xFFC084FC), modifier = Modifier.size(16.dp))
                            Text(
                                text = "BLUETOOTH КОЛОНКА",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = Color(0xFFC084FC)
                            )
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = btSub,
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        val tempTxt = if (state.weatherValid) {
                            "${if (state.weatherTemp > 0) "+" else ""}${state.weatherTemp}°"
                        } else "--°"
                        TvCardContainer(
                            modifier = Modifier.weight(1f),
                            onClick = onOpenWeather,
                            cornerRadius = 15.dp,
                            contentPadding = PaddingValues(14.dp)
                        ) {
                            val stationWeatherIcon = when (
                                if (state.weatherValid) {
                                    com.openstation.launcher.station.ScreensaverScenes.weatherIconKind(state.weatherCondition)
                                } else {
                                    com.openstation.launcher.station.ScreensaverScenes.WeatherIconKind.CLOUD
                                }
                            ) {
                                com.openstation.launcher.station.ScreensaverScenes.WeatherIconKind.SUN -> Icons.Rounded.WbSunny
                                com.openstation.launcher.station.ScreensaverScenes.WeatherIconKind.RAIN -> Icons.Rounded.WaterDrop
                                com.openstation.launcher.station.ScreensaverScenes.WeatherIconKind.THUNDER -> Icons.Rounded.Thunderstorm
                                com.openstation.launcher.station.ScreensaverScenes.WeatherIconKind.SNOW -> Icons.Rounded.AcUnit
                                else -> Icons.Rounded.Cloud
                            }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(stationWeatherIcon, null, tint = palette.accent, modifier = Modifier.size(16.dp))
                                Text(
                                    text = "Погода $tempTxt",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = palette.textPrimary,
                                    maxLines = 1
                                )
                            }
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = if (state.weatherValid) state.weatherConditionText.ifBlank { state.weatherCity } else "Спросить погоду",
                                style = MaterialTheme.typography.bodySmall,
                                color = palette.textSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        TvCardContainer(
                            modifier = Modifier.weight(1f),
                            onClick = onFindRemote,
                            cornerRadius = 15.dp,
                            contentPadding = PaddingValues(14.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(Icons.Rounded.SettingsRemote, null, tint = palette.success, modifier = Modifier.size(16.dp))
                                Text(
                                    text = "Найти пульт",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = palette.textPrimary,
                                    maxLines = 1
                                )
                            }
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = if (state.remoteBonded) {
                                    val bat = if (state.remoteBatteryPct >= 0) " · ${state.remoteBatteryPct}%" else ""
                                    "${state.remoteName}$bat"
                                } else "BLE-зуммер",
                                style = MaterialTheme.typography.bodySmall,
                                color = palette.textSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }

        // 5. System & Management Grid
        item(key = "system_settings_grid") {
            Column(
                modifier = Modifier.padding(horizontal = 24.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                TvSectionHeader(
                    title = "Система и управление",
                    subtitle = "Таймеры, пульт, клавиатура, диагностика и системные параметры ТВ"
                )
                systemTiles.chunked(4).forEach { rowTiles ->
                    StationTilesRow(
                        items = rowTiles,
                        columns = 4,
                        onLeftFromFirst = onSwitchToHome
                    )
                }
            }
        }

        // 6. Plugins Section
        item(key = "plugins_section") {
            Column(
                modifier = Modifier.padding(horizontal = 24.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                val enabledCount = state.plugins.count { it.enabled }
                TvSectionHeader(
                    title = "Плагины OpenStation",
                    subtitle = if (state.plugins.isNotEmpty()) {
                        "Включено $enabledCount из ${state.plugins.size} · OK — вкл/выкл · удерж. OK — действия"
                    } else {
                        "Модули расширения в openstationd"
                    }
                )

                when {
                    state.plugins.isEmpty() -> {
                        TvCardContainer(
                            modifier = Modifier.fillMaxWidth(),
                            cornerRadius = 16.dp,
                            contentPadding = PaddingValues(16.dp)
                        ) {
                            Text(
                                text = when {
                                    state.pluginsLoading -> "Загрузка плагинов..."
                                    state.pluginsOffline -> "Служба openstationd недоступна"
                                    else -> "Плагины не установлены. Каталог — в веб-пульте (${state.localIp}:8080), раздел «Плагины»."
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = palette.textSecondary
                            )
                        }
                    }
                    else -> {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            state.plugins.chunked(2).forEach { pair ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    pair.forEachIndexed { colIdx, plugin ->
                                        TvCardContainer(
                                            modifier = Modifier
                                                .weight(1f)
                                                .then(
                                                    if (colIdx == 0) {
                                                        Modifier.onPreviewKeyEvent { ev ->
                                                            if (ev.type == KeyEventType.KeyDown && ev.key == Key.DirectionLeft) {
                                                                onSwitchToHome()
                                                                true
                                                            } else false
                                                        }
                                                    } else Modifier
                                                ),
                                            onClick = { onTogglePlugin(plugin) },
                                            onLongClick = { onOpenPluginDetails(plugin) },
                                            selected = plugin.enabled,
                                            cornerRadius = 14.dp,
                                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp)
                                        ) {
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Box(
                                                    modifier = Modifier
                                                        .size(36.dp)
                                                        .clip(RoundedCornerShape(10.dp))
                                                        .background(
                                                            if (plugin.enabled) palette.success.copy(alpha = 0.2f)
                                                            else palette.accent.copy(alpha = 0.14f)
                                                        ),
                                                    contentAlignment = Alignment.Center
                                                ) {
                                                    Icon(
                                                        imageVector = Icons.Rounded.Bolt,
                                                        contentDescription = null,
                                                        tint = if (plugin.enabled) palette.success else palette.accent,
                                                        modifier = Modifier.size(18.dp)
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
                                                Spacer(Modifier.width(8.dp))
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
}

@Composable
private fun StationTilesRow(
    items: List<StationSettingTile>,
    columns: Int = items.size,
    onLeftFromFirst: () -> Unit
) {
    val palette = LocalOpenStationPalette.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        items.forEachIndexed { idx, item ->
            TvCardContainer(
                modifier = Modifier
                    .weight(1f)
                    .then(
                        if (idx == 0) {
                            Modifier.onPreviewKeyEvent { ev ->
                                if (ev.type == KeyEventType.KeyDown && ev.key == Key.DirectionLeft) {
                                    onLeftFromFirst()
                                    true
                                } else false
                            }
                        } else Modifier
                    ),
                onClick = item.onClick,
                selected = item.activeHighlight,
                cornerRadius = 14.dp,
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(34.dp)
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
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    Spacer(Modifier.width(10.dp))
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
