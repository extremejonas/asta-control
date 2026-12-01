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
        const val ACT_STOP = "com.asta.control.STOP"
        var baseUrl = "https://desktop-0eej0k6.tailff0761.ts.net"
        var pin = "4713"
        var instance: ControlMediaService? = null
    }

    private lateinit var mediaSession: MediaSessionCompat
    private var wakeLock: PowerManager.WakeLock? = null
    private var silentTrack: AudioTrack? = null
    private var artBitmap: Bitmap? = null
    private var running = true
    private var seriesOnline = false
    private var curTitle = "Asta-Control · PC Pieza"
    private var curSub = "En espera · Tocá Cerrar si no mirás"
    private var isPaused = true
    private var curSec = 0L
    private var durSec = 1440L

    override fun onCreate() {
        super.onCreate()
        instance = this
        createChannel()
        artBitmap = buildCoverBitmap()
        initMediaSession()
        startFgNotification()
        startPollingLoop()
    }

    private fun syncPowerAndAudio() {
        val activePlay = seriesOnline && !isPaused
        if (activePlay) {
            if (wakeLock == null) {
                try {
                    val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
                    wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "AstaControl::Lock").apply {
                        setReferenceCounted(false)
                        acquire(3 * 60 * 60 * 1000L)
                    }
                } catch (_: Exception) {}
            }
            if (silentTrack == null) {
                try {
                    val sr = 8000
                    val bytes = sr * 2
                    val attrs = AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build()
                    val fmt = AudioFormat.Builder()
                        .setSampleRate(sr)
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build()
                    val tr = AudioTrack(attrs, fmt, bytes, AudioTrack.MODE_STATIC, 0)
                    tr.write(ByteArray(bytes), 0, bytes)
                    tr.setLoopPoints(0, sr, -1)
                    tr.setVolume(0.0f)
                    tr.play()
                    silentTrack = tr
                } catch (_: Exception) {}
            }
        } else {
            try { silentTrack?.pause(); silentTrack?.flush(); silentTrack?.release() } catch (_: Exception) {}
            silentTrack = null
            try { if (wakeLock?.isHeld == true) wakeLock?.release() } catch (_: Exception) {}
            wakeLock = null
        }
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val ch = NotificationChannel(CH_ID, "Asta-Control Reproductor PC", NotificationManager.IMPORTANCE_LOW)
            ch.setShowBadge(false)
            ch.lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            (getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).createNotificationChannel(ch)
        }
    }

    private fun buildCoverBitmap(): Bitmap {
        val bmp = Bitmap.createBitmap(480, 270, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.color = Color.parseColor("#08101d")
        c.drawRect(0f, 0f, 480f, 270f, p)
        p.color = Color.parseColor("#38bdf8")
        p.textSize = 80f
        p.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        c.drawText("A", 42f, 160f, p)
        p.color = Color.parseColor("#ef4444")
        c.drawCircle(110f, 102f, 11f, p)
        p.color = Color.parseColor("#f1f5f9")
        p.textSize = 30f
        c.drawText("ASTA-CONTROL", 142f, 130f, p)
        p.color = Color.parseColor("#38bdf8")
        p.textSize = 20f
        c.drawText("MODO LIVIANO · PC PIEZA", 142f, 165f, p)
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
                if (action == ACT_FWD_10) sendPcCmd("fwd")
                else if (action == ACT_SKIP_85) sendPcCmd("skip85")
            }
        })
        updateUi()
    }

    private fun pi(act: String, req: Int): PendingIntent {
        val i = Intent(this, ControlMediaService::class.java).apply { action = act }
        return PendingIntent.getService(this, req, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    private fun buildNotification(): Notification {
        val contentPi = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val pIcon = if (isPaused) android.R.drawable.ic_media_play else android.R.drawable.ic_media_pause
        val style = MediaStyle().setMediaSession(mediaSession.sessionToken).setShowActionsInCompactView(0, 1, 2)
        return NotificationCompat.Builder(this, CH_ID)
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setLargeIcon(artBitmap)
            .setContentTitle(curTitle)
            .setContentText(curSub)
            .setContentIntent(contentPi)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .addAction(android.R.drawable.ic_media_rew, "-10s", pi(ACT_BACK_10, 1))
            .addAction(pIcon, if (isPaused) "Play" else "Pausa", pi(ACT_PLAY_PAUSE, 2))
            .addAction(android.R.drawable.ic_media_ff, "+10s", pi(ACT_FWD_10, 3))
            .addAction(android.R.drawable.ic_media_next, "+85s", pi(ACT_SKIP_85, 4))
            .addAction(android.R.drawable.ic_delete, "Cerrar", pi(ACT_STOP, 5))
            .setStyle(style)
            .build()
    }

    private fun updateUi() {
        syncPowerAndAudio()
        val durMs = if (durSec > 0) durSec * 1000L else 1440_000L
        val curMs = (curSec * 1000L).coerceIn(0L, durMs)
        mediaSession.setMetadata(
            MediaMetadataCompat.Builder()
                .putString(MediaMetadataCompat.METADATA_KEY_TITLE, curTitle)
                .putString(MediaMetadataCompat.METADATA_KEY_ARTIST, curSub)
                .putLong(MediaMetadataCompat.METADATA_KEY_DURATION, durMs)
                .putBitmap(MediaMetadataCompat.METADATA_KEY_ALBUM_ART, artBitmap)
                .build()
        )
        val stCode = if (isPaused) PlaybackStateCompat.STATE_PAUSED else PlaybackStateCompat.STATE_PLAYING
        val acts = PlaybackStateCompat.ACTION_PLAY or PlaybackStateCompat.ACTION_PAUSE or
            PlaybackStateCompat.ACTION_PLAY_PAUSE or PlaybackStateCompat.ACTION_SKIP_TO_PREVIOUS or
            PlaybackStateCompat.ACTION_SKIP_TO_NEXT or PlaybackStateCompat.ACTION_SEEK_TO
        mediaSession.setPlaybackState(
            PlaybackStateCompat.Builder()
                .setActions(acts)
                .setState(stCode, curMs, if (isPaused) 0f else 1f, SystemClock.elapsedRealtime())
                .addCustomAction(ACT_SKIP_85, "+85s Intro", android.R.drawable.ic_media_next)
                .build()
        )
        (getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).notify(NOTIF_ID, buildNotification())
    }

    private fun startFgNotification() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIF_ID, buildNotification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        } else {
            startForeground(NOTIF_ID, buildNotification())
        }
    }

    fun updateFromJs(title: String, paused: Boolean, cur: Int, dur: Int, vol: Int) {
        seriesOnline = dur > 0
        curTitle = if (title.isNotBlank()) title else "Asta-Control · PC Pieza"
        curSub = "PC & Proyector · Vol $vol%"
        isPaused = paused
        curSec = cur.toLong()
        durSec = if (dur > 0) dur.toLong() else 1440L
        Handler(Looper.getMainLooper()).post { updateUi() }
    }

    private fun sendPcCmd(cmd: String, seekVal: Int? = null) {
        if (cmd == "playpause") {
            isPaused = !isPaused
            Handler(Looper.getMainLooper()).post { updateUi() }
        }
        thread {
            try {
                val c = (URL("$baseUrl/control/cmd").openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"; connectTimeout = 3500; readTimeout = 3500; doOutput = true
                    setRequestProperty("Content-Type", "application/json")
                }
                val j = JSONObject().put("pin", pin).put("kind", "maraton").put("cmd", cmd)
                if (seekVal != null) j.put("val", seekVal)
                c.outputStream.use { it.write(j.toString().toByteArray()) }
                c.responseCode; c.disconnect()
            } catch (_: Exception) {}
        }
    }

    private fun startPollingLoop() {
        thread {
            val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
            while (running) {
                if (!pm.isInteractive) {
                    Thread.sleep(5000)
                    continue
                }
                try {
                    val c = (URL("$baseUrl/control/state").openConnection() as HttpURLConnection).apply {
                        requestMethod = "GET"; connectTimeout = 3000; readTimeout = 3000
                    }
                    if (c.responseCode == 200) {
                        val d = JSONObject(c.inputStream.bufferedReader().use { it.readText() })
                        val vol = d.optInt("vol", 35)
                        val m = d.optJSONObject("maraton")
                        if (m != null && m.optBoolean("online", false)) {
                            seriesOnline = true
                            curTitle = m.optString("title", "Serie en PC")
                            isPaused = m.optBoolean("paused", false)
                            curSec = m.optLong("cur", 0L)
                            durSec = m.optLong("dur", 1440L).coerceAtLeast(60L)
                            curSub = (if (isPaused) "⏸ En Pausa" else "▶ En Proyector") + " · Vol $vol%"
                        } else {
                            seriesOnline = false; isPaused = true
                            curTitle = "Asta-Control · PC Pieza"
                            curSub = "En espera · Vol $vol%"
                        }
                        Handler(Looper.getMainLooper()).post { updateUi() }
                    }
                    c.disconnect()
                } catch (_: Exception) {}
                Thread.sleep(if (seriesOnline) 2500L else 4500L)
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACT_PLAY_PAUSE -> sendPcCmd("playpause")
            ACT_BACK_10 -> sendPcCmd("back")
            ACT_FWD_10 -> sendPcCmd("fwd")
            ACT_SKIP_85 -> sendPcCmd("skip85")
            ACT_STOP -> {
                running = false
                seriesOnline = false
                syncPowerAndAudio()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        running = false; seriesOnline = false; instance = null
        syncPowerAndAudio()
        try { mediaSession.release() } catch (_: Exception) {}
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
