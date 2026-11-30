package vn.hieu.recorder

import android.app.Activity
import android.location.Location
import android.location.LocationManager
import android.os.Bundle
import android.net.Uri
import android.view.Gravity
import android.widget.FrameLayout
import android.widget.TextView
import android.widget.VideoView
import android.widget.MediaController
import android.Manifest
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class PlayerActivity : Activity() {
    private var video: VideoView? = null
    private lateinit var overlay: TextView
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val frame = FrameLayout(this)
        video = VideoView(this)
        frame.addView(video, FrameLayout.LayoutParams(-1, -1))
        overlay = TextView(this).apply { setTextColor(-1); textSize = 14f; setShadowLayer(4f,1f,1f,0xff000000.toInt()); setBackgroundColor(0x66000000); setPadding(16,12,16,12) }
        frame.addView(overlay, FrameLayout.LayoutParams(-1,-2,Gravity.BOTTOM))
        setContentView(frame)
        val uri = intent.data ?: Uri.parse(intent.getStringExtra("video_uri") ?: return)
        video?.setMediaController(MediaController(this)); video?.setVideoURI(uri); video?.start()
        refreshOverlay()
    }
    private fun refreshOverlay() {
        val stamp = SimpleDateFormat("dd/MM/yyyy HH:mm:ss", Locale.getDefault()).format(Date())
        var loc: Location? = null
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED || ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED) {
            try { val lm = getSystemService(LOCATION_SERVICE) as LocationManager; loc = listOf(LocationManager.GPS_PROVIDER,LocationManager.NETWORK_PROVIDER).mapNotNull { try { lm.getLastKnownLocation(it) } catch (_: Exception) { null } }.maxByOrNull { it.time } } catch (_: Exception) {}
        }
        val speed = if (loc?.hasSpeed() == true) String.format(Locale.getDefault(), "%.0f km/h", loc.speed*3.6f) else "—"
        val address = if (loc != null) try { @Suppress("DEPRECATION") android.location.Geocoder(this,Locale.getDefault()).getFromLocation(loc.latitude,loc.longitude,1)?.firstOrNull()?.getAddressLine(0) } catch (_: Exception) { null } else null
        overlay.text = "⏱ " + stamp + "\n📍 " + (address ?: "Chưa có vị trí GPS") + "\n🚗 Tốc độ GPS: " + speed
        overlay.postDelayed({ if (!isFinishing) refreshOverlay() },1000)
    }
    override fun onDestroy() { video?.stopPlayback(); super.onDestroy() }
}