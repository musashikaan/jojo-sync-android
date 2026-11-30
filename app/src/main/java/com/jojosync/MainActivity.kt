package com.jojosync

import android.Manifest
import android.content.Intent
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
import android.view.Gravity
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.NotificationManagerCompat

class MainActivity : AppCompatActivity() {

    private lateinit var statusText: TextView
    private lateinit var accessBtn: Button

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val prefs = getSharedPreferences("jjs", MODE_PRIVATE)
        val pad = (16 * resources.displayMetrics.density).toInt()

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad * 2, pad, pad)
            setBackgroundColor(Color.parseColor("#141414"))
            fitsSystemWindows = true
        }

        fun label(t: String, size: Float = 15f) = TextView(this).apply {
            text = t; textSize = size; setTextColor(Color.WHITE); setPadding(0, pad / 2, 0, pad / 4)
        }
        fun input(hint: String, value: String) = EditText(this).apply {
            this.hint = hint; setText(value); setTextColor(Color.WHITE); setHintTextColor(Color.GRAY)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        }
        fun button(t: String) = Button(this).apply {
            text = t; setBackgroundColor(Color.parseColor("#E50914")); setTextColor(Color.WHITE)
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = pad / 2 }
        }

        root.addView(label("JoJo Sync ❤", 26f).apply { gravity = Gravity.CENTER })

        accessBtn = button("1) Bildirim erisimi ver")
        accessBtn.setOnClickListener {
            startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        }
        root.addView(accessBtn)

        val server = input("Sunucu (wss://...onrender.com)", prefs.getString("server", "") ?: "")
        val room = input("Oda kodu (ikinizde ayni)", prefs.getString("room", "") ?: "")
        val name = input("Adin", prefs.getString("name", "") ?: "")
        root.addView(label("Sunucu adresi")); root.addView(server)
        root.addView(label("Oda kodu")); root.addView(room)
        root.addView(label("Adin")); root.addView(name)

        val startBtn = button("2) Baglan")
        startBtn.setOnClickListener {
            prefs.edit()
                .putString("server", server.text.toString().trim())
                .putString("room", room.text.toString().trim())
                .putString("name", name.text.toString().trim().ifEmpty { "Sevgilin" })
                .apply()
            if (Build.VERSION.SDK_INT >= 33) {
                requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
            }
            stopService(Intent(this, SyncService::class.java))
            startForegroundService(Intent(this, SyncService::class.java))
        }
        root.addView(startBtn)

        val stopBtn = button("Durdur").apply { setBackgroundColor(Color.DKGRAY) }
        stopBtn.setOnClickListener { stopService(Intent(this, SyncService::class.java)) }
        root.addView(stopBtn)

        statusText = label(SyncService.lastStatus, 16f).apply { setPadding(0, pad, 0, 0) }
        root.addView(statusText)

        root.addView(label("\nBaglandiktan sonra Netflix uygulamasini ac ve izle. Bu uygulama arka planda calisir.", 13f).apply {
            setTextColor(Color.LTGRAY)
        })

        setContentView(root)
    }

    override fun onResume() {
        super.onResume()
        val granted = NotificationManagerCompat.getEnabledListenerPackages(this).contains(packageName)
        accessBtn.text = if (granted) "1) Bildirim erisimi verildi ✓" else "1) Bildirim erisimi ver"
        statusText.text = SyncService.lastStatus
        SyncService.onStatus = { s -> statusText.text = s }
    }

    override fun onPause() {
        super.onPause()
        SyncService.onStatus = null
    }
}
