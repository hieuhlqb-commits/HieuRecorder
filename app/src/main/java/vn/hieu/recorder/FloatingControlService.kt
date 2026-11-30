package vn.hieu.recorder

import android.app.Service
import android.content.Intent
import android.graphics.PixelFormat
import android.location.Location
import android.location.LocationManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.view.Gravity
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.Manifest
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import java.util.Locale

class FloatingControlService : Service() {
    private lateinit var wm: WindowManager
    private var panel: LinearLayout? = null
    private val handler = Handler(Looper.getMainLooper())
    private val refresh = object : Runnable {
        override fun run() {
            panel?.findViewWithTag<TextView>("speed")?.text = "GPS  ${getSpeed()}"
            handler.postDelayed(this, 1500)
        }
    }
    override fun onBind(intent: Intent?): IBinder? = null
    override fun onCreate() {
        super.onCreate()
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(5, 4, 5, 4)
            setBackgroundColor(0xDD202124.toInt())
        }
        val header = TextView(this).apply { text = "HIEU RECORDER  ⋮"; setTextColor(-1); textSize = 9f; gravity = Gravity.CENTER }
        layout.addView(header)
        val speed = TextView(this).apply { tag = "speed"; text = "GPS  —"; setTextColor(-1); textSize = 10f; gravity = Gravity.CENTER; setPadding(2,3,2,3) }
        layout.addView(speed)
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        row.addView(Button(this@FloatingControlService).apply { text = "● GHI"; textSize = 11f; minHeight = 0; minimumHeight = 0; height = dp(34); setPadding(5,0,5,0); setOnClickListener { ContextCompat.startForegroundService(this@FloatingControlService, Intent(this@FloatingControlService, RecorderService::class.java).setAction(RecorderService.ACTION_START)) } }, LinearLayout.LayoutParams(0, -2, 1f))
        row.addView(Button(this@FloatingControlService).apply { text = "■ DỪNG"; textSize = 10f; minHeight = 0; minimumHeight = 0; height = dp(34); setPadding(3,0,3,0); setOnClickListener { startService(Intent(this@FloatingControlService, RecorderService::class.java).setAction(RecorderService.ACTION_STOP)) } }, LinearLayout.LayoutParams(0, -2, 1f))
        row.addView(Button(this@FloatingControlService).apply { text = "×"; textSize = 10f; minHeight = 0; minimumHeight = 0; height = dp(34); setPadding(2,0,2,0); setOnClickListener { stopSelf() } }, LinearLayout.LayoutParams(dp(30), dp(34)))
        layout.addView(row)
        panel = layout
        val type = if (Build.VERSION.SDK_INT >= 26) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY else WindowManager.LayoutParams.TYPE_PHONE
        val params = WindowManager.LayoutParams(dp(180), WindowManager.LayoutParams.WRAP_CONTENT, type, WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN, PixelFormat.TRANSLUCENT).apply { gravity = Gravity.TOP or Gravity.END; x = 12; y = 120 }
        wm.addView(layout, params)
        handler.post(refresh)
    }
    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun getSpeed(): String {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED && ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION) != PackageManager.PERMISSION_GRANTED) return "chưa cấp quyền"
        return try {
            val lm = getSystemService(LOCATION_SERVICE) as LocationManager
            val loc: Location? = listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER).mapNotNull { try { lm.getLastKnownLocation(it) } catch (_: Exception) { null } }.maxByOrNull { it.time }
            if (loc?.hasSpeed() == true) String.format(Locale.getDefault(), "%.0f km/h", loc.speed * 3.6f) else "— km/h"
        } catch (_: Exception) { "— km/h" }
    }
    override fun onDestroy() { handler.removeCallbacks(refresh); panel?.let { try { wm.removeView(it) } catch (_: Exception) {} }; panel = null; super.onDestroy() }
}