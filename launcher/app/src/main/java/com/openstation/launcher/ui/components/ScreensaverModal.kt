package com.openstation.launcher.ui.components

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.tv.material3.Border
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.SurfaceDefaults
import androidx.tv.material3.Text
import com.openstation.launcher.R
import com.openstation.launcher.music.YmPlayerSnapshot
import com.openstation.launcher.station.ScreensaverScenes
import com.openstation.launcher.ui.overlay.LiveOrbState
import com.openstation.launcher.ui.theme.LiquidGlassKit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

private const val PREFS_UI = "openstation_ui"
private const val AUTO_CYCLE_MS = 65_000L

@Composable
fun ScreensaverModal(
    visible: Boolean,
    musicSnapshot: YmPlayerSnapshot,
    musicCoverBitmap: Bitmap?,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val focusRequester = remember { FocusRequester() }

    val prefScene = remember(visible) {
        val raw = context.getSharedPreferences(PREFS_UI, Context.MODE_PRIVATE)
            .getString(ScreensaverScenes.PREF_KEY_SCENE, ScreensaverScenes.SCENE_AUTO)
        ScreensaverScenes.normalizePreference(raw)
    }

    var currentScene by remember(visible) {
        mutableStateOf(
            if (prefScene == ScreensaverScenes.SCENE_AUTO) ScreensaverScenes.SCENES.first()
            else ScreensaverScenes.findScene(prefScene)
        )
    }
    var showChrome by remember { mutableStateOf(true) }
    var chromeBumpNonce by remember { mutableIntStateOf(0) }
    var burnInStep by remember { mutableIntStateOf(0) }
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var lastWeatherFetchMs by remember { mutableLongStateOf(0L) }
    var animSec by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(visible) {
        if (!visible) return@LaunchedEffect
        runCatching { focusRequester.requestFocus() }
        showChrome = true
        chromeBumpNonce++
    }

    LaunchedEffect(visible, chromeBumpNonce) {
        if (!visible) return@LaunchedEffect
        showChrome = true
        delay(6500L)
        showChrome = false
    }

    // 1-second clock & periodic weather refresh
    LaunchedEffect(visible) {
        if (!visible) return@LaunchedEffect
        while (true) {
            nowMs = System.currentTimeMillis()
            val tNow = System.currentTimeMillis()
            val pollEveryMs = if (LiveOrbState.weatherValid) 15 * 60_000L else 60_000L
            if (tNow - lastWeatherFetchMs > pollEveryMs) {
                lastWeatherFetchMs = tNow
                withContext(Dispatchers.IO) {
                    runCatching {
                        val conn = (URL("http://127.0.0.1:8080/api/weather/current").openConnection() as HttpURLConnection).apply {
                            connectTimeout = 1500
                            readTimeout = 4000
                        }
                        try {
                            if (conn.responseCode == 200) {
                                val j = JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
                                if (j.optBoolean("ok", false)) {
                                    val temp = if (j.has("tempNum")) j.optInt("tempNum", 0) else j.optInt("temp", 0)
                                    val cond = j.optString("conditionCode", "").ifBlank { j.optString("condition", "clear") }
                                    val text = j.optString("conditionText", "").ifBlank { j.optString("condition", "") }
                                    LiveOrbState.updateWeather(
                                        valid = true,
                                        temp = temp,
                                        cond = cond,
                                        text = text,
                                        city = j.optString("city", ""),
                                        updatedEpoch = j.optLong("updatedEpoch", 0L)
                                    )
                                }
                            }
                        } finally {
                            conn.disconnect()
                        }
                    }
                }
            }
            delay(1000L)
        }
    }

    // Burn-in drift every 45s
    LaunchedEffect(visible) {
        if (!visible) return@LaunchedEffect
        while (true) {
            delay(45_000L)
            burnInStep++
        }
    }

    // Auto-cycle scenes when preference is auto
    LaunchedEffect(visible, prefScene) {
        if (!visible || prefScene != ScreensaverScenes.SCENE_AUTO) return@LaunchedEffect
        while (true) {
            delay(AUTO_CYCLE_MS)
            currentScene = ScreensaverScenes.stepVisualScene(currentScene.id, 1)
            chromeBumpNonce++
        }
    }

    // Ken Burns slow smooth motion
    LaunchedEffect(visible) {
        if (!visible) return@LaunchedEffect
        val startNs = System.nanoTime()
        while (true) {
            withFrameNanos { ns ->
                animSec = (ns - startNs) / 1_000_000_000f
            }
        }
    }

    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(420)),
        exit = fadeOut(tween(260))
    ) {
        val sceneAccent = runCatching {
            Color(android.graphics.Color.parseColor(currentScene.accentHex))
        }.getOrElse { Color(0xFF38BDF8) }

        val hmFmt = remember { SimpleDateFormat("HH:mm", Locale.getDefault()) }
        val secFmt = remember { SimpleDateFormat("ss", Locale.getDefault()) }
        val dateFmt = remember { SimpleDateFormat("EEEE, d MMMM", Locale("ru")) }
        val dateObj = remember(nowMs) { Date(nowMs) }
        val hmText = hmFmt.format(dateObj)
        val secText = secFmt.format(dateObj)
        val dateText = dateFmt.format(dateObj).replaceFirstChar { it.uppercase() }

        val driftX = (sin(burnInStep * 0.9f) * 14f).roundToInt()
        val driftY = (cos(burnInStep * 0.7f) * 10f).roundToInt()

        val weatherText = ScreensaverScenes.formatWeatherPill(
            valid = LiveOrbState.weatherValid,
            tempC = LiveOrbState.weatherTemp,
            condition = LiveOrbState.weatherCondition,
            conditionText = LiveOrbState.weatherConditionText,
            city = LiveOrbState.weatherCity
        )

        val assistantState = LiveOrbState.assistantState
        val assistantActive = assistantState != "idle"

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
                .focusRequester(focusRequester)
                .focusable()
                .onPreviewKeyEvent { ev ->
                    if (ev.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    when (ev.key) {
                        Key.DirectionLeft -> {
                            currentScene = ScreensaverScenes.stepVisualScene(currentScene.id, -1)
                            chromeBumpNonce++
                            true
                        }
                        Key.DirectionRight -> {
                            currentScene = ScreensaverScenes.stepVisualScene(currentScene.id, 1)
                            chromeBumpNonce++
                            true
                        }
                        Key.VolumeUp, Key.VolumeDown, Key.VolumeMute -> false
                        else -> {
                            onDismiss()
                            true
                        }
                    }
                }
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onDismiss
                )
        ) {
            if (currentScene.id == ScreensaverScenes.SCENE_PLANET_EARTH) {
                AndroidView(
                    factory = { ctx ->
                        VideoBackdropView(ctx).apply {
                            setRunning(true)
                        }
                    },
                    update = { view -> view.setRunning(visible) },
                    onRelease = { view -> view.setRunning(false) },
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Crossfade(
                    targetState = currentScene.id,
                    animationSpec = tween(durationMillis = 900),
                    label = "saverScene"
                ) { sceneId ->
                    val scenicBmp by produceState<ImageBitmap?>(initialValue = null, sceneId) {
                        value = withContext(Dispatchers.IO) {
                            val resId = when (sceneId) {
                                ScreensaverScenes.SCENE_AURORA -> R.drawable.saver_aurora
                                ScreensaverScenes.SCENE_BIOLUMINESCENT -> R.drawable.saver_bioluminescent
                                ScreensaverScenes.SCENE_DOLOMITES -> R.drawable.saver_dolomites
                                ScreensaverScenes.SCENE_MIST_FOREST -> R.drawable.saver_forest
                                else -> R.drawable.saver_aurora
                            }
                            LiquidGlassKit.decodeSampledResource(context, resId, 1920, 1080)?.asImageBitmap()
                        }
                    }
                    if (scenicBmp != null) {
                        val kenScale = 1.05f + 0.04f * sin(animSec * 0.12f)
                        val kenPanX = 18f * sin(animSec * 0.09f)
                        val kenPanY = 10f * cos(animSec * 0.08f)
                        Image(
                            bitmap = scenicBmp!!,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .fillMaxSize()
                                .graphicsLayer {
                                    scaleX = kenScale
                                    scaleY = kenScale
                                    translationX = kenPanX
                                    translationY = kenPanY
                                }
                        )
                    }
                }
            }

            // Editorial TV scrim so clock & Now Playing are crisp on any photo
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                Color(0x66000000),
                                Color(0x26000000),
                                Color(0xB805070B)
                            )
                        )
                    )
            )

            // HUD with gentle burn-in drift
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 56.dp, vertical = 44.dp)
                    .offset { IntOffset(driftX, driftY) }
            ) {
                // Top-left: Scene switcher indicator (auto-dims)
                AnimatedVisibility(
                    visible = showChrome,
                    enter = fadeIn(tween(300)),
                    exit = fadeOut(tween(500)),
                    modifier = Modifier.align(Alignment.TopStart)
                ) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        colors = SurfaceDefaults.colors(containerColor = Color(0xCC111622)),
                        border = Border(BorderStroke(1.dp, Color(0x33FFFFFF)))
                    ) {
                        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
                            Text(
                                text = currentScene.title,
                                style = MaterialTheme.typography.titleMedium,
                                color = Color.White
                            )
                            Text(
                                text = currentScene.subtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = Color(0xFFA8B3C7)
                            )
                            Spacer(Modifier.height(6.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                ScreensaverScenes.SCENES.forEach { s ->
                                    Box(
                                        modifier = Modifier
                                            .size(if (s.id == currentScene.id) 18.dp else 6.dp, 6.dp)
                                            .clip(CircleShape)
                                            .background(if (s.id == currentScene.id) sceneAccent else Color(0x44FFFFFF))
                                    )
                                }
                            }
                        }
                    }
                }

                // Top-right: Assistant live status pill
                if (assistantActive) {
                    Surface(
                        modifier = Modifier.align(Alignment.TopEnd),
                        shape = RoundedCornerShape(999.dp),
                        colors = SurfaceDefaults.colors(containerColor = Color(0xCC111622)),
                        border = Border(BorderStroke(1.dp, sceneAccent))
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            AliceOrbCanvas(modifier = Modifier.size(22.dp))
                            Text(
                                text = LiveOrbState.bestDisplayText().ifBlank { "${LiveOrbState.effectiveName()} активна" },
                                style = MaterialTheme.typography.labelLarge,
                                color = Color.White,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.widthIn(max = 320.dp)
                            )
                        }
                    }
                }

                // Bottom-left: Large ambient Clock, Date & Weather
                Column(
                    modifier = Modifier.align(Alignment.BottomStart),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(verticalAlignment = Alignment.Bottom) {
                        Text(
                            text = hmText,
                            style = MaterialTheme.typography.displayLarge.copy(
                                fontSize = 86.sp,
                                lineHeight = 88.sp,
                                fontWeight = FontWeight.Bold
                            ),
                            color = Color.White
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = secText,
                            style = MaterialTheme.typography.headlineLarge,
                            color = sceneAccent,
                            modifier = Modifier.padding(bottom = 14.dp)
                        )
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(
                            text = dateText,
                            style = MaterialTheme.typography.titleLarge,
                            color = Color(0xFFE2E8F0)
                        )
                        if (!weatherText.isNullOrBlank()) {
                            TvPill(text = weatherText, selected = false)
                        }
                    }
                }

                // Bottom-right: Now Playing card (when track is active)
                val track = musicSnapshot.currentTrack
                val showMusic = track != null && track.title.isNotBlank() &&
                    (musicSnapshot.playing || musicSnapshot.paused)
                if (showMusic && track != null) {
                    Surface(
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .widthIn(min = 340.dp, max = 440.dp),
                        shape = RoundedCornerShape(18.dp),
                        colors = SurfaceDefaults.colors(containerColor = Color(0xE0131823)),
                        border = Border(BorderStroke(1.dp, sceneAccent.copy(alpha = 0.5f)))
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            if (musicCoverBitmap != null) {
                                Image(
                                    bitmap = musicCoverBitmap.asImageBitmap(),
                                    contentDescription = null,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .size(64.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                )
                            } else {
                                Box(
                                    modifier = Modifier
                                        .size(64.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(Color(0xFF1F2937)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.MusicNote,
                                        contentDescription = null,
                                        tint = sceneAccent,
                                        modifier = Modifier.size(28.dp)
                                    )
                                }
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = if (musicSnapshot.playing) "СЕЙЧАС ИГРАЕТ" else "НА ПАУЗЕ",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = sceneAccent
                                    )
                                    MiniSpectrumCanvas(
                                        bands = LiveOrbState.rawBands,
                                        active = musicSnapshot.playing,
                                        accentColor = sceneAccent,
                                        modifier = Modifier.size(width = 58.dp, height = 14.dp)
                                    )
                                }
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    text = track.title,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = Color.White,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (track.artists.isNotBlank()) {
                                    Text(
                                        text = track.artists,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = Color(0xFFA8B3C7),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                val dur = musicSnapshot.durationMs.coerceAtLeast(1L)
                                val prog = (musicSnapshot.positionMs.toFloat() / dur.toFloat()).coerceIn(0f, 1f)
                                Spacer(Modifier.height(8.dp))
                                TvProgressTrack(
                                    progress = prog,
                                    height = 4.dp,
                                    fillColor = sceneAccent
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
