package com.example.tvcalllab

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.media.AudioFormat
import android.media.AudioRecord
import android.os.Build
import android.os.IBinder
import kotlin.math.sqrt

/** ফোরগ্রাউন্ড সার্ভিস: অন্য অ্যাপ (যেমন ইউটিউব) সামনে থাকলেও মাইক ও সার্ভার চালু রাখে। */
class BridgeService : Service() {
    companion object {
        const val PORT = 8080
        @Volatile var running = false
        @Volatile var level = 0
        @Volatile var routed = ""
        @Volatile var error = ""
        @Volatile var clients = 0
    }

    private var server: BridgeServer? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == "STOP") { shutdown(); stopSelf(); return START_NOT_STICKY }
        if (running) return START_NOT_STICKY
        val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(NotificationChannel("bridge", "TV Call Lab", NotificationManager.IMPORTANCE_LOW))
        val n = Notification.Builder(this, "bridge").setContentTitle("TV Call Lab")
            .setContentText("টিভির মাইক লাইভ চলছে").setSmallIcon(android.R.drawable.ic_btn_speak_now).build()
        if (Build.VERSION.SDK_INT >= 30) startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE) else startForeground(1, n)
        begin(intent?.getIntExtra("src", 6) ?: 6)
        return START_NOT_STICKY
    }

    private fun fail(msg: String) { error = msg; shutdown(); stopSelf() }

    private fun begin(src: Int) {
        error = ""; routed = ""
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) { fail("মাইকের অনুমতি নেই"); return }
        val srv = BridgeServer(PORT, LISTENER_HTML) { clients = server?.clients?.size ?: 0 }
        try { srv.start(0, false) } catch (e: Exception) { fail("সার্ভার চালু হয়নি: ${e.message}"); return }
        server = srv
        val min = AudioRecord.getMinBufferSize(16000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val rec = try {
            AudioRecord(src, 16000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(min, 4096) * 2)
        } catch (e: Exception) { fail("মাইক খোলা যায়নি: ${e.javaClass.simpleName}"); return }
        if (rec.state != AudioRecord.STATE_INITIALIZED) { rec.release(); fail("মাইক চালু হয়নি"); return }
        rec.startRecording()
        routed = rec.routedDevice?.let { "${it.type} (${it.productName})" } ?: ""
        running = true
        Thread {
            val buf = ShortArray(320); val bytes = ByteArray(640)
            while (running) {
                val n = rec.read(buf, 0, buf.size)
                if (n <= 0) break
                var sum = 0.0
                for (i in 0 until n) {
                    val v = buf[i].toInt(); sum += (v * v).toDouble()
                    bytes[2 * i] = (v and 0xFF).toByte(); bytes[2 * i + 1] = ((v shr 8) and 0xFF).toByte()
                }
                if (srv.clients.isNotEmpty()) srv.broadcast(bytes.copyOf(2 * n))
                level = minOf(100, (sqrt(sum / n) / 30).toInt())
            }
            try { rec.stop() } catch (_: Exception) { }
            rec.release()
        }.start()
    }

    private fun shutdown() {
        running = false; level = 0; clients = 0
        try { server?.stop() } catch (_: Exception) { }
        server = null
    }

    override fun onDestroy() { shutdown(); super.onDestroy() }
}
