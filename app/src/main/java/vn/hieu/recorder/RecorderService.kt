
package vn.hieu.recorder

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ContentValues
import android.content.Intent
import android.os.Build
import android.os.IBinder
import android.provider.MediaStore
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleService
import androidx.camera.core.CameraSelector
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.video.FallbackStrategy
import androidx.camera.video.MediaStoreOutputOptions
import androidx.camera.video.OutputOptions
import androidx.camera.video.Quality
import androidx.camera.video.QualitySelector
import androidx.camera.video.Recorder
import androidx.camera.video.VideoCapture
import androidx.camera.video.VideoRecordEvent
import androidx.camera.video.Recording

class RecorderService : LifecycleService() {

    companion object {
        const val ACTION_START = "vn.hieu.recorder.START"
        const val ACTION_STOP = "vn.hieu.recorder.STOP"

        private const val CHANNEL_ID = "hieu_recorder_active"
        private const val NOTIFICATION_ID = 4401
        private const val RETENTION_DAYS = 30L

        // Bitrate video mục tiêu: 600 kbps
        private const val TARGET_BITRATE = 600_000

        // Bitrate âm thanh: 64 kbps
        private const val TARGET_AUDIO_BITRATE = 64_000
    }

    private var cameraProvider: ProcessCameraProvider? = null
    private var activeRecording: Recording? = null
    private var isStarting = false

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
    }

    override fun onStartCommand(
        intent: Intent?,
        flags: Int,
        startId: Int
    ): Int {
        super.onStartCommand(intent, flags, startId)

        when (intent?.action) {
            ACTION_STOP -> {
                stopRecording()
            }

            ACTION_START, null -> {
                startForeground(
                    NOTIFICATION_ID,
                    buildNotification(
                        "Đang chuẩn bị camera và microphone"
                    )
                )

                if (!isStarting && activeRecording == null) {
                    startCameraRecording()
                }
            }
        }

        return START_NOT_STICKY
    }

    private fun startCameraRecording() {
        isStarting = true
        cleanOldMedia()

        val providerFuture =
            ProcessCameraProvider.getInstance(this)

        providerFuture.addListener(
            {
                try {
                    val provider = providerFuture.get()
                    cameraProvider = provider

                    val cameraSelector =
                        CameraSelector.DEFAULT_FRONT_CAMERA

                    val cameraInfo = cameraSelector
                        .filter(provider.availableCameraInfos)
                        .firstOrNull()
                        ?: throw IllegalStateException(
                            "Không tìm thấy camera trước"
                        )

                    val supportedQualities =
                        QualitySelector.getSupportedQualities(
                            cameraInfo
                        )

                    if (supportedQualities.isEmpty()) {
                        throw IllegalStateException(
                            "Camera không hỗ trợ chất lượng video"
                        )
                    }

                    val preferredQuality = when {
                        Quality.SD in supportedQualities ->
                            Quality.SD

                        Quality.LOWEST in supportedQualities ->
                            Quality.LOWEST

                        Quality.HD in supportedQualities ->
                            Quality.HD

                        else ->
                            supportedQualities.first()
                    }

                    val qualitySelector = QualitySelector.from(
                        preferredQuality,
                        FallbackStrategy.lowerQualityOrHigherThan(
                            preferredQuality
                        )
                    )

                    // Cấu hình Recorder tương thích CameraX 1.4.x
                    val recorder = Recorder.Builder()
                        .setQualitySelector(qualitySelector)
                        .setTargetVideoEncodingBitRate(
                            TARGET_BITRATE
                        )
                        .setTargetAudioEncodingBitRate(
                            TARGET_AUDIO_BITRATE
                        )
                        .build()

                    val videoCapture =
                        VideoCapture.withOutput(recorder)

                    provider.unbindAll()

                    provider.bindToLifecycle(
                        this,
                        cameraSelector,
                        videoCapture
                    )

                    val outputOptions = createOutputOptions()

                    activeRecording = recorder
                        .prepareRecording(
                            this,
                            outputOptions
                        )
                        .withAudioEnabled()
                        .start(
                            ContextCompat.getMainExecutor(this)
                        ) { event ->

                            when (event) {

                                is VideoRecordEvent.Start -> {
                                    updateNotification(
                                        "ĐANG GHI · Camera trước · SD"
                                    )
                                }

                                is VideoRecordEvent.Finalize -> {
                                    activeRecording = null

                                    if (event.hasError()) {
                                        updateNotification(
                                            "Ghi lỗi (${event.error})"
                                        )
                                    } else {
                                        updateNotification(
                                            "Đã lưu video. Chạm Dừng để thoát."
                                        )
                                    }

                                    cleanOldMedia()
                                }
                            }
                        }

                } catch (e: Exception) {
                    updateNotification(
                        "Không thể bắt đầu: ${
                            e.message ?: "lỗi camera"
                        }"
                    )

                    stopSelf()

                } finally {
                    isStarting = false
                }
            },
            ContextCompat.getMainExecutor(this)
        )
    }

    private fun createOutputOptions(): OutputOptions {
        val values = ContentValues().apply {
            put(
                MediaStore.Video.Media.DISPLAY_NAME,
                "HieuRecorder_${System.currentTimeMillis()}.mp4"
            )

            put(
                MediaStore.Video.Media.MIME_TYPE,
                "video/mp4"
            )

            if (Build.VERSION.SDK_INT >= 29) {
                put(
                    MediaStore.Video.Media.RELATIVE_PATH,
                    "Movies/HieuRecorder"
                )
            }
        }

        return MediaStoreOutputOptions.Builder(
            contentResolver,
            MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        )
            .setContentValues(values)
            .build()
    }

    private fun cleanOldMedia() {
        if (Build.VERSION.SDK_INT < 29) return

        val cutoffSeconds =
            (System.currentTimeMillis() / 1000L) -
                RETENTION_DAYS * 24 * 60 * 60

        val collection =
            MediaStore.Video.Media.EXTERNAL_CONTENT_URI

        val projection = arrayOf(
            MediaStore.Video.Media._ID,
            MediaStore.Video.Media.DATE_ADDED,
            MediaStore.Video.Media.RELATIVE_PATH
        )

        val selection =
            "${MediaStore.Video.Media.RELATIVE_PATH} = ? AND " +
                "${MediaStore.Video.Media.DATE_ADDED} < ?"

        val selectionArgs = arrayOf(
            "Movies/HieuRecorder/",
            cutoffSeconds.toString()
        )

        contentResolver.query(
            collection,
            projection,
            selection,
            selectionArgs,
            "${MediaStore.Video.Media.DATE_ADDED} ASC"
        )?.use { cursor ->

            val idColumn =
                cursor.getColumnIndexOrThrow(
                    MediaStore.Video.Media._ID
                )

            while (cursor.moveToNext()) {
                val uri =
                    android.content.ContentUris.withAppendedId(
                        collection,
                        cursor.getLong(idColumn)
                    )

                try {
                    contentResolver.delete(
                        uri,
                        null,
                        null
                    )
                } catch (_: Exception) {
                    // Bỏ qua video không thể xóa
                }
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
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Hieu Recorder đang ghi",
                NotificationManager.IMPORTANCE_LOW
            )

            getSystemService(
                NotificationManager::class.java
            ).createNotificationChannel(channel)
        }
    }

    private fun buildNotification(
        message: String
    ): Notification {

        val stopIntent = PendingIntent.getService(
            this,
            2,
            Intent(
                this,
                RecorderService::class.java
            ).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or
                PendingIntent.FLAG_IMMUTABLE
        )

        val openIntent = PendingIntent.getActivity(
            this,
            1,
            Intent(
                this,
                MainActivity::class.java
            ),
            PendingIntent.FLAG_UPDATE_CURRENT or
                PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(
            this,
            CHANNEL_ID
        )
            .setSmallIcon(
                android.R.drawable.presence_video_online
            )
            .setContentTitle("Hieu Recorder")
            .setContentText(message)
            .setContentIntent(openIntent)
            .setOngoing(true)
            .addAction(
                android.R.drawable.ic_media_pause,
                "DỪNG GHI",
                stopIntent
            )
            .build()
    }

    private fun updateNotification(
        message: String
    ) {
        getSystemService(
            NotificationManager::class.java
        ).notify(
            NOTIFICATION_ID,
            buildNotification(message)
        )
    }

    override fun onBind(intent: Intent): IBinder? {
        return super.onBind(intent)
    }

    override fun onDestroy() {
        activeRecording?.stop()
        cameraProvider?.unbindAll()
        super.onDestroy()
    }
}
