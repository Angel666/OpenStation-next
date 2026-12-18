package com.openstation.launcher.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import com.openstation.launcher.ui.overlay.LiveOrbState
import com.openstation.launcher.ui.theme.LocalOpenStationPalette
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

private val EQ_PRESET_LABELS = mapOf(
    "balanced" to "Баланс",
    "bass_boost" to "Бас+",
    "vocal" to "Вокал",
    "night" to "Ночь",
    "rock" to "Рок",
    "electronic" to "Клуб",
    "flat" to "Flat",
    "custom" to "Кастом"
)

private val EQ_CHANNEL_TITLES = listOf("БАС", "60Hz", "250", "1k", "4k", "14k")

/**
 * Interactive Compose TV Equalizer widget for the Home screen.
 * Supports cycling presets and adjusting Bass Boost + 5 macro EQ bands via D-pad.
 */
@Composable
fun HomeEqWidget(
    preset: String,
    bands10: FloatArray,
    bassBoost: Int,
    modifier: Modifier = Modifier,
    focusRequester: FocusRequester? = null,
    onCyclePreset: () -> Unit,
    onStepChannel: (channelIdx: Int, direction: Int) -> Unit,
    onAdjustingChanged: (Boolean) -> Unit = {}
) {
    val palette = LocalOpenStationPalette.current
    var adjustingChannel by remember { mutableIntStateOf(-1) }
    val channelRequesters = remember { List(6) { FocusRequester() } }
    var spectrumTick by remember { mutableLongStateOf(0L) }

    LaunchedEffect(adjustingChannel) {
        onAdjustingChanged(adjustingChannel >= 0)
    }

    DisposableEffect(Unit) {
        onDispose { onAdjustingChanged(false) }
    }

    LaunchedEffect(Unit) {
        while (true) {
            withFrameNanos { ns ->
                if (LiveOrbState.musicPlaying || LiveOrbState.assistantState != "idle") {
                    spectrumTick = ns
                }
            }
        }
    }

    TvCardContainer(
        modifier = modifier,
        cornerRadius = 18.dp,
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "ЭКВАЛАЙЗЕР",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                color = palette.accent,
                maxLines = 1
            )
            TvPill(
                text = EQ_PRESET_LABELS[preset] ?: preset,
                selected = true,
                onClick = onCyclePreset,
                modifier = if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier
            )
        }

        Spacer(Modifier.height(10.dp))

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(112.dp),
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            for (ch in 0 until 6) {
                val isBass = (ch == 0)
                val isAdjusting = (adjustingChannel == ch)
                val valueLabel = if (isBass) {
                    "${bassBoost}%"
                } else {
                    val b0 = (ch - 1) * 2
                    val avg = (bands10.getOrElse(b0) { 0f } + bands10.getOrElse(b0 + 1) { 0f }) * 0.5f
                    val rounded = avg.roundToInt()
                    if (rounded > 0) "+$rounded" else "$rounded"
                }
                val normValue = if (isBass) {
                    (bassBoost / 100f).coerceIn(0f, 1f)
                } else {
                    val b0 = (ch - 1) * 2
                    val avg = (bands10.getOrElse(b0) { 0f } + bands10.getOrElse(b0 + 1) { 0f }) * 0.5f
                    ((avg + 12f) / 24f).coerceIn(0f, 1f)
                }

                // Read spectrumTick so active Canvas redraws on music playback
                val liveActive = spectrumTick >= 0L && (LiveOrbState.musicPlaying || LiveOrbState.assistantState != "idle")
                val specEnergy = if (liveActive && LiveOrbState.rawBands.size >= 24) {
                    val bands = LiveOrbState.rawBands
                    when (ch) {
                        0 -> (bands[0] + bands[1]) * 0.5f
                        1 -> (bands[2] + bands[3]) * 0.5f
                        2 -> (bands[5] + bands[7]) * 0.5f
                        3 -> (bands[10] + bands[12]) * 0.5f
                        4 -> (bands[15] + bands[17]) * 0.5f
                        else -> (bands[20] + bands[22]) * 0.5f
                    }.coerceIn(0f, 1f)
                } else 0f

                Surface(
                    onClick = {
                        adjustingChannel = if (adjustingChannel == ch) -1 else ch
                    },
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .focusRequester(channelRequesters[ch])
                        .onFocusChanged { fs ->
                            if (!fs.isFocused && adjustingChannel == ch) {
                                adjustingChannel = -1
                            }
                        }
                        .onPreviewKeyEvent { ev ->
                            if (ev.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                            when (ev.key) {
                                Key.DirectionUp -> {
                                    if (adjustingChannel == ch) {
                                        onStepChannel(ch, +1)
                                        true
                                    } else false
                                }
                                Key.DirectionDown -> {
                                    if (adjustingChannel == ch) {
                                        onStepChannel(ch, -1)
                                        true
                                    } else false
                                }
                                Key.DirectionLeft -> {
                                    if (adjustingChannel >= 0) {
                                        if (ch > 0) {
                                            adjustingChannel = ch - 1
                                            runCatching { channelRequesters[ch - 1].requestFocus() }
                                        }
                                        true
                                    } else false
                                }
                                Key.DirectionRight -> {
                                    if (adjustingChannel >= 0) {
                                        if (ch < 5) {
                                            adjustingChannel = ch + 1
                                            runCatching { channelRequesters[ch + 1].requestFocus() }
                                        }
                                        true
                                    } else false
                                }
                                Key.Back, Key.Escape -> {
                                    if (adjustingChannel >= 0) {
                                        adjustingChannel = -1
                                        true
                                    } else false
                                }
                                else -> false
                            }
                        },
                    shape = ClickableSurfaceDefaults.shape(shape = RoundedCornerShape(10.dp)),
                    scale = ClickableSurfaceDefaults.scale(focusedScale = 1.05f),
                    colors = ClickableSurfaceDefaults.colors(
                        containerColor = if (isAdjusting) palette.accent.copy(alpha = 0.20f) else palette.surface2,
                        contentColor = palette.textPrimary,
                        focusedContainerColor = if (isAdjusting) palette.accent.copy(alpha = 0.26f) else palette.surface3,
                        focusedContentColor = palette.textPrimary
                    ),
                    border = ClickableSurfaceDefaults.border(
                        border = Border(
                            BorderStroke(
                                if (isAdjusting) 2.dp else 1.dp,
                                if (isAdjusting) palette.accent else palette.border.copy(alpha = 0.6f)
                            )
                        ),
                        focusedBorder = Border(
                            BorderStroke(2.dp, if (isAdjusting) palette.accent else palette.focusBorder)
                        )
                    )
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxHeight()
                            .padding(horizontal = 3.dp, vertical = 5.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = valueLabel,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = palette.textPrimary,
                            maxLines = 1
                        )

                        EqBarMeterCanvas(
                            normalized = normValue,
                            spectrumEnergy = specEnergy,
                            isBass = isBass,
                            accent = palette.accent,
                            warning = palette.warning,
                            trackColor = palette.surface3,
                            modifier = Modifier
                                .width(20.dp)
                                .weight(1f)
                                .padding(vertical = 4.dp)
                        )

                        Text(
                            text = EQ_CHANNEL_TITLES[ch],
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = if (isBass) FontWeight.Bold else FontWeight.Medium,
                            color = if (isBass) palette.warning else palette.textSecondary,
                            maxLines = 1
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(8.dp))

        Text(
            text = if (adjustingChannel >= 0) {
                "↑↓ Изменить ${EQ_CHANNEL_TITLES[adjustingChannel]} · ←→ Полоса · OK готово"
            } else {
                "OK на полосе — настройка · Пресет: ${EQ_PRESET_LABELS[preset] ?: preset}"
            },
            style = MaterialTheme.typography.labelSmall,
            color = if (adjustingChannel >= 0) palette.warning else palette.textMuted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun EqBarMeterCanvas(
    normalized: Float,
    spectrumEnergy: Float,
    isBass: Boolean,
    accent: Color,
    warning: Color,
    trackColor: Color,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        if (w <= 2f || h <= 4f) return@Canvas

        val barW = min(w * 0.50f, 16f)
        val cx = w * 0.5f
        val left = cx - barW * 0.5f
        val r = CornerRadius(barW * 0.5f, barW * 0.5f)

        drawRoundRect(
            color = trackColor,
            topLeft = Offset(left, 2f),
            size = Size(barW, h - 4f),
            cornerRadius = r
        )

        if (spectrumEnergy > 0.04f) {
            val sh = max(barW, (h - 4f) * spectrumEnergy)
            drawRoundRect(
                color = accent.copy(alpha = 0.28f),
                topLeft = Offset(left - 2f, h - 2f - sh),
                size = Size(barW + 4f, sh),
                cornerRadius = r
            )
        }

        val fillTop = (h - 4f) * (1f - normalized.coerceIn(0f, 1f)) + 2f
        val topClamped = min(h - 6f, fillTop)
        val fillBrush = if (isBass) {
            Brush.verticalGradient(listOf(Color(0xFFFDE68A), warning))
        } else {
            Brush.verticalGradient(listOf(Color(0xFF2DD4BF), accent))
        }
        drawRoundRect(
            brush = fillBrush,
            topLeft = Offset(left, topClamped),
            size = Size(barW, max(4f, h - 2f - topClamped)),
            cornerRadius = r
        )

        val thumbY = fillTop.coerceIn(6f, h - 6f)
        drawCircle(
            color = Color.White,
            radius = barW * 0.52f,
            center = Offset(cx, thumbY)
        )
    }
}
