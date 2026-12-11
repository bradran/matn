package com.example.ui

import android.app.Application
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.ai.ApiConnectionResult
import com.example.ai.GeminiTranscriptionService
import com.example.audio.SystemAudioBridge
import com.example.audio.SystemAudioCaptureService
import com.example.audio.SystemCaptureState
import com.example.data.PreferencesRepository
import com.example.model.AppThemeId
import com.example.model.InputSourceMode
import com.example.model.ProcessingState
import com.example.model.SupportedLanguages
import com.example.model.UserPreferences
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit

private const val TAG = "MainViewModel"
private const val MAX_CONCURRENT_CHUNKS = 3
private const val WORD_REVEAL_INTERVAL_MS = 28L

enum class AppScreen {
    MAIN,
    SETTINGS
}

sealed interface ApiKeyTestState {
    data object Idle : ApiKeyTestState
    data object Testing : ApiKeyTestState
    data class Success(val message: String) : ApiKeyTestState
    data class Error(val message: String) : ApiKeyTestState
}

private data class ChunkSlot(
    var partialText: String = "",
    var finalText: String = "",
    var isDone: Boolean = false
)

data class MainUiState(
    val activeScreen: AppScreen = AppScreen.MAIN,
    val inputMode: InputSourceMode = InputSourceMode.SYSTEM_AUDIO,
    val processingState: ProcessingState = ProcessingState.IDLE,
    val statusMessage: String = "آماده شنود صدای سیستم",
    val committedTranscript: String = "",
    val liveStreamingChunk: String = "",
    val chunkProgressLabel: String = "",
    val micAmplitude: Float = 0f,
    val isSlowNetworkConnection: Boolean = false,
    val apiKeyTestState: ApiKeyTestState = ApiKeyTestState.Idle,
    val modelLatenciesMs: Map<String, Long> = emptyMap(),
    val errorMessage: String? = null,
    val toastFeedback: String? = null
) {
    val fullDisplayText: String
        get() = buildString {
            if (committedTranscript.isNotBlank()) {
                append(committedTranscript)
            }
            if (liveStreamingChunk.isNotBlank()) {
                if (isNotEmpty() && !endsWith("\n") && !endsWith(" ")) {
                    append(" ")
                }
                append(liveStreamingChunk)
            }
        }

    val isBusy: Boolean
        get() = processingState == ProcessingState.RECORDING ||
            processingState == ProcessingState.EXTRACTING_AUDIO ||
            processingState == ProcessingState.TRANSCRIBING ||
            processingState == ProcessingState.RETRYING_SLOW_NETWORK
}

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val prefsRepo = PreferencesRepository(application.applicationContext)
    private val geminiService = GeminiTranscriptionService()

    val preferences: StateFlow<UserPreferences> = prefsRepo.preferencesFlow
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.Eagerly,
            initialValue = UserPreferences()
        )

    private val _uiState = MutableStateFlow(MainUiState())
    val uiState: StateFlow<MainUiState> = _uiState.asStateFlow()

    private var activeSessionJob: Job? = null
    private var systemStateJob: Job? = null
    private var systemAmpJob: Job? = null

    init {
        refreshNetworkQuality()
    }

    fun refreshNetworkQuality() {
        val cm = getApplication<Application>().getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        val activeNet = cm?.activeNetwork
        val caps = cm?.getNetworkCapabilities(activeNet)
        val isSlow = if (caps == null) {
            false
        } else {
            val downKbps = caps.linkDownstreamBandwidthKbps
            val upKbps = caps.linkUpstreamBandwidthKbps
            downKbps in 1..1500 || upKbps in 1..600
        }
        _uiState.update { it.copy(isSlowNetworkConnection = isSlow) }
    }

    fun openSettings() {
        _uiState.update { it.copy(activeScreen = AppScreen.SETTINGS) }
    }

    fun closeSettings() {
        _uiState.update { it.copy(activeScreen = AppScreen.MAIN) }
    }

    fun saveApiKey(rawKey: String) {
        val clean = GeminiTranscriptionService.sanitizeApiKey(rawKey)
        viewModelScope.launch {
            prefsRepo.setGeminiApiKey(clean)
            _uiState.update {
                it.copy(
                    apiKeyTestState = ApiKeyTestState.Idle,
                    toastFeedback = if (clean.isNotEmpty()) "کلید API ذخیره شد." else "کلید API پاک شد."
                )
            }
        }
    }

    fun selectApiModel(modelId: String) {
        viewModelScope.launch {
            prefsRepo.setActiveApiModel(modelId)
            val latencyText = _uiState.value.modelLatenciesMs[modelId]?.let { " (${it}ms)" }.orEmpty()
            _uiState.update {
                it.copy(toastFeedback = "مدل فعال انتخاب شد: $modelId$latencyText")
            }
        }
    }

    fun testApiKeyConnection(rawKey: String) {
        val clean = GeminiTranscriptionService.sanitizeApiKey(rawKey)
        viewModelScope.launch {
            prefsRepo.setGeminiApiKey(clean)
            _uiState.update { it.copy(apiKeyTestState = ApiKeyTestState.Testing) }
            when (val result = geminiService.testApiKeyConnection(clean)) {
                is ApiConnectionResult.Success -> {
                    prefsRepo.setActiveApiModel(result.activeModel)
                    prefsRepo.setAvailableModels(result.availableModels.map { it.modelId })
                    val latencyMap = result.availableModels.associate { it.modelId to it.latencyMs }
                    _uiState.update {
                        it.copy(
                            apiKeyTestState = ApiKeyTestState.Success(
                                "اتصال موفق ✓ • سریع‌ترین مدل: ${result.activeModel} (${result.latencyMs} میلی‌ثانیه)"
                            ),
                            modelLatenciesMs = latencyMap,
                            errorMessage = null
                        )
                    }
                }
                is ApiConnectionResult.Failure -> {
                    _uiState.update {
                        it.copy(apiKeyTestState = ApiKeyTestState.Error(result.message))
                    }
                }
            }
        }
    }

    fun reportMissingApiKeyError() {
        _uiState.update {
            it.copy(
                processingState = ProcessingState.ERROR,
                statusMessage = "کلید API وارد نشده است",
                errorMessage = "لطفاً ابتدا کلید API جمنای را در کادر بالا وارد و ذخیره کنید."
            )
        }
    }

    fun startOrToggleAction() {
        if (_uiState.value.isBusy) {
            stopProcessing(gracefulStop = true)
        }
    }

    fun startSystemAudioCapture(resultCode: Int, projectionData: Intent) {
        val prefs = preferences.value
        if (prefs.geminiApiKey.isBlank()) {
            reportMissingApiKeyError()
            return
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            _uiState.update {
                it.copy(
                    processingState = ProcessingState.ERROR,
                    statusMessage = "نیازمند اندروید ۱۰ یا بالاتر",
                    errorMessage = "ضبط صدای داخلی سایر برنامه‌ها فقط در اندروید ۱۰ به بالا پشتیبانی می‌شود."
                )
            }
            return
        }

        refreshNetworkQuality()
        if (!prefs.continuousAppendMode) {
            _uiState.update { it.copy(committedTranscript = "", liveStreamingChunk = "") }
        }

        val preferLite = prefs.slowInternetMode || _uiState.value.isSlowNetworkConnection
        val sampleRate = if (preferLite) 8000 else 16000
        val chunkDurationMs = prefs.chunkDurationMs

        activeSessionJob?.cancel()
        systemStateJob?.cancel()
        systemAmpJob?.cancel()

        val chunkQueue = Channel<ByteArray>(capacity = Channel.UNLIMITED)
        val appContext = getApplication<Application>()

        activeSessionJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    processingState = ProcessingState.RECORDING,
                    statusMessage = "در حال شنود لحظه‌ای صدای سیستم...",
                    errorMessage = null,
                    chunkProgressLabel = ""
                )
            }

            val collectorJob = launch {
                SystemAudioBridge.audioChunks.collect { wavBytes ->
                    chunkQueue.send(wavBytes)
                }
            }

            systemAmpJob = launch {
                SystemAudioBridge.amplitude.collect { amp ->
                    _uiState.update { it.copy(micAmplitude = amp) }
                }
            }

            systemStateJob = launch {
                SystemAudioBridge.state.collect { captureState ->
                    when (captureState) {
                        is SystemCaptureState.StoppedBySystem -> {
                            collectorJob.cancel()
                            chunkQueue.close()
                        }
                        is SystemCaptureState.Error -> {
                            collectorJob.cancel()
                            chunkQueue.close()
                            _uiState.update {
                                it.copy(
                                    processingState = ProcessingState.ERROR,
                                    statusMessage = "خطا در ضبط صدای سیستم",
                                    errorMessage = captureState.message,
                                    micAmplitude = 0f
                                )
                            }
                        }
                        else -> Unit
                    }
                }
            }

            val serviceIntent = SystemAudioCaptureService.startIntent(
                context = appContext,
                resultCode = resultCode,
                data = projectionData,
                sampleRate = sampleRate,
                chunkDurationMs = chunkDurationMs
            )
            ContextCompat.startForegroundService(appContext, serviceIntent)

            val slotMutex = Mutex()
            val slots = LinkedHashMap<Int, ChunkSlot>()
            var nextCommitSeq = 0
            var displayedWordCount = 0
            val concurrencyGate = Semaphore(MAX_CONCURRENT_CHUNKS)
            val inFlightJobs = mutableListOf<Deferred<Unit>>()

            // Word-by-word progressive reveal & ordered commit ticker
            val revealJob = launch {
                while (isActive) {
                    delay(WORD_REVEAL_INTERVAL_MS)
                    var commitAddition: String? = null
                    var nextLive: String? = null

                    slotMutex.withLock {
                        // Commit any completed head chunks in exact chronological order
                        while (true) {
                            val head = slots[nextCommitSeq] ?: break
                            if (!head.isDone) break
                            if (head.finalText.isNotBlank()) {
                                commitAddition = if (commitAddition == null) {
                                    head.finalText
                                } else {
                                    mergeTranscript(commitAddition!!, head.finalText)
                                }
                            }
                            slots.remove(nextCommitSeq)
                            nextCommitSeq++
                            displayedWordCount = 0
                        }

                        // Reveal current head chunk word-by-word as SSE tokens arrive
                        val activeHead = slots[nextCommitSeq]
                        if (activeHead != null && activeHead.partialText.isNotBlank()) {
                            val words = activeHead.partialText.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
                            if (words.isNotEmpty()) {
                                val backlog = words.size - displayedWordCount
                                val step = when {
                                    backlog > 10 -> 2
                                    backlog > 0 -> 1
                                    else -> 0
                                }
                                displayedWordCount = (displayedWordCount + step).coerceAtMost(words.size)
                                nextLive = words.take(displayedWordCount).joinToString(" ")
                            }
                        } else if (commitAddition != null) {
                            nextLive = ""
                        }
                    }

                    if (commitAddition != null || nextLive != null) {
                        _uiState.update { state ->
                            val updatedCommitted = if (commitAddition != null) {
                                mergeTranscript(state.committedTranscript, commitAddition!!)
                            } else {
                                state.committedTranscript
                            }
                            state.copy(
                                committedTranscript = updatedCommitted,
                                liveStreamingChunk = nextLive ?: state.liveStreamingChunk
                            )
                        }
                    }
                }
            }

            try {
                var chunkIndex = 0
                for (wavBytes in chunkQueue) {
                    val seq = chunkIndex++
                    val job = async(Dispatchers.IO) {
                        concurrencyGate.withPermit {
                            val currentPrefs = preferences.value
                            val sourceLang = SupportedLanguages.findSource(currentPrefs.sourceLanguageCode)
                            val targetLang = SupportedLanguages.findTarget(currentPrefs.targetLanguageCode)
                            val isLite = currentPrefs.slowInternetMode || _uiState.value.isSlowNetworkConnection

                            val tailSnapshot = slotMutex.withLock {
                                slots.entries
                                    .filter { it.key < seq }
                                    .sortedBy { it.key }
                                    .mapNotNull { (_, slot) ->
                                        (if (slot.isDone) slot.finalText else slot.partialText).takeIf { it.isNotBlank() }
                                    }
                                    .fold(_uiState.value.committedTranscript) { acc, part ->
                                        mergeTranscript(acc, part)
                                    }
                            }

                            _uiState.update {
                                it.copy(
                                    processingState = ProcessingState.RECORDING,
                                    statusMessage = "شنود لحظه‌ای • بخش ${seq + 1}",
                                    chunkProgressLabel = currentPrefs.activeApiModel
                                )
                            }

                            val translatedChunk = geminiService.transcribeAudioChunkStream(
                                apiKey = currentPrefs.geminiApiKey,
                                preferredModel = currentPrefs.activeApiModel,
                                fallbackModels = currentPrefs.availableModels,
                                audioBytes = wavBytes,
                                mimeType = "audio/wav",
                                sourceLanguage = sourceLang,
                                targetLanguage = targetLang,
                                previousContextTail = tailSnapshot,
                                dualLanguageOutput = currentPrefs.dualLanguageOutput,
                                preferLiteForSlowNetwork = isLite,
                                onRetrying = { retryMsg ->
                                    _uiState.update {
                                        it.copy(
                                            processingState = ProcessingState.RETRYING_SLOW_NETWORK,
                                            statusMessage = retryMsg
                                        )
                                    }
                                },
                                onPartialDelta = { partial ->
                                    slotMutex.withLock {
                                        val slot = slots.getOrPut(seq) { ChunkSlot() }
                                        slot.partialText = partial
                                    }
                                }
                            )

                            slotMutex.withLock {
                                val slot = slots.getOrPut(seq) { ChunkSlot() }
                                slot.finalText = translatedChunk
                                slot.partialText = translatedChunk
                                slot.isDone = true
                            }
                        }
                    }
                    inFlightJobs.removeAll { it.isCompleted }
                    inFlightJobs.add(job)
                }

                // Wait for remaining pipelined chunks to complete after capture stops
                inFlightJobs.awaitAll()
                // Flush remaining committed slots cleanly
                val remainingText = slotMutex.withLock {
                    slots.entries.sortedBy { it.key }.fold("") { acc, (_, slot) ->
                        mergeTranscript(acc, slot.finalText.ifBlank { slot.partialText })
                    }.also { slots.clear() }
                }
                revealJob.cancel()

                _uiState.update { state ->
                    val merged = mergeTranscript(state.committedTranscript, remainingText)
                    state.copy(
                        committedTranscript = merged,
                        liveStreamingChunk = "",
                        processingState = if (state.processingState == ProcessingState.ERROR) {
                            ProcessingState.ERROR
                        } else {
                            ProcessingState.COMPLETED
                        },
                        statusMessage = if (state.processingState == ProcessingState.ERROR) {
                            state.statusMessage
                        } else {
                            "شنود صدای سیستم به پایان رسید"
                        },
                        micAmplitude = 0f
                    )
                }
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "System audio transcription timed out", e)
                revealJob.cancel()
                inFlightJobs.forEach { it.cancel() }
                SystemAudioCaptureService.stop(appContext)
                _uiState.update {
                    it.copy(
                        processingState = ProcessingState.ERROR,
                        statusMessage = "زمان پاسخ‌گویی به پایان رسید",
                        errorMessage = "اتصال اینترنت بسیار کند است. متن‌های قبلی حفظ شدند.",
                        liveStreamingChunk = "",
                        micAmplitude = 0f
                    )
                }
            } catch (e: CancellationException) {
                revealJob.cancel()
                inFlightJobs.forEach { it.cancel() }
                SystemAudioCaptureService.stop(appContext)
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "System audio transcription failed", e)
                revealJob.cancel()
                inFlightJobs.forEach { it.cancel() }
                SystemAudioCaptureService.stop(appContext)
                _uiState.update {
                    it.copy(
                        processingState = ProcessingState.ERROR,
                        statusMessage = "خطا در تبدیل صدای سیستم",
                        errorMessage = e.localizedMessage ?: "خطا در ارتباط با API جمنای.",
                        liveStreamingChunk = "",
                        micAmplitude = 0f
                    )
                }
            } finally {
                revealJob.cancel()
                collectorJob.cancel()
                systemAmpJob?.cancel()
                systemStateJob?.cancel()
            }
        }
    }

    fun stopProcessing(gracefulStop: Boolean = false) {
        if (gracefulStop && _uiState.value.processingState == ProcessingState.RECORDING) {
            SystemAudioCaptureService.stop(getApplication())
            SystemAudioBridge.updateState(SystemCaptureState.StoppedBySystem)
            _uiState.update {
                it.copy(
                    micAmplitude = 0f,
                    statusMessage = "در حال تکمیل آخرین کلمات..."
                )
            }
            return
        }

        SystemAudioCaptureService.stop(getApplication())
        systemAmpJob?.cancel()
        systemStateJob?.cancel()
        activeSessionJob?.cancel()
        activeSessionJob = null

        _uiState.update { state ->
            val merged = mergeTranscript(state.committedTranscript, state.liveStreamingChunk)
            state.copy(
                processingState = ProcessingState.IDLE,
                statusMessage = "متوقف شد",
                committedTranscript = merged,
                liveStreamingChunk = "",
                micAmplitude = 0f
            )
        }
    }

    private fun mergeTranscript(existing: String, addition: String): String {
        val cleanAddition = addition.trim()
        if (cleanAddition.isEmpty()) return existing
        if (existing.isBlank()) return cleanAddition

        if (preferences.value.dualLanguageOutput) {
            return "$existing\n\n$cleanAddition"
        }

        val trimmedEnd = existing.trimEnd()
        val lastNewlineIdx = trimmedEnd.lastIndexOf('\n')
        val currentLineLen = trimmedEnd.length - (if (lastNewlineIdx >= 0) lastNewlineIdx + 1 else 0)
        val endsSentence = trimmedEnd.endsWith('.') ||
            trimmedEnd.endsWith('!') ||
            trimmedEnd.endsWith('?') ||
            trimmedEnd.endsWith('؟')

        val separator = if (endsSentence && currentLineLen > 160) "\n" else " "
        return "$trimmedEnd$separator$cleanAddition"
    }

    fun clearTranscript() {
        _uiState.update {
            it.copy(
                committedTranscript = "",
                liveStreamingChunk = "",
                errorMessage = null,
                statusMessage = if (it.isBusy) it.statusMessage else "آماده شنود صدای سیستم",
                chunkProgressLabel = ""
            )
        }
    }

    fun dismissError() {
        _uiState.update {
            it.copy(
                errorMessage = null,
                processingState = if (it.processingState == ProcessingState.ERROR) {
                    ProcessingState.IDLE
                } else {
                    it.processingState
                },
                statusMessage = if (it.processingState == ProcessingState.ERROR) "آماده شنود صدای سیستم" else it.statusMessage
            )
        }
    }

    fun showFeedback(message: String) {
        _uiState.update { it.copy(toastFeedback = message) }
    }

    fun consumeFeedback() {
        _uiState.update { it.copy(toastFeedback = null) }
    }

    fun setTheme(themeId: AppThemeId) = viewModelScope.launch { prefsRepo.setTheme(themeId) }
    fun setSourceLanguage(code: String) = viewModelScope.launch { prefsRepo.setSourceLanguage(code) }
    fun setTargetLanguage(code: String) = viewModelScope.launch { prefsRepo.setTargetLanguage(code) }
    fun setSlowInternetMode(enabled: Boolean) = viewModelScope.launch { prefsRepo.setSlowInternetMode(enabled) }
    fun setContinuousAppendMode(enabled: Boolean) = viewModelScope.launch { prefsRepo.setContinuousAppendMode(enabled) }
    fun setAutoScroll(enabled: Boolean) = viewModelScope.launch { prefsRepo.setAutoScroll(enabled) }
    fun setDualLanguageOutput(enabled: Boolean) = viewModelScope.launch { prefsRepo.setDualLanguageOutput(enabled) }
    fun setTextScalePercent(percent: Int) = viewModelScope.launch { prefsRepo.setTextScalePercent(percent) }
    fun setChunkDurationMs(durationMs: Int) = viewModelScope.launch { prefsRepo.setChunkDurationMs(durationMs) }

    override fun onCleared() {
        super.onCleared()
        SystemAudioCaptureService.stop(getApplication())
        systemAmpJob?.cancel()
        systemStateJob?.cancel()
        activeSessionJob?.cancel()
    }
}
