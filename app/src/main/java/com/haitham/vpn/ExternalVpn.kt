package com.haitham.vpn

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.net.Uri
import android.os.IBinder
import de.blinkt.openvpn.api.IOpenVPNAPIService
import de.blinkt.openvpn.api.IOpenVPNStatusCallback
import java.util.concurrent.Executors

/**
 * يتحكّم بمحرك "OpenVPN for Android" عبر واجهته الرسمية (AIDL).
 * - لا يطلب أي موافقة عند الإقلاع؛ فقط عند الضغط على اتصال.
 * - كل نداءات binder تُنفّذ في خيط خلفي واحد، وكل الأخطاء ممسوكة.
 */
class ExternalVpn(private val ctx: Context) {

    companion object {
        const val OPENVPN_PACKAGE = "de.blinkt.openvpn"
        const val API_ACTION = "de.blinkt.openvpn.api.IOpenVPNAPIService"
    }

    interface Listener {
        fun onStatus(state: String, level: String)
        fun onServiceGone()
    }

    var listener: Listener? = null
    @Volatile private var api: IOpenVPNAPIService? = null
    @Volatile private var callbackRegistered = false
    private var bound = false
    private val worker = Executors.newSingleThreadExecutor()

    private val callback = object : IOpenVPNStatusCallback.Stub() {
        override fun newStatus(uuid: String?, state: String?, message: String?, level: String?) {
            listener?.onStatus(state ?: "", level ?: "")
        }
    }

    private val conn = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            api = IOpenVPNAPIService.Stub.asInterface(service)
            // لو التطبيق مسموح له مسبقاً، سجّل مستقبل الحالة بصمت
            worker.execute { tryRegisterCallback() }
        }
        override fun onServiceDisconnected(name: ComponentName?) {
            api = null; callbackRegistered = false
            listener?.onServiceGone()
        }
    }

    fun isEngineInstalled(): Boolean = try {
        ctx.packageManager.getPackageInfo(OPENVPN_PACKAGE, 0); true
    } catch (_: Throwable) { false }

    fun isBound(): Boolean = api != null

    /** يربط الخدمة فقط (بدون أي طلب موافقة). */
    fun bind() {
        if (bound || !isEngineInstalled()) return
        val intent = Intent(API_ACTION).apply { setPackage(OPENVPN_PACKAGE) }
        bound = try { ctx.bindService(intent, conn, Context.BIND_AUTO_CREATE) } catch (_: Throwable) { false }
    }

    private fun tryRegisterCallback() {
        if (callbackRegistered) return
        try {
            val a = api ?: return
            if (a.prepare(ctx.packageName) == null) {
                a.registerStatusCallback(callback)
                callbackRegistered = true
            }
        } catch (_: Throwable) { }
    }

    /**
     * يجهّز الاتصال في الخلفية ويعيد النتيجة عبر onResult على الخيط الخلفي:
     *  - consent: Intent لموافقة واجهة OpenVPN (يُفتح من الـ Activity)
     *  - vpnPerm: Intent لإذن نظام الـ VPN
     *  - null/null: جاهز، وتم بدء الاتصال
     */
    fun prepareAndStart(config: String, onResult: (consent: Intent?, vpnPerm: Intent?, error: String?) -> Unit) {
        worker.execute {
            try {
                // انتظر الربط حتى 5 ثوانٍ
                var waited = 0
                while (api == null && waited < 5000) { Thread.sleep(100); waited += 100 }
                val a = api ?: run { onResult(null, null, "ENGINE_NOT_BOUND"); return@execute }

                val consent = a.prepare(ctx.packageName)
                if (consent != null) { onResult(consent, null, null); return@execute }

                tryRegisterCallback()

                val perm = a.prepareVPNService()
                if (perm != null) { onResult(null, perm, null); return@execute }

                a.startVPN(config)
                onResult(null, null, null)
            } catch (t: Throwable) {
                onResult(null, null, "API: ${t.javaClass.simpleName}: ${t.message}")
            }
        }
    }

    fun disconnect() {
        worker.execute { try { api?.disconnect() } catch (_: Throwable) { } }
    }

    fun unbind() {
        worker.execute { try { if (callbackRegistered) api?.unregisterStatusCallback(callback) } catch (_: Throwable) { } }
        if (bound) { try { ctx.unbindService(conn) } catch (_: Throwable) { }; bound = false }
    }

    fun openEngineInstall() {
        try {
            ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$OPENVPN_PACKAGE"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: Throwable) {
            try {
                ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/apps/details?id=$OPENVPN_PACKAGE"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            } catch (_: Throwable) { }
        }
    }
}
