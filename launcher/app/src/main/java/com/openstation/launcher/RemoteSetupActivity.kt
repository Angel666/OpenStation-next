package com.openstation.launcher

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SettingsRemote
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Border
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.SurfaceDefaults
import androidx.tv.material3.Text
import com.openstation.launcher.remote.BleRemoteManager
import com.openstation.launcher.ui.components.TvActionButton
import com.openstation.launcher.ui.components.TvButtonTone
import com.openstation.launcher.ui.components.TvCardContainer
import com.openstation.launcher.ui.components.TvScreenBackground
import com.openstation.launcher.ui.theme.LiquidGlassKit
import com.openstation.launcher.ui.theme.LocalOpenStationPalette
import com.openstation.launcher.ui.theme.OpenStationTvTheme
import kotlinx.coroutines.delay

class RemoteSetupActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        StationAudioService.ensureStarted(this)
        val savedTheme = LiquidGlassKit.loadSavedThemeId(this)

        setContent {
            OpenStationTvTheme(themeId = savedTheme) {
                RemoteSetupScreen(onClose = { finish() })
            }
        }
    }

    override fun onDestroy() {
        StationAudioService.instance?.bleRemoteManager?.stopScan()
        super.onDestroy()
    }
}

@Composable
private fun RemoteSetupScreen(onClose: () -> Unit) {
    val palette = LocalOpenStationPalette.current
    var scanState by remember { mutableStateOf("scanning") }
    var statusDetail by remember { mutableStateOf("Подготовка BLE-адаптера…") }
    var searchNonce by remember { mutableIntStateOf(0) }
    var forceScan by remember { mutableStateOf(false) }

    val retryFocus = remember { FocusRequester() }
    val closeFocus = remember { FocusRequester() }

    BackHandler { onClose() }

    DisposableEffect(Unit) {
        onDispose {
            StationAudioService.instance?.bleRemoteManager?.stopScan()
        }
    }

    LaunchedEffect(searchNonce) {
        var manager: BleRemoteManager? = null
        for (attempt in 0..10) {
            manager = StationAudioService.instance?.bleRemoteManager
            if (manager != null) break
            delay(500L)
        }
        if (manager == null) {
            scanState = "error"
            statusDetail = "Служба пульта не запустилась. Нажмите «Повторить поиск»."
            return@LaunchedEffect
        }
        manager.startAutoScanAndPair(60_000L, forceScan = forceScan) { state, detail ->
            scanState = state
            val st = manager.getRemoteStatus()
            statusDetail = if (state == "connected" && st.batteryPct >= 0 && !detail.contains("%")) {
                "$detail · Заряд ${st.batteryPct}%"
            } else {
                detail
            }
        }
    }

    LaunchedEffect(Unit) {
        runCatching { closeFocus.requestFocus() }
    }

    LaunchedEffect(scanState) {
        if (scanState == "not_found" || scanState == "error") {
            runCatching { retryFocus.requestFocus() }
        }
    }

    val pulseAlpha by rememberInfiniteTransition(label = "blePulse").animateFloat(
        initialValue = 1f,
        targetValue = 0.28f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 750),
            repeatMode = RepeatMode.Reverse
        ),
        label = "bleDot"
    )

    val (badgeText, badgeColor) = when (scanState) {
        "connected" -> "ПУЛЬТ ПОДКЛЮЧЁН" to palette.success
        "not_found", "error" -> "НУЖЕН ПОВТОР ПОИСКА" to palette.warning
        else -> "ПОИСК BLUETOOTH LE ПУЛЬТА" to palette.accent
    }

    TvScreenBackground {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 48.dp, vertical = 32.dp),
            contentAlignment = Alignment.Center
        ) {
            TvCardContainer(
                modifier = Modifier.widthIn(max = 720.dp).fillMaxWidth(),
                cornerRadius = 24.dp
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        colors = SurfaceDefaults.colors(containerColor = badgeColor.copy(alpha = 0.16f)),
                        border = Border(BorderStroke(1.dp, badgeColor.copy(alpha = 0.55f)))
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(9.dp)
                                    .clip(CircleShape)
                                    .alpha(if (scanState == "scanning") pulseAlpha else 1f)
                                    .background(badgeColor)
                            )
                            Text(
                                text = badgeText,
                                style = MaterialTheme.typography.labelMedium,
                                color = badgeColor
                            )
                        }
                    }

                    Icon(
                        imageVector = Icons.Rounded.SettingsRemote,
                        contentDescription = null,
                        tint = badgeColor,
                        modifier = Modifier.size(44.dp)
                    )

                    Text(
                        text = "Подключение пульта",
                        style = MaterialTheme.typography.headlineLarge,
                        color = palette.textPrimary,
                        textAlign = TextAlign.Center
                    )

                    Text(
                        text = "Удерживайте кнопки «Домой» и «Громкость −» на пульте около 5 секунд, пока индикатор не начнёт мигать. Станция подключит пульт автоматически.",
                        style = MaterialTheme.typography.bodyLarge,
                        color = palette.textSecondary,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.widthIn(max = 560.dp)
                    )

                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                        colors = SurfaceDefaults.colors(containerColor = palette.surface2),
                        border = Border(BorderStroke(1.dp, palette.border))
                    ) {
                        Text(
                            text = statusDetail,
                            style = MaterialTheme.typography.bodyLarge,
                            color = when (scanState) {
                                "connected" -> palette.success
                                "not_found", "error" -> palette.warning
                                else -> palette.textPrimary
                            },
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(horizontal = 20.dp, vertical = 14.dp)
                        )
                    }

                    Spacer(Modifier.height(4.dp))

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TvActionButton(
                            text = "Повторить поиск",
                            tone = TvButtonTone.Primary,
                            modifier = Modifier.focusRequester(retryFocus),
                            onClick = {
                                StationAudioService.instance?.bleRemoteManager?.stopScan()
                                scanState = "scanning"
                                statusDetail = "Повторное сканирование BLE-эфира…"
                                forceScan = true
                                searchNonce++
                            },
                            leading = {
                                Icon(
                                    imageVector = Icons.Rounded.Refresh,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        )

                        TvActionButton(
                            text = "Забыть и заново",
                            tone = TvButtonTone.Secondary,
                            onClick = {
                                val mgr = StationAudioService.instance?.bleRemoteManager
                                if (mgr == null) {
                                    scanState = "error"
                                    statusDetail = "Служба пульта ещё запускается."
                                } else {
                                    scanState = "scanning"
                                    statusDetail = "Очищаю старое сопряжение и запускаю поиск…"
                                    mgr.forgetBondedRemotes { _, _ ->
                                        forceScan = true
                                        searchNonce++
                                    }
                                }
                            },
                            leading = {
                                Icon(
                                    imageVector = Icons.Rounded.DeleteSweep,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        )

                        TvActionButton(
                            text = "Закрыть",
                            tone = TvButtonTone.Ghost,
                            modifier = Modifier.focusRequester(closeFocus),
                            onClick = onClose
                        )
                    }
                }
            }
        }
    }
}
