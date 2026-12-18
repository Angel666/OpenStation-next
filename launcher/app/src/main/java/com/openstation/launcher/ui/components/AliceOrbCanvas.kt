package com.openstation.launcher.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import com.openstation.launcher.ui.overlay.LiveOrbState
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Pure Compose 60fps reactive assistant orb driven by LiveOrbState telemetry.
 */
@Composable
fun AliceOrbCanvas(
    modifier: Modifier = Modifier,
    animate: Boolean = true,
    overrideState: String? = null,
    overrideEnergy: Float? = null
) {
    var phase by remember { mutableFloatStateOf(0f) }
    var smoothEnergy by remember { mutableFloatStateOf(0f) }
    var lastFrameNs by remember { mutableLongStateOf(0L) }

    LaunchedEffect(animate) {
        if (!animate) return@LaunchedEffect
        lastFrameNs = 0L
        while (true) {
            withFrameNanos { frameNs ->
                val dt = if (lastFrameNs == 0L) 0.016f else ((frameNs - lastFrameNs) / 1_000_000_000f).coerceIn(0.001f, 0.05f)
                lastFrameNs = frameNs
                val state = overrideState ?: LiveOrbState.assistantState
                val rawEnergy = overrideEnergy ?: when {
                    state == "speaking" -> LiveOrbState.ttsRms
                    state == "listening" || state == "wake" -> LiveOrbState.micRms
                    LiveOrbState.musicPlaying -> LiveOrbState.musicOverall
                    else -> 0.08f
                }
                smoothEnergy += (rawEnergy.coerceIn(0f, 1f) - smoothEnergy) * min(1f, dt * 10f)
                val speed = when (state) {
                    "thinking" -> 3.6f
                    "speaking" -> 2.8f + smoothEnergy * 2.2f
                    "listening", "wake" -> 2.2f + smoothEnergy * 1.8f
                    else -> 1.1f
                }
                phase = (phase + dt * speed) % (2f * PI.toFloat() * 100f)
            }
        }
    }

    Canvas(modifier = modifier) {
        val state = overrideState ?: LiveOrbState.assistantState
        val cx = size.width * 0.5f
        val cy = size.height * 0.5f
        val minDim = min(size.width, size.height)
        val baseR = minDim * 0.31f * (1f + smoothEnergy * 0.14f)

        val (primaryColor, secondaryColor, haloColor) = when (state) {
            "listening", "wake" -> Triple(Color(0xFF38BDF8), Color(0xFF22D3EE), Color(0xFF0EA5E9))
            "thinking" -> Triple(Color(0xFFA78BFA), Color(0xFF60A5FA), Color(0xFF818CF8))
            "speaking" -> Triple(Color(0xFF60A5FA), Color(0xFF34D399), Color(0xFF38BDF8))
            "error" -> Triple(Color(0xFFF87171), Color(0xFFFB7185), Color(0xFFEF4444))
            else -> if (LiveOrbState.musicPlaying) {
                Triple(Color(0xFF38BDF8), Color(0xFF818CF8), Color(0xFF6366F1))
            } else {
                Triple(Color(0xFF6366F1), Color(0xFF38BDF8), Color(0xFF4F46E5))
            }
        }

        // Outer ambient halo
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    haloColor.copy(alpha = 0.34f + smoothEnergy * 0.2f),
                    haloColor.copy(alpha = 0.08f),
                    Color.Transparent
                ),
                center = Offset(cx, cy),
                radius = minDim * 0.50f
            ),
            radius = minDim * 0.50f,
            center = Offset(cx, cy)
        )

        // Reactive ring / waves
        val ringCount = 24
        val ringRadius = baseR * 1.18f
        for (i in 0 until ringCount) {
            val angle = (i.toFloat() / ringCount) * 2f * PI.toFloat() + phase * 0.25f
            val band = if (LiveOrbState.musicPlaying && i < LiveOrbState.rawBands.size) {
                LiveOrbState.rawBands[i].coerceIn(0f, 1f)
            } else {
                (0.5f + 0.5f * sin(phase * 2.2f + i * 0.55f)) * (0.25f + smoothEnergy * 0.75f)
            }
            val len = max(minDim * 0.015f, minDim * 0.07f * band)
            val start = Offset(
                cx + cos(angle) * ringRadius,
                cy + sin(angle) * ringRadius
            )
            val end = Offset(
                cx + cos(angle) * (ringRadius + len),
                cy + sin(angle) * (ringRadius + len)
            )
            drawLine(
                color = primaryColor.copy(alpha = 0.55f + 0.35f * band),
                start = start,
                end = end,
                strokeWidth = (minDim * 0.014f).coerceAtLeast(2f),
                cap = StrokeCap.Round
            )
        }

        // Core sphere
        val offsetOrb = Offset(
            cx + cos(phase * 0.9f) * baseR * 0.14f,
            cy + sin(phase * 1.1f) * baseR * 0.14f
        )
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    Color.White.copy(alpha = 0.92f),
                    primaryColor,
                    secondaryColor.copy(alpha = 0.85f),
                    Color(0xFF0F172A)
                ),
                center = offsetOrb,
                radius = baseR * 1.25f
            ),
            radius = baseR,
            center = Offset(cx, cy)
        )

        // Clean crisp rim
        drawCircle(
            color = Color.White.copy(alpha = 0.32f),
            radius = baseR,
            center = Offset(cx, cy),
            style = Stroke(width = (minDim * 0.01f).coerceAtLeast(1.5f))
        )
    }
}

@Composable
fun MiniSpectrumCanvas(
    bands: FloatArray,
    active: Boolean,
    accentColor: Color,
    modifier: Modifier = Modifier
) {
    var tick by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(active) {
        if (!active) return@LaunchedEffect
        while (true) {
            withFrameNanos {
                tick = (it / 1_000_000_000f)
            }
        }
    }
    Canvas(modifier = modifier) {
        val count = 12
        val gap = 4f
        val barW = ((size.width - gap * (count - 1)) / count).coerceAtLeast(2f)
        for (i in 0 until count) {
            val raw = if (i < bands.size) bands[i] else 0f
            val fallback = if (active) (0.25f + 0.35f * (0.5f + 0.5f * sin(tick * 5f + i * 0.7f))) else 0.12f
            val v = max(raw, fallback).coerceIn(0.08f, 1f)
            val h = size.height * v
            drawRoundRect(
                color = accentColor.copy(alpha = if (active) 0.9f else 0.35f),
                topLeft = Offset(i * (barW + gap), size.height - h),
                size = Size(barW, h),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(barW / 2f, barW / 2f)
            )
        }
    }
}
