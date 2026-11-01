package com.haitham.vpn

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.webkit.JavascriptInterface
import android.webkit.WebSettings
import android.webkit.WebView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

class MainActivity : AppCompatActivity() {

    private lateinit var web: WebView
    private val scope = CoroutineScope(Dispatchers.Main)
    private lateinit var ev: ExternalVpn
    private val prefs by lazy { getSharedPreferences("haitham", Context.MODE_PRIVATE) }

    private var pendingConfig: String? = null

    // موافقة واجهة OpenVPN الخارجية
    private val apiConsent = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        ev.onPermissionGranted()
        pendingConfig?.let { cfg -> startAfterVpnPrep(cfg) }
    }
    // إذن نظام الـ VPN
    private val vpnConsent = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        val cfg = pendingConfig
        pendingConfig = null
        if (r.resultCode == RESULT_OK && cfg != null) ev.start(cfg)
        else push("vpn:state", JSONObject().put("state", "disconnected").put("error", "PERMISSION"))
    }

    @SuppressWarnings("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // أي خطأ غير متوقّع يُعرض على الشاشة بدل أن يُغلق التطبيق
        Thread.setDefaultUncaughtExceptionHandler { _, e -> runOnUiThread { showFatal(e) } }
        try {
            web = WebView(this)
            setContentView(web)
            web.settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                cacheMode = WebSettings.LOAD_NO_CACHE
            }
            web.addJavascriptInterface(Bridge(), "Android")
            web.loadUrl("file:///android_asset/index.html")

            ev = ExternalVpn(this)
            ev.listener = object : ExternalVpn.Listener {
                override fun onStatus(state: String, level: String) = pushState(state, level)
                override fun onServiceGone() {
                    push("vpn:state", JSONObject().put("state", "disconnected").put("error", "ENGINE_MISSING"))
                }
            }
            // تأجيل ربط المحرك حتى تُرسم الواجهة أولاً (يمنع التجمّد عند الإقلاع)
            web.postDelayed({
                try {
                    ev.bind(
                        onReady = { push("engine:ready", JSONObject().put("ok", true)) },
                        onNeedPermission = { intent -> runOnUiThread { apiConsent.launch(intent) } }
                    )
                } catch (_: Throwable) {}
            }, 600)
        } catch (e: Throwable) {
            showFatal(e)
        }
    }

    private fun showFatal(e: Throwable) {
        try {
            val tv = android.widget.TextView(this).apply {
                text = "Haitham VPN - خطأ عند التشغيل\n\n" + android.util.Log.getStackTraceString(e)
                setTextColor(0xFFFFFFFF.toInt())
                setBackgroundColor(0xFF0b1020.toInt())
                textSize = 12f
                setPadding(24, 48, 24, 24)
                setTextIsSelectable(true)
            }
            setContentView(android.widget.ScrollView(this).apply { addView(tv) })
        } catch (_: Throwable) {}
    }

    override fun onDestroy() { ev.unbind(); super.onDestroy() }

    private fun push(channel: String, data: JSONObject) {
        runOnUiThread {
            val js = "window.__native && window.__native(${JSONObject.quote(channel)}, ${JSONObject.quote(data.toString())})"
            web.evaluateJavascript(js, null)
        }
    }

    private fun pushState(state: String, level: String) {
        val s = when {
            level.contains("CONNECTED") && !level.contains("NOT") -> "connected"
            level.contains("NOTCONNECTED") || state == "NOPROCESS" || state == "DISCONNECTED" -> "disconnected"
            level.contains("AUTH_FAILED") || state == "AUTH_FAILED" -> "authfail"
            else -> "connecting"
        }
        val o = JSONObject().put("raw", state).put("lvl", level)
        if (s == "authfail") o.put("state", "disconnected").put("error", "AUTH_FAILED") else o.put("state", s)
        push("vpn:state", o)
    }

    private fun startAfterVpnPrep(cfg: String) {
        val prep = ev.prepareVpnService()
        if (prep != null) {
            pendingConfig = cfg
            runOnUiThread { vpnConsent.launch(prep) }
        } else {
            pendingConfig = null
            ev.start(cfg)
        }
    }

    inner class Bridge {
        @JavascriptInterface
        fun fetchServers(reqId: String) {
            scope.launch {
                val csv = withContext(Dispatchers.IO) { ServerRepo.fetchCsv() }
                push("servers:result", JSONObject().put("reqId", reqId).put("csv", csv ?: ""))
            }
        }

        @JavascriptInterface
        fun connect(ovpn: String, name: String) {
            if (!ev.isEngineInstalled()) { push("vpn:state", JSONObject().put("state", "disconnected").put("error", "ENGINE_MISSING")); return }
            startAfterVpnPrep(ovpn)
        }

        @JavascriptInterface
        fun disconnect() { ev.disconnect() }

        @JavascriptInterface
        fun engineInstalled(): Boolean = ev.isEngineInstalled()

        @JavascriptInterface
        fun installEngine() { runOnUiThread { ev.openEngineInstall() } }

        @JavascriptInterface
        fun getSettings(): String = prefs.getString("settings", "{}") ?: "{}"

        @JavascriptInterface
        fun setSettings(json: String) { prefs.edit().putString("settings", json).apply() }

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
            } catch (_: Exception) {}
        }
        return "{}"
    }
}
