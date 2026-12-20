package com.example.adaptivevolume

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Build
import android.os.IBinder
import android.os.SystemClock
import kotlin.math.ceil
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min

class VolumeService : Service() {
    @Volatile private var running = false
    private var worker: Thread? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) { stopSelf(); return START_NOT_STICKY }
        goForeground()
        if (!running) {
            running = true
            worker = Thread { loop() }.also { it.start() }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        running = false
        worker?.interrupt()
        super.onDestroy()
    }

    private fun goForeground() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CH, "Adaptive Volume", NotificationManager.IMPORTANCE_LOW)
        )
        val stop = PendingIntent.getService(
            this, 0, Intent(this, VolumeService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE
        )
        val n = Notification.Builder(this, CH)
            .setContentTitle("Adaptive Volume is listening")
            .setContentText("Tap Stop to turn off")
            .setSmallIcon(android.R.drawable.ic_lock_silent_mode_off)
            .addAction(Notification.Action.Builder(0, "Stop", stop).build())
            .setOngoing(true)
            .build()
        if (Build.VERSION.SDK_INT >= 30)
            startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
        else startForeground(1, n)
    }

    private fun loop() {
        val am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val prefs = getSharedPreferences("p", MODE_PRIVATE)
        val rate = 16000
        val frame = rate / 10 // 100 ms
        val buf = ShortArray(frame)
        val minBuf = AudioRecord.getMinBufferSize(
            rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT
        )
        val rec = AudioRecord(
            MediaRecorder.AudioSource.VOICE_RECOGNITION, rate,
            AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT,
            max(minBuf, frame * 4)
        )
        if (rec.state != AudioRecord.STATE_INITIALIZED) { stopSelf(); return }
        rec.startRecording()

        val stepDb = 3.0                       // rough size of one volume step
        val top = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        var home = am.getStreamVolume(AudioManager.STREAM_MUSIC)
        var lastSet = home
        var baseline = Double.NaN
        var quiet = 0
        var lastChange = 0L

        fun setVol(v: Int) {
            val x = min(max(v, 0), top)
            am.setStreamVolume(AudioManager.STREAM_MUSIC, x, 0)
            lastSet = x
            lastChange = SystemClock.elapsedRealtime()
        }

        try {
            while (running) {
                var n = 0
                while (n < frame && running) {
                    val r = rec.read(buf, n, frame - n)
                    if (r <= 0) break
                    n += r
                }
                if (n < frame) { Thread.sleep(50); continue }

                var s = 0.0
                for (i in 0 until frame) { val v = buf[i] / 32768.0; s += v * v }
                val level = 10 * log10(s / frame + 1e-12)

                val maxSteps = prefs.getInt("max", 3)
                val thr = prefs.getInt("thr", 6)
                val cur = am.getStreamVolume(AudioManager.STREAM_MUSIC)

                // You pressed the volume buttons: treat that as the new normal.
                if (cur != lastSet) { home = cur; lastSet = cur; baseline = Double.NaN }

                // Remove the effect of our own boost, since the mic hears the music too.
                val adj = level - (cur - home) * stepDb
                if (baseline.isNaN()) baseline = adj
                val spike = adj - baseline
                val now = SystemClock.elapsedRealtime()

                if (spike > thr) {
                    quiet = 0
                    baseline += 0.002 * spike // slowly accept a lasting louder room
                    val need = min(maxSteps, ceil((spike - thr) / stepDb).toInt() + 1)
                    if (home + need > cur && now - lastChange > 300) setVol(cur + 1)
                } else if (spike < thr / 2.0) {
                    baseline += (adj - baseline) * 0.03
                    quiet++
                    if (quiet > 15 && cur > home && now - lastChange > 600) setVol(cur - 1)
                }
            }
        } catch (_: InterruptedException) {
        } finally {
            try { rec.stop() } catch (_: Exception) {}
            rec.release()
            if (am.getStreamVolume(AudioManager.STREAM_MUSIC) > home) setVol(home)
        }
    }

    companion object {
        const val CH = "adaptive_volume"
        const val ACTION_STOP = "com.example.adaptivevolume.STOP"
    }
}
