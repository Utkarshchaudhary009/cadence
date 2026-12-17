package com.example.ui.viewmodel

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.audio.CadenceAudioEngine
import com.example.audio.TextSegmenter
import com.example.data.ai.GeminiCadenceService
import com.example.data.catalog.GutenbergBookItem
import com.example.data.catalog.OpenContentCatalogService
import com.example.data.catalog.RssFeedItem
import com.example.data.catalog.WikipediaArticleItem
import com.example.data.importer.DocumentImportService
import com.example.data.importer.ImportedDocumentPayload
import com.example.data.local.CadenceOfflineDatabase
import com.example.data.local.LocalGuestRepository
import com.example.data.local.OfflineDownloadInfo
import com.example.data.local.OfflineDownloadRepository
import com.example.data.model.AiRecommendation
import com.example.data.model.AudioBookmark
import com.example.data.model.AudioChapter
import com.example.data.model.AudioDocument
import com.example.data.model.CatalogEntry
import com.example.data.model.SourceType
import com.example.data.model.UserProfile
import com.example.data.pybook.PyBookApiClient
import com.example.data.pybook.PyBookCategory
import com.example.data.pybook.PyBookVoice
import com.example.data.pybook.PyBookWork
import com.example.data.repository.CadenceDataRepository
import com.example.data.repository.CadenceFirestoreRepository
import com.example.CadenceApplication
import com.example.data.update.AppUpdateInfo
import com.example.data.update.AppUpdateInstallState
import com.example.data.update.AppUpdateManager
import com.example.data.update.UpdateCheckState
import com.example.ui.theme.ThemeModePreference
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

private const val VM_TAG = "CadenceViewModel"

enum class SleepTimerOption(val label: String, val minutes: Int?) {
    OFF("Off", null),
    FIVE_MIN("5 min", 5),
    FIFTEEN_MIN("15 min", 15),
    THIRTY_MIN("30 min", 30),
    FORTY_FIVE_MIN("45 min", 45),
    SIXTY_MIN("60 min", 60),
    END_OF_CHAPTER("End of chapter", null)
}

enum class LyricsDisplayMode {
    COVER_AND_LYRICS,
    FULL_SCREEN_LYRICS
}

sealed interface DataUiState<out T> {
    data object Loading : DataUiState<Nothing>
    data class Success<T>(val data: T) : DataUiState<T>
    data class Error(val message: String) : DataUiState<Nothing>
}

sealed interface ActionUiState {
    data object Idle : ActionUiState
    data class Loading(val label: String) : ActionUiState
    data class Error(val message: String) : ActionUiState
}

sealed interface PendingSharePayload {
    data class SharedUrl(val url: String, val subject: String? = null) : PendingSharePayload
    data class SharedText(val text: String, val subject: String? = null) : PendingSharePayload
    data class SharedFileUri(val uri: Uri) : PendingSharePayload
}

data class PlayerUiState(
    val document: AudioDocument? = null,
    val chapterIndex: Int = 0,
    val sentences: List<String> = emptyList(),
    val sentenceIndex: Int = 0,
    val activeWordRange: IntRange? = null,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val isUsingOfflineVoice: Boolean = false,
    val playbackSpeed: Float = 1.0f,
    val voiceId: String = "af_heart",
    val voiceName: String = "Heart",
    val voiceAccent: String = "American",
    val sleepTimerOption: SleepTimerOption = SleepTimerOption.OFF,
    val sleepTimerRemainingSeconds: Int? = null,
    val lyricsMode: LyricsDisplayMode = LyricsDisplayMode.COVER_AND_LYRICS,
    val playerError: String? = null,
    /** Word counts for each chapter, cached when the document opens. */
    val chapterWordCounts: List<Int> = emptyList(),
    /** Total words in the active chapter's narration script, cached when sentences change. */
    val activeChapterWordCount: Int = 0
) {
    val currentChapterTitle: String
        get() = document?.chapters?.getOrNull(chapterIndex)?.title ?: "Chapter ${chapterIndex + 1}"

    val totalChapters: Int
        get() = document?.chapters?.size ?: 0

    val elapsedSeconds: Int
        get() = TextSegmenter.estimateElapsedSeconds(sentences, sentenceIndex + 1, playbackSpeed)

    val totalSeconds: Int
        get() = TextSegmenter.estimateDurationSeconds(sentences, playbackSpeed)

    /** Fraction of the current chapter that has been spoken, reaching 1 at the final sentence. */
    val chapterProgress: Float
        get() = if (sentences.isEmpty()) 0f
        else ((sentenceIndex + 1).toFloat() / sentences.size.toFloat()).coerceIn(0f, 1f)

    /** Whole-book progress weighted by chapter length, consistent across player and library. */
    val overallBookProgress: Float
        get() {
            val doc = document ?: return chapterProgress
            return TextSegmenter.wholeBookProgress(
                chapters = doc.chapters,
                chapterIndex = chapterIndex,
                chapterProgress = chapterProgress,
                currentChapterWords = activeChapterWordCount.takeIf { it > 0 }
                    ?: sentences.sumOf { TextSegmenter.countWords(it) }.takeIf { it > 0 },
                chapterWordCounts = chapterWordCounts
            )
        }
}

class CadenceViewModel(
    private val appContext: Context,
    val userId: String,
    val userDisplayName: String,
    val isGuestMode: Boolean = false,
    private val firestoreRepository: CadenceDataRepository = if (isGuestMode) {
        LocalGuestRepository(
            dao = CadenceOfflineDatabase.getInstance(appContext).guestModeDao(),
            guestUserId = userId
        )
    } else {
        CadenceFirestoreRepository(appContext)
    },
    private val offlineRepository: OfflineDownloadRepository = OfflineDownloadRepository(
        CadenceOfflineDatabase.getInstance(appContext).offlineAudioDao()
    ),
    private val geminiService: GeminiCadenceService = GeminiCadenceService(),
    private val importService: DocumentImportService = DocumentImportService(appContext, geminiService),
    private val catalogService: OpenContentCatalogService = OpenContentCatalogService(importService),
    private val pyBookClient: PyBookApiClient = PyBookApiClient(),
    private val appUpdateManager: AppUpdateManager = AppUpdateManager(appContext)
) : ViewModel() {

    private val voicePrefs = appContext.applicationContext.getSharedPreferences("cadence_voice_prefs", Context.MODE_PRIVATE)

    private val audioEngine = CadenceAudioEngine(
        context = appContext,
        pyBookClient = pyBookClient,
        onSentenceCompleted = { completedIdx ->
            viewModelScope.launch { handleSentenceFinished(completedIdx) }
        },
        onEngineError = { err ->
            _playerState.update { it.copy(isPlaying = false, isBuffering = false, playerError = err) }
        }
    )

    private val _playerState = MutableStateFlow(
        PlayerUiState(
            voiceId = voicePrefs.getString("voice_id", "af_heart") ?: "af_heart",
            voiceName = voicePrefs.getString("voice_name", "Heart") ?: "Heart",
            voiceAccent = voicePrefs.getString("voice_accent", "American") ?: "American"
        )
    )
    val playerState: StateFlow<PlayerUiState> = _playerState.asStateFlow()

    val previewingVoiceId: StateFlow<String?> = audioEngine.previewingVoiceId
    val previewLoadingVoiceId: StateFlow<String?> = audioEngine.previewLoadingVoiceId

    private val _voicesState = MutableStateFlow<DataUiState<List<PyBookVoice>>>(DataUiState.Loading)
    val voicesState: StateFlow<DataUiState<List<PyBookVoice>>> = _voicesState.asStateFlow()

    private val _pyBookCategories = MutableStateFlow<List<PyBookCategory>>(emptyList())
    val pyBookCategories: StateFlow<List<PyBookCategory>> = _pyBookCategories.asStateFlow()

    private val _pyBookWorksState = MutableStateFlow<DataUiState<List<PyBookWork>>>(DataUiState.Loading)
    val pyBookWorksState: StateFlow<DataUiState<List<PyBookWork>>> = _pyBookWorksState.asStateFlow()

    private var openChapterJob: Job? = null
    private var pyBookLoadJob: Job? = null
    private var voicesLoadJob: Job? = null
    private var hasLoadedPyBook = false
    private var hasLoadedVoices = false

    private val _importState = MutableStateFlow<ActionUiState>(ActionUiState.Idle)
    val importState: StateFlow<ActionUiState> = _importState.asStateFlow()

    private val _aiRefreshState = MutableStateFlow<ActionUiState>(ActionUiState.Idle)
    val aiRefreshState: StateFlow<ActionUiState> = _aiRefreshState.asStateFlow()

    private val _catalogActionState = MutableStateFlow<ActionUiState>(ActionUiState.Idle)
    val catalogActionState: StateFlow<ActionUiState> = _catalogActionState.asStateFlow()

    private val _aiBriefState = MutableStateFlow<ActionUiState>(ActionUiState.Idle)
    val aiBriefState: StateFlow<ActionUiState> = _aiBriefState.asStateFlow()

    private val _gutenbergBooksState = MutableStateFlow<DataUiState<List<GutenbergBookItem>>>(DataUiState.Loading)
    val gutenbergBooksState: StateFlow<DataUiState<List<GutenbergBookItem>>> = _gutenbergBooksState.asStateFlow()

    private val _wikipediaState = MutableStateFlow<DataUiState<List<WikipediaArticleItem>>>(DataUiState.Loading)
    val wikipediaState: StateFlow<DataUiState<List<WikipediaArticleItem>>> = _wikipediaState.asStateFlow()

    private val _rssFeedsState = MutableStateFlow<DataUiState<List<RssFeedItem>>>(DataUiState.Loading)
    val rssFeedsState: StateFlow<DataUiState<List<RssFeedItem>>> = _rssFeedsState.asStateFlow()

    private var gutenbergLoadJob: Job? = null
    private var wikipediaLoadJob: Job? = null
    private var rssLoadJob: Job? = null
    private var hasLoadedGutenberg = false
    private var hasLoadedWikipedia = false
    private var hasLoadedRss = false

    private val _toastMessage = MutableStateFlow<String?>(null)
    val toastMessage: StateFlow<String?> = _toastMessage.asStateFlow()

    private val _updateState = MutableStateFlow<UpdateCheckState>(
        if (appUpdateManager.isUpdateSourceConfigured) UpdateCheckState.Idle else UpdateCheckState.NotConfigured
    )
    val updateState: StateFlow<UpdateCheckState> = _updateState.asStateFlow()

    private val _updateNotificationsEnabled = MutableStateFlow(appUpdateManager.isNotificationsEnabled())
    val updateNotificationsEnabled: StateFlow<Boolean> = _updateNotificationsEnabled.asStateFlow()

    private val appUpdateInstaller =
        (appContext.applicationContext as CadenceApplication).appUpdateInstaller
    val updateInstallState: StateFlow<AppUpdateInstallState> = appUpdateInstaller.state

    val currentAppVersionLabel: String
        get() = "v${appUpdateManager.currentVersionName} (${appUpdateManager.currentVersionCode})"

    private val _localThemeOverride = MutableStateFlow<ThemeModePreference?>(null)

    private var sleepTimerJob: Job? = null
    private var sessionSecondsListened = 0

    val userProfile: StateFlow<UserProfile?> = firestoreRepository.observeUserProfile(userId)
        .catch { error ->
            val firestoreError = unwrapFirestoreError(error)
            if (firestoreError == null && error is CancellationException) throw error
            emit(null)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), null)

    val themeMode: StateFlow<ThemeModePreference> = combine(userProfile, _localThemeOverride) { profile, override ->
        override ?: ThemeModePreference.fromRaw(profile?.themeMode)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), ThemeModePreference.SYSTEM)

    val libraryState: StateFlow<DataUiState<List<AudioDocument>>> = firestoreRepository.observeLibrary(userId)
        .map<List<AudioDocument>, DataUiState<List<AudioDocument>>> { DataUiState.Success(it) }
        .catch { error ->
            val firestoreError = unwrapFirestoreError(error)
            if (firestoreError == null && error is CancellationException) throw error
            val root = firestoreError ?: error
            emit(DataUiState.Error(root.message ?: "Failed to load your library."))
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), DataUiState.Loading)

    val bookmarks: StateFlow<List<AudioBookmark>> = firestoreRepository.observeBookmarks(userId)
        .catch { error ->
            val firestoreError = unwrapFirestoreError(error)
            if (firestoreError == null && error is CancellationException) throw error
            emit(emptyList())
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val aiRecommendations: StateFlow<List<AiRecommendation>> = firestoreRepository.observeRecommendations(userId)
        .catch { error ->
            val firestoreError = unwrapFirestoreError(error)
            if (firestoreError == null && error is CancellationException) throw error
            emit(emptyList())
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val offlineDownloads: StateFlow<List<OfflineDownloadInfo>> = offlineRepository.observeDownloads(userId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val offlineDownloadedIds: StateFlow<Set<String>> = offlineRepository.observeDownloadedIds(userId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptySet())

    init {
        viewModelScope.launch {
            firestoreRepository.ensureUserProfileAndStarterLibrary(userDisplayName)
        }
        viewModelScope.launch {
            audioEngine.activeWordRange.collect { range ->
                _playerState.update { it.copy(activeWordRange = range) }
            }
        }
        viewModelScope.launch {
            audioEngine.isBuffering.collect { buffering ->
                _playerState.update { it.copy(isBuffering = buffering) }
            }
        }
        viewModelScope.launch {
            audioEngine.isUsingOfflineFallback.collect { fallback ->
                _playerState.update { it.copy(isUsingOfflineVoice = fallback) }
            }
        }
        viewModelScope.launch {
            userProfile.collect { profile ->
                val savedSpeed = profile?.defaultSpeed?.toFloat()
                if (savedSpeed != null && savedSpeed in 0.5f..2.5f && !_playerState.value.isPlaying) {
                    _playerState.update { it.copy(playbackSpeed = savedSpeed) }
                }
            }
        }
        viewModelScope.launch {
            if (appUpdateManager.shouldRunAutomaticCheck()) {
                checkForAppUpdates(manual = false)
            }
        }
    }

    // --- PLAYBACK CONTROLS ---

    private fun chapterCacheKey(doc: AudioDocument, chapterIdx: Int): String =
        "${doc.id.ifBlank { doc.title.hashCode().toString() }}_$chapterIdx"

    fun openDocument(
        document: AudioDocument,
        chapterIndex: Int = document.safeChapterIndex,
        sentenceIndex: Int = document.currentSentenceIndex,
        autoPlay: Boolean = true
    ) {
        val safeChapter = chapterIndex.coerceIn(0, (document.chapters.size - 1).coerceAtLeast(0))
        val chapterObj = document.chapters.getOrNull(safeChapter)
        val chapterTitle = chapterObj?.title ?: "Chapter ${safeChapter + 1}"
        val chapterText = chapterObj?.body.orEmpty()
        val initialSentences = TextSegmenter.splitIntoSentences(chapterText)
        val safeSentence = sentenceIndex.coerceIn(0, (initialSentences.size - 1).coerceAtLeast(0))
        val cKey = chapterCacheKey(document, safeChapter)

        openChapterJob?.cancel()
        audioEngine.pauseOrStop()
        audioEngine.setActiveScript(null)

        _playerState.update {
            it.copy(
                document = document,
                chapterIndex = safeChapter,
                sentences = initialSentences,
                sentenceIndex = safeSentence,
                activeWordRange = null,
                isPlaying = autoPlay && initialSentences.isNotEmpty(),
                isBuffering = autoPlay && initialSentences.isNotEmpty(),
                playerError = null,
                chapterWordCounts = document.chapters.map {
                    TextSegmenter.countWords(it.body).coerceAtLeast(1)
                },
                activeChapterWordCount = initialSentences.sumOf { TextSegmenter.countWords(it) }
            )
        }

        if (initialSentences.isEmpty()) return

        openChapterJob = viewModelScope.launch {
            val script = audioEngine.prepareChapterScript(
                chapterKey = cKey,
                chapterTitle = chapterTitle,
                chapterBody = chapterText
            )
            val resolvedSentences = if (script != null && script.sentences.isNotEmpty()) {
                script.sentences.map { it.text }
            } else {
                initialSentences
            }
            val clampedIdx = safeSentence.coerceIn(0, (resolvedSentences.size - 1).coerceAtLeast(0))
            _playerState.update {
                it.copy(
                    sentences = resolvedSentences,
                    sentenceIndex = clampedIdx,
                    activeChapterWordCount = resolvedSentences.sumOf { TextSegmenter.countWords(it) }
                )
            }
            val current = _playerState.value
            if (current.isPlaying && resolvedSentences.isNotEmpty()) {
                audioEngine.speakSentence(
                    sentenceIndex = clampedIdx,
                    text = resolvedSentences[clampedIdx],
                    speed = current.playbackSpeed,
                    voiceId = current.voiceId,
                    chapterKey = cKey,
                    chapterTitle = chapterTitle,
                    chapterBody = chapterText
                )
            } else {
                _playerState.update { it.copy(isBuffering = false) }
            }
        }
    }

    fun togglePlayPause() {
        val state = _playerState.value
        val doc = state.document ?: return
        if (state.sentences.isEmpty()) return

        if (state.isPlaying) {
            openChapterJob?.cancel()
            audioEngine.pauseOrStop()
            _playerState.update { it.copy(isPlaying = false, isBuffering = false, activeWordRange = null) }
            persistCurrentProgress()
        } else {
            val safeIdx = state.sentenceIndex.coerceIn(0, state.sentences.lastIndex)
            val chapterObj = doc.chapters.getOrNull(state.chapterIndex)
            val cKey = chapterCacheKey(doc, state.chapterIndex)
            _playerState.update { it.copy(isPlaying = true, sentenceIndex = safeIdx, playerError = null) }
            audioEngine.speakSentence(
                sentenceIndex = safeIdx,
                text = state.sentences[safeIdx],
                speed = state.playbackSpeed,
                voiceId = state.voiceId,
                chapterKey = cKey,
                chapterTitle = chapterObj?.title ?: state.currentChapterTitle,
                chapterBody = chapterObj?.body.orEmpty()
            )
            if (doc.chapters.isNotEmpty()) {
                persistCurrentProgress()
            }
        }
    }

    fun seekToSentence(index: Int) {
        val state = _playerState.value
        val doc = state.document
        if (state.sentences.isEmpty()) return
        val clamped = index.coerceIn(0, state.sentences.lastIndex)
        audioEngine.pauseOrStop()
        _playerState.update { it.copy(sentenceIndex = clamped, activeWordRange = null, playerError = null) }
        if (state.isPlaying) {
            val chapterObj = doc?.chapters?.getOrNull(state.chapterIndex)
            audioEngine.speakSentence(
                sentenceIndex = clamped,
                text = state.sentences[clamped],
                speed = state.playbackSpeed,
                voiceId = state.voiceId,
                chapterKey = doc?.let { chapterCacheKey(it, state.chapterIndex) },
                chapterTitle = chapterObj?.title ?: state.currentChapterTitle,
                chapterBody = chapterObj?.body.orEmpty()
            )
        }
        persistCurrentProgress()
    }

    fun seekByFraction(fraction: Float) {
        val state = _playerState.value
        if (state.sentences.isEmpty()) return
        val target = ((state.sentences.size - 1) * fraction.coerceIn(0f, 1f)).toInt()
        seekToSentence(target)
    }

    fun skipChapter(delta: Int) {
        val state = _playerState.value
        val doc = state.document ?: return
        if (doc.chapters.isEmpty()) return
        val targetChapter = (state.chapterIndex + delta).coerceIn(0, doc.chapters.lastIndex)
        if (targetChapter == state.chapterIndex) {
            seekToSentence(0)
            return
        }
        openDocument(doc, chapterIndex = targetChapter, sentenceIndex = 0, autoPlay = state.isPlaying)
        persistCurrentProgress()
    }

    fun jumpToChapter(chapterIndex: Int) {
        val state = _playerState.value
        val doc = state.document ?: return
        openDocument(doc, chapterIndex = chapterIndex, sentenceIndex = 0, autoPlay = true)
        persistCurrentProgress()
    }

    fun setPlaybackSpeed(speed: Float) {
        val clamped = speed.coerceIn(0.75f, 2.0f)
        val state = _playerState.value
        val doc = state.document
        _playerState.update { it.copy(playbackSpeed = clamped) }
        if (state.isPlaying && state.sentences.isNotEmpty()) {
            val idx = state.sentenceIndex.coerceIn(0, state.sentences.lastIndex)
            val chapterObj = doc?.chapters?.getOrNull(state.chapterIndex)
            audioEngine.speakSentence(
                sentenceIndex = idx,
                text = state.sentences[idx],
                speed = clamped,
                voiceId = state.voiceId,
                chapterKey = doc?.let { chapterCacheKey(it, state.chapterIndex) },
                chapterTitle = chapterObj?.title ?: state.currentChapterTitle,
                chapterBody = chapterObj?.body.orEmpty()
            )
        }
        viewModelScope.launch {
            firestoreRepository.updateDefaultSpeed(clamped.toDouble())
        }
    }

    // --- KOKORO NEURAL VOICES & LIVE PREVIEWS ---

    fun ensureVoicesLoaded() {
        if (!hasLoadedVoices) {
            loadVoices()
        }
    }

    fun loadVoices() {
        hasLoadedVoices = true
        voicesLoadJob?.cancel()
        voicesLoadJob = viewModelScope.launch {
            _voicesState.value = DataUiState.Loading
            try {
                val voices = pyBookClient.fetchVoices()
                _voicesState.value = DataUiState.Success(voices)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(VM_TAG, "Failed to load Kokoro voices", e)
                _voicesState.value = DataUiState.Error(
                    e.localizedMessage ?: "Could not load neural voices right now."
                )
            }
        }
    }

    fun previewVoice(voice: PyBookVoice) {
        // Pause main audiobook narration so preview is crisp and clear
        if (_playerState.value.isPlaying) {
            togglePlayPause()
        }
        audioEngine.playVoicePreview(
            voiceId = voice.id,
            speed = _playerState.value.playbackSpeed,
            onError = { err -> showToast(err) }
        )
    }

    fun stopVoicePreview() {
        audioEngine.stopVoicePreview()
    }

    fun selectVoice(voice: PyBookVoice) {
        audioEngine.stopVoicePreview()
        voicePrefs.edit()
            .putString("voice_id", voice.id)
            .putString("voice_name", voice.name)
            .putString("voice_accent", voice.accentBadge)
            .apply()

        val wasPlaying = _playerState.value.isPlaying
        val speed = _playerState.value.playbackSpeed
        _playerState.update {
            it.copy(
                voiceId = voice.id,
                voiceName = voice.name,
                voiceAccent = voice.accentBadge
            )
        }
        if (wasPlaying) {
            audioEngine.switchVoiceLive(voice.id, speed)
        }
        showToast("Narrator set to ${voice.name} (${voice.accentBadge})")
    }

    fun toggleLyricsMode() {
        _playerState.update {
            val next = if (it.lyricsMode == LyricsDisplayMode.COVER_AND_LYRICS) {
                LyricsDisplayMode.FULL_SCREEN_LYRICS
            } else {
                LyricsDisplayMode.COVER_AND_LYRICS
            }
            it.copy(lyricsMode = next)
        }
    }

    fun setSleepTimer(option: SleepTimerOption) {
        sleepTimerJob?.cancel()
        sleepTimerJob = null

        val minutes = option.minutes
        if (option == SleepTimerOption.OFF) {
            _playerState.update { it.copy(sleepTimerOption = SleepTimerOption.OFF, sleepTimerRemainingSeconds = null) }
            showToast("Sleep timer turned off")
            return
        }
        if (option == SleepTimerOption.END_OF_CHAPTER) {
            _playerState.update { it.copy(sleepTimerOption = SleepTimerOption.END_OF_CHAPTER, sleepTimerRemainingSeconds = null) }
            showToast("Will pause at the end of this chapter")
            return
        }
        if (minutes != null) {
            val totalSeconds = minutes * 60
            _playerState.update { it.copy(sleepTimerOption = option, sleepTimerRemainingSeconds = totalSeconds) }
            showToast("Sleep timer set for $minutes min")
            sleepTimerJob = viewModelScope.launch {
                var remaining = totalSeconds
                while (remaining > 0) {
                    delay(1000L)
                    remaining--
                    _playerState.update { it.copy(sleepTimerRemainingSeconds = remaining) }
                }
                if (_playerState.value.isPlaying) {
                    audioEngine.pauseOrStop()
                    _playerState.update {
                        it.copy(
                            isPlaying = false,
                            activeWordRange = null,
                            sleepTimerOption = SleepTimerOption.OFF,
                            sleepTimerRemainingSeconds = null
                        )
                    }
                    persistCurrentProgress()
                    showToast("Sleep timer finished · Playback paused")
                } else {
                    _playerState.update {
                        it.copy(sleepTimerOption = SleepTimerOption.OFF, sleepTimerRemainingSeconds = null)
                    }
                }
            }
        }
    }

    private fun handleSentenceFinished(completedIndex: Int) {
        val state = _playerState.value
        if (!state.isPlaying) return
        val doc = state.document ?: return

        sessionSecondsListened += 6
        if (sessionSecondsListened >= 60) {
            val mins = (sessionSecondsListened / 60).toLong()
            sessionSecondsListened %= 60
            viewModelScope.launch { firestoreRepository.incrementListeningMinutes(mins) }
        }

        val nextSentence = completedIndex + 1
        if (nextSentence < state.sentences.size) {
            val chapterObj = doc.chapters.getOrNull(state.chapterIndex)
            _playerState.update { it.copy(sentenceIndex = nextSentence, activeWordRange = null) }
            audioEngine.speakSentence(
                sentenceIndex = nextSentence,
                text = state.sentences[nextSentence],
                speed = state.playbackSpeed,
                voiceId = state.voiceId,
                chapterKey = chapterCacheKey(doc, state.chapterIndex),
                chapterTitle = chapterObj?.title ?: state.currentChapterTitle,
                chapterBody = chapterObj?.body.orEmpty()
            )
            if (nextSentence % 3 == 0) {
                persistCurrentProgress()
            }
        } else {
            // Reached end of chapter
            if (state.sleepTimerOption == SleepTimerOption.END_OF_CHAPTER) {
                audioEngine.pauseOrStop()
                _playerState.update {
                    it.copy(
                        isPlaying = false,
                        activeWordRange = null,
                        sleepTimerOption = SleepTimerOption.OFF,
                        sleepTimerRemainingSeconds = null
                    )
                }
                persistCurrentProgress()
                showToast("Paused at end of chapter")
                return
            }

            val nextChapter = state.chapterIndex + 1
            if (nextChapter < doc.chapters.size) {
                openDocument(doc, chapterIndex = nextChapter, sentenceIndex = 0, autoPlay = true)
                persistCurrentProgress()
            } else {
                audioEngine.pauseOrStop()
                _playerState.update { it.copy(isPlaying = false, activeWordRange = null) }
                persistCurrentProgress(completed = true)
                showToast("Finished listening to ${doc.title}")
            }
        }
    }

    private fun persistCurrentProgress(completed: Boolean = false) {
        val state = _playerState.value
        val doc = state.document ?: return
        if (doc.id.isBlank()) return

        val overallProgress = if (completed) {
            1.0
        } else {
            TextSegmenter.wholeBookProgress(
                chapters = doc.chapters,
                chapterIndex = state.chapterIndex,
                chapterProgress = state.chapterProgress,
                currentChapterWords = state.activeChapterWordCount.takeIf { it > 0 },
                chapterWordCounts = state.chapterWordCounts
            ).toDouble()
        }

        viewModelScope.launch {
            firestoreRepository.updatePlaybackProgress(
                itemId = doc.id,
                chapterIndex = state.chapterIndex,
                sentenceIndex = state.sentenceIndex,
                progressFraction = overallProgress
            )
        }
    }

    // --- BOOKMARKS ---

    fun toggleCurrentSentenceBookmark() {
        val state = _playerState.value
        val doc = state.document ?: return
        val excerpt = state.sentences.getOrNull(state.sentenceIndex)?.trim().orEmpty()
        if (excerpt.isBlank()) return

        val existing = bookmarks.value.firstOrNull {
            it.itemId == doc.id && it.chapterIndex == state.chapterIndex && it.sentenceIndex == state.sentenceIndex
        }

        viewModelScope.launch {
            if (existing != null) {
                firestoreRepository.deleteBookmark(existing.id)
                    .onSuccess { showToast("Bookmark removed") }
                    .onFailure { showToast("Could not remove bookmark") }
            } else {
                firestoreRepository.addBookmark(
                    itemId = doc.id,
                    itemTitle = doc.title,
                    chapterIndex = state.chapterIndex,
                    chapterTitle = state.currentChapterTitle,
                    sentenceIndex = state.sentenceIndex,
                    excerpt = excerpt
                ).onSuccess {
                    showToast("Passage bookmarked")
                }.onFailure {
                    showToast("Could not save bookmark")
                }
            }
        }
    }

    fun deleteBookmark(bookmarkId: String) {
        viewModelScope.launch {
            firestoreRepository.deleteBookmark(bookmarkId)
                .onSuccess { showToast("Bookmark deleted") }
        }
    }

    // --- OFFLINE DOWNLOADS ---

    fun toggleOfflineDownload(document: AudioDocument) {
        if (document.id.isBlank()) return
        val isDownloaded = offlineDownloadedIds.value.contains(document.id)
        viewModelScope.launch {
            if (isDownloaded) {
                offlineRepository.removeOfflineDownload(userId, document.id)
                showToast("Removed offline copy of ${document.title}")
            } else {
                offlineRepository.saveForOffline(userId, document)
                showToast("Downloaded for offline listening")
            }
        }
    }

    fun deleteLibraryItem(document: AudioDocument) {
        if (document.id.isBlank()) return
        if (_playerState.value.document?.id == document.id) {
            stopPlayback()
            _playerState.update {
                it.copy(
                    document = null,
                    sentences = emptyList(),
                    chapterWordCounts = emptyList(),
                    activeChapterWordCount = 0
                )
            }
        }
        viewModelScope.launch {
            offlineRepository.removeOfflineDownload(userId, document.id)
            firestoreRepository.deleteLibraryItem(document.id)
                .onSuccess { showToast("Removed from library") }
                .onFailure { showToast("Failed to remove item") }
        }
    }

    // --- CONTENT INGESTION (URL, PDF/TXT, PASTE, CATALOG, AI) ---

    fun importWebUrl(url: String, onImported: (AudioDocument) -> Unit) {
        if (url.isBlank()) {
            _importState.value = ActionUiState.Error("Please enter a web article URL.")
            return
        }
        viewModelScope.launch {
            _importState.value = ActionUiState.Loading("Fetching and formatting article…")
            try {
                val payload = importService.importFromWebUrl(url)
                saveImportedPayload(payload, onImported)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(VM_TAG, "Web URL import failed", e)
                _importState.value = ActionUiState.Error(e.localizedMessage ?: "Failed to import web article.")
            }
        }
    }

    fun importDeviceFile(uri: Uri, onImported: (AudioDocument) -> Unit) {
        viewModelScope.launch {
            _importState.value = ActionUiState.Loading("Reading document and preparing chapters…")
            try {
                val payload = importService.importFromDeviceUri(uri)
                saveImportedPayload(payload, onImported)
            } catch (e: TimeoutCancellationException) {
                _importState.value = ActionUiState.Error("Document extraction timed out. Please try a shorter PDF or text file.")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(VM_TAG, "File import failed", e)
                _importState.value = ActionUiState.Error(e.localizedMessage ?: "Could not import this file.")
            }
        }
    }

    fun importPastedText(title: String, author: String, body: String, onImported: (AudioDocument) -> Unit) {
        viewModelScope.launch {
            _importState.value = ActionUiState.Loading("Formatting your text for listening…")
            try {
                val payload = importService.buildFromPastedText(title, author, body)
                saveImportedPayload(payload, onImported)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _importState.value = ActionUiState.Error(e.localizedMessage ?: "Please paste valid text.")
            }
        }
    }

    private suspend fun persistDocumentPayload(payload: ImportedDocumentPayload): Result<AudioDocument> {
        val result = firestoreRepository.addAudioDocument(
            title = payload.title,
            author = payload.author,
            sourceType = payload.sourceType,
            category = payload.category,
            accentKey = payload.accentKey,
            coverKey = payload.coverKey,
            chapters = payload.chapters,
            estimatedMinutes = payload.estimatedMinutes,
            summary = payload.summary,
            sourceUrl = payload.sourceUrl,
            coverImageUrl = payload.coverImageUrl
        )
        return result.map { newId ->
            AudioDocument(
                id = newId,
                userId = userId,
                title = payload.title,
                author = payload.author,
                sourceType = payload.sourceType.name,
                category = payload.category,
                accentKey = payload.accentKey,
                coverKey = payload.coverKey,
                chapters = payload.chapters,
                estimatedMinutes = payload.estimatedMinutes,
                summary = payload.summary,
                sourceUrl = payload.sourceUrl,
                coverImageUrl = payload.coverImageUrl
            )
        }
    }

    private suspend fun saveImportedPayload(
        payload: ImportedDocumentPayload,
        onImported: (AudioDocument) -> Unit
    ) {
        persistDocumentPayload(payload).onSuccess { newDoc ->
            _importState.value = ActionUiState.Idle
            showToast("Added \"${payload.title}\" to your library")
            onImported(newDoc)
        }.onFailure { err ->
            _importState.value = ActionUiState.Error(err.localizedMessage ?: "Failed to save document.")
        }
    }

    fun clearImportError() {
        if (_importState.value is ActionUiState.Error) {
            _importState.value = ActionUiState.Idle
        }
    }

    fun clearCatalogActionError() {
        if (_catalogActionState.value is ActionUiState.Error) {
            _catalogActionState.value = ActionUiState.Idle
        }
    }

    // --- PYBOOK FEDERATED 14-SOURCE CATALOG ---

    fun ensurePyBookLoaded() {
        if (!hasLoadedPyBook) {
            loadPyBookWorks(query = "", categoryId = "all")
        }
    }

    fun loadPyBookWorks(query: String = "", categoryId: String = "all") {
        hasLoadedPyBook = true
        pyBookLoadJob?.cancel()
        pyBookLoadJob = viewModelScope.launch {
            _pyBookWorksState.value = DataUiState.Loading
            try {
                if (_pyBookCategories.value.isEmpty()) {
                    try {
                        _pyBookCategories.value = pyBookClient.fetchCategories()
                    } catch (_: Exception) {
                        // Categories optional; keep going
                    }
                }
                val works = if (query.isNotBlank()) {
                    pyBookClient.searchWorks(
                        query = query,
                        category = categoryId.takeUnless { it.equals("all", ignoreCase = true) }
                    )
                } else {
                    pyBookClient.fetchTopWorks(
                        category = categoryId.takeUnless { it.equals("all", ignoreCase = true) }
                    )
                }
                _pyBookWorksState.value = DataUiState.Success(works)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(VM_TAG, "Failed to load PyBook federated catalog", e)
                _pyBookWorksState.value = DataUiState.Error(
                    e.localizedMessage ?: "Could not reach the book catalog right now."
                )
            }
        }
    }

    fun importPyBookWork(
        work: PyBookWork,
        asAiSummary: Boolean,
        onReady: (AudioDocument) -> Unit
    ) {
        if (_catalogActionState.value is ActionUiState.Loading) return
        viewModelScope.launch {
            _catalogActionState.value = ActionUiState.Loading(
                if (asAiSummary) "Extracting chapters & writing 3-min AI brief…"
                else "Preparing chapters from ${work.sourceLabel}…"
            )
            try {
                val script = pyBookClient.createScriptFromWork(work.id, work.title)
                val rawPayload = pyBookClient.buildImportedPayloadFromWork(work, script)
                val finalPayload = if (asAiSummary) {
                    synthesizeBriefPayload(rawPayload)
                } else {
                    rawPayload
                }
                persistDocumentPayload(finalPayload).onSuccess { doc ->
                    _catalogActionState.value = ActionUiState.Idle
                    showToast(
                        if (asAiSummary) "Created 3-min AI brief for \"${work.title}\""
                        else "Added \"${work.title}\" (${doc.chapters.size} chapters)"
                    )
                    onReady(doc)
                }.onFailure { err ->
                    _catalogActionState.value = ActionUiState.Error(
                        err.localizedMessage ?: "Failed to save book to your library."
                    )
                }
            } catch (e: TimeoutCancellationException) {
                _catalogActionState.value = ActionUiState.Error("Request timed out while preparing this book. Please try again.")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(VM_TAG, "PyBook work import failed for ${work.id}", e)
                _catalogActionState.value = ActionUiState.Error(
                    e.localizedMessage ?: "This edition could not be extracted. Try another title or format."
                )
            }
        }
    }

    // --- LIVE OPEN CATALOGS (PROJECT GUTENBERG, WIKIPEDIA, CURATED RSS) ---

    fun ensureGutenbergLoaded() {
        if (!hasLoadedGutenberg) {
            loadGutenbergBooks(query = "", topic = "Popular")
        }
    }

    fun loadGutenbergBooks(query: String = "", topic: String = "Popular") {
        hasLoadedGutenberg = true
        gutenbergLoadJob?.cancel()
        gutenbergLoadJob = viewModelScope.launch {
            _gutenbergBooksState.value = DataUiState.Loading
            try {
                val books = catalogService.fetchGutenbergBooks(query = query, topic = topic)
                _gutenbergBooksState.value = DataUiState.Success(books)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(VM_TAG, "Failed to load Project Gutenberg catalog", e)
                _gutenbergBooksState.value = DataUiState.Error(
                    e.localizedMessage ?: "Could not reach Project Gutenberg right now."
                )
            }
        }
    }

    fun ensureWikipediaLoaded() {
        if (!hasLoadedWikipedia) {
            searchWikipedia("Stoicism")
        }
    }

    fun searchWikipedia(query: String) {
        hasLoadedWikipedia = true
        wikipediaLoadJob?.cancel()
        wikipediaLoadJob = viewModelScope.launch {
            _wikipediaState.value = DataUiState.Loading
            try {
                val articles = catalogService.searchWikipediaArticles(query)
                _wikipediaState.value = DataUiState.Success(articles)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(VM_TAG, "Failed to search Wikipedia", e)
                _wikipediaState.value = DataUiState.Error(
                    e.localizedMessage ?: "Could not search Wikipedia right now."
                )
            }
        }
    }

    fun ensureRssLoaded() {
        if (!hasLoadedRss) {
            loadRssFeeds("All")
        }
    }

    fun loadRssFeeds(category: String = "All") {
        hasLoadedRss = true
        rssLoadJob?.cancel()
        rssLoadJob = viewModelScope.launch {
            _rssFeedsState.value = DataUiState.Loading
            try {
                val items = catalogService.fetchCuratedRssFeeds(categoryFilter = category)
                if (items.isEmpty()) {
                    _rssFeedsState.value = DataUiState.Error("No live RSS articles returned. Check your connection and try refreshing.")
                } else {
                    _rssFeedsState.value = DataUiState.Success(items)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(VM_TAG, "Failed to fetch live RSS feeds", e)
                _rssFeedsState.value = DataUiState.Error(
                    e.localizedMessage ?: "Could not load daily feeds right now."
                )
            }
        }
    }

    fun importGutenbergBook(
        book: GutenbergBookItem,
        asAiSummary: Boolean,
        onReady: (AudioDocument) -> Unit
    ) {
        if (_catalogActionState.value is ActionUiState.Loading) return
        viewModelScope.launch {
            _catalogActionState.value = ActionUiState.Loading(
                if (asAiSummary) "Downloading book & writing 3-min AI brief…"
                else "Downloading & chapterizing \"${book.title}\"…"
            )
            try {
                val rawPayload = catalogService.downloadGutenbergBook(book)
                val finalPayload = if (asAiSummary) {
                    synthesizeBriefPayload(rawPayload)
                } else {
                    rawPayload
                }
                persistDocumentPayload(finalPayload).onSuccess { doc ->
                    _catalogActionState.value = ActionUiState.Idle
                    showToast(
                        if (asAiSummary) "Created 3-min AI brief for \"${book.title}\""
                        else "Added \"${book.title}\" (${doc.chapters.size} chapters)"
                    )
                    onReady(doc)
                }.onFailure { err ->
                    _catalogActionState.value = ActionUiState.Error(
                        err.localizedMessage ?: "Failed to save book to your library."
                    )
                }
            } catch (e: TimeoutCancellationException) {
                _catalogActionState.value = ActionUiState.Error("Request timed out while preparing this book. Please try again.")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(VM_TAG, "Gutenberg import failed", e)
                _catalogActionState.value = ActionUiState.Error(
                    e.localizedMessage ?: "Could not prepare this book for listening."
                )
            }
        }
    }

    fun importWikipediaArticle(
        article: WikipediaArticleItem,
        asAiSummary: Boolean,
        onReady: (AudioDocument) -> Unit
    ) {
        if (_catalogActionState.value is ActionUiState.Loading) return
        viewModelScope.launch {
            _catalogActionState.value = ActionUiState.Loading(
                if (asAiSummary) "Fetching article & writing 3-min AI brief…"
                else "Preparing sections for \"${article.title}\"…"
            )
            try {
                val rawPayload = catalogService.downloadWikipediaArticle(article)
                val finalPayload = if (asAiSummary) {
                    synthesizeBriefPayload(rawPayload)
                } else {
                    rawPayload
                }
                persistDocumentPayload(finalPayload).onSuccess { doc ->
                    _catalogActionState.value = ActionUiState.Idle
                    showToast(
                        if (asAiSummary) "Created 3-min AI brief for \"${article.title}\""
                        else "Added \"${article.title}\" (${doc.chapters.size} sections)"
                    )
                    onReady(doc)
                }.onFailure { err ->
                    _catalogActionState.value = ActionUiState.Error(
                        err.localizedMessage ?: "Failed to save article."
                    )
                }
            } catch (e: TimeoutCancellationException) {
                _catalogActionState.value = ActionUiState.Error("Summary request timed out. Please try again.")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(VM_TAG, "Wikipedia import failed", e)
                _catalogActionState.value = ActionUiState.Error(
                    e.localizedMessage ?: "Could not prepare this Wikipedia article."
                )
            }
        }
    }

    fun importRssArticle(
        item: RssFeedItem,
        asAiSummary: Boolean,
        onReady: (AudioDocument) -> Unit
    ) {
        if (_catalogActionState.value is ActionUiState.Loading) return
        viewModelScope.launch {
            _catalogActionState.value = ActionUiState.Loading(
                if (asAiSummary) "Fetching essay & writing 3-min AI brief…"
                else "Fetching article from ${item.publisher}…"
            )
            try {
                val rawPayload = catalogService.downloadRssArticle(item)
                val finalPayload = if (asAiSummary) {
                    synthesizeBriefPayload(rawPayload)
                } else {
                    rawPayload
                }
                persistDocumentPayload(finalPayload).onSuccess { doc ->
                    _catalogActionState.value = ActionUiState.Idle
                    showToast(
                        if (asAiSummary) "Created 3-min AI brief from ${item.publisher}"
                        else "Added \"${item.title}\" to your library"
                    )
                    onReady(doc)
                }.onFailure { err ->
                    _catalogActionState.value = ActionUiState.Error(
                        err.localizedMessage ?: "Failed to save article."
                    )
                }
            } catch (e: TimeoutCancellationException) {
                _catalogActionState.value = ActionUiState.Error("Request timed out while fetching article.")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(VM_TAG, "RSS import failed", e)
                _catalogActionState.value = ActionUiState.Error(
                    e.localizedMessage ?: "Could not load this article right now."
                )
            }
        }
    }

    fun generateAiBriefForActiveDocument(onReady: (AudioDocument) -> Unit) {
        val doc = _playerState.value.document ?: return
        if (_aiBriefState.value is ActionUiState.Loading) return
        viewModelScope.launch {
            _aiBriefState.value = ActionUiState.Loading("Synthesizing 3-min AI brief…")
            try {
                val combinedSource = doc.chapters.joinToString("\n\n") { "${it.title}\n${it.body}" }
                val brief = geminiService.generateSpokenSummary(
                    title = doc.title,
                    author = doc.author,
                    sourceText = combinedSource
                )
                val briefPayload = ImportedDocumentPayload(
                    title = brief.title,
                    author = doc.author,
                    sourceType = SourceType.AI_ESSAY,
                    category = doc.category,
                    accentKey = doc.accentKey,
                    coverKey = doc.coverKey,
                    chapters = brief.chapters,
                    estimatedMinutes = brief.estimatedMinutes,
                    summary = brief.keyTakeaway,
                    sourceUrl = doc.sourceUrl,
                    coverImageUrl = doc.coverImageUrl
                )
                persistDocumentPayload(briefPayload).onSuccess { newDoc ->
                    _aiBriefState.value = ActionUiState.Idle
                    showToast("3-min AI brief ready for \"${doc.title}\"")
                    onReady(newDoc)
                }.onFailure { err ->
                    _aiBriefState.value = ActionUiState.Idle
                    showToast(err.localizedMessage ?: "Could not save AI brief")
                }
            } catch (e: TimeoutCancellationException) {
                _aiBriefState.value = ActionUiState.Idle
                showToast("AI brief timed out. Tap again to retry.")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(VM_TAG, "In-player AI brief failed", e)
                _aiBriefState.value = ActionUiState.Idle
                showToast(e.localizedMessage ?: "Could not generate AI brief right now.")
            }
        }
    }

    fun handleSharedPayload(
        payload: PendingSharePayload,
        onReady: (AudioDocument) -> Unit
    ) {
        when (payload) {
            is PendingSharePayload.SharedUrl -> {
                importWebUrl(payload.url, onImported = onReady)
            }
            is PendingSharePayload.SharedText -> {
                val title = payload.subject?.takeIf { it.isNotBlank() } ?: "Shared Reading Note"
                importPastedText(
                    title = title,
                    author = "Shared to Cadence",
                    body = payload.text,
                    onImported = onReady
                )
            }
            is PendingSharePayload.SharedFileUri -> {
                importDeviceFile(payload.uri, onImported = onReady)
            }
        }
    }

    private suspend fun synthesizeBriefPayload(raw: ImportedDocumentPayload): ImportedDocumentPayload {
        val combinedText = raw.chapters.joinToString("\n\n") { "${it.title}\n${it.body}" }
        val brief = geminiService.generateSpokenSummary(
            title = raw.title,
            author = raw.author,
            sourceText = combinedText
        )
        return raw.copy(
            title = brief.title,
            sourceType = SourceType.AI_ESSAY,
            chapters = brief.chapters,
            estimatedMinutes = brief.estimatedMinutes,
            summary = brief.keyTakeaway
        )
    }

    fun addCatalogEntryToLibrary(entry: CatalogEntry, openNow: Boolean = false, onReady: (AudioDocument) -> Unit = {}) {
        viewModelScope.launch {
            val result = firestoreRepository.addCatalogEntryToLibrary(entry)
            result.onSuccess { id ->
                val doc = AudioDocument(
                    id = id,
                    userId = userId,
                    title = entry.title,
                    author = entry.author,
                    sourceType = entry.sourceType.name,
                    category = entry.category,
                    accentKey = entry.accentKey,
                    coverKey = entry.coverKey,
                    chapters = entry.chapters,
                    estimatedMinutes = entry.estimatedMinutes,
                    rating = entry.rating,
                    summary = entry.summary
                )
                showToast("Saved \"${entry.title}\" to Library")
                if (openNow) onReady(doc)
            }.onFailure {
                showToast("Could not add book to library")
            }
        }
    }

    fun saveAndPlayAiRecommendation(rec: AiRecommendation, onReady: (AudioDocument) -> Unit) {
        viewModelScope.launch {
            val chapters = listOf(AudioChapter(title = "Audio Essay · ${rec.title}", body = rec.sampleBody))
            val result = firestoreRepository.addAudioDocument(
                title = rec.title,
                author = rec.author,
                sourceType = SourceType.AI_ESSAY,
                category = rec.category,
                accentKey = rec.accentKey,
                coverKey = rec.coverKey,
                chapters = chapters,
                estimatedMinutes = rec.estimatedMinutes,
                rating = 4.9,
                summary = rec.reason
            )
            result.onSuccess { id ->
                val doc = AudioDocument(
                    id = id,
                    userId = userId,
                    title = rec.title,
                    author = rec.author,
                    sourceType = SourceType.AI_ESSAY.name,
                    category = rec.category,
                    accentKey = rec.accentKey,
                    coverKey = rec.coverKey,
                    chapters = chapters,
                    estimatedMinutes = rec.estimatedMinutes,
                    rating = 4.9,
                    summary = rec.reason
                )
                showToast("Added Gemini Pick to Library")
                onReady(doc)
            }.onFailure {
                showToast("Could not save recommendation")
            }
        }
    }

    // --- GEMINI AI PERSONALIZED RECOMMENDATIONS ---

    fun refreshAiRecommendations() {
        if (_aiRefreshState.value is ActionUiState.Loading) return
        viewModelScope.launch {
            _aiRefreshState.value = ActionUiState.Loading("Curating personal picks with Gemini…")
            try {
                val library = (libraryState.value as? DataUiState.Success)?.data.orEmpty()
                val recentTitles = library.map { it.title }
                val categories = library.map { it.category } + userProfile.value?.favoriteTopics.orEmpty()
                val quotes = bookmarks.value.map { it.excerpt }

                val generated = geminiService.generatePersonalizedRecommendations(
                    userId = userId,
                    recentTitles = recentTitles,
                    categories = categories,
                    bookmarkedExcerpts = quotes
                )

                if (generated.isEmpty()) {
                    _aiRefreshState.value = ActionUiState.Error("Gemini could not generate recommendations right now.")
                    return@launch
                }

                firestoreRepository.replaceRecommendations(generated)
                    .onSuccess {
                        _aiRefreshState.value = ActionUiState.Idle
                        showToast("Fresh Gemini picks curated for you")
                    }
                    .onFailure { err ->
                        _aiRefreshState.value = ActionUiState.Error(err.localizedMessage ?: "Could not save AI picks.")
                    }
            } catch (e: TimeoutCancellationException) {
                Log.e(VM_TAG, "Gemini recommendations timed out", e)
                _aiRefreshState.value = ActionUiState.Error("Recommendation request timed out. Tap refresh to try again.")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(VM_TAG, "Gemini recommendations failed", e)
                _aiRefreshState.value = ActionUiState.Error(e.localizedMessage ?: "Failed to generate personalized picks.")
            }
        }
    }

    // --- APP AUTO-UPDATES & NOTIFICATIONS ---

    fun checkForAppUpdates(manual: Boolean = true) {
        if (_updateState.value is UpdateCheckState.Checking) return
        viewModelScope.launch {
            _updateState.value = UpdateCheckState.Checking
            val result = appUpdateManager.checkForUpdates()
            _updateState.value = result
            if (manual) {
                when (result) {
                    is UpdateCheckState.UpdateAvailable -> {
                        showToast("Cadence ${result.info.versionName} is ready to install")
                    }
                    UpdateCheckState.UpToDate -> {
                        showToast("Cadence is up to date ($currentAppVersionLabel)")
                    }
                    UpdateCheckState.NotConfigured -> {
                        showToast("Auto-update activates automatically on GitHub main builds")
                    }
                    is UpdateCheckState.Error -> {
                        showToast(result.message)
                    }
                    else -> Unit
                }
            }
        }
    }

    fun dismissUpdateBanner() {
        val current = _updateState.value as? UpdateCheckState.UpdateAvailable ?: return
        appUpdateManager.dismissBannerFor(current.info.versionKey)
        _updateState.value = current.copy(bannerDismissed = true)
    }

    fun hasShownUpdateDetails(info: AppUpdateInfo): Boolean =
        appUpdateManager.hasShownUpdateDetailsFor(info.versionKey)

    fun markUpdateDetailsShown(info: AppUpdateInfo) {
        appUpdateManager.markUpdateDetailsShownFor(info.versionKey)
    }

    fun setUpdateNotificationsEnabled(enabled: Boolean) {
        appUpdateManager.setNotificationsEnabled(enabled)
        _updateNotificationsEnabled.value = enabled
        if (enabled) {
            val available = _updateState.value as? UpdateCheckState.UpdateAvailable
            if (available != null) {
                appUpdateManager.maybePostUpdateNotification(available.info)
            }
            showToast("Update alerts enabled")
        } else {
            showToast("Update alerts muted")
        }
    }

    fun startAppUpdate(info: AppUpdateInfo) {
        appUpdateInstaller.startUpdate(info)
    }

    fun cancelAppUpdate() {
        appUpdateInstaller.cancelUpdate()
    }

    fun openAppUpdateInstallPermissionSettings(context: Context) {
        runCatching {
            context.startActivity(appUpdateInstaller.buildManageUnknownSourcesIntent())
        }.onFailure {
            showToast("Could not open Android's install permission settings")
        }
    }

    fun openAvailableUpdate(context: Context, info: AppUpdateInfo) {
        val opened = appUpdateManager.openUpdateLink(context, info)
        if (!opened) {
            showToast("Could not open release page right now")
        }
    }

    // --- THEME & UTILITIES ---

    fun setThemeMode(mode: ThemeModePreference) {
        _localThemeOverride.value = mode
        viewModelScope.launch {
            firestoreRepository.updateThemeMode(mode.name)
        }
    }

    fun showToast(message: String) {
        _toastMessage.value = message
    }

    fun consumeToast() {
        _toastMessage.value = null
    }

    fun stopPlayback() {
        sleepTimerJob?.cancel()
        audioEngine.pauseOrStop()
        _playerState.update { it.copy(isPlaying = false, activeWordRange = null) }
    }

    override fun onCleared() {
        sleepTimerJob?.cancel()
        audioEngine.release()
        super.onCleared()
    }

    private fun unwrapFirestoreError(error: Throwable): FirebaseFirestoreException? =
        generateSequence(error) { it.cause }
            .filterIsInstance<FirebaseFirestoreException>()
            .firstOrNull()
}
