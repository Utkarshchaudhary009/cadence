package com.example.data.repository

import com.example.data.model.AiRecommendation
import com.example.data.model.AudioBookmark
import com.example.data.model.AudioChapter
import com.example.data.model.AudioDocument
import com.example.data.model.CatalogEntry
import com.example.data.model.SourceType
import com.example.data.model.UserProfile
import kotlinx.coroutines.flow.Flow

interface CadenceDataRepository {
    fun observeUserProfile(userId: String): Flow<UserProfile?>
    suspend fun ensureUserProfileAndStarterLibrary(displayName: String): Result<Unit>
    suspend fun updateThemeMode(themeMode: String): Result<Unit>
    suspend fun updateDefaultSpeed(speed: Double): Result<Unit>
    suspend fun incrementListeningMinutes(minutesToAdd: Long): Result<Unit>

    fun observeLibrary(userId: String): Flow<List<AudioDocument>>
    suspend fun addCatalogEntryToLibrary(entry: CatalogEntry): Result<String>
    suspend fun addAudioDocument(
        title: String,
        author: String,
        sourceType: SourceType,
        category: String,
        accentKey: String,
        coverKey: String,
        chapters: List<AudioChapter>,
        estimatedMinutes: Int,
        rating: Double = 4.7,
        summary: String? = null,
        sourceUrl: String? = null,
        coverImageUrl: String? = null,
        explicitId: String? = null
    ): Result<String>
    suspend fun updatePlaybackProgress(
        itemId: String,
        chapterIndex: Int,
        sentenceIndex: Int,
        progressFraction: Double
    ): Result<Unit>
    suspend fun deleteLibraryItem(itemId: String): Result<Unit>

    fun observeBookmarks(userId: String): Flow<List<AudioBookmark>>
    suspend fun addBookmark(
        itemId: String,
        itemTitle: String,
        chapterIndex: Int,
        chapterTitle: String,
        sentenceIndex: Int,
        excerpt: String,
        note: String? = null
    ): Result<String>
    suspend fun deleteBookmark(bookmarkId: String): Result<Unit>

    fun observeRecommendations(userId: String): Flow<List<AiRecommendation>>
    suspend fun replaceRecommendations(items: List<AiRecommendation>): Result<Unit>
}
