package com.example.data.model

import androidx.annotation.DrawableRes
import androidx.annotation.Keep
import com.example.R
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

enum class SourceType(val displayLabel: String) {
    BOOK("Book"),
    ARTICLE("Article"),
    PDF("PDF"),
    WEB("Web"),
    PASTE("Note"),
    AI_ESSAY("AI Essay");

    companion object {
        fun fromRaw(raw: String?): SourceType =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: ARTICLE
    }
}

@Keep
@IgnoreExtraProperties
data class UserProfile(
    @DocumentId val id: String = "",
    val userId: String = "",
    val displayName: String = "Listener",
    val themeMode: String = "SYSTEM",
    val defaultSpeed: Double = 1.0,
    val totalMinutesListened: Long = 0L,
    val listeningStreakDays: Long = 1L,
    val favoriteTopics: List<String> = emptyList(),
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class AudioChapter(
    val title: String = "",
    val body: String = ""
)

@Keep
@IgnoreExtraProperties
data class AudioDocument(
    @DocumentId val id: String = "",
    val userId: String = "",
    val title: String = "",
    val author: String = "",
    val sourceType: String = SourceType.BOOK.name,
    val category: String = "Essays",
    val accentKey: String = "BLUSH",
    val coverKey: String = "midnight_atlas",
    val chapters: List<AudioChapter> = emptyList(),
    val currentChapterIndex: Int = 0,
    val currentSentenceIndex: Int = 0,
    val progressFraction: Double = 0.0,
    val estimatedMinutes: Int = 5,
    val rating: Double = 4.6,
    val sourceUrl: String? = null,
    val coverImageUrl: String? = null,
    val summary: String? = null,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    val parsedSourceType: SourceType
        get() = SourceType.fromRaw(sourceType)

    val safeChapterIndex: Int
        get() = currentChapterIndex.coerceIn(0, (chapters.size - 1).coerceAtLeast(0))

    val currentChapter: AudioChapter?
        get() = chapters.getOrNull(safeChapterIndex)
}

@Keep
@IgnoreExtraProperties
data class AudioBookmark(
    @DocumentId val id: String = "",
    val userId: String = "",
    val itemId: String = "",
    val itemTitle: String = "",
    val chapterIndex: Int = 0,
    val chapterTitle: String = "",
    val sentenceIndex: Int = 0,
    val excerpt: String = "",
    val note: String? = null,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class AiRecommendation(
    @DocumentId val id: String = "",
    val userId: String = "",
    val title: String = "",
    val author: String = "",
    val category: String = "Essays",
    val reason: String = "",
    val estimatedMinutes: Int = 6,
    val accentKey: String = "SAND",
    val coverKey: String = "amber_essays",
    val sampleBody: String = "",
    val catalogMatchId: String? = null,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

object CoverArtMapper {
    @DrawableRes
    fun drawableForKey(coverKey: String): Int? = when (coverKey.lowercase()) {
        "midnight_atlas" -> R.drawable.img_cover_midnight_atlas_1797043053203
        "quiet_craft" -> R.drawable.img_cover_quiet_craft_1797043054244
        "amber_essays" -> R.drawable.img_cover_amber_essays_1797043056274
        "blue_horizon" -> R.drawable.img_cover_blue_horizon_1797043055678
        else -> null
    }
}
