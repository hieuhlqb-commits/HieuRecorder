package vn.hieu.recorder

import android.app.Activity
import android.location.Location
import android.location.LocationManager
import android.os.Bundle
import android.net.Uri
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.TextView
import android.widget.VideoView
import android.widget.MediaController\nimport android.widget.Toast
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
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        window.statusBarColor = android.graphics.Color.BLACK
        window.navigationBarColor = android.graphics.Color.BLACK
        val frame = FrameLayout(this).apply { setBackgroundColor(android.graphics.Color.BLACK) }
        video = VideoView(this).apply { setBackgroundColor(android.graphics.Color.BLACK) }
        frame.addView(video, FrameLayout.LayoutParams(-1, -1))
        overlay = TextView(this).apply {
            setTextColor(android.graphics.Color.WHITE)
            textSize = 16f
            typeface = android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.BOLD)
            setShadowLayer(5f, 1f, 2f, android.graphics.Color.BLACK)
            setBackgroundColor(android.graphics.Color.TRANSPARENT)
            gravity = Gravity.START
            setPadding(18, 10, 18, 18)
            includeFontPadding = false
        }
        frame.addView(overlay, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))
        setContentView(frame)
        val uri = intent.data ?: Uri.parse(intent.getStringExtra("video_uri") ?: return)
        val controller = MediaController(this)
        video?.setMediaController(controller)
        video?.setOnPreparedListener { player -> controller.setAnchorView(video); player.start() }
        video?.setOnErrorListener { _, what, extra ->
            Toast.makeText(this, "Không phát được video ($what/$extra). Thử mở bằng Bộ sưu tập.", Toast.LENGTH_LONG).show()
            true
        }
        video?.setVideoURI(uri)
        refreshOverlay()
    }
    private fun refreshOverlay() {
        val stamp = SimpleDateFormat("dd/MM/yyyy  HH:mm:ss", Locale.getDefault()).format(Date())
        var loc: Location? = null
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED || ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED) {
            try { val lm = getSystemService(LOCATION_SERVICE) as LocationManager; loc = listOf(LocationManager.GPS_PROVIDER,LocationManager.NETWORK_PROVIDER).mapNotNull { try { lm.getLastKnownLocation(it) } catch (_: Exception) { null } }.maxByOrNull { it.time } } catch (_: Exception) {}
        }
        val speed = if (loc?.hasSpeed() == true) String.format(Locale.getDefault(), "%.0f km/h", loc.speed*3.6f) else "—"
        val address = if (loc != null) try { @Suppress("DEPRECATION") android.location.Geocoder(this,Locale.getDefault()).getFromLocation(loc.latitude,loc.longitude,1)?.firstOrNull()?.getAddressLine(0) } catch (_: Exception) { null } else null
        overlay.text = "${stamp}\n${address ?: "Chưa có vị trí GPS"}\nTỐC ĐỘ GPS  $speed"
        overlay.postDelayed({ if (!isFinishing) refreshOverlay() },1000)
    }
    override fun onDestroy() { video?.stopPlayback(); super.onDestroy() }
}