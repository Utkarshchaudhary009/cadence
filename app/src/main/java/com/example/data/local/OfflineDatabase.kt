package com.example.data.local

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.example.data.model.AiRecommendation
import com.example.data.model.AudioBookmark
import com.example.data.model.AudioChapter
import com.example.data.model.AudioDocument
import com.example.data.model.CatalogEntry
import com.example.data.model.SourceType
import com.example.data.model.StarterCatalog
import com.example.data.model.UserProfile
import com.example.data.repository.CadenceDataRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

// --- OFFLINE DOWNLOADS ENTITY ---

@Entity(tableName = "offline_audio_items")
data class OfflineAudioEntity(
    @PrimaryKey val itemId: String,
    val userId: String,
    val title: String,
    val author: String,
    val sourceType: String,
    val category: String,
    val accentKey: String,
    val coverKey: String,
    val chaptersJson: String,
    val estimatedMinutes: Int,
    val rating: Double,
    val summary: String?,
    val sourceUrl: String?,
    val coverImageUrl: String? = null,
    val sizeBytes: Long,
    val downloadedAtMillis: Long
)

// --- GUEST MODE LOCAL PERSISTENCE ENTITIES ---

@Entity(tableName = "guest_profiles")
data class GuestProfileEntity(
    @PrimaryKey val userId: String,
    val displayName: String,
    val themeMode: String,
    val defaultSpeed: Double,
    val totalMinutesListened: Long,
    val listeningStreakDays: Long,
    val favoriteTopicsJson: String,
    val updatedAtMillis: Long
)

@Entity(tableName = "guest_library_items")
data class GuestLibraryEntity(
    @PrimaryKey val id: String,
    val userId: String,
    val title: String,
    val author: String,
    val sourceType: String,
    val category: String,
    val accentKey: String,
    val coverKey: String,
    val chaptersJson: String,
    val currentChapterIndex: Int,
    val currentSentenceIndex: Int,
    val progressFraction: Double,
    val estimatedMinutes: Int,
    val rating: Double,
    val summary: String?,
    val sourceUrl: String?,
    val coverImageUrl: String?,
    val createdAtMillis: Long,
    val updatedAtMillis: Long
)

@Entity(tableName = "guest_bookmarks")
data class GuestBookmarkEntity(
    @PrimaryKey val id: String,
    val userId: String,
    val itemId: String,
    val itemTitle: String,
    val chapterIndex: Int,
    val chapterTitle: String,
    val sentenceIndex: Int,
    val excerpt: String,
    val note: String?,
    val createdAtMillis: Long
)

@Entity(tableName = "guest_recommendations")
data class GuestRecommendationEntity(
    @PrimaryKey val id: String,
    val userId: String,
    val title: String,
    val author: String,
    val category: String,
    val reason: String,
    val estimatedMinutes: Int,
    val accentKey: String,
    val coverKey: String,
    val sampleBody: String,
    val catalogMatchId: String?,
    val createdAtMillis: Long
)

// --- DAOs ---

@Dao
interface OfflineAudioDao {
    @Query("SELECT * FROM offline_audio_items WHERE userId = :userId ORDER BY downloadedAtMillis DESC")
    fun observeOfflineItems(userId: String): Flow<List<OfflineAudioEntity>>

    @Query("SELECT itemId FROM offline_audio_items WHERE userId = :userId")
    fun observeOfflineIds(userId: String): Flow<List<String>>

    @Query("SELECT * FROM offline_audio_items WHERE userId = :userId AND itemId = :itemId LIMIT 1")
    suspend fun getOfflineItem(userId: String, itemId: String): OfflineAudioEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertOfflineItem(entity: OfflineAudioEntity)

    @Query("DELETE FROM offline_audio_items WHERE userId = :userId AND itemId = :itemId")
    suspend fun deleteOfflineItem(userId: String, itemId: String)

    @Query("DELETE FROM offline_audio_items WHERE userId = :userId")
    suspend fun clearForUser(userId: String)
}

@Dao
interface GuestModeDao {
    // Profile
    @Query("SELECT * FROM guest_profiles WHERE userId = :userId LIMIT 1")
    fun observeProfile(userId: String): Flow<GuestProfileEntity?>

    @Query("SELECT * FROM guest_profiles WHERE userId = :userId LIMIT 1")
    suspend fun getProfileOnce(userId: String): GuestProfileEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertProfile(profile: GuestProfileEntity)

    @Query("UPDATE guest_profiles SET themeMode = :themeMode, updatedAtMillis = :now WHERE userId = :userId")
    suspend fun updateThemeMode(userId: String, themeMode: String, now: Long)

    @Query("UPDATE guest_profiles SET defaultSpeed = :speed, updatedAtMillis = :now WHERE userId = :userId")
    suspend fun updateDefaultSpeed(userId: String, speed: Double, now: Long)

    @Query("UPDATE guest_profiles SET totalMinutesListened = totalMinutesListened + :minutes, updatedAtMillis = :now WHERE userId = :userId")
    suspend fun incrementListeningMinutes(userId: String, minutes: Long, now: Long)

    // Library
    @Query("SELECT * FROM guest_library_items WHERE userId = :userId ORDER BY updatedAtMillis DESC")
    fun observeLibrary(userId: String): Flow<List<GuestLibraryEntity>>

    @Query("SELECT COUNT(*) FROM guest_library_items WHERE userId = :userId")
    suspend fun countLibrary(userId: String): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertLibraryItem(item: GuestLibraryEntity)

    @Query(
        "UPDATE guest_library_items SET currentChapterIndex = :chapterIndex, " +
            "currentSentenceIndex = :sentenceIndex, progressFraction = :progressFraction, " +
            "updatedAtMillis = :now WHERE userId = :userId AND id = :itemId"
    )
    suspend fun updatePlaybackProgress(
        userId: String,
        itemId: String,
        chapterIndex: Int,
        sentenceIndex: Int,
        progressFraction: Double,
        now: Long
    )

    @Query("DELETE FROM guest_library_items WHERE userId = :userId AND id = :itemId")
    suspend fun deleteLibraryItem(userId: String, itemId: String)

    // Bookmarks
    @Query("SELECT * FROM guest_bookmarks WHERE userId = :userId ORDER BY createdAtMillis DESC")
    fun observeBookmarks(userId: String): Flow<List<GuestBookmarkEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertBookmark(bookmark: GuestBookmarkEntity)

    @Query("DELETE FROM guest_bookmarks WHERE userId = :userId AND id = :bookmarkId")
    suspend fun deleteBookmark(userId: String, bookmarkId: String)

    // AI Recommendations
    @Query("SELECT * FROM guest_recommendations WHERE userId = :userId ORDER BY createdAtMillis DESC")
    fun observeRecommendations(userId: String): Flow<List<GuestRecommendationEntity>>

    @Query("DELETE FROM guest_recommendations WHERE userId = :userId")
    suspend fun clearRecommendations(userId: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertRecommendations(items: List<GuestRecommendationEntity>)
}

// --- DATABASE ---

@Database(
    entities = [
        OfflineAudioEntity::class,
        GuestProfileEntity::class,
        GuestLibraryEntity::class,
        GuestBookmarkEntity::class,
        GuestRecommendationEntity::class
    ],
    version = 3,
    exportSchema = false
)
abstract class CadenceOfflineDatabase : RoomDatabase() {
    abstract fun offlineAudioDao(): OfflineAudioDao
    abstract fun guestModeDao(): GuestModeDao

    companion object {
        const val DATABASE_NAME = "cadence_offline_cache.db"

        /**
         * v1 -> v2: Non-destructively adds coverImageUrl to offline_audio_items.
         */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                var hasCoverImageUrl = false
                db.query("PRAGMA table_info(`offline_audio_items`)").use { cursor ->
                    val nameIdx = cursor.getColumnIndex("name")
                    while (cursor.moveToNext()) {
                        if (nameIdx >= 0 && cursor.getString(nameIdx) == "coverImageUrl") {
                            hasCoverImageUrl = true
                            break
                        }
                    }
                }
                if (!hasCoverImageUrl) {
                    db.execSQL("ALTER TABLE `offline_audio_items` ADD COLUMN `coverImageUrl` TEXT")
                }
            }
        }

        /**
         * v2 -> v3: Non-destructively adds guest mode tables while keeping all existing offline items intact.
         */
        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `guest_profiles` (
                        `userId` TEXT NOT NULL,
                        `displayName` TEXT NOT NULL,
                        `themeMode` TEXT NOT NULL,
                        `defaultSpeed` REAL NOT NULL,
                        `totalMinutesListened` INTEGER NOT NULL,
                        `listeningStreakDays` INTEGER NOT NULL,
                        `favoriteTopicsJson` TEXT NOT NULL,
                        `updatedAtMillis` INTEGER NOT NULL,
                        PRIMARY KEY(`userId`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `guest_library_items` (
                        `id` TEXT NOT NULL,
                        `userId` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `author` TEXT NOT NULL,
                        `sourceType` TEXT NOT NULL,
                        `category` TEXT NOT NULL,
                        `accentKey` TEXT NOT NULL,
                        `coverKey` TEXT NOT NULL,
                        `chaptersJson` TEXT NOT NULL,
                        `currentChapterIndex` INTEGER NOT NULL,
                        `currentSentenceIndex` INTEGER NOT NULL,
                        `progressFraction` REAL NOT NULL,
                        `estimatedMinutes` INTEGER NOT NULL,
                        `rating` REAL NOT NULL,
                        `summary` TEXT,
                        `sourceUrl` TEXT,
                        `coverImageUrl` TEXT,
                        `createdAtMillis` INTEGER NOT NULL,
                        `updatedAtMillis` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `guest_bookmarks` (
                        `id` TEXT NOT NULL,
                        `userId` TEXT NOT NULL,
                        `itemId` TEXT NOT NULL,
                        `itemTitle` TEXT NOT NULL,
                        `chapterIndex` INTEGER NOT NULL,
                        `chapterTitle` TEXT NOT NULL,
                        `sentenceIndex` INTEGER NOT NULL,
                        `excerpt` TEXT NOT NULL,
                        `note` TEXT,
                        `createdAtMillis` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `guest_recommendations` (
                        `id` TEXT NOT NULL,
                        `userId` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `author` TEXT NOT NULL,
                        `category` TEXT NOT NULL,
                        `reason` TEXT NOT NULL,
                        `estimatedMinutes` INTEGER NOT NULL,
                        `accentKey` TEXT NOT NULL,
                        `coverKey` TEXT NOT NULL,
                        `sampleBody` TEXT NOT NULL,
                        `catalogMatchId` TEXT,
                        `createdAtMillis` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
            }
        }

        val ALL_MIGRATIONS: Array<Migration> = arrayOf(MIGRATION_1_2, MIGRATION_2_3)

        @Volatile
        private var INSTANCE: CadenceOfflineDatabase? = null

        fun getInstance(context: Context): CadenceOfflineDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    CadenceOfflineDatabase::class.java,
                    DATABASE_NAME
                )
                    .addMigrations(*ALL_MIGRATIONS)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}

// --- SHARED JSON CHAPTER HELPERS ---

private fun encodeChapters(chapters: List<AudioChapter>): String {
    val arr = JSONArray()
    chapters.forEach { chapter ->
        arr.put(
            JSONObject().apply {
                put("title", chapter.title)
                put("body", chapter.body)
            }
        )
    }
    return arr.toString()
}

private fun decodeChapters(json: String): List<AudioChapter> {
    val chapters = mutableListOf<AudioChapter>()
    try {
        val arr = JSONArray(json)
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            chapters.add(
                AudioChapter(
                    title = obj.optString("title", "Chapter ${i + 1}"),
                    body = obj.optString("body", "")
                )
            )
        }
    } catch (_: Exception) {
        // Leave empty if corrupt
    }
    return chapters
}

private fun encodeStringList(items: List<String>): String {
    val arr = JSONArray()
    items.forEach { arr.put(it) }
    return arr.toString()
}

private fun decodeStringList(json: String): List<String> {
    val result = mutableListOf<String>()
    try {
        val arr = JSONArray(json)
        for (i in 0 until arr.length()) {
            val v = arr.optString(i)
            if (v.isNotBlank()) result.add(v)
        }
    } catch (_: Exception) {
        // Ignore malformed
    }
    return result
}

// --- OFFLINE DOWNLOADS REPOSITORY ---

data class OfflineDownloadInfo(
    val document: AudioDocument,
    val sizeBytes: Long,
    val downloadedAtMillis: Long
)

class OfflineDownloadRepository(private val dao: OfflineAudioDao) {

    fun observeDownloads(userId: String): Flow<List<OfflineDownloadInfo>> =
        dao.observeOfflineItems(userId).map { list ->
            list.map { entity ->
                OfflineDownloadInfo(
                    document = entity.toAudioDocument(),
                    sizeBytes = entity.sizeBytes,
                    downloadedAtMillis = entity.downloadedAtMillis
                )
            }
        }

    fun observeDownloadedIds(userId: String): Flow<Set<String>> =
        dao.observeOfflineIds(userId).map { it.toSet() }

    suspend fun saveForOffline(userId: String, document: AudioDocument) {
        val json = encodeChapters(document.chapters)
        val byteSize = json.toByteArray(Charsets.UTF_8).size.toLong() +
            document.title.length + document.author.length + 512L

        dao.upsertOfflineItem(
            OfflineAudioEntity(
                itemId = document.id,
                userId = userId,
                title = document.title,
                author = document.author,
                sourceType = document.sourceType,
                category = document.category,
                accentKey = document.accentKey,
                coverKey = document.coverKey,
                chaptersJson = json,
                estimatedMinutes = document.estimatedMinutes,
                rating = document.rating,
                summary = document.summary,
                sourceUrl = document.sourceUrl,
                coverImageUrl = document.coverImageUrl,
                sizeBytes = byteSize,
                downloadedAtMillis = System.currentTimeMillis()
            )
        )
    }

    suspend fun removeOfflineDownload(userId: String, itemId: String) {
        dao.deleteOfflineItem(userId, itemId)
    }

    private fun OfflineAudioEntity.toAudioDocument(): AudioDocument = AudioDocument(
        id = itemId,
        userId = userId,
        title = title,
        author = author,
        sourceType = sourceType,
        category = category,
        accentKey = accentKey,
        coverKey = coverKey,
        chapters = decodeChapters(chaptersJson),
        estimatedMinutes = estimatedMinutes,
        rating = rating,
        summary = summary,
        sourceUrl = sourceUrl,
        coverImageUrl = coverImageUrl
    )
}

// --- FULL-FEATURED LOCAL GUEST REPOSITORY (NO LOGIN REQUIRED) ---

class LocalGuestRepository(
    private val dao: GuestModeDao,
    private val guestUserId: String = GUEST_USER_ID
) : CadenceDataRepository {

    companion object {
        const val GUEST_USER_ID = "local_guest"
    }

    override fun observeUserProfile(userId: String): Flow<UserProfile?> =
        dao.observeProfile(userId).map { entity ->
            entity?.let {
                UserProfile(
                    userId = it.userId,
                    displayName = it.displayName,
                    themeMode = it.themeMode,
                    defaultSpeed = it.defaultSpeed,
                    totalMinutesListened = it.totalMinutesListened,
                    listeningStreakDays = it.listeningStreakDays,
                    favoriteTopics = decodeStringList(it.favoriteTopicsJson)
                )
            }
        }

    override suspend fun ensureUserProfileAndStarterLibrary(displayName: String): Result<Unit> = runCatching {
        val now = System.currentTimeMillis()
        if (dao.getProfileOnce(guestUserId) == null) {
            dao.upsertProfile(
                GuestProfileEntity(
                    userId = guestUserId,
                    displayName = displayName.trim().ifBlank { "Guest Listener" },
                    themeMode = "SYSTEM",
                    defaultSpeed = 1.0,
                    totalMinutesListened = 0L,
                    listeningStreakDays = 1L,
                    favoriteTopicsJson = encodeStringList(listOf("Literary Fiction", "Mindfulness", "Design & Culture")),
                    updatedAtMillis = now
                )
            )
        }
        if (dao.countLibrary(guestUserId) == 0) {
            val defaults = StarterCatalog.entries.filter { it.isDefaultLibraryItem }
            defaults.forEachIndexed { idx, entry ->
                addCatalogEntryToLibrary(entry).getOrThrow()
                // Offset timestamps slightly so starter shelf maintains deterministic editorial order
                dao.updatePlaybackProgress(guestUserId, entry.catalogId, 0, 0, 0.0, now - idx * 1000L)
            }
        }
    }

    override suspend fun updateThemeMode(themeMode: String): Result<Unit> = runCatching {
        val safeTheme = themeMode.uppercase().takeIf { it in listOf("SYSTEM", "LIGHT", "DARK") } ?: "SYSTEM"
        dao.updateThemeMode(guestUserId, safeTheme, System.currentTimeMillis())
    }

    override suspend fun updateDefaultSpeed(speed: Double): Result<Unit> = runCatching {
        dao.updateDefaultSpeed(guestUserId, speed.coerceIn(0.5, 2.5), System.currentTimeMillis())
    }

    override suspend fun incrementListeningMinutes(minutesToAdd: Long): Result<Unit> = runCatching {
        dao.incrementListeningMinutes(guestUserId, minutesToAdd.coerceIn(1L, 240L), System.currentTimeMillis())
    }

    override fun observeLibrary(userId: String): Flow<List<AudioDocument>> =
        dao.observeLibrary(userId).map { list ->
            list.map { entity ->
                AudioDocument(
                    id = entity.id,
                    userId = entity.userId,
                    title = entity.title,
                    author = entity.author,
                    sourceType = entity.sourceType,
                    category = entity.category,
                    accentKey = entity.accentKey,
                    coverKey = entity.coverKey,
                    chapters = decodeChapters(entity.chaptersJson),
                    currentChapterIndex = entity.currentChapterIndex,
                    currentSentenceIndex = entity.currentSentenceIndex,
                    progressFraction = entity.progressFraction,
                    estimatedMinutes = entity.estimatedMinutes,
                    rating = entity.rating,
                    summary = entity.summary,
                    sourceUrl = entity.sourceUrl,
                    coverImageUrl = entity.coverImageUrl
                )
            }
        }

    override suspend fun addCatalogEntryToLibrary(entry: CatalogEntry): Result<String> =
        addAudioDocument(
            title = entry.title,
            author = entry.author,
            sourceType = entry.sourceType,
            category = entry.category,
            accentKey = entry.accentKey,
            coverKey = entry.coverKey,
            chapters = entry.chapters,
            estimatedMinutes = entry.estimatedMinutes,
            rating = entry.rating,
            summary = entry.summary,
            sourceUrl = null,
            coverImageUrl = null,
            explicitId = entry.catalogId
        )

    override suspend fun addAudioDocument(
        title: String,
        author: String,
        sourceType: SourceType,
        category: String,
        accentKey: String,
        coverKey: String,
        chapters: List<AudioChapter>,
        estimatedMinutes: Int,
        rating: Double,
        summary: String?,
        sourceUrl: String?,
        coverImageUrl: String?,
        explicitId: String?
    ): Result<String> = runCatching {
        val safeTitle = title.trim().ifBlank { "Untitled Listen" }.take(160)
        val safeAuthor = author.trim().ifBlank { "Personal Import" }.take(100)
        val safeCategory = category.trim().ifBlank { "Reading" }.take(50)
        val safeAccent = accentKey.uppercase().takeIf {
            it in listOf("BLUSH", "SAGE", "SAND", "MIST", "INDIGO")
        } ?: "SAND"
        val safeCover = coverKey.trim().ifBlank { "amber_essays" }.take(80)
        val safeChapters = chapters
            .filter { it.body.isNotBlank() }
            .take(40)
            .ifEmpty { listOf(AudioChapter(title = "Chapter One", body = safeTitle)) }
            .map { ch ->
                AudioChapter(
                    title = ch.title.trim().ifBlank { "Chapter" }.take(160),
                    body = ch.body.trim().take(12000)
                )
            }

        val docId = explicitId?.takeIf { it.isNotBlank() } ?: UUID.randomUUID().toString()
        val now = System.currentTimeMillis()
        dao.upsertLibraryItem(
            GuestLibraryEntity(
                id = docId,
                userId = guestUserId,
                title = safeTitle,
                author = safeAuthor,
                sourceType = sourceType.name,
                category = safeCategory,
                accentKey = safeAccent,
                coverKey = safeCover,
                chaptersJson = encodeChapters(safeChapters),
                currentChapterIndex = 0,
                currentSentenceIndex = 0,
                progressFraction = 0.0,
                estimatedMinutes = estimatedMinutes.coerceIn(1, 6000),
                rating = rating.coerceIn(0.0, 5.0),
                summary = summary?.trim()?.takeIf { it.isNotEmpty() }?.take(1000),
                sourceUrl = sourceUrl?.trim()?.takeIf { it.isNotEmpty() }?.take(500),
                coverImageUrl = coverImageUrl?.trim()?.takeIf { it.isNotEmpty() }?.take(500),
                createdAtMillis = now,
                updatedAtMillis = now
            )
        )
        docId
    }

    override suspend fun updatePlaybackProgress(
        itemId: String,
        chapterIndex: Int,
        sentenceIndex: Int,
        progressFraction: Double
    ): Result<Unit> = runCatching {
        dao.updatePlaybackProgress(
            userId = guestUserId,
            itemId = itemId,
            chapterIndex = chapterIndex.coerceAtLeast(0),
            sentenceIndex = sentenceIndex.coerceIn(0, 50000),
            progressFraction = progressFraction.coerceIn(0.0, 1.0),
            now = System.currentTimeMillis()
        )
    }

    override suspend fun deleteLibraryItem(itemId: String): Result<Unit> = runCatching {
        dao.deleteLibraryItem(guestUserId, itemId)
    }

    override fun observeBookmarks(userId: String): Flow<List<AudioBookmark>> =
        dao.observeBookmarks(userId).map { list ->
            list.map { entity ->
                AudioBookmark(
                    id = entity.id,
                    userId = entity.userId,
                    itemId = entity.itemId,
                    itemTitle = entity.itemTitle,
                    chapterIndex = entity.chapterIndex,
                    chapterTitle = entity.chapterTitle,
                    sentenceIndex = entity.sentenceIndex,
                    excerpt = entity.excerpt,
                    note = entity.note
                )
            }
        }

    override suspend fun addBookmark(
        itemId: String,
        itemTitle: String,
        chapterIndex: Int,
        chapterTitle: String,
        sentenceIndex: Int,
        excerpt: String,
        note: String?
    ): Result<String> = runCatching {
        val id = UUID.randomUUID().toString()
        dao.insertBookmark(
            GuestBookmarkEntity(
                id = id,
                userId = guestUserId,
                itemId = itemId.trim().take(128),
                itemTitle = itemTitle.trim().ifBlank { "Untitled" }.take(160),
                chapterIndex = chapterIndex.coerceIn(0, 50),
                chapterTitle = chapterTitle.trim().ifBlank { "Chapter ${chapterIndex + 1}" }.take(160),
                sentenceIndex = sentenceIndex.coerceIn(0, 50000),
                excerpt = excerpt.trim().ifBlank { "Saved passage" }.take(600),
                note = note?.trim()?.takeIf { it.isNotEmpty() }?.take(400),
                createdAtMillis = System.currentTimeMillis()
            )
        )
        id
    }

    override suspend fun deleteBookmark(bookmarkId: String): Result<Unit> = runCatching {
        dao.deleteBookmark(guestUserId, bookmarkId)
    }

    override fun observeRecommendations(userId: String): Flow<List<AiRecommendation>> =
        dao.observeRecommendations(userId).map { list ->
            list.map { entity ->
                AiRecommendation(
                    id = entity.id,
                    userId = entity.userId,
                    title = entity.title,
                    author = entity.author,
                    category = entity.category,
                    reason = entity.reason,
                    estimatedMinutes = entity.estimatedMinutes,
                    accentKey = entity.accentKey,
                    coverKey = entity.coverKey,
                    sampleBody = entity.sampleBody,
                    catalogMatchId = entity.catalogMatchId
                )
            }
        }

    override suspend fun replaceRecommendations(items: List<AiRecommendation>): Result<Unit> = runCatching {
        dao.clearRecommendations(guestUserId)
        val now = System.currentTimeMillis()
        val entities = items.take(6).mapIndexed { idx, rec ->
            GuestRecommendationEntity(
                id = UUID.randomUUID().toString(),
                userId = guestUserId,
                title = rec.title.trim().ifBlank { "Tailored Essay" }.take(160),
                author = rec.author.trim().ifBlank { "Cadence Editorial" }.take(100),
                category = rec.category.trim().ifBlank { "Essays" }.take(50),
                reason = rec.reason.trim().ifBlank { "Matched to your listening interests." }.take(400),
                estimatedMinutes = rec.estimatedMinutes.coerceIn(1, 300),
                accentKey = rec.accentKey.uppercase().takeIf {
                    it in listOf("BLUSH", "SAGE", "SAND", "MIST", "INDIGO")
                } ?: "SAND",
                coverKey = rec.coverKey.trim().ifBlank { "amber_essays" }.take(80),
                sampleBody = rec.sampleBody.trim(),
                catalogMatchId = rec.catalogMatchId,
                createdAtMillis = now - idx * 100L
            )
        }
        dao.insertRecommendations(entities)
    }
}
