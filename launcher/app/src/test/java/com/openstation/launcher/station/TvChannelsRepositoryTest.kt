package com.openstation.launcher.station

import android.media.tv.TvContract
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TvChannelsRepositoryTest {

    @Test
    fun channelProgramTypeIsClassifiedAsChannelAndMovieTypesAreNot() {
        assertTrue(TvChannelsRepository.isTvChannelProgramType(TvContract.PreviewPrograms.TYPE_CHANNEL))
        assertFalse(TvChannelsRepository.isTvChannelProgramType(TvContract.PreviewPrograms.TYPE_MOVIE))
        assertFalse(TvChannelsRepository.isTvChannelProgramType(TvContract.PreviewPrograms.TYPE_TV_SERIES))
        assertFalse(TvChannelsRepository.isTvChannelProgramType(TvContract.PreviewPrograms.TYPE_CLIP))
    }

    @Test
    fun parsesMultipleChannelsFromSamePackageWithEnabledFlagsAndCardOrientation() {
        val json = """
            {
              "ok": true,
              "channels": [
                {
                  "key": "com.tv.torwall:top_week",
                  "dbId": 1,
                  "packageName": "com.tv.torwall",
                  "title": "ТОП Фильмы недели — TorWall",
                  "type": "TYPE_PREVIEW",
                  "enabled": true,
                  "appLinkIntentUri": "torwall://catalog",
                  "logoUrl": "http://127.0.0.1:8080/api/tv/logo?id=1",
                  "programs": [
                    {
                      "id": "pp_1",
                      "channelDbId": 1,
                      "title": "Дюна: Часть третья",
                      "subtitle": "Фантастика",
                      "posterUri": "https://image.tmdb.org/t/p/w342/a.jpg",
                      "intentUri": "torwall://movie/1",
                      "programType": 0,
                      "aspectRatio": -1,
                      "live": false
                    }
                  ]
                },
                {
                  "key": "com.tv.torwall:new_series",
                  "dbId": 2,
                  "packageName": "com.tv.torwall",
                  "title": "Новые сериалы — TorWall",
                  "type": "TYPE_PREVIEW",
                  "enabled": false,
                  "programs": [
                    {
                      "id": "pp_2",
                      "channelDbId": 2,
                      "title": "Сериал 1",
                      "posterUri": "https://example.com/16_9.jpg",
                      "programType": 1,
                      "aspectRatio": 0,
                      "live": false
                    }
                  ]
                },
                {
                  "key": "com.iptv.televizor:televizor_recommendations",
                  "dbId": 3,
                  "packageName": "com.iptv.televizor",
                  "title": "TeleVizor TV",
                  "type": "TYPE_PREVIEW",
                  "enabled": true,
                  "programs": [
                    {
                      "id": "pp_3",
                      "channelDbId": 3,
                      "title": "Первый канал",
                      "subtitle": "Новости",
                      "programType": 6,
                      "aspectRatio": -1,
                      "live": true
                    }
                  ]
                }
              ]
            }
        """.trimIndent()

        val shelves = TvChannelsRepository.parseDaemonChannelsResponse(json) { pkg ->
            when (pkg) {
                "com.tv.torwall" -> "TorWall"
                "com.iptv.televizor" -> "Televizor"
                else -> pkg
            }
        }
        assertNotNull(shelves)
        assertEquals(3, shelves!!.size)

        val torTop = shelves[0]
        assertTrue(torTop.enabled)
        assertEquals("TorWall", torTop.appLabel)
        assertEquals(1, torTop.items.size)
        assertFalse(TvChannelsRepository.isLandscapeCard(torTop.items[0], torTop))

        val torSeries = shelves[1]
        assertFalse(torSeries.enabled)
        assertTrue(TvChannelsRepository.isLandscapeCard(torSeries.items[0], torSeries))

        val tvShelf = shelves[2]
        assertTrue(tvShelf.enabled)
        assertEquals(TvRecommendationKind.CHANNEL, tvShelf.items[0].kind)
        assertTrue(TvChannelsRepository.isLandscapeCard(tvShelf.items[0], tvShelf))
    }
}
