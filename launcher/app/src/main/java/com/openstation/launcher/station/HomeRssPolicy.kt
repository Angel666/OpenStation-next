package com.openstation.launcher.station

import org.json.JSONArray
import org.json.JSONObject

data class HomeRssItem(
    val title: String,
    val summary: String,
    val link: String,
    val sourceId: String,
    val sourceName: String,
    val pubDate: String,
    val pubTs: Long
)

data class RssFeedSnapshot(
    val enabled: Boolean,
    val refreshing: Boolean,
    val showSource: Boolean,
    val tickerSpeed: String,
    val updatedAt: Long,
    val enabledSourcesCount: Int,
    val totalSourcesCount: Int,
    val items: List<HomeRssItem>
)

data class RssArticleResult(
    val ok: Boolean,
    val text: String,
    val error: String
)

object HomeRssPolicy {
    fun normalizeTickerSpeed(raw: String?): String = when (raw?.trim()?.lowercase()) {
        "slow", "fast" -> raw.trim().lowercase()
        else -> "normal"
    }

    fun marqueeVelocityDp(speed: String?): Int = when (normalizeTickerSpeed(speed)) {
        "slow" -> 28
        "fast" -> 74
        else -> 48
    }

    fun parseFeedJson(rawJson: String): RssFeedSnapshot? {
        if (rawJson.isBlank()) return null
        return runCatching {
            parseFeedObject(JSONObject(rawJson))
        }.getOrNull()
    }

    fun parseFromPluginsListJson(rawJson: String): RssFeedSnapshot? {
        if (rawJson.isBlank()) return null
        return runCatching {
            val root = JSONObject(rawJson)
            val arr = root.optJSONArray("plugins") ?: return@runCatching null
            for (i in 0 until arr.length()) {
                val p = arr.optJSONObject(i) ?: continue
                if (p.optString("id") == "rss") {
                    val enabled = p.optBoolean("enabled", true)
                    val rt = p.optJSONObject("runtime")
                    if (rt != null) {
                        return@runCatching parseFeedObject(rt, fallbackEnabled = enabled)
                    }
                    val settings = p.optJSONObject("settings")
                    return@runCatching RssFeedSnapshot(
                        enabled = enabled,
                        refreshing = false,
                        showSource = settings?.optBoolean("showSource", true) ?: true,
                        tickerSpeed = normalizeTickerSpeed(settings?.optString("tickerSpeed")),
                        updatedAt = 0L,
                        enabledSourcesCount = 0,
                        totalSourcesCount = 0,
                        items = emptyList()
                    )
                }
            }
            null
        }.getOrNull()
    }

    fun parseFeedObject(obj: JSONObject, fallbackEnabled: Boolean = true): RssFeedSnapshot {
        val settings = obj.optJSONObject("settings")
        val showSource = when {
            obj.has("showSource") -> obj.optBoolean("showSource", true)
            settings != null -> settings.optBoolean("showSource", true)
            else -> true
        }
        val speedRaw = obj.optString("tickerSpeed").ifBlank {
            settings?.optString("tickerSpeed").orEmpty()
        }
        val itemsArr = obj.optJSONArray("items") ?: JSONArray()
        val items = buildList {
            for (i in 0 until itemsArr.length()) {
                val o = itemsArr.optJSONObject(i) ?: continue
                val title = o.optString("title").trim()
                if (title.isEmpty()) continue
                add(
                    HomeRssItem(
                        title = title,
                        summary = o.optString("summary").trim(),
                        link = o.optString("link").trim(),
                        sourceId = o.optString("sourceId").trim(),
                        sourceName = o.optString("sourceName").trim(),
                        pubDate = o.optString("pubDate").trim(),
                        pubTs = o.optLong("pubTs", 0L)
                    )
                )
            }
        }
        return RssFeedSnapshot(
            enabled = obj.optBoolean("enabled", fallbackEnabled),
            refreshing = obj.optBoolean("refreshing", false),
            showSource = showSource,
            tickerSpeed = normalizeTickerSpeed(speedRaw),
            updatedAt = obj.optLong("updatedAt", 0L),
            enabledSourcesCount = obj.optInt("enabledSourcesCount", 0),
            totalSourcesCount = obj.optInt("totalSourcesCount", 0),
            items = items
        )
    }

    fun buildTickerLine(items: List<HomeRssItem>, showSource: Boolean): String {
        if (items.isEmpty()) return ""
        return items.joinToString(separator = "   ·   ") { item ->
            val src = item.sourceName.ifBlank { item.sourceId }
            if (showSource && src.isNotBlank()) "[$src] ${item.title}" else item.title
        }
    }

    fun parseArticleJson(rawJson: String): RssArticleResult? {
        if (rawJson.isBlank()) return null
        return runCatching {
            val obj = JSONObject(rawJson)
            RssArticleResult(
                ok = obj.optBoolean("ok", false),
                text = obj.optString("text").trim(),
                error = obj.optString("error").trim()
            )
        }.getOrNull()
    }

    fun pickBestArticleText(summary: String, fetchedText: String): String {
        val s = summary.trim()
        val f = fetchedText.trim()
        return if (f.length >= s.length && f.isNotEmpty()) f else s
    }
}
