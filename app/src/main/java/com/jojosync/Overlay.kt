package com.jojosync

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.view.animation.AccelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.abs

// Netflix'in (ve diger uygulamalarin) ustunde gorunen yuzen balon, panel, cikartma ve mesajlar
class Overlay(private val service: SyncService) {

    private val wm = service.getSystemService(WindowManager::class.java)
    private val dp = service.resources.displayMetrics.density
    private fun px(v: Int) = (v * dp).toInt()

    private var bubble: View? = null
    private var panel: View? = null
    private var activeChats = 0

    fun can(): Boolean = Settings.canDrawOverlays(service)

    private fun accent(): Int = try {
        Color.parseColor(service.getSharedPreferences("jjs", 0).getString("accent", "#E50914"))
    } catch (e: Exception) { Color.parseColor("#E50914") }

    private fun params(w: Int, h: Int, flags: Int) = WindowManager.LayoutParams(
        w, h, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, flags, PixelFormat.TRANSLUCENT
    )

    private fun safeRemove(v: View?) {
        if (v == null) return
        try { wm.removeView(v) } catch (_: Exception) {}
    }

    private fun roundBg(color: Int, radius: Int) = GradientDrawable().apply {
        setColor(color); cornerRadius = px(radius).toFloat()
    }

    // ---------------- Yuzen balon ----------------
    fun showBubble() {
        if (!can() || bubble != null) return
        val b = TextView(service)
        b.text = "❤"
        b.textSize = 22f
        b.gravity = Gravity.CENTER
        b.setTextColor(Color.WHITE)
        b.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(accent())
            setStroke(px(2), Color.WHITE)
        }
        b.alpha = 0.9f

        val p = params(px(52), px(52), WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE)
        p.gravity = Gravity.TOP or Gravity.START
        p.x = px(8)
        p.y = px(220)

        var downX = 0f; var downY = 0f; var startX = 0; var startY = 0; var moved = false
        b.setOnTouchListener { _, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> {
                    downX = e.rawX; downY = e.rawY; startX = p.x; startY = p.y; moved = false
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = e.rawX - downX; val dy = e.rawY - downY
                    if (abs(dx) > px(6) || abs(dy) > px(6)) moved = true
                    p.x = startX + dx.toInt(); p.y = startY + dy.toInt()
                    try { wm.updateViewLayout(b, p) } catch (_: Exception) {}
                }
                MotionEvent.ACTION_UP -> if (!moved) togglePanel()
            }
            true
        }
        try { wm.addView(b, p); bubble = b } catch (_: Exception) {}
    }

    // ---------------- Panel: emoji, cikartma, mesaj ----------------
    fun togglePanel() {
        if (panel != null) hidePanel() else showPanel()
    }

    fun hidePanel() {
        safeRemove(panel)
        panel = null
    }

    private fun showPanel() {
        val box = LinearLayout(service)
        box.orientation = LinearLayout.VERTICAL
        box.background = roundBg(Color.argb(240, 18, 18, 24), 20)
        box.setPadding(px(14), px(12), px(14), px(14))

        // Baslik
        val header = LinearLayout(service)
        header.orientation = LinearLayout.HORIZONTAL
        header.gravity = Gravity.CENTER_VERTICAL
        val title = TextView(service)
        title.text = "JoJo Sync ❤"
        title.setTextColor(Color.WHITE)
        title.textSize = 15f
        title.typeface = Typeface.DEFAULT_BOLD
        header.addView(title, LinearLayout.LayoutParams(0, -2, 1f))
        val cd = TextView(service)
        cd.text = "3·2·1 ▶"
        cd.setTextColor(Color.WHITE)
        cd.textSize = 13f
        cd.background = roundBg(accent(), 12)
        cd.setPadding(px(10), px(5), px(10), px(5))
        cd.setOnClickListener { service.startCountdown(); hidePanel() }
        header.addView(cd)
        val close = TextView(service)
        close.text = "✕"
        close.setTextColor(Color.WHITE)
        close.textSize = 18f
        close.setPadding(px(14), px(2), px(4), px(2))
        close.setOnClickListener { hidePanel() }
        header.addView(close)
        box.addView(header)

        // Emoji + cikartmalar
        val row = LinearLayout(service)
        row.orientation = LinearLayout.HORIZONTAL
        row.gravity = Gravity.CENTER_VERTICAL
        for (e in listOf("❤", "😂", "😱", "🔥")) {
            val t = TextView(service)
            t.text = e
            t.textSize = 26f
            t.setPadding(px(4), 0, px(8), 0)
            t.setOnClickListener { service.sendReact(e) }
            row.addView(t)
        }
        val stickers = StickerStore.list(service)
        for (f in stickers) {
            val iv = ImageView(service)
            iv.setImageBitmap(StickerStore.load(f))
            iv.scaleType = ImageView.ScaleType.FIT_CENTER
            iv.setOnClickListener { service.sendSticker(f); hidePanel() }
            row.addView(iv, LinearLayout.LayoutParams(px(64), px(64)).apply { marginEnd = px(6) })
        }
        val hs = HorizontalScrollView(service)
        hs.isHorizontalScrollBarEnabled = false
        hs.addView(row)
        box.addView(hs, LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(10) })
        if (stickers.isEmpty()) {
            val hint = TextView(service)
            hint.text = "Çıkartma eklemek için JoJo Sync uygulamasını aç → Çıkartmalar → +"
            hint.setTextColor(Color.parseColor("#9A9AA5"))
            hint.textSize = 12f
            box.addView(hint)
        }

        // Mesaj yazma
        val inputRow = LinearLayout(service)
        inputRow.orientation = LinearLayout.HORIZONTAL
        inputRow.gravity = Gravity.CENTER_VERTICAL
        val input = EditText(service)
        input.hint = "Mesaj yaz..."
        input.setTextColor(Color.WHITE)
        input.setHintTextColor(Color.parseColor("#77777F"))
        input.background = roundBg(Color.argb(255, 40, 40, 48), 14)
        input.setPadding(px(14), px(10), px(14), px(10))
        input.isSingleLine = true
        input.imeOptions = EditorInfo.IME_ACTION_SEND
        fun doSend() {
            val t = input.text.toString().trim()
            if (t.isNotEmpty()) { service.sendChat(t); input.setText("") }
        }
        input.setOnEditorActionListener { _, _, _ -> doSend(); true }
        inputRow.addView(input, LinearLayout.LayoutParams(0, -2, 1f))
        val send = TextView(service)
        send.text = "Gönder"
        send.setTextColor(Color.WHITE)
        send.typeface = Typeface.DEFAULT_BOLD
        send.background = roundBg(accent(), 14)
        send.setPadding(px(14), px(10), px(14), px(10))
        send.setOnClickListener { doSend() }
        inputRow.addView(send, LinearLayout.LayoutParams(-2, -2).apply { marginStart = px(8) })
        box.addView(inputRow, LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(10) })

        val wrap = FrameLayout(service)
        wrap.setPadding(px(10), 0, px(10), px(10))
        wrap.addView(box)

        // Odaklanabilir (klavye acilsin), disariya dokunmalar alttaki uygulamaya gitsin
        val p = params(-1, -2, WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL)
        p.gravity = Gravity.BOTTOM
        p.softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
        try { wm.addView(wrap, p); panel = wrap } catch (_: Exception) {}
    }

    // ---------------- Gelen / giden seyler ----------------
    fun showSticker(bmp: Bitmap, mine: Boolean) {
        if (!can()) return
        val iv = ImageView(service)
        iv.setImageBitmap(bmp)
        iv.alpha = 0f; iv.scaleX = 0.4f; iv.scaleY = 0.4f
        val size = px(if (mine) 90 else 170)
        val p = params(size, size,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE)
        if (mine) {
            p.gravity = Gravity.BOTTOM or Gravity.END
            p.x = px(16); p.y = px(140)
        } else {
            p.gravity = Gravity.CENTER
        }
        try { wm.addView(iv, p) } catch (_: Exception) { return }
        iv.animate().alpha(1f).scaleX(1f).scaleY(1f)
            .setInterpolator(OvershootInterpolator(1.6f)).setDuration(400)
            .withEndAction {
                iv.animate().alpha(0f).setStartDelay(2600).setDuration(400)
                    .withEndAction { safeRemove(iv) }.start()
            }.start()
    }

    fun floatEmoji(e: String) {
        if (!can()) return
        val t = TextView(service)
        t.text = e
        t.textSize = 70f
        t.alpha = 0f
        t.translationY = px(80).toFloat()
        val p = params(-2, -2,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE)
        p.gravity = Gravity.CENTER
        try { wm.addView(t, p) } catch (_: Exception) { return }
        t.animate().alpha(1f).translationY(0f).setInterpolator(OvershootInterpolator()).setDuration(450)
            .withEndAction {
                t.animate().alpha(0f).translationY(-px(120).toFloat()).setStartDelay(600).setDuration(700)
                    .setInterpolator(AccelerateInterpolator())
                    .withEndAction { safeRemove(t) }.start()
            }.start()
    }

    // Mesaj: videonun altinda altyazi gibi
    fun showChat(from: String, text: String, mine: Boolean) {
        if (!can()) return
        val t = TextView(service)
        t.text = "$from: $text"
        t.setTextColor(Color.WHITE)
        t.textSize = 16f
        t.maxLines = 3
        t.background = roundBg(if (mine) Color.argb(200, 60, 60, 70) else Color.argb(220, 0, 0, 0), 14)
        t.setPadding(px(14), px(8), px(14), px(8))
        t.alpha = 0f
        val p = params(-2, -2,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE)
        p.gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
        p.y = px(70) + activeChats * px(52)
        activeChats++
        try { wm.addView(t, p) } catch (_: Exception) { activeChats--; return }
        t.animate().alpha(1f).setDuration(250).withEndAction {
            t.animate().alpha(0f).setStartDelay(6000).setDuration(400).withEndAction {
                safeRemove(t)
                activeChats = (activeChats - 1).coerceAtLeast(0)
            }.start()
        }.start()
    }

    fun destroy() {
        hidePanel()
        safeRemove(bubble)
        bubble = null
    }
}
