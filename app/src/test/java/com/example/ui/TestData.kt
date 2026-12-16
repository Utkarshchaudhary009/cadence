package com.example.ui

import com.example.data.catalog.RssFeedItem
import com.example.data.catalog.WikipediaArticleItem
import com.example.data.local.OfflineDownloadInfo
import com.example.data.model.AiRecommendation
import com.example.data.model.AudioBookmark
import com.example.data.model.AudioChapter
import com.example.data.model.AudioDocument
import com.example.data.model.SourceType
import com.example.data.model.UserProfile
import com.example.data.pybook.PyBookCategory
import com.example.data.pybook.PyBookVoice
import com.example.data.pybook.PyBookWork
import com.example.data.update.AppUpdateInfo
import com.example.ui.viewmodel.LyricsDisplayMode
import com.example.ui.viewmodel.PlayerUiState
import com.example.ui.viewmodel.SleepTimerOption

/**
 * Deterministic fixtures shared by all Robolectric UI tests.
 */
object TestData {

    val SENTENCES = listOf(
        "Stillness is the pause between the notes.",
        "It is where the music lives.",
        "We travel not to escape life.",
        "We travel so life does not escape us.",
        "Attention is the rarest form of generosity."
    )

    fun document(
        id: String = "doc-1",
        title: String = "The Art of Stillness",
        author: String = "Pico Iyer",
        sourceType: SourceType = SourceType.BOOK,
        progressFraction: Double = 0.35,
        chapters: List<AudioChapter> = listOf(
            AudioChapter("Introduction", SENTENCES.joinToString(" ")),
            AudioChapter("Chapter Two", "We travel not to escape life but so life does not escape us.")
        ),
        estimatedMinutes: Int = 42
    ) = AudioDocument(
        id = id,
        userId = "guest-user",
        title = title,
        author = author,
        sourceType = sourceType.name,
        category = "Essays",
        accentKey = "BLUSH",
        coverKey = "midnight_atlas",
        chapters = chapters,
        progressFraction = progressFraction,
        estimatedMinutes = estimatedMinutes,
        rating = 4.7,
        summary = "A calm meditation on attention."
    )

    fun bookmark(
        id: String = "bm-1",
        itemId: String = "doc-1",
        itemTitle: String = "The Art of Stillness",
        chapterIndex: Int = 0,
        chapterTitle: String = "Introduction",
        sentenceIndex: Int = 0,
        excerpt: String = SENTENCES[0]
    ) = AudioBookmark(
        id = id,
        userId = "guest-user",
        itemId = itemId,
        itemTitle = itemTitle,
        chapterIndex = chapterIndex,
        chapterTitle = chapterTitle,
        sentenceIndex = sentenceIndex,
        excerpt = excerpt
    )

    fun aiRecommendation(
        id: String = "rec-1",
        title: String = "A Short History of Silence",
        author: String = "Cadence Studio",
        category: String = "Philosophy",
        estimatedMinutes: Int = 6
    ) = AiRecommendation(
        id = id,
        userId = "guest-user",
        title = title,
        author = author,
        category = category,
        reason = "Because you saved passages about attention.",
        estimatedMinutes = estimatedMinutes,
        accentKey = "SAGE",
        coverKey = "quiet_craft",
        sampleBody = "Silence has a history."
    )

    fun profile(minutes: Long = 128L) = UserProfile(
        id = "guest-user",
        userId = "guest-user",
        displayName = "Guest Listener",
        themeMode = "SYSTEM",
        defaultSpeed = 1.0,
        totalMinutesListened = minutes
    )

    fun pyBookWork(
        id: String = "pb-1",
        title: String = "Meditations",
        author: String = "Marcus Aurelius",
        source: String = "gutendex"
    ) = PyBookWork(
        id = id,
        source = source,
        kind = "book",
        title = title,
        authors = listOf(author),
        year = 180,
        language = "en",
        publisher = null,
        coverUrl = null,
        description = "Notes to self from a Roman emperor.",
        subjects = listOf("Philosophy", "Stoicism"),
        assets = emptyList(),
        sourceUrl = "https://example.org/meditations"
    )

    fun pyBookCategory(id: String = "fiction", label: String = "Fiction") =
        PyBookCategory(id = id, label = label)

    fun wikipediaArticle(
        pageId: Long = 101L,
        title: String = "Stoicism",
        snippet: String = "Stoicism is a school of Hellenistic philosophy."
    ) = WikipediaArticleItem(
        pageId = pageId,
        title = title,
        extractSnippet = snippet,
        thumbnailUrl = null,
        articleUrl = "https://en.wikipedia.org/wiki/$title"
    )

    fun rssItem(
        id: String = "rss-1",
        publisher: String = "The Marginalian",
        category: String = "Essays",
        title: String = "On the Art of Living",
        snippet: String = "A daily essay about living deliberately.",
        publishedLabel: String = "today"
    ) = RssFeedItem(
        id = id,
        publisher = publisher,
        category = category,
        title = title,
        snippet = snippet,
        articleUrl = "https://example.org/$id",
        publishedLabel = publishedLabel,
        imageUrl = null
    )

    fun voice(
        id: String = "af_heart",
        name: String = "Heart",
        accent: String = "American",
        gender: String = "female"
    ) = PyBookVoice(
        id = id,
        name = name,
        engine = "kokoro",
        language = "en",
        languageName = "English",
        accent = accent,
        gender = gender,
        sampleText = "This is how I sound when reading aloud.",
        available = true,
        previewUrl = "https://example.org/preview.mp3"
    )

    fun offline(
        document: AudioDocument = document(),
        sizeBytes: Long = 2_400_000L
    ) = OfflineDownloadInfo(
        document = document,
        sizeBytes = sizeBytes,
        downloadedAtMillis = 1_700_000_000_000L
    )

    fun updateInfo(
        versionCode: Int = 9,
        versionName: String = "1.4.0",
        releaseNotes: String = "Faster chapter imports and a calmer player."
    ) = AppUpdateInfo(
        versionCode = versionCode,
        versionName = versionName,
        tagName = "v$versionName",
        releaseNotes = releaseNotes,
        releasePageUrl = "https://example.org/release",
        downloadUrl = "https://example.org/cadence-release.apk",
        publishedAt = "2026-01-01"
    )

    fun playerState(
        document: AudioDocument = document(),
        sentences: List<String> = SENTENCES,
        sentenceIndex: Int = 1,
        chapterIndex: Int = 0,
        isPlaying: Boolean = true,
        lyricsMode: LyricsDisplayMode = LyricsDisplayMode.COVER_AND_LYRICS,
        sleepTimerOption: SleepTimerOption = SleepTimerOption.OFF,
        sleepTimerRemainingSeconds: Int? = null,
        playbackSpeed: Float = 1.0f
    ) = PlayerUiState(
        document = document,
        chapterIndex = chapterIndex,
        sentences = sentences,
        sentenceIndex = sentenceIndex,
        isPlaying = isPlaying,
        isBuffering = false,
        playbackSpeed = playbackSpeed,
        voiceId = "af_heart",
        voiceName = "Heart",
        voiceAccent = "American",
        sleepTimerOption = sleepTimerOption,
        sleepTimerRemainingSeconds = sleepTimerRemainingSeconds,
        lyricsMode = lyricsMode
    )
}
