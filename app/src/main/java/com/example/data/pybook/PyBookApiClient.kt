package com.example.data.pybook

import android.util.Log
import com.example.audio.TextSegmenter
import com.example.data.importer.ImportedDocumentPayload
import com.example.data.model.AudioChapter
import com.example.data.model.SourceType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.Locale
import java.util.concurrent.TimeUnit

private const val PYBOOK_TAG = "PyBookApiClient"
private const val PYBOOK_BASE_URL = "https://tubelens-neon.vercel.app/pybook"
private const val PYBOOK_UA = "CadenceAudioReader/1.0 (Android)"
private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

data class PyBookCategory(
    val id: String,
    val label: String
)

data class PyBookAsset(
    val format: String,
    val url: String,
    val downloadUrl: String?
)

data class PyBookWork(
    val id: String,
    val source: String,
    val kind: String,
    val title: String,
    val authors: List<String>,
    val year: Int?,
    val language: String?,
    val publisher: String?,
    val coverUrl: String?,
    val description: String?,
    val subjects: List<String>,
    val assets: List<PyBookAsset>,
    val sourceUrl: String?,
    val rights: String? = null
) {
    val primaryAuthor: String
        get() = authors.firstOrNull()?.takeIf { it.isNotBlank() } ?: publisher?.takeIf { it.isNotBlank() } ?: "Classic Author"

    /**
     * Confirms free access from explicit rights/license metadata when the catalog
     * provides it, otherwise falls back to sources that only serve public-domain or
     * openly licensed works. `downloadable=true` is not sufficient on its own.
     */
    val isFreeAccess: Boolean
        get() {
            val declared = rights?.lowercase()
            if (!declared.isNullOrBlank()) {
                return listOf("public domain", "public-domain", "publicdomain", "cc0", "cc-by", "creative commons", "free", "open access")
                    .any { declared.contains(it) }
            }
            return source.lowercase() in FREE_SOURCES
        }

    private companion object {
        val FREE_SOURCES = setOf(
            "gutendex",
            "standardebooks",
            "librivox",
            "internetarchive",
            "openlibrary",
            "arxiv"
        )
    }

    val sourceLabel: String
        get() = when (source.lowercase()) {
            "gutendex" -> "Project Gutenberg"
            "standardebooks" -> "Standard Ebooks"
            "openlibrary" -> "Open Library"
            "internetarchive" -> "Internet Archive"
            "googlebooks" -> "Google Books"
            "arxiv" -> "arXiv Papers"
            "librivox" -> "LibriVox"
            else -> source.replaceFirstChar { it.uppercase() }
        }
}

data class PyBookVoice(
    val id: String,
    val name: String,
    val engine: String,
    val language: String,
    val languageName: String,
    val accent: String,
    val gender: String,
    val sampleText: String,
    val available: Boolean,
    val previewUrl: String
) {
    val accentBadge: String
        get() = accent.ifBlank { languageName }
}

data class PyBookWordSpan(
    val index: Int,
    val text: String,
    val charStart: Int,
    val charEnd: Int
)

data class PyBookSentence(
    val index: Int,
    val chapterIndex: Int,
    val text: String,
    val words: List<PyBookWordSpan>
)

data class PyBookChapter(
    val index: Int,
    val title: String,
    val sentenceStart: Int,
    val sentenceEnd: Int
)

data class PyBookScript(
    val scriptId: String,
    val title: String,
    val language: String,
    val workId: String?,
    val chapters: List<PyBookChapter>,
    val sentences: List<PyBookSentence>
)

data class PyBookWordTiming(
    val index: Int,
    val word: String,
    val startMs: Int,
    val endMs: Int
)

data class PyBookTimingsResult(
    val scriptId: String,
    val sentenceIndex: Int,
    val fromWord: Int,
    val voice: String,
    val durationMs: Int,
    val timings: List<PyBookWordTiming>
)

data class PyBookSwitchResult(
    val scriptId: String,
    val sentenceIndex: Int,
    val wordIndex: Int,
    val newVoice: String,
    val durationMs: Int,
    val audioUrl: String,
    val timings: List<PyBookWordTiming>
)

class PyBookApiClient {

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    // --- CATALOG ENDPOINTS ---

    suspend fun fetchCategories(): List<PyBookCategory> = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url("$PYBOOK_BASE_URL/api/v1/categories")
            .header("User-Agent", PYBOOK_UA)
            .build()

        val raw = executeString(request, "Could not load catalog categories.")
        val arr = org.json.JSONArray(raw)
        val categories = mutableListOf<PyBookCategory>()
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val id = obj.optString("id").trim()
            val label = obj.optString("label").trim()
            if (id.isNotBlank() && label.isNotBlank()) {
                categories.add(PyBookCategory(id = id, label = label))
            }
        }
        categories
    }

    suspend fun fetchTopWorks(
        category: String? = null,
        kind: String? = null,
        limit: Int = 24
    ): List<PyBookWork> = withContext(Dispatchers.IO) {
        val urlBuilder = "$PYBOOK_BASE_URL/api/v1/top".toHttpUrl().newBuilder()
            .addQueryParameter("limit", limit.toString())
            .addQueryParameter("downloadable", "true")
        if (!category.isNullOrBlank() && !category.equals("all", ignoreCase = true)) {
            urlBuilder.addQueryParameter("category", category.trim().lowercase())
        }
        if (!kind.isNullOrBlank()) {
            urlBuilder.addQueryParameter("kinds", kind.trim().lowercase())
        }

        val request = Request.Builder()
            .url(urlBuilder.build())
            .header("User-Agent", PYBOOK_UA)
            .build()

        val raw = executeString(request, "Could not reach PyBook catalog.")
        parseWorksResponse(raw)
    }

    suspend fun searchWorks(
        query: String,
        category: String? = null,
        kind: String? = null,
        limit: Int = 24
    ): List<PyBookWork> = withContext(Dispatchers.IO) {
        val urlBuilder = "$PYBOOK_BASE_URL/api/v1/search".toHttpUrl().newBuilder()
            .addQueryParameter("q", query.trim())
            .addQueryParameter("limit", limit.toString())
            .addQueryParameter("downloadable", "true")
        if (!category.isNullOrBlank() && !category.equals("all", ignoreCase = true)) {
            urlBuilder.addQueryParameter("category", category.trim().lowercase())
        }
        if (!kind.isNullOrBlank()) {
            urlBuilder.addQueryParameter("kinds", kind.trim().lowercase())
        }

        val request = Request.Builder()
            .url(urlBuilder.build())
            .header("User-Agent", PYBOOK_UA)
            .build()

        val raw = executeString(request, "Book search failed.")
        parseWorksResponse(raw)
    }

    // --- KOKORO NEURAL TTS VOICES & PREVIEW ---

    suspend fun fetchVoices(): List<PyBookVoice> = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url("$PYBOOK_BASE_URL/api/v1/tts/voices")
            .header("User-Agent", PYBOOK_UA)
            .build()

        val raw = executeString(request, "Could not load neural voices.")
        val arr = org.json.JSONArray(raw)
        val voices = mutableListOf<PyBookVoice>()
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val available = obj.optBoolean("available", true)
            if (!available) continue
            val id = obj.optString("id").trim()
            if (id.isBlank()) continue
            voices.add(
                PyBookVoice(
                    id = id,
                    name = obj.optString("name", id).trim(),
                    engine = obj.optString("engine", "kokoro-onnx"),
                    language = obj.optString("language", "en-us"),
                    languageName = obj.optString("language_name", "English (US)"),
                    accent = obj.optString("accent", "American"),
                    gender = obj.optString("gender", "female").lowercase(),
                    sampleText = obj.optString(
                        "sample_text",
                        "The rain tapped softly against the library window as the old clock struck midnight."
                    ),
                    available = available,
                    previewUrl = obj.optString("preview_url", "/api/v1/tts/voices/$id/preview")
                )
            )
        }
        voices
    }

    suspend fun downloadVoicePreviewAudio(
        voiceId: String,
        speed: Float = 1.0f
    ): ByteArray = withContext(Dispatchers.IO) {
        val url = "$PYBOOK_BASE_URL/api/v1/tts/voices/$voiceId/preview".toHttpUrl().newBuilder()
            .addQueryParameter("format", "mp3")
            .addQueryParameter("speed", String.format(Locale.US, "%.2f", speed.coerceIn(0.5f, 2.0f)))
            .build()

        val request = Request.Builder()
            .url(url)
            .header("User-Agent", PYBOOK_UA)
            .build()

        executeBytes(request, "Voice preview unavailable.")
    }

    // --- SCRIPTS, AUDIO, TIMINGS & LIVE VOICE SWITCHING ---

    suspend fun createScriptFromWork(
        workId: String,
        title: String? = null
    ): PyBookScript = withContext(Dispatchers.IO) {
        val payload = JSONObject().apply {
            put("work_id", workId)
            if (!title.isNullOrBlank()) put("title", title.take(190))
        }
        val request = Request.Builder()
            .url("$PYBOOK_BASE_URL/api/v1/tts/scripts")
            .header("User-Agent", PYBOOK_UA)
            .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
            .build()

        val raw = executeString(request, "Could not prepare chapters for this book.")
        parseScript(raw)
    }

    suspend fun createScriptFromText(
        text: String,
        title: String? = null
    ): PyBookScript = withContext(Dispatchers.IO) {
        val safeText = text.trim().take(350_000)
        val payload = JSONObject().apply {
            put("text", safeText)
            if (!title.isNullOrBlank()) put("title", title.take(190))
        }
        val request = Request.Builder()
            .url("$PYBOOK_BASE_URL/api/v1/tts/scripts")
            .header("User-Agent", PYBOOK_UA)
            .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
            .build()

        val raw = executeString(request, "Could not prepare audio script.")
        parseScript(raw)
    }

    suspend fun fetchSentenceTimings(
        scriptId: String,
        sentenceIndex: Int,
        voiceId: String,
        speed: Float,
        fromWord: Int = 0
    ): PyBookTimingsResult = withContext(Dispatchers.IO) {
        val url = "$PYBOOK_BASE_URL/api/v1/tts/scripts/$scriptId/sentences/$sentenceIndex/timings".toHttpUrl().newBuilder()
            .addQueryParameter("voice", voiceId)
            .addQueryParameter("speed", String.format(Locale.US, "%.2f", speed.coerceIn(0.5f, 2.0f)))
            .addQueryParameter("from_word", fromWord.coerceAtLeast(0).toString())
            .build()

        val request = Request.Builder()
            .url(url)
            .header("User-Agent", PYBOOK_UA)
            .build()

        val raw = executeString(request, "Could not fetch word timings.")
        val root = JSONObject(raw)
        PyBookTimingsResult(
            scriptId = root.optString("script_id", scriptId),
            sentenceIndex = root.optInt("sentence_index", sentenceIndex),
            fromWord = root.optInt("from_word", fromWord),
            voice = root.optString("voice", voiceId),
            durationMs = root.optInt("duration_ms", 0),
            timings = parseTimingsArray(root.optJSONArray("timings"))
        )
    }

    suspend fun downloadSentenceAudio(
        scriptId: String,
        sentenceIndex: Int,
        voiceId: String,
        speed: Float,
        fromWord: Int = 0
    ): ByteArray = withContext(Dispatchers.IO) {
        val url = "$PYBOOK_BASE_URL/api/v1/tts/scripts/$scriptId/sentences/$sentenceIndex/audio".toHttpUrl().newBuilder()
            .addQueryParameter("voice", voiceId)
            .addQueryParameter("speed", String.format(Locale.US, "%.2f", speed.coerceIn(0.5f, 2.0f)))
            .addQueryParameter("format", "mp3")
            .addQueryParameter("from_word", fromWord.coerceAtLeast(0).toString())
            .build()

        val request = Request.Builder()
            .url(url)
            .header("User-Agent", PYBOOK_UA)
            .build()

        executeBytes(request, "Could not stream neural narration audio.")
    }

    suspend fun switchVoice(
        scriptId: String,
        sentenceIndex: Int,
        wordIndex: Int,
        oldVoice: String?,
        newVoice: String,
        speed: Float
    ): PyBookSwitchResult = withContext(Dispatchers.IO) {
        val payload = JSONObject().apply {
            put("script_id", scriptId)
            put("sentence_index", sentenceIndex.coerceAtLeast(0))
            put("word_index", wordIndex.coerceAtLeast(0))
            if (!oldVoice.isNullOrBlank()) put("old_voice", oldVoice)
            put("new_voice", newVoice)
            put("speed", speed.coerceIn(0.5f, 2.0f).toDouble())
            put("format", "mp3")
        }
        val request = Request.Builder()
            .url("$PYBOOK_BASE_URL/api/v1/tts/switch")
            .header("User-Agent", PYBOOK_UA)
            .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
            .build()

        val raw = executeString(request, "Could not switch voice right now.")
        val root = JSONObject(raw)
        PyBookSwitchResult(
            scriptId = root.optString("script_id", scriptId),
            sentenceIndex = root.optInt("sentence_index", sentenceIndex),
            wordIndex = root.optInt("word_index", wordIndex),
            newVoice = root.optString("new_voice", newVoice),
            durationMs = root.optInt("duration_ms", 0),
            audioUrl = root.optString("audio_url", ""),
            timings = parseTimingsArray(root.optJSONArray("timings"))
        )
    }

    suspend fun downloadAudioByRelativeUrl(relativeOrAbsoluteUrl: String): ByteArray = withContext(Dispatchers.IO) {
        val resolved = if (relativeOrAbsoluteUrl.startsWith("http")) {
            relativeOrAbsoluteUrl
        } else {
            val cleaned = if (relativeOrAbsoluteUrl.startsWith("/")) relativeOrAbsoluteUrl else "/$relativeOrAbsoluteUrl"
            "$PYBOOK_BASE_URL$cleaned"
        }
        val request = Request.Builder()
            .url(resolved)
            .header("User-Agent", PYBOOK_UA)
            .build()
        executeBytes(request, "Could not fetch switched audio stream.")
    }

    // --- CONVERSION TO CADENCE LIBRARY DOCUMENT ---

    fun buildImportedPayloadFromWork(work: PyBookWork, script: PyBookScript): ImportedDocumentPayload {
        val chapters = mutableListOf<AudioChapter>()
        if (script.chapters.isNotEmpty() && script.sentences.isNotEmpty()) {
            for (ch in script.chapters.take(40)) {
                val start = ch.sentenceStart.coerceIn(0, script.sentences.size)
                val end = ch.sentenceEnd.coerceIn(start, script.sentences.size)
                if (end <= start) continue
                val body = script.sentences.subList(start, end)
                    .joinToString(" ") { it.text.trim() }
                    .trim()
                if (body.length >= 20) {
                    chapters.add(
                        AudioChapter(
                            title = ch.title.ifBlank { "Chapter ${ch.index + 1}" }.take(140),
                            body = body.take(11_500)
                        )
                    )
                }
            }
        }
        if (chapters.isEmpty() && script.sentences.isNotEmpty()) {
            val fullText = script.sentences.joinToString(" ") { it.text.trim() }
            chapters.addAll(
                TextSegmenter.splitTextIntoChapters(work.title, fullText.take(360_000), maxCharsPerChapter = 8500)
                    .take(36)
            )
        }
        if (chapters.isEmpty()) {
            throw IllegalStateException("This edition doesn't have extractable readable text. Try another book.")
        }

        val accents = listOf("BLUSH", "SAGE", "SAND", "MIST", "INDIGO")
        val accent = accents[kotlin.math.abs(work.id.hashCode()) % accents.size]
        val sourceType = when (work.kind.lowercase()) {
            "paper", "article", "magazine" -> SourceType.ARTICLE
            else -> SourceType.BOOK
        }
        val category = work.subjects.firstOrNull()?.take(45)
            ?: work.sourceLabel

        return ImportedDocumentPayload(
            title = work.title.take(150),
            author = work.primaryAuthor.take(90),
            sourceType = sourceType,
            category = category,
            accentKey = accent,
            coverKey = "midnight_atlas",
            chapters = chapters,
            estimatedMinutes = TextSegmenter.estimateMinutesForChapters(chapters),
            summary = work.description?.take(320)
                ?: chapters.first().body.take(260),
            sourceUrl = work.sourceUrl,
            coverImageUrl = work.coverUrl
        )
    }

    // --- PRIVATE PARSERS ---

    private fun executeString(request: Request, fallbackError: String): String {
        httpClient.newCall(request).execute().use { resp ->
            if (!resp.isSuccessful) {
                Log.w(PYBOOK_TAG, "HTTP ${resp.code} for ${request.url}")
                throw IllegalStateException("$fallbackError (HTTP ${resp.code})")
            }
            return resp.body?.string().orEmpty()
        }
    }

    private fun executeBytes(request: Request, fallbackError: String): ByteArray {
        httpClient.newCall(request).execute().use { resp ->
            if (!resp.isSuccessful) {
                Log.w(PYBOOK_TAG, "HTTP ${resp.code} for ${request.url}")
                throw IllegalStateException("$fallbackError (HTTP ${resp.code})")
            }
            val bytes = resp.body?.bytes()
            if (bytes == null || bytes.isEmpty()) {
                throw IllegalStateException("$fallbackError (empty audio)")
            }
            return bytes
        }
    }

    private fun parseWorksResponse(raw: String): List<PyBookWork> {
        val root = JSONObject(raw)
        val arr = root.optJSONArray("results") ?: return emptyList()
        val works = mutableListOf<PyBookWork>()
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val id = obj.optString("id").trim()
            val title = obj.optString("title").trim()
            if (id.isBlank() || title.isBlank()) continue

            val authorsArr = obj.optJSONArray("authors")
            val authors = mutableListOf<String>()
            if (authorsArr != null) {
                for (j in 0 until authorsArr.length()) {
                    val a = authorsArr.optString(j).trim()
                    if (a.isNotBlank()) authors.add(a)
                }
            }

            val subjectsArr = obj.optJSONArray("subjects")
            val subjects = mutableListOf<String>()
            if (subjectsArr != null) {
                for (j in 0 until minOf(subjectsArr.length(), 4)) {
                    val s = subjectsArr.optString(j).substringBefore("--").trim()
                    if (s.isNotBlank()) subjects.add(s)
                }
            }

            val assetsArr = obj.optJSONArray("assets")
            val assets = mutableListOf<PyBookAsset>()
            if (assetsArr != null) {
                for (j in 0 until assetsArr.length()) {
                    val aObj = assetsArr.optJSONObject(j) ?: continue
                    val fmt = aObj.optString("format").trim()
                    val url = aObj.optString("url").trim()
                    val dlUrl = aObj.optString("download_url").takeIf { it.isNotBlank() && it != "null" }
                    if (fmt.isNotBlank() && url.isNotBlank()) {
                        assets.add(PyBookAsset(format = fmt, url = url, downloadUrl = dlUrl))
                    }
                }
            }

            val coverRaw = obj.optString("cover").takeIf { it.startsWith("http") }
            val descRaw = obj.optString("description").takeIf { it.isNotBlank() && it != "null" }
            val yearVal = if (obj.isNull("year")) null else obj.optInt("year").takeIf { it > 0 }
            val langRaw = obj.optString("language").takeIf { it.isNotBlank() && it != "null" }
            val pubRaw = obj.optString("publisher").takeIf { it.isNotBlank() && it != "null" }
            val srcUrl = obj.optString("source_url").takeIf { it.startsWith("http") }
            val rightsRaw = listOf("rights", "license", "licence", "access", "availability")
                .map { obj.optString(it).trim() }
                .filter { it.isNotBlank() && it != "null" }
                .distinct()
                .joinToString(" | ")
                .takeIf { it.isNotBlank() }

            works.add(
                PyBookWork(
                    id = id,
                    source = obj.optString("source", "catalog"),
                    kind = obj.optString("kind", "book"),
                    title = title,
                    authors = authors,
                    year = yearVal,
                    language = langRaw,
                    publisher = pubRaw,
                    coverUrl = coverRaw,
                    description = descRaw,
                    subjects = subjects,
                    assets = assets,
                    sourceUrl = srcUrl,
                    rights = rightsRaw
                )
            )
        }
        return works
    }

    private fun parseScript(raw: String): PyBookScript {
        val root = JSONObject(raw)
        val chaptersArr = root.optJSONArray("chapters")
        val chapters = mutableListOf<PyBookChapter>()
        if (chaptersArr != null) {
            for (i in 0 until chaptersArr.length()) {
                val c = chaptersArr.optJSONObject(i) ?: continue
                chapters.add(
                    PyBookChapter(
                        index = c.optInt("index", i),
                        title = c.optString("title", "Chapter ${i + 1}"),
                        sentenceStart = c.optInt("sentence_start", 0),
                        sentenceEnd = c.optInt("sentence_end", 0)
                    )
                )
            }
        }

        val sentencesArr = root.optJSONArray("sentences")
        val sentences = mutableListOf<PyBookSentence>()
        if (sentencesArr != null) {
            for (i in 0 until sentencesArr.length()) {
                val s = sentencesArr.optJSONObject(i) ?: continue
                val wordsArr = s.optJSONArray("words")
                val words = mutableListOf<PyBookWordSpan>()
                if (wordsArr != null) {
                    for (j in 0 until wordsArr.length()) {
                        val w = wordsArr.optJSONObject(j) ?: continue
                        words.add(
                            PyBookWordSpan(
                                index = w.optInt("index", j),
                                text = w.optString("text", ""),
                                charStart = w.optInt("char_start", 0),
                                charEnd = w.optInt("char_end", 0)
                            )
                        )
                    }
                }
                sentences.add(
                    PyBookSentence(
                        index = s.optInt("index", i),
                        chapterIndex = s.optInt("chapter_index", 0),
                        text = s.optString("text", ""),
                        words = words
                    )
                )
            }
        }

        return PyBookScript(
            scriptId = root.optString("script_id", ""),
            title = root.optString("title", ""),
            language = root.optString("language", "auto"),
            workId = root.optString("work_id").takeIf { it.isNotBlank() && it != "null" },
            chapters = chapters,
            sentences = sentences
        )
    }

    private fun parseTimingsArray(arr: org.json.JSONArray?): List<PyBookWordTiming> {
        if (arr == null) return emptyList()
        val list = mutableListOf<PyBookWordTiming>()
        for (i in 0 until arr.length()) {
            val t = arr.optJSONObject(i) ?: continue
            list.add(
                PyBookWordTiming(
                    index = t.optInt("index", i),
                    word = t.optString("word", ""),
                    startMs = t.optInt("start_ms", 0),
                    endMs = t.optInt("end_ms", 0)
                )
            )
        }
        return list
    }
}
