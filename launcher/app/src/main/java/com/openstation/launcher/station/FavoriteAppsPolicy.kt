package com.openstation.launcher.station

/**
 * Pure policy for managing favorite APK shortcuts on the Home screen.
 */
object FavoriteAppsPolicy {
    const val DEFAULT_MAX_COUNT = 8

    fun resolveFavorites(
        availablePackages: List<String>,
        savedFavorites: Set<String>?,
        hasUserCustomized: Boolean
    ): Set<String> {
        val valid = availablePackages.toSet()
        if (hasUserCustomized && savedFavorites != null) {
            return savedFavorites.filter { it in valid }.toSet()
        }
        val defaults = LinkedHashSet<String>()
        val preferred = listOf(
            StationAppsPolicy.PKG_OPENSTATION_APPS,
            StationAppsPolicy.PKG_YANDEX_MUSIC,
            StationAppsPolicy.PKG_RADIO
        )
        for (p in preferred) {
            if (p in valid) defaults.add(p)
        }
        for (p in availablePackages) {
            if (defaults.size >= DEFAULT_MAX_COUNT) break
            defaults.add(p)
        }
        return defaults
    }

    fun toggleFavorite(currentFavorites: Set<String>, pkg: String): Set<String> {
        val clean = pkg.trim()
        if (clean.isEmpty()) return currentFavorites
        val next = LinkedHashSet(currentFavorites)
        if (!next.add(clean)) {
            next.remove(clean)
        }
        return next
    }
}
