package com.example.tvcalllab

import android.Manifest
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.PixelFormat
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import java.net.Inet4Address
import java.net.NetworkInterface

class MainActivity : Activity() {
    private lateinit var info: TextView
    private lateinit var status: TextView
    private lateinit var level: ProgressBar
    private lateinit var startBtn: Button
    private val sources = listOf("MIC" to 1, "VOICE_RECOGNITION" to 6, "VOICE_COMMUNICATION" to 7, "CAMCORDER" to 5, "UNPROCESSED" to 9)
    private var srcIdx = 1                       // ডিফল্ট: VOICE_RECOGNITION (আপনার টিভিতে এটাই কাজ করেছে)
    private val ui = Handler(Looper.getMainLooper())
    private val tick = object : Runnable { override fun run() { refresh(); ui.postDelayed(this, 500) } }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(60, 30, 60, 30) }
        info = TextView(this).apply { textSize = 18f }
        status = TextView(this).apply { textSize = 18f }
        level = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply { max = 100 }
        startBtn = Button(this).apply { setOnClickListener { if (BridgeService.running) stopBridge() else startBridge() } }
        val srcBtn = Button(this).apply {
            text = "মাইক সোর্স বদলান"
            setOnClickListener { srcIdx++; if (BridgeService.running) { stopBridge(); ui.postDelayed({ startBridge() }, 800) } }
        }
        val ovPerm = Button(this).apply { text = "ওভারলে অনুমতি খুলুন"; setOnClickListener { openOverlaySettings() } }
        val ovTest = Button(this).apply { text = "ওভারলে টেস্ট (১৫ সেকেন্ড, এর মধ্যে ইউটিউব খুলুন)"; setOnClickListener { overlayTest() } }
        listOf(info, startBtn, srcBtn, level, status, ovPerm, ovTest).forEach { root.addView(it) }
        setContentView(ScrollView(this).apply { addView(root) })
    }

    private fun localIp(): String {
        try {
            for (ni in NetworkInterface.getNetworkInterfaces()) for (a in ni.inetAddresses)
                if (!a.isLoopbackAddress && a is Inet4Address) return a.hostAddress ?: "?"
        } catch (e: Exception) { }
        return "?"
    }

    private fun refresh() {
        val sb = StringBuilder()
        sb.append("${Build.MANUFACTURER} ${Build.MODEL} | Android ${Build.VERSION.RELEASE}\n")
        sb.append("ওভারলে অনুমতি: ${Settings.canDrawOverlays(this)}\n")
        sb.append("মাইক সোর্স: ${sources[srcIdx % sources.size].first}\n")
        if (BridgeService.routed.isNotEmpty()) sb.append("অডিও ডিভাইস: ${BridgeService.routed}\n")
        if (BridgeService.running) sb.append("\nল্যাপটপের Chrome-এ খুলুন:\nhttp://${localIp()}:${BridgeService.PORT}\n(শ্রোতা: ${BridgeService.clients})\n")
        info.text = sb
        startBtn.text = if (BridgeService.running) "লাইভ মাইক বন্ধ করুন" else "লাইভ মাইক শুরু করুন"
        level.progress = BridgeService.level
        if (BridgeService.error.isNotEmpty()) status.text = BridgeService.error
        else if (BridgeService.running) status.text = "চালু। এখন Home চেপে ইউটিউব খুলেও কথা বলে দেখুন"
    }

    private fun startBridge() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 1); return
        }
        val i = Intent(this, BridgeService::class.java).putExtra("src", sources[srcIdx % sources.size].second)
        startForegroundService(i)
    }

    private fun stopBridge() { startService(Intent(this, BridgeService::class.java).setAction("STOP")); status.text = "বন্ধ" }

    override fun onRequestPermissionsResult(c: Int, p: Array<out String>, r: IntArray) {
        if (r.isNotEmpty() && r[0] == PackageManager.PERMISSION_GRANTED) startBridge()
    }

    private fun openOverlaySettings() {
        try { startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))) }
        catch (e: ActivityNotFoundException) { status.text = "এই টিভিতে ওভারলে সেটিংস পেজ নেই" }
    }

    private fun overlayTest() {
        if (!Settings.canDrawOverlays(this)) { status.text = "আগে ওভারলে অনুমতি দিন"; openOverlaySettings(); return }
        val wm = getSystemService(WINDOW_SERVICE) as WindowManager
        val box = TextView(this).apply {
            text = "  কল আসছে (ওভারলে টেস্ট)  "; textSize = 30f; setTextColor(Color.WHITE)
            setBackgroundColor(0xEE1F2C34.toInt()); setPadding(40, 30, 40, 30)
        }
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT
        ).apply { gravity = Gravity.TOP or Gravity.END; x = 40; y = 40 }
        try {
            wm.addView(box, lp)
            status.text = "ওভারলে দেখানো হচ্ছে, এখন ইউটিউব বা অন্য অ্যাপ খুলুন"
            ui.postDelayed({ try { wm.removeView(box) } catch (_: Exception) { } }, 15000)
        } catch (e: Exception) { status.text = "ওভারলে দেখানো যায়নি: ${e.message}" }
    }

    override fun onResume() { super.onResume(); ui.post(tick) }
    override fun onPause() { ui.removeCallbacks(tick); super.onPause() }
}
