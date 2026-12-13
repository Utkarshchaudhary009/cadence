package com.example.data.ai

import android.util.Log
import com.example.data.model.AiRecommendation
import com.example.data.model.AudioChapter
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeout
import org.json.JSONObject

private const val AI_TAG = "GeminiCadenceService"
private const val PRIMARY_TIMEOUT_MS = 25_000L
private const val FALLBACK_TIMEOUT_MS = 35_000L
private const val MAX_INLINE_PDF_BYTES = 18 * 1024 * 1024

private val TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:429|503|504)\\b")
private val NON_TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:400|401|403)\\b")
private val TRANSIENT_SERVER_ERROR_PHRASES = listOf(
    "unavailable",
    "overloaded",
    "high demand",
    "resource exhausted",
    "resource_exhausted",
    "quota",
    "rate limit",
    "too many requests",
    "deadline exceeded",
)

data class ExtractedPdfDocument(
    val title: String,
    val author: String,
    val category: String,
    val summary: String,
    val chapters: List<AudioChapter>
)

data class SpokenSummaryResult(
    val title: String,
    val keyTakeaway: String,
    val chapters: List<AudioChapter>,
    val estimatedMinutes: Int
)

class GeminiCadenceService {

    private val recommendationsSchema = Schema.obj(
        properties = mapOf(
            "recommendations" to Schema.array(
                items = Schema.obj(
                    properties = mapOf(
                        "title" to Schema.string(description = "Compelling literary book or audio essay title"),
                        "author" to Schema.string(description = "Author name or editorial desk name"),
                        "category" to Schema.string(description = "Short topic category such as Science, Mindfulness, Design, Literary Fiction, History, or Productivity"),
                        "reason" to Schema.string(description = "One warm, specific sentence explaining why this matches the listener's recent reading history"),
                        "estimatedMinutes" to Schema.integer(description = "Estimated listening time between 3 and 15 minutes"),
                        "accentKey" to Schema.enumeration(
                            values = listOf("BLUSH", "SAGE", "SAND", "MIST", "INDIGO"),
                            description = "Visual palette tint"
                        ),
                        "coverKey" to Schema.enumeration(
                            values = listOf("midnight_atlas", "quiet_craft", "amber_essays", "blue_horizon"),
                            description = "Matching editorial cover illustration key"
                        ),
                        "sampleBody" to Schema.string(description = "A rich, vivid 160 to 240 word spoken-word essay or opening chapter ready to be narrated aloud with clear sentences and zero markdown formatting")
                    )
                ),
                description = "Exactly 4 personalized audio recommendations"
            )
        )
    )

    private val pdfExtractionSchema = Schema.obj(
        properties = mapOf(
            "title" to Schema.string(description = "Clean document title"),
            "author" to Schema.string(description = "Author or source organization"),
            "category" to Schema.string(description = "Concise topic category"),
            "summary" to Schema.string(description = "Two-sentence audio preview summary"),
            "chapters" to Schema.array(
                items = Schema.obj(
                    properties = mapOf(
                        "title" to Schema.string(description = "Section or chapter title"),
                        "body" to Schema.string(description = "Clean plain-text narration prose extracted from this section with page numbers, headers, and artifacts removed")
                    )
                ),
                description = "Ordered list of clean narrative chapters extracted from the PDF"
            )
        )
    )

    private val spokenSummarySchema = Schema.obj(
        properties = mapOf(
            "briefTitle" to Schema.string(description = "Concise spoken audio brief title such as AI Brief · Book Title"),
            "keyTakeaway" to Schema.string(description = "One warm, insightful sentence capturing the core thesis"),
            "estimatedMinutes" to Schema.integer(description = "Estimated listening length between 2 and 5 minutes"),
            "sections" to Schema.array(
                items = Schema.obj(
                    properties = mapOf(
                        "heading" to Schema.string(description = "Short spoken section heading such as The Core Idea, Essential Insights, or Lasting Takeaway"),
                        "spokenProse" to Schema.string(description = "Natural plain-text narration prose meant to be heard aloud with zero markdown or bullet syntax")
                    )
                ),
                description = "3 short spoken audio brief sections"
            )
        )
    )

    private fun recommendationsConfig(level: ThinkingLevel) = generationConfig {
        responseMimeType = "application/json"
        responseSchema = recommendationsSchema
        maxOutputTokens = 6144
        thinkingConfig = thinkingConfig {
            thinkingLevel = level
        }
    }

    private fun pdfConfig(level: ThinkingLevel) = generationConfig {
        responseMimeType = "application/json"
        responseSchema = pdfExtractionSchema
        maxOutputTokens = 8192
        thinkingConfig = thinkingConfig {
            thinkingLevel = level
        }
    }

    private val primaryRecModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-4-hydrogen",
            generationConfig = recommendationsConfig(ThinkingLevel.LOW)
        )
    }

    private val fallbackRecModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-3.5-flash-lite",
            generationConfig = recommendationsConfig(ThinkingLevel.MINIMAL)
        )
    }

    private val primaryPdfModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-4-hydrogen",
            generationConfig = pdfConfig(ThinkingLevel.LOW)
        )
    }

    private val fallbackPdfModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-3.5-flash-lite",
            generationConfig = pdfConfig(ThinkingLevel.MINIMAL)
        )
    }

    private fun summaryConfig(level: ThinkingLevel) = generationConfig {
        responseMimeType = "application/json"
        responseSchema = spokenSummarySchema
        maxOutputTokens = 4096
        thinkingConfig = thinkingConfig {
            thinkingLevel = level
        }
    }

    private val primarySummaryModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-4-hydrogen",
            generationConfig = summaryConfig(ThinkingLevel.LOW)
        )
    }

    private val fallbackSummaryModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-3.5-flash-lite",
            generationConfig = summaryConfig(ThinkingLevel.MINIMAL)
        )
    }

    private fun isTransientAiFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) return true
        if (e is ServerException) {
            val message = e.message.orEmpty().lowercase()
            if ("app check" in message || NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message)) {
                return false
            }
            return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message) ||
                TRANSIENT_SERVER_ERROR_PHRASES.any { phrase -> phrase in message }
        }
        return false
    }

    private suspend fun <T> runWithFallback(
        primary: GenerativeModel,
        fallback: GenerativeModel,
        block: suspend (GenerativeModel) -> T
    ): T {
        try {
            return withTimeout(PRIMARY_TIMEOUT_MS) { block(primary) }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(AI_TAG, "Primary Gemini model timed out; falling back to gemini-3.5-flash-lite", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientAiFailure(e)) throw e
            Log.w(AI_TAG, "Primary Gemini model hit transient failure; falling back", e)
        }
        return withTimeout(FALLBACK_TIMEOUT_MS) { block(fallback) }
    }

    suspend fun generatePersonalizedRecommendations(
        userId: String,
        recentTitles: List<String>,
        categories: List<String>,
        bookmarkedExcerpts: List<String>
    ): List<AiRecommendation> {
        val historyContext = buildString {
            append("Listener's current library titles: ")
            append(recentTitles.take(8).ifEmpty { listOf("Letters from the Midnight Atlas", "The Architecture of Calm Attention") }.joinToString(", "))
            append("\nPreferred categories: ")
            append(categories.distinct().take(6).ifEmpty { listOf("Literary Fiction", "Mindfulness", "Design & Culture") }.joinToString(", "))
            if (bookmarkedExcerpts.isNotEmpty()) {
                append("\nFavorite bookmarked quotes: ")
                append(bookmarkedExcerpts.take(3).joinToString(" | "))
            }
        }

        val prompt = """
            You are the editorial curator for Cadence, an audio-first reading app that turns reading into a calming daily listening habit.
            Based on the listener's profile below, create 4 fresh, deeply engaging personalized audio recommendations (short essays or opening book chapters).
            Each recommendation must include a complete, beautifully written 160-240 word spoken-word `sampleBody` that sounds natural when read aloud by Text-to-Speech (plain prose sentences, no bullet points, no markdown).
            Vary the `accentKey` and `coverKey` across the 4 recommendations.

            $historyContext
        """.trimIndent()

        val jsonString = runWithFallback(primaryRecModel, fallbackRecModel) { model ->
            val buffer = StringBuilder()
            model.generateContentStream(prompt).collect { chunk ->
                val delta = chunk.text
                if (!delta.isNullOrEmpty()) {
                    buffer.append(delta)
                }
            }
            buffer.toString()
        }

        if (jsonString.isBlank()) {
            throw IllegalStateException("Gemini returned an empty recommendation response.")
        }

        val root = JSONObject(jsonString)
        val array = root.getJSONArray("recommendations")
        val results = mutableListOf<AiRecommendation>()
        for (i in 0 until array.length()) {
            val item = array.getJSONObject(i)
            results.add(
                AiRecommendation(
                    userId = userId,
                    title = item.optString("title", "Editorial Listen ${i + 1}").take(160),
                    author = item.optString("author", "Cadence Editorial").take(100),
                    category = item.optString("category", "Essays").take(50),
                    reason = item.optString("reason", "Picked based on your recent listening cadence.").take(400),
                    estimatedMinutes = item.optInt("estimatedMinutes", 6).coerceIn(1, 300),
                    accentKey = item.optString("accentKey", "SAND"),
                    coverKey = item.optString("coverKey", "amber_essays"),
                    sampleBody = item.optString("sampleBody", "").trim()
                )
            )
        }
        return results.filter { it.sampleBody.length >= 20 }
    }

    suspend fun extractReadableChaptersFromPdf(
        pdfBytes: ByteArray,
        fileName: String
    ): ExtractedPdfDocument {
        if (pdfBytes.isEmpty()) {
            throw IllegalArgumentException("Selected PDF file is empty.")
        }
        if (pdfBytes.size > MAX_INLINE_PDF_BYTES) {
            throw IllegalArgumentException("PDF exceeds the 18 MB extraction limit. Please pick a smaller document.")
        }

        val prompt = content {
            inlineData(pdfBytes, "application/pdf")
            text(
                "Extract the readable text from this PDF document ('$fileName') so it can be narrated aloud smoothly. " +
                    "Organize it into logical chapters or sections, strip out page headers, footers, and broken line wraps, " +
                    "and produce clean natural sentences with no markdown syntax."
            )
        }

        val jsonString = runWithFallback(primaryPdfModel, fallbackPdfModel) { model ->
            val buffer = StringBuilder()
            model.generateContentStream(prompt).collect { chunk ->
                val delta = chunk.text
                if (!delta.isNullOrEmpty()) {
                    buffer.append(delta)
                }
            }
            buffer.toString()
        }

        if (jsonString.isBlank()) {
            throw IllegalStateException("Unable to extract readable text from this PDF.")
        }

        val root = JSONObject(jsonString)
        val chaptersArr = root.optJSONArray("chapters")
        val chapters = mutableListOf<AudioChapter>()
        if (chaptersArr != null) {
            for (i in 0 until chaptersArr.length()) {
                val obj = chaptersArr.optJSONObject(i) ?: continue
                val body = obj.optString("body", "").trim()
                if (body.isNotEmpty()) {
                    chapters.add(
                        AudioChapter(
                            title = obj.optString("title", "Section ${i + 1}").take(160),
                            body = body
                        )
                    )
                }
            }
        }
        if (chapters.isEmpty()) {
            throw IllegalStateException("No readable text passages were found in this PDF.")
        }

        return ExtractedPdfDocument(
            title = root.optString("title", fileName.removeSuffix(".pdf")).ifBlank { fileName },
            author = root.optString("author", "Imported PDF").ifBlank { "Imported PDF" },
            category = root.optString("category", "Documents").ifBlank { "Documents" },
            summary = root.optString("summary", "Imported PDF document formatted for audio listening."),
            chapters = chapters
        )
    }

    suspend fun generateSpokenSummary(
        title: String,
        author: String,
        sourceText: String
    ): SpokenSummaryResult {
        val excerpt = sourceText.trim().take(24_000)
        require(excerpt.length >= 40) { "Not enough source text to summarize." }

        val prompt = """
            You are an acclaimed audio narrator for Cadence. Transform the book or article below into an engaging, warm, 3-minute spoken-word audio brief.
            Write natural, vivid sentences meant to be heard aloud (no bullet points, no markdown, no asterisks).
            Organize it into 3 short spoken sections: The Core Idea, Essential Insights, and Lasting Takeaway.

            Title: $title
            Author / Source: $author

            Source Text:
            $excerpt
        """.trimIndent()

        val jsonString = runWithFallback(primarySummaryModel, fallbackSummaryModel) { model ->
            val buffer = StringBuilder()
            model.generateContentStream(prompt).collect { chunk ->
                val delta = chunk.text
                if (!delta.isNullOrEmpty()) {
                    buffer.append(delta)
                }
            }
            buffer.toString()
        }

        if (jsonString.isBlank()) {
            throw IllegalStateException("Gemini returned an empty summary.")
        }

        val root = JSONObject(jsonString)
        val sectionsArr = root.optJSONArray("sections")
        val chapters = mutableListOf<AudioChapter>()
        if (sectionsArr != null) {
            for (i in 0 until sectionsArr.length()) {
                val sec = sectionsArr.optJSONObject(i) ?: continue
                val prose = sec.optString("spokenProse", "").trim()
                if (prose.isNotEmpty()) {
                    chapters.add(
                        AudioChapter(
                            title = sec.optString("heading", "Part ${i + 1}").take(120),
                            body = prose
                        )
                    )
                }
            }
        }
        if (chapters.isEmpty()) {
            throw IllegalStateException("Could not synthesize audio brief sections.")
        }

        return SpokenSummaryResult(
            title = root.optString("briefTitle", "AI Brief · $title").ifBlank { "AI Brief · $title" }.take(150),
            keyTakeaway = root.optString("keyTakeaway", "Executive audio summary of $title.").take(400),
            chapters = chapters,
            estimatedMinutes = root.optInt("estimatedMinutes", 3).coerceIn(1, 15)
        )
    }
}
