package com.example

import com.example.audio.TextSegmenter
import com.example.data.model.AudioChapter
import com.example.data.pybook.PyBookWork
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ProgressAndRightsTest {

    private fun chapters(vararg bodies: String) =
        bodies.mapIndexed { index, body -> AudioChapter(title = "Chapter ${index + 1}", body = body) }

    @Test
    fun wholeBookProgress_weightsChaptersByCachedWordCounts() {
        val books = chapters(
            "one two three four",
            "one two three four five six seven eight",
            "one two three four"
        )

        val progress = TextSegmenter.wholeBookProgress(
            chapters = books,
            chapterIndex = 1,
            chapterProgress = 0.5f,
            chapterWordCounts = listOf(4, 8, 4)
        )

        assertEquals(0.5f, progress, 0.0001f)
    }

    @Test
    fun wholeBookProgress_prefersActiveChapterWordCount() {
        val books = chapters(
            "one two three four",
            "one two three four five six seven eight"
        )

        val progress = TextSegmenter.wholeBookProgress(
            chapters = books,
            chapterIndex = 0,
            chapterProgress = 1f,
            currentChapterWords = 4,
            chapterWordCounts = listOf(4, 8)
        )

        assertEquals(4f / 12f, progress, 0.0001f)
    }

    @Test
    fun isFreeAccess_combinesRightsAndLicenseMetadata() {
        val work = PyBookWork(
            id = "1",
            source = "catalog",
            kind = "book",
            title = "Open Book",
            authors = listOf("Author"),
            year = null,
            language = null,
            publisher = null,
            coverUrl = null,
            description = null,
            subjects = emptyList(),
            assets = emptyList(),
            sourceUrl = null,
            rights = "All rights reserved | CC-BY-4.0"
        )

        assertTrue(work.isFreeAccess)
    }

    @Test
    fun isFreeAccess_rejectsRestrictiveMetadata() {
        val work = PyBookWork(
            id = "2",
            source = "catalog",
            kind = "book",
            title = "Restricted Book",
            authors = listOf("Author"),
            year = null,
            language = null,
            publisher = null,
            coverUrl = null,
            description = null,
            subjects = emptyList(),
            assets = emptyList(),
            sourceUrl = null,
            rights = "All rights reserved"
        )

        assertFalse(work.isFreeAccess)
    }
}
