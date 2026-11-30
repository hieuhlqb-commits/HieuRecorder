package vn.hieu.recorder

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat

class MainActivity : Activity() {
    private lateinit var status: TextView
    private val requestCode = 71

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(36, 48, 36, 36)
        }
        status = TextView(this).apply {
            text = "Hieu Recorder\n480p · 30 FPS · bitrate thấp\nQuay camera trước + thu âm"
            textSize = 18f
        }
        layout.addView(status)
        layout.addView(Button(this).apply {
            text = "BẮT ĐẦU GHI"
            setOnClickListener { requestAndStart() }
        })
        layout.addView(Button(this).apply {
            text = "DỪNG GHI"
            setOnClickListener { startService(Intent(this@MainActivity, RecorderService::class.java).setAction(RecorderService.ACTION_STOP)) }
        })
        setContentView(layout)
    }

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
        val intent = Intent(this, RecorderService::class.java).setAction(RecorderService.ACTION_START)
        ContextCompat.startForegroundService(this, intent)
        status.text = "Đang yêu cầu khởi động ghi… Xem thông báo Hieu Recorder."
    }
}
