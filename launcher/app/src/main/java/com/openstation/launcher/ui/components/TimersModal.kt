package com.openstation.launcher.ui.components

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Alarm
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.SurfaceDefaults
import androidx.tv.material3.Switch
import androidx.tv.material3.SwitchDefaults
import androidx.tv.material3.Text
import com.openstation.launcher.ui.overlay.LiveOrbState
import com.openstation.launcher.ui.theme.LocalOpenStationPalette
import com.openstation.launcher.util.formatTimerDuration
import com.openstation.launcher.util.timerRemainingSec
import kotlinx.coroutines.delay
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

private val TIMER_DAY_NAMES = listOf("Пн", "Вт", "Ср", "Чт", "Пт", "Сб", "Вс")
private val ALARM_SOUNDS = listOf(
    "chime" to "Сигнал",
    "wave" to "Моя волна",
    "calm" to "Спокойная волна"
)

data class TimersModalState(
    val visible: Boolean = false,
    val timers: JSONArray = JSONArray(),
    val timersFetchedAtMs: Long = 0L,
    val alarms: JSONArray = JSONArray(),
    val ringingAlarm: JSONObject? = null
)

@Composable
fun TimersModal(
    state: TimersModalState,
    onPost: (path: String, body: String) -> Unit,
    onUpdateAlarmsLocal: (JSONArray) -> Unit,
    onClose: () -> Unit
) {
    if (!state.visible) return
    val palette = LocalOpenStationPalette.current
    val context = LocalContext.current

    var nowTick by remember { mutableLongStateOf(0L) }
    LaunchedEffect(state.visible) {
        while (state.visible) {
            nowTick = System.currentTimeMillis()
            delay(1000L)
        }
    }

    var isAlarmMode by remember { mutableStateOf(false) }
    var leftVal by remember { mutableIntStateOf(10) }
    var rightVal by remember { mutableIntStateOf(0) }
    val selectedDays = remember { mutableStateListOf(true, true, true, true, true, false, false) }
    var soundIdx by remember { mutableIntStateOf(0) }
    var confirmDeleteIndex by remember { mutableIntStateOf(-1) }

    val leftPickerFocus = remember { FocusRequester() }
    LaunchedEffect(state.visible) {
        if (state.visible) runCatching { leftPickerFocus.requestFocus() }
    }

    fun resetEditor(alarm: Boolean) {
        if (alarm) {
            leftVal = 7
            rightVal = 30
        } else {
            leftVal = 10
            rightVal = 0
        }
    }

    fun copyAlarms(skip: Int = -1): JSONArray {
        val out = JSONArray()
        for (i in 0 until state.alarms.length()) {
            if (i != skip) {
                out.put(JSONObject(state.alarms.optJSONObject(i)?.toString() ?: "{}"))
            }
        }
        return out
    }

    fun postAlarms(arr: JSONArray) {
        onUpdateAlarmsLocal(arr)
        onPost("/api/alarms", JSONObject().put("alarms", arr).toString())
    }

    val timerItems = remember(state.timers, state.timersFetchedAtMs) {
        (0 until state.timers.length()).mapNotNull { state.timers.optJSONObject(it) }
    }
    val alarmItems = remember(state.alarms) {
        (0 until state.alarms.length()).mapIndexedNotNull { idx, _ ->
            state.alarms.optJSONObject(idx)?.let { idx to it }
        }
    }

    TvDialogOverlay(
        onDismiss = {
            if (confirmDeleteIndex >= 0) confirmDeleteIndex = -1 else onClose()
        },
        maxWidth = 1040.dp
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(480.dp),
            horizontalArrangement = Arrangement.spacedBy(24.dp)
        ) {
            // Left column: Ringing banner + Timers + Alarms
            Column(
                modifier = Modifier
                    .weight(1.15f)
                    .fillMaxHeight()
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "Таймеры и будильники",
                        style = MaterialTheme.typography.headlineMedium,
                        color = palette.textPrimary
                    )
                    TvActionButton(
                        text = "Закрыть",
                        tone = TvButtonTone.Ghost,
                        onClick = onClose
                    )
                }

                Spacer(Modifier.height(14.dp))

                LazyColumn(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    contentPadding = PaddingValues(vertical = 2.dp)
                ) {
                    val ringing = state.ringingAlarm
                    if (ringing != null) {
                        item(key = "ringing") {
                            val isTimer = ringing.optBoolean("isTimer", false)
                            val title = ringing.optString("label")
                                .ifBlank { if (isTimer) "Таймер сработал!" else "Звонит будильник" }
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                colors = SurfaceDefaults.colors(containerColor = palette.danger.copy(alpha = 0.22f)),
                                border = Border(BorderStroke(1.5.dp, palette.danger))
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(14.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Icon(
                                        imageVector = if (isTimer) Icons.Rounded.Timer else Icons.Rounded.Alarm,
                                        contentDescription = null,
                                        tint = palette.textPrimary,
                                        modifier = Modifier.size(22.dp)
                                    )
                                    Text(
                                        text = title,
                                        style = MaterialTheme.typography.titleMedium,
                                        modifier = Modifier.weight(1f)
                                    )
                                    TvActionButton(
                                        text = "Стоп",
                                        tone = TvButtonTone.Primary,
                                        onClick = { onPost("/api/alarms/stop", "{}") }
                                    )
                                    TvActionButton(
                                        text = "+5 мин",
                                        tone = TvButtonTone.Secondary,
                                        onClick = {
                                            onPost(
                                                "/api/alarms/snooze",
                                                JSONObject().put("minutes", 5).toString()
                                            )
                                        }
                                    )
                                }
                            }
                        }
                    }

                    itemsIndexed(timerItems, key = { idx, t -> "t_${t.optInt("id", idx)}" }) { _, t ->
                        @Suppress("UNUSED_VARIABLE")
                        val tTick = nowTick
                        val rem = timerRemainingSec(t, state.timersFetchedAtMs).coerceAtLeast(0)
                        val total = t.optInt("totalSec", 1).coerceAtLeast(1)
                        val name = t.optString("label").ifBlank { "Таймер" }
                        val id = t.optInt("id")
                        TvCardContainer(cornerRadius = 16.dp, contentPadding = PaddingValues(14.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = formatTimerDuration(rem),
                                        style = MaterialTheme.typography.headlineMedium,
                                        color = palette.textPrimary
                                    )
                                    Text(
                                        text = "$name · из ${formatTimerDuration(total)}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = palette.textSecondary
                                    )
                                }
                                TvActionButton(
                                    text = "Отмена",
                                    tone = TvButtonTone.Secondary,
                                    onClick = {
                                        onPost("/api/timers/cancel", JSONObject().put("id", id).toString())
                                    }
                                )
                            }
                            Spacer(Modifier.height(10.dp))
                            TvProgressTrack(
                                progress = (rem.toFloat() / total.toFloat()).coerceIn(0f, 1f),
                                height = 6.dp
                            )
                        }
                    }

                    itemsIndexed(alarmItems, key = { _, pair -> "a_${pair.first}_${pair.second.optString("time")}" }) { _, (idx, a) ->
                        val on = a.optBoolean("enabled", true)
                        val sub = formatAlarmSubtitle(a)
                        TvCardContainer(
                            cornerRadius = 16.dp,
                            selected = on,
                            contentPadding = PaddingValues(14.dp),
                            onClick = {
                                val arr = copyAlarms()
                                arr.optJSONObject(idx)?.put("enabled", !on)
                                postAlarms(arr)
                            },
                            onLongClick = {
                                confirmDeleteIndex = idx
                            }
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = a.optString("time"),
                                        style = MaterialTheme.typography.headlineMedium,
                                        color = if (on) palette.textPrimary else palette.textMuted
                                    )
                                    Text(
                                        text = sub,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = if (on) palette.textSecondary else palette.textMuted
                                    )
                                }
                                Switch(
                                    checked = on,
                                    onCheckedChange = null,
                                    colors = SwitchDefaults.colors(
                                        checkedThumbColor = palette.background,
                                        checkedTrackColor = palette.accent,
                                        uncheckedThumbColor = palette.textSecondary,
                                        uncheckedTrackColor = palette.surface3
                                    )
                                )
                            }
                        }
                    }

                    if (ringing == null && timerItems.isEmpty() && alarmItems.isEmpty()) {
                        item {
                            TvCardContainer(cornerRadius = 16.dp) {
                                Text(
                                    text = "Нет активных таймеров и будильников.\nСоздайте справа или скажите «${LiveOrbState.effectiveName()}, поставь таймер на 5 минут».",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = palette.textSecondary
                                )
                            }
                        }
                    }
                }

                Spacer(Modifier.height(8.dp))
                Text(
                    text = "OK — вкл/выкл будильник · удержание OK — удалить · Назад — закрыть",
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.textMuted
                )
            }

            // Right column: Creator / Editor
            Surface(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(),
                shape = RoundedCornerShape(18.dp),
                colors = SurfaceDefaults.colors(containerColor = palette.surface2),
                border = Border(BorderStroke(1.dp, palette.border))
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(18.dp),
                    verticalArrangement = Arrangement.SpaceBetween
                ) {
                    Column {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            TvPill(
                                text = "Таймер",
                                selected = !isAlarmMode,
                                onClick = {
                                    isAlarmMode = false
                                    resetEditor(false)
                                },
                                modifier = Modifier.weight(1f)
                            )
                            TvPill(
                                text = "Будильник",
                                selected = isAlarmMode,
                                onClick = {
                                    isAlarmMode = true
                                    resetEditor(true)
                                },
                                modifier = Modifier.weight(1f)
                            )
                        }

                        Spacer(Modifier.height(18.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            TimeUnitPicker(
                                value = leftVal,
                                min = 0,
                                max = if (isAlarmMode) 23 else 99,
                                onValueChange = { leftVal = it },
                                modifier = Modifier.focusRequester(leftPickerFocus)
                            )
                            Text(
                                text = ":",
                                style = MaterialTheme.typography.displayMedium,
                                color = palette.textSecondary,
                                modifier = Modifier.padding(horizontal = 12.dp)
                            )
                            TimeUnitPicker(
                                value = rightVal,
                                min = 0,
                                max = 59,
                                onValueChange = { rightVal = it }
                            )
                            if (!isAlarmMode) {
                                Spacer(Modifier.width(12.dp))
                                Text(
                                    text = "мин",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = palette.textSecondary
                                )
                            }
                        }

                        if (isAlarmMode) {
                            Spacer(Modifier.height(16.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                TIMER_DAY_NAMES.forEachIndexed { idx, day ->
                                    TvPill(
                                        text = day,
                                        selected = selectedDays[idx],
                                        onClick = { selectedDays[idx] = !selectedDays[idx] },
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            }
                            Spacer(Modifier.height(12.dp))
                            TvSettingActionRow(
                                title = "Мелодия",
                                trailingText = "${ALARM_SOUNDS[soundIdx].second} ›",
                                onClick = { soundIdx = (soundIdx + 1) % ALARM_SOUNDS.size }
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End
                    ) {
                        TvActionButton(
                            text = "Сброс",
                            tone = TvButtonTone.Ghost,
                            onClick = { resetEditor(isAlarmMode) }
                        )
                        Spacer(Modifier.width(10.dp))
                        TvActionButton(
                            text = if (isAlarmMode) "Сохранить будильник" else "Запустить таймер",
                            tone = TvButtonTone.Primary,
                            onClick = {
                                if (isAlarmMode) {
                                    val timeStr = String.format(Locale.US, "%02d:%02d", leftVal, rightVal)
                                    val o = JSONObject()
                                        .put("time", timeStr)
                                        .put("days", JSONArray().apply { selectedDays.forEach { put(it) } })
                                        .put("label", "")
                                        .put("enabled", true)
                                        .put("sound", ALARM_SOUNDS[soundIdx].first)
                                    postAlarms(copyAlarms().put(o))
                                    Toast.makeText(context, "Будильник на $timeStr сохранён", Toast.LENGTH_SHORT).show()
                                } else {
                                    val sec = leftVal * 60 + rightVal
                                    if (sec < 1) {
                                        Toast.makeText(context, "Укажите время таймера", Toast.LENGTH_SHORT).show()
                                    } else {
                                        onPost("/api/timers", JSONObject().put("seconds", sec).put("label", "").toString())
                                        Toast.makeText(
                                            context,
                                            "Таймер на ${formatTimerDuration(sec)} запущен",
                                            Toast.LENGTH_SHORT
                                        ).show()
                                    }
                                }
                            }
                        )
                    }
                }
            }
        }
    }

    if (confirmDeleteIndex >= 0) {
        val targetAlarm = state.alarms.optJSONObject(confirmDeleteIndex)
        if (targetAlarm != null) {
            val idxToDelete = confirmDeleteIndex
            TvDialogOverlay(onDismiss = { confirmDeleteIndex = -1 }, maxWidth = 460.dp) {
                Text(
                    text = "Удалить будильник ${targetAlarm.optString("time")}?",
                    style = MaterialTheme.typography.headlineMedium
                )
                Spacer(Modifier.height(18.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    TvActionButton(
                        text = "Отмена",
                        tone = TvButtonTone.Secondary,
                        onClick = { confirmDeleteIndex = -1 }
                    )
                    Spacer(Modifier.width(12.dp))
                    TvActionButton(
                        text = "Удалить",
                        tone = TvButtonTone.Danger,
                        onClick = {
                            postAlarms(copyAlarms(skip = idxToDelete))
                            confirmDeleteIndex = -1
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun TimeUnitPicker(
    value: Int,
    min: Int,
    max: Int,
    onValueChange: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalOpenStationPalette.current
    var editing by remember { mutableStateOf(false) }

    fun step(delta: Int) {
        val span = max - min + 1
        onValueChange(((value - min + delta) % span + span) % span + min)
    }

    Surface(
        onClick = { editing = !editing },
        modifier = modifier
            .width(116.dp)
            .onPreviewKeyEvent { ev ->
                if (ev.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                when (ev.key) {
                    Key.DirectionUp -> if (editing) {
                        step(1); true
                    } else false
                    Key.DirectionDown -> if (editing) {
                        step(-1); true
                    } else false
                    Key.Back, Key.Escape -> if (editing) {
                        editing = false; true
                    } else false
                    Key.DirectionLeft, Key.DirectionRight -> {
                        if (editing) editing = false
                        false
                    }
                    else -> false
                }
            },
        shape = ClickableSurfaceDefaults.shape(shape = RoundedCornerShape(16.dp)),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.04f),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = if (editing) palette.accent.copy(alpha = 0.2f) else palette.surface1,
            contentColor = palette.textPrimary,
            focusedContainerColor = if (editing) palette.accent.copy(alpha = 0.26f) else palette.surface3
        ),
        border = ClickableSurfaceDefaults.border(
            border = Border(BorderStroke(1.5.dp, if (editing) palette.accent else palette.border)),
            focusedBorder = Border(BorderStroke(2.dp, if (editing) palette.accent else palette.focusBorder))
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Icon(
                imageVector = Icons.Rounded.KeyboardArrowUp,
                contentDescription = null,
                tint = if (editing) palette.accent else palette.textMuted,
                modifier = Modifier.size(20.dp)
            )
            Text(
                text = String.format(Locale.US, "%02d", value),
                style = MaterialTheme.typography.displayLarge.copy(
                    fontSize = 46.sp,
                    lineHeight = 52.sp,
                    fontWeight = FontWeight.Bold
                ),
                textAlign = TextAlign.Center
            )
            Icon(
                imageVector = Icons.Rounded.KeyboardArrowDown,
                contentDescription = null,
                tint = if (editing) palette.accent else palette.textMuted,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

private fun formatAlarmSubtitle(a: JSONObject): String {
    val d = a.optJSONArray("days")
    val on = BooleanArray(7) { d?.optBoolean(it, false) ?: false }
    val daysTxt = when {
        on.all { it } -> "ежедневно"
        on.none { it } -> "однократно"
        on.take(5).all { it } && !on[5] && !on[6] -> "пн–пт"
        !on.take(5).any { it } && on[5] && on[6] -> "сб, вс"
        else -> TIMER_DAY_NAMES.filterIndexed { i, _ -> on[i] }.joinToString(", ") { it.lowercase() }
    }
    val sound = ALARM_SOUNDS.firstOrNull { it.first == a.optString("sound") }?.second ?: "Сигнал"
    val name = a.optString("label").ifBlank { "Будильник" }
    return "$name · $daysTxt · $sound"
}
