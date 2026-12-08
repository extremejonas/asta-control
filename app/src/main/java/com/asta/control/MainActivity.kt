package com.asta.control

import android.Manifest
import android.annotation.SuppressLint
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.webkit.*
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat

class MainActivity : AppCompatActivity() {
    private lateinit var web: WebView
    private lateinit var camNative: CamNativeView
    private val tabBtns = mutableListOf<Button>()
    private val pcUrl = "https://desktop-0eej0k6.tailff0761.ts.net/control"
    private val camWebUrl = "https://taller.tailff0761.ts.net/cam"
    private val wakeUrl = "https://taller.tailff0761.ts.net/pc"
    private var curUrl = pcUrl
    private var inNativeCam = false
    private var allowWebCam = false

    private fun dp(v: Int): Int =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), resources.displayMetrics).toInt()

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Color.parseColor("#0d192b")
        window.navigationBarColor = Color.parseColor("#0d192b")
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.POST_NOTIFICATIONS), 101)
        }
        startMediaService()
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(Color.parseColor("#0d192b")) }
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(Color.parseColor("#0d192b")); setPadding(dp(8), dp(5), dp(8), dp(5))
        }
        bar.addView(TextView(this).apply {
            text = "● Control"; setTextColor(Color.parseColor("#38bdf8"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f); typeface = Typeface.DEFAULT_BOLD; setPadding(dp(2), 0, dp(6), 0)
        })
        listOf("Panel" to pcUrl, "Cam 3K" to camWebUrl, "Prender" to wakeUrl).forEachIndexed { idx, (lbl, u) ->
            val b = Button(this).apply {
                text = lbl; isAllCaps = false; setTextColor(Color.WHITE)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f); typeface = Typeface.DEFAULT_BOLD
                setPadding(dp(6), dp(4), dp(6), dp(4))
                layoutParams = LinearLayout.LayoutParams(0, dp(33), 1f).apply { marginEnd = dp(4) }
                setOnClickListener { selectTab(idx); curUrl = u; if (idx == 1) showNativeCam() else { allowWebCam = false; showWeb(u) } }
            }
            tabBtns.add(b); bar.addView(b)
        }
        bar.addView(Button(this).apply {
            text = "↻"; setTextColor(Color.parseColor("#38bdf8")); setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            background = GradientDrawable().apply { setColor(Color.parseColor("#13233b")); cornerRadius = dp(8).toFloat() }
            layoutParams = LinearLayout.LayoutParams(dp(35), dp(33))
            setOnClickListener { if (inNativeCam) camNative.startStream() else web.reload() }
        })
        root.addView(bar)
        val body = FrameLayout(this).apply { layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f) }
        web = WebView(this).apply {
            setBackgroundColor(Color.parseColor("#08101d"))
            layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            settings.javaScriptEnabled = true; settings.domStorageEnabled = true
            settings.mediaPlaybackRequiresUserGesture = false; settings.cacheMode = WebSettings.LOAD_DEFAULT
            addJavascriptInterface(object {
                @JavascriptInterface
                fun updateMediaState(title: String, paused: Boolean, cur: Int, dur: Int, vol: Int) {
                    ControlMediaService.instance?.updateFromJs(title, paused, cur, dur, vol)
                }
            }, "AndroidControl")
            webChromeClient = WebChromeClient()
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView?, req: WebResourceRequest?): Boolean {
                    val u = req?.url?.toString() ?: ""
                    if (!allowWebCam && (u.endsWith("/cam") || u.endsWith("/cam/"))) { selectTab(1); showNativeCam(); return true }
                    return false
                }
                override fun onReceivedError(view: WebView?, req: WebResourceRequest?, err: WebResourceError?) {
                    if (req?.isForMainFrame == true) {
                        val html = "<html><body style='background:#08101d;color:#e8eaf0;font-family:sans-serif;padding:28px;text-align:center'><h3>Sin conexion con la PC</h3><p style='color:#94a3b8'>Toca <b>Prender</b> arriba o usa <b>Cam 3K</b> directo.</p><button onclick='location.reload()' style='background:#0284c7;color:#fff;border:0;border-radius:10px;padding:12px 22px;font-size:15px'>Reintentar</button></body></html>"
                        view?.loadDataWithBaseURL(curUrl, html, "text/html", "utf-8", null)
                    }
                }
            }
        }
        camNative = CamNativeView(this, { allowWebCam = true; selectTab(1); showWeb(camWebUrl) }) { full -> bar.visibility = if (full) View.GONE else View.VISIBLE }.apply {
            visibility = View.GONE; layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }
        body.addView(web); body.addView(camNative); root.addView(body); setContentView(root)
        selectTab(0); web.loadUrl(pcUrl)
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (inNativeCam) { selectTab(0); allowWebCam = false; showWeb(pcUrl) }
                else if (web.canGoBack()) web.goBack() else finish()
            }
        })
    }

    private fun showNativeCam() { inNativeCam = true; web.visibility = View.GONE; camNative.visibility = View.VISIBLE; camNative.startStream() }
    private fun showWeb(u: String) { inNativeCam = false; camNative.stopStream(); camNative.visibility = View.GONE; web.visibility = View.VISIBLE; web.loadUrl(u) }
    override fun onResume() { super.onResume(); web.onResume(); web.resumeTimers(); startMediaService(); if (inNativeCam) camNative.startStream() }
    override fun onPause() { if (inNativeCam) camNative.stopStream(); web.onPause(); web.pauseTimers(); super.onPause() }
    private fun startMediaService() { val i = Intent(this, ControlMediaService::class.java); if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(i) else startService(i) }
    private fun selectTab(active: Int) {
        tabBtns.forEachIndexed { i, b -> b.background = GradientDrawable().apply { setColor(Color.parseColor(if (i == active) "#0284c7" else "#13233b")); cornerRadius = dp(8).toFloat() } }
    }
}
