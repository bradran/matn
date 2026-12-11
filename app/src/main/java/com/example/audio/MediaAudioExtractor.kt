package com.example.audio

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import java.io.ByteArrayOutputStream
import kotlin.math.ceil

private const val TAG = "MediaAudioExtractor"
private const val MAX_DIRECT_AUDIO_BYTES = 14 * 1024 * 1024

data class ExtractedAudioChunk(
    val bytes: ByteArray,
    val mimeType: String,
    val chunkIndex: Int,
    val estimatedTotalChunks: Int
)

class MediaAudioExtractor(private val context: Context) {

    fun extractChunks(
        uri: Uri,
        targetSampleRate: Int,
        chunkDurationSeconds: Int,
        isKnownAudioOnly: Boolean,
        fallbackMimeType: String?
    ): Flow<ExtractedAudioChunk> = flow {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null

        try {
            extractor.setDataSource(context, uri, null)

            var audioTrackIndex = -1
            var audioFormat: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val format = extractor.getTrackFormat(i)
                val mime = format.getString(MediaFormat.KEY_MIME).orEmpty()
                if (mime.startsWith("audio/")) {
                    audioTrackIndex = i
                    audioFormat = format
                    break
                }
            }

            if (audioTrackIndex == -1 || audioFormat == null) {
                throw IllegalStateException("هیچ ترک صوتی در این فایل پیدا نشد.")
            }

            extractor.selectTrack(audioTrackIndex)
            val mime = audioFormat.getString(MediaFormat.KEY_MIME).orEmpty()
            val durationUs = if (audioFormat.containsKey(MediaFormat.KEY_DURATION)) {
                audioFormat.getLong(MediaFormat.KEY_DURATION)
            } else {
                0L
            }
            val durationSeconds = (durationUs / 1_000_000.0).coerceAtLeast(1.0)
            val estimatedTotal = ceil(durationSeconds / chunkDurationSeconds).toInt().coerceAtLeast(1)

            var inputSampleRate = if (audioFormat.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                audioFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            } else {
                44100
            }
            var channelCount = if (audioFormat.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                audioFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            } else {
                1
            }

            codec = MediaCodec.createDecoderByType(mime)
            codec.configure(audioFormat, null, null, 0)
            codec.start()

            val bufferInfo = MediaCodec.BufferInfo()
            val pcmBuffer = ByteArrayOutputStream()
            val targetChunkPcmBytes = targetSampleRate * 2 * chunkDurationSeconds.coerceIn(3, 20)
            var chunkIndex = 0
            var inputDone = false
            var outputDone = false

            while (!outputDone) {
                currentCoroutineContext().ensureActive()

                if (!inputDone) {
                    val inputIndex = codec.dequeueInputBuffer(10_000L)
                    if (inputIndex >= 0) {
                        val inputBuffer = codec.getInputBuffer(inputIndex)
                        if (inputBuffer != null) {
                            val sampleSize = extractor.readSampleData(inputBuffer, 0)
                            if (sampleSize < 0) {
                                codec.queueInputBuffer(
                                    inputIndex,
                                    0,
                                    0,
                                    0L,
                                    MediaCodec.BUFFER_FLAG_END_OF_STREAM
                                )
                                inputDone = true
                            } else {
                                codec.queueInputBuffer(
                                    inputIndex,
                                    0,
                                    sampleSize,
                                    extractor.sampleTime,
                                    0
                                )
                                extractor.advance()
                            }
                        }
                    }
                }

                val outputIndex = codec.dequeueOutputBuffer(bufferInfo, 10_000L)
                when {
                    outputIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val outFormat = codec.outputFormat
                        if (outFormat.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                            inputSampleRate = outFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                        }
                        if (outFormat.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                            channelCount = outFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                        }
                    }
                    outputIndex >= 0 -> {
                        val outBuffer = codec.getOutputBuffer(outputIndex)
                        if (outBuffer != null && bufferInfo.size > 0) {
                            val rawChunk = ByteArray(bufferInfo.size)
                            outBuffer.position(bufferInfo.offset)
                            outBuffer.get(rawChunk)
                            outBuffer.clear()

                            val resampled = WavEncoder.downmixAndResamplePcm16(
                                inputBytes = rawChunk,
                                inputSampleRate = inputSampleRate,
                                channelCount = channelCount,
                                targetSampleRate = targetSampleRate
                            )
                            pcmBuffer.write(resampled)

                            if (pcmBuffer.size() >= targetChunkPcmBytes) {
                                val pcmBytes = pcmBuffer.toByteArray()
                                pcmBuffer.reset()
                                val rms = WavEncoder.computeNormalizedRms(pcmBytes)
                                chunkIndex++
                                if (rms >= 0.004f) {
                                    emit(
                                        ExtractedAudioChunk(
                                            bytes = WavEncoder.encodeMonoPcm16ToWav(pcmBytes, targetSampleRate),
                                            mimeType = "audio/wav",
                                            chunkIndex = chunkIndex,
                                            estimatedTotalChunks = maxOf(estimatedTotal, chunkIndex)
                                        )
                                    )
                                }
                            }
                        }
                        codec.releaseOutputBuffer(outputIndex, false)
                        if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                            outputDone = true
                        }
                    }
                }
            }

            val tailPcm = pcmBuffer.toByteArray()
            if (tailPcm.isNotEmpty() && WavEncoder.computeNormalizedRms(tailPcm) >= 0.003f) {
                chunkIndex++
                emit(
                    ExtractedAudioChunk(
                        bytes = WavEncoder.encodeMonoPcm16ToWav(tailPcm, targetSampleRate),
                        mimeType = "audio/wav",
                        chunkIndex = chunkIndex,
                        estimatedTotalChunks = maxOf(estimatedTotal, chunkIndex)
                    )
                )
            }

            if (chunkIndex == 0 && isKnownAudioOnly) {
                emitDirectAudioFallback(uri, fallbackMimeType)?.let { emit(it) }
            }
        } catch (e: Exception) {
            Log.w(TAG, "MediaCodec audio extraction failed; checking direct audio fallback", e)
            if (isKnownAudioOnly) {
                val fallback = emitDirectAudioFallback(uri, fallbackMimeType)
                if (fallback != null) {
                    emit(fallback)
                    return@flow
                }
            }
            throw e
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            runCatching { extractor.release() }
        }
    }.flowOn(Dispatchers.IO)

    private fun emitDirectAudioFallback(uri: Uri, fallbackMimeType: String?): ExtractedAudioChunk? {
        val bytes = context.contentResolver.openInputStream(uri)?.use { stream ->
            val out = ByteArrayOutputStream()
            val buf = ByteArray(16 * 1024)
            var total = 0
            while (true) {
                val read = stream.read(buf)
                if (read <= 0) break
                total += read
                if (total > MAX_DIRECT_AUDIO_BYTES) {
                    return@use null
                }
                out.write(buf, 0, read)
            }
            out.toByteArray()
        } ?: return null

        val mime = fallbackMimeType?.takeIf { it.startsWith("audio/") } ?: "audio/mp4"
        return ExtractedAudioChunk(
            bytes = bytes,
            mimeType = mime,
            chunkIndex = 1,
            estimatedTotalChunks = 1
        )
    }
}
