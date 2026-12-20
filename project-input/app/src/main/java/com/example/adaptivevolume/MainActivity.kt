package com.example.adaptivevolume

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast

class MainActivity : Activity() {
    private val prefs by lazy { getSharedPreferences("p", MODE_PRIVATE) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 120, 48, 48)
        }
        root.addView(TextView(this).apply { text = "Adaptive Volume"; textSize = 26f })
        root.addView(TextView(this).apply {
            text = "Play music in any app, then tap Start. When sudden noise appears, the music volume goes up a few steps, then comes back down."
            setPadding(0, 16, 0, 32)
        })
        root.addView(slider("Max extra volume steps", "max", 1, 8, 3))
        root.addView(slider("Noise jump needed to react (dB, lower = more sensitive)", "thr", 3, 15, 6))
        root.addView(Button(this).apply { text = "Start"; setOnClickListener { startIt() } })
        root.addView(Button(this).apply {
            text = "Stop"
            setOnClickListener { stopService(Intent(this@MainActivity, VolumeService::class.java)) }
        })
        setContentView(ScrollView(this).apply { addView(root) })
    }

    private fun slider(label: String, key: String, lo: Int, hi: Int, def: Int): LinearLayout {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, 24, 0, 24) }
        val tv = TextView(this)
        val sb = SeekBar(this).apply { max = hi - lo; progress = prefs.getInt(key, def) - lo }
        fun show() { tv.text = "$label: ${sb.progress + lo}" }
        show()
        sb.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) {
                prefs.edit().putInt(key, p + lo).apply(); show()
            }
            override fun onStartTrackingTouch(s: SeekBar?) {}
            override fun onStopTrackingTouch(s: SeekBar?) {}
        })
        box.addView(tv); box.addView(sb)
        return box
    }

    private fun startIt() {
        val need = mutableListOf<String>()
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED)
            need += Manifest.permission.RECORD_AUDIO
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
            need += Manifest.permission.POST_NOTIFICATIONS
        if (need.isNotEmpty()) requestPermissions(need.toTypedArray(), 1) else launch()
    }

    override fun onRequestPermissionsResult(code: Int, perms: Array<out String>, res: IntArray) {
        super.onRequestPermissionsResult(code, perms, res)
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) launch()
        else Toast.makeText(this, "Microphone permission is needed", Toast.LENGTH_LONG).show()
    }

    private fun launch() {
        startForegroundService(Intent(this, VolumeService::class.java))
        Toast.makeText(this, "Listening", Toast.LENGTH_SHORT).show()
    }
}
