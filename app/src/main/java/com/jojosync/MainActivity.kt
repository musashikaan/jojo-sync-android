package com.jojosync

import android.Manifest
import android.content.Intent
import android.content.SharedPreferences
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.animation.AccelerateInterpolator
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.NotificationManagerCompat
import java.io.File
import kotlin.random.Random

class MainActivity : AppCompatActivity() {

    private val themes = listOf("#E50914", "#FF4D6D", "#9B5DE5", "#F4B400") // kirmizi, pembe, mor, altin
    private val emojis = listOf("❤", "😂", "😱", "🔥")

    private val muted = Color.parseColor("#9A9AA5")
    private val glass = Color.argb(26, 255, 255, 255)
    private val glassStroke = Color.argb(38, 255, 255, 255)
    private val green = Color.parseColor("#2ECC71")
    private var accent = Color.parseColor("#E50914")

    private val ui = Handler(Looper.getMainLooper())
    private lateinit var prefs: SharedPreferences
    private lateinit var frame: FrameLayout
    private lateinit var statusText: TextView
    private lateinit var statusDot: GradientDrawable
    private lateinit var permCard: LinearLayout
    private lateinit var mainBtn: Button
    private lateinit var coupleText: TextView
    private lateinit var partnerText: TextView
    private lateinit var partnerDot: GradientDrawable
    private lateinit var totalText: TextView
    private lateinit var lastText: TextView
    private lateinit var gogogo: TextView
    private lateinit var heart: TextView
    private var dp = 1f
    private var resumed = false
    private var myName = ""
    private lateinit var overlayCard: LinearLayout
    private lateinit var stickerRow: LinearLayout

    // Galeriden / dosyalardan cikartma secme
    private val picker = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNullOrEmpty()) return@registerForActivityResult
        Thread {
            var ok = 0
            for (u in uris) if (StickerStore.add(this, u)) ok++
            runOnUiThread { rebuildStickers(); toast("$ok çıkartma eklendi") }
        }.start()
    }

    // ---------------- Yardimcilar ----------------
    private fun px(v: Int) = (v * dp).toInt()

    private fun rounded(color: Int, radius: Int, strokeColor: Int? = null) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = px(radius).toFloat()
        if (strokeColor != null) setStroke(px(1), strokeColor)
    }

    private fun tv(t: String, size: Float, color: Int = Color.WHITE, bold: Boolean = false): TextView {
        val v = TextView(this)
        v.text = t
        v.textSize = size
        v.setTextColor(color)
        if (bold) v.typeface = Typeface.DEFAULT_BOLD
        return v
    }

    private fun spacer(h: Int): View {
        val v = View(this)
        v.layoutParams = LinearLayout.LayoutParams(-1, px(h))
        return v
    }

    private fun glassCard(): LinearLayout {
        val c = LinearLayout(this)
        c.orientation = LinearLayout.VERTICAL
        c.background = rounded(glass, 18, glassStroke)
        c.setPadding(px(16), px(14), px(16), px(14))
        return c
    }

    private fun darken(color: Int, f: Float) = Color.rgb(
        (Color.red(color) * f).toInt(), (Color.green(color) * f).toInt(), (Color.blue(color) * f).toInt()
    )

    private fun formatClock(sec: Long): String {
        val h = sec / 3600; val m = (sec % 3600) / 60; val s = sec % 60
        return if (h > 0) String.format("%d:%02d:%02d", h, m, s) else String.format("%02d:%02d", m, s)
    }

    private fun formatTotal(sec: Long): String {
        val h = sec / 3600; val m = (sec % 3600) / 60
        return if (h > 0) "$h sa $m dk" else "$m dk"
    }

    // ---------------- Ekran ----------------
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        dp = resources.displayMetrics.density
        prefs = getSharedPreferences("jjs", MODE_PRIVATE)
        accent = Color.parseColor(prefs.getString("accent", themes[0]) ?: themes[0])
        myName = prefs.getString("name", "") ?: ""

        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setPadding(px(22), px(36), px(22), px(28))

        val scroll = ScrollView(this)
        scroll.isFillViewport = true
        scroll.addView(root)

        // Baslik + titreyen ゴゴゴ
        val header = LinearLayout(this)
        header.orientation = LinearLayout.HORIZONTAL
        header.gravity = Gravity.BOTTOM
        header.addView(tv("JoJo Sync", 32f, bold = true))
        gogogo = tv("  ゴゴゴ", 20f, accent, bold = true)
        gogogo.setPadding(0, 0, 0, px(4))
        header.addView(gogogo)
        root.addView(header)
        root.addView(tv("Seni çok seviyorum Hilal ❤", 16f, accent).apply { setPadding(0, px(4), 0, 0) })
        root.addView(spacer(24))

        // Ikiniz karti
        val couple = glassCard()
        couple.gravity = Gravity.CENTER_HORIZONTAL
        coupleText = tv("", 22f, bold = true)
        coupleText.gravity = Gravity.CENTER
        couple.addView(coupleText)
        val partnerRow = LinearLayout(this)
        partnerRow.orientation = LinearLayout.HORIZONTAL
        partnerRow.gravity = Gravity.CENTER
        partnerRow.setPadding(0, px(6), 0, 0)
        partnerDot = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(muted) }
        val pd = View(this)
        pd.background = partnerDot
        pd.layoutParams = LinearLayout.LayoutParams(px(8), px(8)).apply { marginEnd = px(8) }
        partnerRow.addView(pd)
        partnerText = tv("", 13f, muted)
        partnerRow.addView(partnerText)
        couple.addView(partnerRow)
        root.addView(couple)
        root.addView(spacer(12))

        // Istatistik karti: birlikte izleme + kaldigin yer
        val stats = glassCard()
        totalText = tv("", 15f, bold = true)
        lastText = tv("", 13f, muted)
        lastText.setPadding(0, px(4), 0, 0)
        stats.addView(totalText)
        stats.addView(lastText)
        root.addView(stats)
        root.addView(spacer(12))

        // Baglanti durumu
        statusDot = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(muted) }
        val dot = View(this)
        dot.background = statusDot
        dot.layoutParams = LinearLayout.LayoutParams(px(10), px(10)).apply { marginEnd = px(12) }
        statusText = tv(SyncService.lastStatus, 14f, Color.parseColor("#E6E6EA"))
        val statusRow = glassCard()
        statusRow.orientation = LinearLayout.HORIZONTAL
        statusRow.gravity = Gravity.CENTER_VERTICAL
        statusRow.addView(dot)
        statusRow.addView(statusText)
        root.addView(statusRow)
        root.addView(spacer(12))

        // Izin karti (izin verilince gizlenir)
        permCard = LinearLayout(this)
        permCard.orientation = LinearLayout.VERTICAL
        permCard.background = rounded(Color.argb(60, 229, 9, 20), 18, Color.argb(120, 229, 9, 20))
        permCard.setPadding(px(16), px(14), px(16), px(14))
        permCard.addView(tv("İlk kurulum: bildirim erişimi", 14f, bold = true))
        permCard.addView(tv("Netflix'i durdurup oynatabilmek için açılan listede JoJo Sync'i etkinleştir.", 13f, muted).apply {
            setPadding(0, px(4), 0, px(12))
        })
        val permBtn = Button(this)
        permBtn.text = "İzni ver"
        permBtn.isAllCaps = false
        permBtn.setTextColor(Color.WHITE)
        permBtn.background = rounded(Color.TRANSPARENT, 12, Color.WHITE)
        permBtn.stateListAnimator = null
        permBtn.setOnClickListener { startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }
        permCard.addView(permBtn, LinearLayout.LayoutParams(-1, px(44)))
        root.addView(permCard)
        root.addView(spacer(12))

        overlayCard = LinearLayout(this)
        overlayCard.orientation = LinearLayout.VERTICAL
        overlayCard.background = rounded(glass, 18, accent)
        overlayCard.setPadding(px(16), px(14), px(16), px(14))
        overlayCard.addView(tv("Videonun üstünde göster", 14f, bold = true))
        overlayCard.addView(tv("Çıkartmalar, mesajlar ve ❤ balonu Netflix'in üstünde görünsün diye JoJo Sync'e izin ver.", 13f, muted).apply {
            setPadding(0, px(4), 0, px(12))
        })
        val ovBtn = Button(this)
        ovBtn.text = "İzni ver"
        ovBtn.isAllCaps = false
        ovBtn.setTextColor(Color.WHITE)
        ovBtn.background = rounded(Color.TRANSPARENT, 12, Color.WHITE)
        ovBtn.stateListAnimator = null
        ovBtn.setOnClickListener {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
        }
        overlayCard.addView(ovBtn, LinearLayout.LayoutParams(-1, px(44)))
        root.addView(overlayCard)
        root.addView(spacer(12))

        // Tepkiler + 3-2-1
        val actions = glassCard()
        actions.addView(tv("Tepki gönder", 12f, muted).apply { setPadding(0, 0, 0, px(8)) })
        val emojiRow = LinearLayout(this)
        emojiRow.orientation = LinearLayout.HORIZONTAL
        for (e in emojis) {
            val b = tv(e, 26f)
            b.gravity = Gravity.CENTER
            b.background = rounded(glass, 14)
            b.setOnClickListener {
                val s = SyncService.instance
                if (s == null) toast("Önce bağlan") else s.sendReact(e)
            }
            emojiRow.addView(b, LinearLayout.LayoutParams(0, px(54), 1f).apply {
                marginStart = px(4); marginEnd = px(4)
            })
        }
        actions.addView(emojiRow)
        val cdBtn = Button(this)
        cdBtn.text = "Hazır mısın?  3 · 2 · 1  ▶"
        cdBtn.isAllCaps = false
        cdBtn.textSize = 15f
        cdBtn.typeface = Typeface.DEFAULT_BOLD
        cdBtn.setTextColor(Color.WHITE)
        cdBtn.background = rounded(Color.TRANSPARENT, 14, accent)
        cdBtn.stateListAnimator = null
        cdBtn.setOnClickListener {
            val s = SyncService.instance
            if (s == null) toast("Önce bağlan") else s.startCountdown()
        }
        actions.addView(cdBtn, LinearLayout.LayoutParams(-1, px(50)).apply { topMargin = px(12) })

        actions.addView(tv("Çıkartmalar  (gönder: dokun · sil: basılı tut)", 12f, muted).apply { setPadding(0, px(16), 0, px(8)) })
        stickerRow = LinearLayout(this)
        stickerRow.orientation = LinearLayout.HORIZONTAL
        val hs = HorizontalScrollView(this)
        hs.isHorizontalScrollBarEnabled = false
        hs.addView(stickerRow)
        actions.addView(hs)

        actions.addView(tv("Mesaj", 12f, muted).apply { setPadding(0, px(16), 0, px(8)) })
        val chatRow = LinearLayout(this)
        chatRow.orientation = LinearLayout.HORIZONTAL
        val chatIn = EditText(this)
        chatIn.hint = "Bir şey yaz..."
        chatIn.textSize = 15f
        chatIn.setTextColor(Color.WHITE)
        chatIn.setHintTextColor(Color.parseColor("#66666F"))
        chatIn.background = rounded(Color.argb(70, 0, 0, 0), 12)
        chatIn.setPadding(px(14), px(12), px(14), px(12))
        chatIn.isSingleLine = true
        chatRow.addView(chatIn, LinearLayout.LayoutParams(0, -2, 1f))
        val chatBtn = Button(this)
        chatBtn.text = "Gönder"
        chatBtn.isAllCaps = false
        chatBtn.setTextColor(Color.WHITE)
        chatBtn.background = rounded(accent, 12)
        chatBtn.stateListAnimator = null
        chatBtn.setOnClickListener {
            val t = chatIn.text.toString().trim()
            val s = SyncService.instance
            if (s == null) toast("Önce bağlan")
            else if (t.isNotEmpty()) { s.sendChat(t); chatIn.setText("") }
        }
        chatRow.addView(chatBtn, LinearLayout.LayoutParams(-2, px(48)).apply { marginStart = px(8) })
        actions.addView(chatRow)
        root.addView(actions)
        root.addView(spacer(12))

        // Ayarlar
        val settings = glassCard()
        fun field(caption: String, hint: String, value: String): EditText {
            settings.addView(tv(caption, 12f, muted).apply { setPadding(px(2), px(6), 0, px(6)) })
            val e = EditText(this)
            e.hint = hint
            e.setText(value)
            e.textSize = 15f
            e.setTextColor(Color.WHITE)
            e.setHintTextColor(Color.parseColor("#66666F"))
            e.background = rounded(Color.argb(70, 0, 0, 0), 12)
            e.setPadding(px(14), px(12), px(14), px(12))
            e.isSingleLine = true
            e.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            settings.addView(e, LinearLayout.LayoutParams(-1, -2))
            return e
        }
        val server = field("Sunucu", "wss://...onrender.com", prefs.getString("server", "") ?: "")
        val room = field("Oda kodu", "ikinizde aynı olmalı", prefs.getString("room", "") ?: "")
        val name = field("Adın", "Hilal", myName)

        // Tema rengi
        settings.addView(tv("Tema rengi", 12f, muted).apply { setPadding(px(2), px(14), 0, px(8)) })
        val themeRow = LinearLayout(this)
        themeRow.orientation = LinearLayout.HORIZONTAL
        for (hex in themes) {
            val c = Color.parseColor(hex)
            val chip = View(this)
            chip.background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(c)
                if (c == accent) setStroke(px(3), Color.WHITE)
            }
            chip.setOnClickListener {
                prefs.edit().putString("accent", hex).apply()
                recreate()
            }
            themeRow.addView(chip, LinearLayout.LayoutParams(px(36), px(36)).apply { marginEnd = px(14) })
        }
        settings.addView(themeRow)
        root.addView(settings)
        root.addView(spacer(16))

        // Ana buton
        mainBtn = Button(this)
        mainBtn.isAllCaps = false
        mainBtn.textSize = 16f
        mainBtn.typeface = Typeface.DEFAULT_BOLD
        mainBtn.setTextColor(Color.WHITE)
        mainBtn.stateListAnimator = null
        mainBtn.setOnClickListener {
            if (SyncService.isRunning) {
                stopService(Intent(this, SyncService::class.java))
                SyncService.isRunning = false
            } else {
                myName = name.text.toString().trim().ifEmpty { "Sevgilin" }
                prefs.edit()
                    .putString("server", server.text.toString().trim())
                    .putString("room", room.text.toString().trim())
                    .putString("name", myName)
                    .apply()
                if (Build.VERSION.SDK_INT >= 33) {
                    requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
                }
                startForegroundService(Intent(this, SyncService::class.java))
                SyncService.isRunning = true
            }
            refreshAll()
        }
        root.addView(mainBtn, LinearLayout.LayoutParams(-1, px(56)))
        root.addView(spacer(14))
        root.addView(tv("Bağlandıktan sonra Netflix'i açıp izleyebilirsin. Bildirimdeki butonlarla izlerken de tepki ve 3-2-1 gönderebilirsin.", 12f, muted).apply {
            gravity = Gravity.CENTER
        })

        // Gradyan arka plan
        frame = FrameLayout(this)
        frame.background = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(darken(accent, 0.35f), Color.parseColor("#0B0B10"), Color.parseColor("#07070A"))
        )
        frame.fitsSystemWindows = true
        frame.addView(scroll)

        if (savedInstanceState == null) {
            val splash = buildSplash()
            frame.addView(splash)
            setContentView(frame)
            playSplash(splash, root)
        } else {
            setContentView(frame)
        }
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()

    // ---------------- Cikartmalar ----------------
    private fun rebuildStickers() {
        stickerRow.removeAllViews()
        val add = tv("+", 30f, Color.WHITE)
        add.gravity = Gravity.CENTER
        add.background = rounded(glass, 14, glassStroke)
        add.setOnClickListener { picker.launch(arrayOf("image/*")) }
        stickerRow.addView(add, LinearLayout.LayoutParams(px(64), px(64)).apply { marginEnd = px(8) })
        for (f in StickerStore.list(this)) {
            val iv = ImageView(this)
            iv.setImageBitmap(StickerStore.load(f))
            iv.scaleType = ImageView.ScaleType.FIT_CENTER
            iv.setOnClickListener {
                val s = SyncService.instance
                if (s == null) toast("Önce bağlan") else s.sendSticker(f)
            }
            iv.setOnLongClickListener {
                StickerStore.delete(f)
                rebuildStickers()
                toast("Çıkartma silindi")
                true
            }
            stickerRow.addView(iv, LinearLayout.LayoutParams(px(64), px(64)).apply { marginEnd = px(8) })
        }
    }

    private fun floatImage(bmp: android.graphics.Bitmap) {
        val iv = ImageView(this)
        iv.setImageBitmap(bmp)
        iv.alpha = 0f; iv.scaleX = 0.4f; iv.scaleY = 0.4f
        frame.addView(iv, FrameLayout.LayoutParams(px(170), px(170), Gravity.CENTER))
        iv.animate().alpha(1f).scaleX(1f).scaleY(1f)
            .setInterpolator(OvershootInterpolator(1.6f)).setDuration(400)
            .withEndAction {
                iv.animate().alpha(0f).setStartDelay(2200).setDuration(400)
                    .withEndAction { frame.removeView(iv) }.start()
            }.start()
    }

    private fun showChatBubble(text: String) {
        val t = tv(text, 16f)
        t.background = rounded(Color.argb(220, 0, 0, 0), 14)
        t.setPadding(px(14), px(8), px(14), px(8))
        t.alpha = 0f
        frame.addView(t, FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply {
            bottomMargin = px(90)
        })
        t.animate().alpha(1f).setDuration(250).withEndAction {
            t.animate().alpha(0f).setStartDelay(5000).setDuration(400)
                .withEndAction { frame.removeView(t) }.start()
        }.start()
    }

    // ---------------- Guncellemeler ----------------
    private fun refreshAll() {
        // ana buton
        if (SyncService.isRunning) {
            mainBtn.text = "Bağlantıyı kes"
            mainBtn.background = rounded(glass, 28, glassStroke)
        } else {
            mainBtn.text = "Bağlan"
            mainBtn.background = rounded(accent, 28)
        }
        // ikiniz karti
        val me = myName.ifEmpty { "Sen" }
        val partner = SyncService.partnerName ?: "?"
        coupleText.text = "$me  ❤  $partner"
        when {
            !SyncService.isRunning -> { partnerText.text = "bağlı değilsin"; partnerDot.setColor(muted) }
            SyncService.partnerOnline -> { partnerText.text = "${SyncService.partnerName ?: "Sevgilin"} çevrimiçi"; partnerDot.setColor(green) }
            else -> { partnerText.text = "sevgilin bekleniyor..."; partnerDot.setColor(Color.parseColor("#F5A623")) }
        }
        // istatistikler
        totalText.text = "Birlikte izlediniz: ${formatTotal(prefs.getLong("total", 0L))}"
        val lt = prefs.getString("lastTitle", null)
        lastText.text = if (lt == null) "Henüz kayıtlı bölüm yok" else "En son: $lt · ${formatClock(prefs.getLong("lastPos", 0L))}"
    }

    private fun setStatus(s: String) {
        statusText.text = s
        val color = when {
            s.contains("✓") -> green
            s.contains("koptu") || s.contains("hatalı") || s.contains("verilmemiş") || s.contains("gerekli") ->
                Color.parseColor("#FF5A5F")
            s.contains("Durduruldu") || s.contains("Bağlı değil") -> muted
            else -> Color.parseColor("#F5A623")
        }
        statusDot.setColor(color)
        refreshAll()
    }

    private val ticker = object : Runnable {
        override fun run() {
            refreshAll()
            if (resumed) ui.postDelayed(this, 1000)
        }
    }

    // ゴゴゴ titremesi
    private val shake = object : Runnable {
        override fun run() {
            gogogo.translationX = Random.nextInt(-2, 3) * dp
            gogogo.translationY = Random.nextInt(-2, 3) * dp
            gogogo.alpha = 0.55f + Random.nextFloat() * 0.45f
            if (resumed) ui.postDelayed(this, 70)
        }
    }

    override fun onResume() {
        super.onResume()
        resumed = true
        val granted = NotificationManagerCompat.getEnabledListenerPackages(this).contains(packageName)
        permCard.visibility = if (granted) View.GONE else View.VISIBLE
        overlayCard.visibility = if (Settings.canDrawOverlays(this)) View.GONE else View.VISIBLE
        SyncService.instance?.refreshOverlay()
        rebuildStickers()
        setStatus(SyncService.lastStatus)
        SyncService.onStatus = { s -> setStatus(s) }
        SyncService.onEvent = { type, data ->
            when (type) {
                "partner-joined" -> { refreshAll(); flyHearts() }
                "partner" -> refreshAll()
                "react" -> floatEmoji(data ?: "❤")
                "countdown" -> showCountdown()
                "sticker" -> {
                    rebuildStickers()
                    data?.let { path -> StickerStore.load(File(path))?.let { floatImage(it) } }
                }
                "chat" -> showChatBubble(data ?: "")
            }
        }
        ui.post(ticker)
        ui.post(shake)
    }

    override fun onPause() {
        super.onPause()
        resumed = false
        ui.removeCallbacks(ticker)
        ui.removeCallbacks(shake)
        SyncService.onStatus = null
        SyncService.onEvent = null
    }

    // ---------------- Animasyonlar ----------------
    private fun overlayText(t: String, size: Float, color: Int = Color.WHITE): TextView {
        val v = tv(t, size, color, bold = true)
        v.gravity = Gravity.CENTER
        frame.addView(v, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))
        return v
    }

    // Biri odaya girince kalpler ucusur
    private fun flyHearts() {
        val w = frame.width.takeIf { it > 0 } ?: return
        val h = frame.height.toFloat()
        repeat(14) { i ->
            val v = tv("❤", (18 + Random.nextInt(18)).toFloat(), if (i % 2 == 0) accent else Color.parseColor("#FF4D6D"))
            frame.addView(v, FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.START))
            v.translationX = Random.nextInt(w - px(40)).toFloat()
            v.translationY = px(40).toFloat()
            v.alpha = 0f
            v.animate()
                .translationY(-h * (0.5f + Random.nextFloat() * 0.4f))
                .translationXBy((Random.nextInt(-60, 61)) * dp)
                .alpha(1f)
                .setStartDelay(i * 90L)
                .setDuration(1800)
                .setInterpolator(DecelerateInterpolator())
                .withEndAction {
                    v.animate().alpha(0f).setStartDelay(0).setDuration(400)
                        .withEndAction { frame.removeView(v) }.start()
                }
                .start()
        }
    }

    // Tepki: buyuk emoji alttan yukari suzulur
    private fun floatEmoji(e: String) {
        val v = overlayText(e, 72f)
        v.translationY = px(160).toFloat()
        v.scaleX = 0.4f; v.scaleY = 0.4f
        v.alpha = 0f
        v.animate().translationY(-px(80).toFloat()).scaleX(1.2f).scaleY(1.2f).alpha(1f)
            .setInterpolator(OvershootInterpolator(1.5f)).setDuration(600)
            .withEndAction {
                v.animate().translationYBy(-px(120).toFloat()).alpha(0f).setDuration(700)
                    .setInterpolator(AccelerateInterpolator())
                    .withEndAction { frame.removeView(v) }.start()
            }.start()
    }

    // 3 - 2 - 1 - ▶
    private fun showCountdown() {
        val steps = listOf("3", "2", "1", "▶")
        steps.forEachIndexed { i, s ->
            ui.postDelayed({
                val v = overlayText(s, 120f, if (s == "▶") accent else Color.WHITE)
                v.scaleX = 0.3f; v.scaleY = 0.3f; v.alpha = 0f
                v.animate().scaleX(1f).scaleY(1f).alpha(1f)
                    .setInterpolator(OvershootInterpolator(2f)).setDuration(350)
                    .withEndAction {
                        v.animate().alpha(0f).scaleX(1.4f).scaleY(1.4f).setStartDelay(350).setDuration(250)
                            .withEndAction { frame.removeView(v) }.start()
                    }.start()
            }, i * 1000L)
        }
    }

    // ---------------- Acilis ekrani ----------------
    private fun buildSplash(): LinearLayout {
        heart = tv("❤", 72f, accent)
        heart.gravity = Gravity.CENTER
        val title = tv("JoJo Sync", 36f, bold = true)
        title.gravity = Gravity.CENTER
        val sub = tv("Seni çok seviyorum Hilal", 17f, Color.parseColor("#FF4D6D"))
        sub.gravity = Gravity.CENTER
        sub.setPadding(0, px(8), 0, 0)

        val splash = LinearLayout(this)
        splash.orientation = LinearLayout.VERTICAL
        splash.gravity = Gravity.CENTER
        splash.background = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(darken(accent, 0.35f), Color.parseColor("#0B0B10"))
        )
        splash.isClickable = true
        splash.layoutParams = FrameLayout.LayoutParams(-1, -1)
        for (v in listOf(heart, title, sub)) {
            v.alpha = 0f
            v.translationY = px(40).toFloat()
            splash.addView(v)
        }
        heart.scaleX = 0.5f
        heart.scaleY = 0.5f
        return splash
    }

    private fun playSplash(splash: LinearLayout, content: View) {
        content.alpha = 0f
        content.translationY = px(40).toFloat()
        val smooth = DecelerateInterpolator(2f)

        heart.animate().alpha(1f).translationY(0f).scaleX(1f).scaleY(1f)
            .setInterpolator(OvershootInterpolator(2f)).setDuration(700).start()
        splash.getChildAt(1).animate().alpha(1f).translationY(0f)
            .setInterpolator(smooth).setStartDelay(300).setDuration(600).start()
        splash.getChildAt(2).animate().alpha(1f).translationY(0f)
            .setInterpolator(smooth).setStartDelay(500).setDuration(600).start()
        splash.postDelayed({ beat(2) }, 1000)
        splash.postDelayed({
            splash.animate().translationY(-splash.height.toFloat())
                .setInterpolator(DecelerateInterpolator(1.5f)).setDuration(650)
                .withEndAction { frame.removeView(splash) }
                .start()
            content.animate().alpha(1f).translationY(0f)
                .setInterpolator(smooth).setStartDelay(150).setDuration(600).start()
        }, 2100)
    }

    private fun beat(times: Int) {
        if (times <= 0) return
        heart.animate().scaleX(1.18f).scaleY(1.18f).setStartDelay(0).setDuration(160)
            .setInterpolator(DecelerateInterpolator())
            .withEndAction {
                heart.animate().scaleX(1f).scaleY(1f).setDuration(200)
                    .withEndAction { beat(times - 1) }.start()
            }.start()
    }
}
