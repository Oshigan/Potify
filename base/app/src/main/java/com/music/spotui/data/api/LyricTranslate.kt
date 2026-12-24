package com.music.spotui.data.api

import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONArray
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap

/** Translates lyric lines in one request through Google's public endpoint. */
object LyricTranslate {
    private const val TAG = "LyricTranslate"
    private val descCache = ConcurrentHashMap<String, String>()

    data class Result(val lines: List<String>, val sourceLanguage: String?)
    data class TextTranslation(val text: String, val sourceLanguage: String?)

    private val NON_EN_STOPWORDS = setOf(
        // Italian
        "di", "per", "con", "il", "la", "le", "lo", "gli", "del", "dei", "delle", "degli",
        "tra", "tramite", "senza", "tuo", "tua", "tuoi", "brani", "brano", "cerca", "sorgente",
        "fonti", "riproduzione", "riproduce", "scarica", "scaricare", "opzionale", "altre", "ogni",
        "configura", "permette", "consente", "registra", "statistiche", "locali", "connette",
        "personale", "mostra", "messaggi", "brevi", "apre", "sito", "accedere", "direttamente",
        "dalla", "previsti", "dal", "piano", "verifica", "connessione", "registrarti", "migliora",
        "aggiunge", "risolve", "supporto", "impostazioni", "sulla", "nel", "nella", "alle",
        "agli", "anche", "quando", "tutte", "tutti", "questo", "questa", "sono", "come",
        // French
        "de", "du", "des", "les", "une", "ton", "ta", "votre", "pour", "avec", "dans", "sur",
        "sans", "personnel", "musique", "catalogue", "permet", "afficher", "télécharger",
        "paramètres", "depuis", "autre", "lecture", "ajouter", "vérifie",
        // Spanish / Portuguese
        "para", "por", "los", "las", "una", "uno", "su", "tu", "canciones", "busca", "reproducción",
        "permite", "descargar", "configuración", "desde", "reproduce", "muestra", "añade", "conecta",
        "do", "da", "dos", "das", "em", "com", "seu", "sua", "música", "músicas", "baixar",
        "reprodução", "configurar", "mostra",
        // German / Dutch
        "und", "für", "mit", "der", "die", "ein", "eine", "nicht", "oder", "aus", "über",
        "ermöglicht", "zeigt", "spielt", "herunterladen", "einstellungen", "verbindung",
        "het", "een", "van", "met", "voor", "uit", "naar",
    )

    private val EN_STOPWORDS = setOf(
        "the", "and", "for", "with", "from", "your", "you", "this", "that", "into", "through",
        "using", "between", "when", "only", "while", "where", "never", "also", "about", "each",
        "tracks", "songs", "plays", "streams", "downloads", "music", "source", "account", "official",
        "allows", "made", "adds", "offline", "works", "extension",
    )

    private val urlRegex = Regex("https?://\\S+")
    private val wordRegex = Regex("[\\p{L}]+")

    /** True only when [text] is clearly written in a non-English language (so English prose stays clean). */
    fun isLikelyNonEnglish(text: String): Boolean {
        val cleaned = urlRegex.replace(text, " ").trim()
        if (cleaned.isBlank()) return false
        var accentedLatin = 0
        for (ch in cleaned) {
            if (!ch.isLetter()) continue
            if (Character.UnicodeScript.of(ch.code) != Character.UnicodeScript.LATIN) return true
            if (ch.code > 0x007F) accentedLatin++
        }
        val words = wordRegex.findAll(cleaned.lowercase(java.util.Locale.ROOT)).map { it.value }.toList()
        if (words.isEmpty()) return false
        val nonEnHits = words.count { it in NON_EN_STOPWORDS }
        val enHits = words.count { it in EN_STOPWORDS }
        if (nonEnHits > enHits && nonEnHits >= 1) return true
        return accentedLatin >= 1 && enHits <= 1
    }

    /** Translates free prose (such as an extension description) with per-text in-memory caching. */
    suspend fun translateDescription(text: String, targetLang: String = "en"): TextTranslation? {
        val clean = text.trim()
        if (clean.isEmpty()) return null
        val key = "${translatorTag(targetLang)}|$clean"
        descCache[key]?.let { return TextTranslation(it, null) }
        return withContext(Dispatchers.IO) {
            translateText(clean, targetLang)?.let {
                descCache[key] = it.text
                TextTranslation(it.text, it.sourceLanguage)
            }
        }
    }

    fun detectLanguage(lines: List<String>, targetLang: String): String? {
        val candidates = lines.asSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() && it != "♪" }
            .toList()
        val substantive = candidates.filter { it.length >= 6 }.ifEmpty { candidates }
        val sample = substantive.take(6).joinToString("\n")
        if (sample.isBlank()) return null
        return translateText(sample, targetLang)?.sourceLanguage
    }

    fun translateLines(lines: List<String>, targetLang: String): Result? {
        if (lines.isEmpty()) return Result(emptyList(), null)

        val idx = ArrayList<Int>()
        val payload = ArrayList<String>()
        lines.forEachIndexed { i, line ->
            val t = line.trim()
            if (t.isNotEmpty() && t != "♪") {
                idx.add(i)
                payload.add(t)
            }
        }
        if (payload.isEmpty()) return Result(lines.map { "" }, null)

        val translated = translateText(payload.joinToString("\n"), targetLang) ?: return null
        val parts = translated.text.split("\n")
        val out = MutableList(lines.size) { "" }
        idx.forEachIndexed { j, lineIdx ->
            out[lineIdx] = parts.getOrElse(j) { payload[j] }.trim()
        }
        return Result(out, translated.sourceLanguage)
    }

    private data class Response(val text: String, val sourceLanguage: String?)

    /**
     * The target as the translator names it: the app's languages carry regions ("pt-BR", "fr-CA",
     * "zh-TW") it mostly does not take; only Chinese and Portuguese keep theirs.
     */
    internal fun translatorTag(tag: String): String {
        val t = tag.replace('_', '-')
        val lang = t.substringBefore('-').lowercase()
        val region = t.substringAfter('-', "").uppercase()
        return when (lang) {
            "zh" -> if (region == "TW" || region == "HK" || region == "HANT") "zh-TW" else "zh-CN"
            "pt" -> if (region == "PT") "pt-PT" else "pt"
            "in" -> "id"
            else -> lang
        }
    }

    private fun translateText(text: String, targetLang: String): Response? {
        val clean = text.trim()
        if (clean.isEmpty()) return null
        if (clean.length <= 1200) return translateSingleChunk(clean, targetLang)
        val pieces = splitIntoChunks(clean, 1200)
        val out = StringBuilder()
        var detected: String? = null
        for (p in pieces) {
            val res = translateSingleChunk(p, targetLang) ?: return null
            if (detected == null) detected = res.sourceLanguage
            if (out.isNotEmpty()) out.append('\n')
            out.append(res.text)
        }
        return Response(out.toString(), detected)
    }

    private fun splitIntoChunks(text: String, maxLen: Int): List<String> {
        val chunks = ArrayList<String>()
        val cur = StringBuilder()
        for (line in text.lines()) {
            if (line.length > maxLen) {
                if (cur.isNotEmpty()) { chunks += cur.toString(); cur.clear() }
                var pos = 0
                while (pos < line.length) {
                    val end = (pos + maxLen).coerceAtMost(line.length)
                    val cut = if (end < line.length) {
                        val sp = line.lastIndexOf(' ', end).takeIf { it > pos + maxLen / 2 }
                        val dot = line.lastIndexOf('.', end).takeIf { it > pos + maxLen / 2 }?.plus(1)
                        dot ?: sp ?: end
                    } else end
                    chunks += line.substring(pos, cut).trim()
                    pos = cut
                }
            } else {
                if (cur.isNotEmpty() && cur.length + 1 + line.length > maxLen) {
                    chunks += cur.toString()
                    cur.clear()
                }
                if (cur.isNotEmpty()) cur.append('\n')
                cur.append(line)
            }
        }
        if (cur.isNotEmpty()) chunks += cur.toString()
        return chunks.filter { it.isNotBlank() }
    }

    private fun translateSingleChunk(text: String, targetLang: String): Response? = runCatching {
        com.music.spotui.data.DataSaver.check()
        val q = URLEncoder.encode(text, "UTF-8")
        val tl = URLEncoder.encode(translatorTag(targetLang), "UTF-8")
        val req = Request.Builder()
            .url("https://translate.googleapis.com/translate_a/single?client=gtx&sl=auto&tl=$tl&dt=t&q=$q")
            .header("User-Agent", "Mozilla/5.0")
            .build()
        AppHttp.client(timeoutMs = 12_000L).newCall(req).execute().use { r ->
            if (!r.isSuccessful) return null
            val responseBody = r.body.string()
            val root = JSONArray(responseBody)
            val chunks = root.optJSONArray(0)
                ?: return null
            val translated = buildString {
                for (i in 0 until chunks.length()) {
                    val piece = chunks.optJSONArray(i)?.optString(0) ?: continue
                    append(piece)
                }
            }.ifBlank { return null }
            Response(translated, root.optString(2).ifBlank { null })
        }
    }.getOrElse {
        Log.e(TAG, "translate failed", it)
        null
    }
}
