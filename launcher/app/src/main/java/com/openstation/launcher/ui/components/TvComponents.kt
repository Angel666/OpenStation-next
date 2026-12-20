package com.openstation.launcher.ui.components

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Border
import androidx.tv.material3.Button
import androidx.tv.material3.ButtonDefaults
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.ListItem
import androidx.tv.material3.ListItemDefaults
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.SurfaceDefaults
import androidx.tv.material3.Switch
import androidx.tv.material3.SwitchDefaults
import androidx.tv.material3.Text
import com.openstation.launcher.ui.theme.LiquidGlassKit
import com.openstation.launcher.ui.theme.LocalOpenStationPalette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

enum class TvButtonTone {
    Primary,
    Secondary,
    Danger,
    Ghost
}

@Composable
fun TvScreenBackground(
    themeId: String = LocalOpenStationPalette.current.themeId,
    showArtwork: Boolean = false,
    content: @Composable BoxScope.() -> Unit
) {
    val palette = LocalOpenStationPalette.current
    val context = LocalContext.current
    val artwork by produceState<ImageBitmap?>(initialValue = null, themeId, showArtwork) {
        value = if (!showArtwork) {
            null
        } else {
            withContext(Dispatchers.IO) {
                runCatching {
                    val resId = LiquidGlassKit.themeDrawableRes(themeId)
                    LiquidGlassKit.decodeSampledResource(context, resId, 1280, 720)?.asImageBitmap()
                }.getOrNull()
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.background)
    ) {
        if (artwork != null) {
            Image(
                bitmap = artwork!!,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                alpha = 0.24f,
                modifier = Modifier.fillMaxSize()
            )
        }
        // Subtle editorial ambient gradient — solid clean TV dark finish (zero glass bevels)
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.radialGradient(
                        colors = listOf(
                            palette.accent.copy(alpha = 0.14f),
                            palette.background.copy(alpha = 0.88f),
                            palette.background
                        ),
                        radius = 1350f
                    )
                )
        )
        content()
    }
}

@Composable
fun TvSectionHeader(
    title: String,
    subtitle: String? = null,
    modifier: Modifier = Modifier,
    trailing: @Composable (() -> Unit)? = null
) {
    val palette = LocalOpenStationPalette.current
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge,
                color = palette.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (!subtitle.isNullOrBlank()) {
                Spacer(Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        if (trailing != null) {
            Spacer(Modifier.width(16.dp))
            trailing()
        }
    }
}

@Composable
fun TvActionButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tone: TvButtonTone = TvButtonTone.Secondary,
    enabled: Boolean = true,
    contentPadding: PaddingValues = PaddingValues(horizontal = 20.dp, vertical = 11.dp),
    leading: @Composable (() -> Unit)? = null
) {
    val palette = LocalOpenStationPalette.current
    val containerColor = when (tone) {
        TvButtonTone.Primary -> palette.accent
        TvButtonTone.Secondary -> palette.surface2
        TvButtonTone.Danger -> Color(0xFF4C1D24)
        TvButtonTone.Ghost -> palette.surface1
    }
    val focusedContainerColor = when (tone) {
        TvButtonTone.Primary -> Color(0xFFF8FAFC)
        TvButtonTone.Secondary -> palette.surface3
        TvButtonTone.Danger -> Color(0xFF7F1D1D)
        TvButtonTone.Ghost -> palette.surface2
    }
    val contentColor = when (tone) {
        TvButtonTone.Primary -> Color(0xFF07111F)
        TvButtonTone.Secondary -> palette.textPrimary
        TvButtonTone.Danger -> Color(0xFFFECACA)
        TvButtonTone.Ghost -> palette.textSecondary
    }
    val focusedContentColor = when (tone) {
        TvButtonTone.Primary -> Color(0xFF07111F)
        else -> palette.textPrimary
    }

    Button(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier,
        contentPadding = contentPadding,
        scale = ButtonDefaults.scale(focusedScale = 1.05f),
        shape = ButtonDefaults.shape(shape = RoundedCornerShape(12.dp)),
        colors = ButtonDefaults.colors(
            containerColor = containerColor,
            contentColor = contentColor,
            focusedContainerColor = focusedContainerColor,
            focusedContentColor = focusedContentColor,
            disabledContainerColor = palette.surface1.copy(alpha = 0.5f),
            disabledContentColor = palette.textMuted
        ),
        border = ButtonDefaults.border(
            border = Border(BorderStroke(1.dp, palette.border.copy(alpha = 0.7f))),
            focusedBorder = Border(BorderStroke(2.dp, palette.focusBorder))
        )
    ) {
        if (leading != null) {
            leading()
            Spacer(Modifier.width(8.dp))
        }
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun TvPill(
    text: String,
    selected: Boolean = false,
    onClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    badgeColor: Color? = null
) {
    val palette = LocalOpenStationPalette.current
    val bg = when {
        selected -> palette.accent.copy(alpha = 0.22f)
        else -> palette.surface2
    }
    val stroke = if (selected) palette.accent else palette.border
    val textColor = if (selected) palette.textPrimary else palette.textSecondary

    if (onClick != null) {
        Surface(
            onClick = onClick,
            modifier = modifier,
            shape = ClickableSurfaceDefaults.shape(shape = RoundedCornerShape(999.dp)),
            scale = ClickableSurfaceDefaults.scale(focusedScale = 1.06f),
            colors = ClickableSurfaceDefaults.colors(
                containerColor = bg,
                contentColor = textColor,
                focusedContainerColor = if (selected) palette.accent else palette.surface3,
                focusedContentColor = if (selected) Color(0xFF07111F) else palette.textPrimary
            ),
            border = ClickableSurfaceDefaults.border(
                border = Border(BorderStroke(1.dp, stroke)),
                focusedBorder = Border(BorderStroke(2.dp, palette.focusBorder))
            )
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (badgeColor != null) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(badgeColor)
                    )
                }
                Text(
                    text = text,
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    } else {
        Surface(
            modifier = modifier,
            shape = RoundedCornerShape(999.dp),
            colors = SurfaceDefaults.colors(
                containerColor = bg,
                contentColor = textColor
            ),
            border = Border(BorderStroke(1.dp, stroke))
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (badgeColor != null) {
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(badgeColor)
                    )
                }
                Text(
                    text = text,
                    style = MaterialTheme.typography.labelMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
fun TvCardContainer(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    onLongClick: (() -> Unit)? = null,
    selected: Boolean = false,
    cornerRadius: Dp = 16.dp,
    focusedScale: Float = 1.03f,
    contentPadding: PaddingValues = PaddingValues(18.dp),
    content: @Composable ColumnScope.() -> Unit
) {
    val palette = LocalOpenStationPalette.current
    val baseBg = if (selected) palette.surface2 else palette.surface1
    val baseBorder = if (selected) palette.accent.copy(alpha = 0.8f) else palette.border.copy(alpha = 0.75f)

    if (onClick != null) {
        Surface(
            onClick = onClick,
            onLongClick = onLongClick,
            modifier = modifier,
            shape = ClickableSurfaceDefaults.shape(shape = RoundedCornerShape(cornerRadius)),
            scale = ClickableSurfaceDefaults.scale(focusedScale = focusedScale),
            colors = ClickableSurfaceDefaults.colors(
                containerColor = baseBg,
                contentColor = palette.textPrimary,
                focusedContainerColor = palette.surface2,
                focusedContentColor = palette.textPrimary
            ),
            border = ClickableSurfaceDefaults.border(
                border = Border(BorderStroke(1.dp, baseBorder)),
                focusedBorder = Border(BorderStroke(2.dp, palette.focusBorder))
            )
        ) {
            Column(modifier = Modifier.padding(contentPadding), content = content)
        }
    } else {
        Surface(
            modifier = modifier,
            shape = RoundedCornerShape(cornerRadius),
            colors = SurfaceDefaults.colors(
                containerColor = baseBg,
                contentColor = palette.textPrimary
            ),
            border = Border(BorderStroke(1.dp, baseBorder))
        ) {
            Column(modifier = Modifier.padding(contentPadding), content = content)
        }
    }
}

@Composable
fun TvSettingSwitchRow(
    title: String,
    subtitle: String? = null,
    checked: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
    leadingContent: @Composable (BoxScope.() -> Unit)? = null
) {
    val palette = LocalOpenStationPalette.current
    ListItem(
        selected = checked,
        onClick = onToggle,
        modifier = modifier.fillMaxWidth(),
        scale = ListItemDefaults.scale(focusedScale = 1.02f),
        shape = ListItemDefaults.shape(shape = RoundedCornerShape(14.dp)),
        colors = ListItemDefaults.colors(
            containerColor = palette.surface1,
            contentColor = palette.textPrimary,
            focusedContainerColor = palette.surface2,
            focusedContentColor = palette.textPrimary,
            selectedContainerColor = palette.surface1
        ),
        border = ListItemDefaults.border(
            border = Border(BorderStroke(1.dp, palette.border.copy(alpha = 0.7f))),
            focusedBorder = Border(BorderStroke(2.dp, palette.focusBorder))
        ),
        headlineContent = {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        },
        supportingContent = if (!subtitle.isNullOrBlank()) {
            {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.textSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        } else null,
        leadingContent = leadingContent,
        trailingContent = {
            Switch(
                checked = checked,
                onCheckedChange = null,
                colors = SwitchDefaults.colors(
                    checkedThumbColor = Color(0xFF07111F),
                    checkedTrackColor = palette.accent,
                    uncheckedThumbColor = palette.textSecondary,
                    uncheckedTrackColor = palette.surface3
                )
            )
        }
    )
}

@Composable
fun TvSettingActionRow(
    title: String,
    subtitle: String? = null,
    trailingText: String? = null,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    leadingContent: @Composable (BoxScope.() -> Unit)? = null,
    trailingContent: @Composable (() -> Unit)? = null
) {
    val palette = LocalOpenStationPalette.current
    ListItem(
        selected = false,
        onClick = onClick,
        modifier = modifier.fillMaxWidth(),
        scale = ListItemDefaults.scale(focusedScale = 1.02f),
        shape = ListItemDefaults.shape(shape = RoundedCornerShape(14.dp)),
        colors = ListItemDefaults.colors(
            containerColor = palette.surface1,
            contentColor = palette.textPrimary,
            focusedContainerColor = palette.surface2,
            focusedContentColor = palette.textPrimary
        ),
        border = ListItemDefaults.border(
            border = Border(BorderStroke(1.dp, palette.border.copy(alpha = 0.7f))),
            focusedBorder = Border(BorderStroke(2.dp, palette.focusBorder))
        ),
        headlineContent = {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        },
        supportingContent = if (!subtitle.isNullOrBlank()) {
            {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.textSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        } else null,
        leadingContent = leadingContent,
        trailingContent = {
            if (trailingContent != null) {
                trailingContent()
            } else if (!trailingText.isNullOrBlank()) {
                TvPill(text = trailingText, selected = false)
            }
        }
    )
}

@Composable
fun TvTextInputField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    onSubmit: () -> Unit,
    modifier: Modifier = Modifier,
    imeAction: ImeAction = ImeAction.Search,
    singleLine: Boolean = true
) {
    val palette = LocalOpenStationPalette.current
    val inputFocus = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current

    Surface(
        onClick = { inputFocus.requestFocus() },
        modifier = modifier,
        shape = ClickableSurfaceDefaults.shape(shape = RoundedCornerShape(12.dp)),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.01f),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = palette.surface1,
            contentColor = palette.textPrimary,
            focusedContainerColor = palette.surface2
        ),
        border = ClickableSurfaceDefaults.border(
            border = Border(BorderStroke(1.dp, palette.border)),
            focusedBorder = Border(BorderStroke(2.dp, palette.focusBorder))
        )
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            contentAlignment = Alignment.CenterStart
        ) {
            if (value.isEmpty()) {
                Text(
                    text = placeholder,
                    style = MaterialTheme.typography.bodyLarge,
                    color = palette.textMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                singleLine = singleLine,
                cursorBrush = SolidColor(palette.accent),
                textStyle = MaterialTheme.typography.bodyLarge.copy(color = palette.textPrimary),
                keyboardOptions = KeyboardOptions(imeAction = imeAction),
                keyboardActions = KeyboardActions(
                    onSearch = { onSubmit() },
                    onDone = { onSubmit() },
                    onNext = { focusManager.moveFocus(FocusDirection.Down) }
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(inputFocus)
                    .onPreviewKeyEvent { event ->
                        when {
                            event.type == KeyEventType.KeyUp &&
                                (event.key == Key.Back || event.key == Key.Escape) -> {
                                focusManager.clearFocus()
                                true
                            }
                            event.type == KeyEventType.KeyDown &&
                                (event.key == Key.Enter || event.key == Key.NumPadEnter) -> {
                                onSubmit()
                                true
                            }
                            else -> false
                        }
                    }
            )
        }
    }
}

@Composable
fun TvDialogOverlay(
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    maxWidth: Dp = 760.dp,
    content: @Composable ColumnScope.() -> Unit
) {
    val palette = LocalOpenStationPalette.current
    val requester = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        runCatching { requester.requestFocus() }
    }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xCC05070B))
            .onPreviewKeyEvent { event ->
                if (event.type == KeyEventType.KeyUp && (event.key == Key.Back || event.key == Key.Escape)) {
                    onDismiss()
                    true
                } else false
            },
        contentAlignment = Alignment.Center
    ) {
        Surface(
            modifier = modifier
                .padding(horizontal = 48.dp, vertical = 28.dp)
                .widthIn(max = maxWidth)
                .fillMaxWidth()
                .focusRequester(requester),
            shape = RoundedCornerShape(22.dp),
            colors = SurfaceDefaults.colors(
                containerColor = palette.surface1,
                contentColor = palette.textPrimary
            ),
            border = Border(BorderStroke(1.dp, palette.border))
        ) {
            Column(
                modifier = Modifier.padding(28.dp),
                content = content
            )
        }
    }
}

@Composable
fun TvProgressTrack(
    progress: Float,
    modifier: Modifier = Modifier,
    height: Dp = 8.dp,
    fillColor: Color = LocalOpenStationPalette.current.accent,
    trackColor: Color = LocalOpenStationPalette.current.surface3
) {
    val clamped = progress.coerceIn(0f, 1f)
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .clip(RoundedCornerShape(999.dp))
            .background(trackColor)
    ) {
        if (clamped > 0f) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(clamped)
                    .height(height)
                    .clip(RoundedCornerShape(999.dp))
                    .background(fillColor)
            )
        }
    }
}

@Composable
fun TvStatBadge(
    label: String,
    value: String,
    accent: Color = LocalOpenStationPalette.current.accent,
    modifier: Modifier = Modifier
) {
    val palette = LocalOpenStationPalette.current
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(12.dp),
        colors = SurfaceDefaults.colors(containerColor = palette.surface2),
        border = Border(BorderStroke(1.dp, palette.border.copy(alpha = 0.7f)))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(accent)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = palette.textSecondary
            )
            Text(
                text = value,
                style = MaterialTheme.typography.labelLarge,
                color = palette.textPrimary
            )
        }
    }
}

@Composable
fun rememberDrawableBitmap(drawable: Drawable?, sizePx: Int = 128): ImageBitmap? {
    return remember(drawable, sizePx) {
        if (drawable == null) return@remember null
        runCatching {
            val bmp = when (drawable) {
                is BitmapDrawable -> drawable.bitmap
                else -> {
                    val w = drawable.intrinsicWidth.takeIf { it > 0 } ?: sizePx
                    val h = drawable.intrinsicHeight.takeIf { it > 0 } ?: sizePx
                    Bitmap.createBitmap(w.coerceAtMost(256), h.coerceAtMost(256), Bitmap.Config.ARGB_8888).also {
                        val canvas = Canvas(it)
                        drawable.setBounds(0, 0, canvas.width, canvas.height)
                        drawable.draw(canvas)
                    }
                }
            }
            bmp?.asImageBitmap()
        }.getOrNull()
    }
}

private val urlBitmapCache = object : android.util.LruCache<String, Bitmap>(64) {}

@Composable
fun rememberUrlImageBitmap(url: String?): ImageBitmap? {
    val clean = url?.trim().orEmpty()
    val context = LocalContext.current
    val state by produceState<ImageBitmap?>(initialValue = urlBitmapCache.get(clean)?.asImageBitmap(), clean) {
        if (clean.isBlank()) {
            value = null
            return@produceState
        }
        val cached = urlBitmapCache.get(clean)
        if (cached != null) {
            value = cached.asImageBitmap()
            return@produceState
        }
        value = withContext(Dispatchers.IO) {
            runCatching {
                val bmp: Bitmap? = if (
                    clean.startsWith("content://", ignoreCase = true) ||
                    clean.startsWith("android.resource://", ignoreCase = true) ||
                    clean.startsWith("file://", ignoreCase = true)
                ) {
                    val uri = android.net.Uri.parse(clean)
                    context.contentResolver.openInputStream(uri)?.use { stream ->
                        BitmapFactory.decodeStream(stream)
                    }
                } else {
                    val conn = (URL(clean).openConnection() as HttpURLConnection).apply {
                        connectTimeout = 4000
                        readTimeout = 5000
                        instanceFollowRedirects = true
                    }
                    try {
                        conn.inputStream.use { stream ->
                            BitmapFactory.decodeStream(stream)
                        }
                    } finally {
                        conn.disconnect()
                    }
                }
                bmp?.also { urlBitmapCache.put(clean, it) }?.asImageBitmap()
            }.getOrNull()
        }
    }
    return state
}
