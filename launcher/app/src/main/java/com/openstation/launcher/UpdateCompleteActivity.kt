package com.openstation.launcher

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Campaign
import androidx.compose.material.icons.rounded.Check
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.openstation.launcher.ui.components.AliceOrbCanvas
import com.openstation.launcher.ui.components.TvActionButton
import com.openstation.launcher.ui.components.TvButtonTone
import com.openstation.launcher.ui.components.TvCardContainer
import com.openstation.launcher.ui.components.TvPill
import com.openstation.launcher.ui.components.TvScreenBackground
import com.openstation.launcher.ui.theme.LiquidGlassKit
import com.openstation.launcher.ui.theme.LocalOpenStationPalette
import com.openstation.launcher.ui.theme.OpenStationTvTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/** One-time confirmation for a completed OTA, distinct from first-time setup. */
class UpdateCompleteActivity : ComponentActivity() {
    private val prefs by lazy { getSharedPreferences("openstation_update_intro", MODE_PRIVATE) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val version = intent.getStringExtra("version").orEmpty().trim()
        val notes = intent.getStringExtra("changelog").orEmpty().trim()
        val shouldAnnounce = intent.getBooleanExtra("announce", false) &&
            prefs.getString("announced_version", "") != version
        if (shouldAnnounce) {
            prefs.edit().putString("announced_version", version).apply()
        }
        val savedTheme = LiquidGlassKit.loadSavedThemeId(this)

        setContent {
            OpenStationTvTheme(themeId = savedTheme) {
                UpdateCompleteScreen(
                    version = version,
                    notes = notes,
                    autoAnnounce = shouldAnnounce,
                    onPost = { path, body -> postJson(path, body) },
                    onFinish = { if (!isFinishing) finish() }
                )
            }
        }
    }

    private fun postJson(path: String, body: String): Boolean = try {
        val conn = URL("http://127.0.0.1:8080$path").openConnection() as HttpURLConnection
        try {
            conn.requestMethod = "POST"
            conn.doOutput = true
            conn.connectTimeout = 3000
            conn.readTimeout = 5000
            conn.setRequestProperty("Content-Type", "application/json")
            conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            conn.responseCode in 200..299
        } finally {
            conn.disconnect()
        }
    } catch (_: Exception) {
        false
    }
}

@Composable
private fun UpdateCompleteScreen(
    version: String,
    notes: String,
    autoAnnounce: Boolean,
    onPost: (String, String) -> Boolean,
    onFinish: () -> Unit
) {
    val palette = LocalOpenStationPalette.current
    val scope = rememberCoroutineScope()
    var voiceHint by remember { mutableStateOf("") }
    var closing by remember { mutableStateOf(false) }
    val doneFocus = remember { FocusRequester() }

    fun announce() {
        val summary = notes.replace(Regex("[\\r\\n]+"), " ").take(350)
        val message = "Я обновилась." + if (summary.isNotBlank()) " Что нового: $summary" else " Подробности на экране."
        voiceHint = "Готовлю голосовое сообщение…"
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                onPost("/api/assistant/update_announcement", JSONObject().put("text", message).toString())
            }
            voiceHint = if (ok) "" else "Голос сейчас недоступен — изменения показаны выше."
        }
    }

    fun closeScreen() {
        if (closing) return
        closing = true
        scope.launch {
            withContext(Dispatchers.IO) { onPost("/api/setup/dismiss_ota_wizard", "{}") }
            onFinish()
        }
    }

    BackHandler { closeScreen() }

    LaunchedEffect(Unit) {
        runCatching { doneFocus.requestFocus() }
        if (autoAnnounce) {
            delay(1200L)
            if (!closing) announce()
        }
    }

    TvScreenBackground {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 48.dp, vertical = 32.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(40.dp)
        ) {
            Box(
                modifier = Modifier
                    .weight(0.38f)
                    .fillMaxHeight(),
                contentAlignment = Alignment.Center
            ) {
                AliceOrbCanvas(modifier = Modifier.size(280.dp))
            }

            Column(
                modifier = Modifier
                    .weight(0.62f)
                    .fillMaxHeight(),
                verticalArrangement = Arrangement.Center
            ) {
                TvPill(
                    text = if (version.isBlank()) "OPENSTATION • ОБНОВЛЕНИЕ" else "OPENSTATION • v$version",
                    selected = true,
                    badgeColor = palette.success
                )
                Spacer(Modifier.height(14.dp))
                Text(
                    text = "Всё готово",
                    style = MaterialTheme.typography.displayLarge,
                    color = palette.textPrimary
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = if (version.isBlank()) "Я обновилась" else "Я обновилась до версии $version",
                    style = MaterialTheme.typography.titleLarge,
                    color = palette.textSecondary
                )
                Spacer(Modifier.height(20.dp))

                TvCardContainer(
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .fillMaxWidth()
                        .widthIn(max = 680.dp),
                    cornerRadius = 18.dp
                ) {
                    Text(
                        text = "ЧТО НОВОГО",
                        style = MaterialTheme.typography.labelLarge,
                        color = palette.accent
                    )
                    Spacer(Modifier.height(10.dp))
                    val description = if (notes.isBlank()) {
                        "Обновление установлено. Подробности доступны в разделе обновлений."
                    } else notes
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(220.dp)
                            .verticalScroll(rememberScrollState())
                    ) {
                        Text(
                            text = description,
                            style = MaterialTheme.typography.bodyLarge,
                            color = palette.textPrimary,
                            modifier = Modifier.widthIn(max = 600.dp)
                        )
                    }
                }

                if (voiceHint.isNotBlank()) {
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = voiceHint,
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.accent
                    )
                }

                Spacer(Modifier.height(20.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TvActionButton(
                        text = "Продолжить",
                        tone = TvButtonTone.Primary,
                        onClick = { closeScreen() },
                        modifier = Modifier.focusRequester(doneFocus),
                        leading = {
                            Icon(
                                imageVector = Icons.Rounded.Check,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    )
                    TvActionButton(
                        text = "Озвучить",
                        tone = TvButtonTone.Secondary,
                        onClick = { announce() },
                        leading = {
                            Icon(
                                imageVector = Icons.Rounded.Campaign,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    )
                }
            }
        }
    }
}
