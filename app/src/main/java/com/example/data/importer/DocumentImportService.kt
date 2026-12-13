package com.example.data.importer

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.example.audio.TextSegmenter
import com.example.data.ai.GeminiCadenceService
import com.example.data.model.AudioChapter
import com.example.data.model.SourceType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URI
import java.util.concurrent.TimeUnit

data class ImportedDocumentPayload(
    val title: String,
    val author: String,
    val sourceType: SourceType,
    val category: String,
    val accentKey: String,
    val coverKey: String,
    val chapters: List<AudioChapter>,
    val estimatedMinutes: Int,
    val summary: String?,
    val sourceUrl: String?,
    val coverImageUrl: String? = null
)

class DocumentImportService(
    private val context: Context,
    private val geminiService: GeminiCadenceService
) {
    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    suspend fun importFromWebUrl(rawUrl: String): ImportedDocumentPayload = withContext(Dispatchers.IO) {
        val normalizedUrl = rawUrl.trim().let { url ->
            if (url.startsWith("http://") || url.startsWith("https://")) url else "https://$url"
        }
        val parsedUri = try {
            URI(normalizedUrl)
        } catch (_: Exception) {
            throw IllegalArgumentException("Please enter a valid web article URL.")
        }
        val host = parsedUri.host?.removePrefix("www.") ?: "Web Article"

        val request = Request.Builder()
            .url(normalizedUrl)
            .header("User-Agent", "Mozilla/5.0 (Linux; Android 15) CadenceReader/1.0")
            .build()

        val html = httpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw IllegalStateException("Could not load article (HTTP ${response.code}).")
            }
            response.body?.string().orEmpty()
        }

        if (html.isBlank()) {
            throw IllegalStateException("The web page returned empty content.")
        }

        val extractedTitle = Regex("<title[^>]*>(.*?)</title>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
            .find(html)?.groupValues?.getOrNull(1)
            ?.let { decodeHtmlEntities(it).trim() }
            ?.takeIf { it.isNotBlank() }
            ?: host

        val cleanedText = extractReadableHtmlText(html)
        if (cleanedText.length < 40) {
            throw IllegalStateException("Could not extract readable article paragraphs from this URL. Try pasting the text directly.")
        }

        val chapters = TextSegmenter.splitTextIntoChapters(extractedTitle, cleanedText)
        ImportedDocumentPayload(
            title = extractedTitle.take(150),
            author = host.take(90),
            sourceType = SourceType.WEB,
            category = "Web Article",
            accentKey = "MIST",
            coverKey = "amber_essays",
            chapters = chapters,
            estimatedMinutes = TextSegmenter.estimateMinutesForChapters(chapters),
            summary = cleanedText.take(240),
            sourceUrl = normalizedUrl.take(500)
        )
    }

    suspend fun importFromDeviceUri(uri: Uri): ImportedDocumentPayload = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        val fileName = resolveDisplayName(uri) ?: "Imported Document"
        val mimeType = resolver.getType(uri).orEmpty().lowercase()
        val isPdf = mimeType.contains("pdf") || fileName.lowercase().endsWith(".pdf")

        if (isPdf) {
            val bytes = resolver.openInputStream(uri)?.use { it.readBytes() }
                ?: throw IllegalStateException("Unable to read the selected PDF file.")
            val extracted = geminiService.extractReadableChaptersFromPdf(bytes, fileName)
            ImportedDocumentPayload(
                title = extracted.title.take(150),
                author = extracted.author.take(90),
                sourceType = SourceType.PDF,
                category = extracted.category.take(50),
                accentKey = "INDIGO",
                coverKey = "blue_horizon",
                chapters = extracted.chapters,
                estimatedMinutes = TextSegmenter.estimateMinutesForChapters(extracted.chapters),
                summary = extracted.summary.take(500),
                sourceUrl = null
            )
        } else {
            val rawText = resolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                ?: throw IllegalStateException("Unable to read the selected text file.")
            val cleanBody = stripMarkdownNoise(rawText)
            if (cleanBody.length < 10) {
                throw IllegalStateException("The selected file appears to be empty.")
            }
            val cleanTitle = fileName.substringBeforeLast('.').ifBlank { fileName }
            val chapters = TextSegmenter.splitTextIntoChapters(cleanTitle, cleanBody)
            ImportedDocumentPayload(
                title = cleanTitle.take(150),
                author = "Device Document",
                sourceType = SourceType.ARTICLE,
                category = "Imported Text",
                accentKey = "SAGE",
                coverKey = "quiet_craft",
                chapters = chapters,
                estimatedMinutes = TextSegmenter.estimateMinutesForChapters(chapters),
                summary = cleanBody.take(240),
                sourceUrl = null
            )
        }
    }

    fun buildFromPastedText(title: String, author: String, body: String): ImportedDocumentPayload {
        val cleanBody = stripMarkdownNoise(body)
        require(cleanBody.length >= 12) { "Please paste at least a sentence of text to narrate." }
        val safeTitle = title.trim().ifBlank {
            cleanBody.lineSequence().firstOrNull { it.isNotBlank() }?.take(60) ?: "Pasted Note"
        }
        val safeAuthor = author.trim().ifBlank { "Personal Note" }
        val chapters = TextSegmenter.splitTextIntoChapters(safeTitle, cleanBody)
        return ImportedDocumentPayload(
            title = safeTitle.take(150),
            author = safeAuthor.take(90),
            sourceType = SourceType.PASTE,
            category = "Personal Notes",
            accentKey = "SAND",
            coverKey = "amber_essays",
            chapters = chapters,
            estimatedMinutes = TextSegmenter.estimateMinutesForChapters(chapters),
            summary = cleanBody.take(240),
            sourceUrl = null
        )
    }

    private fun resolveDisplayName(uri: Uri): String? {
        return try {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
        } catch (_: Exception) {
            uri.lastPathSegment
        }
    }

    private fun extractReadableHtmlText(html: String): String {
        val withoutNoise = html
            .replace(Regex("<(script|style|noscript|svg|header|footer|nav|aside)[^>]*>.*?</\\1>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)), " ")

        val paragraphs = Regex("<(p|h1|h2|h3|blockquote|li)[^>]*>(.*?)</\\1>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
            .findAll(withoutNoise)
            .map { match ->
                val raw = match.groupValues[2].replace(Regex("<[^>]+>"), " ")
                decodeHtmlEntities(raw).replace(Regex("\\s+"), " ").trim()
            }
            .filter { it.length >= 25 }
            .toList()

        if (paragraphs.size >= 2) {
            return paragraphs.joinToString("\n\n")
        }

        val fallback = withoutNoise
            .replace(Regex("<[^>]+>"), "\n")
            .let { decodeHtmlEntities(it) }
            .lines()
            .map { it.trim() }
            .filter { it.length >= 30 }
            .joinToString("\n\n")
        return fallback
    }

    private fun decodeHtmlEntities(text: String): String = text
        .replace("&nbsp;", " ")
        .replace("&amp;", "&")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&quot;", "\"")
        .replace("&#39;", "'")
        .replace("&rsquo;", "'")
        .replace("&lsquo;", "'")
        .replace("&rdquo;", "\"")
        .replace("&ldquo;", "\"")
        .replace("&mdash;", " — ")
        .replace("&ndash;", " - ")

    private fun stripMarkdownNoise(text: String): String = text
        .replace(Regex("!\\[[^\\]]*\\]\\([^)]*\\)"), "")
        .replace(Regex("\\[([^\\]]+)\\]\\([^)]*\\)"), "$1")
        .replace(Regex("[*_`~]{1,3}"), "")
        .trim()
}
