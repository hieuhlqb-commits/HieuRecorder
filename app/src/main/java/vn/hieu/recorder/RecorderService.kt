
package vn.hieu.recorder

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ContentValues
import android.content.Intent
import android.os.Build
import android.os.IBinder
import android.os.Handler
import android.os.HandlerThread
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.location.Location
import android.location.LocationManager
import android.Manifest
import android.content.pm.PackageManager
import android.location.Geocoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import android.provider.MediaStore
import android.content.ContentUris
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleService
import androidx.camera.core.CameraSelector
import androidx.camera.core.CameraEffect
import androidx.camera.core.UseCaseGroup
import androidx.camera.effects.OverlayEffect
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.video.FallbackStrategy
import androidx.camera.video.MediaStoreOutputOptions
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
        private const val TARGET_BITRATE = 600_000
    }

    private var cameraProvider: ProcessCameraProvider? = null
    private var activeRecording: Recording? = null
    private var isStarting = false
    private var overlayEffect: OverlayEffect? = null
    private var overlayThread: HandlerThread? = null
    @Volatile private var cachedAddress: String? = null
    @Volatile private var lastGeocodeAt = 0L
    @Volatile private var lastGeocodeLat = 0.0
    @Volatile private var lastGeocodeLon = 0.0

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
            ACTION_STOP -> stopRecording()

            ACTION_START, null -> {
                startForeground(
                    NOTIFICATION_ID,
                    buildNotification("Đang chuẩn bị camera")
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
                        QualitySelector.getSupportedQualities(cameraInfo)

                    if (supportedQualities.isEmpty()) {
                        throw IllegalStateException(
                            "Camera không hỗ trợ video"
                        )
                    }

                    val preferredQuality = when {
                        Quality.SD in supportedQualities ->
                            Quality.SD

                        Quality.LOWEST in supportedQualities ->
                            Quality.LOWEST

                        else -> supportedQualities.first()
                    }

                    val qualitySelector = QualitySelector.from(
                        preferredQuality,
                        FallbackStrategy.lowerQualityOrHigherThan(
                            preferredQuality
                        )
                    )

                    val recorder = Recorder.Builder()
                        .setQualitySelector(qualitySelector)
                        .setTargetVideoEncodingBitRate(
                            TARGET_BITRATE
                        )
                        .build()

                    val videoCapture =
                        VideoCapture.withOutput(recorder)

                    provider.unbindAll()

                    val useCaseGroup = UseCaseGroup.Builder()
                        .addUseCase(videoCapture)

                    val burnOverlay = getSharedPreferences("dashcam", MODE_PRIVATE)
                        .getBoolean("burn_overlay", true)
                    if (burnOverlay) {
                        overlayThread = HandlerThread("hieu-video-overlay").apply { start() }
                        val drawHandler = Handler(overlayThread!!.looper)
                        overlayEffect = OverlayEffect(
                            CameraEffect.VIDEO_CAPTURE,
                            2,
                            drawHandler
                        ) { error ->
                            android.util.Log.e("HieuRecorder", "Video overlay error", error)
                        }.also { effect ->
                            effect.setOnDrawListener { frame ->
                                val canvas = frame.overlayCanvas
                                canvas.drawColor(Color.TRANSPARENT, android.graphics.PorterDuff.Mode.CLEAR)
                                drawVideoOverlay(canvas, frame.size.width.toFloat(), frame.size.height.toFloat())
                                true
                            }
                        }
                        useCaseGroup.addEffect(overlayEffect!!)
                    }

                    provider.bindToLifecycle(
                        this,
                        cameraSelector,
                        useCaseGroup.build()
                    )

                    val outputOptions = createOutputOptions()

                    activeRecording = recorder
                        .prepareRecording(this, outputOptions)
                        .withAudioEnabled()
                        .start(
                            ContextCompat.getMainExecutor(this),
                            { event: VideoRecordEvent ->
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
                        )

                } catch (e: Exception) {
                    updateNotification(
                        "Không thể bắt đầu: ${e.message}"
                    )
                    stopSelf()

                } finally {
                    isStarting = false
                }
            },
            ContextCompat.getMainExecutor(this)
        )
    }

    private fun drawVideoOverlay(canvas: Canvas, width: Float, height: Float) {
        val location = latestLocation()
        val date = SimpleDateFormat("dd/MM/yyyy  HH:mm:ss", Locale.getDefault()).format(Date())
        val address = location?.let { loc -> cachedStreetAddress(loc) }
        val position = when {
            location == null -> "GPS: dang lay vi tri"
            !address.isNullOrBlank() -> "Vi tri: $address"
            else -> String.format(Locale.getDefault(), "GPS: %.5f, %.5f", location.latitude, location.longitude)
        }
        val speed = if (location?.hasSpeed() == true)
            String.format(Locale.getDefault(), "Toc do: %.0f km/h", location.speed * 3.6f)
        else "Toc do: -- km/h"

        // Dat thong tin sat mep tren khung hinh, chu nho va khong ve nen.
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = (height * 0.019f).coerceIn(12f, 22f)
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            setShadowLayer(2f, 1f, 1f, Color.BLACK)
        }
        val lines = listOf("HIEU RECORDER  |  $date", position, speed)
        val lineHeight = paint.textSize * 1.28f
        val left = width * 0.025f
        val top = height * 0.025f
        lines.forEachIndexed { index, line ->
            val safeLine = if (paint.measureText(line) > width * 0.94f) {
                var shortened = line
                while (shortened.length > 8 && paint.measureText("$shortened…") > width * 0.94f) {
                    shortened = shortened.dropLast(1)
                }
                "$shortened…"
            } else line
            canvas.drawText(safeLine, left, top + paint.textSize + index * lineHeight, paint)
        }
    }

    private fun cachedStreetAddress(location: Location): String? {
        val now = System.currentTimeMillis()
        val moved = FloatArray(1)
        Location.distanceBetween(lastGeocodeLat, lastGeocodeLon, location.latitude, location.longitude, moved)
        if (now - lastGeocodeAt > 30_000L || moved[0] > 100f) {
            lastGeocodeAt = now
            lastGeocodeLat = location.latitude
            lastGeocodeLon = location.longitude
            if (Geocoder.isPresent()) {
                try {
                    @Suppress("DEPRECATION")
                    cachedAddress = Geocoder(this, Locale.getDefault())
                        .getFromLocation(location.latitude, location.longitude, 1)
                        ?.firstOrNull()?.getAddressLine(0)
                } catch (_: Exception) {
                    cachedAddress = null
                }
            }
        }
        return cachedAddress
    }

    private fun latestLocation(): Location? {
        val fine = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val coarse = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        if (!fine && !coarse) return null
        return try {
            val manager = getSystemService(LOCATION_SERVICE) as LocationManager
            listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)
                .mapNotNull { provider -> try { manager.getLastKnownLocation(provider) } catch (_: Exception) { null } }
                .maxByOrNull { it.time }
        } catch (_: Exception) { null }
    }

    private fun createOutputOptions(): MediaStoreOutputOptions {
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

        val selection =
            "${MediaStore.Video.Media.RELATIVE_PATH} = ? AND " +
                "${MediaStore.Video.Media.DATE_ADDED} < ?"

        val selectionArgs = arrayOf(
            "Movies/HieuRecorder/",
            cutoffSeconds.toString()
        )

        contentResolver.query(
            collection,
            arrayOf(MediaStore.Video.Media._ID),
            selection,
            selectionArgs,
            null
        )?.use { cursor ->

            val idColumn =
                cursor.getColumnIndexOrThrow(
                    MediaStore.Video.Media._ID
                )

            while (cursor.moveToNext()) {
                val uri = ContentUris.withAppendedId(
                    collection,
                    cursor.getLong(idColumn)
                )

                val protected = getSharedPreferences("protected_videos", MODE_PRIVATE)
                    .getBoolean(uri.toString(), false)
                if (!protected) {
                    try {
                        contentResolver.delete(uri, null, null)
                    } catch (_: Exception) {
                        // Bỏ qua video không xóa được
                    }
                }
            }
        }
    }

    private fun stopRecording() {
        activeRecording?.stop()
        activeRecording = null

        cameraProvider?.unbindAll()
        releaseOverlay()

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
            Intent(this, RecorderService::class.java)
                .setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or
                PendingIntent.FLAG_IMMUTABLE
        )

        val openIntent = PendingIntent.getActivity(
            this,
            1,
            Intent(this, MainActivity::class.java),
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

    private fun updateNotification(message: String) {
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

    private fun releaseOverlay() {
        try { overlayEffect?.close() } catch (_: Exception) {}
        overlayEffect = null
        overlayThread?.quitSafely()
        overlayThread = null
    }

    override fun onDestroy() {
        activeRecording?.stop()
        cameraProvider?.unbindAll()
        releaseOverlay()
        super.onDestroy()
    }
}
