package vn.hieu.recorder

import android.app.Activity
import android.location.Location
import android.location.LocationManager
import android.os.Bundle
import android.net.Uri
import android.view.Gravity
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.TextView
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import android.widget.Toast
import android.Manifest
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class PlayerActivity : Activity() {
    private var player: ExoPlayer? = null
    private lateinit var overlay: TextView
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        window.statusBarColor = android.graphics.Color.BLACK
        window.navigationBarColor = android.graphics.Color.BLACK
        val frame = FrameLayout(this).apply { setBackgroundColor(android.graphics.Color.BLACK) }
        val playerView = PlayerView(this).apply {
            setBackgroundColor(android.graphics.Color.BLACK)
            useController = true
            keepScreenOn = true
        }
        frame.addView(playerView, FrameLayout.LayoutParams(-1, -1))
        player = ExoPlayer.Builder(this).build().also { playerView.player = it }
        overlay = TextView(this).apply {
            setTextColor(android.graphics.Color.WHITE)
            textSize = 15f
            typeface = android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.BOLD)
            setShadowLayer(5f, 1f, 2f, android.graphics.Color.BLACK)
            setBackgroundColor(android.graphics.Color.TRANSPARENT)
            gravity = Gravity.START
            setPadding(16, 8, 16, 8)
            includeFontPadding = false
        }
        val overlayParams = FrameLayout.LayoutParams(-1, -2, Gravity.TOP or Gravity.START).apply {
            topMargin = (42 * resources.displayMetrics.density).toInt()
        }
        frame.addView(overlay, overlayParams)
        setContentView(frame)
        val uri = intent.data ?: Uri.parse(intent.getStringExtra("video_uri") ?: return)
        player?.apply {
            setMediaItem(MediaItem.fromUri(uri))
            addListener(object : Player.Listener {
                override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                    Toast.makeText(this@PlayerActivity, "Không phát được video: ${error.errorCodeName}", Toast.LENGTH_LONG).show()
                }
            })
            prepare()
            playWhenReady = true
        }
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
    override fun onDestroy() { player?.release(); player = null; super.onDestroy() }
}