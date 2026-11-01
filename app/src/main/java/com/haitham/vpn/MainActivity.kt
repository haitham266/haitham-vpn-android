package com.haitham.vpn

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.webkit.ConsoleMessage
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

class MainActivity : AppCompatActivity() {

    private var web: WebView? = null
    private var status: TextView? = null
    private lateinit var root: FrameLayout
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private lateinit var ev: ExternalVpn

    /** إعداد الاتصال المنتظر لحين رجوع المستخدم من شاشة موافقة. */
    @Volatile private var pendingConfig: String? = null

    // موافقة واجهة OpenVPN (مرة واحدة فقط)
    private val apiConsent = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        val cfg = pendingConfig
        if (r.resultCode == RESULT_OK && cfg != null) startConnect(cfg)
        else { pendingConfig = null; fail("PERMISSION") }
    }

    // إذن نظام الـ VPN
    private val vpnConsent = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        val cfg = pendingConfig
        if (r.resultCode == RESULT_OK && cfg != null) startConnect(cfg)
        else { pendingConfig = null; fail("PERMISSION") }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Thread.setDefaultUncaughtExceptionHandler { _, e -> runOnUiThread { showFatal(e) } }

        // شاشة أصلية فوراً
        root = FrameLayout(this).apply { setBackgroundColor(0xFF0b1020.toInt()) }
        status = TextView(this).apply {
            text = "Haitham VPN  v${BuildConfig.VERSION_NAME}\nيبدأ التشغيل..."
            setTextColor(0xFFBFC8E6.toInt()); textSize = 15f
            setPadding(48, 140, 48, 40); setTextIsSelectable(true)
        }
        root.addView(status)
        setContentView(root)

        ev = ExternalVpn(applicationContext)
        ev.listener = object : ExternalVpn.Listener {
            override fun onStatus(state: String, level: String) = pushState(state, level)
            override fun onServiceGone() {}
        }

        root.post { initWebView() }
        // ربط المحرك فقط (بدون أي طلب موافقة) بعد ظهور الواجهة
        root.postDelayed({ try { ev.bind() } catch (_: Throwable) {} }, 800)
    }

    @Suppress("SetJavaScriptEnabled")
    private fun initWebView() {
        try {
            val w = WebView(this)
            web = w
            w.setBackgroundColor(0xFF0b1020.toInt())
            w.settings.javaScriptEnabled = true
            w.settings.domStorageEnabled = true
            w.settings.cacheMode = WebSettings.LOAD_NO_CACHE
            w.webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView?, url: String?) { status?.visibility = View.GONE }
                override fun onReceivedError(view: WebView?, req: WebResourceRequest?, err: WebResourceError?) {
                    if (req?.isForMainFrame == true) diag("WebView error: ${err?.errorCode} ${err?.description}")
                }
            }
            w.webChromeClient = object : WebChromeClient() {
                override fun onConsoleMessage(m: ConsoleMessage?): Boolean = true
            }
            w.addJavascriptInterface(Bridge(), "Android")
            root.addView(w)
            w.loadUrl("file:///android_asset/index.html")
        } catch (e: Throwable) {
            showFatal(e)
        }
    }

    override fun onDestroy() {
        try { ev.unbind() } catch (_: Throwable) {}
        super.onDestroy()
    }

    // ---------- الاتصال ----------
    private fun startConnect(cfg: String) {
        pendingConfig = cfg
        ev.prepareAndStart(cfg) { consent, vpnPerm, error ->
            runOnUiThread {
                when {
                    error != null -> { pendingConfig = null; fail(if (error == "ENGINE_NOT_BOUND") "ENGINE_MISSING" else error) }
                    consent != null -> safeLaunch { apiConsent.launch(consent) }
                    vpnPerm != null -> safeLaunch { vpnConsent.launch(vpnPerm) }
                    else -> {
                        pendingConfig = null
                        // بدأ المحرك فعلياً — تبدأ مهلة الاتصال القصيرة في الواجهة من الآن
                        push("vpn:starting", JSONObject().put("ok", true))
                    }
                }
            }
        }
    }

    private fun safeLaunch(block: () -> Unit) {
        try { block() } catch (e: Throwable) { pendingConfig = null; fail("LAUNCH: ${e.message}") }
    }

    private fun fail(code: String) {
        push("vpn:state", JSONObject().put("state", "disconnected").put("error", code))
    }

    // ---------- الجسر إلى الواجهة ----------
    private fun push(channel: String, data: JSONObject) {
        runOnUiThread {
            try {
                val js = "window.__native && window.__native(${JSONObject.quote(channel)}, ${JSONObject.quote(data.toString())})"
                web?.evaluateJavascript(js, null)
            } catch (_: Throwable) {}
        }
    }

    private fun pushState(state: String, level: String) {
        val s = when {
            level.contains("AUTH_FAILED") || state == "AUTH_FAILED" -> "authfail"
            level == "LEVEL_CONNECTED" -> "connected"
            level.contains("NOTCONNECTED") || state == "NOPROCESS" || state == "EXITING" -> "disconnected"
            else -> "connecting"
        }
        val o = JSONObject().put("raw", state).put("lvl", level)
        if (s == "authfail") o.put("state", "disconnected").put("error", "AUTH_FAILED") else o.put("state", s)
        push("vpn:state", o)
    }

    inner class Bridge {
        @JavascriptInterface
        fun fetchServers(reqId: String) {
            scope.launch {
                val csv = withContext(Dispatchers.IO) { try { ServerRepo.fetchCsv() } catch (_: Throwable) { null } }
                push("servers:result", JSONObject().put("reqId", reqId).put("csv", csv ?: ""))
            }
        }

        @JavascriptInterface
        fun connect(ovpn: String, name: String) {
            runOnUiThread {
                if (!ev.isEngineInstalled()) { fail("ENGINE_MISSING"); return@runOnUiThread }
                ev.bind()
                startConnect(ovpn)
            }
        }

        @JavascriptInterface
        fun disconnect() { ev.disconnect() }

        @JavascriptInterface
        fun engineInstalled(): Boolean = ev.isEngineInstalled()

        @JavascriptInterface
        fun installEngine() { runOnUiThread { ev.openEngineInstall() } }

        /** هل يوجد نفق VPN نشط فعلاً في النظام؟ (كشف احتياطي للاتصال) */
        @JavascriptInterface
        fun isVpnActive(): Boolean = try {
            if (android.os.Build.VERSION.SDK_INT >= 23) {
                val cm = getSystemService(CONNECTIVITY_SERVICE) as android.net.ConnectivityManager
                cm.allNetworks.any { n ->
                    cm.getNetworkCapabilities(n)?.hasTransport(android.net.NetworkCapabilities.TRANSPORT_VPN) == true
                }
            } else false
        } catch (_: Throwable) { false }

        /**
         * يفحص عدة سيرفرات بالتوازي (اتصال TCP بمهلة قصيرة) ويعيد زمن الاستجابة لكل سيرفر يرد.
         * المدخل: [{"id":..,"ip":..,"port":..}]  — المخرج عبر probe:result: {"id": ms, ...}
         */
        @JavascriptInterface
        fun probe(reqId: String, listJson: String) {
            scope.launch {
                val out = withContext(Dispatchers.IO) {
                    val res = JSONObject()
                    try {
                        val arr = org.json.JSONArray(listJson)
                        val jobs = (0 until arr.length()).map { i ->
                            val o = arr.getJSONObject(i)
                            async {
                                val t0 = System.nanoTime()
                                try {
                                    java.net.Socket().use { s ->
                                        s.connect(java.net.InetSocketAddress(o.getString("ip"), o.getInt("port")), 2500)
                                    }
                                    o.getString("id") to ((System.nanoTime() - t0) / 1_000_000)
                                } catch (_: Throwable) { null }
                            }
                        }
                        jobs.forEach { j -> j.await()?.let { (id, ms) -> res.put(id, ms) } }
                    } catch (_: Throwable) {}
                    res
                }
                push("probe:result", JSONObject().put("reqId", reqId).put("data", out))
            }
        }

        @JavascriptInterface
        fun publicIp(reqId: String) {
            scope.launch {
                val r = withContext(Dispatchers.IO) { lookupIp() }
                push("ip:result", JSONObject().put("reqId", reqId).put("data", r))
            }
        }
    }

    private fun lookupIp(): String {
        for (u in listOf("https://ipwho.is/", "https://api.ipify.org?format=json")) {
            try {
                val c = (URL(u).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 7000; readTimeout = 7000
                    setRequestProperty("User-Agent", "HaithamVPN/1.0")
                }
                if (c.responseCode / 100 == 2) { val t = c.inputStream.bufferedReader().use { it.readText() }; c.disconnect(); return t }
                c.disconnect()
            } catch (_: Throwable) {}
        }
        return "{}"
    }

    // ---------- تشخيص ----------
    private fun diag(msg: String) {
        runOnUiThread {
            status?.apply { visibility = View.VISIBLE; bringToFront(); text = "Haitham VPN — تشخيص\n\n$msg" }
        }
    }

    private fun showFatal(e: Throwable) {
        try {
            val tv = TextView(this).apply {
                text = "Haitham VPN v${BuildConfig.VERSION_NAME} - خطأ\n\n" + android.util.Log.getStackTraceString(e)
                setTextColor(0xFFFFFFFF.toInt()); setBackgroundColor(0xFF0b1020.toInt())
                textSize = 12f; setPadding(24, 48, 24, 24); setTextIsSelectable(true)
            }
            setContentView(ScrollView(this).apply { addView(tv) })
        } catch (_: Throwable) {}
    }
}
