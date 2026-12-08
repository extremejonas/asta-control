package com.asta.control

import android.annotation.SuppressLint
import android.app.AlertDialog
import android.content.ContentValues
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.util.TypedValue
import android.view.GestureDetector
import android.view.Gravity
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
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
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import kotlin.concurrent.thread

@OptIn(UnstableApi::class)
class CamNativeView(
    context: Context,
    private val onOpenWeb: () -> Unit,
    private val onFullToggle: (Boolean) -> Unit
) : LinearLayout(context) {

    private var player: ExoPlayer? = null
    private val playerView: PlayerView
    private val statusTxt: TextView
    private val recTxt: TextView
    private val presetsRow: LinearLayout
    private val panelBottom: LinearLayout
    private val btnFull: Button
    private val mainH = Handler(Looper.getMainLooper())
    private var quality = "hd"
    private var muted = false
    private var isFull = false
    private var zm = 1f
    private var px = 0f
    private var py = 0f
    private var lastX = 0f
    private var lastY = 0f
    private var dragging = false
    private val camPin = "4713"
    private val hostBase = "https://taller.tailff0761.ts.net"

    private fun dp(v: Int): Int =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), resources.displayMetrics).toInt()

    private fun mkBtn(txt: String, col: String, w: Int = 0, wt: Float = 1f): Button = Button(context).apply {
        text = txt; isAllCaps = false; setTextColor(Color.WHITE)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f); typeface = Typeface.DEFAULT_BOLD
        setPadding(dp(6), dp(2), dp(6), dp(2))
        background = GradientDrawable().apply { setColor(Color.parseColor(col)); cornerRadius = dp(8).toFloat() }
        layoutParams = LayoutParams(w, dp(36), wt).apply { marginEnd = dp(4) }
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
            text = "Conectando 3K..."; setTextColor(Color.parseColor("#38bdf8"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f); typeface = Typeface.DEFAULT_BOLD
            setPadding(dp(9), dp(4), dp(9), dp(4))
            background = GradientDrawable().apply { setColor(Color.parseColor("#B00d192b")); cornerRadius = dp(12).toFloat() }
            layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                gravity = Gravity.TOP or Gravity.START; setMargins(dp(8), dp(8), dp(8), dp(8))
            }
        }
        stage.addView(statusTxt)
        val topRight = LinearLayout(context).apply {
            orientation = HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                gravity = Gravity.TOP or Gravity.END; setMargins(dp(8), dp(8), dp(8), dp(8))
            }
        }
        recTxt = TextView(context).apply {
            text = "REC?"; setTextColor(Color.WHITE); setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f); typeface = Typeface.DEFAULT_BOLD
            setPadding(dp(8), dp(4), dp(8), dp(4))
            background = GradientDrawable().apply { setColor(Color.parseColor("#B01e293b")); cornerRadius = dp(10).toFloat() }
            layoutParams = LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(5) }
        }
        btnFull = Button(context).apply {
            text = "⛶"; setTextColor(Color.WHITE); setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setPadding(dp(8), dp(2), dp(8), dp(2))
            background = GradientDrawable().apply { setColor(Color.parseColor("#B00d192b")); cornerRadius = dp(10).toFloat() }
            layoutParams = LayoutParams(dp(36), dp(30))
            setOnClickListener {
                isFull = !isFull
                panelBottom.visibility = if (isFull) View.GONE else View.VISIBLE
                text = if (isFull) "✕" else "⛶"
                onFullToggle(isFull)
            }
        }
        topRight.addView(recTxt); topRight.addView(btnFull); stage.addView(topRight)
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

        panelBottom = LinearLayout(context).apply {
            orientation = VERTICAL; setBackgroundColor(Color.parseColor("#0d192b")); setPadding(dp(6), dp(6), dp(4), dp(6))
        }
        val preWrap = LinearLayout(context).apply { orientation = HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, 0, 0, dp(5)) }
        val sc = HorizontalScrollView(context).apply { isHorizontalScrollBarEnabled = false; layoutParams = LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f) }
        presetsRow = LinearLayout(context).apply { orientation = HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        sc.addView(presetsRow); preWrap.addView(sc)
        preWrap.addView(mkBtn("+ Pin", "#0f766e", dp(56), 0f).apply { setOnClickListener { askNewPreset() } })
        panelBottom.addView(preWrap)

        val ptzRow = LinearLayout(context).apply { orientation = HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, 0, 0, dp(5)) }
        fun mkPtz(lbl: String, vx: Float, vy: Float): Button = mkBtn(lbl, "#162a45").apply {
            setOnTouchListener { v, ev ->
                when (ev.actionMasked) {
                    MotionEvent.ACTION_DOWN -> { v.isPressed = true; sendPtz(JSONObject().put("cmd", "move").put("vx", vx.toDouble()).put("vy", vy.toDouble()).put("ms", 2400)) }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { v.isPressed = false; sendPtz(JSONObject().put("cmd", "stop")) }
                }
                true
            }
        }
        ptzRow.addView(mkPtz("◀", -0.55f, 0f))
        ptzRow.addView(mkPtz("▲", 0f, 0.55f))
        ptzRow.addView(mkBtn("■", "#7f1d1d").apply { setOnClickListener { sendPtz(JSONObject().put("cmd", "stop")) } })
        ptzRow.addView(mkPtz("▼", 0f, -0.55f))
        ptzRow.addView(mkPtz("▶", 0.55f, 0f))
        ptzRow.addView(mkBtn("📸 3MP", "#0369a1", 0, 1.35f).apply { setOnClickListener { takeSnap() } })
        panelBottom.addView(ptzRow)

        val ctrl = LinearLayout(context).apply { orientation = HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        ctrl.addView(mkBtn("UHD 3K", "#0284c7").apply {
            setOnClickListener { quality = if (quality == "hd") "sd" else "hd"; text = if (quality == "hd") "UHD 3K" else "SD 4G"; startStream() }
        })
        ctrl.addView(mkBtn("Audio ON", "#13233b").apply {
            setOnClickListener { muted = !muted; text = if (muted) "Mute" else "Audio ON"; player?.volume = if (muted) 0f else 1f }
        })
        ctrl.addView(mkBtn("Reconectar", "#13233b").apply { setOnClickListener { startStream(); loadStatus() } })
        ctrl.addView(mkBtn("Grab / Web", "#1e3a5f").apply { setOnClickListener { stopStream(); onOpenWeb() } })
        panelBottom.addView(ctrl); addView(panelBottom)
    }

    private fun apiPost(body: JSONObject, onDone: ((JSONObject?) -> Unit)? = null) {
        thread {
            var res: JSONObject? = null
            try {
                body.put("pin", camPin)
                val c = (URL(hostBase + "/cam/api").openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"; connectTimeout = 4500; readTimeout = 4500; doOutput = true
                    setRequestProperty("Content-Type", "application/json")
                }
                c.outputStream.use { it.write(body.toString().toByteArray()) }
                if (c.responseCode == 200) res = JSONObject(c.inputStream.bufferedReader().use { it.readText() })
                c.disconnect()
            } catch (_: Exception) {}
            if (onDone != null) mainH.post { onDone(res) }
        }
    }

    private fun sendPtz(payload: JSONObject) {
        payload.put("act", "ptz")
        apiPost(payload) { j -> if (j != null && j.has("presets")) renderPresets(j.optJSONArray("presets")) }
    }

    private fun loadStatus() {
        apiPost(JSONObject().put("act", "status")) { j ->
            if (j == null) return@apiPost
            val rec = j.optBoolean("rec_on", false)
            recTxt.text = if (rec) "● REC 24/7" else "⏹ Grab OFF"
            recTxt.background = GradientDrawable().apply {
                setColor(Color.parseColor(if (rec) "#B015803d" else "#B07f1d1d")); cornerRadius = dp(10).toFloat()
            }
            renderPresets(j.optJSONArray("presets"))
        }
    }

    private fun renderPresets(arr: JSONArray?) {
        presetsRow.removeAllViews()
        if (arr == null || arr.length() == 0) {
            presetsRow.addView(TextView(context).apply { text = "Sin lugares guardados"; setTextColor(Color.parseColor("#94a3b8")); setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f); setPadding(dp(4), 0, dp(8), 0) })
            return
        }
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val tk = o.optString("token", ""); val nm = o.optString("name", "Lugar")
            val b = Button(context).apply {
                text = nm; isAllCaps = false; setTextColor(Color.WHITE); setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f); typeface = Typeface.DEFAULT_BOLD
                setPadding(dp(10), dp(2), dp(10), dp(2))
                background = GradientDrawable().apply { setColor(Color.parseColor("#1e293b")); cornerRadius = dp(14).toFloat() }
                layoutParams = LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(32)).apply { marginEnd = dp(5) }
                setOnClickListener { statusTxt.text = "Yendo a " + nm + "..."; sendPtz(JSONObject().put("cmd", "goto").put("token", tk)) }
                setOnLongClickListener {
                    AlertDialog.Builder(context).setTitle("Borrar lugar?").setMessage(nm)
                        .setPositiveButton("Borrar") { _, _ -> sendPtz(JSONObject().put("cmd", "del_preset").put("token", tk)) }
                        .setNegativeButton("No", null).show(); true
                }
            }
            presetsRow.addView(b)
        }
    }

    private fun askNewPreset() {
        val inp = EditText(context).apply { hint = "Ej: Puerta, Auto, Calle"; setTextColor(Color.BLACK) }
        AlertDialog.Builder(context).setTitle("Guardar lugar actual").setView(inp)
            .setPositiveButton("Guardar") { _, _ ->
                val nm = inp.text.toString().trim()
                if (nm.isNotEmpty()) sendPtz(JSONObject().put("cmd", "set_preset").put("name", nm))
            }.setNegativeButton("Cancelar", null).show()
    }

    private fun takeSnap() {
        statusTxt.text = "Sacando foto 3MP..."
        thread {
            var ok = false
            try {
                val c = (URL(hostBase + "/cam/snap.jpg?pin=" + camPin + "&t=" + System.currentTimeMillis()).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 6000; readTimeout = 8000
                }
                if (c.responseCode == 200) {
                    val bytes = c.inputStream.readBytes()
                    val fn = "AstaCam_" + System.currentTimeMillis() + ".jpg"
                    if (Build.VERSION.SDK_INT >= 29) {
                        val cv = ContentValues().apply {
                            put(MediaStore.Images.Media.DISPLAY_NAME, fn); put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                            put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/AstaCam")
                        }
                        val uri = context.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, cv)
                        if (uri != null) { context.contentResolver.openOutputStream(uri)?.use { it.write(bytes) }; ok = true }
                    }
                }
                c.disconnect()
            } catch (_: Exception) {}
            mainH.post { statusTxt.text = if (ok) "📸 Foto 3MP en Galeria!" else "Error sacando foto" }
        }
    }

    private fun applyTx() {
        val maxX = ((playerView.width * (zm - 1f)) / 2f).coerceAtLeast(0f)
        val maxY = ((playerView.height * (zm - 1f)) / 2f).coerceAtLeast(0f)
        px = px.coerceIn(-maxX, maxX); py = py.coerceIn(-maxY, maxY)
        playerView.scaleX = zm; playerView.scaleY = zm; playerView.translationX = px; playerView.translationY = py
        if (zm > 1.05f) statusTxt.text = "Zoom " + String.format("%.1fx", zm)
    }

    fun startStream() {
        stopStream(); loadStatus()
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
        exo.setMediaItem(MediaItem.fromUri(hostBase + "/cam/raw.ts?pin=" + camPin + "&q=" + quality + "&t=" + System.currentTimeMillis()))
        exo.prepare(); exo.playWhenReady = true; player = exo
    }

    fun stopStream() { playerView.player = null; player?.release(); player = null }
}
