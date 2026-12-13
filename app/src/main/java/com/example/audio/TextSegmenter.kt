package com.example.audio

import com.example.data.model.AudioChapter
import kotlin.math.max
import kotlin.math.roundToInt

object TextSegmenter {

    private val sentenceBoundaryRegex = Regex("(?<=[.!?])\\s+(?=[A-Z0-9\"'“‘(])")

    fun splitIntoSentences(text: String): List<String> {
        val cleaned = text
            .replace("\r\n", "\n")
            .replace(Regex("[ \t]+"), " ")
            .trim()

        if (cleaned.isEmpty()) return emptyList()

        val result = mutableListOf<String>()
        val paragraphs = cleaned.split(Regex("\n+")).map { it.trim() }.filter { it.isNotEmpty() }

        for (paragraph in paragraphs) {
            val rawSentences = paragraph.split(sentenceBoundaryRegex)
            for (raw in rawSentences) {
                val sentence = raw.trim()
                if (sentence.isEmpty()) continue
                if (sentence.length <= 220) {
                    result.add(sentence)
                } else {
                    // Gently split very long sentences at semicolons or commas so lyrics stay scannable
                    val words = sentence.split(" ")
                    val chunk = StringBuilder()
                    for (word in words) {
                        if (chunk.length + word.length + 1 > 165 && chunk.isNotEmpty()) {
                            result.add(chunk.toString().trim())
                            chunk.clear()
                        }
                        if (chunk.isNotEmpty()) chunk.append(' ')
                        chunk.append(word)
                    }
                    if (chunk.isNotEmpty()) result.add(chunk.toString().trim())
                }
            }
        }
        return result
    }

    fun estimateDurationSeconds(sentences: List<String>, speedMultiplier: Float): Int {
        val words = sentences.sumOf { countWords(it) }
        val baseWordsPerSecond = 2.65f // ~160 WPM natural narration
        val effectiveWps = (baseWordsPerSecond * speedMultiplier.coerceIn(0.5f, 2.5f))
        return max(1, (words / effectiveWps).roundToInt())
    }

    fun estimateElapsedSeconds(sentences: List<String>, currentIndex: Int, speedMultiplier: Float): Int {
        if (sentences.isEmpty() || currentIndex <= 0) return 0
        val spoken = sentences.take(currentIndex.coerceAtMost(sentences.size))
        return estimateDurationSeconds(spoken, speedMultiplier)
    }

    fun estimateMinutesForChapters(chapters: List<AudioChapter>): Int {
        val totalWords = chapters.sumOf { countWords(it.body) }
        return max(1, (totalWords / 160.0).roundToInt())
    }

    /**
     * Whole-book progress that weights each chapter by its word count instead of
     * assuming every chapter is the same length. [currentChapterWords] lets callers
     * pass the exact word count of the active chapter's narration script so the
     * estimate stays accurate even before the chapter body has been fully parsed.
     */
    fun wholeBookProgress(
        chapters: List<AudioChapter>,
        chapterIndex: Int,
        chapterProgress: Float,
        currentChapterWords: Int? = null,
        chapterWordCounts: List<Int>? = null
    ): Float {
        if (chapters.isEmpty()) return chapterProgress.coerceIn(0f, 1f)
        val safeIndex = chapterIndex.coerceIn(0, chapters.lastIndex)
        val weights = chapters.mapIndexed { index, chapter ->
            val words = when {
                index == safeIndex && currentChapterWords != null && currentChapterWords > 0 -> currentChapterWords
                chapterWordCounts != null && chapterWordCounts.getOrNull(index)?.let { it > 0 } == true ->
                    chapterWordCounts[index]
                else -> countWords(chapter.body)
            }
            words.coerceAtLeast(1)
        }
        val total = weights.sum().coerceAtLeast(1)
        val completedWords = weights.take(safeIndex).sum()
        val currentWords = weights[safeIndex] * chapterProgress.coerceIn(0f, 1f)
        return ((completedWords + currentWords) / total.toFloat()).coerceIn(0f, 1f)
    }

    fun formatTime(totalSeconds: Int): String {
        val safe = totalSeconds.coerceAtLeast(0)
        val mins = safe / 60
        val secs = safe % 60
        return "%d:%02d".format(mins, secs)
    }

    fun splitTextIntoChapters(rawTitle: String, rawBody: String, maxCharsPerChapter: Int = 3600): List<AudioChapter> {
        val normalized = rawBody.replace("\r\n", "\n").trim()
        if (normalized.isEmpty()) return listOf(AudioChapter(title = rawTitle.ifBlank { "Chapter One" }, body = ""))

        // Check for explicit Markdown/Chapter headings
        val headingPattern = Regex("(?m)^(#{1,3}\\s+.+|Chapter\\s+\\w+.*|Part\\s+\\w+.*)$")
        val matches = headingPattern.findAll(normalized).toList()
        if (matches.size >= 2) {
            val chapters = mutableListOf<AudioChapter>()
            for (i in matches.indices) {
                val start = matches[i].range.last + 1
                val end = if (i + 1 < matches.size) matches[i + 1].range.first else normalized.length
                val heading = matches[i].value.replace(Regex("^#+\\s*"), "").trim().take(120)
                val body = normalized.substring(start, end).trim()
                if (body.isNotEmpty()) {
                    chapters.add(AudioChapter(title = heading, body = body))
                }
            }
            if (chapters.isNotEmpty()) return chapters.take(40)
        }

        if (normalized.length <= maxCharsPerChapter) {
            return listOf(AudioChapter(title = "Chapter One · ${rawTitle.take(60)}", body = normalized))
        }

        val paragraphs = normalized.split(Regex("\n{2,}")).map { it.trim() }.filter { it.isNotEmpty() }
        val chapters = mutableListOf<AudioChapter>()
        val current = StringBuilder()
        var index = 1
        for (p in paragraphs) {
            if (current.length + p.length > maxCharsPerChapter && current.isNotEmpty()) {
                chapters.add(AudioChapter(title = "Part $index", body = current.toString().trim()))
                current.clear()
                index++
            }
            if (current.isNotEmpty()) current.append("\n\n")
            current.append(p)
        }
        if (current.isNotEmpty()) {
            chapters.add(AudioChapter(title = "Part $index", body = current.toString().trim()))
        }
        return chapters.take(40)
    }

    fun countWords(text: String): Int =
        text.trim().split(Regex("\\s+")).count { it.isNotBlank() }
}
