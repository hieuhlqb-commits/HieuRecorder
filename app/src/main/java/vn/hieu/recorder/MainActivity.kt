package vn.hieu.recorder

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.location.Geocoder
import android.location.Location
import android.location.LocationManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.view.View
import android.widget.*
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : Activity() {
    private lateinit var root: LinearLayout
    private lateinit var status: TextView
    private lateinit var locationText: TextView
    private val requestCode = 71
    private val locationCode = 72
    private val prefs by lazy { getSharedPreferences("protected_videos", MODE_PRIVATE) }
    private val selected = linkedSetOf<String>()
    private val videoUris = linkedMapOf<String, Uri>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(64), dp(16), dp(20)) }
        status = TextView(this).apply { text = "HIEU RECORDER  •  CAMERA HÀNH TRÌNH"; textSize = 22f; setPadding(0, 0, 0, dp(12)) }
        root.addView(status)
        locationText = TextView(this).apply { textSize = 15f; text = "Đang lấy thời gian và vị trí…"; setPadding(0, 0, 0, dp(16)) }
        root.addView(locationText)

        val primaryActions = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; weightSum = 3f }
        primaryActions.addView(Button(this).apply {
            text = "⏺ GHI"; textSize = 12f; setPadding(2, 0, 2, 0)
            setOnClickListener { requestAndStart() }
        }, LinearLayout.LayoutParams(0, dp(48), 1f))
        primaryActions.addView(Button(this).apply {
            text = "⏹ DỪNG"; textSize = 12f; setPadding(2, 0, 2, 0)
            setOnClickListener { startService(Intent(this@MainActivity, RecorderService::class.java).setAction(RecorderService.ACTION_STOP)) }
        }, LinearLayout.LayoutParams(0, dp(48), 1f))
        primaryActions.addView(Button(this).apply {
            text = "↻ LÀM MỚI"; textSize = 11f; setPadding(2, 0, 2, 0)
            setOnClickListener { updateLocation(); showVideos() }
        }, LinearLayout.LayoutParams(0, dp(48), 1f))
        root.addView(primaryActions)
        root.addView(Button(this).apply {
            text = "▣ CỬA SỔ NỔI GPS / GHI"
            setOnClickListener { openFloatingControls() }
        })
        val overlayToggle = Button(this)
        fun refreshOverlayButton() {
            val enabled = getSharedPreferences("dashcam", MODE_PRIVATE).getBoolean("burn_overlay", true)
            overlayToggle.text = if (enabled) "CHÈN NGÀY GIỜ + GPS VÀO VIDEO: ĐANG BẬT" else "CHÈN NGÀY GIỜ + GPS VÀO VIDEO: ĐANG TẮT"
        }
        overlayToggle.setOnClickListener {
            val store = getSharedPreferences("dashcam", MODE_PRIVATE)
            val enabled = !store.getBoolean("burn_overlay", true)
            store.edit().putBoolean("burn_overlay", enabled).apply()
            refreshOverlayButton()
            Toast.makeText(this, if (enabled) "Đã bật chèn nội dung vào video mới." else "Đã tắt chèn nội dung vào video mới.", Toast.LENGTH_LONG).show()
        }
        refreshOverlayButton()
        root.addView(overlayToggle)
        setContentView(ScrollView(this).apply { addView(root) })
        updateLocation()
        showVideos()
    }

    override fun onResume() {
        super.onResume()
        if (::root.isInitialized) { updateLocation(); showVideos() }
    }

    private fun requestAndStart() {
        val permissions = mutableListOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)
        if (Build.VERSION.SDK_INT >= 33) permissions += Manifest.permission.POST_NOTIFICATIONS
        val missing = permissions.filter { ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED }
        if (missing.isNotEmpty()) ActivityCompat.requestPermissions(this, missing.toTypedArray(), requestCode) else startRecordingService()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == this.requestCode && grantResults.isNotEmpty() && grantResults.all { it == PackageManager.PERMISSION_GRANTED }) startRecordingService()
        else if (requestCode == locationCode) updateLocation()
        else status.text = "Cần cấp quyền camera và microphone để ghi."
    }

    private fun startRecordingService() {
        ContextCompat.startForegroundService(this, Intent(this, RecorderService::class.java).setAction(RecorderService.ACTION_START))
        status.text = "Đang ghi hoặc khởi động camera…"
    }

    private fun updateLocation() {
        locationText.text = "Thời gian: " + SimpleDateFormat("dd/MM/yyyy HH:mm:ss", Locale.getDefault()).format(Date()) + "\nVị trí: đang lấy dữ liệu GPS…"
        val fine = Manifest.permission.ACCESS_FINE_LOCATION
        val coarse = Manifest.permission.ACCESS_COARSE_LOCATION
        if (ContextCompat.checkSelfPermission(this, fine) != PackageManager.PERMISSION_GRANTED &&
            ContextCompat.checkSelfPermission(this, coarse) != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(this, arrayOf(fine, coarse), locationCode)
            return
        }
        try {
            val lm = getSystemService(LOCATION_SERVICE) as LocationManager
            val loc: Location? = listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)
                .mapNotNull { provider -> try { lm.getLastKnownLocation(provider) } catch (_: Exception) { null } }
                .maxByOrNull { it.time }
            if (loc == null) {
                locationText.text = locationText.text.toString().replace("đang lấy dữ liệu GPS…", "chưa có tín hiệu GPS")
                return
            }
            val speed = if (loc.hasSpeed()) String.format(Locale.getDefault(), "%.0f km/h", loc.speed * 3.6f) else "—"
            val address = if (Geocoder.isPresent()) {
                try { @Suppress("DEPRECATION") Geocoder(this, Locale.getDefault()).getFromLocation(loc.latitude, loc.longitude, 1)?.firstOrNull()?.getAddressLine(0) } catch (_: Exception) { null }
            } else null
            locationText.text = "Thời gian: " + SimpleDateFormat("dd/MM/yyyy HH:mm:ss", Locale.getDefault()).format(Date()) +
                "\nVị trí: " + (address ?: String.format(Locale.getDefault(), "%.5f, %.5f", loc.latitude, loc.longitude)) + "\nTốc độ GPS: $speed"
        } catch (_: Exception) {
            locationText.text = "Không lấy được vị trí. Kiểm tra GPS/quyền vị trí."
        }
    }

    private fun showVideos() {
        while (root.childCount > 5) root.removeViewAt(5)
        videoUris.clear()
        root.addView(TextView(this).apply { text = "\nVIDEO ĐÃ LƯU"; textSize = 19f })
        val actions = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        actions.addView(Button(this).apply {
            text = "CHỌN TẤT CẢ"; textSize = 11f; setPadding(2, 0, 2, 0)
            setOnClickListener { selected.clear(); selected.addAll(videoUris.keys); showVideos() }
        }, LinearLayout.LayoutParams(0, dp(42), 1f))
        actions.addView(Button(this).apply {
            text = "BỎ CHỌN"; textSize = 11f; setPadding(2, 0, 2, 0)
            setOnClickListener { selected.clear(); showVideos() }
        }, LinearLayout.LayoutParams(0, dp(42), 1f))
        actions.addView(Button(this).apply {
            text = "XÓA"; textSize = 10f; minHeight = 0; minimumHeight = 0; setPadding(1, 0, 1, 0)
            setOnClickListener { confirmDelete() }
        }, LinearLayout.LayoutParams(0, dp(42), 1f))
        root.addView(actions)

        val collection = MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        val projection = arrayOf(MediaStore.Video.Media._ID, MediaStore.Video.Media.DISPLAY_NAME, MediaStore.Video.Media.DATE_ADDED)
        val selection = if (Build.VERSION.SDK_INT >= 29) "${MediaStore.Video.Media.RELATIVE_PATH} = ?" else null
        val args = if (selection != null) arrayOf("Movies/HieuRecorder/") else null
        contentResolver.query(collection, projection, selection, args, "${MediaStore.Video.Media.DATE_ADDED} DESC")?.use { c ->
            val idCol = c.getColumnIndexOrThrow(MediaStore.Video.Media._ID)
            val nameCol = c.getColumnIndexOrThrow(MediaStore.Video.Media.DISPLAY_NAME)
            val dateCol = c.getColumnIndexOrThrow(MediaStore.Video.Media.DATE_ADDED)
            var count = 0
            while (c.moveToNext()) {
                count++
                val uri = Uri.withAppendedPath(collection, c.getLong(idCol).toString())
                val key = uri.toString()
                videoUris[key] = uri
                val locked = prefs.getBoolean(key, false)
                val name = c.getString(nameCol) ?: "Video"
                val date = SimpleDateFormat("dd/MM/yyyy  HH:mm:ss", Locale.getDefault()).format(Date(c.getLong(dateCol) * 1000))
                val row = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(8), dp(12), dp(8), dp(12)) }
                val check = CheckBox(this).apply {
                    text = "$name\n$date  •  ${if (locked) "🔒 ĐÃ KHÓA" else "Có thể xóa"}"
                    isChecked = selected.contains(key)
                    isEnabled = !locked
                    setOnCheckedChangeListener { _, checked -> if (checked) selected.add(key) else selected.remove(key) }
                }
                row.addView(check)
                val rowActions = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
                rowActions.addView(Button(this@MainActivity).apply {
                    text = "▶ XEM"; textSize = 13f
                    setOnClickListener { startActivity(Intent(this@MainActivity, PlayerActivity::class.java).setData(uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)) }
                }, LinearLayout.LayoutParams(0, dp(44), 1f))
                rowActions.addView(Button(this@MainActivity).apply {
                    text = if (locked) "🔓 MỞ KHÓA" else "🔒 KHÓA"; textSize = 13f
                    setOnClickListener { prefs.edit().putBoolean(key, !locked).apply(); showVideos() }
                }, LinearLayout.LayoutParams(0, dp(44), 1f))
                row.addView(rowActions)
                root.addView(row)
                root.addView(View(this).apply { setBackgroundColor(0xFFDDDDDD.toInt()) }, LinearLayout.LayoutParams(-1, 1))
            }
            if (count == 0) root.addView(TextView(this).apply { text = "Chưa có video nào." })
        }
    }

    private fun openFloatingControls() {
        if (Build.VERSION.SDK_INT >= 23 && !android.provider.Settings.canDrawOverlays(this)) {
            startActivity(Intent(android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
            Toast.makeText(this, "Cho phép Hieu Recorder hiển thị trên ứng dụng khác, rồi bấm nút này lần nữa.", Toast.LENGTH_LONG).show()
            return
        }
        startService(Intent(this, FloatingControlService::class.java))
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun confirmDelete() {
        val targets = selected.filter { !prefs.getBoolean(it, false) }.toList()
        if (targets.isEmpty()) { Toast.makeText(this, "Chưa chọn video có thể xóa.", Toast.LENGTH_SHORT).show(); return }
        AlertDialog.Builder(this).setTitle("Xác nhận xóa")
            .setMessage("Xóa ${targets.size} video đã chọn? Video khóa sẽ được giữ lại.")
            .setNegativeButton("HỦY", null)
            .setPositiveButton("XÓA") { _, _ ->
                var deleted = 0
                targets.forEach { key ->
                    try { if (contentResolver.delete(Uri.parse(key), null, null) > 0) deleted++; prefs.edit().remove(key).apply() } catch (_: Exception) {}
                }
                selected.clear()
                Toast.makeText(this, "Đã xóa $deleted video.", Toast.LENGTH_SHORT).show()
                showVideos()
            }.show()
    }
}