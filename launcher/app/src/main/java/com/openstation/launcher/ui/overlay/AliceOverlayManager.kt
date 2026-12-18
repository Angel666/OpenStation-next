package com.openstation.launcher.ui.overlay

import android.content.Context
import android.graphics.PixelFormat
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import android.util.TypedValue
import android.view.Gravity
import android.view.WindowManager
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Border
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.SurfaceDefaults
import androidx.tv.material3.Text
import com.openstation.launcher.ui.components.AliceOrbCanvas
import com.openstation.launcher.ui.components.OverlayLifecycleOwner
import com.openstation.launcher.ui.theme.LiquidGlassKit
import com.openstation.launcher.ui.theme.OpenStationTvTheme
import java.net.HttpURLConnection
import java.net.URL
import kotlin.concurrent.thread
import kotlin.math.max

/**
 * Floating TYPE_APPLICATION_OVERLAY bottom bar displaying the live animated Alice sphere
 * and live/recent assistant response text on top of any foreground Android app.
 * Automatically stays hidden while MainActivity is foreground (since MainActivity renders
 * the unified morphing orb & dock bar natively).
 */
class AliceOverlayManager(private val context: Context) {

    companion object {
        private const val TAG = "AliceOverlayMgr"
    }

    private val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val mainHandler = Handler(Looper.getMainLooper())
    private val lifecycleOwner = OverlayLifecycleOwner()

    private var composeView: ComposeView? = null
    @Volatile
    private var launcherForeground = false
    private var attached = false
    private var lastLingerReplyKey = ""
    private var dismissScheduled = false

    private var visibleState by mutableStateOf(false)
    private var assistantState by mutableStateOf("idle")
    private var userTextState by mutableStateOf("")
    private var displayTextState by mutableStateOf("")
    private var assistantNameState by mutableStateOf("Алиса")

    private val dismissRunnable = Runnable {
        dismissScheduled = false
        hideOverlay(immediate = false)
    }

    private val hideWindowRunnable = Runnable {
        if (!visibleState) {
            removeWindowNow()
        }
    }

    private val stateListener = LiveOrbState.StateListener {
        evaluateVisibility()
    }

    fun start() {
        mainHandler.post {
            LiveOrbState.addListener(stateListener)
            evaluateVisibility()
        }
    }

    fun stop() {
        mainHandler.post {
            LiveOrbState.removeListener(stateListener)
            mainHandler.removeCallbacks(dismissRunnable)
            mainHandler.removeCallbacks(hideWindowRunnable)
            dismissScheduled = false
            removeWindowNow()
            lifecycleOwner.onDestroy()
            composeView = null
        }
    }

    fun setLauncherForeground(fg: Boolean) {
        launcherForeground = fg
        mainHandler.post {
            if (fg) {
                mainHandler.removeCallbacks(dismissRunnable)
                dismissScheduled = false
                hideOverlay(immediate = true)
            } else {
                evaluateVisibility()
            }
        }
    }

    fun evaluateVisibility() {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            mainHandler.post { evaluateVisibility() }
            return
        }

        if (launcherForeground) {
            if (attached) hideOverlay(immediate = true)
            return
        }

        val st = LiveOrbState.assistantState
        val isActive = (st == "connecting" || st == "listening" || st == "thinking" ||
            st == "speaking" || st == "error")
        val now = SystemClock.elapsedRealtime()
        val display = LiveOrbState.bestDisplayText()
        val recentTurn = (now - max(LiveOrbState.lastActiveAtMs, LiveOrbState.lastReplyAtMs)) < 2600L &&
            display.isNotBlank()

        if (isActive) {
            mainHandler.removeCallbacks(dismissRunnable)
            dismissScheduled = false
            lastLingerReplyKey = ""
            showOrUpdateOverlay()
        } else if (attached || recentTurn) {
            showOrUpdateOverlay()
            val key = "$display|${LiveOrbState.lastReplyAtMs}"
            if (!dismissScheduled || key != lastLingerReplyKey) {
                lastLingerReplyKey = key
                mainHandler.removeCallbacks(dismissRunnable)
                dismissScheduled = true
                val lingerMs = if (display.isNotBlank()) 3400L else 850L
                mainHandler.postDelayed(dismissRunnable, lingerMs)
            }
        }
    }

    private fun dp(v: Int): Int =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), context.resources.displayMetrics).toInt()

    private fun ensureComposeView(): ComposeView {
        composeView?.let { return it }
        val view = ComposeView(context).apply {
            lifecycleOwner.attachToView(this)
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnLifecycleDestroyed(lifecycleOwner))
            setContent {
                OpenStationTvTheme(themeId = LiquidGlassKit.loadSavedThemeId(context)) {
                    AliceBottomOverlayBar(
                        visible = visibleState,
                        state = assistantState,
                        assistantName = assistantNameState,
                        userText = userTextState,
                        displayText = displayTextState,
                        onClick = {
                            if (LiveOrbState.assistantState != "idle") {
                                postQuickCommand("http://127.0.0.1:8080/api/assistant/stop")
                            } else {
                                mainHandler.removeCallbacks(dismissRunnable)
                                dismissScheduled = false
                                hideOverlay(immediate = false)
                            }
                        }
                    )
                }
            }
        }
        composeView = view
        return view
    }

    private fun syncSnapshot() {
        assistantState = LiveOrbState.assistantState
        userTextState = LiveOrbState.liveUserText.trim()
        displayTextState = LiveOrbState.bestDisplayText()
        assistantNameState = LiveOrbState.effectiveName()
    }

    private fun showOrUpdateOverlay() {
        mainHandler.removeCallbacks(hideWindowRunnable)
        syncSnapshot()
        val view = ensureComposeView()

        if (!attached) {
            if (!canDrawOverlaysSafe()) {
                Log.w(TAG, "SYSTEM_ALERT_WINDOW not granted yet; cannot show system overlay")
                return
            }
            val lp = WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                dp(116),
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                    WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            }
            try {
                wm.addView(view, lp)
                attached = true
                lifecycleOwner.onStart()
                visibleState = true
            } catch (t: Throwable) {
                Log.w(TAG, "Failed to attach system overlay: ${t.message}")
                attached = false
            }
        } else {
            visibleState = true
        }
    }

    private fun hideOverlay(immediate: Boolean) {
        if (!attached) return
        mainHandler.removeCallbacks(hideWindowRunnable)
        if (immediate) {
            visibleState = false
            removeWindowNow()
            return
        }
        visibleState = false
        mainHandler.postDelayed(hideWindowRunnable, 340L)
    }

    private fun removeWindowNow() {
        val view = composeView
        if (attached && view != null) {
            try {
                wm.removeViewImmediate(view)
            } catch (_: Throwable) {
                try {
                    wm.removeView(view)
                } catch (_: Throwable) {}
            }
        }
        lifecycleOwner.onStop()
        attached = false
    }

    private fun canDrawOverlaysSafe(): Boolean =
        try {
            Settings.canDrawOverlays(context)
        } catch (_: Throwable) {
            false
        }

    private fun postQuickCommand(urlStr: String) {
        thread(isDaemon = true) {
            try {
                val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    doOutput = true
                    connectTimeout = 600
                    readTimeout = 600
                    setRequestProperty("Content-Type", "application/json")
                }
                conn.outputStream.use { it.write("{}".toByteArray()) }
                conn.responseCode
                conn.disconnect()
            } catch (_: Throwable) {}
        }
    }
}

@Composable
private fun AliceBottomOverlayBar(
    visible: Boolean,
    state: String,
    assistantName: String,
    userText: String,
    displayText: String,
    onClick: () -> Unit
) {
    val nameUpper = assistantName.uppercase()
    val accent = when (state) {
        "connecting" -> Color(0xFF38BDF8)
        "listening" -> Color(0xFF2DD4BF)
        "thinking" -> Color(0xFFA78BFA)
        "speaking" -> Color(0xFF60A5FA)
        "error" -> Color(0xFFF87171)
        else -> Color(0xFF60A5FA)
    }
    val stateLabel = when (state) {
        "connecting" -> "$nameUpper · ПОДКЛЮЧЕНИЕ"
        "listening" -> "$nameUpper · СЛУШАЮ"
        "thinking" -> "$nameUpper · ДУМАЮ"
        "speaking" -> "$nameUpper · ОТВЕЧАЮ"
        "error" -> "$nameUpper · ОШИБКА"
        else -> nameUpper
    }
    val fallbackReply = when (state) {
        "connecting" -> "Подключаю голосовой поток…"
        "listening" -> if (userText.isNotEmpty()) "«$userText»" else "Говорите, я внимательно слушаю…"
        "thinking" -> if (userText.isNotEmpty()) "Обрабатываю: «$userText»" else "Формирую ответ…"
        "speaking" -> "Отвечаю голосом…"
        "error" -> "Не удалось выполнить запрос"
        else -> ""
    }
    val bodyText = displayText.ifEmpty { fallbackReply }
    val showUserHint = userText.isNotEmpty() && displayText != "«$userText»"

    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 24.dp, vertical = 14.dp),
        contentAlignment = Alignment.BottomCenter
    ) {
        AnimatedVisibility(
            visible = visible,
            enter = fadeIn(tween(240)) + slideInVertically(tween(260)) { it / 2 },
            exit = fadeOut(tween(260)) + slideOutVertically(tween(260)) { it / 2 }
        ) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onClick
                    ),
                shape = RoundedCornerShape(18.dp),
                colors = SurfaceDefaults.colors(containerColor = Color(0xFF141923)),
                border = Border(BorderStroke(1.5.dp, accent.copy(alpha = 0.65f))),
                tonalElevation = 8.dp
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    AliceOrbCanvas(
                        modifier = Modifier.size(54.dp),
                        animate = visible
                    )
                    Spacer(Modifier.width(14.dp))
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.Center
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(accent)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = stateLabel,
                                style = MaterialTheme.typography.labelMedium,
                                color = accent,
                                maxLines = 1
                            )
                            if (showUserHint) {
                                Spacer(Modifier.width(12.dp))
                                Text(
                                    text = "Вы: «$userText»",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Color(0xFF94A3B8),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                        if (bodyText.isNotEmpty()) {
                            Spacer(Modifier.height(3.dp))
                            Text(
                                text = bodyText,
                                style = MaterialTheme.typography.titleMedium,
                                color = Color(0xFFF8FAFC),
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
    }
}
