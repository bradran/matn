package com.example.audio

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.isActive

class LiveAudioRecorder {

    @SuppressLint("MissingPermission")
    fun recordChunks(
        sampleRate: Int,
        chunkDurationSeconds: Int,
        onAmplitudeChanged: (Float) -> Unit
    ): Flow<ByteArray> = flow {
        val minBuffer = AudioRecord.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(sampleRate / 4)

        // Read in ~100ms frames for fast micro-pause detection
        val frameReadSize = ((sampleRate * 2) / 10).coerceAtLeast(minBuffer / 2)

        val audioRecord = AudioRecord(
            MediaRecorder.AudioSource.MIC,
            sampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
            maxOf(minBuffer * 2, frameReadSize * 4)
        )

        if (audioRecord.state != AudioRecord.STATE_INITIALIZED) {
            audioRecord.release()
            throw IllegalStateException("میکروفون دستگاه در دسترس نیست یا مقداردهی اولیه نشد.")
        }

        val readBuffer = ByteArray(frameReadSize)
        val accumulator = AdaptiveChunkAccumulator(
            sampleRate = sampleRate,
            maxChunkMs = chunkDurationSeconds * 1000,
            speechRmsThreshold = 0.007f
        )

        try {
            audioRecord.startRecording()
            while (currentCoroutineContext().isActive) {
                val readCount = audioRecord.read(readBuffer, 0, readBuffer.size)
                if (readCount > 0) {
                    val rms = WavEncoder.computeNormalizedRms(readBuffer, readCount)
                    onAmplitudeChanged((rms * 5.5f).coerceIn(0f, 1f))
                    accumulator.feed(readBuffer, readCount, rms)?.let { wavChunk ->
                        emit(wavChunk)
                    }
                }
            }
        } finally {
            runCatching { audioRecord.stop() }
            runCatching { audioRecord.release() }
            onAmplitudeChanged(0f)

            accumulator.flushTail()?.let { tailChunk ->
                emit(tailChunk)
            }
        }
    }.flowOn(Dispatchers.IO)
}
