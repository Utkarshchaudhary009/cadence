package com.example.data.catalog

import android.util.Log
import android.util.Xml
import com.example.audio.TextSegmenter
import com.example.data.importer.DocumentImportService
import com.example.data.importer.ImportedDocumentPayload
import com.example.data.model.AudioChapter
import com.example.data.model.SourceType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import org.xmlpull.v1.XmlPullParser
import java.io.StringReader
import java.util.concurrent.TimeUnit

private const val CATALOG_TAG = "OpenContentCatalog"
private const val USER_AGENT = "CadenceAudioReader/1.0 (Android; open-knowledge-listener)"

data class GutenbergBookItem(
    val gutenbergId: Int,
    val title: String,
    val author: String,
    val subjects: List<String>,
    val downloadCount: Int,
    val coverImageUrl: String?,
    val plainTextUrl: String
)

data class WikipediaArticleItem(
    val pageId: Long,
    val title: String,
    val extractSnippet: String,
    val thumbnailUrl: String?,
    val articleUrl: String
)

data class RssFeedItem(
    val id: String,
    val publisher: String,
    val category: String,
    val title: String,
    val snippet: String,
    val articleUrl: String,
    val publishedLabel: String,
    val imageUrl: String?
)

private data class RssSourceSpec(
    val publisher: String,
    val category: String,
    val feedUrl: String
)

class OpenContentCatalogService(
    private val documentImportService: DocumentImportService
) {
    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    private val curatedFeeds = listOf(
        RssSourceSpec("Aeon", "Essays", "https://aeon.co/feed.rss"),
        RssSourceSpec("Ars Technica", "Tech", "https://feeds.arstechnica.com/arstechnica/index"),
        RssSourceSpec("MIT Tech Review", "Tech", "https://www.technologyreview.com/feed/"),
        RssSourceSpec("ScienceDaily", "Science", "https://www.sciencedaily.com/rss/top.xml")
    )

    // --- 1. PROJECT GUTENBERG (GUTENDEX API) ---

    suspend fun fetchGutenbergBooks(
        query: String = "",
        topic: String = ""
    ): List<GutenbergBookItem> = withContext(Dispatchers.IO) {
        val urlBuilder = "https://gutendex.com/books".toHttpUrl().newBuilder()
            .addQueryParameter("languages", "en")
            .addQueryParameter("mime_type", "text/plain")
        if (query.isNotBlank()) {
            urlBuilder.addQueryParameter("search", query.trim())
        }
        if (topic.isNotBlank() && !topic.equals("Popular", ignoreCase = true)) {
            urlBuilder.addQueryParameter("topic", topic.trim().lowercase())
        }

        val request = Request.Builder()
            .url(urlBuilder.build())
            .header("User-Agent", USER_AGENT)
            .build()

        val body = httpClient.newCall(request).execute().use { resp ->
            if (!resp.isSuccessful) {
                throw IllegalStateException("Project Gutenberg catalog unavailable (HTTP ${resp.code}).")
            }
            resp.body?.string().orEmpty()
        }

        val root = JSONObject(body)
        val results = root.optJSONArray("results") ?: return@withContext emptyList()
        val books = mutableListOf<GutenbergBookItem>()

        for (i in 0 until results.length()) {
            val obj = results.optJSONObject(i) ?: continue
            val formats = obj.optJSONObject("formats") ?: continue
            val textUrl = pickGutenbergPlainTextUrl(formats) ?: continue
            val coverUrl = formats.optString("image/jpeg").takeIf { it.startsWith("http") }

            val authorsArr = obj.optJSONArray("authors")
            val authorName = if (authorsArr != null && authorsArr.length() > 0) {
                formatAuthorName(authorsArr.optJSONObject(0)?.optString("name").orEmpty())
            } else {
                "Classic Author"
            }

            val subjectsArr = obj.optJSONArray("subjects")
            val subjects = mutableListOf<String>()
            if (subjectsArr != null) {
                for (j in 0 until minOf(subjectsArr.length(), 3)) {
                    val s = subjectsArr.optString(j).substringBefore("--").trim()
                    if (s.isNotBlank()) subjects.add(s)
                }
            }

            books.add(
                GutenbergBookItem(
                    gutenbergId = obj.optInt("id", i),
                    title = obj.optString("title", "Untitled Classic").trim(),
                    author = authorName,
                    subjects = subjects,
                    downloadCount = obj.optInt("download_count", 0),
                    coverImageUrl = coverUrl,
                    plainTextUrl = textUrl
                )
            )
        }
        books
    }

    suspend fun downloadGutenbergBook(book: GutenbergBookItem): ImportedDocumentPayload = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url(book.plainTextUrl)
            .header("User-Agent", USER_AGENT)
            .build()

        val rawText = httpClient.newCall(request).execute().use { resp ->
            if (!resp.isSuccessful) {
                throw IllegalStateException("Could not download book text (HTTP ${resp.code}).")
            }
            resp.body?.string().orEmpty()
        }

        val cleanedBook = stripGutenbergBoilerplate(rawText)
        if (cleanedBook.length < 80) {
            throw IllegalStateException("This edition has unreadable text formatting. Try another book.")
        }

        val chapters = splitGutenbergIntoChapters(book.title, cleanedBook)
        val estimatedMins = TextSegmenter.estimateMinutesForChapters(chapters)
        val category = book.subjects.firstOrNull()?.take(45) ?: "Classic Books"
        val accents = listOf("BLUSH", "SAGE", "SAND", "MIST", "INDIGO")
        val accent = accents[kotlin.math.abs(book.gutenbergId) % accents.size]

        ImportedDocumentPayload(
            title = book.title.take(150),
            author = book.author.take(90),
            sourceType = SourceType.BOOK,
            category = category,
            accentKey = accent,
            coverKey = "midnight_atlas",
            chapters = chapters,
            estimatedMinutes = estimatedMins,
            summary = cleanedBook.take(260).replace("\n", " ").trim(),
            sourceUrl = "https://www.gutenberg.org/ebooks/${book.gutenbergId}",
            coverImageUrl = book.coverImageUrl
        )
    }

    // --- 2. WIKIPEDIA DEEP DIVES (MEDIAWIKI EXTRACTS API) ---

    suspend fun searchWikipediaArticles(query: String): List<WikipediaArticleItem> = withContext(Dispatchers.IO) {
        val searchTerm = query.trim().ifBlank { "Philosophy of science" }
        val url = "https://en.wikipedia.org/w/api.php".toHttpUrl().newBuilder()
            .addQueryParameter("action", "query")
            .addQueryParameter("generator", "search")
            .addQueryParameter("gsrsearch", searchTerm)
            .addQueryParameter("gsrlimit", "12")
            .addQueryParameter("prop", "pageimages|extracts|info")
            .addQueryParameter("inprop", "url")
            .addQueryParameter("exintro", "1")
            .addQueryParameter("explaintext", "1")
            .addQueryParameter("exsentences", "3")
            .addQueryParameter("pithumbsize", "420")
            .addQueryParameter("format", "json")
            .build()

        val request = Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .build()

        val body = httpClient.newCall(request).execute().use { resp ->
            if (!resp.isSuccessful) {
                throw IllegalStateException("Wikipedia search failed (HTTP ${resp.code}).")
            }
            resp.body?.string().orEmpty()
        }

        val root = JSONObject(body)
        val pagesObj = root.optJSONObject("query")?.optJSONObject("pages") ?: return@withContext emptyList()
        val items = mutableListOf<Pair<Int, WikipediaArticleItem>>()

        val keys = pagesObj.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            val page = pagesObj.optJSONObject(key) ?: continue
            val title = page.optString("title", "").trim()
            val snippet = page.optString("extract", "").trim()
            if (title.isBlank() || snippet.length < 30) continue
            val indexOrder = page.optInt("index", 99)
            val thumb = page.optJSONObject("thumbnail")?.optString("source")?.takeIf { it.startsWith("http") }
            val fullUrl = page.optString("fullurl", "https://en.wikipedia.org/wiki/${title.replace(" ", "_")}")

            items.add(
                indexOrder to WikipediaArticleItem(
                    pageId = page.optLong("pageid", 0L),
                    title = title,
                    extractSnippet = snippet,
                    thumbnailUrl = thumb,
                    articleUrl = fullUrl
                )
            )
        }
        items.sortedBy { it.first }.map { it.second }
    }

    suspend fun downloadWikipediaArticle(article: WikipediaArticleItem): ImportedDocumentPayload = withContext(Dispatchers.IO) {
        val url = "https://en.wikipedia.org/w/api.php".toHttpUrl().newBuilder()
            .addQueryParameter("action", "query")
            .addQueryParameter("prop", "extracts|pageimages")
            .addQueryParameter("explaintext", "1")
            .addQueryParameter("pithumbsize", "500")
            .addQueryParameter("titles", article.title)
            .addQueryParameter("format", "json")
            .build()

        val request = Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .build()

        val body = httpClient.newCall(request).execute().use { resp ->
            if (!resp.isSuccessful) {
                throw IllegalStateException("Could not load Wikipedia article (HTTP ${resp.code}).")
            }
            resp.body?.string().orEmpty()
        }

        val pages = JSONObject(body).optJSONObject("query")?.optJSONObject("pages")
            ?: throw IllegalStateException("Article text not found.")
        val firstKey = pages.keys().asSequence().firstOrNull()
            ?: throw IllegalStateException("Article page unavailable.")
        val pageObj = pages.getJSONObject(firstKey)
        val fullExtract = pageObj.optString("extract", "").trim()
        val thumb = pageObj.optJSONObject("thumbnail")?.optString("source")?.takeIf { it.startsWith("http") }
            ?: article.thumbnailUrl

        if (fullExtract.length < 60) {
            throw IllegalStateException("This Wikipedia entry does not have enough text to narrate.")
        }

        val chapters = splitWikipediaIntoChapters(article.title, fullExtract)
        ImportedDocumentPayload(
            title = article.title.take(150),
            author = "Wikipedia Deep Dive",
            sourceType = SourceType.ARTICLE,
            category = "Knowledge",
            accentKey = "INDIGO",
            coverKey = "blue_horizon",
            chapters = chapters,
            estimatedMinutes = TextSegmenter.estimateMinutesForChapters(chapters),
            summary = article.extractSnippet.take(300),
            sourceUrl = article.articleUrl,
            coverImageUrl = thumb
        )
    }

    // --- 3. LIVE CURATED RSS FEEDS (ESSAYS, TECH, SCIENCE) ---

    suspend fun fetchCuratedRssFeeds(categoryFilter: String = "All"): List<RssFeedItem> = coroutineScope {
        val targetFeeds = if (categoryFilter.equals("All", ignoreCase = true)) {
            curatedFeeds
        } else {
            curatedFeeds.filter { it.category.equals(categoryFilter, ignoreCase = true) }
        }

        val results = targetFeeds.map { spec ->
            async(Dispatchers.IO) {
                try {
                    fetchSingleRssFeed(spec)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(CATALOG_TAG, "RSS feed failed for ${spec.publisher}: ${e.message}")
                    emptyList()
                }
            }
        }.awaitAll()

        // Interleave feeds cleanly so users see variety across publishers immediately
        val interleaved = mutableListOf<RssFeedItem>()
        val maxLen = results.maxOfOrNull { it.size } ?: 0
        for (i in 0 until maxLen) {
            for (list in results) {
                if (i < list.size) interleaved.add(list[i])
            }
        }
        interleaved
    }

    suspend fun downloadRssArticle(item: RssFeedItem): ImportedDocumentPayload = withContext(Dispatchers.IO) {
        try {
            val fetched = documentImportService.importFromWebUrl(item.articleUrl)
            fetched.copy(
                title = item.title.take(150),
                author = item.publisher.take(90),
                sourceType = SourceType.ARTICLE,
                category = item.category,
                accentKey = when (item.category) {
                    "Essays" -> "SAND"
                    "Science" -> "SAGE"
                    else -> "MIST"
                },
                coverImageUrl = item.imageUrl
            )
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // If publisher blocks scraping or paywalls, gracefully narrate the full RSS description
            val cleanFallback = item.snippet.trim()
            if (cleanFallback.length < 30) {
                throw IllegalStateException("Could not load the full article from ${item.publisher}.")
            }
            val chapters = listOf(AudioChapter(title = item.title, body = cleanFallback))
            ImportedDocumentPayload(
                title = item.title.take(150),
                author = item.publisher.take(90),
                sourceType = SourceType.ARTICLE,
                category = item.category,
                accentKey = "SAND",
                coverKey = "amber_essays",
                chapters = chapters,
                estimatedMinutes = TextSegmenter.estimateMinutesForChapters(chapters),
                summary = cleanFallback.take(240),
                sourceUrl = item.articleUrl,
                coverImageUrl = item.imageUrl
            )
        }
    }

    private fun fetchSingleRssFeed(spec: RssSourceSpec): List<RssFeedItem> {
        val request = Request.Builder()
            .url(spec.feedUrl)
            .header("User-Agent", USER_AGENT)
            .build()

        val xml = httpClient.newCall(request).execute().use { resp ->
            if (!resp.isSuccessful) return emptyList()
            resp.body?.string().orEmpty()
        }
        if (xml.isBlank()) return emptyList()

        val items = mutableListOf<RssFeedItem>()
        val parser = Xml.newPullParser()
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
        parser.setInput(StringReader(xml))

        var insideItem = false
        var title = ""
        var link = ""
        var description = ""
        var pubDate = ""
        var imageUrl: String? = null

        var eventType = parser.eventType
        while (eventType != XmlPullParser.END_DOCUMENT && items.size < 8) {
            when (eventType) {
                XmlPullParser.START_TAG -> {
                    val tag = parser.name.lowercase()
                    if (tag == "item" || tag == "entry") {
                        insideItem = true
                        title = ""
                        link = ""
                        description = ""
                        pubDate = ""
                        imageUrl = null
                    } else if (insideItem) {
                        when (tag) {
                            "title" -> title = readSafeText(parser)
                            "link" -> {
                                val href = parser.getAttributeValue(null, "href")
                                val text = readSafeText(parser)
                                link = href?.takeIf { it.isNotBlank() } ?: text
                            }
                            "description", "summary", "content:encoded", "content" -> {
                                val candidate = readSafeText(parser)
                                if (candidate.length > description.length) {
                                    description = candidate
                                }
                            }
                            "pubdate", "published", "updated" -> pubDate = readSafeText(parser)
                            "media:content", "media:thumbnail", "enclosure" -> {
                                val urlAttr = parser.getAttributeValue(null, "url")
                                if (imageUrl == null && !urlAttr.isNullOrBlank() && urlAttr.startsWith("http")) {
                                    imageUrl = urlAttr
                                }
                            }
                        }
                    }
                }
                XmlPullParser.END_TAG -> {
                    val tag = parser.name.lowercase()
                    if ((tag == "item" || tag == "entry") && insideItem) {
                        insideItem = false
                        val cleanTitle = cleanHtml(title)
                        val cleanDesc = cleanHtml(description)
                        if (cleanTitle.isNotBlank() && link.startsWith("http")) {
                            items.add(
                                RssFeedItem(
                                    id = "${spec.publisher}_${link.hashCode()}",
                                    publisher = spec.publisher,
                                    category = spec.category,
                                    title = cleanTitle,
                                    snippet = cleanDesc.ifBlank { "Tap to read or generate a Gemini audio brief from ${spec.publisher}." },
                                    articleUrl = link.trim(),
                                    publishedLabel = formatRssDate(pubDate),
                                    imageUrl = imageUrl
                                )
                            )
                        }
                    }
                }
            }
            eventType = parser.next()
        }
        return items
    }

    // --- HELPERS FOR CLEANING & CHAPTERIZATION ---

    private fun pickGutenbergPlainTextUrl(formats: JSONObject): String? {
        val preferred = listOf(
            "text/plain; charset=utf-8",
            "text/plain; charset=us-ascii",
            "text/plain"
        )
        for (key in preferred) {
            val url = formats.optString(key)
            if (url.startsWith("http") && !url.endsWith(".zip")) return url
        }
        val keys = formats.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            if (k.startsWith("text/plain")) {
                val url = formats.optString(k)
                if (url.startsWith("http") && !url.endsWith(".zip")) return url
            }
        }
        return null
    }

    private fun formatAuthorName(raw: String): String {
        val clean = raw.trim()
        if (clean.isEmpty()) return "Classic Author"
        if ("," in clean) {
            val parts = clean.split(",").map { it.trim() }.filter { it.isNotEmpty() }
            if (parts.size >= 2) return "${parts[1]} ${parts[0]}"
        }
        return clean
    }

    private fun stripGutenbergBoilerplate(raw: String): String {
        var text = raw.replace("\r\n", "\n")
        val startMatch = Regex("\\*{3}\\s*START OF (THE|THIS) PROJECT GUTENBERG EBOOK.*?\\*{3}", RegexOption.IGNORE_CASE).find(text)
        if (startMatch != null) {
            text = text.substring(startMatch.range.last + 1)
        }
        val endMatch = Regex("\\*{3}\\s*END OF (THE|THIS) PROJECT GUTENBERG EBOOK.*", RegexOption.IGNORE_CASE).find(text)
        if (endMatch != null) {
            text = text.substring(0, endMatch.range.first)
        }
        // Unwrap hard 70-column line breaks inside paragraphs while preserving double newlines
        val paragraphs = text.split(Regex("\n{2,}"))
            .map { p -> p.replace(Regex("\n+"), " ").replace(Regex("\\s+"), " ").trim() }
            .filter { it.isNotBlank() }
        return paragraphs.joinToString("\n\n").trim()
    }

    private fun splitGutenbergIntoChapters(bookTitle: String, cleanText: String): List<AudioChapter> {
        val chapterRegex = Regex(
            "(?m)^(CHAPTER\\s+[IVXLCDM0-9]+[^\\n]{0,80}|Chapter\\s+[IVXLCDM0-9]+[^\\n]{0,80}|BOOK\\s+[IVXLCDM0-9]+[^\\n]{0,60}|PART\\s+[IVXLCDM0-9]+[^\\n]{0,60})$"
        )
        val matches = chapterRegex.findAll(cleanText).toList()
        val chapters = mutableListOf<AudioChapter>()

        if (matches.size >= 2) {
            for (i in matches.indices) {
                val start = matches[i].range.last + 1
                val end = if (i + 1 < matches.size) matches[i + 1].range.first else cleanText.length
                val heading = matches[i].value.trim().take(120)
                val body = cleanText.substring(start, end).trim()
                if (body.length >= 120) {
                    chapters.add(AudioChapter(title = heading, body = body.take(11500)))
                }
                if (chapters.size >= 36) break
            }
        }
        if (chapters.isNotEmpty()) return chapters

        return TextSegmenter.splitTextIntoChapters(bookTitle, cleanText.take(360_000), maxCharsPerChapter = 8500)
            .take(36)
    }

    private fun splitWikipediaIntoChapters(articleTitle: String, fullExtract: String): List<AudioChapter> {
        val ignoredSections = setOf(
            "see also", "references", "external links", "further reading", "notes", "bibliography", "citations"
        )
        val sectionRegex = Regex("(?m)^==\\s*([^=\\n]+?)\\s*==$")
        val matches = sectionRegex.findAll(fullExtract).toList()
        val chapters = mutableListOf<AudioChapter>()

        val introEnd = matches.firstOrNull()?.range?.first ?: fullExtract.length
        val introText = fullExtract.substring(0, introEnd).replace(Regex("={3,}[^\\n]+={3,}"), "").trim()
        if (introText.length >= 40) {
            chapters.add(AudioChapter(title = "Overview · $articleTitle", body = introText.take(11000)))
        }

        for (i in matches.indices) {
            val heading = matches[i].groupValues[1].trim()
            if (heading.lowercase() in ignoredSections) continue
            val start = matches[i].range.last + 1
            val end = if (i + 1 < matches.size) matches[i + 1].range.first else fullExtract.length
            val sectionBody = fullExtract.substring(start, end)
                .replace(Regex("={3,}\\s*([^=\\n]+?)\\s*={3,}"), "\n$1.\n")
                .trim()
            if (sectionBody.length >= 80) {
                chapters.add(AudioChapter(title = heading.take(120), body = sectionBody.take(11000)))
            }
            if (chapters.size >= 30) break
        }

        return chapters.ifEmpty {
            TextSegmenter.splitTextIntoChapters(articleTitle, fullExtract.take(150_000))
        }
    }

    private fun readSafeText(parser: XmlPullParser): String {
        var result = ""
        if (parser.next() == XmlPullParser.TEXT) {
            result = parser.text.orEmpty()
            parser.nextTag()
        }
        return result.trim()
    }

    private fun cleanHtml(raw: String): String = raw
        .replace(Regex("<[^>]+>"), " ")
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
        .replace(Regex("\\s+"), " ")
        .trim()

    private fun formatRssDate(raw: String): String {
        val clean = raw.trim()
        if (clean.isEmpty()) return "Recent"
        // e.g. "Fri, 11 Dec 2026 14:00:00 +0000" -> "11 Dec"
        val parts = clean.split(" ")
        return if (parts.size >= 4 && parts[0].endsWith(",")) {
            "${parts[1]} ${parts[2]}"
        } else {
            clean.take(10)
        }
    }
}
