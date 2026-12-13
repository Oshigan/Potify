package com.music.spotui.data.sync

import java.text.Normalizer
import java.util.Locale
import kotlin.math.abs

/**
 * Pure track matching for two-way Liked Music sync:
 * - Strips extra metadata tags ("(feat. ...)", "Remastered", "Official Video", etc.)
 * - Prioritizes official audio over music videos, covers, or live cuts
 * - Requires track durations to agree within +/- 10 seconds when known
 */
object LikedTrackMatcher {
    const val DURATION_TOLERANCE_MS = 10_000L

    data class SyncTrackCandidate(
        val id: String,
        val title: String,
        val artist: String,
        val durationMs: Long,
        val isOfficialAudio: Boolean = false,
        val isMusicVideo: Boolean = false,
        val isCoverOrVariant: Boolean = false,
    )

    private val bracketTag = Regex("""\s*(?:\([^)]*\)|\[[^\]]*\]|\{[^}]*\})""")
    private val featTail = Regex("""\s+(?:with|feat|ft|featuring)\b\.?\s+.*$""", RegexOption.IGNORE_CASE)
    private val dashSuffix = Regex(
        """\s*[-–—]\s*(?:(?:\d{4}\s+)?remaster(?:ed)?(?:\s+\d{4})?|official\s+(?:music\s+)?(?:video|audio|lyric\s+video|visualizer)|lyrics?|audio|single\s+version|album\s+version|radio\s+edit|explicit|clean|deluxe(?:\s+edition)?|from\s+(?:["'“]|the\s+(?:motion\s+picture|soundtrack|film|movie|original)\b)).*$""",
        RegexOption.IGNORE_CASE,
    )
    private val topicSuffix = Regex("""\s*-\s*Topic$""", RegexOption.IGNORE_CASE)
    private val bracketContent = Regex("""\(([^)]*)\)|\[([^\]]*)\]|\{([^}]*)\}""")
    private val noiseInsideBrackets = Regex(
        """\b(?:feat|ft|featuring|remaster(?:ed)?|official(?:\s+music)?(?:\s+video|\s+audio)?|music\s+video|lyric(?:\s+video|s)?|visualizer|audio|explicit|clean|single|deluxe|version|bonus\s+track|hq|hd|4k)\b""",
        RegexOption.IGNORE_CASE,
    )
    private val multiSpace = Regex("""\s+""")

    private val variantChecks = listOf(
        "live" to Regex("""(?:\(|\[|[-–—]\s*)\blive\b|\blive\s+(?:at|from|in|on|version|session)\b|\blive\s*$""", RegexOption.IGNORE_CASE),
        "cover" to Regex("""\bcover(?:ed|s)?\b|\btribute\b|\bperformed\s+by\b""", RegexOption.IGNORE_CASE),
        "remix" to Regex("""\bremix\b|\brmx\b|\bbootleg\b|\bmashup\b""", RegexOption.IGNORE_CASE),
        "karaoke" to Regex("""\bkaraoke\b""", RegexOption.IGNORE_CASE),
        "instrumental" to Regex("""\binstrumental\b""", RegexOption.IGNORE_CASE),
        "acoustic" to Regex("""\bacoustic\b""", RegexOption.IGNORE_CASE),
        "slowed" to Regex("""\bslowed\b|\bsped\s*up\b|\bnightcore\b|\b8d\b|\breverb\b""", RegexOption.IGNORE_CASE),
    )

    private val videoMarkers = Regex(
        """\bofficial\s+(?:music\s+)?video\b|\bmusic\s+video\b|\bmv\b|\blyric\s+video\b|\bvisualizer\b""",
        RegexOption.IGNORE_CASE,
    )

    private fun isNoiseBracket(inner: String): Boolean {
        val trimmed = inner.trim()
        return noiseInsideBrackets.containsMatchIn(trimmed) ||
            trimmed.startsWith("with ", ignoreCase = true) ||
            trimmed.startsWith("from ", ignoreCase = true)
    }

    fun cleanTitle(raw: String): String {
        var out = raw.trim()
        if (out.isEmpty()) return ""
        out = bracketContent.replace(out) { m ->
            val inner = m.groupValues[1].ifEmpty { m.groupValues[2] }.ifEmpty { m.groupValues[3] }
            if (isNoiseBracket(inner)) "" else m.value
        }
        out = dashSuffix.replace(out, "")
        out = featTail.replace(out, "")
        // Strip any trailing parenthesized feat/remaster remnants and normalize spacing.
        out = bracketTag.replace(out) { m ->
            val inner = m.value.trim().drop(1).dropLast(1)
            if (isNoiseBracket(inner)) "" else m.value
        }
        return out.replace(multiSpace, " ").trim()
    }

    fun cleanArtist(raw: String): String {
        val base = raw.replace(topicSuffix, "").trim()
        return base.split(',', '&', '•', ';', '/')
            .firstOrNull { it.isNotBlank() }
            ?.let { it.replace(Regex("""(?<=.)vevo$""", RegexOption.IGNORE_CASE), "").trim() }
            ?: base
    }

    private fun fold(s: String): String =
        Normalizer.normalize(
            s.replace('$', 's').replace('’', '\'').replace('‘', '\'').replace('ʼ', '\''),
            Normalizer.Form.NFD,
        )
            .replace(Regex("""\p{M}+"""), "")
            .lowercase(Locale.ROOT)
            .replace(Regex("""(?<=\p{L})'(?=\p{L})"""), "")

    internal fun tokens(s: String): List<String> =
        fold(s).split(Regex("""[^\p{L}\p{N}]+""")).filter { it.isNotEmpty() }

    private fun artistParts(raw: String): List<String> =
        raw.replace(topicSuffix, "")
            .split(Regex("""[,&•;/]|(?<=\s)and(?=\s)""", RegexOption.IGNORE_CASE))
            .map { it.replace(Regex("""(?<=.)vevo$""", RegexOption.IGNORE_CASE), "").trim() }
            .filter { it.isNotEmpty() }

    private fun artistsMatch(sourceArtist: String, candArtist: String, candRawTitle: String): Boolean {
        val srcParts = artistParts(sourceArtist)
        if (srcParts.isEmpty()) return true
        val candArtistFold = tokens(candArtist.replace(topicSuffix, ""))
        val candTitleFold = tokens(candRawTitle)
        return srcParts.any { part ->
            val pTokens = tokens(part)
            pTokens.isNotEmpty() && (containsRun(candArtistFold, pTokens) || containsRun(candTitleFold, pTokens))
        }
    }

    private fun containsRun(haystack: List<String>, needle: List<String>): Boolean {
        if (needle.isEmpty() || needle.size > haystack.size) return false
        return (0..haystack.size - needle.size).any { i ->
            needle.indices.all { j -> haystack[i + j] == needle[j] }
        }
    }

    private fun titlesMatch(cleanSource: String, cleanCand: String): Boolean {
        val st = tokens(cleanSource)
        val ct = tokens(cleanCand)
        if (st.isEmpty() || ct.isEmpty()) return false
        if (st == ct) return true
        if (containsRun(ct, st) && ct.size - st.size <= 3) return true
        if (containsRun(st, ct) && st.size - ct.size <= 3) return true
        val overlap = st.count { it in ct }
        val minSize = minOf(st.size, ct.size)
        return overlap >= maxOf(1, (minSize * 0.75).toInt()) && overlap.toDouble() / maxOf(st.size, ct.size) >= 0.65
    }

    /**
     * Generates clean search queries (ordered primary -> fallback) for a track title and artist.
     * Strips parenthesized tags, feature tails, remaster labels, and optional "Artist - Title" prefixes.
     */
    fun searchQueries(title: String, artist: String): List<String> {
        val cleaned = cleanTitle(title)
        val primaryArtist = cleanArtist(artist)
        val twoArtists = artistParts(artist).take(2).joinToString(" ")
        val splitSong = cleaned.split(Regex("""\s+[-–—]\s+"""), limit = 2)
            .takeIf { it.size == 2 && it[1].trim().length >= 2 }
            ?.get(1)
            ?.trim()
        return buildList {
            listOf(cleaned, primaryArtist).filter { it.isNotBlank() }.joinToString(" ")
                .takeIf { it.isNotBlank() }?.let(::add)
            if (twoArtists.isNotBlank() && twoArtists != primaryArtist && cleaned.isNotBlank()) {
                add("$cleaned $twoArtists")
            }
            if (cleaned.isNotBlank()) add(cleaned)
            if (!splitSong.isNullOrBlank()) {
                listOf(splitSong, primaryArtist).filter { it.isNotBlank() }.joinToString(" ")
                    .takeIf { it.isNotBlank() }?.let(::add)
                add(splitSong)
            }
        }.distinct()
    }

    /** True if [cand] passes title, artist, audio-only, and variant checks before duration lookup. */
    fun isCandidatePlausible(
        sourceTitle: String,
        sourceArtist: String,
        cand: SyncTrackCandidate,
        requireAudioOnly: Boolean = false,
    ): Boolean {
        val srcClean = cleanTitle(sourceTitle)
        if (srcClean.isBlank()) return false
        return matchesNonDuration(srcClean, sourceTitle.lowercase(Locale.ROOT), sourceArtist, cand, requireAudioOnly) != null
    }

    private fun matchesNonDuration(
        srcClean: String,
        srcLower: String,
        sourceArtist: String,
        cand: SyncTrackCandidate,
        requireAudioOnly: Boolean,
    ): Pair<String, Boolean>? {
        if (cand.id.isBlank()) return null
        val candLower = cand.title.lowercase(Locale.ROOT)
        val isVideoLike = cand.isMusicVideo || videoMarkers.containsMatchIn(candLower)
        if (requireAudioOnly && isVideoLike) return null

        val candClean = cleanTitle(cand.title)
        val titleMatched = titlesMatch(srcClean, candClean) ||
            candClean.substringAfter(" - ", "").takeIf { it.length >= 2 }?.let { titlesMatch(srcClean, it) } == true ||
            srcClean.substringAfter(" - ", "").takeIf { it.length >= 2 }?.let { titlesMatch(it, candClean) } == true
        if (!titleMatched) return null
        if (cand.artist.isNotBlank() && !artistsMatch(sourceArtist, cand.artist, cand.title)) return null

        val unwantedVariant = cand.isCoverOrVariant || variantChecks.any { (_, pattern) ->
            pattern.containsMatchIn(candLower) && !pattern.containsMatchIn(srcLower)
        }
        if (unwantedVariant) return null
        return candClean to isVideoLike
    }

    fun match(
        sourceTitle: String,
        sourceArtist: String,
        sourceDurationMs: Long,
        candidates: List<SyncTrackCandidate>,
        requireAudioOnly: Boolean = false,
    ): SyncTrackCandidate? {
        val srcClean = cleanTitle(sourceTitle)
        if (srcClean.isBlank() || candidates.isEmpty()) return null
        val srcLower = sourceTitle.lowercase(Locale.ROOT)
        val srcTokens = tokens(srcClean)

        val scored = candidates.mapNotNull { cand ->
            val (candClean, isVideoLike) = matchesNonDuration(srcClean, srcLower, sourceArtist, cand, requireAudioOnly)
                ?: return@mapNotNull null
            if (sourceDurationMs > 0L) {
                if (cand.durationMs <= 0L) return@mapNotNull null
                if (abs(cand.durationMs - sourceDurationMs) > DURATION_TOLERANCE_MS) return@mapNotNull null
            }

            val candTokens = tokens(candClean)
            val exactTitle = candTokens == srcTokens
            val exactArtist = tokens(cleanArtist(sourceArtist)) == tokens(cleanArtist(cand.artist))

            var score = 0L
            if (cand.isOfficialAudio && !isVideoLike) score += 1000L
            if (exactTitle) score += 400L
            if (exactArtist) score += 200L
            if (!isVideoLike) score += 300L else score -= 500L
            if (sourceDurationMs > 0L && cand.durationMs > 0L) {
                score -= abs(cand.durationMs - sourceDurationMs) / 100L
            }
            cand to score
        }
        return scored.maxByOrNull { it.second }?.first
    }
}
