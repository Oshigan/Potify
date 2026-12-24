package com.music.spotui.audiobook

import java.text.Normalizer
import java.util.Locale

/** Matches Spotify audiobook metadata against public-domain LibriVox recordings. */
internal object AudiobookMatch {
    private val editionWords = setOf(
        "unabridged", "abridged", "annotated", "illustrated", "classic", "classics", "edition",
        "complete", "original", "version", "audiobook", "novel", "dramatized", "dramatised", "english",
    )
    private val articles = setOf("the", "a", "an")
    private val brackets = Regex("""[(\[{][^)\]}]*[)\]}]""")
    private val subtitle = Regex(""":|;| - | – | — |,\s*or\b|\bor,""")
    private val nonWord = Regex("""[^\p{L}\p{N} ]+""")
    private val dramatic = Regex("""(?i)dramati[sz]ed|dramatic""")
    private val repeatUpload = Regex("""(?i)\(\s*(version\b|dramati|librivox)""")

    fun fold(text: String): String =
        Normalizer.normalize(text, Normalizer.Form.NFD)
            .replace(Regex("""\p{M}+"""), "")
            .lowercase(Locale.ROOT)

    fun core(title: String): List<String> = words(title, keepSubtitle = false)
    fun full(title: String): List<String> = words(title, keepSubtitle = true)

    private fun words(title: String, keepSubtitle: Boolean): List<String> {
        val folded = fold(title).replace(brackets, " ")
        val main = if (keepSubtitle) folded else folded.split(subtitle).firstOrNull().orEmpty()
        val list = main.replace("&", " and ").replace("'", "").replace("’", "")
            .replace(nonWord, " ")
            .split(' ')
            .filter { it.isNotBlank() }
            .toMutableList()
        while (list.size > 1 && list.first() in articles) list.removeAt(0)
        while (list.size > 1 && list.last() in editionWords) list.removeAt(list.lastIndex)
        return list
    }

    fun titleScore(a: String, b: String): Double {
        val x = core(a)
        val y = core(b)
        if (x.isEmpty() || y.isEmpty()) return 0.0
        if (x == y) return 1.0
        val union = (x + y).toSet().size
        val shared = x.toSet().intersect(y.toSet()).size
        return if (union > 0 && shared * 10 >= union * 8) 0.7 else 0.0
    }

    fun isDramatic(title: String): Boolean = dramatic.containsMatchIn(title)

    private fun nameWords(text: String): List<String> =
        fold(text).replace("'", "").replace(nonWord, " ").split(' ').filter { it.length > 1 }

    private fun latinWords(text: String): List<String> {
        val all = nameWords(text)
        val latin = all.filter { w -> w.all { it in 'a'..'z' || it in '0'..'9' } }
        return latin.ifEmpty { all }
    }

    fun authorMatches(catalogAuthors: List<String>, recordingAuthors: List<LibriVoxAuthor>): Boolean? {
        val catTokens = catalogAuthors.flatMap { latinWords(it) }.toSet()
        if (catTokens.isEmpty()) return null
        val recSurnames = recordingAuthors.mapNotNull { latinWords(it.surname).lastOrNull() }
        if (recSurnames.isEmpty()) return null
        return recSurnames.any { it in catTokens }
    }

    fun languageName(tag: String): String = when (tag.substringBefore('-').lowercase(Locale.ROOT)) {
        "de" -> "German"; "fr" -> "French"; "es" -> "Spanish"; "it" -> "Italian"
        "nl" -> "Dutch"; "pt" -> "Portuguese"; "pl" -> "Polish"; "ru" -> "Russian"
        "uk" -> "Ukrainian"; "sv" -> "Swedish"; "ja" -> "Japanese"; "zh" -> "Chinese"
        "fi" -> "Finnish"; "tr" -> "Turkish"
        else -> "English"
    }

    fun rank(
        title: String,
        authors: List<String>,
        candidates: List<LibriVoxBook>,
        language: String = "English",
    ): List<LibriVoxBook> {
        data class Scored(val book: LibriVoxBook, val score: Double)
        return candidates.mapNotNull { b ->
            if (b.totalSeconds <= 0L) return@mapNotNull null
            if (!b.language.equals(language, true) && !b.language.equals("English", true)) return@mapNotNull null
            val tScore = titleScore(title, b.title)
            if (tScore < 0.7) return@mapNotNull null
            val aMatch = authorMatches(authors, b.authors)
            if (aMatch == false) return@mapNotNull null
            if (aMatch == null && tScore < 1.0) return@mapNotNull null
            var score = tScore * 10
            if (full(title) == full(b.title)) score += 1.0
            if (aMatch == true) score += 3.0
            if (b.language.equals(language, true)) score += 2.0
            if (isDramatic(b.title)) score -= 1.5
            if (repeatUpload.containsMatchIn(b.title)) score -= 1.0
            Scored(b, score)
        }.sortedWith(compareByDescending<Scored> { it.score }.thenByDescending { it.book.id.toLongOrNull() ?: 0L })
            .map { it.book }
    }

    fun searchPrefix(title: String): String = core(title).take(4).joinToString(" ")
}
