package com.openstation.launcher.ui.overlay

import android.content.Context
import android.graphics.PixelFormat
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.Log
import android.util.TypedValue
import android.view.Gravity
import android.view.WindowManager
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeDown
import androidx.compose.material.icons.automirrored.rounded.VolumeMute
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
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
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.SurfaceDefaults
import androidx.tv.material3.Text
import com.openstation.launcher.ui.components.OverlayLifecycleOwner
import com.openstation.launcher.ui.components.TvProgressTrack
import com.openstation.launcher.ui.theme.LiquidGlassKit
import com.openstation.launcher.ui.theme.OpenStationTvTheme

/**
 * Floating system-wide Compose TV volume OSD & status notification rendered via
 * TYPE_APPLICATION_OVERLAY so it appears cleanly on top of all third-party apps
 * (YouTube, Kinopoisk, players) and the launcher itself.
 */
class VolumeOverlayManager(private val context: Context) {

    companion object {
        private const val TAG = "VolumeOverlayMgr"
        private const val AUTO_HIDE_VOL_MS = 1950L
    }

    private val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val mainHandler = Handler(Looper.getMainLooper())
    private val lifecycleOwner = OverlayLifecycleOwner()

    private var composeView: ComposeView? = null
    private var attached = false

    private var visibleState by mutableStateOf(false)
    private var isToastMode by mutableStateOf(false)
    private var volumePercent by mutableIntStateOf(0)
    private var isMuted by mutableStateOf(false)
    private var titleText by mutableStateOf("ГРОМКОСТЬ СТАНЦИИ")
    private var subtitleText by mutableStateOf("")
    private var accentColorState by mutableStateOf(Color(0xFF60A5FA))

    private val hideRunnable = Runnable {
        hideOverlay(immediate = false)
    }

    private val removeWindowRunnable = Runnable {
        if (!visibleState) removeWindowNow()
    }

    fun start() {
        // Overlay attaches lazily on first volume/status event
    }

    fun stop() {
        mainHandler.post {
            mainHandler.removeCallbacks(hideRunnable)
            mainHandler.removeCallbacks(removeWindowRunnable)
            removeWindowNow()
            lifecycleOwner.onDestroy()
            composeView = null
        }
    }

    fun showVolume(percent: Int, muted: Boolean) {
        val clamped = percent.coerceIn(0, 100)
        mainHandler.post {
            isToastMode = false
            isMuted = muted || clamped <= 0
            volumePercent = if (isMuted) 0 else clamped
            titleText = if (isMuted) "ЗВУК ВЫКЛЮЧЕН" else "ГРОМКОСТЬ СТАНЦИИ"
            subtitleText = ""
            accentColorState = if (isMuted) Color(0xFFF87171) else Color(0xFF60A5FA)

            showWindowIfNeeded()
            mainHandler.removeCallbacks(hideRunnable)
            mainHandler.postDelayed(hideRunnable, AUTO_HIDE_VOL_MS)
        }
    }

    fun showToastPill(title: String, subtitle: String, accentHex: String = "#38BDF8", durationMs: Long = 2800L) {
        mainHandler.post {
            val parsed = runCatching { Color(android.graphics.Color.parseColor(accentHex)) }
                .getOrElse { Color(0xFF38BDF8) }
            isToastMode = true
            titleText = title.uppercase()
            subtitleText = subtitle
            accentColorState = parsed

            showWindowIfNeeded()
            mainHandler.removeCallbacks(hideRunnable)
            mainHandler.postDelayed(hideRunnable, durationMs.coerceIn(1000L, 7000L))
        }
    }

    private fun dp(v: Int): Int = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP,
        v.toFloat(),
        context.resources.displayMetrics
    ).toInt()

    private fun ensureComposeView(): ComposeView {
        composeView?.let { return it }
        val view = ComposeView(context).apply {
            lifecycleOwner.attachToView(this)
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnLifecycleDestroyed(lifecycleOwner))
            setContent {
                OpenStationTvTheme(themeId = LiquidGlassKit.loadSavedThemeId(context)) {
                    VolumeOsdBar(
                        visible = visibleState,
                        isToastMode = isToastMode,
                        volumePercent = volumePercent,
                        muted = isMuted,
                        title = titleText,
                        subtitle = subtitleText,
                        accent = accentColorState
                    )
                }
            }
        }
        composeView = view
        return view
    }

    private fun showWindowIfNeeded() {
        mainHandler.removeCallbacks(removeWindowRunnable)
        val view = ensureComposeView()
        if (!attached) {
            if (!canDrawOverlaysSafe()) {
                Log.w(TAG, "SYSTEM_ALERT_WINDOW not granted; volume OSD skipped")
                return
            }
            val lp = WindowManager.LayoutParams(
                dp(460),
                dp(116),
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                    WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            }
            try {
                wm.addView(view, lp)
                attached = true
                lifecycleOwner.onStart()
                visibleState = true
            } catch (t: Throwable) {
                Log.w(TAG, "Failed to attach volume overlay: ${t.message}")
                attached = false
            }
        } else {
            visibleState = true
        }
    }

    private fun hideOverlay(immediate: Boolean) {
        if (!attached) return
        mainHandler.removeCallbacks(removeWindowRunnable)
        if (immediate) {
            visibleState = false
            removeWindowNow()
            return
        }
        visibleState = false
        mainHandler.postDelayed(removeWindowRunnable, 280L)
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
}

@Composable
private fun VolumeOsdBar(
    visible: Boolean,
    isToastMode: Boolean,
    volumePercent: Int,
    muted: Boolean,
    title: String,
    subtitle: String,
    accent: Color
) {
    val animProgress by animateFloatAsState(
        targetValue = if (muted) 0f else (volumePercent / 100f).coerceIn(0f, 1f),
        animationSpec = tween(durationMillis = 150),
        label = "volProgress"
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(top = 20.dp, start = 16.dp, end = 16.dp),
        contentAlignment = Alignment.TopCenter
    ) {
        AnimatedVisibility(
            visible = visible,
            enter = fadeIn(tween(180)) + slideInVertically(tween(200)) { -it / 2 },
            exit = fadeOut(tween(220)) + slideOutVertically(tween(220)) { -it / 2 }
        ) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = SurfaceDefaults.colors(containerColor = Color(0xFF141923)),
                border = Border(BorderStroke(1.5.dp, accent.copy(alpha = 0.65f))),
                tonalElevation = 10.dp
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clip(CircleShape)
                            .background(accent.copy(alpha = 0.16f)),
                        contentAlignment = Alignment.Center
                    ) {
                        val iconVec = when {
                            isToastMode -> Icons.Rounded.Notifications
                            muted -> Icons.AutoMirrored.Rounded.VolumeOff
                            volumePercent < 25 -> Icons.AutoMirrored.Rounded.VolumeMute
                            volumePercent < 65 -> Icons.AutoMirrored.Rounded.VolumeDown
                            else -> Icons.AutoMirrored.Rounded.VolumeUp
                        }
                        Icon(
                            imageVector = iconVec,
                            contentDescription = null,
                            tint = accent,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Spacer(Modifier.width(14.dp))
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.Center
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = title,
                                style = MaterialTheme.typography.labelMedium,
                                color = if (isToastMode) accent else Color(0xFF94A3B8),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            if (!isToastMode) {
                                Spacer(Modifier.width(10.dp))
                                Text(
                                    text = if (muted) "MUTE" else "$volumePercent%",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = if (muted) Color(0xFFF87171) else Color(0xFFF8FAFC)
                                )
                            }
                        }
                        if (isToastMode) {
                            if (subtitle.isNotBlank()) {
                                Spacer(Modifier.height(3.dp))
                                Text(
                                    text = subtitle,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = Color(0xFFF8FAFC),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        } else {
                            Spacer(Modifier.height(8.dp))
                            TvProgressTrack(
                                progress = animProgress,
                                height = 7.dp,
                                fillColor = accent,
                                trackColor = Color(0xFF263042)
                            )
                        }
                    }
                }
            }
        }
    }
}
