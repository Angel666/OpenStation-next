package com.openstation.launcher.ui.home

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.automirrored.rounded.TrendingUp
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Star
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
import androidx.tv.material3.Text
import com.openstation.launcher.R
import com.openstation.launcher.ui.components.TvActionButton
import com.openstation.launcher.ui.components.TvButtonTone
import com.openstation.launcher.ui.components.TvCardContainer
import com.openstation.launcher.ui.components.TvPill
import com.openstation.launcher.ui.components.TvSectionHeader
import com.openstation.launcher.ui.theme.LocalOpenStationPalette

private data class WaveMoodQuick(
    val key: String,
    val label: String,
    val color: Color
)

@Composable
fun HomeMusicScreen(
    state: HomeUiState,
    firstFocusRequester: FocusRequester,
    onSelectSourceTab: (String) -> Unit,
    onMusicAction: (String) -> Unit,
    onPlayWaveMood: (String) -> Unit,
    onPlayLiked: () -> Unit,
    onPlayChart: () -> Unit,
    onPlayPlaylist: (HomePlaylistItem) -> Unit,
    onPlayQueueIndex: (Int) -> Unit,
    onPlayRadioStation: (HomeRadioStationItem) -> Unit,
    onRefreshRadioStations: () -> Unit,
    onOpenYandexMusicFull: (String?) -> Unit,
    onOpenRadioFull: () -> Unit,
    onOpenSpotifyBuiltIn: () -> Unit,
    onSetSpotifyDefaultProvider: () -> Unit,
    onLaunchSpotifyTvApp: () -> Unit,
    onOpenFullAudioPlayer: () -> Unit,
    onSwitchToHome: () -> Unit
) {
    val palette = LocalOpenStationPalette.current
    val snap = state.musicSnap
    val tr = snap.currentTrack
    val isRadioPlaying = snap.sourceType == "radio"
    val sourceTab = state.musicSourceTab
    val listState = rememberLazyListState()

    LaunchedEffect(state.currentPage, state.subScreen, state.activeModal) {
        if (state.currentPage == 1 && state.subScreen == HomeSubScreen.NONE && state.activeModal == HomeModal.NONE) {
            listState.scrollToItem(0)
            runCatching { firstFocusRequester.requestFocus() }
        }
    }

    LaunchedEffect(sourceTab) {
        listState.scrollToItem(0)
    }

    val moods = remember {
        listOf(
            WaveMoodQuick("any", "Любое", Color(0xFFF59E0B)),
            WaveMoodQuick("energetic", "Бодрая", Color(0xFFF97316)),
            WaveMoodQuick("fun", "Весёлая", Color(0xFFEC4899)),
            WaveMoodQuick("calm", "Спокойная", Color(0xFF38BDF8)),
            WaveMoodQuick("sad", "Грустная", Color(0xFF818CF8))
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(vertical = 8.dp)
    ) {
        // Top Source Switcher Row: Yandex Music | Radio | Spotify
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                SourceSwitchChip(
                    label = "Яндекс Музыка",
                    icon = Icons.Rounded.LibraryMusic,
                    selected = (sourceTab == "yandex"),
                    accent = Color(0xFFF59E0B),
                    modifier = Modifier.focusRequester(firstFocusRequester),
                    onClick = { onSelectSourceTab("yandex") }
                )
                SourceSwitchChip(
                    label = "Радио",
                    icon = Icons.Rounded.Radio,
                    selected = (sourceTab == "radio"),
                    accent = Color(0xFF38BDF8),
                    onClick = { onSelectSourceTab("radio") }
                )
                SourceSwitchChip(
                    label = "Spotify",
                    icon = Icons.Rounded.GraphicEq,
                    selected = (sourceTab == "spotify"),
                    accent = Color(0xFF22C55E),
                    modifier = Modifier.onPreviewKeyEvent { ev ->
                        if (ev.type == KeyEventType.KeyDown && ev.key == Key.DirectionRight) {
                            onSwitchToHome()
                            true
                        } else false
                    },
                    onClick = { onSelectSourceTab("spotify") }
                )
            }

            // Account / Active provider status badge
            val rightBadge = when (sourceTab) {
                "yandex" -> when {
                    snap.account.loggedIn && snap.account.login.isNotBlank() ->
                        "@${snap.account.login}" + if (snap.account.hasPlus) " · Плюс" else ""
                    snap.account.loggedIn -> "Яндекс подключён"
                    else -> "Требуется вход"
                }
                "radio" -> "${state.radioStationsPreview.size} станций"
                else -> if (state.daemonMusicProvider == "spotify") "Основной источник" else "Spotify Connect / Web"
            }
            TvPill(
                text = rightBadge,
                selected = false,
                badgeColor = when (sourceTab) {
                    "yandex" -> if (snap.account.loggedIn) palette.success else palette.warning
                    "radio" -> Color(0xFF38BDF8)
                    else -> Color(0xFF22C55E)
                }
            )
        }

        // Scrollable Selection & Playlist Content (minimal track info)
        LazyColumn(
            state = listState,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentPadding = PaddingValues(top = 6.dp, bottom = 14.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            when (sourceTab) {
                "yandex" -> {
                    item(key = "ym_quick_cards") {
                        Column(
                            modifier = Modifier.padding(horizontal = 24.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            TvSectionHeader(
                                title = "Яндекс Музыка",
                                subtitle = "Выбор потока и подборок",
                                trailing = {
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        TvActionButton(
                                            text = "Поиск",
                                            onClick = { onOpenYandexMusicFull("search") },
                                            tone = TvButtonTone.Secondary,
                                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                                            leading = {
                                                Icon(Icons.Rounded.Search, null, modifier = Modifier.size(16.dp))
                                            }
                                        )
                                        TvActionButton(
                                            text = if (snap.account.loggedIn) "Каталог" else "Войти",
                                            onClick = { onOpenYandexMusicFull(if (snap.account.loggedIn) "collection" else "auth") },
                                            tone = TvButtonTone.Primary,
                                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                                            leading = {
                                                Icon(Icons.AutoMirrored.Rounded.OpenInNew, null, modifier = Modifier.size(16.dp))
                                            }
                                        )
                                    }
                                }
                            )

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                MusicQuickCard(
                                    title = "Моя волна",
                                    subtitle = "Персональный поток",
                                    icon = Icons.Rounded.AutoAwesome,
                                    accent = Color(0xFFF59E0B),
                                    modifier = Modifier.weight(1f),
                                    onClick = { onPlayWaveMood("any") }
                                )
                                MusicQuickCard(
                                    title = "Мне нравится",
                                    subtitle = "Избранные треки",
                                    icon = Icons.Rounded.Favorite,
                                    accent = Color(0xFFEC4899),
                                    modifier = Modifier.weight(1f),
                                    onClick = onPlayLiked
                                )
                                MusicQuickCard(
                                    title = "Топ Чарт",
                                    subtitle = "Популярное сейчас",
                                    icon = Icons.AutoMirrored.Rounded.TrendingUp,
                                    accent = Color(0xFF22C55E),
                                    modifier = Modifier
                                        .weight(1f)
                                        .onPreviewKeyEvent { ev ->
                                            if (ev.type == KeyEventType.KeyDown && ev.key == Key.DirectionRight) {
                                                onSwitchToHome()
                                                true
                                            } else false
                                        },
                                    onClick = onPlayChart
                                )
                            }
                        }
                    }

                    // Wave Moods
                    item(key = "ym_moods") {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                text = "НАСТРОЕНИЕ ВОЛНЫ",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = palette.textSecondary,
                                modifier = Modifier.padding(horizontal = 24.dp)
                            )
                            LazyRow(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                contentPadding = PaddingValues(horizontal = 24.dp, vertical = 8.dp)
                            ) {
                                items(moods, key = { it.key }) { mood ->
                                    val active = snap.sourceType == "my_wave" && snap.waveMood == mood.key
                                    TvPill(
                                        text = mood.label,
                                        selected = active,
                                        badgeColor = mood.color,
                                        onClick = { onPlayWaveMood(mood.key) }
                                    )
                                }
                            }
                        }
                    }

                    // User Playlists (if signed in & available)
                    if (state.ymPlaylistsPreview.isNotEmpty()) {
                        item(key = "ym_playlists") {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                TvSectionHeader(
                                    title = "Плейлисты",
                                    subtitle = "Нажмите для мгновенного запуска",
                                    modifier = Modifier.padding(horizontal = 24.dp)
                                )
                                LazyRow(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    contentPadding = PaddingValues(horizontal = 24.dp, vertical = 8.dp)
                                ) {
                                    items(state.ymPlaylistsPreview, key = { "${it.uid}_${it.kind}" }) { pl ->
                                        TvCardContainer(
                                            modifier = Modifier.width(220.dp),
                                            onClick = { onPlayPlaylist(pl) },
                                            cornerRadius = 15.dp,
                                            contentPadding = PaddingValues(14.dp)
                                        ) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                                            ) {
                                                Box(
                                                    modifier = Modifier
                                                        .size(38.dp)
                                                        .clip(RoundedCornerShape(10.dp))
                                                        .background(palette.accent.copy(alpha = 0.16f)),
                                                    contentAlignment = Alignment.Center
                                                ) {
                                                    Icon(
                                                        imageVector = Icons.AutoMirrored.Rounded.QueueMusic,
                                                        contentDescription = null,
                                                        tint = palette.accent,
                                                        modifier = Modifier.size(20.dp)
                                                    )
                                                }
                                                Column(modifier = Modifier.weight(1f)) {
                                                    Text(
                                                        text = pl.title,
                                                        style = MaterialTheme.typography.titleSmall,
                                                        fontWeight = FontWeight.Bold,
                                                        color = palette.textPrimary,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                    Text(
                                                        text = if (pl.trackCount > 0) "${pl.trackCount} треков" else "Плейлист",
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = palette.textSecondary,
                                                        maxLines = 1
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // Active Queue Preview (minimal info: index, title, artist)
                    if (snap.queuePreview.isNotEmpty() && !isRadioPlaying) {
                        item(key = "ym_queue_header") {
                            TvSectionHeader(
                                title = "Плейлист / Очередь (${snap.queueSize})",
                                subtitle = "Минимальный список · подробности в полном аудиоплеере",
                                modifier = Modifier.padding(horizontal = 24.dp)
                            )
                        }
                        itemsIndexed(
                            snap.queuePreview.take(10),
                            key = { idx, item -> "q_${idx}_${item.id}" }
                        ) { idx, item ->
                            val isCurrent = tr?.id == item.id
                            val globalIdx = maxOf(0, snap.currentIndex) + idx
                            TvCardContainer(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 24.dp),
                                onClick = { onPlayQueueIndex(globalIdx) },
                                selected = isCurrent,
                                cornerRadius = 13.dp,
                                focusedScale = 1.02f,
                                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp)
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
                                        Icon(
                                            imageVector = if (isCurrent && snap.playing) Icons.Rounded.GraphicEq else Icons.Rounded.PlayArrow,
                                            contentDescription = null,
                                            tint = if (isCurrent) palette.accent else palette.textMuted,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Text(
                                            text = item.title,
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Medium,
                                            color = if (isCurrent) palette.accent else palette.textPrimary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = "— ${item.artists}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = palette.textSecondary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    if (item.durationMs > 0L) {
                                        Text(
                                            text = formatDurationMs(item.durationMs),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = palette.textMuted
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                "radio" -> {
                    item(key = "radio_header") {
                        TvSectionHeader(
                            title = "Онлайн-радиостанции",
                            subtitle = "Нажмите на станцию для запуска · подробный эфир в полном плеере",
                            modifier = Modifier.padding(horizontal = 24.dp),
                            trailing = {
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    TvActionButton(
                                        text = "Обновить",
                                        onClick = onRefreshRadioStations,
                                        tone = TvButtonTone.Secondary,
                                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                                        leading = {
                                            Icon(Icons.Rounded.Refresh, null, modifier = Modifier.size(16.dp))
                                        }
                                    )
                                    TvActionButton(
                                        text = "Все станции и поиск",
                                        onClick = onOpenRadioFull,
                                        tone = TvButtonTone.Primary,
                                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                                        leading = {
                                            Icon(Icons.AutoMirrored.Rounded.OpenInNew, null, modifier = Modifier.size(16.dp))
                                        }
                                    )
                                }
                            }
                        )
                    }

                    if (state.radioStationsPreview.isEmpty()) {
                        item(key = "radio_empty") {
                            TvCardContainer(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 24.dp),
                                onClick = onOpenRadioFull,
                                cornerRadius = 16.dp,
                                contentPadding = PaddingValues(20.dp)
                            ) {
                                Text(
                                    text = if (state.radioStationsLoading) {
                                        "Загружаем список радиостанций..."
                                    } else {
                                        "Список станций пуст или служба радио недоступна. Нажмите, чтобы открыть полный каталог Radio-Browser."
                                    },
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = palette.textSecondary
                                )
                            }
                        }
                    } else {
                        items(state.radioStationsPreview.chunked(2)) { pair ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 24.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                pair.forEachIndexed { colIdx, st ->
                                    val isCurrent = isRadioPlaying && tr?.id == "radio:${st.id}"
                                    TvCardContainer(
                                        modifier = Modifier
                                            .weight(1f)
                                            .then(
                                                if (colIdx == 1 || pair.size == 1) {
                                                    Modifier.onPreviewKeyEvent { ev ->
                                                        if (ev.type == KeyEventType.KeyDown && ev.key == Key.DirectionRight) {
                                                            onSwitchToHome()
                                                            true
                                                        } else false
                                                    }
                                                } else Modifier
                                            ),
                                        onClick = { onPlayRadioStation(st) },
                                        selected = isCurrent,
                                        cornerRadius = 14.dp,
                                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp)
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .size(38.dp)
                                                    .clip(CircleShape)
                                                    .background(
                                                        if (isCurrent) Color(0xFF38BDF8).copy(alpha = 0.24f)
                                                        else palette.surface2
                                                    ),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Icon(
                                                    imageVector = if (isCurrent && snap.playing) Icons.Rounded.GraphicEq else Icons.Rounded.Radio,
                                                    contentDescription = null,
                                                    tint = if (isCurrent) Color(0xFF38BDF8) else palette.textSecondary,
                                                    modifier = Modifier.size(18.dp)
                                                )
                                            }
                                            Column(modifier = Modifier.weight(1f)) {
                                                Row(
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                                ) {
                                                    if (st.favorite) {
                                                        Icon(
                                                            imageVector = Icons.Rounded.Star,
                                                            contentDescription = null,
                                                            tint = Color(0xFFFBBF24),
                                                            modifier = Modifier.size(14.dp)
                                                        )
                                                    }
                                                    Text(
                                                        text = st.name,
                                                        style = MaterialTheme.typography.titleSmall,
                                                        fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Medium,
                                                        color = if (isCurrent) Color(0xFF38BDF8) else palette.textPrimary,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                }
                                                Text(
                                                    text = buildString {
                                                        append(st.genre.ifBlank { "Эфир" })
                                                        if (st.bitrate > 0) append(" · ${st.bitrate} kbps")
                                                    },
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = palette.textSecondary,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                        }
                                    }
                                }
                                if (pair.size == 1) Spacer(Modifier.weight(1f))
                            }
                        }
                    }
                }

                "spotify" -> {
                    item(key = "spotify_hero") {
                        TvCardContainer(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 24.dp),
                            cornerRadius = 18.dp,
                            contentPadding = PaddingValues(20.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(18.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(60.dp)
                                        .clip(RoundedCornerShape(16.dp))
                                        .background(Color(0xFF22C55E).copy(alpha = 0.2f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.GraphicEq,
                                        contentDescription = "Spotify",
                                        tint = Color(0xFF22C55E),
                                        modifier = Modifier.size(32.dp)
                                    )
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "Spotify на OpenStation Max",
                                        style = MaterialTheme.typography.headlineSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = palette.textPrimary
                                    )
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        text = "Встроенный плеер Spotify Connect / Web с QR-настройкой и управлением с пульта и веб-пульта.",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = palette.textSecondary
                                    )
                                }
                            }

                            Spacer(Modifier.height(16.dp))

                            FlowRow(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                TvActionButton(
                                    text = "Открыть встроенный Spotify",
                                    onClick = onOpenSpotifyBuiltIn,
                                    tone = TvButtonTone.Primary,
                                    leading = {
                                        Icon(Icons.AutoMirrored.Rounded.OpenInNew, null, modifier = Modifier.size(18.dp))
                                    }
                                )
                                if (state.daemonMusicProvider != "spotify") {
                                    TvActionButton(
                                        text = "Сделать основным источником",
                                        onClick = onSetSpotifyDefaultProvider,
                                        tone = TvButtonTone.Secondary
                                    )
                                }
                                if (state.spotifyTvInstalled) {
                                    TvActionButton(
                                        text = "Запустить Spotify TV",
                                        onClick = onLaunchSpotifyTvApp,
                                        tone = TvButtonTone.Secondary
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Bottom Compact Player Bar -> transitions Down to Full Audio Player
        Surface(
            onClick = onOpenFullAudioPlayer,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 8.dp)
                .onPreviewKeyEvent { ev ->
                    if (ev.type == KeyEventType.KeyDown && ev.key == Key.DirectionDown) {
                        onOpenFullAudioPlayer()
                        true
                    } else false
                },
            shape = ClickableSurfaceDefaults.shape(shape = RoundedCornerShape(18.dp)),
            scale = ClickableSurfaceDefaults.scale(focusedScale = 1.02f),
            colors = ClickableSurfaceDefaults.colors(
                containerColor = palette.surface1,
                contentColor = palette.textPrimary,
                focusedContainerColor = palette.surface2,
                focusedContentColor = palette.textPrimary
            ),
            border = ClickableSurfaceDefaults.border(
                border = Border(BorderStroke(1.dp, palette.accent.copy(alpha = 0.5f))),
                focusedBorder = Border(BorderStroke(2.dp, palette.focusBorder))
            )
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Surface(
                        modifier = Modifier.size(48.dp),
                        shape = RoundedCornerShape(12.dp),
                        colors = androidx.tv.material3.SurfaceDefaults.colors(containerColor = palette.surface2)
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
                            isRadioPlaying -> {
                                Image(
                                    painter = painterResource(R.drawable.ic_radio_app),
                                    contentDescription = "Радио",
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .padding(8.dp)
                                )
                            }
                            else -> {
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .background(Brush.linearGradient(listOf(Color(0xFFF59E0B), Color(0xFFBE185D)))),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        painter = painterResource(R.drawable.ic_wave),
                                        contentDescription = null,
                                        tint = Color.White,
                                        modifier = Modifier.size(24.dp)
                                    )
                                }
                            }
                        }
                    }

                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = tr?.title ?: "Нет активного трека",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = palette.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = if (tr != null) {
                                "${snap.sourceLabel} · ${tr.artists}"
                            } else {
                                "Выберите подборку, радиостанцию или перейдите в полный аудиоплеер"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Spacer(Modifier.width(12.dp))

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (tr != null) {
                        val liked = tr.liked
                        Surface(
                            onClick = { onMusicAction("LIKE") },
                            modifier = Modifier.size(40.dp),
                            shape = ClickableSurfaceDefaults.shape(shape = CircleShape),
                            scale = ClickableSurfaceDefaults.scale(focusedScale = 1.08f),
                            colors = ClickableSurfaceDefaults.colors(
                                containerColor = if (liked) Color(0xFFF43F5E).copy(alpha = 0.22f) else palette.surface2,
                                contentColor = if (liked) Color(0xFFF43F5E) else palette.textPrimary,
                                focusedContainerColor = palette.surface3,
                                focusedContentColor = if (liked) Color(0xFFF43F5E) else palette.textPrimary
                            ),
                            border = ClickableSurfaceDefaults.border(
                                border = Border(
                                    BorderStroke(
                                        1.dp,
                                        if (liked) Color(0xFFF43F5E) else palette.border.copy(alpha = 0.7f)
                                    )
                                ),
                                focusedBorder = Border(BorderStroke(2.dp, palette.focusBorder))
                            )
                        ) {
                            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = if (liked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                                    contentDescription = "Нравится",
                                    tint = if (liked) Color(0xFFF43F5E) else palette.textPrimary,
                                    modifier = Modifier.size(19.dp)
                                )
                            }
                        }
                    }
                    TvActionButton(
                        text = if (snap.playing) "Пауза" else "Играть",
                        onClick = { onMusicAction("PLAY_PAUSE") },
                        tone = TvButtonTone.Secondary,
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                        leading = {
                            Icon(
                                imageVector = if (snap.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                contentDescription = null,
                                modifier = Modifier.size(17.dp)
                            )
                        }
                    )
                    TvPill(text = "Полный плеер ▼", selected = true)
                    Icon(
                        imageVector = Icons.Rounded.KeyboardArrowDown,
                        contentDescription = null,
                        tint = palette.accent,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun SourceSwitchChip(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    accent: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val palette = LocalOpenStationPalette.current
    Surface(
        onClick = onClick,
        modifier = modifier,
        shape = ClickableSurfaceDefaults.shape(shape = RoundedCornerShape(14.dp)),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.05f),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = if (selected) accent.copy(alpha = 0.22f) else palette.surface1,
            contentColor = if (selected) palette.textPrimary else palette.textSecondary,
            focusedContainerColor = if (selected) accent.copy(alpha = 0.34f) else palette.surface2,
            focusedContentColor = palette.textPrimary
        ),
        border = ClickableSurfaceDefaults.border(
            border = Border(BorderStroke(1.dp, if (selected) accent else palette.border)),
            focusedBorder = Border(BorderStroke(2.dp, palette.focusBorder))
        )
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (selected) accent else palette.textSecondary,
                modifier = Modifier.size(18.dp)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
            )
        }
    }
}

@Composable
private fun MusicQuickCard(
    title: String,
    subtitle: String,
    icon: ImageVector,
    accent: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val palette = LocalOpenStationPalette.current
    Surface(
        onClick = onClick,
        modifier = modifier.height(86.dp),
        shape = ClickableSurfaceDefaults.shape(shape = RoundedCornerShape(16.dp)),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.05f),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = palette.surface1,
            contentColor = palette.textPrimary,
            focusedContainerColor = palette.surface2,
            focusedContentColor = palette.textPrimary
        ),
        border = ClickableSurfaceDefaults.border(
            border = Border(BorderStroke(1.dp, accent.copy(alpha = 0.45f))),
            focusedBorder = Border(BorderStroke(2.dp, palette.focusBorder))
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(accent.copy(alpha = 0.22f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = accent,
                    modifier = Modifier.size(22.dp)
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = palette.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}
