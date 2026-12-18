package com.openstation.launcher.station

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FavoriteAppsPolicyTest {

    @Test
    fun defaultFavoritesIncludePreferredAndCapAtMaxCount() {
        val available = listOf(
            "com.example.a",
            StationAppsPolicy.PKG_RADIO,
            "com.example.b",
            StationAppsPolicy.PKG_YANDEX_MUSIC,
            "com.example.c",
            "com.example.d",
            "com.example.e",
            StationAppsPolicy.PKG_OPENSTATION_APPS,
            "com.example.f",
            "com.example.g"
        )
        val result = FavoriteAppsPolicy.resolveFavorites(
            availablePackages = available,
            savedFavorites = null,
            hasUserCustomized = false
        )
        assertEquals(FavoriteAppsPolicy.DEFAULT_MAX_COUNT, result.size)
        assertTrue(StationAppsPolicy.PKG_OPENSTATION_APPS in result)
        assertTrue(StationAppsPolicy.PKG_YANDEX_MUSIC in result)
        assertTrue(StationAppsPolicy.PKG_RADIO in result)
    }

    @Test
    fun userCustomizedFavoritesAreFilteredAgainstInstalledPackages() {
        val available = listOf(StationAppsPolicy.PKG_OPENSTATION_APPS, "org.smarttube.stable")
        val saved = setOf("org.smarttube.stable", "com.removed.app")
        val result = FavoriteAppsPolicy.resolveFavorites(
            availablePackages = available,
            savedFavorites = saved,
            hasUserCustomized = true
        )
        assertEquals(setOf("org.smarttube.stable"), result)
    }

    @Test
    fun userCustomizedEmptyFavoritesStaysEmpty() {
        val result = FavoriteAppsPolicy.resolveFavorites(
            availablePackages = listOf(StationAppsPolicy.PKG_OPENSTATION_APPS),
            savedFavorites = emptySet(),
            hasUserCustomized = true
        )
        assertTrue(result.isEmpty())
    }

    @Test
    fun toggleFavoriteAddsAndRemovesPackages() {
        val initial = setOf("a", "b")
        val added = FavoriteAppsPolicy.toggleFavorite(initial, "c")
        assertEquals(setOf("a", "b", "c"), added)
        val removed = FavoriteAppsPolicy.toggleFavorite(added, "b")
        assertEquals(setOf("a", "c"), removed)
        assertFalse("b" in removed)
    }
}
