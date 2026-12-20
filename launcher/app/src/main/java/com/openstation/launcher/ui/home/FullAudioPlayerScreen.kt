package com.openstation.launcher.ui.home

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Equalizer
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.ThumbDown
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.SurfaceDefaults
import androidx.tv.material3.Text
import com.openstation.launcher.R
import com.openstation.launcher.ui.components.TvActionButton
import com.openstation.launcher.ui.components.TvButtonTone
import com.openstation.launcher.ui.components.TvCardContainer
import com.openstation.launcher.ui.components.TvPill
import com.openstation.launcher.ui.components.TvProgressTrack
import com.openstation.launcher.ui.theme.LocalOpenStationPalette
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FullAudioPlayerScreen(
    state: HomeUiState,
    onMusicAction: (String) -> Unit,
    onPlayQueueIndex: (Int) -> Unit,
    onCycleEqPreset: () -> Unit,
    onOpenSourceFullActivity: () -> Unit,
    onBackToMusicSources: () -> Unit
) {
    val palette = LocalOpenStationPalette.current
    val snap = state.musicSnap
    val tr = snap.currentTrack
    val isRadio = snap.sourceType == "radio"
    val effName = state.assistantName.ifBlank { "Алиса" }
    val playPauseFocus = remember { FocusRequester() }
    val listState = rememberLazyListState()

    LaunchedEffect(state.currentPage, state.subScreen, state.activeModal) {
        if (state.currentPage == 1 && state.subScreen == HomeSubScreen.FULL_AUDIO_PLAYER && state.activeModal == HomeModal.NONE) {
            listState.scrollToItem(0)
            runCatching { playPauseFocus.requestFocus() }
        }
    }

    val coverTint = remember(state.coverBitmap, palette.accent) {
        val bmp = state.coverBitmap
        if (bmp == null || bmp.isRecycled) {
            palette.accent.copy(alpha = 0.14f)
        } else {
            val c = bmp.getPixel(bmp.width / 2, bmp.height / 2)
            Color(c).copy(alpha = 0.24f)
        }
    }

    val (statusText, statusColor) = when {
        snap.lastError.isNotBlank() -> snap.lastError.removePrefix("AUTH_REQUIRED:").trim() to palette.danger
        snap.buffering -> "Загрузка потока..." to palette.textSecondary
        isRadio -> (if (snap.playing) "РАДИО · В ЭФИРЕ" else "РАДИО · ПАУЗА") to palette.accent
        snap.account.loggedIn -> {
            val nm = snap.account.login.ifBlank { snap.account.fullName.ifBlank { "OK" } }
            val plus = if (snap.account.hasPlus) " · Плюс" else ""
            "$nm$plus" to palette.success
        }
        else -> "Нужен вход в аккаунт" to palette.textMuted
    }

    val progressFraction = when {
        tr == null -> 0f
        isRadio -> if (snap.playing) 1f else 0f
        else -> {
            val dur = maxOf(snap.durationMs, tr.durationMs)
            if (dur > 0L) (snap.positionMs.toFloat() / dur.toFloat()).coerceIn(0f, 1f) else 0f
        }
    }

    val timeLabel = when {
        tr == null -> "00:00 / 00:00"
        isRadio -> if (snap.codecLabel.isNotBlank()) "ПРЯМОЙ ЭФИР · ${snap.codecLabel}" else "ПРЯМОЙ ЭФИР"
        else -> "${formatDurationMs(snap.positionMs)} / ${formatDurationMs(maxOf(snap.durationMs, tr.durationMs))}"
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.radialGradient(
                    colors = listOf(coverTint, Color.Transparent),
                    radius = 1000f
                )
            )
    ) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(top = 12.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Top bar: Back to Source Selection + Source Activity
            item(key = "player_top_bar") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    TvActionButton(
                        text = "К выбору музыки",
                        onClick = onBackToMusicSources,
                        tone = TvButtonTone.Secondary,
                        modifier = Modifier.onPreviewKeyEvent { ev ->
                            if (ev.type == KeyEventType.KeyDown && ev.key == Key.DirectionUp) {
                                onBackToMusicSources()
                                true
                            } else false
                        },
                        leading = {
                            Icon(Icons.Rounded.KeyboardArrowUp, null, modifier = Modifier.size(18.dp))
                        }
                    )

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        TvActionButton(
                            text = "Эквалайзер: ${homeEqLabel(state.eqPreset)}",
                            onClick = onCycleEqPreset,
                            tone = TvButtonTone.Secondary,
                            leading = {
                                Icon(Icons.Rounded.Equalizer, null, modifier = Modifier.size(17.dp))
                            }
                        )
                        TvActionButton(
                            text = if (isRadio) "Каталог радио" else "Полный экран",
                            onClick = onOpenSourceFullActivity,
                            tone = TvButtonTone.Primary,
                            leading = {
                                Icon(Icons.AutoMirrored.Rounded.OpenInNew, null, modifier = Modifier.size(17.dp))
                            }
                        )
                    }
                }
            }

            // Full Hero Now Playing Section
            item(key = "player_hero") {
                TvCardContainer(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp),
                    cornerRadius = 22.dp,
                    contentPadding = PaddingValues(20.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            modifier = Modifier.size(200.dp),
                            shape = RoundedCornerShape(20.dp),
                            colors = SurfaceDefaults.colors(containerColor = palette.surface2),
                            border = Border(BorderStroke(1.dp, palette.border.copy(alpha = 0.8f)))
                        ) {
                            when {
                                state.coverBitmap != null && !state.coverBitmap.isRecycled -> {
                                    Image(
                                        bitmap = state.coverBitmap.asImageBitmap(),
                                        contentDescription = tr?.title ?: "Обложка",
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                }
                                isRadio -> {
                                    Image(
                                        painter = painterResource(R.drawable.ic_radio_app),
                                        contentDescription = "Радио",
                                        contentScale = ContentScale.Fit,
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .padding(28.dp)
                                    )
                                }
                                else -> {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .background(
                                                Brush.linearGradient(
                                                    listOf(Color(0xFFF59E0B), Color(0xFFBE185D))
                                                )
                                            ),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            painter = painterResource(R.drawable.ic_wave),
                                            contentDescription = "Обложка",
                                            tint = Color.White,
                                            modifier = Modifier.size(88.dp)
                                        )
                                    }
                                }
                            }
                        }

                        Spacer(Modifier.width(24.dp))

                        Column(modifier = Modifier.weight(1f)) {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                TvPill(
                                    text = snap.sourceLabel.uppercase(Locale.getDefault()),
                                    selected = true
                                )
                                if (snap.codecLabel.isNotBlank() && !isRadio) {
                                    TvPill(text = snap.codecLabel, selected = false)
                                }
                                TvPill(
                                    text = statusText,
                                    selected = false,
                                    badgeColor = statusColor
                                )
                            }

                            Spacer(Modifier.height(10.dp))

                            Text(
                                text = tr?.title ?: "Нет активного воспроизведения",
                                style = MaterialTheme.typography.headlineMedium,
                                fontWeight = FontWeight.Bold,
                                color = palette.textPrimary,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )

                            Spacer(Modifier.height(4.dp))

                            Text(
                                text = if (tr != null) {
                                    if (tr.album.isNotBlank()) "${tr.artists}  ·  ${tr.album}" else tr.artists
                                } else {
                                    "Скажите «$effName, включи музыку» или выберите плейлист выше"
                                },
                                style = MaterialTheme.typography.titleSmall,
                                color = palette.textSecondary,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )

                            Spacer(Modifier.height(14.dp))

                            TvProgressTrack(
                                progress = progressFraction,
                                height = 6.dp,
                                fillColor = palette.accent,
                                trackColor = palette.surface3
                            )

                            Spacer(Modifier.height(6.dp))

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = timeLabel,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = palette.textSecondary
                                )
                                if (snap.queueSize > 0 && !isRadio) {
                                    Text(
                                        text = "Трек ${maxOf(1, snap.currentIndex + 1)} из ${snap.queueSize}",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = palette.textMuted
                                    )
                                }
                            }

                            Spacer(Modifier.height(14.dp))

                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                PlayerTransportButton(
                                    icon = Icons.Rounded.SkipPrevious,
                                    contentDescription = "Предыдущий",
                                    sizeDp = 48,
                                    primary = false,
                                    onClick = { onMusicAction("PREV") }
                                )
                                PlayerTransportButton(
                                    icon = when {
                                        snap.buffering -> Icons.Rounded.Refresh
                                        snap.playing -> Icons.Rounded.Pause
                                        else -> Icons.Rounded.PlayArrow
                                    },
                                    contentDescription = "Воспроизвести / Пауза",
                                    sizeDp = 60,
                                    primary = true,
                                    modifier = Modifier.focusRequester(playPauseFocus),
                                    onClick = { onMusicAction("PLAY_PAUSE") }
                                )
                                PlayerTransportButton(
                                    icon = Icons.Rounded.SkipNext,
                                    contentDescription = "Следующий",
                                    sizeDp = 48,
                                    primary = false,
                                    onClick = { onMusicAction("NEXT") }
                                )
                                PlayerTransportButton(
                                    icon = if (tr?.liked == true) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                                    contentDescription = "Нравится",
                                    sizeDp = 48,
                                    primary = false,
                                    active = (tr?.liked == true),
                                    activeColor = Color(0xFFF43F5E),
                                    tint = if (tr?.liked == true) Color(0xFFF43F5E) else palette.textPrimary,
                                    onClick = { onMusicAction("LIKE") }
                                )
                                if (!isRadio) {
                                    PlayerTransportButton(
                                        icon = Icons.Rounded.ThumbDown,
                                        contentDescription = "Не нравится",
                                        sizeDp = 48,
                                        primary = false,
                                        tint = palette.textSecondary,
                                        onClick = { onMusicAction("DISLIKE") }
                                    )
                                    PlayerTransportButton(
                                        icon = Icons.Rounded.Shuffle,
                                        contentDescription = "Перемешать",
                                        sizeDp = 48,
                                        primary = false,
                                        active = snap.shuffle,
                                        tint = if (snap.shuffle) palette.accent else palette.textSecondary,
                                        onClick = { onMusicAction("SHUFFLE") }
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Full Queue Preview below
            if (snap.queuePreview.isNotEmpty() && !isRadio) {
                item(key = "player_queue_title") {
                    Text(
                        text = "ОЧЕРЕДЬ ВОСПРОИЗВЕДЕНИЯ (${snap.queueSize})",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = palette.textSecondary,
                        modifier = Modifier.padding(horizontal = 24.dp)
                    )
                }
                itemsIndexed(
                    snap.queuePreview,
                    key = { idx, item -> "fullq_${idx}_${item.id}" }
                ) { idx, item ->
                    val isCurrent = tr?.id == item.id
                    val globalIdx = maxOf(0, snap.currentIndex) + idx
                    TvCardContainer(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 24.dp),
                        onClick = { onPlayQueueIndex(globalIdx) },
                        selected = isCurrent,
                        cornerRadius = 14.dp,
                        focusedScale = 1.02f,
                        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 12.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                modifier = Modifier.weight(1f),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(34.dp)
                                        .clip(CircleShape)
                                        .background(if (isCurrent) palette.accent.copy(alpha = 0.22f) else palette.surface2),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = if (isCurrent && snap.playing) Icons.Rounded.GraphicEq else Icons.Rounded.PlayArrow,
                                        contentDescription = null,
                                        tint = if (isCurrent) palette.accent else palette.textSecondary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = item.title,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Medium,
                                        color = if (isCurrent) palette.accent else palette.textPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = if (item.album.isNotBlank()) "${item.artists} · ${item.album}" else item.artists,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = palette.textSecondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            if (item.durationMs > 0L) {
                                Text(
                                    text = formatDurationMs(item.durationMs),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = palette.textMuted
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PlayerTransportButton(
    icon: ImageVector,
    contentDescription: String,
    sizeDp: Int,
    primary: Boolean,
    modifier: Modifier = Modifier,
    active: Boolean = false,
    activeColor: Color? = null,
    tint: Color? = null,
    onClick: () -> Unit
) {
    val palette = LocalOpenStationPalette.current
    val resolvedActiveColor = activeColor ?: palette.accent
    val containerColor = when {
        primary -> palette.accent
        active -> resolvedActiveColor.copy(alpha = 0.22f)
        else -> palette.surface2
    }
    val focusedColor = if (primary) Color.White else palette.surface3
    val iconColor = tint ?: if (primary) Color(0xFF07111F) else palette.textPrimary

    Surface(
        onClick = onClick,
        modifier = modifier.size(sizeDp.dp),
        shape = ClickableSurfaceDefaults.shape(shape = CircleShape),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.10f),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = containerColor,
            contentColor = iconColor,
            focusedContainerColor = focusedColor,
            focusedContentColor = if (primary) Color(0xFF07111F) else palette.textPrimary
        ),
        border = ClickableSurfaceDefaults.border(
            border = Border(
                BorderStroke(
                    1.dp,
                    if (active) resolvedActiveColor else palette.border.copy(alpha = 0.7f)
                )
            ),
            focusedBorder = Border(BorderStroke(2.dp, palette.focusBorder))
        )
    ) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = if (primary) Color(0xFF07111F) else iconColor,
                modifier = Modifier.size(if (primary) 30.dp else 22.dp)
            )
        }
    }
}
