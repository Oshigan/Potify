package com.music.spotui.data.api

import app.myspoti.api.LibraryFilter
import app.myspoti.api.MediaKind
import app.myspoti.api.best
import app.myspoti.host.android.MyspotiRuntime
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import org.json.JSONArray
import org.json.JSONObject

/**
 * A playlist the user can add tracks to, for the "Add to playlist" pickers. With a
 * [folderUri] the row is a library folder instead, opened in place.
 */
data class EditablePlaylist(
    val id: String,
    val name: String,
    val trackCount: Int,
    val imageUrl: String?,
    val folderUri: String? = null,
) {
    val isFolder: Boolean get() = folderUri != null
}

object EditablePlaylists {
    /** Ids of the playlists this account can change, read at most every [IDS_TTL_MS]. */
    @Volatile private var ids: Set<String>? = null
    @Volatile private var counts: Map<String, Int> = emptyMap()
    @Volatile private var idsAt = 0L
    @Volatile private var idsLoaded = false
    private const val IDS_TTL_MS = 5 * 60_000L

    /**
     * The pickers' last lists ([ALL] for [loadWithCovers], a folder's uri or [ROOT] for [level]):
     * shown at once while they are read again. Reported: a minute of "Loading playlists" each
     * time a song was saved to a playlist (#145).
     */
    private val shown = java.util.concurrent.ConcurrentHashMap<String, List<EditablePlaylist>>()
    /** Playlist uri → the library's cover, kept so the library is walked again only for a new playlist. */
    private val covers = java.util.concurrent.ConcurrentHashMap<String, String>()
    private const val ALL = "all"
    private const val ROOT = "root"

    /** What [loadWithCovers] gave last, or null. */
    fun cachedWithCovers(): List<EditablePlaylist>? = kept(ALL)

    /** What [level] gave last for [folderUri], or null. */
    fun cachedLevel(folderUri: String?): List<EditablePlaylist>? = kept(folderUri ?: ROOT)

    // Bumped so pre-fix unfiltered pickers (which included non-editable followed playlists) are dropped.
    private const val PREF = "playlist_pickers_v2"
    private fun prefs() = com.music.spotui.di.Graph.app.getSharedPreferences(PREF, android.content.Context.MODE_PRIVATE)

    /**
     * The last list, from the disk after a restart. Kept in memory only, every first picker of a
     * session waited for the whole library (reported: 5-6 s of "Loading playlists", on the build
     * that showed the last list at once).
     */
    private fun kept(key: String): List<EditablePlaylist>? =
        (shown[key] ?: prefs().getString(key, null)?.let(::decodeList)?.also { shown[key] = it })
            ?.let { list ->
                val map = counts
                if (map.isEmpty()) list else list.map { p ->
                    if (!p.isFolder && p.trackCount == 0) p.copy(trackCount = map[p.id] ?: 0) else p
                }
            }

    private fun keep(key: String, list: List<EditablePlaylist>) {
        if (shown.put(key, list) != list) prefs().edit().putString(key, encodeList(list)).apply()
    }

    internal fun encodeList(list: List<EditablePlaylist>): String = JSONArray().apply {
        list.forEach { p ->
            put(JSONObject().put("id", p.id).put("name", p.name).put("count", p.trackCount)
                .put("image", p.imageUrl ?: JSONObject.NULL).put("folder", p.folderUri ?: JSONObject.NULL))
        }
    }.toString()

    /** Null when unreadable: the list is read from Spotify as if never kept. */
    internal fun decodeList(raw: String): List<EditablePlaylist>? = runCatching {
        val a = JSONArray(raw)
        (0 until a.length()).map { i ->
            val o = a.getJSONObject(i)
            EditablePlaylist(o.getString("id"), o.getString("name"), o.getInt("count"),
                o.optString("image").takeUnless { o.isNull("image") }, o.optString("folder").takeUnless { o.isNull("folder") })
        }
    }.getOrNull()

    /** Sign-out: nothing of the account's playlists is kept. */
    fun clear() {
        shown.clear(); covers.clear(); ids = null; idsAt = 0L; idsLoaded = false; cachedEditableList = null
        prefs().edit().clear().apply()
    }

    data class PlaylistPage(
        val items: List<EditablePlaylist>,
        val nextOffset: Int?,
        val hasMore: Boolean,
    )

    const val PAGE_SIZE = 20

    internal fun canEditPlaylist(
        id: String,
        ownerUri: String?,
        editableIds: Set<String>,
        editableLoaded: Boolean,
        myOwnerUri: String?,
    ): Boolean {
        if (editableLoaded) return id in editableIds
        return id in editableIds || (!myOwnerUri.isNullOrBlank() && ownerUri == myOwnerUri)
    }

    @Volatile private var cachedEditableList: List<EditablePlaylist>? = null

    private suspend fun fetchEditableResult(): Result<List<EditablePlaylist>> = runCatching {
        MyspotiRuntime.api.playlists.editable().map {
            EditablePlaylist(it.uri.substringAfterLast(':'), it.name, it.trackCount, it.images.best(160)?.url)
        }.also { list ->
            counts = list.associate { it.id to it.trackCount }
            cachedEditableList = list
        }
    }

    suspend fun ids(): Set<String> {
        val now = System.currentTimeMillis()
        ids?.takeIf { idsLoaded && now - idsAt < IDS_TTL_MS }?.let { return it }
        return fetchEditableResult().getOrNull()?.let { loaded ->
            loaded.mapTo(HashSet()) { it.id }.also {
                ids = it
                idsAt = now
                idsLoaded = true
            }
        } ?: ids.orEmpty()
    }

    /** The user's own and collaborative playlists, in library order, folders flattened. */
    suspend fun load(): List<EditablePlaylist> {
        val now = System.currentTimeMillis()
        cachedEditableList?.takeIf { idsLoaded && now - idsAt < IDS_TTL_MS }?.let { return it }
        return fetchEditableResult().getOrNull()?.also { list ->
            ids = list.mapTo(HashSet()) { it.id }
            idsAt = now
            idsLoaded = true
        } ?: emptyList()
    }

    /**
     * Loads a single incremental page of playlists/folders from Spotify's library API
     * (data-saving load-on-scroll) rather than walking all folders and all pages upfront.
     */
    suspend fun loadPage(
        folderUri: String? = null,
        flat: Boolean = false,
        offset: Int = 0,
        limit: Int = PAGE_SIZE,
    ): PlaylistPage = coroutineScope {
        val api = MyspotiRuntime.api
        val filter = if (flat) LibraryFilter.PLAYLISTS else LibraryFilter.ALL
        val editableDeferred = async { ids() }
        val profileDeferred = async { ProfileCache.id ?: ProfileCache.awaitId(com.music.spotui.di.Graph.app, 1_000L) }
        val firstPageDeferred = if (!(flat && folderUri == null)) {
            async { runCatching { api.library.items(filter = filter, folderUri = folderUri, offset = offset, limit = limit) }.getOrNull() }
        } else null

        val editableIds = editableDeferred.await()
        val editableKnown = idsLoaded
        if (flat && folderUri == null && editableKnown) {
            profileDeferred.cancel()
            val allEditable = cachedEditableList.orEmpty()
            val slice = allEditable.drop(offset).take(limit)
            val next = (offset + slice.size).takeIf { slice.isNotEmpty() && it < allEditable.size }
            if (offset == 0) keep(ALL, slice)
            return@coroutineScope PlaylistPage(slice, next, next != null)
        }
        val myId = profileDeferred.await()
        val myOwnerUri = myId?.takeIf { it.isNotBlank() }?.let { "spotify:user:$it" }
        val collected = ArrayList<EditablePlaylist>()
        var cursor: Int? = offset
        var fetchedPages = 0

        while (cursor != null && fetchedPages < 5) {
            val page = if (fetchedPages == 0 && firstPageDeferred != null) {
                firstPageDeferred.await()
            } else {
                runCatching {
                    api.library.items(filter = filter, folderUri = folderUri, offset = cursor, limit = limit)
                }.getOrNull()
            } ?: break
            fetchedPages++
            for (item in page.items) {
                when (item.kind) {
                    MediaKind.FOLDER -> if (!flat) {
                        collected += EditablePlaylist(
                            id = item.uri,
                            name = item.name,
                            trackCount = item.count ?: 0,
                            imageUrl = null,
                            folderUri = item.uri,
                        )
                    }
                    MediaKind.PLAYLIST -> {
                        val id = item.uri.substringAfterLast(':')
                        if (canEditPlaylist(id, item.ownerUri, editableIds, editableKnown, myOwnerUri)) {
                            collected += EditablePlaylist(
                                id = id,
                                name = item.name,
                                trackCount = item.count?.takeIf { it > 0 } ?: counts[id] ?: 0,
                                imageUrl = item.images.best(160)?.url,
                            )
                        }
                    }
                    else -> Unit
                }
            }
            cursor = page.nextOffset
            if (collected.isNotEmpty() || cursor == null) break
        }

        val cacheKey = if (flat) ALL else (folderUri ?: ROOT)
        if (offset == 0 && (editableKnown || myOwnerUri != null)) {
            if (collected.isNotEmpty()) {
                keep(cacheKey, collected)
            } else if (cursor == null) {
                if (folderUri == null) {
                    val fallback = load()
                    if (fallback.isNotEmpty()) {
                        val first = fallback.take(limit)
                        keep(cacheKey, first)
                        return@coroutineScope PlaylistPage(first, if (fallback.size > limit) limit else null, fallback.size > limit)
                    }
                }
                keep(cacheKey, emptyList())
            }
        }
        PlaylistPage(collected, cursor, cursor != null)
    }

    /**
     * [load] for the pickers that show covers.
     */
    suspend fun loadWithCovers(): List<EditablePlaylist> {
        val page = loadPage(flat = true, offset = 0, limit = PAGE_SIZE)
        return page.items.ifEmpty { cachedWithCovers().orEmpty() }
    }

    /**
     * One level of the library as Spotify shows it.
     */
    suspend fun level(folderUri: String?): List<EditablePlaylist> {
        val page = loadPage(folderUri = folderUri, flat = false, offset = 0, limit = PAGE_SIZE)
        return page.items.ifEmpty { cachedLevel(folderUri).orEmpty() }
    }
}
