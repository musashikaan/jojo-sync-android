package com.jojosync

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ComponentName
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONObject
import java.util.concurrent.TimeUnit
import kotlin.math.abs

class SyncService : Service() {

    companion object {
        const val NETFLIX = "com.netflix.mediaclient"
        const val CHANNEL = "jojo_sync"
        var onStatus: ((String) -> Unit)? = null
        var lastStatus = "Bagli degil"
        var isRunning = false
    }

    private val main = Handler(Looper.getMainLooper())
    private val client = OkHttpClient.Builder().pingInterval(20, TimeUnit.SECONDS).build()
    private var ws: WebSocket? = null
    private var controller: MediaController? = null
    private lateinit var msm: MediaSessionManager
    private lateinit var listenerComp: ComponentName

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

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val prefs = getSharedPreferences("jjs", MODE_PRIVATE)
        server = prefs.getString("server", "") ?: ""
        room = prefs.getString("room", "") ?: ""
        name = prefs.getString("name", "Sevgilin") ?: "Sevgilin"

        startAsForeground()
        if (active) return START_STICKY
        active = true
        isRunning = true

        msm = getSystemService(MediaSessionManager::class.java)
        listenerComp = ComponentName(this, NetflixListener::class.java)
        try {
            msm.addOnActiveSessionsChangedListener(sessionsListener, listenerComp, main)
            refreshController(msm.getActiveSessions(listenerComp))
        } catch (e: SecurityException) {
            status("Bildirim erisimi verilmemis! Once 1. adimi yap.")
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
        main.removeCallbacksAndMessages(null)
        ws?.close(1000, null)
        ws = null
        controller?.unregisterCallback(callback)
        try { msm.removeOnActiveSessionsChangedListener(sessionsListener) } catch (_: Exception) {}
        status("Durduruldu")
        super.onDestroy()
    }

    private fun startAsForeground() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, "JoJo Sync", NotificationManager.IMPORTANCE_LOW)
        )
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE
        )
        val n = NotificationCompat.Builder(this, CHANNEL)
            .setContentTitle("JoJo Sync calisiyor")
            .setContentText("Netflix senkron: oda $room")
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentIntent(open)
            .setOngoing(true)
            .build()
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(1, n)
        }
    }

    private fun status(s: String) {
        lastStatus = s
        main.post { onStatus?.invoke(s) }
    }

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
        val nf = if (controller != null) "Netflix bulundu ✓" else "Netflix'te bir bolum ac"
        val srv = if (connectedToRoom) "Odaya bagli ✓" else "Sunucuya baglaniyor..."
        status("$srv\n$nf")
    }

    private val callback = object : MediaController.Callback() {
        override fun onPlaybackStateChanged(state: PlaybackState?) {
            val s = state?.state ?: return
            if (s == lastState) return
            val prev = lastState
            lastState = s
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

    private fun connect() {
        if (!active) return
        if (server.isBlank() || room.isBlank()) { status("Sunucu ve oda kodu gerekli"); return }
        status("Sunucuya baglaniyor... (ilk seferde 1 dk surebilir)")
        val req = try { Request.Builder().url(server).build() } catch (e: Exception) {
            status("Sunucu adresi hatali: wss:// ile baslamali"); return
        }
        ws = client.newWebSocket(req, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                webSocket.send(JSONObject().put("type", "join").put("room", room).put("from", name).toString())
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                main.post { try { onRemote(JSONObject(text)) } catch (_: Exception) {} }
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) = retry()
            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) = retry()
        })
    }

    private fun retry() {
        connectedToRoom = false
        if (!active) return
        status("Baglanti koptu, tekrar deneniyor...")
        main.postDelayed({ connect() }, 3000)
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
        when (m.optString("type")) {
            "joined" -> { connectedToRoom = true; updateStatus() }
            "peer-joined" -> {
                connectedToRoom = true
                status("Odaya bagli ✓ - ${m.optString("from")} katildi ❤")
                if (controller != null) send("state", lastState != PlaybackState.STATE_PLAYING)
            }
            "peer-left" -> status("Odaya bagli - diger kisi ayrildi")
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
        }
    }

    private val heartbeat = object : Runnable {
        override fun run() {
            if (lastState == PlaybackState.STATE_PLAYING && !iAmBuffering && position() != null) {
                send("heartbeat", false)
            }
            main.postDelayed(this, 3000)
        }
    }
}
