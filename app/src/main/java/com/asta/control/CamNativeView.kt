package com.asta.control

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.GestureDetector
import android.view.Gravity
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.ViewGroup
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView

@OptIn(UnstableApi::class)
class CamNativeView(context: Context, private val onOpenWeb: () -> Unit) : LinearLayout(context) {
    private var player: ExoPlayer? = null
    private val playerView: PlayerView
    private val statusTxt: TextView
    private var quality = "hd"
    private var muted = false
    private var zm = 1f
    private var px = 0f
    private var py = 0f
    private var lastX = 0f
    private var lastY = 0f
    private var dragging = false
    private val baseUrl = "https://taller.tailff0761.ts.net/cam/raw.ts?pin=4713"

    private fun dp(v: Int): Int =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), resources.displayMetrics).toInt()

    private fun mkBtn(txt: String, col: String): Button = Button(context).apply {
        text = txt; isAllCaps = false; setTextColor(Color.WHITE)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f); typeface = Typeface.DEFAULT_BOLD
        setPadding(dp(6), dp(4), dp(6), dp(4))
        background = GradientDrawable().apply { setColor(Color.parseColor(col)); cornerRadius = dp(8).toFloat() }
        layoutParams = LayoutParams(0, dp(40), 1f).apply { marginEnd = dp(5) }
    }

    init {
        orientation = VERTICAL; setBackgroundColor(Color.parseColor("#080d16"))
        val stage = FrameLayout(context).apply {
            setBackgroundColor(Color.BLACK); clipChildren = true; clipToPadding = true
            layoutParams = LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        }
        playerView = PlayerView(context).apply {
            useController = false; resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT; setBackgroundColor(Color.BLACK)
            layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }
        stage.addView(playerView)
        statusTxt = TextView(context).apply {
            text = "Conectando 3K UHD..."; setTextColor(Color.parseColor("#38bdf8"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f); typeface = Typeface.DEFAULT_BOLD
            setPadding(dp(10), dp(5), dp(10), dp(5))
            background = GradientDrawable().apply { setColor(Color.parseColor("#AA0d192b")); cornerRadius = dp(12).toFloat() }
            layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                gravity = Gravity.TOP or Gravity.START; setMargins(dp(10), dp(10), dp(10), dp(10))
            }
        }
        stage.addView(statusTxt)
        val scaleDet = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(d: ScaleGestureDetector): Boolean {
                zm = (zm * d.scaleFactor).coerceIn(1f, 5f)
                if (zm <= 1.03f) { zm = 1f; px = 0f; py = 0f }
                applyTx(); return true
            }
        })
        val tapDet = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
            override fun onDoubleTap(e: MotionEvent): Boolean {
                if (zm > 1.2f) { zm = 1f; px = 0f; py = 0f } else { zm = 2.6f }
                applyTx(); return true
            }
        })
        @SuppressLint("ClickableViewAccessibility")
        val onTouch = OnTouchListener { _, ev ->
            scaleDet.onTouchEvent(ev); tapDet.onTouchEvent(ev)
            if (ev.pointerCount == 1 && !scaleDet.isInProgress) {
                when (ev.actionMasked) {
                    MotionEvent.ACTION_DOWN -> { dragging = zm > 1f; lastX = ev.x; lastY = ev.y }
                    MotionEvent.ACTION_MOVE -> if (dragging) { px += (ev.x - lastX); py += (ev.y - lastY); lastX = ev.x; lastY = ev.y; applyTx() }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> dragging = false
                }
            } else { dragging = false }
            true
        }
        stage.setOnTouchListener(onTouch); addView(stage)
        val ctrl = LinearLayout(context).apply {
            orientation = HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(Color.parseColor("#0d192b")); setPadding(dp(8), dp(8), dp(4), dp(8))
        }
        val btnQ = mkBtn("UHD 3K", "#0284c7").apply {
            setOnClickListener { quality = if (quality == "hd") "sd" else "hd"; text = if (quality == "hd") "UHD 3K" else "SD 4G"; startStream() }
        }
        val btnAud = mkBtn("Audio ON", "#13233b").apply {
            setOnClickListener { muted = !muted; text = if (muted) "Mute" else "Audio ON"; player?.volume = if (muted) 0f else 1f }
        }
        val btnRec = mkBtn("Reconectar", "#13233b").apply { setOnClickListener { startStream() } }
        val btnWeb = mkBtn("PTZ / Grab", "#1e3a5f").apply { setOnClickListener { stopStream(); onOpenWeb() } }
        ctrl.addView(btnQ); ctrl.addView(btnAud); ctrl.addView(btnRec); ctrl.addView(btnWeb); addView(ctrl)
    }

    private fun applyTx() {
        val maxX = ((playerView.width * (zm - 1f)) / 2f).coerceAtLeast(0f)
        val maxY = ((playerView.height * (zm - 1f)) / 2f).coerceAtLeast(0f)
        px = px.coerceIn(-maxX, maxX); py = py.coerceIn(-maxY, maxY)
        playerView.scaleX = zm; playerView.scaleY = zm; playerView.translationX = px; playerView.translationY = py
        if (zm > 1.05f) statusTxt.text = "Zoom " + String.format("%.1fx", zm)
    }

    fun startStream() {
        stopStream()
        statusTxt.text = if (quality == "hd") "Conectando UHD 3K..." else "Conectando SD..."
        val lc = DefaultLoadControl.Builder().setBufferDurationsMs(400, 1500, 200, 400).build()
        val exo = ExoPlayer.Builder(context).setLoadControl(lc).build()
        exo.volume = if (muted) 0f else 1f
        exo.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(s: Int) {
                if (s == Player.STATE_READY) statusTxt.text = if (quality == "hd") "● EN VIVO 3K" else "● EN VIVO SD"
                else if (s == Player.STATE_BUFFERING) statusTxt.text = "Cargando..."
            }
            override fun onPlayerError(e: PlaybackException) { statusTxt.text = "Error stream (toca Reconectar)" }
        })
        playerView.player = exo
        exo.setMediaItem(MediaItem.fromUri(baseUrl + "&q=" + quality + "&t=" + System.currentTimeMillis()))
        exo.prepare(); exo.playWhenReady = true; player = exo
    }

    fun stopStream() { playerView.player = null; player?.release(); player = null }
}
