package com.example.audio

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.sqrt

object WavEncoder {

    /**
     * Wraps 16-bit signed little-endian mono PCM bytes with a standard 44-byte WAV header.
     */
    fun encodeMonoPcm16ToWav(pcmData: ByteArray, sampleRate: Int): ByteArray {
        val totalDataLen = pcmData.size + 36
        val byteRate = sampleRate * 2 // 16-bit mono = 2 bytes per sample

        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
        header.put("RIFF".toByteArray(Charsets.US_ASCII))
        header.putInt(totalDataLen)
        header.put("WAVE".toByteArray(Charsets.US_ASCII))
        header.put("fmt ".toByteArray(Charsets.US_ASCII))
        header.putInt(16)
        header.putShort(1) // PCM
        header.putShort(1) // Mono
        header.putInt(sampleRate)
        header.putInt(byteRate)
        header.putShort(2) // BlockAlign
        header.putShort(16) // BitsPerSample
        header.put("data".toByteArray(Charsets.US_ASCII))
        header.putInt(pcmData.size)

        val out = ByteArrayOutputStream(44 + pcmData.size)
        out.write(header.array())
        out.write(pcmData)
        return out.toByteArray()
    }

    /**
     * Computes normalized RMS amplitude in [0f, 1f] for 16-bit little-endian PCM.
     */
    fun computeNormalizedRms(pcmBytes: ByteArray, length: Int = pcmBytes.size): Float {
        if (length < 2) return 0f
        val sampleCount = length / 2
        if (sampleCount == 0) return 0f
        var sumSquares = 0.0
        var i = 0
        while (i + 1 < length) {
            val lo = pcmBytes[i].toInt() and 0xFF
            val hi = pcmBytes[i + 1].toInt()
            val sample = (hi shl 8) or lo
            val normalized = sample / 32768.0
            sumSquares += normalized * normalized
            i += 2
        }
        val rms = sqrt(sumSquares / sampleCount)
        return rms.toFloat().coerceIn(0f, 1f)
    }

    /**
     * Mixes N-channel 16-bit PCM down to mono and resamples via linear interpolation to targetSampleRate.
     */
    fun downmixAndResamplePcm16(
        inputBytes: ByteArray,
        inputSampleRate: Int,
        channelCount: Int,
        targetSampleRate: Int
    ): ByteArray {
        val safeChannels = channelCount.coerceAtLeast(1)
        val bytesPerFrame = safeChannels * 2
        val frameCount = inputBytes.size / bytesPerFrame
        if (frameCount <= 0) return ByteArray(0)

        val buf = ByteBuffer.wrap(inputBytes).order(ByteOrder.LITTLE_ENDIAN)
        val monoSamples = ShortArray(frameCount)
        for (f in 0 until frameCount) {
            var sum = 0
            for (c in 0 until safeChannels) {
                sum += buf.short.toInt()
            }
            monoSamples[f] = (sum / safeChannels).coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
        }

        if (inputSampleRate == targetSampleRate || inputSampleRate <= 0) {
            val out = ByteBuffer.allocate(frameCount * 2).order(ByteOrder.LITTLE_ENDIAN)
            for (s in monoSamples) out.putShort(s)
            return out.array()
        }

        val ratio = inputSampleRate.toDouble() / targetSampleRate.toDouble()
        val outFrames = ((frameCount - 1) / ratio).toInt().coerceAtLeast(1)
        val out = ByteBuffer.allocate(outFrames * 2).order(ByteOrder.LITTLE_ENDIAN)
        for (i in 0 until outFrames) {
            val srcPos = i * ratio
            val idx0 = srcPos.toInt().coerceIn(0, frameCount - 1)
            val idx1 = (idx0 + 1).coerceIn(0, frameCount - 1)
            val frac = srcPos - idx0
            val sample = monoSamples[idx0] * (1.0 - frac) + monoSamples[idx1] * frac
            out.putShort(sample.toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort())
        }
        return out.array()
    }
}

/**
 * Ultra-low-latency PCM chunk accumulator that flushes WAV chunks either:
 * 1) On a natural ~150ms speech dip/pause once >= 450ms of active speech is buffered (adapting to background noise), OR
 * 2) At the hard cap [maxChunkMs] (default ~1100ms) so continuous speech translates immediately word-by-word.
 */
class AdaptiveChunkAccumulator(
    private val sampleRate: Int,
    maxChunkMs: Int = 1100,
    minFlushMs: Int = 450,
    pauseMs: Int = 150,
    private val speechRmsThreshold: Float = 0.0045f
) {
    private val bytesPerSecond = sampleRate * 2
    private val minFlushBytes = ((bytesPerSecond * minFlushMs) / 1000).coerceAtLeast(1600)
    private val maxChunkBytes = ((bytesPerSecond * maxChunkMs.coerceIn(700, 4000)) / 1000).coerceAtLeast(minFlushBytes)
    private val pauseThresholdBytes = ((bytesPerSecond * pauseMs) / 1000).coerceAtLeast(640)

    private val buffer = ByteArrayOutputStream()
    private var hadSpeechInBuffer = false
    private var trailingDipBytes = 0
    private var recentPeakRms = 0f
    private var ambientFloorRms = speechRmsThreshold

    fun feed(pcmBytes: ByteArray, length: Int, rms: Float): ByteArray? {
        if (length <= 0) return null

        // Track rolling ambient floor and recent vocal peak to detect word dips even over background music
        ambientFloorRms = if (rms < ambientFloorRms) {
            ambientFloorRms * 0.85f + rms * 0.15f
        } else {
            ambientFloorRms * 0.99f + rms * 0.01f
        }.coerceIn(0.001f, 0.05f)

        recentPeakRms = maxOf(rms, recentPeakRms * 0.93f)

        val activeThreshold = maxOf(speechRmsThreshold, ambientFloorRms * 1.4f)
        val dipThreshold = maxOf(speechRmsThreshold, recentPeakRms * 0.22f)

        if (rms >= activeThreshold) {
            hadSpeechInBuffer = true
            trailingDipBytes = 0
        } else if (rms < dipThreshold) {
            trailingDipBytes += length
        }

        // Discard pure leading silence beyond ~350ms so silent playback doesn't accumulate dead air
        if (!hadSpeechInBuffer && buffer.size() > (bytesPerSecond * 350) / 1000) {
            buffer.reset()
        }

        buffer.write(pcmBytes, 0, length)

        val currentSize = buffer.size()
        val dipDetected = hadSpeechInBuffer &&
            currentSize >= minFlushBytes &&
            trailingDipBytes >= pauseThresholdBytes
        val hardCapReached = currentSize >= maxChunkBytes

        if (dipDetected || hardCapReached) {
            return flushIfSpoken()
        }
        return null
    }

    fun flushTail(): ByteArray? {
        val currentSize = buffer.size()
        if (currentSize < bytesPerSecond / 4 || !hadSpeechInBuffer) {
            reset()
            return null
        }
        return flushIfSpoken()
    }

    private fun flushIfSpoken(): ByteArray? {
        val pcm = buffer.toByteArray()
        val spoken = hadSpeechInBuffer
        reset()
        return if (spoken && pcm.isNotEmpty()) {
            WavEncoder.encodeMonoPcm16ToWav(pcm, sampleRate)
        } else {
            null
        }
    }

    private fun reset() {
        buffer.reset()
        hadSpeechInBuffer = false
        trailingDipBytes = 0
        recentPeakRms *= 0.5f
    }
}
