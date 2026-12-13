package com.example.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.os.Build
import android.os.SystemClock
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import com.example.data.pybook.PyBookApiClient
import com.example.data.pybook.PyBookScript
import com.example.data.pybook.PyBookWordTiming
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

private const val TTS_TAG = "CadenceAudioEngine"

private data class PreparedAudioClip(
    val audioFile: File,
    val timings: List<PyBookWordTiming>
)

class CadenceAudioEngine(
    context: Context,
    private val pyBookClient: PyBookApiClient,
    private val onSentenceCompleted: (Int) -> Unit,
    private val onEngineError: (String) -> Unit
) : TextToSpeech.OnInitListener {

    private val appContext = context.applicationContext
    private val engineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    // Audio cache directory inside app cacheDir (automatically managed by Android)
    private val audioCacheDir: File by lazy {
        File(appContext.cacheDir, "cadence_kokoro_audio").apply { mkdirs() }
    }

    // Fallback Android on-device TTS for airplane/offline listening
    private var tts: TextToSpeech? = TextToSpeech(appContext, this)
    private var isTtsInitialized = false
    private var pendingFallbackSpeak: Triple<Int, String, Float>? = null
    private val utteranceCounter = AtomicLong(0L)

    @Volatile
    private var activeUtteranceId: String? = null

    // Kokoro MediaPlayer + state (all MediaPlayer mutations serialized on Main)
    private var mediaPlayer: MediaPlayer? = null
    private var isMainPlayerActive: Boolean = false
    private var previewPlayer: MediaPlayer? = null
    private var playbackJob: Job? = null
    private var prefetchJob: Job? = null
    private var tickerJob: Job? = null
    private var previewJob: Job? = null
    private val playbackToken = AtomicLong(0L)
    private val previewToken = AtomicLong(0L)

    private val scriptCache = ConcurrentHashMap<String, PyBookScript>()
    private val clipCache = ConcurrentHashMap<String, PreparedAudioClip>()
    private val previewCache = ConcurrentHashMap<String, File>()

    private var activeScript: PyBookScript? = null
    private var activeSentenceIndex: Int = 0
    private var activeVoiceId: String = "af_heart"
    private var activeSpeed: Float = 1.0f
    private var currentWordIndex: Int = 0
    private var isCurrentlyPlayingNeural: Boolean = false

    private val _isEngineReady = MutableStateFlow(true)
    val isEngineReady: StateFlow<Boolean> = _isEngineReady.asStateFlow()

    private val _isBuffering = MutableStateFlow(false)
    val isBuffering: StateFlow<Boolean> = _isBuffering.asStateFlow()

    private val _isUsingOfflineFallback = MutableStateFlow(false)
    val isUsingOfflineFallback: StateFlow<Boolean> = _isUsingOfflineFallback.asStateFlow()

    private val _activeWordRange = MutableStateFlow<IntRange?>(null)
    val activeWordRange: StateFlow<IntRange?> = _activeWordRange.asStateFlow()

    private val _previewingVoiceId = MutableStateFlow<String?>(null)
    val previewingVoiceId: StateFlow<String?> = _previewingVoiceId.asStateFlow()

    private val _previewLoadingVoiceId = MutableStateFlow<String?>(null)
    val previewLoadingVoiceId: StateFlow<String?> = _previewLoadingVoiceId.asStateFlow()

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            val engine = tts ?: return
            val langResult = engine.setLanguage(Locale.US)
            if (langResult == TextToSpeech.LANG_MISSING_DATA || langResult == TextToSpeech.LANG_NOT_SUPPORTED) {
                engine.language = Locale.getDefault()
            }
            engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {
                    if (utteranceId == activeUtteranceId) {
                        _activeWordRange.value = null
                    }
                }

                override fun onRangeStart(utteranceId: String?, start: Int, end: Int, frame: Int) {
                    if (utteranceId == activeUtteranceId && start >= 0 && end > start) {
                        _activeWordRange.value = start until end
                    }
                }

                override fun onDone(utteranceId: String?) {
                    if (utteranceId != null && utteranceId == activeUtteranceId) {
                        _activeWordRange.value = null
                        val sentenceIdx = utteranceId.substringAfterLast("_").toIntOrNull()
                        if (sentenceIdx != null) {
                            onSentenceCompleted(sentenceIdx)
                        }
                    }
                }

                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) {
                    if (utteranceId == activeUtteranceId) {
                        Log.e(TTS_TAG, "Fallback TTS utterance error for $utteranceId")
                        onEngineError("Audio narration encountered an error.")
                    }
                }

                override fun onError(utteranceId: String?, errorCode: Int) {
                    if (utteranceId == activeUtteranceId) {
                        Log.e(TTS_TAG, "Fallback TTS utterance error $errorCode for $utteranceId")
                        onEngineError("Audio narration failed (code $errorCode).")
                    }
                }
            })

            isTtsInitialized = true
            pendingFallbackSpeak?.let { (idx, text, speed) ->
                pendingFallbackSpeak = null
                speakWithFallbackTts(idx, text, speed)
            }
        } else {
            Log.w(TTS_TAG, "Fallback Android TextToSpeech init failed with status $status")
        }
    }

    /**
     * Ensures a Kokoro PyBookScript is prepared for the chapter text (cached per chapterKey)
     * and returns the server's exact sentence list so word timings align 1:1.
     */
    suspend fun prepareChapterScript(
        chapterKey: String,
        chapterTitle: String,
        chapterBody: String
    ): PyBookScript? {
        scriptCache[chapterKey]?.let { cached ->
            activeScript = cached
            return cached
        }
        return try {
            val script = pyBookClient.createScriptFromText(
                text = chapterBody,
                title = chapterTitle
            )
            if (script.scriptId.isNotBlank() && script.sentences.isNotEmpty()) {
                scriptCache[chapterKey] = script
                activeScript = script
                script
            } else null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TTS_TAG, "Could not prepare Kokoro script; will use offline TTS fallback: ${e.message}")
            null
        }
    }

    fun setActiveScript(script: PyBookScript?) {
        activeScript = script
    }

    fun speakSentence(
        sentenceIndex: Int,
        text: String,
        speed: Float,
        voiceId: String,
        chapterKey: String? = null,
        chapterTitle: String = "",
        chapterBody: String = ""
    ) {
        val cleanText = text.trim()
        if (cleanText.isEmpty()) {
            onSentenceCompleted(sentenceIndex)
            return
        }

        stopVoicePreview()
        stopInternalPlaybackOnly()

        val token = playbackToken.incrementAndGet()
        activeSentenceIndex = sentenceIndex
        activeVoiceId = voiceId
        activeSpeed = speed.coerceIn(0.5f, 2.0f)
        currentWordIndex = 0
        _activeWordRange.value = null
        _isBuffering.value = true

        playbackJob = engineScope.launch {
            try {
                // Ensure we have a valid script for this chapter
                val script = when {
                    chapterKey != null && scriptCache[chapterKey] != null -> scriptCache[chapterKey]
                    activeScript != null && sentenceIndex < (activeScript?.sentences?.size ?: 0) -> activeScript
                    chapterKey != null && chapterBody.isNotBlank() -> {
                        prepareChapterScript(chapterKey, chapterTitle, chapterBody)
                    }
                    else -> null
                }

                if (token != playbackToken.get()) return@launch

                if (script != null && sentenceIndex in script.sentences.indices) {
                    activeScript = script
                    val clip = fetchOrGetClip(
                        scriptId = script.scriptId,
                        sentenceIndex = sentenceIndex,
                        voiceId = voiceId,
                        speed = activeSpeed
                    )
                    if (token != playbackToken.get()) return@launch

                    _isUsingOfflineFallback.value = false
                    playPreparedClip(
                        token = token,
                        script = script,
                        sentenceIndex = sentenceIndex,
                        clip = clip
                    )
                    // Prefetch next sentence in background for gapless listening
                    prefetchNextSentence(script, sentenceIndex + 1, voiceId, activeSpeed)
                } else {
                    // Fallback to on-device Android TTS (e.g. offline mode)
                    _isBuffering.value = false
                    _isUsingOfflineFallback.value = true
                    speakWithFallbackTts(sentenceIndex, cleanText, activeSpeed)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (token != playbackToken.get()) return@launch
                Log.w(TTS_TAG, "Kokoro sentence playback failed, falling back to Android TTS: ${e.message}")
                _isBuffering.value = false
                _isUsingOfflineFallback.value = true
                speakWithFallbackTts(sentenceIndex, cleanText, activeSpeed)
            }
        }
    }

    /**
     * Seamless mid-sentence voice switching using POST /api/v1/tts/switch!
     * Continues from the exact current word index in the new voice without restarting the sentence.
     */
    fun switchVoiceLive(newVoiceId: String, speed: Float) {
        val oldVoice = activeVoiceId
        activeVoiceId = newVoiceId
        activeSpeed = speed.coerceIn(0.5f, 2.0f)

        val script = activeScript
        if (!isCurrentlyPlayingNeural || script == null || activeSentenceIndex !in script.sentences.indices) {
            return
        }

        val sentenceIdx = activeSentenceIndex
        val wordIdx = currentWordIndex.coerceAtLeast(0)
        stopVoicePreview()
        stopInternalPlaybackOnly()

        val token = playbackToken.incrementAndGet()
        _isBuffering.value = true

        playbackJob = engineScope.launch {
            try {
                val switchResult = pyBookClient.switchVoice(
                    scriptId = script.scriptId,
                    sentenceIndex = sentenceIdx,
                    wordIndex = wordIdx,
                    oldVoice = oldVoice,
                    newVoice = newVoiceId,
                    speed = activeSpeed
                )
                if (token != playbackToken.get()) return@launch

                val audioBytes = if (switchResult.audioUrl.isNotBlank()) {
                    pyBookClient.downloadAudioByRelativeUrl(switchResult.audioUrl)
                } else {
                    pyBookClient.downloadSentenceAudio(
                        scriptId = script.scriptId,
                        sentenceIndex = sentenceIdx,
                        voiceId = newVoiceId,
                        speed = activeSpeed,
                        fromWord = wordIdx
                    )
                }
                if (token != playbackToken.get()) return@launch

                val tempFile = writeAudioFile("switch_${script.scriptId}_${sentenceIdx}_${wordIdx}_${newVoiceId}.mp3", audioBytes)
                val clip = PreparedAudioClip(audioFile = tempFile, timings = switchResult.timings)

                _isUsingOfflineFallback.value = false
                playPreparedClip(
                    token = token,
                    script = script,
                    sentenceIndex = sentenceIdx,
                    clip = clip
                )
                prefetchNextSentence(script, sentenceIdx + 1, newVoiceId, activeSpeed)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (token != playbackToken.get()) return@launch
                Log.w(TTS_TAG, "Live voice switch failed; re-fetching sentence with new voice: ${e.message}")
                val sentenceText = script.sentences.getOrNull(sentenceIdx)?.text.orEmpty()
                speakSentence(sentenceIdx, sentenceText, activeSpeed, newVoiceId)
            }
        }
    }

    // --- LIVE VOICE PREVIEW PLAYER (FOR VOICE PICKER) ---

    fun playVoicePreview(
        voiceId: String,
        speed: Float = 1.0f,
        onError: (String) -> Unit = {}
    ) {
        // Tapping currently playing preview stops it
        if (_previewingVoiceId.value == voiceId || _previewLoadingVoiceId.value == voiceId) {
            stopVoicePreview()
            return
        }

        stopVoicePreview()
        val token = previewToken.incrementAndGet()
        _previewLoadingVoiceId.value = voiceId

        previewJob = engineScope.launch {
            try {
                val speedStr = String.format(Locale.US, "%.2f", speed.coerceIn(0.5f, 2.0f))
                val cacheKey = "${voiceId}_$speedStr"
                val file = previewCache[cacheKey]?.takeIf { it.exists() && it.length() > 0L } ?: run {
                    val bytes = pyBookClient.downloadVoicePreviewAudio(voiceId, speed)
                    writeAudioFile("preview_${cacheKey}.mp3", bytes).also { previewCache[cacheKey] = it }
                }

                if (token != previewToken.get()) return@launch

                releasePreviewPlayer()
                val mp = MediaPlayer()
                previewPlayer = mp
                try {
                    mp.setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                            .build()
                    )
                    FileInputStream(file).use { fis ->
                        mp.setDataSource(fis.fd)
                    }
                    mp.setOnPreparedListener { prepared ->
                        if (token != previewToken.get() || previewPlayer !== prepared) {
                            safeReleasePlayer(prepared)
                            return@setOnPreparedListener
                        }
                        try {
                            prepared.start()
                            _previewLoadingVoiceId.value = null
                            _previewingVoiceId.value = voiceId
                        } catch (e: Exception) {
                            Log.w(TTS_TAG, "Voice preview start failed for $voiceId: ${e.message}")
                            _previewLoadingVoiceId.value = null
                            _previewingVoiceId.value = null
                            releasePreviewPlayer()
                            onError("Could not play voice preview.")
                        }
                    }
                    mp.setOnCompletionListener { completed ->
                        if (token == previewToken.get() && previewPlayer === completed) {
                            _previewingVoiceId.value = null
                            _previewLoadingVoiceId.value = null
                            releasePreviewPlayer()
                        } else {
                            safeReleasePlayer(completed)
                        }
                    }
                    mp.setOnErrorListener { errored, what, extra ->
                        Log.w(TTS_TAG, "Preview MediaPlayer error what=$what extra=$extra")
                        if (token == previewToken.get() && previewPlayer === errored) {
                            _previewingVoiceId.value = null
                            _previewLoadingVoiceId.value = null
                            releasePreviewPlayer()
                            onError("Could not play voice preview.")
                        } else {
                            safeReleasePlayer(errored)
                        }
                        true
                    }
                    mp.prepareAsync()
                } catch (e: Exception) {
                    if (previewPlayer === mp) {
                        previewPlayer = null
                    }
                    safeReleasePlayer(mp)
                    throw e
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (token != previewToken.get()) return@launch
                Log.w(TTS_TAG, "Voice preview error for $voiceId: ${e.message}")
                _previewLoadingVoiceId.value = null
                _previewingVoiceId.value = null
                onError(e.localizedMessage ?: "Voice preview unavailable.")
            }
        }
    }

    fun stopVoicePreview() {
        previewToken.incrementAndGet()
        previewJob?.cancel()
        previewJob = null
        _previewLoadingVoiceId.value = null
        _previewingVoiceId.value = null
        releasePreviewPlayer()
    }

    private fun releasePreviewPlayer() {
        val player = previewPlayer
        previewPlayer = null
        safeReleasePlayer(player)
    }

    // --- INTERNAL MEDIA PLAYER & WORD TIMING TICKER ---

    private suspend fun fetchOrGetClip(
        scriptId: String,
        sentenceIndex: Int,
        voiceId: String,
        speed: Float
    ): PreparedAudioClip {
        val speedStr = String.format(Locale.US, "%.2f", speed.coerceIn(0.5f, 2.0f))
        val key = "${scriptId}_${sentenceIndex}_${voiceId}_$speedStr"
        clipCache[key]?.takeIf { it.audioFile.exists() && it.audioFile.length() > 0L }?.let { return it }

        return withContext(Dispatchers.IO) {
            val timingsDeferred = async {
                try {
                    pyBookClient.fetchSentenceTimings(scriptId, sentenceIndex, voiceId, speed).timings
                } catch (_: Exception) {
                    emptyList()
                }
            }
            val audioDeferred = async {
                pyBookClient.downloadSentenceAudio(scriptId, sentenceIndex, voiceId, speed)
            }
            val bytes = audioDeferred.await()
            val timings = timingsDeferred.await()
            val file = writeAudioFile("clip_${key.hashCode()}.mp3", bytes)
            PreparedAudioClip(audioFile = file, timings = timings).also {
                clipCache[key] = it
            }
        }
    }

    private fun prefetchNextSentence(
        script: PyBookScript,
        nextSentenceIndex: Int,
        voiceId: String,
        speed: Float
    ) {
        if (nextSentenceIndex !in script.sentences.indices) return
        prefetchJob?.cancel()
        prefetchJob = engineScope.launch(Dispatchers.IO) {
            try {
                fetchOrGetClip(script.scriptId, nextSentenceIndex, voiceId, speed)
            } catch (_: Exception) {
                // Best-effort prefetch
            }
        }
    }

    private fun playPreparedClip(
        token: Long,
        script: PyBookScript,
        sentenceIndex: Int,
        clip: PreparedAudioClip
    ) {
        releaseMainPlayer()
        val sentenceObj = script.sentences.getOrNull(sentenceIndex)
        val wordSpansByIndex = sentenceObj?.words?.associateBy { it.index }.orEmpty()

        val mp = MediaPlayer()
        mediaPlayer = mp
        try {
            mp.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            FileInputStream(clip.audioFile).use { fis ->
                mp.setDataSource(fis.fd)
            }
            mp.setOnPreparedListener { prepared ->
                if (token != playbackToken.get() || mediaPlayer !== prepared) {
                    safeReleasePlayer(prepared)
                    return@setOnPreparedListener
                }
                try {
                    prepared.start()
                    isMainPlayerActive = true
                    isCurrentlyPlayingNeural = true
                    _isBuffering.value = false

                    val durationMs = runCatching { prepared.duration }.getOrDefault(0)
                    val startedAtMs = SystemClock.elapsedRealtime()
                    startWordTimingTicker(
                        token = token,
                        mp = prepared,
                        durationMs = durationMs,
                        startedAtMs = startedAtMs,
                        clip = clip,
                        sentenceObj = sentenceObj,
                        wordSpansByIndex = wordSpansByIndex
                    )
                } catch (e: Exception) {
                    Log.e(TTS_TAG, "Failed to start prepared MediaPlayer: ${e.message}")
                    isMainPlayerActive = false
                    isCurrentlyPlayingNeural = false
                    _isBuffering.value = false
                    _activeWordRange.value = null
                    releaseMainPlayer()
                    onEngineError("Audio playback could not start. Tap play to retry.")
                }
            }
            mp.setOnCompletionListener { completed ->
                if (token == playbackToken.get() && mediaPlayer === completed) {
                    tickerJob?.cancel()
                    tickerJob = null
                    isMainPlayerActive = false
                    isCurrentlyPlayingNeural = false
                    _activeWordRange.value = null
                    releaseMainPlayer()
                    onSentenceCompleted(sentenceIndex)
                } else {
                    safeReleasePlayer(completed)
                }
            }
            mp.setOnErrorListener { errored, what, extra ->
                Log.e(TTS_TAG, "MediaPlayer error what=$what extra=$extra")
                if (token == playbackToken.get() && mediaPlayer === errored) {
                    tickerJob?.cancel()
                    tickerJob = null
                    isMainPlayerActive = false
                    isCurrentlyPlayingNeural = false
                    _isBuffering.value = false
                    _activeWordRange.value = null
                    releaseMainPlayer()
                    onEngineError("Audio playback error ($what). Tap play to retry.")
                } else {
                    safeReleasePlayer(errored)
                }
                true
            }
            mp.prepareAsync()
        } catch (e: Exception) {
            if (mediaPlayer === mp) {
                mediaPlayer = null
            }
            isMainPlayerActive = false
            safeReleasePlayer(mp)
            throw e
        }
    }

    private fun startWordTimingTicker(
        token: Long,
        mp: MediaPlayer,
        durationMs: Int,
        startedAtMs: Long,
        clip: PreparedAudioClip,
        sentenceObj: com.example.data.pybook.PyBookSentence?,
        wordSpansByIndex: Map<Int, com.example.data.pybook.PyBookWordSpan>
    ) {
        tickerJob?.cancel()
        if (clip.timings.isEmpty() || sentenceObj == null) return

        // High-precision 45ms word-highlighting ticker synced to exact Kokoro timings.
        // Intentionally avoids calling MediaPlayer.isPlaying to prevent AOSP
        // MediaPlayerNative "internal/external state mismatch corrected" at clip EOF.
        tickerJob = engineScope.launch {
            while (isActive && token == playbackToken.get() && isMainPlayerActive && mediaPlayer === mp) {
                val posMs = try {
                    mp.currentPosition
                } catch (_: Exception) {
                    (SystemClock.elapsedRealtime() - startedAtMs).toInt()
                }

                val activeTiming = clip.timings.firstOrNull { posMs in it.startMs..it.endMs }
                    ?: clip.timings.lastOrNull { posMs >= it.startMs }

                if (activeTiming != null) {
                    currentWordIndex = activeTiming.index
                    val span = wordSpansByIndex[activeTiming.index]
                    if (span != null && span.charEnd > span.charStart) {
                        val safeStart = span.charStart.coerceIn(0, sentenceObj.text.length)
                        val safeEnd = span.charEnd.coerceIn(safeStart, sentenceObj.text.length)
                        if (safeEnd > safeStart) {
                            _activeWordRange.value = safeStart until safeEnd
                        }
                    }
                }

                if (durationMs > 0 && posMs >= durationMs) {
                    break
                }
                delay(45L)
            }
        }
    }

    private suspend fun writeAudioFile(name: String, bytes: ByteArray): File = withContext(Dispatchers.IO) {
        val target = File(audioCacheDir, name)
        val tmp = File(audioCacheDir, "${name}.tmp.${System.nanoTime()}")
        try {
            tmp.writeBytes(bytes)
            if (!tmp.renameTo(target)) {
                target.writeBytes(bytes)
                tmp.delete()
            }
            target
        } catch (e: Exception) {
            tmp.delete()
            throw e
        }
    }

    private fun speakWithFallbackTts(sentenceIndex: Int, text: String, speed: Float) {
        if (!isTtsInitialized) {
            pendingFallbackSpeak = Triple(sentenceIndex, text, speed)
            return
        }
        val engine = tts ?: return
        val id = "cadence_${utteranceCounter.incrementAndGet()}_$sentenceIndex"
        activeUtteranceId = id
        _activeWordRange.value = null
        engine.setSpeechRate(speed.coerceIn(0.5f, 2.5f))
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            engine.speak(text, TextToSpeech.QUEUE_FLUSH, null, id)
        } else {
            @Suppress("DEPRECATION")
            engine.speak(text, TextToSpeech.QUEUE_FLUSH, null)
        }
    }

    private fun stopInternalPlaybackOnly() {
        playbackJob?.cancel()
        playbackJob = null
        prefetchJob?.cancel()
        prefetchJob = null
        tickerJob?.cancel()
        tickerJob = null
        isMainPlayerActive = false
        isCurrentlyPlayingNeural = false
        pendingFallbackSpeak = null
        activeUtteranceId = null
        _isBuffering.value = false
        _activeWordRange.value = null
        _isUsingOfflineFallback.value = false
        releaseMainPlayer()
        try {
            tts?.stop()
        } catch (_: Exception) {
        }
    }

    private fun releaseMainPlayer() {
        isMainPlayerActive = false
        val player = mediaPlayer
        mediaPlayer = null
        safeReleasePlayer(player)
    }

    private fun safeReleasePlayer(player: MediaPlayer?) {
        if (player == null) return
        try {
            player.setOnPreparedListener(null)
            player.setOnCompletionListener(null)
            player.setOnErrorListener(null)
        } catch (_: Exception) {
        }
        try {
            // Calling release() directly is valid from every MediaPlayer state and avoids
            // MediaPlayerNative's internal/external state mismatch when calling isPlaying()/stop().
            player.release()
        } catch (_: Exception) {
        }
    }

    fun pauseOrStop() {
        playbackToken.incrementAndGet()
        stopInternalPlaybackOnly()
    }

    fun release() {
        pauseOrStop()
        stopVoicePreview()
        engineScope.cancel()
        try {
            tts?.shutdown()
        } catch (e: Exception) {
            Log.w(TTS_TAG, "Failed to shutdown fallback TTS: ${e.message}")
        }
        tts = null
    }
}
