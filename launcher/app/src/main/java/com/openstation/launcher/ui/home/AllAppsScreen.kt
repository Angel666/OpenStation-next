package com.openstation.launcher.ui.home

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.InstallMobile
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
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
import com.openstation.launcher.ui.components.TvPill
import com.openstation.launcher.ui.components.rememberDrawableBitmap
import com.openstation.launcher.ui.theme.LocalOpenStationPalette

@Composable
fun AllAppsScreen(
    state: HomeUiState,
    onLaunchApp: (HomeAppEntry) -> Unit,
    onOpenAppContextMenu: (HomeAppEntry) -> Unit,
    onMoveReorderingApp: (Int) -> Unit,
    onFinishReorder: () -> Unit,
    onOpenCustomization: () -> Unit,
    onOpenHiddenApps: () -> Unit,
    onOpenMarket: () -> Unit,
    onBackToHome: () -> Unit
) {
    val palette = LocalOpenStationPalette.current
    val firstAppFocus = remember { FocusRequester() }
    val gridState = rememberLazyGridState()
    var clickArmed by remember { mutableStateOf(false) }

    LaunchedEffect(state.currentPage, state.subScreen, state.activeModal) {
        val active = (state.currentPage == 0 && state.subScreen == HomeSubScreen.ALL_APPS && state.activeModal == HomeModal.NONE) ||
            state.activeModal == HomeModal.APPS_DRAWER
        if (active) {
            clickArmed = false
            gridState.scrollToItem(0)
            runCatching { firstAppFocus.requestFocus() }
            delay(250L)
            clickArmed = true
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(vertical = 10.dp)
    ) {
        // Header with Back to Home & Utility Actions
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                TvActionButton(
                    text = "На Главную",
                    onClick = {
                        if (state.reorderingPkg != null) onFinishReorder() else onBackToHome()
                    },
                    tone = TvButtonTone.Secondary,
                    leading = {
                        Icon(
                            imageVector = Icons.Rounded.KeyboardArrowUp,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Все приложения",
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Bold,
                        color = palette.textPrimary,
                        maxLines = 1
                    )
                    Text(
                        text = "Удерживайте OK на плитке — в избранное, переместить или скрыть",
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val statusPill = when {
                    state.reorderingPkg != null -> "ПЕРЕМЕЩЕНИЕ · OK готово"
                    state.hiddenApps.isNotEmpty() -> "${appsCountLabel(state.apps.size)} · ${state.hiddenApps.size} скрыто"
                    else -> appsCountLabel(state.apps.size)
                }
                TvPill(text = statusPill, selected = state.reorderingPkg != null)
                if (state.hiddenApps.isNotEmpty()) {
                    TvActionButton(
                        text = "Скрытые (${state.hiddenApps.size})",
                        onClick = onOpenHiddenApps,
                        tone = TvButtonTone.Secondary
                    )
                }
                TvActionButton(
                    text = "Настройка",
                    onClick = onOpenCustomization,
                    tone = TvButtonTone.Secondary,
                    leading = {
                        Icon(
                            imageVector = Icons.Rounded.Tune,
                            contentDescription = null,
                            modifier = Modifier.size(17.dp)
                        )
                    }
                )
            }
        }

        Spacer(Modifier.height(10.dp))

        // Full Apps Grid
        LazyVerticalGrid(
            state = gridState,
            columns = GridCells.Fixed(6),
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            contentPadding = PaddingValues(horizontal = 24.dp, vertical = 12.dp)
        ) {
            itemsIndexed(state.apps, key = { _, app -> app.pkg }) { idx, app ->
                val isMoving = state.reorderingPkg == app.pkg
                val isFavorite = app.pkg in state.favoriteAppPkgs
                AppGridTile(
                    app = app,
                    isMoving = isMoving,
                    isFavorite = isFavorite,
                    modifier = Modifier
                        .then(if (idx == 0) Modifier.focusRequester(firstAppFocus) else Modifier)
                        .then(
                            if (idx in 0 until 6 && state.reorderingPkg == null) {
                                Modifier.onPreviewKeyEvent { ev ->
                                    if (ev.type == KeyEventType.KeyDown && ev.key == Key.DirectionUp) {
                                        onBackToHome()
                                        true
                                    } else false
                                }
                            } else Modifier
                        ),
                    onClick = {
                        if (!clickArmed) return@AppGridTile
                        if (state.reorderingPkg != null) onFinishReorder() else onLaunchApp(app)
                    },
                    onLongClick = {
                        if (clickArmed && state.reorderingPkg == null) onOpenAppContextMenu(app)
                    },
                    onMoveReorderingApp = onMoveReorderingApp,
                    onFinishReorder = onFinishReorder,
                    columnsCount = 6
                )
            }
        }

        Spacer(Modifier.height(10.dp))

        // Dedicated Bottom Banner: APK Installer / App Market
        Surface(
            onClick = { if (clickArmed) onOpenMarket() },
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp),
            shape = ClickableSurfaceDefaults.shape(shape = RoundedCornerShape(18.dp)),
            scale = ClickableSurfaceDefaults.scale(focusedScale = 1.02f),
            colors = ClickableSurfaceDefaults.colors(
                containerColor = palette.surface1,
                contentColor = palette.textPrimary,
                focusedContainerColor = palette.surface2,
                focusedContentColor = palette.textPrimary
            ),
            border = ClickableSurfaceDefaults.border(
                border = Border(BorderStroke(1.dp, palette.accent.copy(alpha = 0.55f))),
                focusedBorder = Border(BorderStroke(2.dp, palette.focusBorder))
            )
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 22.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Image(
                        painter = painterResource(id = R.drawable.ic_market_app),
                        contentDescription = "Установщик APK",
                        modifier = Modifier
                            .size(44.dp)
                            .clip(RoundedCornerShape(11.dp))
                    )
                    Column {
                        Text(
                            text = "Установщик APK · Маркет приложений",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = palette.textPrimary
                        )
                        Text(
                            text = "Каталог проверенных ТВ-приложений, установка APK и обновления",
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.textSecondary
                        )
                    }
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.InstallMobile,
                        contentDescription = null,
                        tint = palette.accent,
                        modifier = Modifier.size(20.dp)
                    )
                    TvPill(text = "Открыть Маркет", selected = true)
                }
            }
        }
    }
}

@Composable
private fun AppGridTile(
    app: HomeAppEntry,
    isMoving: Boolean,
    isFavorite: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onMoveReorderingApp: (Int) -> Unit,
    onFinishReorder: () -> Unit,
    columnsCount: Int
) {
    val palette = LocalOpenStationPalette.current
    val iconBmp = rememberDrawableBitmap(app.icon, sizePx = 112)
    val requester = remember { FocusRequester() }

    LaunchedEffect(isMoving) {
        if (isMoving) runCatching { requester.requestFocus() }
    }

    Surface(
        onClick = onClick,
        onLongClick = onLongClick,
        modifier = modifier
            .height(114.dp)
            .focusRequester(requester)
            .onPreviewKeyEvent { ev ->
                if (!isMoving || ev.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                when (ev.key) {
                    Key.DirectionLeft -> { onMoveReorderingApp(-1); true }
                    Key.DirectionRight -> { onMoveReorderingApp(+1); true }
                    Key.DirectionUp -> { onMoveReorderingApp(-columnsCount); true }
                    Key.DirectionDown -> { onMoveReorderingApp(+columnsCount); true }
                    Key.Back, Key.Escape, Key.Enter, Key.DirectionCenter -> { onFinishReorder(); true }
                    else -> false
                }
            },
        shape = ClickableSurfaceDefaults.shape(shape = RoundedCornerShape(16.dp)),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.06f),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = if (isMoving) palette.accent.copy(alpha = 0.22f) else palette.surface1,
            contentColor = palette.textPrimary,
            focusedContainerColor = if (isMoving) palette.accent.copy(alpha = 0.3f) else palette.surface2,
            focusedContentColor = palette.textPrimary
        ),
        border = ClickableSurfaceDefaults.border(
            border = Border(
                BorderStroke(
                    if (isMoving) 2.dp else 1.dp,
                    if (isMoving) palette.accent else palette.border.copy(alpha = 0.7f)
                )
            ),
            focusedBorder = Border(BorderStroke(2.dp, palette.focusBorder))
        )
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            if (isFavorite && !isMoving) {
                Icon(
                    imageVector = Icons.Rounded.Star,
                    contentDescription = "В избранном",
                    tint = Color(0xFFFBBF24),
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(8.dp)
                        .size(14.dp)
                )
            }
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 10.dp, vertical = 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                if (iconBmp != null) {
                    Image(
                        bitmap = iconBmp,
                        contentDescription = app.label,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .size(46.dp)
                            .clip(RoundedCornerShape(11.dp))
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .size(46.dp)
                            .clip(RoundedCornerShape(11.dp))
                            .background(palette.surface3)
                    )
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
                if (isMoving) {
                    Text(
                        text = "← ↑ ↓ → сдвиг",
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.accent,
                        maxLines = 1
                    )
                }
            }
        }
    }
}
