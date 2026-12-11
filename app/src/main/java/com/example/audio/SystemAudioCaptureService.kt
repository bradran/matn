package com.example.audio

import android.annotation.SuppressLint
import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioPlaybackCaptureConfiguration
import android.media.AudioRecord
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.annotation.RequiresApi
import androidx.core.app.NotificationCompat
import com.example.MainActivity
import com.example.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.ByteArrayOutputStream

private const val TAG = "SystemAudioService"
private const val CHANNEL_ID = "avanevis_system_audio"
private const val NOTIFICATION_ID = 4102
private const val ACTION_STOP_CAPTURE = "com.example.audio.STOP_SYSTEM_CAPTURE"
private const val EXTRA_RESULT_CODE = "extra_result_code"
private const val EXTRA_PROJECTION_DATA = "extra_projection_data"
private const val EXTRA_SAMPLE_RATE = "extra_sample_rate"
private const val EXTRA_CHUNK_MS = "extra_chunk_ms"
private const val SILENCE_RMS_THRESHOLD = 0.0045f

class SystemAudioCaptureService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var captureJob: Job? = null
    private var mediaProjection: MediaProjection? = null
    private var projectionCallback: MediaProjection.Callback? = null

    companion object {
        fun startIntent(
            context: Context,
            resultCode: Int,
            data: Intent,
            sampleRate: Int,
            chunkDurationMs: Int
        ): Intent = Intent(context, SystemAudioCaptureService::class.java).apply {
            putExtra(EXTRA_RESULT_CODE, resultCode)
            putExtra(EXTRA_PROJECTION_DATA, data)
            putExtra(EXTRA_SAMPLE_RATE, sampleRate)
            putExtra(EXTRA_CHUNK_MS, chunkDurationMs)
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, SystemAudioCaptureService::class.java))
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP_CAPTURE) {
            stopCaptureAndSelf(bySystem = true)
            return START_NOT_STICKY
        }

        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            SystemAudioBridge.updateState(
                SystemCaptureState.Error("ضبط صدای داخلی سیستم نیازمند اندروید ۱۰ یا بالاتر است.")
            )
            stopSelf()
            return START_NOT_STICKY
        }

        ensureNotificationChannel()
        val notification = buildNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }

        val resultCode = intent?.getIntExtra(EXTRA_RESULT_CODE, Activity.RESULT_CANCELED)
            ?: Activity.RESULT_CANCELED
        val projectionData: Intent? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent?.getParcelableExtra(EXTRA_PROJECTION_DATA, Intent::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent?.getParcelableExtra(EXTRA_PROJECTION_DATA)
        }

        if (resultCode != Activity.RESULT_OK || projectionData == null) {
            SystemAudioBridge.updateState(
                SystemCaptureState.Error("مجوز ضبط صدای سیستم تایید نشد.")
            )
            stopSelf()
            return START_NOT_STICKY
        }

        val sampleRate = intent?.getIntExtra(EXTRA_SAMPLE_RATE, 8000) ?: 8000
        val chunkDurationMs = intent?.getIntExtra(EXTRA_CHUNK_MS, 1100) ?: 1100

        startPlaybackCapture(
            resultCode = resultCode,
            projectionData = projectionData,
            sampleRate = sampleRate,
            chunkDurationMs = chunkDurationMs
        )

        return START_NOT_STICKY
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    @SuppressLint("MissingPermission")
    private fun startPlaybackCapture(
        resultCode: Int,
        projectionData: Intent,
        sampleRate: Int,
        chunkDurationMs: Int
    ) {
        captureJob?.cancel()
        runCatching {
            projectionCallback?.let { cb -> mediaProjection?.unregisterCallback(cb) }
            mediaProjection?.stop()
        }

        val projectionManager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        val projection = projectionManager.getMediaProjection(resultCode, projectionData)
        if (projection == null) {
            SystemAudioBridge.updateState(
                SystemCaptureState.Error("امکان راه‌اندازی MediaProjection وجود نداشت.")
            )
            stopSelf()
            return
        }

        val callback = object : MediaProjection.Callback() {
            override fun onStop() {
                Log.d(TAG, "MediaProjection stopped by system")
                stopCaptureAndSelf(bySystem = true)
            }
        }
        projection.registerCallback(callback, null)
        mediaProjection = projection
        projectionCallback = callback

        SystemAudioBridge.updateState(SystemCaptureState.Running)

        captureJob = serviceScope.launch {
            var audioRecord: AudioRecord? = null
            val accumulator = AdaptiveChunkAccumulator(
                sampleRate = sampleRate,
                maxChunkMs = chunkDurationMs,
                speechRmsThreshold = SILENCE_RMS_THRESHOLD
            )

            try {
                val captureConfig = AudioPlaybackCaptureConfiguration.Builder(projection)
                    .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
                    .addMatchingUsage(AudioAttributes.USAGE_GAME)
                    .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN)
                    .build()

                val minBuffer = AudioRecord.getMinBufferSize(
                    sampleRate,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT
                ).coerceAtLeast(sampleRate / 4)

                // ~70ms frame reads for instant vocal-dip detection & low capture latency
                val frameReadSize = (((sampleRate * 2) / 14).coerceAtLeast(minBuffer / 2)) and 1.inv()

                audioRecord = AudioRecord.Builder()
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(sampleRate)
                            .setChannelMask(AudioFormat.CHANNEL_IN_MONO)
                            .build()
                    )
                    .setBufferSizeInBytes(maxOf(minBuffer * 2, frameReadSize * 3))
                    .setAudioPlaybackCaptureConfig(captureConfig)
                    .build()

                if (audioRecord.state != AudioRecord.STATE_INITIALIZED) {
                    throw IllegalStateException("ضبط صدای سیستم مقداردهی اولیه نشد.")
                }

                val readBuffer = ByteArray(frameReadSize)

                audioRecord.startRecording()
                while (isActive) {
                    val readCount = audioRecord.read(readBuffer, 0, readBuffer.size)
                    if (readCount > 0) {
                        val rms = WavEncoder.computeNormalizedRms(readBuffer, readCount)
                        SystemAudioBridge.updateAmplitude((rms * 5.5f).coerceIn(0f, 1f))
                        accumulator.feed(readBuffer, readCount, rms)?.let { wavChunk ->
                            SystemAudioBridge.emitChunk(wavChunk)
                        }
                    }
                }
            } catch (e: Exception) {
                if (isActive) {
                    Log.e(TAG, "System audio capture failed", e)
                    SystemAudioBridge.updateState(
                        SystemCaptureState.Error(
                            e.localizedMessage ?: "خطا در ضبط صدای برنامه‌های سیستم."
                        )
                    )
                }
            } finally {
                runCatching { audioRecord?.stop() }
                runCatching { audioRecord?.release() }
                SystemAudioBridge.updateAmplitude(0f)

                accumulator.flushTail()?.let { tailChunk ->
                    runCatching { SystemAudioBridge.emitChunk(tailChunk) }
                }
            }
        }
    }

    private fun stopCaptureAndSelf(bySystem: Boolean) {
        captureJob?.cancel()
        captureJob = null
        runCatching {
            projectionCallback?.let { cb -> mediaProjection?.unregisterCallback(cb) }
            mediaProjection?.stop()
        }
        mediaProjection = null
        projectionCallback = null
        SystemAudioBridge.updateAmplitude(0f)
        if (bySystem && SystemAudioBridge.state.value is SystemCaptureState.Running) {
            SystemAudioBridge.updateState(SystemCaptureState.StoppedBySystem)
        } else if (!bySystem) {
            SystemAudioBridge.updateState(SystemCaptureState.Idle)
        }
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = getSystemService(NotificationManager::class.java)
            val channel = NotificationChannel(
                CHANNEL_ID,
                "ضبط صدای برنامه‌های سیستم",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "نمایش وضعیت شنود صدای برنامه‌های در حال پخش برای تبدیل به متن"
            }
            manager.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(): Notification {
        val openAppIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP
            },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val stopIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, SystemAudioCaptureService::class.java).apply {
                action = ACTION_STOP_CAPTURE
            },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle(getString(R.string.app_name))
            .setContentText("در حال دریافت صدای برنامه‌های سیستم و تبدیل به متن...")
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setOngoing(true)
            .setContentIntent(openAppIntent)
            .addAction(0, "توقف", stopIntent)
            .build()
    }

    override fun onDestroy() {
        captureJob?.cancel()
        runCatching {
            projectionCallback?.let { cb -> mediaProjection?.unregisterCallback(cb) }
            mediaProjection?.stop()
        }
        SystemAudioBridge.updateAmplitude(0f)
        if (SystemAudioBridge.state.value is SystemCaptureState.Running) {
            SystemAudioBridge.updateState(SystemCaptureState.Idle)
        }
        serviceScope.cancel()
        super.onDestroy()
    }
}
