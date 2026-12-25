package com.music.spotui.data.preferences

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject

/**
 * Local persistence for two-way Spotify <-> YouTube Music Liked Music sync.
 * Keeps baseline snapshots, known library IDs for diffing, processed IDs (at-most-once sync),
 * and permanently suppressed un-liked IDs so un-liked songs are never re-liked.
 */
object LikedSyncStore {
    private const val PREFS = "liked_music_sync"
    private const val KEY_STATE = "state_json"

    data class TrackMeta(
        val title: String,
        val artist: String,
        val durationMs: Long,
    )

    data class UnmatchedTrack(
        val id: String,
        val title: String,
        val artist: String,
    )

    data class Snapshot(
        val enabled: Boolean = false,
        val enabledAtMs: Long = 0L,
        val baselineSpotifyIds: Set<String> = emptySet(),
        val baselineYtmIds: Set<String> = emptySet(),
        val knownSpotifyIds: Set<String> = emptySet(),
        val knownYtmIds: Set<String> = emptySet(),
        val processedSpotifyIds: Set<String> = emptySet(),
        val processedYtmIds: Set<String> = emptySet(),
        val unlikedSpotifyIds: Set<String> = emptySet(),
        val unlikedYtmIds: Set<String> = emptySet(),
        val pendingYtmUnlikes: Set<String> = emptySet(),
        val pendingSpotifyUnlikes: Set<String> = emptySet(),
        val spotifyToYtm: Map<String, String> = emptyMap(),
        val ytmToSpotify: Map<String, String> = emptyMap(),
        val trackMeta: Map<String, TrackMeta> = emptyMap(),
        val unmatchedSpotify: List<UnmatchedTrack> = emptyList(),
        val unmatchedYtm: List<UnmatchedTrack> = emptyList(),
    )

    interface Backend {
        fun read(): String?
        fun write(value: String)
    }

    private class PrefsBackend(private val prefs: SharedPreferences) : Backend {
        override fun read(): String? = prefs.getString(KEY_STATE, null)
        override fun write(value: String) {
            prefs.edit().putString(KEY_STATE, value).apply()
        }
    }

    class Store(private val backend: Backend) {
        private val lock = Any()
        @Volatile private var cached: Snapshot = decode(backend.read())

        val snapshot: Snapshot get() = cached

        fun update(transform: (Snapshot) -> Snapshot): Snapshot = synchronized(lock) {
            val next = transform(cached)
            cached = next
            backend.write(encode(next))
            next
        }

        fun enableWithBaseline(
            spotifyIds: Set<String>,
            ytmIds: Set<String>,
            enabledAtMs: Long,
            trackMeta: Map<String, TrackMeta> = emptyMap(),
        ): Snapshot = update {
            Snapshot(
                enabled = true,
                enabledAtMs = enabledAtMs,
                baselineSpotifyIds = spotifyIds.toSet(),
                baselineYtmIds = ytmIds.toSet(),
                knownSpotifyIds = spotifyIds.toSet(),
                knownYtmIds = ytmIds.toSet(),
                trackMeta = trackMeta.toMap(),
            )
        }

        fun disable(): Snapshot = update { Snapshot(enabled = false) }

        fun recordSpotifyUnlike(spotifyId: String, pendingYtm: Boolean = false): Snapshot = update { s ->
            if (!s.enabled || spotifyId.isBlank()) return@update s
            val linkedYtm = s.spotifyToYtm[spotifyId]
            s.copy(
                knownSpotifyIds = s.knownSpotifyIds - spotifyId,
                unlikedSpotifyIds = s.unlikedSpotifyIds + spotifyId,
                unlikedYtmIds = if (linkedYtm != null) s.unlikedYtmIds + linkedYtm else s.unlikedYtmIds,
                pendingYtmUnlikes = if (pendingYtm) s.pendingYtmUnlikes + spotifyId else s.pendingYtmUnlikes - spotifyId,
            )
        }

        fun recordYtmUnlike(ytmId: String, pendingSpotify: Boolean = false): Snapshot = update { s ->
            if (!s.enabled || ytmId.isBlank()) return@update s
            val linkedSpotify = s.ytmToSpotify[ytmId]
            s.copy(
                knownYtmIds = s.knownYtmIds - ytmId,
                unlikedYtmIds = s.unlikedYtmIds + ytmId,
                unlikedSpotifyIds = if (linkedSpotify != null) s.unlikedSpotifyIds + linkedSpotify else s.unlikedSpotifyIds,
                pendingSpotifyUnlikes = if (pendingSpotify) s.pendingSpotifyUnlikes + ytmId else s.pendingSpotifyUnlikes - ytmId,
            )
        }

        /** Re-arms a previously unliked Spotify track so an explicit re-like syncs back to YTM. */
        fun allowSpotifyRelike(spotifyId: String): Snapshot = update { s ->
            if (!s.enabled || spotifyId.isBlank()) return@update s
            val linkedYtm = s.spotifyToYtm[spotifyId]
            s.copy(
                baselineSpotifyIds = s.baselineSpotifyIds - spotifyId,
                processedSpotifyIds = s.processedSpotifyIds - spotifyId,
                unlikedSpotifyIds = s.unlikedSpotifyIds - spotifyId,
                pendingYtmUnlikes = s.pendingYtmUnlikes - spotifyId,
                baselineYtmIds = if (linkedYtm != null) s.baselineYtmIds - linkedYtm else s.baselineYtmIds,
                processedYtmIds = if (linkedYtm != null) s.processedYtmIds - linkedYtm else s.processedYtmIds,
                unlikedYtmIds = if (linkedYtm != null) s.unlikedYtmIds - linkedYtm else s.unlikedYtmIds,
                pendingSpotifyUnlikes = if (linkedYtm != null) s.pendingSpotifyUnlikes - linkedYtm else s.pendingSpotifyUnlikes,
            )
        }

        fun clearPendingYtmUnlike(spotifyId: String): Snapshot = update { s ->
            if (spotifyId !in s.pendingYtmUnlikes) s else s.copy(pendingYtmUnlikes = s.pendingYtmUnlikes - spotifyId)
        }

        fun clearPendingSpotifyUnlike(ytmId: String): Snapshot = update { s ->
            if (ytmId !in s.pendingSpotifyUnlikes) s else s.copy(pendingSpotifyUnlikes = s.pendingSpotifyUnlikes - ytmId)
        }

        fun markSpotifyProcessed(spotifyId: String, targetYtmId: String? = null, targetObserved: Boolean = false): Snapshot = update { s ->
            if (!s.enabled || spotifyId.isBlank()) return@update s
            s.copy(
                knownSpotifyIds = s.knownSpotifyIds + spotifyId,
                processedSpotifyIds = s.processedSpotifyIds + spotifyId,
                // Keep newly synced target IDs out of knownYtmIds until YTM VLLM actually observes them;
                // otherwise eventual-consistency lag on VLLM triggers false un-likes on Spotify.
                knownYtmIds = if (targetYtmId != null && (targetObserved || targetYtmId in s.knownYtmIds)) s.knownYtmIds + targetYtmId else s.knownYtmIds,
                processedYtmIds = if (targetYtmId != null) s.processedYtmIds + targetYtmId else s.processedYtmIds,
                spotifyToYtm = if (targetYtmId != null) s.spotifyToYtm + (spotifyId to targetYtmId) else s.spotifyToYtm,
                ytmToSpotify = if (targetYtmId != null) s.ytmToSpotify + (targetYtmId to spotifyId) else s.ytmToSpotify,
            )
        }

        fun markYtmProcessed(ytmId: String, targetSpotifyId: String? = null, targetObserved: Boolean = false): Snapshot = update { s ->
            if (!s.enabled || ytmId.isBlank()) return@update s
            s.copy(
                knownYtmIds = s.knownYtmIds + ytmId,
                processedYtmIds = s.processedYtmIds + ytmId,
                knownSpotifyIds = if (targetSpotifyId != null && (targetObserved || targetSpotifyId in s.knownSpotifyIds)) s.knownSpotifyIds + targetSpotifyId else s.knownSpotifyIds,
                processedSpotifyIds = if (targetSpotifyId != null) s.processedSpotifyIds + targetSpotifyId else s.processedSpotifyIds,
                ytmToSpotify = if (targetSpotifyId != null) s.ytmToSpotify + (ytmId to targetSpotifyId) else s.ytmToSpotify,
                spotifyToYtm = if (targetSpotifyId != null) s.spotifyToYtm + (targetSpotifyId to ytmId) else s.spotifyToYtm,
            )
        }
    }

    @Volatile private var defaultStore: Store? = null

    fun forContext(context: Context): Store = defaultStore ?: synchronized(this) {
        defaultStore ?: Store(
            PrefsBackend(context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE))
        ).also { defaultStore = it }
    }

    internal fun encode(s: Snapshot): String = JSONObject().apply {
        put("enabled", s.enabled)
        put("enabledAtMs", s.enabledAtMs)
        put("baselineSpotify", JSONArray(s.baselineSpotifyIds.toList()))
        put("baselineYtm", JSONArray(s.baselineYtmIds.toList()))
        put("knownSpotify", JSONArray(s.knownSpotifyIds.toList()))
        put("knownYtm", JSONArray(s.knownYtmIds.toList()))
        put("processedSpotify", JSONArray(s.processedSpotifyIds.toList()))
        put("processedYtm", JSONArray(s.processedYtmIds.toList()))
        put("unlikedSpotify", JSONArray(s.unlikedSpotifyIds.toList()))
        put("unlikedYtm", JSONArray(s.unlikedYtmIds.toList()))
        put("pendingYtmUnlikes", JSONArray(s.pendingYtmUnlikes.toList()))
        put("pendingSpotifyUnlikes", JSONArray(s.pendingSpotifyUnlikes.toList()))
        put("spotifyToYtm", JSONObject(s.spotifyToYtm))
        put("ytmToSpotify", JSONObject(s.ytmToSpotify))
        put("trackMeta", JSONObject().apply {
            for ((k, m) in s.trackMeta) {
                put(k, JSONObject().apply {
                    put("t", m.title)
                    put("a", m.artist)
                    put("d", m.durationMs)
                })
            }
        })
        put("unmatchedSpotify", encodeUnmatched(s.unmatchedSpotify))
        put("unmatchedYtm", encodeUnmatched(s.unmatchedYtm))
    }.toString()

    internal fun decode(raw: String?): Snapshot {
        if (raw.isNullOrBlank()) return Snapshot()
        return runCatching {
            val o = JSONObject(raw)
            Snapshot(
                enabled = o.optBoolean("enabled", false),
                enabledAtMs = o.optLong("enabledAtMs", 0L),
                baselineSpotifyIds = readSet(o.optJSONArray("baselineSpotify")),
                baselineYtmIds = readSet(o.optJSONArray("baselineYtm")),
                knownSpotifyIds = readSet(o.optJSONArray("knownSpotify")),
                knownYtmIds = readSet(o.optJSONArray("knownYtm")),
                processedSpotifyIds = readSet(o.optJSONArray("processedSpotify")),
                processedYtmIds = readSet(o.optJSONArray("processedYtm")),
                unlikedSpotifyIds = readSet(o.optJSONArray("unlikedSpotify")),
                unlikedYtmIds = readSet(o.optJSONArray("unlikedYtm")),
                pendingYtmUnlikes = readSet(o.optJSONArray("pendingYtmUnlikes")),
                pendingSpotifyUnlikes = readSet(o.optJSONArray("pendingSpotifyUnlikes")),
                spotifyToYtm = readMap(o.optJSONObject("spotifyToYtm")),
                ytmToSpotify = readMap(o.optJSONObject("ytmToSpotify")),
                trackMeta = readMeta(o.optJSONObject("trackMeta")),
                unmatchedSpotify = readUnmatched(o.optJSONArray("unmatchedSpotify")),
                unmatchedYtm = readUnmatched(o.optJSONArray("unmatchedYtm")),
            )
        }.getOrDefault(Snapshot())
    }

    private fun encodeUnmatched(list: List<UnmatchedTrack>): JSONArray = JSONArray().apply {
        for (u in list) {
            put(JSONObject().apply {
                put("id", u.id)
                put("t", u.title)
                put("a", u.artist)
            })
        }
    }

    private fun readUnmatched(arr: JSONArray?): List<UnmatchedTrack> {
        if (arr == null) return emptyList()
        val out = ArrayList<UnmatchedTrack>(arr.length())
        for (i in 0 until arr.length()) {
            val item = arr.optJSONObject(i) ?: continue
            val id = item.optString("id")
            val t = item.optString("t")
            val a = item.optString("a")
            if (id.isNotBlank() && t.isNotBlank()) out += UnmatchedTrack(id, t, a)
        }
        return out
    }

    private fun readMeta(obj: JSONObject?): Map<String, TrackMeta> {
        if (obj == null) return emptyMap()
        val out = LinkedHashMap<String, TrackMeta>(obj.length())
        val keys = obj.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            val item = obj.optJSONObject(k) ?: continue
            val t = item.optString("t")
            val a = item.optString("a")
            val d = item.optLong("d", 0L)
            if (k.isNotBlank() && t.isNotBlank()) out[k] = TrackMeta(t, a, d)
        }
        return out
    }

    private fun readSet(arr: JSONArray?): Set<String> {
        if (arr == null) return emptySet()
        return buildSet(arr.length()) {
            for (i in 0 until arr.length()) {
                arr.optString(i).takeIf { it.isNotBlank() }?.let(::add)
            }
        }
    }

    private fun readMap(obj: JSONObject?): Map<String, String> {
        if (obj == null) return emptyMap()
        val out = LinkedHashMap<String, String>(obj.length())
        val keys = obj.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            val v = obj.optString(k)
            if (k.isNotBlank() && v.isNotBlank()) out[k] = v
        }
        return out
    }
}
