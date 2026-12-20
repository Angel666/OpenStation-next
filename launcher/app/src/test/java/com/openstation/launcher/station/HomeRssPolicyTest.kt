package com.openstation.launcher.station

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeRssPolicyTest {

    @Test
    fun parsesDirectFeedJsonAndBuildsTickerString() {
        val raw = """
            {
              "ok": true,
              "enabled": true,
              "refreshing": false,
              "updatedAt": 1797760000,
              "showSource": true,
              "tickerSpeed": "fast",
              "enabledSourcesCount": 2,
              "totalSourcesCount": 6,
              "items": [
                {
                  "title": "Главная новость дня",
                  "summary": "Краткое описание",
                  "link": "https://lenta.ru/news/1",
                  "sourceId": "lenta",
                  "sourceName": "Lenta.ru",
                  "pubDate": "20.12 14:30",
                  "pubTs": 1797760000
                },
                {
                  "title": "Технологический анонс",
                  "sourceId": "habr",
                  "sourceName": "Хабр",
                  "pubDate": "20.12 14:15",
                  "pubTs": 1797759100
                }
              ]
            }
        """.trimIndent()

        val snap = HomeRssPolicy.parseFeedJson(raw)
        assertNotNull(snap)
        assertTrue(snap!!.enabled)
        assertTrue(snap.showSource)
        assertEquals("fast", snap.tickerSpeed)
        assertEquals(74, HomeRssPolicy.marqueeVelocityDp(snap.tickerSpeed))
        assertEquals(2, snap.items.size)
        assertEquals(
            "[Lenta.ru] Главная новость дня   ·   [Хабр] Технологический анонс",
            HomeRssPolicy.buildTickerLine(snap.items, showSource = true)
        )
        assertEquals(
            "Главная новость дня   ·   Технологический анонс",
            HomeRssPolicy.buildTickerLine(snap.items, showSource = false)
        )
    }

    @Test
    fun parsesRssFromPluginsListWhenDisabled() {
        val raw = """
            {
              "plugins": [
                {"id": "dsp", "enabled": true},
                {
                  "id": "rss",
                  "enabled": false,
                  "settings": {"showSource": false, "tickerSpeed": "slow"},
                  "runtime": {
                    "enabled": false,
                    "showSource": false,
                    "tickerSpeed": "slow",
                    "items": []
                  }
                }
              ]
            }
        """.trimIndent()

        val snap = HomeRssPolicy.parseFromPluginsListJson(raw)
        assertNotNull(snap)
        assertFalse(snap!!.enabled)
        assertFalse(snap.showSource)
        assertEquals("slow", snap.tickerSpeed)
        assertEquals(28, HomeRssPolicy.marqueeVelocityDp(snap.tickerSpeed))
        assertTrue(snap.items.isEmpty())
    }

    @Test
    fun parsesArticleResponseAndPrefersLongerText() {
        val okRaw = """{"ok":true,"text":"Первый абзац.\n\nВторой абзац."}"""
        val res = HomeRssPolicy.parseArticleJson(okRaw)
        assertNotNull(res)
        assertTrue(res!!.ok)
        assertEquals("Первый абзац.\n\nВторой абзац.", res.text)
        assertEquals("Первый абзац.\n\nВторой абзац.", HomeRssPolicy.pickBestArticleText("Короткий анонс", res.text))
        assertEquals("Длинный RSS текст с подробностями", HomeRssPolicy.pickBestArticleText("Длинный RSS текст с подробностями", "Короче"))

        val errRaw = """{"ok":false,"error":"Источник недоступен"}"""
        val errRes = HomeRssPolicy.parseArticleJson(errRaw)
        assertNotNull(errRes)
        assertFalse(errRes!!.ok)
        assertEquals("Источник недоступен", errRes.error)
    }
}
