package com.openstation.launcher.ui.theme

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.openstation.launcher.R

/**
 * Curated Wallpaper & Theme Registry for OpenStation TV Launcher.
 * Retains theme definitions, persistence, and memory-safe sampled bitmap decoding
 * used by Compose UI screens, PanelBridge, and unit tests.
 */
object LiquidGlassKit {

    data class WallpaperTheme(
        val id: String,
        val title: String,
        val subtitle: String,
        val baseDarkHex: String,
        val primaryHex: String,
        val secondaryHex: String,
        val highlightHex: String,
        val useStagePhotoTint: Boolean = false
    )

    val THEMES: List<WallpaperTheme> = listOf(
        WallpaperTheme(
            id = "obsidian_gold",
            title = "Сумеречные горы",
            subtitle = "Озеро и горы",
            baseDarkHex = "#030509",
            primaryHex = "#94A3B8",
            secondaryHex = "#3B82F6",
            highlightHex = "#E2E8F0",
            useStagePhotoTint = false
        ),
        WallpaperTheme(
            id = "abyssal_cyan",
            title = "Арктический лёд",
            subtitle = "Холодный сапфир",
            baseDarkHex = "#020710",
            primaryHex = "#06B6D4",
            secondaryHex = "#2563EB",
            highlightHex = "#E0F2FE"
        ),
        WallpaperTheme(
            id = "nebula_violet",
            title = "Глубокий космос",
            subtitle = "Ультрамарин и туман",
            baseDarkHex = "#05040E",
            primaryHex = "#8B5CF6",
            secondaryHex = "#38BDF8",
            highlightHex = "#EDE9FE"
        ),
        WallpaperTheme(
            id = "liquid_mercury",
            title = "Жидкая платина",
            subtitle = "Серый монолит",
            baseDarkHex = "#05070B",
            primaryHex = "#CBD5E1",
            secondaryHex = "#64748B",
            highlightHex = "#F8FAFC"
        ),
        WallpaperTheme(
            id = "solar_amber",
            title = "Тёплый графит",
            subtitle = "Приглушённая бронза",
            baseDarkHex = "#0B0603",
            primaryHex = "#D4AF6A",
            secondaryHex = "#9A3412",
            highlightHex = "#FEF3C7"
        ),
        WallpaperTheme(
            id = "deep_emerald",
            title = "Северное сияние",
            subtitle = "Малахит и ночь",
            baseDarkHex = "#020A08",
            primaryHex = "#10B981",
            secondaryHex = "#0284C7",
            highlightHex = "#D1FAE5"
        )
    )

    private const val PREFS_UI = "openstation_ui"
    private const val KEY_WALLPAPER_ID = "wallpaper_theme_id"

    @Volatile
    var currentThemeId: String = "obsidian_gold"
        private set

    @Volatile
    var wallpaperVersion: Int = 0
        private set

    fun currentTheme(): WallpaperTheme =
        THEMES.firstOrNull { it.id == currentThemeId } ?: THEMES.first()

    fun saveThemeId(ctx: Context, id: String): Boolean =
        THEMES.any { it.id == id } && ctx.getSharedPreferences(PREFS_UI, Context.MODE_PRIVATE)
            .edit().putString(KEY_WALLPAPER_ID, id).commit()

    fun loadSavedThemeId(ctx: Context): String {
        val saved = ctx.getSharedPreferences(PREFS_UI, Context.MODE_PRIVATE)
            .getString(KEY_WALLPAPER_ID, "obsidian_gold") ?: "obsidian_gold"
        return THEMES.firstOrNull { it.id == saved }?.id ?: "obsidian_gold"
    }

    @Synchronized
    fun ensureInitialized(ctx: Context): WallpaperTheme {
        val saved = loadSavedThemeId(ctx)
        if (currentThemeId != saved) {
            setWallpaper(ctx, saved, persist = false)
        }
        return currentTheme()
    }

    @Synchronized
    fun setWallpaper(ctx: Context, themeId: String, persist: Boolean = true): WallpaperTheme {
        val theme = THEMES.firstOrNull { it.id == themeId } ?: THEMES.first()
        currentThemeId = theme.id
        if (persist) {
            ctx.getSharedPreferences(PREFS_UI, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_WALLPAPER_ID, theme.id)
                .apply()
        }
        wallpaperVersion++
        return theme
    }

    fun themeDrawableRes(themeId: String): Int = when (themeId) {
        "abyssal_cyan" -> R.drawable.wall_arctic_ice
        "nebula_violet" -> R.drawable.wall_deep_space
        "liquid_mercury" -> R.drawable.wall_liquid_platinum
        "solar_amber" -> R.drawable.wall_desert_dusk
        "deep_emerald" -> R.drawable.wall_aurora_lagoon
        else -> R.drawable.wall_alpine_twilight
    }

    internal fun computeInSampleSize(rawW: Int, rawH: Int, reqW: Int, reqH: Int): Int {
        if (rawW <= 0 || rawH <= 0 || reqW <= 0 || reqH <= 0) return 1
        var sample = 1
        if (rawW > reqW && rawH > reqH) {
            var halfW = rawW / 2
            var halfH = rawH / 2
            while (halfW >= reqW && halfH >= reqH) {
                sample *= 2
                halfW /= 2
                halfH /= 2
            }
        }
        return sample
    }

    fun decodeSampledResource(ctx: Context, resId: Int, reqW: Int, reqH: Int): Bitmap? {
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeResource(ctx.resources, resId, bounds)
            val opts = BitmapFactory.Options().apply {
                inPreferredConfig = Bitmap.Config.ARGB_8888
                inSampleSize = computeInSampleSize(bounds.outWidth, bounds.outHeight, reqW, reqH)
            }
            val raw = BitmapFactory.decodeResource(ctx.resources, resId, opts) ?: return null
            if (raw.width == reqW && raw.height == reqH) return raw
            val scaled = Bitmap.createScaledBitmap(raw, reqW, reqH, true)
            if (scaled !== raw) raw.recycle()
            scaled
        } catch (_: Throwable) {
            null
        }
    }

    fun loadThumbnail(ctx: Context, themeId: String, widthPx: Int, heightPx: Int): Bitmap? =
        decodeSampledResource(ctx, themeDrawableRes(themeId), widthPx.coerceAtLeast(32), heightPx.coerceAtLeast(18))
}
