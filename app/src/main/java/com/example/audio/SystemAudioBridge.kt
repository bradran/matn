package com.example.audio

import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow

sealed interface SystemCaptureState {
    data object Idle : SystemCaptureState
    data object Running : SystemCaptureState
    data object StoppedBySystem : SystemCaptureState
    data class Error(val message: String) : SystemCaptureState
}

object SystemAudioBridge {
    private val _audioChunks = MutableSharedFlow<ByteArray>(
        replay = 0,
        extraBufferCapacity = 64,
        onBufferOverflow = BufferOverflow.SUSPEND
    )
    val audioChunks: SharedFlow<ByteArray> = _audioChunks.asSharedFlow()

    private val _amplitude = MutableStateFlow(0f)
    val amplitude: StateFlow<Float> = _amplitude.asStateFlow()

    private val _state = MutableStateFlow<SystemCaptureState>(SystemCaptureState.Idle)
    val state: StateFlow<SystemCaptureState> = _state.asStateFlow()

    suspend fun emitChunk(wavBytes: ByteArray) {
        _audioChunks.emit(wavBytes)
    }

    fun updateAmplitude(value: Float) {
        _amplitude.value = value
    }

    fun updateState(newState: SystemCaptureState) {
        _state.value = newState
    }
}
