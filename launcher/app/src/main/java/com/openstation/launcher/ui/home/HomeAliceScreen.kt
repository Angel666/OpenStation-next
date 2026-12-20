package com.openstation.launcher.ui.home

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AcUnit
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.LiveTv
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RssFeed
import androidx.compose.material.icons.rounded.SettingsRemote
import androidx.compose.material.icons.rounded.Thunderstorm
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.WaterDrop
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import com.openstation.launcher.station.HomeRssPolicy
import com.openstation.launcher.station.TvChannelShelf
import com.openstation.launcher.station.TvChannelsRepository
import com.openstation.launcher.station.TvRecommendationItem
import com.openstation.launcher.station.TvRecommendationKind
import com.openstation.launcher.ui.components.AliceOrbCanvas
import com.openstation.launcher.ui.components.HomeEqWidget
import com.openstation.launcher.ui.components.TvActionButton
import com.openstation.launcher.ui.components.TvButtonTone
import com.openstation.launcher.ui.components.TvCardContainer
import com.openstation.launcher.ui.components.TvPill
import com.openstation.launcher.ui.components.TvSectionHeader
import com.openstation.launcher.ui.components.rememberDrawableBitmap
import com.openstation.launcher.ui.components.rememberUrlImageBitmap
import com.openstation.launcher.ui.theme.LocalOpenStationPalette

@Composable
fun HomeAliceScreen(
    state: HomeUiState,
    firstFocusRequester: FocusRequester,
    animateOrb: Boolean,
    onTriggerAlice: () -> Unit,
    onOpenAllApps: () -> Unit,
    onOpenChannelSettings: () -> Unit,
    onOpenTimers: () -> Unit,
    onOpenAssistantTab: () -> Unit,
    onLaunchApp: (HomeAppEntry) -> Unit,
    onOpenAppContextMenu: (HomeAppEntry) -> Unit,
    onLaunchRecommendation: (TvRecommendationItem) -> Unit,
    onOpenChannelLink: (TvChannelShelf) -> Unit,
    onSwitchPage: (Int) -> Unit,
    onCycleEqPreset: () -> Unit,
    onStepEqChannel: (Int, Int) -> Unit,
    onEqAdjustingChanged: (Boolean) -> Unit,
    onToggleBt: () -> Unit,
    onOpenWeather: () -> Unit,
    onOpenRssReader: () -> Unit,
    onFindRemote: () -> Unit
) {
    val palette = LocalOpenStationPalette.current
    val listState = rememberLazyListState()

    val favoriteApps = remember(state.apps, state.favoriteAppPkgs) {
        val favs = state.apps.filter { it.pkg in state.favoriteAppPkgs }
        if (favs.isNotEmpty()) favs else state.apps.take(8)
    }
    val visibleChannelShelves = remember(state.tvChannelShelves) {
        state.tvChannelShelves.filter { it.enabled && it.items.isNotEmpty() }
    }
    val appEntriesByPkg = remember(state.apps) {
        state.apps.associateBy { it.pkg }
    }
    val hasExtraWidgets = state.widgets.eq || state.widgets.bt || state.widgets.remote
    val rssTickerFocusRequester = remember { FocusRequester() }
    val firstWidgetFocusRequester = remember { FocusRequester() }
    val shelfFirstFocusRequesters = remember(visibleChannelShelves.map { it.key }) {
        visibleChannelShelves.associate { it.key to FocusRequester() }
    }
    val favFirstFocusRequester = remember { FocusRequester() }
    val firstBelowTickerFocus = when {
        hasExtraWidgets -> firstWidgetFocusRequester
        visibleChannelShelves.isNotEmpty() -> shelfFirstFocusRequesters[visibleChannelShelves.first().key]
        else -> favFirstFocusRequester
    }
    val firstBelowHeroFocus = if (state.rssEnabled) rssTickerFocusRequester else firstBelowTickerFocus

    LaunchedEffect(state.currentPage, state.subScreen, state.activeModal) {
        if (state.currentPage == 0 && state.subScreen == HomeSubScreen.NONE && state.activeModal == HomeModal.NONE) {
            listState.scrollToItem(0)
            runCatching { firstFocusRequester.requestFocus() }
        }
    }

    val effName = state.assistantName.ifBlank { "Алиса" }
    val assistantActive = state.startupShowActive || state.assistantState != "idle"

    val clockShadow = remember {
        Shadow(color = Color(0xA6000000), offset = Offset(0f, 2f), blurRadius = 10f)
    }
    val softShadow = remember {
        Shadow(color = Color(0x8C000000), offset = Offset(0f, 1f), blurRadius = 6f)
    }

    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(top = 8.dp, bottom = 36.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp)
    ) {
        // 1. Hero Header: Clock, Date & Weather directly on wallpaper (no backdrop card)
        item(key = "hero_header") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 28.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(20.dp)
            ) {
                // Left: Large Clock + Date directly over wallpaper
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = state.topClock,
                        style = MaterialTheme.typography.displayLarge.copy(
                            fontSize = 54.sp,
                            lineHeight = 58.sp,
                            shadow = clockShadow
                        ),
                        fontWeight = FontWeight.Bold,
                        color = palette.textPrimary,
                        maxLines = 1
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = state.fullDate.ifBlank { state.topDate },
                        style = MaterialTheme.typography.titleMedium.copy(shadow = softShadow),
                        color = palette.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (assistantActive) {
                        Spacer(Modifier.height(10.dp))
                        Surface(
                            onClick = onTriggerAlice,
                            onLongClick = onOpenAssistantTab,
                            shape = ClickableSurfaceDefaults.shape(shape = RoundedCornerShape(999.dp)),
                            colors = ClickableSurfaceDefaults.colors(
                                containerColor = palette.accent.copy(alpha = 0.22f),
                                contentColor = palette.textPrimary,
                                focusedContainerColor = palette.surface3,
                                focusedContentColor = palette.textPrimary
                            ),
                            border = ClickableSurfaceDefaults.border(
                                border = Border(BorderStroke(1.dp, palette.accent.copy(alpha = 0.65f))),
                                focusedBorder = Border(BorderStroke(2.dp, palette.focusBorder))
                            )
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                AliceOrbCanvas(
                                    modifier = Modifier.size(24.dp),
                                    animate = animateOrb
                                )
                                Text(
                                    text = state.orbDisplayText.ifBlank { "$effName активна..." },
                                    style = MaterialTheme.typography.labelLarge,
                                    color = palette.textPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }

                // Right: Ringing alarm (only when ringing) + Weather directly over wallpaper
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    if (state.ringingAlarmIsTimer != null) {
                        TvActionButton(
                            text = if (state.ringingAlarmIsTimer) "Сработал таймер!" else "Звонит будильник!",
                            onClick = onOpenTimers,
                            tone = TvButtonTone.Danger,
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                            leading = {
                                Icon(
                                    imageVector = Icons.Rounded.NotificationsActive,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        )
                    }

                    val weatherSign = if (state.weatherValid && state.weatherTemp > 0) "+" else ""
                    val weatherTempTxt = if (state.weatherValid) "$weatherSign${state.weatherTemp}°" else "--°"
                    val weatherCityTxt = if (state.weatherValid && state.weatherCity.isNotBlank()) {
                        state.weatherCity
                    } else {
                        "Погода"
                    }
                    val weatherDescTxt = if (state.weatherValid) {
                        state.weatherConditionText.ifBlank { "Обновлено" }
                    } else {
                        "Спросите «$effName, какая погода?»"
                    }

                    val weatherKind = if (state.weatherValid) {
                        com.openstation.launcher.station.ScreensaverScenes.weatherIconKind(state.weatherCondition)
                    } else {
                        com.openstation.launcher.station.ScreensaverScenes.WeatherIconKind.CLOUD
                    }
                    val weatherIcon = when (weatherKind) {
                        com.openstation.launcher.station.ScreensaverScenes.WeatherIconKind.SUN -> Icons.Rounded.WbSunny
                        com.openstation.launcher.station.ScreensaverScenes.WeatherIconKind.RAIN -> Icons.Rounded.WaterDrop
                        com.openstation.launcher.station.ScreensaverScenes.WeatherIconKind.THUNDER -> Icons.Rounded.Thunderstorm
                        com.openstation.launcher.station.ScreensaverScenes.WeatherIconKind.SNOW -> Icons.Rounded.AcUnit
                        else -> Icons.Rounded.Cloud
                    }

                    Surface(
                        onClick = onOpenWeather,
                        modifier = Modifier
                            .widthIn(min = 190.dp, max = 300.dp)
                            .focusRequester(firstFocusRequester)
                            .onPreviewKeyEvent { ev ->
                                if (ev.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                                when {
                                    ev.key == Key.DirectionLeft && !assistantActive -> {
                                        onSwitchPage(1)
                                        true
                                    }
                                    ev.key == Key.DirectionRight && state.ringingAlarmIsTimer == null -> {
                                        onSwitchPage(2)
                                        true
                                    }
                                    ev.key == Key.DirectionDown -> {
                                        runCatching { firstBelowHeroFocus?.requestFocus() }.getOrNull() == true
                                    }
                                    else -> false
                                }
                            },
                        shape = ClickableSurfaceDefaults.shape(shape = RoundedCornerShape(18.dp)),
                        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.04f),
                        colors = ClickableSurfaceDefaults.colors(
                            containerColor = Color.Transparent,
                            contentColor = palette.textPrimary,
                            focusedContainerColor = palette.surface2.copy(alpha = 0.58f),
                            focusedContentColor = palette.textPrimary
                        ),
                        border = ClickableSurfaceDefaults.border(
                            border = Border(BorderStroke(1.dp, Color.Transparent)),
                            focusedBorder = Border(BorderStroke(2.dp, palette.focusBorder))
                        )
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Icon(
                                imageVector = weatherIcon,
                                contentDescription = "Погода",
                                tint = palette.accent,
                                modifier = Modifier.size(34.dp)
                            )
                            Column {
                                Row(
                                    verticalAlignment = Alignment.Bottom,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        text = weatherTempTxt,
                                        style = MaterialTheme.typography.headlineLarge.copy(shadow = clockShadow),
                                        fontWeight = FontWeight.Bold,
                                        color = palette.textPrimary
                                    )
                                    Text(
                                        text = weatherCityTxt,
                                        style = MaterialTheme.typography.titleSmall.copy(shadow = softShadow),
                                        fontWeight = FontWeight.SemiBold,
                                        color = palette.accent,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Text(
                                    text = weatherDescTxt,
                                    style = MaterialTheme.typography.bodySmall.copy(shadow = softShadow),
                                    color = palette.textSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        }

        // 2. RSS News Ticker Row (controlled by RSS plugin toggle & Web UI sources)
        if (state.rssEnabled) {
            item(key = "home_news_ticker") {
                val tickerLine = remember(state.rssItems, state.rssShowSource) {
                    HomeRssPolicy.buildTickerLine(state.rssItems, state.rssShowSource)
                }
                val tickerVelocity = remember(state.rssTickerSpeed) {
                    HomeRssPolicy.marqueeVelocityDp(state.rssTickerSpeed).dp
                }
                TvCardContainer(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp)
                        .focusRequester(rssTickerFocusRequester)
                        .onPreviewKeyEvent { ev ->
                            if (ev.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                            when (ev.key) {
                                Key.DirectionLeft -> {
                                    onSwitchPage(1)
                                    true
                                }
                                Key.DirectionRight -> {
                                    onSwitchPage(2)
                                    true
                                }
                                Key.DirectionDown -> {
                                    runCatching { firstBelowTickerFocus?.requestFocus() }.getOrNull() == true
                                }
                                else -> false
                            }
                        },
                    onClick = onOpenRssReader,
                    cornerRadius = 14.dp,
                    focusedScale = 1.015f,
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.RssFeed,
                            contentDescription = null,
                            tint = palette.accent,
                            modifier = Modifier.size(18.dp)
                        )
                        TvPill(text = "RSS", selected = true)
                        if (tickerLine.isNotEmpty()) {
                            Text(
                                text = tickerLine,
                                style = MaterialTheme.typography.bodyMedium,
                                color = palette.textPrimary,
                                maxLines = 1,
                                modifier = Modifier
                                    .weight(1f)
                                    .basicMarquee(
                                        iterations = Int.MAX_VALUE,
                                        repeatDelayMillis = 0,
                                        initialDelayMillis = 1200,
                                        velocity = tickerVelocity
                                    )
                            )
                        } else {
                            val fallbackText = when {
                                state.rssRefreshing || state.rssLoading -> "Загрузка новостей из RSS-источников..."
                                !state.daemonOnline -> "Ожидание службы новостей..."
                                else -> "Нет новостей · нажмите OK для просмотра или настройте источники в веб-пульте"
                            }
                            Text(
                                text = fallbackText,
                                style = MaterialTheme.typography.bodyMedium,
                                color = palette.textSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                        }
                        if (state.rssItems.isNotEmpty()) {
                            TvPill(text = "${state.rssItems.size}", selected = false)
                        }
                    }
                }
            }
        }

        // 2b. Optional User-Enabled Widgets Row (EQ / BT / Remote; weather is always in hero header)
        if (hasExtraWidgets) {
            item(key = "home_widgets") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    if (state.widgets.eq) {
                        Box(modifier = Modifier.weight(1.3f)) {
                            HomeEqWidget(
                                preset = state.eqPreset,
                                bands10 = state.eqBands10.toFloatArray(),
                                bassBoost = state.bassBoost,
                                focusRequester = firstWidgetFocusRequester,
                                onCyclePreset = onCycleEqPreset,
                                onStepChannel = onStepEqChannel,
                                onAdjustingChanged = onEqAdjustingChanged
                            )
                        }
                    }
                    if (state.widgets.bt) {
                        val btSub = when {
                            state.btDiscoverable -> "Поиск пары: OpenStation Max"
                            state.btEnabled -> "Включена · Готова к музыке"
                            else -> "Выключена · Нажмите для пары"
                        }
                        TvCardContainer(
                            modifier = Modifier
                                .weight(1f)
                                .then(if (!state.widgets.eq) Modifier.focusRequester(firstWidgetFocusRequester) else Modifier),
                            onClick = onToggleBt,
                            cornerRadius = 16.dp,
                            focusedScale = 1.02f,
                            contentPadding = PaddingValues(16.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Bluetooth,
                                    contentDescription = null,
                                    tint = Color(0xFFC084FC),
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = "BLUETOOTH КОЛОНКА",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = Color(0xFFC084FC)
                                )
                            }
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = btSub,
                                style = MaterialTheme.typography.bodySmall,
                                color = palette.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    if (state.widgets.remote) {
                        val remSub = if (state.remoteBonded) {
                            val bat = if (state.remoteBatteryPct >= 0) " · ${state.remoteBatteryPct}%" else ""
                            "${state.remoteName}$bat · Нажмите (Зуммер)"
                        } else {
                            "Нажмите — пульт запищит"
                        }
                        TvCardContainer(
                            modifier = Modifier
                                .weight(1f)
                                .then(
                                    if (!state.widgets.eq && !state.widgets.bt) Modifier.focusRequester(firstWidgetFocusRequester)
                                    else Modifier
                                ),
                            onClick = onFindRemote,
                            cornerRadius = 16.dp,
                            focusedScale = 1.02f,
                            contentPadding = PaddingValues(16.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.SettingsRemote,
                                    contentDescription = null,
                                    tint = palette.success,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = "ПУЛЬТ YNDX · ПОИСК",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = palette.success
                                )
                            }
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = remSub,
                                style = MaterialTheme.typography.bodySmall,
                                color = palette.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }

        // 3. Dynamic TV Channel Shelves (TorWall, Televizor, etc. — each enabled non-empty channel as a row)
        itemsIndexed(visibleChannelShelves, key = { _, shelf -> "tv_shelf_${shelf.key}" }) { shelfIdx, shelf ->
            val appEntry = appEntriesByPkg[shelf.packageName]
            val appIconBmp = rememberDrawableBitmap(appEntry?.icon, sizePx = 64)
            val channelLogoBmp = rememberUrlImageBitmap(shelf.logoUri)
            val showSub = shelf.appLabel.isNotBlank() &&
                !shelf.title.contains(shelf.appLabel, ignoreCase = true)
            val shelfFirstFocus = shelfFirstFocusRequesters.getValue(shelf.key)
            val downToFirstCardModifier = Modifier.onPreviewKeyEvent { ev ->
                if (ev.type == KeyEventType.KeyDown && ev.key == Key.DirectionDown) {
                    runCatching { shelfFirstFocus.requestFocus() }.getOrDefault(false)
                } else false
            }

            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                TvSectionHeader(
                    title = shelf.title,
                    subtitle = if (showSub) shelf.appLabel else shelf.description.ifBlank { null },
                    modifier = Modifier.padding(horizontal = 24.dp),
                    trailing = {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            val badgeBmp = channelLogoBmp ?: appIconBmp
                            if (badgeBmp != null) {
                                Image(
                                    bitmap = badgeBmp,
                                    contentDescription = null,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .size(26.dp)
                                        .clip(RoundedCornerShape(7.dp))
                                )
                            }
                            TvPill(text = "${shelf.items.size}", selected = false)
                            if (shelfIdx == 0) {
                                TvActionButton(
                                    text = "Каналы",
                                    onClick = onOpenChannelSettings,
                                    modifier = downToFirstCardModifier,
                                    tone = TvButtonTone.Secondary,
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 7.dp),
                                    leading = {
                                        Icon(
                                            imageVector = Icons.Rounded.Tune,
                                            contentDescription = null,
                                            modifier = Modifier.size(15.dp)
                                        )
                                    }
                                )
                            } else if (shelf.appLinkIntentUri.isNotBlank() || shelf.packageName.isNotBlank()) {
                                TvActionButton(
                                    text = "Открыть",
                                    onClick = { onOpenChannelLink(shelf) },
                                    modifier = downToFirstCardModifier,
                                    tone = TvButtonTone.Secondary,
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 7.dp)
                                )
                            }
                        }
                    }
                )
                LazyRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRestorer(shelfFirstFocus),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    contentPadding = PaddingValues(horizontal = 24.dp, vertical = 10.dp)
                ) {
                    itemsIndexed(shelf.items, key = { _, item -> "${shelf.key}_${item.id}" }) { idx, item ->
                        val focusMod = if (idx == 0) {
                            Modifier
                                .focusRequester(shelfFirstFocus)
                                .onPreviewKeyEvent { ev ->
                                    if (ev.type == KeyEventType.KeyDown && ev.key == Key.DirectionLeft) {
                                        onSwitchPage(1)
                                        true
                                    } else false
                                }
                        } else Modifier

                        when {
                            item.kind == TvRecommendationKind.CHANNEL -> {
                                TvChannelCard(
                                    item = item,
                                    modifier = focusMod,
                                    onClick = { onLaunchRecommendation(item) }
                                )
                            }
                            TvChannelsRepository.isLandscapeCard(item, shelf) -> {
                                LandscapeProgramCard(
                                    item = item,
                                    modifier = focusMod,
                                    onClick = { onLaunchRecommendation(item) }
                                )
                            }
                            else -> {
                                MoviePosterCard(
                                    item = item,
                                    modifier = focusMod,
                                    onClick = { onLaunchRecommendation(item) }
                                )
                            }
                        }
                    }
                }
            }
        }

        // 5. Shelf: Favorite APKs (Circular icons + transition to All Apps)
        item(key = "shelf_favorite_apks") {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                TvSectionHeader(
                    title = "Избранные APK",
                    subtitle = "Удерживайте OK на иконке, чтобы добавить или убрать из избранного",
                    modifier = Modifier.padding(horizontal = 24.dp),
                    trailing = {
                        TvActionButton(
                            text = "Все приложения",
                            onClick = onOpenAllApps,
                            modifier = Modifier.onPreviewKeyEvent { ev ->
                                if (ev.type == KeyEventType.KeyDown && ev.key == Key.DirectionDown) {
                                    runCatching { favFirstFocusRequester.requestFocus() }.getOrDefault(false)
                                } else false
                            },
                            tone = TvButtonTone.Secondary,
                            leading = {
                                Icon(
                                    imageVector = Icons.Rounded.Apps,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        )
                    }
                )

                LazyRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRestorer(favFirstFocusRequester),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    contentPadding = PaddingValues(horizontal = 24.dp, vertical = 10.dp)
                ) {
                    itemsIndexed(favoriteApps, key = { _, app -> app.pkg }) { idx, app ->
                        FavoriteCircleAppTile(
                            app = app,
                            modifier = Modifier
                                .then(if (idx == 0) Modifier.focusRequester(favFirstFocusRequester) else Modifier)
                                .onPreviewKeyEvent { ev ->
                                    if (ev.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                                    when {
                                        idx == 0 && ev.key == Key.DirectionLeft -> {
                                            onSwitchPage(1)
                                            true
                                        }
                                        ev.key == Key.DirectionDown -> {
                                            onOpenAllApps()
                                            true
                                        }
                                        else -> false
                                    }
                                },
                            onClick = { onLaunchApp(app) },
                            onLongClick = { onOpenAppContextMenu(app) }
                        )
                    }

                    // Trailing "All Apps" circular shortcut
                    item(key = "__all_apps_circle__") {
                        Surface(
                            onClick = onOpenAllApps,
                            modifier = Modifier
                                .width(104.dp)
                                .onPreviewKeyEvent { ev ->
                                    if (ev.type == KeyEventType.KeyDown && ev.key == Key.DirectionDown) {
                                        onOpenAllApps()
                                        true
                                    } else if (ev.type == KeyEventType.KeyDown && ev.key == Key.DirectionRight) {
                                        onSwitchPage(2)
                                        true
                                    } else false
                                },
                            shape = ClickableSurfaceDefaults.shape(shape = RoundedCornerShape(18.dp)),
                            scale = ClickableSurfaceDefaults.scale(focusedScale = 1.07f),
                            colors = ClickableSurfaceDefaults.colors(
                                containerColor = Color.Transparent,
                                contentColor = palette.textPrimary,
                                focusedContainerColor = palette.surface2.copy(alpha = 0.7f),
                                focusedContentColor = palette.textPrimary
                            ),
                            border = ClickableSurfaceDefaults.border(
                                border = Border(BorderStroke(1.dp, Color.Transparent)),
                                focusedBorder = Border(BorderStroke(2.dp, palette.focusBorder))
                            )
                        ) {
                            Column(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(76.dp)
                                        .clip(CircleShape)
                                        .background(palette.surface2),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.KeyboardArrowDown,
                                        contentDescription = "Все приложения",
                                        tint = palette.accent,
                                        modifier = Modifier.size(34.dp)
                                    )
                                }
                                Spacer(Modifier.height(8.dp))
                                Text(
                                    text = "Все (${state.apps.size})",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = palette.textSecondary,
                                    textAlign = TextAlign.Center,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }
            }
        }

        // 6. Prominent Down Transition Card -> All Apps
        item(key = "down_all_apps_cue") {
            TvCardContainer(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp)
                    .onPreviewKeyEvent { ev ->
                        if (ev.type == KeyEventType.KeyDown && ev.key == Key.DirectionDown) {
                            onOpenAllApps()
                            true
                        } else false
                    },
                onClick = onOpenAllApps,
                cornerRadius = 18.dp,
                focusedScale = 1.02f,
                contentPadding = PaddingValues(horizontal = 22.dp, vertical = 14.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(RoundedCornerShape(11.dp))
                                .background(palette.accent.copy(alpha = 0.16f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Apps,
                                contentDescription = null,
                                tint = palette.accent,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        Column {
                            Text(
                                text = "Все приложения и Установщик APK",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = palette.textPrimary
                            )
                            Text(
                                text = "Всего доступно ${appsCountLabel(state.apps.size)} · нажмите или ↓",
                                style = MaterialTheme.typography.bodySmall,
                                color = palette.textSecondary
                            )
                        }
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        TvPill(text = "Открыть", selected = true)
                        Icon(
                            imageVector = Icons.Rounded.KeyboardArrowDown,
                            contentDescription = null,
                            tint = palette.accent,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MoviePosterCard(
    item: TvRecommendationItem,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val palette = LocalOpenStationPalette.current
    val posterBmp = rememberUrlImageBitmap(item.imageUri)

    Surface(
        onClick = onClick,
        modifier = modifier.size(width = 160.dp, height = 228.dp),
        shape = ClickableSurfaceDefaults.shape(shape = RoundedCornerShape(16.dp)),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.06f),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = palette.surface1,
            contentColor = palette.textPrimary,
            focusedContainerColor = palette.surface2,
            focusedContentColor = palette.textPrimary
        ),
        border = ClickableSurfaceDefaults.border(
            border = Border(BorderStroke(1.dp, palette.border.copy(alpha = 0.75f))),
            focusedBorder = Border(BorderStroke(2.dp, palette.focusBorder))
        )
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            if (posterBmp != null) {
                Image(
                    bitmap = posterBmp,
                    contentDescription = item.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.linearGradient(
                                listOf(palette.surface2, palette.surface3)
                            )
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Movie,
                        contentDescription = null,
                        tint = palette.accent.copy(alpha = 0.7f),
                        modifier = Modifier.size(46.dp)
                    )
                }
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.BottomCenter)
                    .background(
                        Brush.verticalGradient(
                            listOf(Color.Transparent, Color(0xE60B0D12))
                        )
                    )
                    .padding(horizontal = 12.dp, vertical = 10.dp)
            ) {
                Column {
                    Text(
                        text = item.title,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    val meta = item.appLabel.ifBlank { item.subtitle }
                    if (meta.isNotBlank()) {
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = meta,
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TvChannelCard(
    item: TvRecommendationItem,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val palette = LocalOpenStationPalette.current
    val thumbBmp = rememberUrlImageBitmap(item.imageUri)

    Surface(
        onClick = onClick,
        modifier = modifier.size(120.dp),
        shape = ClickableSurfaceDefaults.shape(shape = RoundedCornerShape(16.dp)),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.07f),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = palette.surface1,
            contentColor = palette.textPrimary,
            focusedContainerColor = palette.surface2,
            focusedContentColor = palette.textPrimary
        ),
        border = ClickableSurfaceDefaults.border(
            border = Border(BorderStroke(1.dp, palette.border.copy(alpha = 0.75f))),
            focusedBorder = Border(BorderStroke(2.dp, palette.focusBorder))
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 10.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Box(
                modifier = Modifier
                    .size(58.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(palette.surface2.copy(alpha = 0.65f)),
                contentAlignment = Alignment.Center
            ) {
                if (thumbBmp != null) {
                    Image(
                        bitmap = thumbBmp,
                        contentDescription = item.title,
                        contentScale = ContentScale.Fit,
                        filterQuality = FilterQuality.High,
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(5.dp)
                    )
                } else {
                    Icon(
                        imageVector = Icons.Rounded.LiveTv,
                        contentDescription = null,
                        tint = palette.secondaryAccent.copy(alpha = 0.8f),
                        modifier = Modifier.size(28.dp)
                    )
                }
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(34.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = item.title,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = palette.textPrimary,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun LandscapeProgramCard(
    item: TvRecommendationItem,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val palette = LocalOpenStationPalette.current
    val thumbBmp = rememberUrlImageBitmap(item.imageUri)

    Surface(
        onClick = onClick,
        modifier = modifier.size(width = 240.dp, height = 144.dp),
        shape = ClickableSurfaceDefaults.shape(shape = RoundedCornerShape(16.dp)),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.06f),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = palette.surface1,
            contentColor = palette.textPrimary,
            focusedContainerColor = palette.surface2,
            focusedContentColor = palette.textPrimary
        ),
        border = ClickableSurfaceDefaults.border(
            border = Border(BorderStroke(1.dp, palette.border.copy(alpha = 0.75f))),
            focusedBorder = Border(BorderStroke(2.dp, palette.focusBorder))
        )
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            if (thumbBmp != null) {
                Image(
                    bitmap = thumbBmp,
                    contentDescription = item.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(palette.surface2),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.LiveTv,
                        contentDescription = null,
                        tint = palette.secondaryAccent.copy(alpha = 0.75f),
                        modifier = Modifier.size(40.dp)
                    )
                }
            }
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(10.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color(0xB80B0D12))
                    .padding(horizontal = 8.dp, vertical = 3.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PlayArrow,
                        contentDescription = null,
                        tint = palette.secondaryAccent,
                        modifier = Modifier.size(12.dp)
                    )
                    Text(
                        text = item.appLabel.ifBlank { "ТВ" },
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.BottomCenter)
                    .background(
                        Brush.verticalGradient(
                            listOf(Color.Transparent, Color(0xEC0B0D12))
                        )
                    )
                    .padding(horizontal = 12.dp, vertical = 10.dp)
            ) {
                Column {
                    Text(
                        text = item.title,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (item.subtitle.isNotBlank() && item.subtitle != item.title) {
                        Text(
                            text = item.subtitle,
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun FavoriteCircleAppTile(
    app: HomeAppEntry,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    val palette = LocalOpenStationPalette.current
    val iconBmp = rememberDrawableBitmap(app.icon, sizePx = 128)

    Surface(
        onClick = onClick,
        onLongClick = onLongClick,
        modifier = modifier.width(104.dp),
        shape = ClickableSurfaceDefaults.shape(shape = RoundedCornerShape(18.dp)),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.07f),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = Color.Transparent,
            contentColor = palette.textPrimary,
            focusedContainerColor = palette.surface2.copy(alpha = 0.72f),
            focusedContentColor = palette.textPrimary
        ),
        border = ClickableSurfaceDefaults.border(
            border = Border(BorderStroke(1.dp, Color.Transparent)),
            focusedBorder = Border(BorderStroke(2.dp, palette.focusBorder))
        )
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                modifier = Modifier
                    .size(76.dp)
                    .clip(CircleShape)
                    .background(palette.surface2),
                contentAlignment = Alignment.Center
            ) {
                if (iconBmp != null) {
                    Image(
                        bitmap = iconBmp,
                        contentDescription = app.label,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(56.dp)
                            .clip(CircleShape)
                    )
                } else {
                    Icon(
                        imageVector = Icons.Rounded.AutoAwesome,
                        contentDescription = app.label,
                        tint = palette.accent,
                        modifier = Modifier.size(30.dp)
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            Text(
                text = app.label,
                style = MaterialTheme.typography.labelLarge,
                color = palette.textPrimary,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
