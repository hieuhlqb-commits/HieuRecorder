package vn.hieu.recorder

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : Activity() {
    private lateinit var root: LinearLayout
    private lateinit var status: TextView
    private val requestCode = 71
    private val prefs by lazy { getSharedPreferences("protected_videos", MODE_PRIVATE) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(28, 32, 28, 24)
        }
        status = TextView(this).apply {
            text = "HIEU RECORDER  •  CAMERA HÀNH TRÌNH"
            textSize = 20f
            setPadding(0, 0, 0, 20)
        }
        root.addView(status)
        root.addView(Button(this).apply {
            text = "●  BẮT ĐẦU GHI"
            setOnClickListener { requestAndStart() }
        })
        root.addView(Button(this).apply {
            text = "■  DỪNG GHI"
            setOnClickListener { startService(Intent(this@MainActivity, RecorderService::class.java).setAction(RecorderService.ACTION_STOP)) }
        })
        root.addView(Button(this).apply {
            text = "LÀM MỚI DANH SÁCH VIDEO"
            setOnClickListener { showVideos() }
        })
        setContentView(root)
        showVideos()
    }

    override fun onResume() { super.onResume(); if (::root.isInitialized) showVideos() }

    private fun requestAndStart() {
        val permissions = mutableListOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)
        if (Build.VERSION.SDK_INT >= 33) permissions += Manifest.permission.POST_NOTIFICATIONS
        val missing = permissions.filter { ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED }
        if (missing.isNotEmpty()) ActivityCompat.requestPermissions(this, missing.toTypedArray(), requestCode)
        else startRecordingService()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == this.requestCode && grantResults.isNotEmpty() && grantResults.all { it == PackageManager.PERMISSION_GRANTED }) startRecordingService()
        else status.text = "Cần cấp quyền camera và microphone để ghi."
    }

    private fun startRecordingService() {
        ContextCompat.startForegroundService(this, Intent(this, RecorderService::class.java).setAction(RecorderService.ACTION_START))
        status.text = "Đang yêu cầu khởi động ghi…"
    }

    private fun showVideos() {
        while (root.childCount > 4) root.removeViewAt(4)
        val title = TextView(this).apply { text = "\nVIDEO ĐÃ LƯU"; textSize = 18f }
        root.addView(title)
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
                val locked = prefs.getBoolean(key, false)
                val name = c.getString(nameCol) ?: "Video"
                val date = SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault()).format(Date(c.getLong(dateCol) * 1000))
                val row = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, 12, 0, 12) }
                row.addView(TextView(this).apply { text = "$name\n$date  •  ${if (locked) "🔒 ĐÃ KHÓA" else "Chưa khóa"}" })
                row.addView(Button(this).apply { text = "▶ XEM LẠI"; setOnClickListener { startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, "video/mp4").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)) } })
                row.addView(Button(this).apply {
                    text = if (locked) "MỞ KHÓA VIDEO" else "🔒 KHÓA VIDEO"
                    setOnClickListener { prefs.edit().putBoolean(key, !locked).apply(); showVideos() }
                })
                row.addView(Button(this).apply {
                    text = "XÓA VIDEO"
                    isEnabled = !locked
                    setOnClickListener {
                        try { contentResolver.delete(uri, null, null); prefs.edit().remove(key).apply(); showVideos() }
                        catch (_: Exception) { Toast.makeText(this@MainActivity, "Không xóa được video", Toast.LENGTH_SHORT).show() }
                    }
                })
                root.addView(row)
            }
            if (count == 0) root.addView(TextView(this).apply { text = "Chưa có video nào." })
        }
    }
}
