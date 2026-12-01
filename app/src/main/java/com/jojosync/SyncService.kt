package com.jojosync

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ComponentName
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.ServiceInfo
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import androidx.core.app.NotificationCompat
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONObject
import java.io.File
import java.util.concurrent.TimeUnit
import kotlin.math.abs

class SyncService : Service() {

    companion object {
        const val NETFLIX = "com.netflix.mediaclient"
        const val CHANNEL = "jojo_sync"
        const val CHANNEL_REACT = "jojo_react"
        const val ACTION_REACT = "com.jojosync.REACT"
        const val ACTION_COUNTDOWN = "com.jojosync.COUNTDOWN"

        var onStatus: ((String) -> Unit)? = null
        var onEvent: ((String, String?) -> Unit)? = null
        var lastStatus = "Bağlı değil"
        var isRunning = false
        var instance: SyncService? = null
        var partnerName: String? = null
        var partnerOnline = false
    }

    private val main = Handler(Looper.getMainLooper())
    private val client = OkHttpClient.Builder().pingInterval(20, TimeUnit.SECONDS).build()
    private var ws: WebSocket? = null
    private var controller: MediaController? = null
    private lateinit var msm: MediaSessionManager
    private lateinit var listenerComp: ComponentName
    private lateinit var prefs: SharedPreferences

    private var server = ""
    private var room = ""
    private var name = ""

    private var suppressUntil = 0L
    private var lastState = -1
    private var iAmBuffering = false
    private var partnerBuffering = false
    private var resumeAfterPartner = false
    private var connectedToRoom = false
    private var active = false
    private var overlay: Overlay? = null
    private var retryDelay = 2000L          // 2 sn'den baslayip 30 sn'ye kadar artar
    private var retryPending = false
    private var beatCount = 0
    private val clientId by lazy {
        prefs.getString("clientId", null) ?: java.util.UUID.randomUUID().toString().also {
            prefs.edit().putString("clientId", it).apply()
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Bildirimdeki butonlar (tepki / 3-2-1)
        val action = intent?.action
        if (action == ACTION_REACT || action == ACTION_COUNTDOWN) {
            if (!active) { stopSelf(); return START_NOT_STICKY }
            if (action == ACTION_REACT) sendReact(intent?.getStringExtra("emoji") ?: "❤")
            else startCountdown()
            return START_STICKY
        }

        prefs = getSharedPreferences("jjs", MODE_PRIVATE)
        server = prefs.getString("server", "") ?: ""
        room = prefs.getString("room", "") ?: ""
        name = prefs.getString("name", "Sevgilin") ?: "Sevgilin"

        startAsForeground()
        if (active) { overlay?.showBubble(); return START_STICKY }
        active = true
        isRunning = true
        instance = this
        overlay = Overlay(this)
        overlay?.showBubble()

        msm = getSystemService(MediaSessionManager::class.java)
        listenerComp = ComponentName(this, NetflixListener::class.java)
        try {
            msm.addOnActiveSessionsChangedListener(sessionsListener, listenerComp, main)
            refreshController(msm.getActiveSessions(listenerComp))
        } catch (e: SecurityException) {
            status("Bildirim erişimi verilmemiş! Önce izni ver.")
            stopSelf()
            return START_NOT_STICKY
        }

        connect()
        main.post(heartbeat)
        return START_STICKY
    }

    override fun onDestroy() {
        active = false
        isRunning = false
        if (instance === this) instance = null
        partnerOnline = false
        main.removeCallbacksAndMessages(null)
        ws?.close(1000, null)
        ws = null
        controller?.unregisterCallback(callback)
        overlay?.destroy()
        overlay = null
        try { msm.removeOnActiveSessionsChangedListener(sessionsListener) } catch (_: Exception) {}
        status("Durduruldu")
        event("partner")
        super.onDestroy()
    }

    // ---------------- Bildirimler ----------------
    private fun startAsForeground() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, "JoJo Sync", NotificationManager.IMPORTANCE_LOW)
        )
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_REACT, "Tepkiler", NotificationManager.IMPORTANCE_HIGH)
        )
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE
        )
        val n = NotificationCompat.Builder(this, CHANNEL)
            .setContentTitle("JoJo Sync çalışıyor ❤")
            .setContentText("Netflix senkron · oda $room")
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentIntent(open)
            .setOngoing(true)
            .addAction(0, "❤", actionIntent(ACTION_REACT, "❤", 1))
            .addAction(0, "😂", actionIntent(ACTION_REACT, "😂", 2))
            .addAction(0, "3-2-1 ▶", actionIntent(ACTION_COUNTDOWN, null, 3))
            .build()
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(1, n)
        }
    }

    private fun actionIntent(action: String, emoji: String?, req: Int): PendingIntent {
        val i = Intent(this, SyncService::class.java).setAction(action)
        if (emoji != null) i.putExtra("emoji", emoji)
        return PendingIntent.getService(
            this, req, i, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
    }

    private fun showReactNotification(from: String, emoji: String) {
        try {
            val n = NotificationCompat.Builder(this, CHANNEL_REACT)
                .setSmallIcon(android.R.drawable.ic_media_play)
                .setContentTitle("$from $emoji")
                .setContentText("sana bir tepki gönderdi")
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setAutoCancel(true)
                .setTimeoutAfter(4000)
                .build()
            getSystemService(NotificationManager::class.java).notify(2, n)
        } catch (_: Exception) {}
    }

    private fun vibrate(vararg pattern: Long) {
        try {
            @Suppress("DEPRECATION")
            val v = getSystemService(Vibrator::class.java) ?: return
            if (v.hasVibrator()) v.vibrate(VibrationEffect.createWaveform(pattern, -1))
        } catch (_: Exception) {}
    }

    private fun status(s: String) {
        lastStatus = s
        main.post { onStatus?.invoke(s) }
    }

    private fun event(type: String, data: String? = null) {
        main.post { onEvent?.invoke(type, data) }
    }

    // ---------------- Netflix medya oturumu ----------------
    private val sessionsListener =
        MediaSessionManager.OnActiveSessionsChangedListener { list -> refreshController(list) }

    private fun refreshController(list: List<MediaController>?) {
        val c = list?.firstOrNull { it.packageName == NETFLIX }
        if (c != null && controller != null && c.sessionToken == controller?.sessionToken) return
        controller?.unregisterCallback(callback)
        controller = c
        lastState = c?.playbackState?.state ?: -1
        c?.registerCallback(callback, main)
        updateStatus()
    }

    private fun updateStatus() {
        val nf = if (controller != null) "Netflix bulundu ✓" else "Netflix'te bir bölüm aç"
        val srv = if (connectedToRoom) "Odaya bağlı ✓" else "Sunucuya bağlanıyor..."
        status("$srv\n$nf")
    }

    private val callback = object : MediaController.Callback() {
        override fun onPlaybackStateChanged(state: PlaybackState?) {
            val s = state?.state ?: return
            if (s == lastState) return
            val prev = lastState
            lastState = s
            if (s == PlaybackState.STATE_PAUSED) saveNote()
            if (System.currentTimeMillis() < suppressUntil) return
            when (s) {
                PlaybackState.STATE_PLAYING ->
                    if (iAmBuffering) { iAmBuffering = false; send("buffer-end") } else send("play")
                PlaybackState.STATE_PAUSED -> send("pause")
                PlaybackState.STATE_BUFFERING ->
                    if (prev == PlaybackState.STATE_PLAYING) { iAmBuffering = true; send("buffer") }
            }
        }

        override fun onSessionDestroyed() {
            controller = null
            updateStatus()
        }
    }

    private fun position(): Double? {
        val st = controller?.playbackState ?: return null
        if (st.position <= 0L) return null
        var pos = st.position.toDouble()
        if (st.state == PlaybackState.STATE_PLAYING && st.lastPositionUpdateTime > 0) {
            pos += (SystemClock.elapsedRealtime() - st.lastPositionUpdateTime) * st.playbackSpeed
        }
        return pos / 1000.0
    }

    private fun canSeek(): Boolean {
        val actions = controller?.playbackState?.actions ?: return false
        return actions and PlaybackState.ACTION_SEEK_TO != 0L
    }

    private fun cmd(block: MediaController.TransportControls.() -> Unit) {
        suppressUntil = System.currentTimeMillis() + 1500
        controller?.transportControls?.block()
    }

    private fun seekIfNeeded(time: Double?, threshold: Double = 1.0) {
        if (time == null || !canSeek()) return
        val p = position() ?: return
        if (abs(p - time) > threshold) cmd { seekTo((time * 1000).toLong()) }
    }

    // Kaldigin yer: bolum adi + dakika
    private fun saveNote() {
        val pos = position() ?: return
        val md = controller?.metadata
        val title = listOfNotNull(
            md?.getString(MediaMetadata.METADATA_KEY_TITLE),
            md?.getString(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE)
        ).filter { it.isNotBlank() }.distinct().joinToString(" · ")
        prefs.edit()
            .putString("lastTitle", title.ifBlank { "Netflix" })
            .putLong("lastPos", pos.toLong())
            .apply()
    }

    // ---------------- Tepkiler ve 3-2-1 ----------------
    private fun appVisible() = onEvent != null

    fun refreshOverlay() { overlay?.showBubble() }

    fun sendReact(emoji: String) {
        ws?.send(JSONObject().put("type", "react").put("emoji", emoji).put("from", name).toString())
        if (appVisible()) event("react", emoji) else overlay?.floatEmoji(emoji)
    }

    fun sendSticker(f: File) {
        try {
            ws?.send(JSONObject().put("type", "sticker").put("data", StickerStore.toDataUrl(f))
                .put("from", name).toString())
            if (!appVisible()) StickerStore.load(f)?.let { overlay?.showSticker(it, true) }
            event("sticker", f.path)
        } catch (_: Exception) {}
    }

    fun sendChat(text: String) {
        ws?.send(JSONObject().put("type", "chat").put("text", text).put("from", name).toString())
        if (!appVisible()) overlay?.showChat("Sen", text, true)
        event("chat", "Sen: $text")
    }

    private fun showBigNotification(title: String, text: String, picture: android.graphics.Bitmap?) {
        try {
            val b = NotificationCompat.Builder(this, CHANNEL_REACT)
                .setSmallIcon(android.R.drawable.ic_media_play)
                .setContentTitle(title)
                .setContentText(text)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setAutoCancel(true)
                .setTimeoutAfter(6000)
            if (picture != null) b.setLargeIcon(picture)
                .setStyle(NotificationCompat.BigPictureStyle().bigPicture(picture))
            getSystemService(NotificationManager::class.java).notify(3, b.build())
        } catch (_: Exception) {}
    }

    fun startCountdown() {
        send("countdown")
        doCountdown(null)
    }

    private fun doCountdown(time: Double?) {
        if (controller != null) {
            cmd { pause() }
            seekIfNeeded(time)
        }
        vibrate(0, 80, 920, 80, 920, 80, 920, 350)
        event("countdown")
        main.postDelayed({ cmd { play() } }, 3000)
    }

    // ---------------- Sunucu ----------------
    private fun connect() {
        if (!active) return
        if (server.isBlank() || room.isBlank()) { status("Sunucu ve oda kodu gerekli"); return }
        status("Sunucuya bağlanıyor... (ilk seferde 1 dk sürebilir)")
        val req = try { Request.Builder().url(server).build() } catch (e: Exception) {
            status("Sunucu adresi hatalı: wss:// ile başlamalı"); return
        }
        ws?.cancel()
        ws = client.newWebSocket(req, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                webSocket.send(JSONObject().put("type", "join").put("room", room).put("from", name)
                    .put("id", clientId).toString())
                main.post { retryDelay = 2000L }
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                main.post {
                    if (webSocket !== ws) return@post   // eski baglantidan gelen mesaji yok say
                    try { onRemote(JSONObject(text)) } catch (_: Exception) {}
                }
            }

            // Sunucu kapatmak isterse (ornegin Render yeniden basladiginda) hemen kapat ve yeniden baglan
            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                webSocket.close(1000, null)
                retry(webSocket)
            }
            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) = retry(webSocket)
            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) = retry(webSocket)
        })
    }

    private fun retry(from: WebSocket) {
        main.post {
            if (from !== ws || retryPending) return@post   // eski soket ya da zaten planlandi
            connectedToRoom = false
            partnerOnline = false
            event("partner")
            if (active) {
                retryPending = true
                status("Bağlantı koptu, tekrar deneniyor...")
                main.postDelayed({
                    retryPending = false
                    connect()
                }, retryDelay)
                retryDelay = (retryDelay * 2).coerceAtMost(30000L)
            }
        }
    }

    private fun send(type: String, paused: Boolean? = null) {
        val o = JSONObject().put("type", type).put("from", name)
        position()?.let { o.put("time", it) }
        paused?.let { o.put("paused", it) }
        ws?.send(o.toString())
    }

    private fun JSONObject.timeOrNull(): Double? = if (has("time")) optDouble("time") else null

    private fun onRemote(m: JSONObject) {
        val time = m.timeOrNull()
        val type = m.optString("type")
        val from = m.optString("from")
        if (from.isNotBlank() && type != "joined") partnerName = from
        val who = partnerName ?: "Sevgilin"

        when (type) {
            "joined" -> {
                connectedToRoom = true
                partnerOnline = m.optInt("count", 1) > 1
                updateStatus()
                event("partner")
            }
            "peer-joined" -> {
                connectedToRoom = true
                partnerOnline = true
                status("Odaya bağlı ✓ - $who katıldı ❤")
                send("hello")
                if (controller != null) send("state", lastState != PlaybackState.STATE_PLAYING)
                event("partner-joined")
            }
            "hello" -> {
                partnerOnline = true
                event("partner-joined")
            }
            "peer-left" -> {
                partnerOnline = false
                status("Odaya bağlı ✓ - $who ayrıldı")
                event("partner")
            }
            "state" -> {
                seekIfNeeded(time)
                val paused = m.optBoolean("paused", true)
                main.postDelayed({ cmd { if (paused) pause() else play() } }, 400)
            }
            "play" -> {
                seekIfNeeded(time)
                main.postDelayed({ cmd { play() } }, 300)
            }
            "pause" -> {
                cmd { pause() }
                seekIfNeeded(time)
                vibrate(0, 60)
            }
            "seek" -> seekIfNeeded(time)
            "buffer" -> {
                partnerBuffering = true
                if (lastState == PlaybackState.STATE_PLAYING) {
                    resumeAfterPartner = true
                    cmd { pause() }
                }
            }
            "buffer-end" -> {
                partnerBuffering = false
                if (resumeAfterPartner) {
                    resumeAfterPartner = false
                    seekIfNeeded(time)
                    main.postDelayed({ cmd { play() } }, 300)
                }
            }
            "heartbeat" -> {
                val p = position()
                if (time != null && p != null && lastState == PlaybackState.STATE_PLAYING &&
                    !partnerBuffering && time - p > 2
                ) seekIfNeeded(time, 2.0)
            }
            "react" -> {
                val emoji = m.optString("emoji", "❤")
                vibrate(0, 40, 80, 40)
                when {
                    appVisible() -> event("react", emoji)
                    overlay?.can() == true -> overlay?.floatEmoji(emoji)
                    else -> showReactNotification(who, emoji)
                }
            }
            "sticker" -> {
                val data = m.optString("data")
                val f = StickerStore.saveReceived(this, data) ?: return
                val bmp = StickerStore.load(f)
                vibrate(0, 40, 80, 40)
                when {
                    appVisible() -> event("sticker", f.path)
                    overlay?.can() == true && bmp != null -> overlay?.showSticker(bmp, false)
                    else -> showBigNotification(who, "bir çıkartma gönderdi", bmp)
                }
            }
            "chat" -> {
                val text = m.optString("text")
                vibrate(0, 50)
                when {
                    appVisible() -> event("chat", "$who: $text")
                    overlay?.can() == true -> overlay?.showChat(who, text, false)
                    else -> showBigNotification(who, text, null)
                }
            }
            "countdown" -> doCountdown(time)
        }
    }

    // Her 3 sn: konum gonder, birlikte izleme suresini say, kaldigin yeri kaydet
    private val heartbeat = object : Runnable {
        override fun run() {
            beatCount++
            if (beatCount % 80 == 0) ws?.send("{\"type\":\"ping\"}")   // ~4 dk
            if (lastState == PlaybackState.STATE_PLAYING && !iAmBuffering) {
                if (position() != null) send("heartbeat", false)
                if (partnerOnline && connectedToRoom) {
                    prefs.edit().putLong("total", prefs.getLong("total", 0L) + 3).apply()
                }
                saveNote()
            }
            main.postDelayed(this, 3000)
        }
    }
}
