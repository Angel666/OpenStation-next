package com.openstation.launcher.station

import android.content.Context
import android.content.Intent
import android.database.Cursor
import android.media.tv.TvContract
import android.net.Uri
import android.os.Build
import android.provider.BaseColumns
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

enum class TvRecommendationKind {
    MOVIE,
    CHANNEL
}

data class TvRecommendationItem(
    val id: String,
    val kind: TvRecommendationKind,
    val title: String,
    val subtitle: String,
    val appPackage: String,
    val appLabel: String,
    val imageUri: String,
    val intentUri: String,
    val fallbackChannelUri: String = "",
    val programType: Int = 0,
    val aspectRatio: Int = -1,
    val live: Boolean = false
)

data class TvChannelShelf(
    val key: String,
    val dbId: Long,
    val packageName: String,
    val appLabel: String,
    val title: String,
    val description: String = "",
    val type: String = "TYPE_PREVIEW",
    val logoUri: String = "",
    val appLinkIntentUri: String = "",
    val enabled: Boolean = true,
    val items: List<TvRecommendationItem> = emptyList()
)

data class TvHomeShelves(
    val movies: List<TvRecommendationItem> = emptyList(),
    val channels: List<TvRecommendationItem> = emptyList()
)

object TvChannelsRepository {
    private const val TAG = "TvChannelsRepo"
    private const val TYPE_PREVIEW = "TYPE_PREVIEW"
    private const val TYPE_LIVE_GROUP = "LIVE_TV_GROUP"
    private const val TYPE_CHANNEL = 6 // TvContract.PreviewPrograms.TYPE_CHANNEL on API 26+
    private const val ASPECT_16_9 = 0
    private const val ASPECT_3_2 = 1
    private const val ASPECT_4_3 = 2
    private const val PREFS_NAME = "openstation_tv_channels"
    private const val PREF_DISABLED_KEYS = "disabled_channel_keys"

    fun loadChannelShelves(context: Context, forceRefresh: Boolean = false): List<TvChannelShelf> {
        val pm = context.packageManager
        val appLabelCache = HashMap<String, String>()
        fun resolveAppLabel(pkg: String): String {
            if (pkg.isBlank()) return ""
            return appLabelCache.getOrPut(pkg) {
                runCatching {
                    pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
                }.getOrDefault(pkg)
            }
        }

        // Primary path: read via privileged openstationd (/api/tv/channels), which has full access to tv.db
        val daemonUrl = if (forceRefresh) {
            "http://127.0.0.1:8080/api/tv/channels?refresh=1"
        } else {
            "http://127.0.0.1:8080/api/tv/channels"
        }
        val daemonBody = httpGetString(daemonUrl)
        if (!daemonBody.isNullOrBlank()) {
            val parsed = parseDaemonChannelsResponse(daemonBody, ::resolveAppLabel)
            if (parsed != null) {
                return parsed
            }
        }

        // Fallback path: local ContentResolver (only sees own/permitted rows)
        return loadLocalChannelShelves(context, ::resolveAppLabel)
    }

    fun setChannelEnabled(context: Context, key: String, enabled: Boolean): List<TvChannelShelf>? {
        updateLocalDisabledPref(context, key, enabled)

        val pm = context.packageManager
        val appLabelCache = HashMap<String, String>()
        fun resolveAppLabel(pkg: String): String {
            if (pkg.isBlank()) return ""
            return appLabelCache.getOrPut(pkg) {
                runCatching {
                    pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
                }.getOrDefault(pkg)
            }
        }

        val req = JSONObject()
            .put("key", key)
            .put("enabled", enabled)
            .toString()
        val resp = httpPostJson("http://127.0.0.1:8080/api/tv/channels/config", req)
        if (!resp.isNullOrBlank()) {
            val parsed = parseDaemonChannelsResponse(resp, ::resolveAppLabel)
            if (parsed != null) return parsed
        }
        return null
    }

    fun refreshProviders(context: Context): List<TvChannelShelf>? {
        val pm = context.packageManager
        val appLabelCache = HashMap<String, String>()
        fun resolveAppLabel(pkg: String): String {
            if (pkg.isBlank()) return ""
            return appLabelCache.getOrPut(pkg) {
                runCatching {
                    pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
                }.getOrDefault(pkg)
            }
        }

        val resp = httpPostJson("http://127.0.0.1:8080/api/tv/channels/refresh", "{}")
        if (!resp.isNullOrBlank()) {
            val parsed = parseDaemonChannelsResponse(resp, ::resolveAppLabel)
            if (parsed != null) return parsed
        }

        // Fallback: ask known receivers from launcher side
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            runCatching {
                val queryIntent = Intent(TvContract.ACTION_INITIALIZE_PROGRAMS)
                val receivers = pm.queryBroadcastReceivers(queryIntent, 0)
                for (ri in receivers) {
                    val pkg = ri.activityInfo?.packageName ?: continue
                    val cls = ri.activityInfo?.name ?: continue
                    context.sendBroadcast(Intent(TvContract.ACTION_INITIALIZE_PROGRAMS).setClassName(pkg, cls))
                }
            }
        }
        return null
    }

    fun loadHomeShelves(context: Context): TvHomeShelves {
        val shelves = loadChannelShelves(context)
        val movies = ArrayList<TvRecommendationItem>()
        val channels = ArrayList<TvRecommendationItem>()
        for (shelf in shelves) {
            if (!shelf.enabled) continue
            for (item in shelf.items) {
                if (item.kind == TvRecommendationKind.CHANNEL) {
                    channels.add(item)
                } else {
                    movies.add(item)
                }
            }
        }
        return TvHomeShelves(movies = movies.take(24), channels = channels.take(24))
    }

    internal fun parseDaemonChannelsResponse(
        jsonBody: String,
        resolveAppLabel: (String) -> String
    ): List<TvChannelShelf>? {
        return runCatching {
            val root = JSONObject(jsonBody)
            val arr = root.optJSONArray("channels") ?: return@runCatching null
            val out = ArrayList<TvChannelShelf>(arr.length())
            for (i in 0 until arr.length()) {
                val chObj = arr.optJSONObject(i) ?: continue
                val key = chObj.optString("key").trim()
                if (key.isEmpty()) continue
                val dbId = chObj.optLong("dbId", -1L)
                val pkg = chObj.optString("packageName").trim()
                val title = chObj.optString("title").trim().ifBlank { resolveAppLabel(pkg) }
                if (title.isBlank()) continue
                val appLabel = resolveAppLabel(pkg)
                val desc = chObj.optString("description").trim()
                val type = chObj.optString("type", TYPE_PREVIEW).trim()
                val enabled = chObj.optBoolean("enabled", true)
                val appLinkIntent = chObj.optString("appLinkIntentUri").trim()
                val logoUrl = chObj.optString("logoUrl").trim()
                val fallbackChannelUri = if (dbId >= 0) {
                    "content://android.media.tv/channel/$dbId"
                } else ""

                val itemsArr = chObj.optJSONArray("programs") ?: JSONArray()
                val items = ArrayList<TvRecommendationItem>(itemsArr.length())
                val seenIds = HashSet<String>()
                for (j in 0 until itemsArr.length()) {
                    val pObj = itemsArr.optJSONObject(j) ?: continue
                    val pTitle = pObj.optString("title").trim()
                    if (pTitle.isEmpty()) continue
                    val pId = pObj.optString("id").ifBlank { "${key}_$j" }
                    if (!seenIds.add(pId)) continue

                    val pType = pObj.optInt("programType", 0)
                    val aspect = pObj.optInt("aspectRatio", -1)
                    val live = pObj.optBoolean("live", false)
                    val pSub = pObj.optString("subtitle").trim().ifBlank { appLabel }
                    val poster = pObj.optString("posterUri").trim()
                    val thumb = pObj.optString("thumbnailUri").trim()
                    val img = poster.ifBlank { thumb.ifBlank { logoUrl } }
                    val intentStr = pObj.optString("intentUri").trim().ifBlank { appLinkIntent }
                    val chDbId = pObj.optLong("channelDbId", dbId)
                    val chFallback = if (chDbId >= 0) "content://android.media.tv/channel/$chDbId" else fallbackChannelUri

                    val isChan = (type == TYPE_LIVE_GROUP) || live || isTvChannelProgramType(pType)
                    items.add(
                        TvRecommendationItem(
                            id = pId,
                            kind = if (isChan) TvRecommendationKind.CHANNEL else TvRecommendationKind.MOVIE,
                            title = pTitle,
                            subtitle = pSub,
                            appPackage = pkg,
                            appLabel = appLabel,
                            imageUri = img,
                            intentUri = intentStr,
                            fallbackChannelUri = chFallback,
                            programType = pType,
                            aspectRatio = aspect,
                            live = live
                        )
                    )
                }

                out.add(
                    TvChannelShelf(
                        key = key,
                        dbId = dbId,
                        packageName = pkg,
                        appLabel = appLabel,
                        title = title,
                        description = desc,
                        type = type,
                        logoUri = logoUrl,
                        appLinkIntentUri = appLinkIntent,
                        enabled = enabled,
                        items = items
                    )
                )
            }
            out
        }.getOrNull()
    }

    internal fun isLandscapeCard(item: TvRecommendationItem, shelf: TvChannelShelf): Boolean {
        if (shelf.type == TYPE_LIVE_GROUP || item.live || isTvChannelProgramType(item.programType)) {
            return true
        }
        return item.aspectRatio == ASPECT_16_9 ||
            item.aspectRatio == ASPECT_3_2 ||
            item.aspectRatio == ASPECT_4_3
    }

    internal fun isTvChannelProgramType(programType: Int): Boolean {
        return programType == TYPE_CHANNEL
    }

    fun buildLaunchIntent(context: Context, item: TvRecommendationItem): Intent? {
        if (item.intentUri.isNotBlank()) {
            val parsed = runCatching {
                Intent.parseUri(item.intentUri, Intent.URI_INTENT_SCHEME).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            }.getOrNull()
            if (parsed != null && parsed.resolveActivity(context.packageManager) != null) {
                return parsed
            }
        }
        if (item.fallbackChannelUri.isNotBlank()) {
            val viewIntent = Intent(Intent.ACTION_VIEW, Uri.parse(item.fallbackChannelUri)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (viewIntent.resolveActivity(context.packageManager) != null) {
                return viewIntent
            }
        }
        if (item.appPackage.isNotBlank()) {
            return runCatching {
                context.packageManager.getLeanbackLaunchIntentForPackage(item.appPackage)
                    ?: context.packageManager.getLaunchIntentForPackage(item.appPackage)
            }.getOrNull()?.apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
        }
        return null
    }

    fun buildChannelLinkIntent(context: Context, shelf: TvChannelShelf): Intent? {
        if (shelf.appLinkIntentUri.isNotBlank()) {
            val parsed = runCatching {
                Intent.parseUri(shelf.appLinkIntentUri, Intent.URI_INTENT_SCHEME).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            }.getOrNull()
            if (parsed != null && parsed.resolveActivity(context.packageManager) != null) {
                return parsed
            }
        }
        if (shelf.packageName.isNotBlank()) {
            return runCatching {
                context.packageManager.getLeanbackLaunchIntentForPackage(shelf.packageName)
                    ?: context.packageManager.getLaunchIntentForPackage(shelf.packageName)
            }.getOrNull()?.apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
        }
        return null
    }

    private fun getLocalDisabledKeys(context: Context): Set<String> {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getStringSet(PREF_DISABLED_KEYS, emptySet())
            .orEmpty()
    }

    private fun updateLocalDisabledPref(context: Context, key: String, enabled: Boolean) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val next = HashSet(prefs.getStringSet(PREF_DISABLED_KEYS, emptySet()).orEmpty())
        if (enabled) next.remove(key) else next.add(key)
        prefs.edit().putStringSet(PREF_DISABLED_KEYS, next).apply()
    }

    private fun loadLocalChannelShelves(
        context: Context,
        resolveAppLabel: (String) -> String
    ): List<TvChannelShelf> {
        val disabledKeys = getLocalDisabledKeys(context)
        val channelsById = LinkedHashMap<Long, ChannelRow>()
        queryChannels(context).forEach { ch ->
            channelsById[ch.id] = ch
        }
        val nowMs = System.currentTimeMillis()
        val currentProgramsByChannel = queryCurrentEpgPrograms(context, nowMs)
        val previewPrograms = queryPreviewPrograms(context)
        val watchNextPrograms = queryWatchNextPrograms(context)

        val previewByChannelId = LinkedHashMap<Long, MutableList<TvRecommendationItem>>()
        for (pp in previewPrograms) {
            val ch = channelsById[pp.channelId]
            val pkg = pp.packageName.ifBlank { ch?.packageName.orEmpty() }
            if (pkg.isBlank()) continue
            val appLabel = resolveAppLabel(pkg)
            val isChan = isTvChannelProgramType(pp.type)
            val img = pp.posterArtUri.ifBlank { pp.thumbnailUri.ifBlank { ch?.logoUri.orEmpty() } }
            val intentStr = pp.intentUri.ifBlank { ch?.appLinkIntentUri.orEmpty() }
            val item = TvRecommendationItem(
                id = "pp_${pp.id}",
                kind = if (isChan) TvRecommendationKind.CHANNEL else TvRecommendationKind.MOVIE,
                title = pp.title,
                subtitle = pp.subtitle.ifBlank { appLabel },
                appPackage = pkg,
                appLabel = appLabel,
                imageUri = img,
                intentUri = intentStr,
                fallbackChannelUri = ch?.channelUri.orEmpty(),
                programType = pp.type,
                aspectRatio = -1,
                live = false
            )
            previewByChannelId.getOrPut(pp.channelId) { ArrayList() }.add(item)
        }

        val shelves = ArrayList<TvChannelShelf>()
        val seenKeys = HashSet<String>()
        val liveByPkg = LinkedHashMap<String, MutableList<TvRecommendationItem>>()

        for (ch in channelsById.values) {
            if (ch.type == TYPE_PREVIEW) {
                val baseKey = "${ch.packageName}:${ch.displayName.ifBlank { "ch_${ch.id}" }}"
                var key = baseKey
                var idx = 2
                while (!seenKeys.add(key)) key = "$baseKey#${idx++}"
                shelves.add(
                    TvChannelShelf(
                        key = key,
                        dbId = ch.id,
                        packageName = ch.packageName,
                        appLabel = resolveAppLabel(ch.packageName),
                        title = ch.displayName.ifBlank { resolveAppLabel(ch.packageName) },
                        description = ch.description,
                        type = TYPE_PREVIEW,
                        logoUri = ch.logoUri,
                        appLinkIntentUri = ch.appLinkIntentUri,
                        enabled = key !in disabledKeys,
                        items = previewByChannelId[ch.id].orEmpty().take(40)
                    )
                )
            } else if (ch.browsable) {
                val epg = currentProgramsByChannel[ch.id]
                val title = ch.displayName.ifBlank { epg?.title.orEmpty() }.ifBlank { continue }
                val sub = when {
                    epg != null && epg.title.isNotBlank() -> epg.title
                    ch.displayNumber.isNotBlank() -> "Канал ${ch.displayNumber}"
                    ch.description.isNotBlank() -> ch.description
                    else -> resolveAppLabel(ch.packageName)
                }
                val img = epg?.posterArtUri?.takeIf { it.isNotBlank() }
                    ?: epg?.thumbnailUri?.takeIf { it.isNotBlank() }
                    ?: ch.logoUri
                liveByPkg.getOrPut(ch.packageName) { ArrayList() }.add(
                    TvRecommendationItem(
                        id = "ch_${ch.id}",
                        kind = TvRecommendationKind.CHANNEL,
                        title = title,
                        subtitle = sub,
                        appPackage = ch.packageName,
                        appLabel = resolveAppLabel(ch.packageName),
                        imageUri = img,
                        intentUri = ch.appLinkIntentUri,
                        fallbackChannelUri = ch.channelUri,
                        programType = TYPE_CHANNEL,
                        aspectRatio = -1,
                        live = true
                    )
                )
            }
        }

        for ((pkg, items) in liveByPkg) {
            val key = "$pkg:__live_tv__"
            shelves.add(
                TvChannelShelf(
                    key = key,
                    dbId = -2L,
                    packageName = pkg,
                    appLabel = resolveAppLabel(pkg),
                    title = "ТВ каналы",
                    type = TYPE_LIVE_GROUP,
                    enabled = key !in disabledKeys,
                    items = items.take(40)
                )
            )
        }

        val wnItems = watchNextPrograms.mapNotNull { wn ->
            if (wn.title.isBlank() || wn.packageName.isBlank()) null
            else TvRecommendationItem(
                id = "wn_${wn.id}",
                kind = TvRecommendationKind.MOVIE,
                title = wn.title,
                subtitle = wn.subtitle.ifBlank { resolveAppLabel(wn.packageName) },
                appPackage = wn.packageName,
                appLabel = resolveAppLabel(wn.packageName),
                imageUri = wn.posterArtUri.ifBlank { wn.thumbnailUri },
                intentUri = wn.intentUri,
                programType = wn.type,
                aspectRatio = -1,
                live = false
            )
        }
        if (wnItems.isNotEmpty()) {
            val key = "__system__:watch_next"
            shelves.add(
                TvChannelShelf(
                    key = key,
                    dbId = -3L,
                    packageName = wnItems.first().appPackage,
                    appLabel = "Android TV",
                    title = "Смотреть далее",
                    type = "WATCH_NEXT",
                    enabled = key !in disabledKeys,
                    items = wnItems.take(40)
                )
            )
        }

        return shelves
    }

    private fun httpGetString(urlStr: String): String? {
        return runCatching {
            val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                connectTimeout = 1500
                readTimeout = 2500
            }
            try {
                if (conn.responseCode in 200..299) {
                    conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                } else null
            } finally {
                conn.disconnect()
            }
        }.getOrNull()
    }

    private fun httpPostJson(urlStr: String, body: String): String? {
        return runCatching {
            val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                connectTimeout = 1500
                readTimeout = 4000
                setRequestProperty("Content-Type", "application/json")
            }
            try {
                conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
                if (conn.responseCode in 200..299) {
                    conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                } else null
            } finally {
                conn.disconnect()
            }
        }.getOrNull()
    }

    private data class ChannelRow(
        val id: Long,
        val packageName: String,
        val displayName: String,
        val displayNumber: String,
        val description: String,
        val type: String,
        val browsable: Boolean,
        val appLinkIntentUri: String,
        val logoUri: String,
        val channelUri: String
    )

    private data class ProgramRow(
        val id: Long,
        val channelId: Long,
        val packageName: String,
        val type: Int,
        val title: String,
        val subtitle: String,
        val posterArtUri: String,
        val thumbnailUri: String,
        val intentUri: String
    )

    private fun queryChannels(context: Context): List<ChannelRow> {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return emptyList()
        val out = ArrayList<ChannelRow>()
        runCatching {
            val uri = TvContract.Channels.CONTENT_URI
            context.contentResolver.query(uri, null, null, null, null)?.use { c ->
                val idxId = c.getColumnIndex(BaseColumns._ID)
                val idxPkg = c.getColumnIndex(TvContract.Channels.COLUMN_PACKAGE_NAME)
                val idxName = c.getColumnIndex(TvContract.Channels.COLUMN_DISPLAY_NAME)
                val idxNum = c.getColumnIndex(TvContract.Channels.COLUMN_DISPLAY_NUMBER)
                val idxDesc = c.getColumnIndex(TvContract.Channels.COLUMN_DESCRIPTION)
                val idxType = c.getColumnIndex(TvContract.Channels.COLUMN_TYPE)
                val idxBrow = c.getColumnIndex("browsable")
                val idxIntent = c.getColumnIndex(TvContract.Channels.COLUMN_APP_LINK_INTENT_URI)
                val idxPoster = c.getColumnIndex(TvContract.Channels.COLUMN_APP_LINK_POSTER_ART_URI)

                while (c.moveToNext()) {
                    val id = if (idxId >= 0) c.getLong(idxId) else continue
                    val chUri = TvContract.buildChannelUri(id).toString()
                    val logoFallback = TvContract.buildChannelLogoUri(id).toString()
                    out.add(
                        ChannelRow(
                            id = id,
                            packageName = c.optStr(idxPkg),
                            displayName = c.optStr(idxName),
                            displayNumber = c.optStr(idxNum),
                            description = c.optStr(idxDesc),
                            type = c.optStr(idxType),
                            browsable = idxBrow < 0 || c.getInt(idxBrow) != 0,
                            appLinkIntentUri = c.optStr(idxIntent),
                            logoUri = c.optStr(idxPoster).ifBlank { logoFallback },
                            channelUri = chUri
                        )
                    )
                }
            }
        }.onFailure {
            Log.d(TAG, "queryChannels skipped: ${it.message}")
        }
        return out
    }

    private fun queryPreviewPrograms(context: Context): List<ProgramRow> {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return emptyList()
        return queryProgramTable(
            context = context,
            uri = TvContract.PreviewPrograms.CONTENT_URI,
            hasBrowsableColumn = true
        )
    }

    private fun queryWatchNextPrograms(context: Context): List<ProgramRow> {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return emptyList()
        return queryProgramTable(
            context = context,
            uri = TvContract.WatchNextPrograms.CONTENT_URI,
            hasBrowsableColumn = true
        )
    }

    private fun queryProgramTable(
        context: Context,
        uri: Uri,
        hasBrowsableColumn: Boolean
    ): List<ProgramRow> {
        val out = ArrayList<ProgramRow>()
        runCatching {
            context.contentResolver.query(uri, null, null, null, null)?.use { c ->
                val idxId = c.getColumnIndex(BaseColumns._ID)
                val idxCh = c.getColumnIndex("channel_id")
                val idxPkg = c.getColumnIndex("package_name")
                val idxType = c.getColumnIndex("type")
                val idxTitle = c.getColumnIndex("title")
                val idxDesc = c.getColumnIndex("short_description")
                val idxPoster = c.getColumnIndex("poster_art_uri")
                val idxThumb = c.getColumnIndex("thumbnail_uri")
                val idxIntent = c.getColumnIndex("intent_uri")
                val idxBrow = if (hasBrowsableColumn) c.getColumnIndex("browsable") else -1

                while (c.moveToNext()) {
                    if (idxBrow >= 0 && c.getInt(idxBrow) == 0) continue
                    val id = if (idxId >= 0) c.getLong(idxId) else 0L
                    val title = c.optStr(idxTitle)
                    if (title.isBlank()) continue
                    out.add(
                        ProgramRow(
                            id = id,
                            channelId = if (idxCh >= 0) c.getLong(idxCh) else -1L,
                            packageName = c.optStr(idxPkg),
                            type = if (idxType >= 0) c.getInt(idxType) else 0,
                            title = title,
                            subtitle = c.optStr(idxDesc),
                            posterArtUri = c.optStr(idxPoster),
                            thumbnailUri = c.optStr(idxThumb),
                            intentUri = c.optStr(idxIntent)
                        )
                    )
                }
            }
        }.onFailure {
            Log.d(TAG, "queryProgramTable($uri) skipped: ${it.message}")
        }
        return out
    }

    private fun queryCurrentEpgPrograms(context: Context, nowMs: Long): Map<Long, ProgramRow> {
        val map = HashMap<Long, ProgramRow>()
        runCatching {
            val uri = TvContract.Programs.CONTENT_URI
            val sel = "start_time_utc_millis <= ? AND end_time_utc_millis >= ?"
            val args = arrayOf(nowMs.toString(), nowMs.toString())
            context.contentResolver.query(uri, null, sel, args, null)?.use { c ->
                val idxId = c.getColumnIndex(BaseColumns._ID)
                val idxCh = c.getColumnIndex(TvContract.Programs.COLUMN_CHANNEL_ID)
                val idxPkg = c.getColumnIndex("package_name")
                val idxTitle = c.getColumnIndex(TvContract.Programs.COLUMN_TITLE)
                val idxDesc = c.getColumnIndex(TvContract.Programs.COLUMN_SHORT_DESCRIPTION)
                val idxPoster = c.getColumnIndex(TvContract.Programs.COLUMN_POSTER_ART_URI)
                val idxThumb = c.getColumnIndex(TvContract.Programs.COLUMN_THUMBNAIL_URI)

                while (c.moveToNext()) {
                    val chId = if (idxCh >= 0) c.getLong(idxCh) else continue
                    if (map.containsKey(chId)) continue
                    val title = c.optStr(idxTitle)
                    if (title.isBlank()) continue
                    map[chId] = ProgramRow(
                        id = if (idxId >= 0) c.getLong(idxId) else 0L,
                        channelId = chId,
                        packageName = c.optStr(idxPkg),
                        type = TYPE_CHANNEL,
                        title = title,
                        subtitle = c.optStr(idxDesc),
                        posterArtUri = c.optStr(idxPoster),
                        thumbnailUri = c.optStr(idxThumb),
                        intentUri = ""
                    )
                }
            }
        }.onFailure {
            Log.d(TAG, "queryCurrentEpgPrograms skipped: ${it.message}")
        }
        return map
    }

    private fun Cursor.optStr(idx: Int): String =
        if (idx >= 0 && !isNull(idx)) (getString(idx) ?: "") else ""
}
