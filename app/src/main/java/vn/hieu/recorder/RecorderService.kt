package vn.hieu.recorder

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Environment
import android.os.IBinder
import android.provider.MediaStore
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleService
import androidx.camera.core.CameraSelector
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.video.AudioSpec
import androidx.camera.video.FallbackStrategy
import androidx.camera.video.MediaSpec
import androidx.camera.video.Quality
import androidx.camera.video.QualitySelector
import androidx.camera.video.Recorder
import androidx.camera.video.VideoCapture
import androidx.camera.video.VideoRecordEvent
import androidx.camera.video.VideoSpec
import androidx.camera.video.FileOutputOptions
import androidx.camera.video.Recording
import java.io.File
import java.util.concurrent.Executor
import java.util.concurrent.Executors

class RecorderService : LifecycleService() {
    companion object {
        const val ACTION_START = "vn.hieu.recorder.START"
        const val ACTION_STOP = "vn.hieu.recorder.STOP"
        private const val CHANNEL_ID = "hieu_recorder_active"
        private const val NOTIFICATION_ID = 4401
        private const val RETENTION_DAYS = 30L
        private const val TARGET_BITRATE = 600_000 // 480p low: about 0.6 Mbps
    }

    private val executor: Executor = Executors.newSingleThreadExecutor()
    private var cameraProvider: ProcessCameraProvider? = null
    private var activeRecording: Recording? = null
    private var isStarting = false

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        when (intent?.action) {
            ACTION_STOP -> stopRecording()
            ACTION_START, null -> {
                startForeground(NOTIFICATION_ID, buildNotification("Đang chuẩn bị camera và microphone"))
                if (!isStarting && activeRecording == null) startCameraRecording()
            }
        }
        return START_NOT_STICKY
    }

    private fun startCameraRecording() {
        isStarting = true
        cleanOldMedia()
        val providerFuture = ProcessCameraProvider.getInstance(this)
        providerFuture.addListener({
            try {
                val provider = providerFuture.get()
                cameraProvider = provider
                val selector = CameraSelector.DEFAULT_FRONT_CAMERA
                val cameraInfo = selector.filter(provider.availableCameraInfos).firstOrNull()
                    ?: throw IllegalStateException("Không tìm thấy camera trước")

                // Ưu tiên SD/480p; nếu không có, chọn mức có diện tích ảnh gần 640x480 nhất.
                val supported = QualitySelector.getSupportedQualities(cameraInfo)
                if (supported.isEmpty()) throw IllegalStateException("Camera không có chất lượng video được hỗ trợ")
                val preferred = when {
                    Quality.SD in supported -> Quality.SD
                    Quality.LOWEST in supported -> Quality.LOWEST
                    Quality.HD in supported -> Quality.HD
                    else -> supported.first()
                }
                val selectorQuality = QualitySelector.from(
                    preferred,
                    FallbackStrategy.lowerQualityOrHigherThan(preferred)
                )

                val videoSpec = VideoSpec.Builder()
                    .setFrameRate(30)
                    .setBitrate(TARGET_BITRATE)
                    .build()
                val audioSpec = AudioSpec.Builder().setBitrate(64_000).build()
                val mediaSpec = MediaSpec.Builder()
                    .setVideoSpec(videoSpec)
                    .setAudioSpec(audioSpec)
                    .build()

                val recorder = Recorder.Builder()
                    .setQualitySelector(selectorQuality)
                    .setMediaSpec(mediaSpec)
                    .build()
                val videoCapture = VideoCapture.withOutput(recorder)
                provider.unbindAll()
                provider.bindToLifecycle(this, selector, videoCapture)

                val output = createOutputOptions()
                activeRecording = recorder.prepareRecording(this, output)
                    .withAudioEnabled()
                    .start(ContextCompatExecutor(this), { event ->
                        when (event) {
                            is VideoRecordEvent.Start -> updateNotification("ĐANG GHI · Camera trước · 480p/30 FPS mục tiêu")
                            is VideoRecordEvent.Finalize -> {
                                activeRecording = null
                                if (event.hasError()) updateNotification("Ghi lỗi (${event.error}); chạm Dừng để đóng")
                                else updateNotification("Đã lưu video. Chạm Dừng để thoát chế độ ghi.")
                                cleanOldMedia()
                            }
                        }
                    })
            } catch (e: Exception) {
                updateNotification("Không thể bắt đầu: ${e.message ?: "lỗi camera"}")
                stopSelf()
            } finally {
                isStarting = false
            }
        }, ContextCompat.getMainExecutor(this))
    }

    private fun qualityPixels(q: Quality): Int = when (q) {
        Quality.UHD -> 3840 * 2160
        Quality.FHD -> 1920 * 1080
        Quality.HD -> 1280 * 720
        Quality.SD -> 640 * 480
        else -> 320 * 240
    }

    private fun createOutputOptions(): androidx.camera.video.OutputOptions {
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, "HieuRecorder_${System.currentTimeMillis()}.mp4")
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            if (Build.VERSION.SDK_INT >= 29) put(MediaStore.Video.Media.RELATIVE_PATH, "Movies/HieuRecorder")
        }
        return androidx.camera.video.MediaStoreOutputOptions.Builder(
            contentResolver, MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        ).setContentValues(values).build()
    }

    private fun cleanOldMedia() {
        // Xóa video của ứng dụng cũ hơn 30 ngày trong thư mục Movies/HieuRecorder.
        if (Build.VERSION.SDK_INT < 29) return
        val cutoffSeconds = (System.currentTimeMillis() / 1000L) - RETENTION_DAYS * 24 * 60 * 60
        val collection = MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        val projection = arrayOf(MediaStore.Video.Media._ID, MediaStore.Video.Media.DATE_ADDED, MediaStore.Video.Media.RELATIVE_PATH)
        val selection = "${MediaStore.Video.Media.RELATIVE_PATH} = ? AND ${MediaStore.Video.Media.DATE_ADDED} < ?"
        val args = arrayOf("Movies/HieuRecorder/", cutoffSeconds.toString())
        contentResolver.query(collection, projection, selection, args, "${MediaStore.Video.Media.DATE_ADDED} ASC")?.use { cursor ->
            val idCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media._ID)
            while (cursor.moveToNext()) {
                val uri = android.content.ContentUris.withAppendedId(collection, cursor.getLong(idCol))
                try { contentResolver.delete(uri, null, null) } catch (_: Exception) { }
            }
        }
    }

    private fun stopRecording() {
        activeRecording?.stop()
        activeRecording = null
        cameraProvider?.unbindAll()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            val channel = NotificationChannel(CHANNEL_ID, "Hieu Recorder đang ghi", NotificationManager.IMPORTANCE_LOW)
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    private fun buildNotification(message: String): Notification {
        val stopIntent = PendingIntent.getService(
            this, 2, Intent(this, RecorderService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val openIntent = PendingIntent.getActivity(
            this, 1, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.presence_video_online)
            .setContentTitle("Hieu Recorder")
            .setContentText(message)
            .setContentIntent(openIntent)
            .setOngoing(true)
            .addAction(android.R.drawable.ic_media_pause, "DỪNG GHI", stopIntent)
            .build()
    }

    private fun updateNotification(message: String) {
        getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, buildNotification(message))
    }

    override fun onBind(intent: Intent): IBinder? = super.onBind(intent)

    override fun onDestroy() {
        activeRecording?.stop()
        cameraProvider?.unbindAll()
        (executor as? java.util.concurrent.ExecutorService)?.shutdown()
        super.onDestroy()
    }

    private class ContextCompatExecutor(context: Context) : Executor {
        private val main = androidx.core.content.ContextCompat.getMainExecutor(context)
        override fun execute(command: Runnable) = main.execute(command)
    }
}
