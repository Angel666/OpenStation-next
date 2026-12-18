package com.openstation.launcher

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.SystemUpdateAlt
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.openstation.launcher.station.OtaProgressOutcome
import com.openstation.launcher.station.OtaUiGuard
import com.openstation.launcher.ui.components.TvActionButton
import com.openstation.launcher.ui.components.TvButtonTone
import com.openstation.launcher.ui.components.TvCardContainer
import com.openstation.launcher.ui.components.TvPill
import com.openstation.launcher.ui.components.TvProgressTrack
import com.openstation.launcher.ui.components.TvScreenBackground
import com.openstation.launcher.ui.theme.LiquidGlassKit
import com.openstation.launcher.ui.theme.LocalOpenStationPalette
import com.openstation.launcher.ui.theme.OpenStationTvTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/** Full-screen OTA status; the daemon remains responsible for the installation. */
class OtaProgressActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val initialTarget = OtaUiGuard.normalizeVersion(intent.getStringExtra("targetVersion"))
        val savedTheme = LiquidGlassKit.loadSavedThemeId(this)

        setContent {
            OpenStationTvTheme(themeId = savedTheme) {
                OtaProgressScreen(
                    initialTargetVersion = initialTarget,
                    onClose = { finish() }
                )
            }
        }
    }
}

@Composable
private fun OtaProgressScreen(
    initialTargetVersion: String,
    onClose: () -> Unit
) {
    val palette = LocalOpenStationPalette.current
    var targetVersion by remember { mutableStateOf(initialTargetVersion) }
    var seenUpdate by remember { mutableStateOf(false) }
    var seenRestarting by remember { mutableStateOf(false) }
    var titleText by remember { mutableStateOf("Готовим обновление") }
    var detailsText by remember { mutableStateOf("Пожалуйста, не отключайте питание станции") }
    var percentText by remember { mutableStateOf("0%") }
    var rawProgress by remember { mutableFloatStateOf(0f) }
    var isFailed by remember { mutableStateOf(false) }

    val animProgress by animateFloatAsState(
        targetValue = rawProgress,
        animationSpec = tween(durationMillis = 420),
        label = "otaProgress"
    )
    val closeFocus = remember { FocusRequester() }

    LaunchedEffect(Unit) {
        while (isActive) {
            val data = withContext(Dispatchers.IO) {
                runCatching {
                    val conn = (URL("http://127.0.0.1:8080/api/ota/status").openConnection() as HttpURLConnection).apply {
                        connectTimeout = 2000
                        readTimeout = 2000
                    }
                    try {
                        JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
                    } finally {
                        conn.disconnect()
                    }
                }.getOrNull()
            }

            if (data != null) {
                val state = data.optString("state")
                val installedVer = data.optString("installedVersion", "")
                if (targetVersion.isBlank()) {
                    val lv = OtaUiGuard.normalizeVersion(data.optString("latestVersion"))
                    if (lv.isNotEmpty() && lv != OtaUiGuard.normalizeVersion(installedVer)) {
                        targetVersion = lv
                    }
                }
                when (OtaUiGuard.classifyProgressPoll(state, seenUpdate, seenRestarting, installedVer, targetVersion)) {
                    OtaProgressOutcome.PROGRESS -> {
                        seenUpdate = true
                        isFailed = false
                        if (state == "restarting") seenRestarting = true
                        titleText = if (state == "restarting") "Завершаем обновление" else "Обновляем станцию"
                        detailsText = data.optString("progressText").ifBlank { "Пожалуйста, не отключайте питание" }
                        val value = data.optInt("progressPct", 0).coerceIn(0, 100)
                        percentText = "$value%"
                        rawProgress = value / 100f
                    }
                    OtaProgressOutcome.ERROR -> {
                        isFailed = true
                        val errMsg = data.optString("error").ifBlank {
                            data.optString("lastError").ifBlank { "Попробуйте ещё раз" }
                        }
                        titleText = "Не удалось обновиться"
                        detailsText = errMsg
                        percentText = ""
                    }
                    OtaProgressOutcome.ROLLED_BACK -> {
                        isFailed = true
                        titleText = "Обновление остановлено (откат)"
                        val instLabel = OtaUiGuard.normalizeVersion(installedVer).ifBlank { "?" }
                        val tgtLabel = targetVersion.ifBlank { "?" }
                        detailsText = "Служба openstationd вернулась к версии v$instLabel вместо v$tgtLabel."
                        percentText = ""
                    }
                    OtaProgressOutcome.SUCCESS_REBOOTING -> {
                        isFailed = false
                        titleText = "Обновление установлено"
                        detailsText = "Перезагружаем станцию…"
                        percentText = "100%"
                        rawProgress = 1f
                    }
                    OtaProgressOutcome.WAIT -> {}
                }
            } else if (seenUpdate) {
                detailsText = "Связь временно недоступна. Проверяем состояние…"
            }

            delay(700L)
        }
    }

    LaunchedEffect(isFailed) {
        if (isFailed) {
            runCatching { closeFocus.requestFocus() }
        }
    }

    TvScreenBackground {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 48.dp, vertical = 32.dp),
            contentAlignment = Alignment.Center
        ) {
            TvCardContainer(
                modifier = Modifier.widthIn(max = 760.dp).fillMaxWidth(),
                cornerRadius = 24.dp
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.SystemUpdateAlt,
                            contentDescription = null,
                            tint = if (isFailed) palette.danger else palette.accent,
                            modifier = Modifier.size(22.dp)
                        )
                        TvPill(
                            text = if (targetVersion.isNotBlank()) "OPENSTATION • v$targetVersion" else "OPENSTATION • ОБНОВЛЕНИЕ",
                            selected = !isFailed,
                            badgeColor = if (isFailed) palette.danger else palette.accent
                        )
                    }

                    Text(
                        text = titleText,
                        style = MaterialTheme.typography.displayMedium,
                        color = palette.textPrimary,
                        textAlign = TextAlign.Center
                    )

                    Text(
                        text = detailsText,
                        style = MaterialTheme.typography.bodyLarge,
                        color = palette.textSecondary,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.widthIn(max = 600.dp)
                    )

                    if (percentText.isNotEmpty()) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = percentText,
                            style = MaterialTheme.typography.headlineLarge,
                            color = palette.textPrimary
                        )
                        TvProgressTrack(
                            progress = animProgress,
                            height = 10.dp,
                            fillColor = palette.accent
                        )
                        Text(
                            text = "После установки станция автоматически перезагрузится",
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.textMuted
                        )
                    }

                    if (isFailed) {
                        Spacer(Modifier.height(4.dp))
                        TvActionButton(
                            text = "Закрыть",
                            tone = TvButtonTone.Primary,
                            onClick = onClose,
                            modifier = Modifier.focusRequester(closeFocus)
                        )
                    }
                }
            }
        }
    }
}
