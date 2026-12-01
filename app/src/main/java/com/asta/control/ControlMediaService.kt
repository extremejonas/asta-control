package com.asta.control

import android.app.*
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.*
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.*
import android.support.v4.media.MediaMetadataCompat
import android.support.v4.media.session.MediaSessionCompat
import android.support.v4.media.session.PlaybackStateCompat
import androidx.core.app.NotificationCompat
import androidx.media.app.NotificationCompat.MediaStyle
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import kotlin.concurrent.thread

class ControlMediaService : Service() {

    companion object {
        const val CH_ID = "asta_control_media_v2"
        const val NOTIF_ID = 4713
        const val ACT_PLAY_PAUSE = "com.asta.control.PLAY_PAUSE"
        const val ACT_BACK_10 = "com.asta.control.BACK_10"
        const val ACT_FWD_10 = "com.asta.control.FWD_10"
        const val ACT_SKIP_85 = "com.asta.control.SKIP_85"
        const val ACT_NEXT_EP = "com.asta.control.NEXT_EP"

        var baseUrl = "https://desktop-0eej0k6.tailff0761.ts.net"
        var pin = "4713"
        var instance: ControlMediaService? = null
    }

    private lateinit var mediaSession: MediaSessionCompat
    private var wakeLock: PowerManager.WakeLock? = null
    private var silentTrack: AudioTrack? = null
    private var artBitmap: Bitmap? = null
    private var running = true
    private var curTitle = "Asta-Control · PC Pieza"
    private var curSub = "Proyector & PC · Vol 35%"
    private var isPaused = false
    private var curSec = 0L
    private var durSec = 1440L

    override fun onCreate() {
        super.onCreate()
        instance = this
        acquireWakeLock()
        createChannel()
        artBitmap = buildCoverBitmap()
        initMediaSession()
        startFgNotification()
        startSilentAudioKeepAlive()
        startPollingLoop()
    }

    private fun acquireWakeLock() {
        try {
            val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "AstaControl::MediaLock").apply {
                setReferenceCounted(false)
                acquire()
            }
        } catch (_: Exception) {}
    }

    private fun startSilentAudioKeepAlive() {
        thread {
            try {
                val sampleRate = 8000
                val minBuf = AudioTrack.getMinBufferSize(
                    sampleRate,
                    AudioFormat.CHANNEL_OUT_MONO,
                    AudioFormat.ENCODING_PCM_16BIT
                ).coerceAtLeast(1600)
                val attrs = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
                val fmt = AudioFormat.Builder()
                    .setSampleRate(sampleRate)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
                val track = AudioTrack(attrs, fmt, minBuf, AudioTrack.MODE_STREAM, 0)
                track.setVolume(0.0f)
                track.play()
                silentTrack = track
                val zeros = ByteArray(minBuf)
                while (running) {
                    track.write(zeros, 0, zeros.size)
                    Thread.sleep(180)
                }
            } catch (_: Exception) {}
        }
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val ch = NotificationChannel(CH_ID, "Asta-Control Reproductor PC", NotificationManager.IMPORTANCE_LOW)
            ch.description = "Controles fijos en barra de Wi-Fi y pantalla de bloqueo"
            ch.setShowBadge(false)
            ch.lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.createNotificationChannel(ch)
        }
    }

    private fun buildCoverBitmap(): Bitmap {
        val bmp = Bitmap.createBitmap(600, 340, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.shader = LinearGradient(0f, 0f, 600f, 340f, Color.parseColor("#08101d"), Color.parseColor("#13233d"), Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, 600f, 340f, p)
        p.shader = null
        p.color = Color.parseColor("#38bdf8")
        p.textSize = 96f
        p.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        c.drawText("A", 54f, 195f, p)
        p.color = Color.parseColor("#ef4444")
        c.drawCircle(135f, 125f, 13f, p)
        p.color = Color.parseColor("#f1f5f9")
        p.textSize = 36f
        c.drawText("ASTA-CONTROL", 175f, 155f, p)
        p.color = Color.parseColor("#38bdf8")
        p.textSize = 24f
        c.drawText("PC · PROYECTOR · MARATON v2", 175f, 195f, p)
        return bmp
    }

    private fun initMediaSession() {
        mediaSession = MediaSessionCompat(this, "AstaControlMediaSession")
        mediaSession.isActive = true
        mediaSession.setCallback(object : MediaSessionCompat.Callback() {
            override fun onPlay() { sendPcCmd("playpause") }
            override fun onPause() { sendPcCmd("playpause") }
            override fun onSkipToPrevious() { sendPcCmd("back") }
            override fun onSkipToNext() { sendPcCmd("next") }
            override fun onRewind() { sendPcCmd("back") }
            override fun onFastForward() { sendPcCmd("fwd") }
            override fun onSeekTo(pos: Long) { sendPcCmd("seek", (pos / 1000L).toInt()) }
            override fun onCustomAction(action: String?, extras: Bundle?) {
                when (action) {
                    ACT_FWD_10 -> sendPcCmd("fwd")
                    ACT_SKIP_85 -> sendPcCmd("skip85")
                }
            }
        })
        updateMediaSessionAndNotif()
    }

    private fun buildPending(act: String, req: Int): PendingIntent {
        val i = Intent(this, ControlMediaService::class.java).apply { action = act }
        return PendingIntent.getService(this, req, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    private fun buildNotification(): Notification {
        val openIntent = Intent(this, MainActivity::class.java)
        val contentPi = PendingIntent.getActivity(this, 0, openIntent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

        val playIcon = if (isPaused) android.R.drawable.ic_media_play else android.R.drawable.ic_media_pause
        val playLabel = if (isPaused) "Play" else "Pausa"

        val style = MediaStyle()
            .setMediaSession(mediaSession.sessionToken)
            .setShowActionsInCompactView(0, 1, 2)

        return NotificationCompat.Builder(this, CH_ID)
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setLargeIcon(artBitmap)
            .setContentTitle(curTitle)
            .setContentText(curSub)
            .setSubText("Asta-Control")
            .setContentIntent(contentPi)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_TRANSPORT)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .addAction(android.R.drawable.ic_media_rew, "-10s", buildPending(ACT_BACK_10, 1))
            .addAction(playIcon, playLabel, buildPending(ACT_PLAY_PAUSE, 2))
            .addAction(android.R.drawable.ic_media_ff, "+10s", buildPending(ACT_FWD_10, 3))
            .addAction(android.R.drawable.ic_media_next, "+85s Intro", buildPending(ACT_SKIP_85, 4))
            .addAction(android.R.drawable.ic_media_next, "Sig Cap", buildPending(ACT_NEXT_EP, 5))
            .setStyle(style)
            .build()
    }

    private fun updateMediaSessionAndNotif() {
        if (!mediaSession.isActive) mediaSession.isActive = true
        val durMs = if (durSec > 0) durSec * 1000L else 1440_000L
        val curMs = (curSec * 1000L).coerceIn(0L, durMs)

        val meta = MediaMetadataCompat.Builder()
            .putString(MediaMetadataCompat.METADATA_KEY_TITLE, curTitle)
            .putString(MediaMetadataCompat.METADATA_KEY_ARTIST, curSub)
            .putString(MediaMetadataCompat.METADATA_KEY_ALBUM, "Asta-Control PC")
            .putLong(MediaMetadataCompat.METADATA_KEY_DURATION, durMs)
            .putBitmap(MediaMetadataCompat.METADATA_KEY_ALBUM_ART, artBitmap)
            .putBitmap(MediaMetadataCompat.METADATA_KEY_ART, artBitmap)
            .build()
        mediaSession.setMetadata(meta)

        // Mantener siempre STATE_PLAYING o STATE_PAUSED activo con custom actions fijas en One UI
        val stCode = if (isPaused) PlaybackStateCompat.STATE_PAUSED else PlaybackStateCompat.STATE_PLAYING
        val actions = PlaybackStateCompat.ACTION_PLAY or
                PlaybackStateCompat.ACTION_PAUSE or
                PlaybackStateCompat.ACTION_PLAY_PAUSE or
                PlaybackStateCompat.ACTION_SKIP_TO_PREVIOUS or
                PlaybackStateCompat.ACTION_SKIP_TO_NEXT or
                PlaybackStateCompat.ACTION_REWIND or
                PlaybackStateCompat.ACTION_FAST_FORWARD or
                PlaybackStateCompat.ACTION_SEEK_TO

        val pState = PlaybackStateCompat.Builder()
            .setActions(actions)
            .setState(stCode, curMs, if (isPaused) 0f else 1f, SystemClock.elapsedRealtime())
            .addCustomAction(ACT_FWD_10, "+10s", android.R.drawable.ic_media_ff)
            .addCustomAction(ACT_SKIP_85, "+85s Intro", android.R.drawable.ic_media_next)
            .build()
        mediaSession.setPlaybackState(pState)

        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(NOTIF_ID, buildNotification())
    }

    private fun startFgNotification() {
        val notif = buildNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIF_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        } else {
            startForeground(NOTIF_ID, notif)
        }
    }

    fun updateFromJs(title: String, paused: Boolean, cur: Int, dur: Int, vol: Int) {
        curTitle = if (title.isNotBlank()) title else "Asta-Control · PC Pieza"
        curSub = "PC & Proyector · Volumen $vol%"
        isPaused = paused
        curSec = cur.toLong()
        durSec = if (dur > 0) dur.toLong() else 1440L
        Handler(Looper.getMainLooper()).post { updateMediaSessionAndNotif() }
    }

    private fun sendPcCmd(cmd: String, seekVal: Int? = null) {
        if (cmd == "playpause") {
            isPaused = !isPaused
            Handler(Looper.getMainLooper()).post { updateMediaSessionAndNotif() }
        }
        thread {
            try {
                val u = URL("$baseUrl/control/cmd")
                val conn = (u.openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    connectTimeout = 4000
                    readTimeout = 4000
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json")
                }
                val j = JSONObject().apply {
                    put("pin", pin)
                    put("kind", "maraton")
                    put("cmd", cmd)
                    if (seekVal != null) put("val", seekVal)
                }
                conn.outputStream.use { it.write(j.toString().toByteArray()) }
                conn.responseCode
                conn.disconnect()
            } catch (_: Exception) {}
        }
    }

    private fun startPollingLoop() {
        thread {
            while (running) {
                try {
                    val u = URL("$baseUrl/control/state")
                    val conn = (u.openConnection() as HttpURLConnection).apply {
                        requestMethod = "GET"
                        connectTimeout = 3500
                        readTimeout = 3500
                    }
                    if (conn.responseCode == 200) {
                        val txt = conn.inputStream.bufferedReader().use { it.readText() }
                        val d = JSONObject(txt)
                        val vol = d.optInt("vol", 35)
                        val m = d.optJSONObject("maraton")
                        if (m != null && m.optBoolean("online", false)) {
                            curTitle = m.optString("title", "Serie en PC")
                            isPaused = m.optBoolean("paused", false)
                            curSec = m.optLong("cur", 0L)
                            durSec = m.optLong("dur", 1440L).coerceAtLeast(60L)
                            curSub = (if (isPaused) "⏸ En Pausa" else "▶ En Proyector") + " · Vol $vol%"
                        } else {
                            curTitle = "Asta-Control · PC Pieza"
                            curSub = "Control Remoto Listo · Vol $vol%"
                        }
                        Handler(Looper.getMainLooper()).post { updateMediaSessionAndNotif() }
                    }
                    conn.disconnect()
                } catch (_: Exception) {}
                Thread.sleep(2200)
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACT_PLAY_PAUSE -> sendPcCmd("playpause")
            ACT_BACK_10 -> sendPcCmd("back")
            ACT_FWD_10 -> sendPcCmd("fwd")
            ACT_SKIP_85 -> sendPcCmd("skip85")
            ACT_NEXT_EP -> sendPcCmd("next")
        }
        Handler(Looper.getMainLooper()).post { updateMediaSessionAndNotif() }
        return START_STICKY
    }

    override fun onDestroy() {
        running = false
        instance = null
        try { silentTrack?.stop(); silentTrack?.release() } catch (_: Exception) {}
        try { wakeLock?.release() } catch (_: Exception) {}
        try { mediaSession.release() } catch (_: Exception) {}
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
