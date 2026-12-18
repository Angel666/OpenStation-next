package com.openstation.launcher.ui.overlay

import android.app.Activity
import android.os.Handler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Border
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.SurfaceDefaults
import androidx.tv.material3.Text
import com.openstation.launcher.ui.components.TvActionButton
import com.openstation.launcher.ui.components.TvButtonTone
import com.openstation.launcher.ui.components.TvCardContainer
import com.openstation.launcher.ui.components.TvDialogOverlay
import com.openstation.launcher.ui.components.TvPill
import com.openstation.launcher.ui.theme.LocalOpenStationPalette
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import kotlin.concurrent.thread

/**
 * Interactive non-automatic Wi-Fi / Bluetooth (misc revision) repair popup for Android TV.
 * Drives a Compose TV dialog inside MainActivity and SetupWizardActivity while keeping
 * exact daemon state and /api/misc endpoints behavior.
 */
internal class MiscRepairDialogHelper(
    private val activity: Activity,
    private val handler: Handler
) {
    var visible by mutableStateOf(false)
        private set
    var stateJson by mutableStateOf<JSONObject?>(null)
        private set
    var selectedRev by mutableStateOf("")
    var flashing by mutableStateOf(false)
        private set
    var statusMessage by mutableStateOf("")
        private set
    var statusSuccess by mutableStateOf<Boolean?>(null)
        private set
    var confirmTarget by mutableStateOf<Pair<String, String>?>(null)

    private var dismissedInSession: Boolean = false

    fun handleDaemonState(mr: JSONObject?) {
        if (mr == null) return
        stateJson = mr
        val showPopup = mr.optBoolean("showPopup", false)
        val serverFlashing = mr.optBoolean("flashing", false)
        val serverDismissed = mr.optBoolean("dismissed", false)
        if (serverDismissed) dismissedInSession = true

        if (visible) return

        if (showPopup && !dismissedInSession && !flashing && !serverFlashing && !activity.isFinishing && !activity.isDestroyed) {
            selectedRev = ""
            visible = true
        }
    }

    fun showManual() {
        if (activity.isFinishing || activity.isDestroyed || visible) return
        thread(isDaemon = true) {
            var fetched: JSONObject? = null
            try {
                val conn = (URL("http://127.0.0.1:8080/api/misc/status").openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 1500
                    readTimeout = 2000
                }
                if (conn.responseCode in 200..299) {
                    val raw = conn.inputStream.bufferedReader().use { it.readText() }
                    fetched = JSONObject(raw)
                }
                conn.disconnect()
            } catch (_: Throwable) {}

            val mr = fetched ?: stateJson ?: JSONObject()
            handler.post {
                if (activity.isFinishing || activity.isDestroyed || visible) return@post
                stateJson = mr
                selectedRev = ""
                statusMessage = ""
                statusSuccess = null
                confirmTarget = null
                visible = true
            }
        }
    }

    fun dismissIfShowing() {
        visible = false
        confirmTarget = null
    }

    fun revLabel(rev: String): String = when (rev) {
        "0008_00052" -> "0008 / 00052 (SY6045S)"
        "0008_ti" -> "0008 (TI)"
        "00053" -> "00053 (Realtek / Unisoc)"
        else -> "не определена"
    }

    fun canChangeProfile(): Boolean {
        val mr = stateJson ?: return false
        return !flashing && !mr.optBoolean("flashing") && mr.optBoolean("miscReadable") &&
            mr.optString("miscKind") != "other"
    }

    fun requestConfirm(rev: String = selectedRev, saved: String = "") {
        if (rev.isEmpty() || !canChangeProfile()) return
        confirmTarget = rev to saved
    }

    fun flashProfile(rev: String, saved: String) {
        confirmTarget = null
        flashing = true
        statusSuccess = null
        statusMessage = "Прошивка misc (${revLabel(rev)}) и перезагрузка…"

        thread(isDaemon = true) {
            var ok = false
            var err = ""
            try {
                val payload = JSONObject()
                    .put("revision", rev)
                    .apply { if (saved.isNotEmpty()) put("dtId", saved) }
                    .put("confirm", true)
                    .toString()
                    .toByteArray(Charsets.UTF_8)
                val action = if (saved.isEmpty()) "flash" else "restore"
                val conn = (URL("http://127.0.0.1:8080/api/misc/$action").openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    doOutput = true
                    connectTimeout = 2000
                    readTimeout = 8000
                    setRequestProperty("Content-Type", "application/json")
                }
                conn.outputStream.use { it.write(payload) }
                val code = conn.responseCode
                val body = try {
                    (if (code in 200..299) conn.inputStream else conn.errorStream)?.bufferedReader()?.use { it.readText() } ?: ""
                } catch (_: Throwable) { "" }
                conn.disconnect()
                if (code == 200) {
                    ok = true
                } else {
                    err = try { JSONObject(body).optString("error", "HTTP $code") } catch (_: Throwable) { "HTTP $code" }
                }
            } catch (t: Throwable) {
                err = t.message ?: "Ошибка сети"
            }

            handler.post {
                if (ok) {
                    statusSuccess = true
                    statusMessage = "misc прошит (${revLabel(rev)}). Станция перезагружается…"
                } else {
                    flashing = false
                    selectedRev = ""
                    statusSuccess = false
                    statusMessage = "Ошибка прошивки: $err"
                }
            }
        }
    }

    fun dismissOnServer() {
        dismissedInSession = true
        dismissIfShowing()
        thread(isDaemon = true) {
            try {
                val conn = (URL("http://127.0.0.1:8080/api/misc/dismiss").openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    doOutput = true
                    connectTimeout = 900
                    readTimeout = 900
                    setRequestProperty("Content-Type", "application/json")
                }
                conn.outputStream.use { it.write("{}".toByteArray(Charsets.UTF_8)) }
                conn.responseCode
                conn.disconnect()
            } catch (_: Throwable) {}
        }
    }
}

@Composable
internal fun MiscRepairModal(helper: MiscRepairDialogHelper) {
    if (!helper.visible) return
    val mr = helper.stateJson ?: return
    val palette = LocalOpenStationPalette.current

    val confirm = helper.confirmTarget
    if (confirm != null) {
        val (rev, saved) = confirm
        val target = helper.revLabel(rev) + if (saved.isNotEmpty()) " · $saved" else ""
        val cancelFocus = remember { FocusRequester() }
        LaunchedEffect(confirm) { runCatching { cancelFocus.requestFocus() } }
        TvDialogOverlay(onDismiss = { helper.confirmTarget = null }, maxWidth = 580.dp) {
            Text("Применить профиль $target?", style = MaterialTheme.typography.headlineMedium)
            Spacer(Modifier.height(10.dp))
            Text(
                text = "Изменится профиль оборудования. Заводская ОС не устанавливается. Станция перезагрузится. При неверном выборе могут пропасть Wi-Fi, Bluetooth и звук.",
                style = MaterialTheme.typography.bodyLarge,
                color = palette.textSecondary
            )
            Spacer(Modifier.height(22.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                TvActionButton(
                    text = "Отмена",
                    tone = TvButtonTone.Secondary,
                    onClick = { helper.confirmTarget = null },
                    modifier = Modifier.focusRequester(cancelFocus)
                )
                Spacer(Modifier.size(12.dp))
                TvActionButton(
                    text = "Применить",
                    tone = TvButtonTone.Danger,
                    enabled = helper.canChangeProfile(),
                    onClick = { if (helper.canChangeProfile()) helper.flashProfile(rev, saved) }
                )
            }
        }
        return
    }

    val saved = mr.optString("restoreDtId")
    val active = saved == mr.optString("loadedDtId") && saved == mr.optString("currentDtId")
    val canRestore = helper.canChangeProfile() && saved.isNotEmpty() && !active
    val restoreLabel = when {
        saved.isEmpty() -> "Прежний профиль не подтверждён. Доступен ручной выбор."
        active -> "Сохранённый профиль уже активен"
        else -> "Вернуть заводской misc · $saved"
    }
    val wifiOk = mr.optBoolean("wifiOk", false)
    val btOk = mr.optBoolean("btOk", false)
    val dt = mr.optString("currentDtId", "?").ifBlank { "?" }
    val chip = when (mr.optString("chip", "unknown")) {
        "intel" -> "Intel 7265"
        "realtek" -> "Realtek 8822ES"
        "unisoc" -> "Unisoc UWE5621"
        else -> "не определён"
    }
    val rec = mr.optString("recommendedRevision", "")
    val diagText = "Wi-Fi: ${if (wifiOk) "OK" else "нет"} · BT: ${if (btOk) "OK" else "нет"} · DT: $dt · Чип: $chip" +
        if (rec.isNotEmpty()) " · Рекомендуется: ${helper.revLabel(rec)}" else ""

    val cardFocus = remember { FocusRequester() }
    val restoreFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        if (canRestore) runCatching { restoreFocus.requestFocus() }
        else runCatching { cardFocus.requestFocus() }
    }

    TvDialogOverlay(
        onDismiss = { if (!helper.flashing) helper.dismissOnServer() },
        maxWidth = 820.dp
    ) {
        Text("Профиль станции (MISC)", style = MaterialTheme.typography.headlineMedium)
        Spacer(Modifier.height(6.dp))
        Text(
            text = "Выберите прежний профиль, если точно знаете ревизию. По номеру 0008 нельзя определить тип усилителей.",
            style = MaterialTheme.typography.bodyMedium,
            color = palette.textSecondary
        )
        Spacer(Modifier.height(12.dp))

        Surface(
            shape = RoundedCornerShape(12.dp),
            colors = SurfaceDefaults.colors(containerColor = palette.warning.copy(alpha = 0.14f)),
            border = Border(BorderStroke(1.dp, palette.warning.copy(alpha = 0.45f)))
        ) {
            Text(
                text = diagText,
                style = MaterialTheme.typography.bodySmall,
                color = palette.warning,
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
            )
        }

        Spacer(Modifier.height(12.dp))
        TvActionButton(
            text = restoreLabel,
            tone = TvButtonTone.Secondary,
            enabled = canRestore,
            modifier = Modifier.focusRequester(restoreFocus),
            onClick = {
                val rev = mr.optString("restoreRevision")
                if (saved.isNotBlank() && rev.isNotBlank()) helper.requestConfirm(rev, saved)
            }
        )

        Spacer(Modifier.height(14.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            TvCardContainer(
                modifier = Modifier
                    .weight(1f)
                    .focusRequester(cardFocus),
                selected = helper.selectedRev == "0008_00052",
                onClick = { if (!helper.flashing) helper.selectedRev = "0008_00052" }
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Ревизия 0008 / 00052", style = MaterialTheme.typography.titleMedium)
                    if (rec == "0008_00052") {
                        TvPill(text = "Рекомендуется", selected = true, badgeColor = palette.success)
                    }
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "Intel Wi-Fi/BT · rev35f\nТолько SY6045S, не TI",
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.textSecondary
                )
            }

            TvCardContainer(
                modifier = Modifier.weight(1f),
                selected = helper.selectedRev == "00053",
                onClick = { if (!helper.flashing) helper.selectedRev = "00053" }
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Ревизия 00053", style = MaterialTheme.typography.titleMedium)
                    if (rec == "00053") {
                        TvPill(text = "Рекомендуется", selected = true, badgeColor = palette.success)
                    }
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "Realtek / Unisoc · rev376f\nПоздние ревизии платы",
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.textSecondary
                )
            }
        }

        Spacer(Modifier.height(14.dp))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.WarningAmber,
                contentDescription = null,
                tint = palette.danger,
                modifier = Modifier.size(18.dp)
            )
            Text(
                text = "Смена профиля перезагрузит станцию. Возможна потеря Wi-Fi, Bluetooth и звука. Подготовьте Ethernet.",
                style = MaterialTheme.typography.bodySmall,
                color = palette.danger
            )
        }

        if (helper.statusMessage.isNotBlank()) {
            Spacer(Modifier.height(10.dp))
            Text(
                text = helper.statusMessage,
                style = MaterialTheme.typography.bodyMedium,
                color = when (helper.statusSuccess) {
                    true -> palette.success
                    false -> palette.danger
                    null -> palette.warning
                }
            )
        }

        Spacer(Modifier.height(18.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End
        ) {
            TvActionButton(
                text = "Позже",
                tone = TvButtonTone.Ghost,
                enabled = !helper.flashing,
                onClick = { helper.dismissOnServer() }
            )
            Spacer(Modifier.size(12.dp))
            TvActionButton(
                text = "Прошить и перезагрузить",
                tone = TvButtonTone.Primary,
                enabled = helper.selectedRev.isNotEmpty() && helper.canChangeProfile(),
                onClick = { helper.requestConfirm() },
                leading = {
                    Icon(
                        imageVector = Icons.Rounded.Bolt,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                }
            )
        }
    }
}
