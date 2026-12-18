package com.example.keyoverlay

import android.accessibilityservice.AccessibilityService
import android.content.SharedPreferences
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.media.AudioAttributes
import android.media.SoundPool
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.widget.TextView

class KeyAccessibilityService : AccessibilityService() {
    private lateinit var prefs: SharedPreferences
    private var pool: SoundPool? = null
    private var clickId = 0
    private var overlay: TextView? = null
    private val handler = Handler(Looper.getMainLooper())
    private val hide = Runnable { overlay?.visibility = View.INVISIBLE }
    private val listener =
        SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> syncOverlay() }

    override fun onServiceConnected() {
        prefs = getSharedPreferences("cfg", MODE_PRIVATE)
        pool = SoundPool.Builder().setMaxStreams(6).setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_GAME)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
        ).build()
        clickId = pool!!.load(makeClick(), 1)
        prefs.registerOnSharedPreferenceChangeListener(listener)
        syncOverlay()
    }

    private fun makeClick(): String {
        val sr = 44100
        val n = (sr * 0.06).toInt()
        val pcm = ByteArray(n * 2)
        val rnd = java.util.Random(1)
        for (i in 0 until n) {
            val t = i / sr.toDouble()
            val s = Math.exp(-t * 90) * (0.6 * (rnd.nextDouble() * 2 - 1) * Math.exp(-t * 200) +
                0.5 * Math.sin(2 * Math.PI * 1800 * t))
            val v = (s.coerceIn(-1.0, 1.0) * 30000).toInt()
            pcm[i * 2] = (v and 0xFF).toByte()
            pcm[i * 2 + 1] = ((v shr 8) and 0xFF).toByte()
        }
        val f = java.io.File(cacheDir, "click.wav")
        java.io.DataOutputStream(f.outputStream()).use { o ->
            fun le32(x: Int) {
                o.write(x and 255); o.write((x shr 8) and 255)
                o.write((x shr 16) and 255); o.write((x shr 24) and 255)
            }
            fun le16(x: Int) { o.write(x and 255); o.write((x shr 8) and 255) }
            o.writeBytes("RIFF"); le32(36 + pcm.size); o.writeBytes("WAVE")
            o.writeBytes("fmt "); le32(16); le16(1); le16(1); le32(sr); le32(sr * 2); le16(2); le16(16)
            o.writeBytes("data"); le32(pcm.size); o.write(pcm)
        }
        return f.absolutePath
    }

    // Overlay tidak bisa disentuh & tidak mengambil fokus -> sentuhan/tombol tembus ke game
    private fun syncOverlay() {
        val wm = getSystemService(WINDOW_SERVICE) as WindowManager
        val want = prefs.getBoolean("overlay", true)
        if (want && overlay == null) {
            val tv = TextView(this).apply {
                textSize = 22f
                setTextColor(Color.WHITE)
                setPadding(40, 20, 40, 20)
                background = GradientDrawable().apply {
                    setColor(0xCC0B3D2E.toInt()); cornerRadius = 24f
                }
                visibility = View.INVISIBLE
            }
            val lp = WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT
            ).apply { gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL; y = 120 }
            wm.addView(tv, lp)
            overlay = tv
        } else if (!want && overlay != null) {
            handler.removeCallbacks(hide)
            wm.removeView(overlay)
            overlay = null
        }
    }

    override fun onKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
            if (prefs.getBoolean("sound", true)) {
                val v = prefs.getFloat("volume", 0.8f)
                pool?.play(clickId, v, v, 1, 0, 1f)
            }
            overlay?.let {
                it.text = KeyEvent.keyCodeToString(event.keyCode).removePrefix("KEYCODE_")
                it.visibility = View.VISIBLE
                handler.removeCallbacks(hide)
                handler.postDelayed(hide, 600)
            }
        }
        return false // false = tombol tetap diteruskan ke game
    }

    override fun onAccessibilityEvent(e: AccessibilityEvent?) {}
    override fun onInterrupt() {}

    override fun onDestroy() {
        prefs.unregisterOnSharedPreferenceChangeListener(listener)
        overlay?.let { (getSystemService(WINDOW_SERVICE) as WindowManager).removeView(it) }
        pool?.release()
        super.onDestroy()
    }
}
