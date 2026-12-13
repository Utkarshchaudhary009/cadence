package com.example.data.repository

import android.content.Context
import com.example.R
import com.example.data.model.AiRecommendation
import com.example.data.model.AudioBookmark
import com.example.data.model.AudioChapter
import com.example.data.model.AudioDocument
import com.example.data.model.CatalogEntry
import com.example.data.model.SourceType
import com.example.data.model.StarterCatalog
import com.example.data.model.UserProfile
import com.example.firebase.OperationType
import com.example.firebase.handleFirestoreError
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await

class CadenceFirestoreRepository(private val db: FirebaseFirestore) : CadenceDataRepository {

    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    private val auth = Firebase.auth

    private fun requireUserId(): String {
        val uid = auth.currentUser?.uid
        if (uid.isNullOrBlank()) {
            throw IllegalStateException("User must be signed in with Google before accessing Firestore.")
        }
        return uid
    }

    // --- USER PROFILE ---

    override fun observeUserProfile(userId: String): Flow<UserProfile?> = flow {
        require(userId.isNotBlank()) { "userId must not be blank" }
        val path = "users/$userId"
        emitAll(
            db.collection("users").document(userId)
                .snapshots()
                .map { snap ->
                    if (snap.exists()) {
                        snap.toObject(UserProfile::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                    } else null
                }
                .catch { error ->
                    val firestoreError = unwrapFirestoreError(error)
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == userId) {
                        handleFirestoreError(exceptionToLog, OperationType.GET, path)
                    }
                    throw error
                }
        )
    }

    override suspend fun ensureUserProfileAndStarterLibrary(displayName: String): Result<Unit> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}"
        return try {
            val uid = requireUserId()
            val userRef = db.collection("users").document(uid)
            docPath = userRef.path
            val snap = userRef.get().await()
            if (!snap.exists()) {
                val safeName = displayName.trim().ifBlank { "Listener" }.take(80)
                val profilePayload = mapOf(
                    "userId" to uid,
                    "displayName" to safeName,
                    "themeMode" to "SYSTEM",
                    "defaultSpeed" to 1.0,
                    "totalMinutesListened" to 0L,
                    "listeningStreakDays" to 1L,
                    "favoriteTopics" to listOf("Literary Fiction", "Mindfulness", "Design & Culture"),
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                userRef.set(profilePayload).await()
            }

            // Seed default curated starter books once if the user's library is empty
            val libraryCol = userRef.collection("library")
            val existingLibrary = libraryCol.limit(1).get().await()
            if (existingLibrary.isEmpty) {
                val defaults = StarterCatalog.entries.filter { it.isDefaultLibraryItem }
                for (entry in defaults) {
                    addCatalogEntryToLibrary(entry).getOrThrow()
                }
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    override suspend fun updateThemeMode(themeMode: String): Result<Unit> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}"
        return try {
            val uid = requireUserId()
            val safeTheme = themeMode.uppercase().takeIf { it in listOf("SYSTEM", "LIGHT", "DARK") } ?: "SYSTEM"
            val userRef = db.collection("users").document(uid)
            docPath = userRef.path
            userRef.update(
                mapOf(
                    "themeMode" to safeTheme,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    override suspend fun updateDefaultSpeed(speed: Double): Result<Unit> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}"
        return try {
            val uid = requireUserId()
            val safeSpeed = speed.coerceIn(0.5, 2.5)
            val userRef = db.collection("users").document(uid)
            docPath = userRef.path
            userRef.update(
                mapOf(
                    "defaultSpeed" to safeSpeed,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    override suspend fun incrementListeningMinutes(minutesToAdd: Long): Result<Unit> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}"
        return try {
            val uid = requireUserId()
            val safeMinutes = minutesToAdd.coerceIn(1L, 240L)
            val userRef = db.collection("users").document(uid)
            docPath = userRef.path
            userRef.update(
                mapOf(
                    "totalMinutesListened" to FieldValue.increment(safeMinutes),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    // --- LIBRARY ---

    override fun observeLibrary(userId: String): Flow<List<AudioDocument>> = flow {
        require(userId.isNotBlank()) { "userId must not be blank" }
        val path = "users/$userId/library"
        emitAll(
            db.collection("users").document(userId).collection("library")
                .orderBy("updatedAt", Query.Direction.DESCENDING)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(AudioDocument::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                }
                .catch { error ->
                    val firestoreError = unwrapFirestoreError(error)
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == userId) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    override suspend fun addCatalogEntryToLibrary(entry: CatalogEntry): Result<String> {
        return addAudioDocument(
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
            explicitId = entry.catalogId
        )
    }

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
    ): Result<String> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/library"
        return try {
            val uid = requireUserId()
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
                    mapOf(
                        "title" to ch.title.trim().ifBlank { "Chapter" }.take(160),
                        "body" to ch.body.trim().take(12000)
                    )
                }

            val col = db.collection("users").document(uid).collection("library")
            val docRef = if (!explicitId.isNullOrBlank() && explicitId.matches(Regex("^[a-zA-Z0-9_\\-]{1,128}$"))) {
                col.document(explicitId)
            } else {
                col.document()
            }
            docPath = docRef.path

            val payload = mapOf<String, Any?>(
                "userId" to uid,
                "title" to safeTitle,
                "author" to safeAuthor,
                "sourceType" to sourceType.name,
                "category" to safeCategory,
                "accentKey" to safeAccent,
                "coverKey" to safeCover,
                "chapters" to safeChapters,
                "currentChapterIndex" to 0,
                "currentSentenceIndex" to 0,
                "progressFraction" to 0.0,
                "estimatedMinutes" to estimatedMinutes.coerceIn(1, 6000),
                "rating" to rating.coerceIn(0.0, 5.0),
                "sourceUrl" to sourceUrl?.trim()?.takeIf { it.isNotEmpty() }?.take(500),
                "coverImageUrl" to coverImageUrl?.trim()?.takeIf { it.isNotEmpty() }?.take(500),
                "summary" to summary?.trim()?.takeIf { it.isNotEmpty() }?.take(1000),
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            ).filterValues { it != null }

            docRef.set(payload).await()
            Result.success(docRef.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    override suspend fun updatePlaybackProgress(
        itemId: String,
        chapterIndex: Int,
        sentenceIndex: Int,
        progressFraction: Double
    ): Result<Unit> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/library/$itemId"
        return try {
            val uid = requireUserId()
            require(itemId.isNotBlank()) { "itemId must not be blank" }
            val docRef = db.collection("users").document(uid).collection("library").document(itemId)
            docPath = docRef.path
            docRef.update(
                mapOf(
                    "currentChapterIndex" to chapterIndex.coerceAtLeast(0),
                    "currentSentenceIndex" to sentenceIndex.coerceIn(0, 50000),
                    "progressFraction" to progressFraction.coerceIn(0.0, 1.0),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    override suspend fun deleteLibraryItem(itemId: String): Result<Unit> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/library/$itemId"
        return try {
            val uid = requireUserId()
            val docRef = db.collection("users").document(uid).collection("library").document(itemId)
            docPath = docRef.path
            docRef.delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docPath)
            Result.failure(e)
        }
    }

    // --- BOOKMARKS ---

    override fun observeBookmarks(userId: String): Flow<List<AudioBookmark>> = flow {
        require(userId.isNotBlank()) { "userId must not be blank" }
        val path = "users/$userId/bookmarks"
        emitAll(
            db.collection("users").document(userId).collection("bookmarks")
                .orderBy("createdAt", Query.Direction.DESCENDING)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(AudioBookmark::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                }
                .catch { error ->
                    val firestoreError = unwrapFirestoreError(error)
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == userId) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    override suspend fun addBookmark(
        itemId: String,
        itemTitle: String,
        chapterIndex: Int,
        chapterTitle: String,
        sentenceIndex: Int,
        excerpt: String,
        note: String?
    ): Result<String> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/bookmarks"
        return try {
            val uid = requireUserId()
            val docRef = db.collection("users").document(uid).collection("bookmarks").document()
            docPath = docRef.path
            val payload = mapOf<String, Any?>(
                "userId" to uid,
                "itemId" to itemId.trim().take(128),
                "itemTitle" to itemTitle.trim().ifBlank { "Untitled" }.take(160),
                "chapterIndex" to chapterIndex.coerceIn(0, 50),
                "chapterTitle" to chapterTitle.trim().ifBlank { "Chapter ${chapterIndex + 1}" }.take(160),
                "sentenceIndex" to sentenceIndex.coerceIn(0, 50000),
                "excerpt" to excerpt.trim().ifBlank { "Saved passage" }.take(600),
                "note" to note?.trim()?.takeIf { it.isNotEmpty() }?.take(400),
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            ).filterValues { it != null }
            docRef.set(payload).await()
            Result.success(docRef.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    override suspend fun deleteBookmark(bookmarkId: String): Result<Unit> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/bookmarks/$bookmarkId"
        return try {
            val uid = requireUserId()
            val docRef = db.collection("users").document(uid).collection("bookmarks").document(bookmarkId)
            docPath = docRef.path
            docRef.delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docPath)
            Result.failure(e)
        }
    }

    // --- AI RECOMMENDATIONS ---

    override fun observeRecommendations(userId: String): Flow<List<AiRecommendation>> = flow {
        require(userId.isNotBlank()) { "userId must not be blank" }
        val path = "users/$userId/recommendations"
        emitAll(
            db.collection("users").document(userId).collection("recommendations")
                .orderBy("createdAt", Query.Direction.DESCENDING)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(AiRecommendation::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                }
                .catch { error ->
                    val firestoreError = unwrapFirestoreError(error)
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == userId) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    override suspend fun replaceRecommendations(items: List<AiRecommendation>): Result<Unit> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/recommendations"
        return try {
            val uid = requireUserId()
            val col = db.collection("users").document(uid).collection("recommendations")
            docPath = col.path
            val oldDocs = col.get().await()
            val batch = db.batch()
            for (doc in oldDocs.documents) {
                batch.delete(doc.reference)
            }
            for (rec in items.take(6)) {
                val ref = col.document()
                val safeAccent = rec.accentKey.uppercase().takeIf {
                    it in listOf("BLUSH", "SAGE", "SAND", "MIST", "INDIGO")
                } ?: "SAND"
                val safeBody = rec.sampleBody.trim().let {
                    if (it.length < 20) "$it. Listen closely as this tailored audio essay unfolds." else it
                }.take(12000)

                val payload = mapOf<String, Any?>(
                    "userId" to uid,
                    "title" to rec.title.trim().ifBlank { "Tailored Essay" }.take(160),
                    "author" to rec.author.trim().ifBlank { "Cadence Editorial" }.take(100),
                    "category" to rec.category.trim().ifBlank { "Essays" }.take(50),
                    "reason" to rec.reason.trim().ifBlank { "Matched to your listening interests." }.take(400),
                    "estimatedMinutes" to rec.estimatedMinutes.coerceIn(1, 300),
                    "accentKey" to safeAccent,
                    "coverKey" to rec.coverKey.trim().ifBlank { "amber_essays" }.take(80),
                    "sampleBody" to safeBody,
                    "catalogMatchId" to rec.catalogMatchId?.trim()?.takeIf { it.isNotEmpty() }?.take(128),
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                ).filterValues { it != null }
                batch.set(ref, payload)
            }
            batch.commit().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docPath)
            Result.failure(e)
        }
    }

    private fun unwrapFirestoreError(error: Throwable): FirebaseFirestoreException? =
        generateSequence(error) { it.cause }
            .filterIsInstance<FirebaseFirestoreException>()
            .firstOrNull()
}
