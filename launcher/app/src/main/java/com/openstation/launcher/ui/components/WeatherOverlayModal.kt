package com.openstation.launcher.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AcUnit
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Thunderstorm
import androidx.compose.material.icons.rounded.WaterDrop
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Border
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.SurfaceDefaults
import androidx.tv.material3.Text
import com.openstation.launcher.station.ScreensaverScenes
import com.openstation.launcher.ui.theme.LocalOpenStationPalette
import kotlinx.coroutines.delay
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

data class WeatherOverlayData(
    val visible: Boolean = false,
    val temp: Int = 0,
    val condition: String = "",
    val conditionText: String = "",
    val city: String = ""
)

@Composable
fun WeatherOverlayModal(
    data: WeatherOverlayData,
    onDismiss: () -> Unit
) {
    val palette = LocalOpenStationPalette.current
    val focusRequester = remember { FocusRequester() }

    LaunchedEffect(data.visible) {
        if (data.visible) {
            runCatching { focusRequester.requestFocus() }
            delay(15_000L)
            onDismiss()
        }
    }

    AnimatedVisibility(
        visible = data.visible,
        enter = fadeIn(tween(260)),
        exit = fadeOut(tween(240))
    ) {
        val kind = ScreensaverScenes.weatherIconKind(data.condition)
        val weatherAccent = when (kind) {
            ScreensaverScenes.WeatherIconKind.SUN -> Color(0xFFFBBF24)
            ScreensaverScenes.WeatherIconKind.RAIN, ScreensaverScenes.WeatherIconKind.THUNDER -> Color(0xFF38BDF8)
            ScreensaverScenes.WeatherIconKind.SNOW -> Color(0xFFE2E8F0)
            else -> palette.accent
        }
        val weatherIcon = when (kind) {
            ScreensaverScenes.WeatherIconKind.SUN -> Icons.Rounded.WbSunny
            ScreensaverScenes.WeatherIconKind.RAIN -> Icons.Rounded.WaterDrop
            ScreensaverScenes.WeatherIconKind.THUNDER -> Icons.Rounded.Thunderstorm
            ScreensaverScenes.WeatherIconKind.SNOW -> Icons.Rounded.AcUnit
            else -> Icons.Rounded.Cloud
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xEB070A10))
                .focusRequester(focusRequester)
                .focusable()
                .onPreviewKeyEvent { ev ->
                    if (ev.type == KeyEventType.KeyDown) {
                        onDismiss()
                        true
                    } else false
                }
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onDismiss
                ),
            contentAlignment = Alignment.Center
        ) {
            WeatherParticlesCanvas(
                condition = data.condition,
                modifier = Modifier.fillMaxSize()
            )

            Surface(
                modifier = Modifier.widthIn(min = 420.dp, max = 560.dp),
                shape = RoundedCornerShape(24.dp),
                colors = SurfaceDefaults.colors(containerColor = palette.surface1),
                border = Border(BorderStroke(1.5.dp, weatherAccent.copy(alpha = 0.55f)))
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 44.dp, vertical = 34.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (data.city.isNotBlank()) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.LocationOn,
                                contentDescription = null,
                                tint = palette.textSecondary,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = data.city,
                                style = MaterialTheme.typography.titleLarge,
                                color = palette.textSecondary
                            )
                        }
                    }

                    val sign = if (data.temp > 0) "+" else ""
                    Text(
                        text = "$sign${data.temp}°",
                        style = MaterialTheme.typography.displayLarge.copy(
                            fontSize = 84.sp,
                            lineHeight = 90.sp,
                            fontWeight = FontWeight.Bold
                        ),
                        color = palette.textPrimary
                    )

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = weatherIcon,
                            contentDescription = null,
                            tint = weatherAccent,
                            modifier = Modifier.size(26.dp)
                        )
                        Text(
                            text = data.conditionText.ifBlank { "Ясно" },
                            style = MaterialTheme.typography.headlineMedium,
                            color = palette.textPrimary
                        )
                    }

                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "Нажмите любую кнопку на пульте для закрытия",
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.textMuted
                    )
                }
            }
        }
    }
}

private data class WeatherParticle(
    var x: Float,
    var y: Float,
    var vx: Float,
    var vy: Float,
    var size: Float,
    var alpha: Float
)

@Composable
private fun WeatherParticlesCanvas(
    condition: String,
    modifier: Modifier = Modifier
) {
    val cond = condition.lowercase()
    val particles = remember(cond) {
        List(44) {
            when {
                cond.contains("rain") || cond.contains("storm") -> WeatherParticle(
                    x = Random.nextFloat(),
                    y = Random.nextFloat(),
                    vx = Random.nextFloat() * 0.04f - 0.06f,
                    vy = Random.nextFloat() * 0.7f + 0.8f,
                    size = Random.nextFloat() * 14f + 10f,
                    alpha = Random.nextFloat() * 0.5f + 0.25f
                )
                cond.contains("snow") -> WeatherParticle(
                    x = Random.nextFloat(),
                    y = Random.nextFloat(),
                    vx = Random.nextFloat() * 0.04f - 0.02f,
                    vy = Random.nextFloat() * 0.12f + 0.08f,
                    size = Random.nextFloat() * 5f + 3f,
                    alpha = Random.nextFloat() * 0.65f + 0.25f
                )
                else -> WeatherParticle(
                    x = Random.nextFloat(),
                    y = Random.nextFloat() * 0.75f,
                    vx = Random.nextFloat() * 0.03f + 0.01f,
                    vy = 0f,
                    size = Random.nextFloat() * 42f + 24f,
                    alpha = Random.nextFloat() * 0.18f + 0.06f
                )
            }
        }
    }
    var frameNs by remember { mutableLongStateOf(0L) }
    var lastNs by remember { mutableLongStateOf(0L) }

    LaunchedEffect(cond) {
        lastNs = 0L
        while (true) {
            withFrameNanos { now ->
                val dt = if (lastNs == 0L) 0.016f else ((now - lastNs) / 1_000_000_000f).coerceIn(0.001f, 0.05f)
                lastNs = now
                for (p in particles) {
                    p.x += p.vx * dt
                    p.y += p.vy * dt
                    if (p.y > 1.05f) {
                        p.y = -0.05f
                        p.x = Random.nextFloat()
                    }
                    if (p.x > 1.08f) p.x = -0.08f
                    if (p.x < -0.08f) p.x = 1.08f
                }
                frameNs = now
            }
        }
    }

    Canvas(modifier = modifier) {
        @Suppress("UNUSED_VARIABLE")
        val tick = frameNs
        val w = size.width
        val h = size.height
        if (cond.contains("sun") || cond.contains("clear")) {
            val cx = w * 0.5f
            val cy = h * 0.28f
            val r = min(w, h) * 0.16f
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        Color(0x66FACC15),
                        Color(0x22F59E0B),
                        Color.Transparent
                    ),
                    center = Offset(cx, cy),
                    radius = r * 2.1f
                ),
                radius = r * 2.1f,
                center = Offset(cx, cy)
            )
            val t = (tick / 1_000_000_000f)
            for (i in 0 until 12) {
                val ang = Math.toRadians((t * 10f + i * 30f).toDouble())
                val r1 = r * 1.1f
                val r2 = r * (1.42f + 0.12f * sin(t * 2.5f + i))
                drawLine(
                    color = Color(0x55FACC15),
                    start = Offset(cx + cos(ang).toFloat() * r1, cy + sin(ang).toFloat() * r1),
                    end = Offset(cx + cos(ang).toFloat() * r2, cy + sin(ang).toFloat() * r2),
                    strokeWidth = 3f,
                    cap = StrokeCap.Round
                )
            }
        } else if (cond.contains("rain") || cond.contains("storm")) {
            for (p in particles) {
                val px = p.x * w
                val py = p.y * h
                drawLine(
                    color = Color(0xFF38BDF8).copy(alpha = p.alpha),
                    start = Offset(px, py - p.size),
                    end = Offset(px - p.size * 0.18f, py),
                    strokeWidth = 2.5f,
                    cap = StrokeCap.Round
                )
            }
        } else if (cond.contains("snow")) {
            for (p in particles) {
                drawCircle(
                    color = Color.White.copy(alpha = p.alpha),
                    radius = p.size,
                    center = Offset(p.x * w, p.y * h)
                )
            }
        } else {
            for (p in particles) {
                drawCircle(
                    color = Color(0xFF94A3B8).copy(alpha = p.alpha),
                    radius = p.size,
                    center = Offset(p.x * w, p.y * h)
                )
            }
        }
    }
}
