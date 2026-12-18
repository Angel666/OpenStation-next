package com.openstation.launcher

import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import com.openstation.launcher.music.YandexMusicPlayer
import com.openstation.launcher.music.YmPlayerSnapshot
import com.openstation.launcher.ui.components.MiniSpectrumCanvas
import com.openstation.launcher.ui.components.TvActionButton
import com.openstation.launcher.ui.components.TvButtonTone
import com.openstation.launcher.ui.components.TvCardContainer
import com.openstation.launcher.ui.components.TvPill
import com.openstation.launcher.ui.components.TvScreenBackground
import com.openstation.launcher.ui.components.TvTextInputField
import com.openstation.launcher.ui.overlay.LiveOrbState
import com.openstation.launcher.ui.theme.LiquidGlassKit
import com.openstation.launcher.ui.theme.LocalOpenStationPalette
import com.openstation.launcher.ui.theme.OpenStationTvTheme
import com.openstation.launcher.util.LocalNetworkAddress
import com.openstation.launcher.util.registerReceiverCompat
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException

class RadioActivity : ComponentActivity() {

    companion object {
        private const val API_BASE = "http://127.0.0.1:8080"
    }

    private data class StationItem(
        val id: String,
        val name: String,
        val genre: String,
        val url: String,
        val codec: String,
        val bitrate: Int,
        val custom: Boolean,
        val favorite: Boolean,
        val country: String = ""
    )

    private data class FilterDef(val key: String, val label: String)

    private val filters = listOf(
        FilterDef("all", "Все"),
        FilterDef("fav", "Избранное"),
        FilterDef("Поп", "Поп"),
        FilterDef("Рок", "Рок"),
        FilterDef("Электроника", "Электроника"),
        FilterDef("Джаз", "Джаз"),
        FilterDef("Чилл", "Чилл"),
        FilterDef("Ретро", "Ретро"),
        FilterDef("Шансон", "Шансон"),
        FilterDef("Новости", "Новости"),
        FilterDef("Свои", "Свои"),
        FilterDef("online", "Поиск в мире")
    )

    private val handler = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()

    private var activeFilter by mutableStateOf("all")
    private var allStations by mutableStateOf<List<StationItem>>(emptyList())
    private var onlineStations by mutableStateOf<List<StationItem>>(emptyList())
    private var searchQuery by mutableStateOf("")
    private var listStatusText by mutableStateOf("Загрузка списка станций...")
    private var lastSnapshot by mutableStateOf(YmPlayerSnapshot())

    private val stateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val raw = intent?.getStringExtra(YandexMusicPlayer.EXTRA_SNAPSHOT_JSON) ?: return
            try {
                val snap = YmPlayerSnapshot.fromJson(JSONObject(raw))
                if (snap.sourceType == "radio") {
                    lastSnapshot = snap
                }
            } catch (_: Throwable) {
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        StationAudioService.ensureStarted(this)
        LiquidGlassKit.ensureInitialized(this)

        setContent {
            OpenStationTvTheme {
                RadioTvScreen()
            }
        }

        try {
            registerReceiverCompat(stateReceiver, IntentFilter(YandexMusicPlayer.ACTION_MUSIC_STATE), exported = false)
        } catch (_: Throwable) {
        }

        val svc = StationAudioService.instance
        if (svc != null && svc.radioPlayer.isActiveOwner()) {
            val snap = svc.radioPlayer.getSnapshot()
            if (snap.sourceType == "radio") lastSnapshot = snap
        }
        loadRadioState()
    }

    override fun onResume() {
        super.onResume()
        StationAudioService.setRadioForegroundState(true)
        val svc = StationAudioService.instance
        if (svc != null && svc.radioPlayer.isActiveOwner()) {
            val snap = svc.radioPlayer.getSnapshot()
            if (snap.sourceType == "radio") lastSnapshot = snap
        }
        loadRadioState()
    }

    override fun onPause() {
        StationAudioService.setRadioForegroundState(false)
        super.onPause()
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        try {
            unregisterReceiver(stateReceiver)
        } catch (_: Throwable) {
        }
        worker.shutdownNow()
        super.onDestroy()
    }

    @SuppressLint("RestrictedApi")
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
            when (event.keyCode) {
                KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,
                KeyEvent.KEYCODE_MEDIA_PLAY,
                KeyEvent.KEYCODE_MEDIA_PAUSE -> {
                    sendRadioCommand("toggle")
                    return true
                }
                KeyEvent.KEYCODE_MEDIA_NEXT,
                KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> {
                    sendRadioCommand("next")
                    return true
                }
                KeyEvent.KEYCODE_MEDIA_PREVIOUS,
                KeyEvent.KEYCODE_MEDIA_REWIND -> {
                    sendRadioCommand("prev")
                    return true
                }
                KeyEvent.KEYCODE_MEDIA_STOP -> {
                    sendRadioCommand("stop")
                    return true
                }
            }
        }
        return super.dispatchKeyEvent(event)
    }

    private fun submitIo(block: () -> Unit) {
        if (isFinishing || isDestroyed) return
        try {
            worker.execute { block() }
        } catch (_: RejectedExecutionException) {
        }
    }

    private fun visibleStationsFor(
        filter: String,
        all: List<StationItem>,
        online: List<StationItem>
    ): List<StationItem> = when (filter) {
        "all" -> all
        "fav" -> all.filter { it.favorite }
        "online" -> online
        else -> all.filter { it.genre.equals(filter, ignoreCase = true) }
    }

    @OptIn(ExperimentalComposeUiApi::class)
    @Composable
    private fun RadioTvScreen() {
        val palette = LocalOpenStationPalette.current
        val visibleStations = remember(activeFilter, allStations, onlineStations) {
            visibleStationsFor(activeFilter, allStations, onlineStations)
        }
        val playFocusRequester = remember { FocusRequester() }
        LaunchedEffect(Unit) {
            runCatching { playFocusRequester.requestFocus() }
        }

        val ip = remember { LocalNetworkAddress.find(this@RadioActivity).ifBlank { "station-max.local" } }
        val isRadioSource = lastSnapshot.sourceType == "radio"
        val tr = if (isRadioSource) lastSnapshot.currentTrack else null
        val isPlaying = isRadioSource && lastSnapshot.playing
        val isBuffering = isRadioSource && lastSnapshot.buffering
        val hasError = isRadioSource && lastSnapshot.lastError.isNotBlank()
        val liked = tr?.liked ?: false

        val statusLabel = when {
            hasError -> "Ошибка"
            isBuffering -> "Буферизация..."
            isPlaying -> "В эфире"
            isRadioSource && lastSnapshot.paused -> "Пауза"
            else -> "Готово"
        }
        val statusColor = when {
            hasError -> palette.danger
            isPlaying -> palette.success
            isBuffering -> palette.warning
            else -> palette.textSecondary
        }

        TvScreenBackground {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 48.dp, vertical = 24.dp)
            ) {
                // Top navigation bar
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 18.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        TvPill(
                            text = "Яндекс Музыка",
                            selected = false,
                            onClick = { openMusicProvider("yandex") }
                        )
                        TvPill(
                            text = "Spotify",
                            selected = false,
                            onClick = { openMusicProvider("spotify") }
                        )
                        TvPill(
                            text = "Радио",
                            selected = true,
                            badgeColor = palette.secondaryAccent,
                            onClick = { loadRadioState() }
                        )
                    }

                    TvActionButton(
                        text = "Домой",
                        tone = TvButtonTone.Ghost,
                        onClick = { finish() },
                        leading = {
                            Icon(
                                imageVector = Icons.Rounded.Home,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    )
                }

                // Two-column TV workspace
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(20.dp)
                ) {
                    // Left Hero Player Card
                    TvCardContainer(
                        modifier = Modifier
                            .weight(0.40f)
                            .fillMaxHeight(),
                        cornerRadius = 22.dp,
                        contentPadding = PaddingValues(horizontal = 22.dp, vertical = 18.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                TvPill(
                                    text = "РАДИО ЭФИР",
                                    selected = true,
                                    badgeColor = palette.secondaryAccent
                                )
                                TvPill(
                                    text = (if (isRadioSource) lastSnapshot.codecLabel else "").ifBlank { "LIVE" }.uppercase(Locale.US),
                                    selected = false
                                )
                            }
                            TvPill(
                                text = statusLabel,
                                selected = false,
                                badgeColor = statusColor
                            )
                        }

                        Spacer(Modifier.height(12.dp))

                        // Station visual medallion
                        Box(
                            modifier = Modifier.fillMaxWidth(),
                            contentAlignment = Alignment.Center
                        ) {
                            val infiniteTransition = rememberInfiniteTransition(label = "radioPulse")
                            val pulseAlpha by infiniteTransition.animateFloat(
                                initialValue = 1f,
                                targetValue = 0.65f,
                                animationSpec = infiniteRepeatable(
                                    animation = tween(1100),
                                    repeatMode = RepeatMode.Reverse
                                ),
                                label = "pulseAlpha"
                            )
                            Surface(
                                shape = CircleShape,
                                colors = androidx.tv.material3.SurfaceDefaults.colors(
                                    containerColor = palette.surface2
                                ),
                                border = Border(
                                    BorderStroke(
                                        1.dp,
                                        if (isPlaying) palette.secondaryAccent.copy(alpha = 0.7f) else palette.border
                                    )
                                ),
                                modifier = Modifier
                                    .size(108.dp)
                                    .alpha(if (isPlaying) pulseAlpha else 1f)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Image(
                                        painter = painterResource(id = R.drawable.ic_radio_app),
                                        contentDescription = null,
                                        modifier = Modifier.size(68.dp)
                                    )
                                }
                            }
                        }

                        Spacer(Modifier.height(10.dp))

                        // Live mini spectrum
                        Box(
                            modifier = Modifier.fillMaxWidth(),
                            contentAlignment = Alignment.Center
                        ) {
                            MiniSpectrumCanvas(
                                bands = LiveOrbState.rawBands,
                                active = isPlaying,
                                accentColor = palette.secondaryAccent,
                                modifier = Modifier
                                    .width(120.dp)
                                    .height(20.dp)
                            )
                        }

                        Spacer(Modifier.height(10.dp))

                        Text(
                            text = if (isRadioSource) lastSnapshot.sourceLabel.ifBlank { "Интернет-радио" } else "Интернет-радио",
                            style = MaterialTheme.typography.headlineMedium,
                            color = palette.textPrimary,
                            textAlign = TextAlign.Center,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = when {
                                hasError -> lastSnapshot.lastError
                                isBuffering -> "Подключение к потоку..."
                                tr != null && tr.title.isNotBlank() -> tr.title
                                else -> "Выберите станцию справа"
                            },
                            style = MaterialTheme.typography.titleMedium,
                            color = if (hasError) palette.danger else palette.secondaryAccent,
                            textAlign = TextAlign.Center,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = when {
                                tr != null && tr.artists.isNotBlank() -> tr.artists
                                isRadioSource && lastSnapshot.waveMood.isNotBlank() && !lastSnapshot.waveMood.equals("any", ignoreCase = true) ->
                                    lastSnapshot.waveMood
                                else -> "Русское и мировое онлайн-радио"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.textSecondary,
                            textAlign = TextAlign.Center,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.fillMaxWidth()
                        )

                        Spacer(Modifier.height(14.dp))

                        // Transport controls
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioIconButton(
                                icon = Icons.Rounded.SkipPrevious,
                                contentDescription = "Предыдущая",
                                size = 46.dp,
                                onClick = { sendRadioCommand("prev") }
                            )
                            RadioIconButton(
                                icon = when {
                                    isBuffering -> Icons.Rounded.Refresh
                                    isPlaying -> Icons.Rounded.Pause
                                    else -> Icons.Rounded.PlayArrow
                                },
                                contentDescription = if (isPlaying) "Пауза" else "Играть",
                                size = 60.dp,
                                primary = true,
                                modifier = Modifier.focusRequester(playFocusRequester),
                                onClick = { sendRadioCommand("toggle") }
                            )
                            RadioIconButton(
                                icon = Icons.Rounded.SkipNext,
                                contentDescription = "Следующая",
                                size = 46.dp,
                                onClick = { sendRadioCommand("next") }
                            )
                            RadioIconButton(
                                icon = Icons.Rounded.Stop,
                                contentDescription = "Стоп",
                                size = 44.dp,
                                onClick = { sendRadioCommand("stop") }
                            )
                            RadioIconButton(
                                icon = if (liked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                                contentDescription = "Избранное",
                                size = 44.dp,
                                iconTint = if (liked) Color(0xFFFB7185) else palette.textPrimary,
                                onClick = { toggleActiveFavorite() }
                            )
                        }

                        Spacer(Modifier.weight(1f))

                        Text(
                            text = "Голосом: «Алиса, включи радио Маяк»\nДобавить URL: http://$ip:8080",
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.textMuted,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    // Right Station Browser Card
                    TvCardContainer(
                        modifier = Modifier
                            .weight(0.60f)
                            .fillMaxHeight(),
                        cornerRadius = 22.dp,
                        contentPadding = PaddingValues(20.dp)
                    ) {
                        LazyRow(
                            modifier = Modifier
                                .fillMaxWidth()
                                .focusRestorer(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            contentPadding = PaddingValues(vertical = 2.dp)
                        ) {
                            items(filters, key = { it.key }) { filter ->
                                TvPill(
                                    text = filter.label,
                                    selected = (activeFilter == filter.key),
                                    onClick = { selectFilter(filter.key) }
                                )
                            }
                        }

                        if (activeFilter == "online") {
                            Spacer(Modifier.height(12.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                TvTextInputField(
                                    value = searchQuery,
                                    onValueChange = { searchQuery = it },
                                    placeholder = "Название станции или жанр (напр. jazz, рекорд, маяк)...",
                                    onSubmit = { runOnlineSearch() },
                                    imeAction = ImeAction.Search,
                                    modifier = Modifier.weight(1f)
                                )
                                TvActionButton(
                                    text = "Найти",
                                    tone = TvButtonTone.Primary,
                                    onClick = { runOnlineSearch() },
                                    leading = {
                                        Icon(
                                            imageVector = Icons.Rounded.Search,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                )
                            }
                        }

                        Spacer(Modifier.height(12.dp))

                        Text(
                            text = when {
                                listStatusText.startsWith("Нет связи") ||
                                    listStatusText.startsWith("Ошибка") ||
                                    listStatusText.startsWith("Поиск") ||
                                    listStatusText.startsWith("Загрузка") -> listStatusText
                                activeFilter == "online" -> if (visibleStations.isEmpty()) {
                                    "Введите запрос для поиска в Radio-Browser"
                                } else {
                                    "Найдено в мире: ${visibleStations.size}"
                                }
                                visibleStations.isEmpty() -> "В этой категории пока нет станций"
                                else -> "Станций: ${visibleStations.size}"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.textSecondary
                        )

                        Spacer(Modifier.height(10.dp))

                        LazyColumn(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            contentPadding = PaddingValues(bottom = 6.dp)
                        ) {
                            items(
                                items = visibleStations,
                                key = { "${it.id}_${it.url}" }
                            ) { st ->
                                val activeTid = "radio:${st.id}"
                                val isCurrent = (lastSnapshot.sourceType == "radio" && tr?.id == activeTid)
                                val isOnlineSearch = (activeFilter == "online")
                                RadioStationRow(
                                    station = st,
                                    isCurrent = isCurrent,
                                    isPlaying = isCurrent && isPlaying,
                                    isOnlineSearch = isOnlineSearch,
                                    onPlay = { playStationItem(st) },
                                    onToggleFavorite = {
                                        toggleFavoriteStation(st, addIfOnline = isOnlineSearch)
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    @Composable
    private fun RadioIconButton(
        icon: ImageVector,
        contentDescription: String,
        size: Dp,
        modifier: Modifier = Modifier,
        primary: Boolean = false,
        iconTint: Color? = null,
        onClick: () -> Unit
    ) {
        val palette = LocalOpenStationPalette.current
        Surface(
            onClick = onClick,
            modifier = modifier.size(size),
            shape = ClickableSurfaceDefaults.shape(shape = CircleShape),
            scale = ClickableSurfaceDefaults.scale(focusedScale = 1.08f),
            colors = ClickableSurfaceDefaults.colors(
                containerColor = if (primary) palette.accent else palette.surface2,
                contentColor = if (primary) Color(0xFF07111F) else (iconTint ?: palette.textPrimary),
                focusedContainerColor = if (primary) Color(0xFFF8FAFC) else palette.surface3,
                focusedContentColor = if (primary) Color(0xFF07111F) else (iconTint ?: palette.textPrimary)
            ),
            border = ClickableSurfaceDefaults.border(
                border = Border(BorderStroke(1.dp, palette.border)),
                focusedBorder = Border(BorderStroke(2.dp, palette.focusBorder))
            )
        ) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = contentDescription,
                    modifier = Modifier.size(if (primary) 28.dp else 21.dp)
                )
            }
        }
    }

    @Composable
    private fun RadioStationRow(
        station: StationItem,
        isCurrent: Boolean,
        isPlaying: Boolean,
        isOnlineSearch: Boolean,
        onPlay: () -> Unit,
        onToggleFavorite: () -> Unit
    ) {
        val palette = LocalOpenStationPalette.current
        val subParts = remember(station, isCurrent, isPlaying) {
            buildList {
                if (station.genre.isNotBlank()) add(station.genre)
                if (station.codec.isNotBlank()) {
                    add(if (station.bitrate > 0) "${station.codec} ${station.bitrate} kbps" else station.codec)
                }
                if (station.country.isNotBlank()) add(station.country)
                if (isPlaying) add("В ЭФИРЕ")
            }.joinToString(" · ")
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Surface(
                onClick = onPlay,
                modifier = Modifier.weight(1f),
                shape = ClickableSurfaceDefaults.shape(shape = RoundedCornerShape(14.dp)),
                scale = ClickableSurfaceDefaults.scale(focusedScale = 1.02f),
                colors = ClickableSurfaceDefaults.colors(
                    containerColor = if (isCurrent) palette.accent.copy(alpha = 0.16f) else palette.surface2,
                    contentColor = palette.textPrimary,
                    focusedContainerColor = palette.surface3,
                    focusedContentColor = palette.textPrimary
                ),
                border = ClickableSurfaceDefaults.border(
                    border = Border(
                        BorderStroke(
                            1.dp,
                            if (isCurrent) palette.accent.copy(alpha = 0.85f) else palette.border.copy(alpha = 0.7f)
                        )
                    ),
                    focusedBorder = Border(BorderStroke(2.dp, palette.focusBorder))
                )
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(
                                if (isCurrent) palette.accent.copy(alpha = 0.25f) else palette.surface1
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = if (isPlaying) Icons.Rounded.Radio else Icons.Rounded.PlayArrow,
                            contentDescription = null,
                            tint = if (isCurrent) palette.accent else palette.textSecondary,
                            modifier = Modifier.size(18.dp)
                        )
                    }

                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = (if (station.favorite) "★ " else "") + station.name,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Medium,
                            color = if (isCurrent) palette.secondaryAccent else palette.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (subParts.isNotBlank()) {
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = subParts,
                                style = MaterialTheme.typography.bodySmall,
                                color = if (isCurrent) palette.secondaryAccent.copy(alpha = 0.85f) else palette.textSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }

            Surface(
                onClick = onToggleFavorite,
                shape = ClickableSurfaceDefaults.shape(shape = RoundedCornerShape(14.dp)),
                scale = ClickableSurfaceDefaults.scale(focusedScale = 1.05f),
                colors = ClickableSurfaceDefaults.colors(
                    containerColor = palette.surface2,
                    contentColor = if (station.favorite || isOnlineSearch) palette.warning else palette.textSecondary,
                    focusedContainerColor = palette.surface3,
                    focusedContentColor = palette.textPrimary
                ),
                border = ClickableSurfaceDefaults.border(
                    border = Border(BorderStroke(1.dp, palette.border.copy(alpha = 0.7f))),
                    focusedBorder = Border(BorderStroke(2.dp, palette.focusBorder))
                )
            ) {
                Box(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 14.dp),
                    contentAlignment = Alignment.Center
                ) {
                    if (isOnlineSearch) {
                        Text(
                            text = "+ В мои",
                            style = MaterialTheme.typography.labelMedium,
                            color = palette.warning
                        )
                    } else {
                        Icon(
                            imageVector = if (station.favorite) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                            contentDescription = if (station.favorite) "Убрать из избранного" else "В избранное",
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }
        }
    }

    private fun openMusicProvider(provider: String) {
        try {
            startActivity(Intent(this, YandexMusicActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                putExtra("provider", provider)
            })
            finish()
        } catch (t: Throwable) {
            Toast.makeText(this, "Не удалось открыть: ${t.message}", Toast.LENGTH_SHORT).show()
        }
    }

    private fun selectFilter(key: String) {
        activeFilter = key
        listStatusText = ""
        if (key == "online" && onlineStations.isEmpty()) {
            runOnlineSearch()
        }
    }

    private fun parseStationsArray(arr: JSONArray?): List<StationItem> {
        if (arr == null) return emptyList()
        val list = ArrayList<StationItem>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val url = o.optString("url", "")
            val name = o.optString("name", "")
            if (url.isBlank() || name.isBlank()) continue
            list.add(
                StationItem(
                    id = o.optString("id", ""),
                    name = name,
                    genre = o.optString("genre", "Эфир"),
                    url = url,
                    codec = o.optString("codec", "STREAM"),
                    bitrate = o.optInt("bitrate", 0),
                    custom = o.optBoolean("custom", false),
                    favorite = o.optBoolean("favorite", false),
                    country = o.optString("country", "")
                )
            )
        }
        return list
    }

    private fun loadRadioState() {
        submitIo {
            try {
                val resp = httpJson("$API_BASE/api/radio/state", method = "GET", body = null)
                val list = parseStationsArray(resp.optJSONArray("stations"))
                val musicObj = resp.optJSONObject("music")
                handler.post {
                    if (isFinishing || isDestroyed) return@post
                    allStations = list
                    listStatusText = ""
                    if (musicObj != null && musicObj.optString("sourceType") == "radio") {
                        lastSnapshot = YmPlayerSnapshot.fromJson(musicObj)
                    }
                }
            } catch (_: Throwable) {
                handler.post {
                    if (!isFinishing && !isDestroyed) {
                        listStatusText = "Нет связи с сервисом радио"
                    }
                }
            }
        }
    }

    private fun runOnlineSearch() {
        val q = searchQuery.trim()
        listStatusText = "Поиск в Radio-Browser..."
        submitIo {
            try {
                val enc = URLEncoder.encode(q, "UTF-8")
                val resp = httpJson("$API_BASE/api/radio/search?q=$enc&limit=30", method = "GET", body = null)
                val list = parseStationsArray(resp.optJSONArray("stations"))
                handler.post {
                    if (isFinishing || isDestroyed) return@post
                    onlineStations = list
                    listStatusText = ""
                }
            } catch (t: Throwable) {
                handler.post {
                    if (!isFinishing && !isDestroyed) {
                        listStatusText = "Ошибка поиска: ${t.message}"
                    }
                }
            }
        }
    }

    private fun playStationItem(st: StationItem) {
        val payload = JSONObject()
            .put("id", st.id)
            .put("url", st.url)
            .put("name", st.name)
            .put("genre", st.genre)
        submitIo {
            try {
                httpJson("$API_BASE/api/radio/play", method = "POST", body = payload.toString())
            } catch (t: Throwable) {
                handler.post {
                    Toast.makeText(this, "Не удалось запустить радио: ${t.message}", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    private fun sendRadioCommand(action: String) {
        submitIo {
            try {
                httpJson("$API_BASE/api/radio/command", method = "POST", body = JSONObject().put("action", action).toString())
            } catch (_: Throwable) {
            }
        }
    }

    private fun toggleFavoriteStation(st: StationItem, addIfOnline: Boolean) {
        submitIo {
            try {
                val body = if (addIfOnline) {
                    JSONObject()
                        .put("action", "add")
                        .put("name", st.name)
                        .put("url", st.url)
                        .put("genre", st.genre)
                        .put("codec", st.codec)
                        .put("bitrate", st.bitrate)
                        .put("favorite", true)
                } else {
                    JSONObject()
                        .put("action", "favorite")
                        .put("id", st.id)
                        .put("favorite", !st.favorite)
                }
                val resp = httpJson("$API_BASE/api/radio/stations", method = "POST", body = body.toString())
                val updated = parseStationsArray(resp.optJSONArray("stations"))
                val nextFav = if (addIfOnline) true else !st.favorite
                StationAudioService.instance?.radioPlayer?.updateFavoriteState(st.id, nextFav)
                handler.post {
                    if (isFinishing || isDestroyed) return@post
                    allStations = updated
                    Toast.makeText(
                        this,
                        if (nextFav) "Добавлено в избранное: ${st.name}" else "Убрано из избранного",
                        Toast.LENGTH_SHORT
                    ).show()
                }
            } catch (t: Throwable) {
                handler.post {
                    Toast.makeText(this, "Ошибка: ${t.message}", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    private fun toggleActiveFavorite() {
        val tid = lastSnapshot.currentTrack?.id ?: ""
        val sid = if (tid.startsWith("radio:")) tid.removePrefix("radio:") else ""
        val st = allStations.firstOrNull { it.id == sid } ?: onlineStations.firstOrNull { it.id == sid }
        if (st != null) {
            toggleFavoriteStation(st, addIfOnline = !allStations.any { it.id == st.id })
        } else if (allStations.isNotEmpty()) {
            sendRadioCommand("toggle")
        }
    }

    private fun httpJson(urlStr: String, method: String, body: String?): JSONObject {
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 4000
            readTimeout = 8000
            if (body != null) {
                doOutput = true
                setRequestProperty("Content-Type", "application/json")
            }
        }
        try {
            if (body != null) {
                conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            }
            val stream = if (conn.responseCode in 200..299) conn.inputStream else conn.errorStream
            val txt = stream?.bufferedReader()?.use { it.readText() } ?: "{}"
            return JSONObject(txt)
        } finally {
            conn.disconnect()
        }
    }
}
