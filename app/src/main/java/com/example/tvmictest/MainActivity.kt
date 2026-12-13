package com.example.tvmictest

import android.Manifest
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.KeyEvent
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import kotlin.math.abs
import kotlin.math.sqrt

class MainActivity : Activity() {
    private lateinit var info: TextView
    private lateinit var status: TextView
    private lateinit var keys: TextView
    private lateinit var level: ProgressBar
    private lateinit var startBtn: Button
    private val sources = listOf("MIC" to 1, "VOICE_RECOGNITION" to 6, "VOICE_COMMUNICATION" to 7, "CAMCORDER" to 5, "UNPROCESSED" to 9)
    private var srcIdx = 0
    @Volatile private var running = false
    private val keyLines = ArrayList<String>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(60, 30, 60, 30) }
        info = TextView(this).apply { textSize = 15f }
        status = TextView(this).apply { textSize = 18f; text = "মাইক টেস্ট বন্ধ" }
        keys = TextView(this).apply { textSize = 15f; text = "রিমোটের বোতাম চাপুন (মাইক/ভয়েস বোতামসহ), এখানে কোড দেখাবে" }
        level = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply { max = 100 }
        startBtn = Button(this).apply { setOnClickListener { toggle() } }
        val nextBtn = Button(this).apply { text = "পরের মাইক সোর্স"; setOnClickListener { srcIdx++; if (running) { stop(); toggle() } else updateBtn() } }
        val ovBtn = Button(this).apply { text = "ওভারলে অনুমতি খুলুন"; setOnClickListener { openOverlay() } }
        val refBtn = Button(this).apply { text = "তথ্য রিফ্রেশ"; setOnClickListener { refresh() } }
        listOf(info, startBtn, nextBtn, level, status, ovBtn, refBtn, keys).forEach { root.addView(it) }
        setContentView(ScrollView(this).apply { addView(root) })
        updateBtn(); refresh()
    }

    private fun typeName(t: Int) = when (t) {
        15 -> "BUILTIN_MIC (টিভি/ডিভাইসের নিজের মাইক)"; 3 -> "WIRED_HEADSET"; 7 -> "BLUETOOTH_SCO"
        11 -> "USB_DEVICE"; 22 -> "USB_HEADSET"; 26 -> "BLE_HEADSET"; 25 -> "REMOTE_SUBMIX"; 18 -> "TELEPHONY"
        else -> "টাইপ $t"
    }

    private fun refresh() {
        val am = getSystemService(AUDIO_SERVICE) as AudioManager
        val sb = StringBuilder()
        sb.append("${Build.MANUFACTURER} ${Build.MODEL} | Android ${Build.VERSION.RELEASE}\n")
        sb.append("টিভি মোড: ${packageManager.hasSystemFeature("android.software.leanback")}\n")
        sb.append("ওভারলে অনুমতি: ${Settings.canDrawOverlays(this)}\n")
        sb.append("মাইক অনুমতি: ${checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED}\n")
        sb.append("মাইক হার্ডওয়্যার: ${packageManager.hasSystemFeature(PackageManager.FEATURE_MICROPHONE)}\n\nইনপুট ডিভাইস:\n")
        val devs = am.getDevices(AudioManager.GET_DEVICES_INPUTS)
        if (devs.isEmpty()) sb.append(" (কিছু নেই)\n")
        for (d in devs) sb.append(" • ${typeName(d.type)} — ${d.productName}\n")
        info.text = sb
    }

    private fun updateBtn() { startBtn.text = (if (running) "মাইক টেস্ট বন্ধ করুন" else "মাইক টেস্ট শুরু") + " [${sources[srcIdx % sources.size].first}]" }

    private fun toggle() {
        if (running) { stop(); return }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 1); return
        }
        val (name, src) = sources[srcIdx % sources.size]
        val min = AudioRecord.getMinBufferSize(16000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val rec = try { AudioRecord(src, 16000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(min, 4096) * 2) }
        catch (e: Exception) { status.text = "$name: চালু করা যায়নি (${e.javaClass.simpleName})"; return }
        if (rec.state != AudioRecord.STATE_INITIALIZED) { status.text = "$name: মাইক খোলা যায়নি"; rec.release(); return }
        try { rec.startRecording() } catch (e: Exception) { status.text = "$name: রেকর্ড শুরু হয়নি"; rec.release(); return }
        running = true; updateBtn()
        Thread {
            val buf = ShortArray(1600); var peakAll = 0; var reads = 0
            while (running) {
                val n = rec.read(buf, 0, buf.size)
                if (n <= 0) break
                var sum = 0.0; var pk = 0
                for (i in 0 until n) { val v = buf[i].toInt(); sum += (v * v).toDouble(); if (abs(v) > pk) pk = abs(v) }
                val rms = sqrt(sum / n); if (pk > peakAll) peakAll = pk; reads++
                runOnUiThread {
                    level.progress = minOf(100, (rms / 30).toInt())
                    status.text = if (reads > 30 && peakAll == 0) "$name: খোলা গেছে কিন্তু শব্দ সম্পূর্ণ শূন্য, এই সোর্সে মাইক কাজ করছে না"
                    else "$name: শব্দ আসছে। রিমোটের কাছে কথা বলুন। সর্বোচ্চ লেভেল $peakAll"
                }
            }
            try { rec.stop() } catch (_: Exception) {}
            rec.release()
        }.start()
    }

    private fun stop() { running = false; level.progress = 0; status.text = "মাইক টেস্ট বন্ধ"; updateBtn() }

    override fun onRequestPermissionsResult(c: Int, p: Array<out String>, r: IntArray) { refresh(); if (r.isNotEmpty() && r[0] == PackageManager.PERMISSION_GRANTED) toggle() }

    private fun openOverlay() {
        try { startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))) }
        catch (e: ActivityNotFoundException) { status.text = "এই টিভিতে ওভারলে সেটিংস পেজ নেই। adb দিয়ে দিতে হবে (গাইডে দেখুন)" }
    }

    override fun onResume() { super.onResume(); refresh() }
    override fun onDestroy() { running = false; super.onDestroy() }

    override fun dispatchKeyEvent(e: KeyEvent): Boolean {
        if (e.action == KeyEvent.ACTION_DOWN && e.keyCode !in listOf(19, 20, 21, 22, 23, 66, 4)) {
            keyLines.add("${KeyEvent.keyCodeToString(e.keyCode)} (${e.keyCode})")
            while (keyLines.size > 6) keyLines.removeAt(0)
            keys.text = "চাপা বোতাম:\n" + keyLines.joinToString("\n")
        }
        return super.dispatchKeyEvent(e)
    }
}
