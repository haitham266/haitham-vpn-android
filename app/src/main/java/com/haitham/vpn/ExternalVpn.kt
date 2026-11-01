package com.haitham.vpn

import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.net.Uri
import android.os.IBinder
import android.os.RemoteException
import de.blinkt.openvpn.api.APIVpnProfile
import de.blinkt.openvpn.api.IOpenVPNAPIService
import de.blinkt.openvpn.api.IOpenVPNStatusCallback

/**
 * يتحكّم بمحرك "OpenVPN for Android" المثبّت عبر واجهته الرسمية (AIDL).
 * تطبيقنا يبقى خفيفاً بلا كود native؛ المحرك يقوم بالاتصال الفعلي.
 */
class ExternalVpn(private val ctx: Context) {

    companion object {
        const val OPENVPN_PACKAGE = "de.blinkt.openvpn"
        const val API_ACTION = "de.blinkt.openvpn.api.IOpenVPNAPIService"
        const val MARKET_URL = "https://play.google.com/store/apps/details?id=de.blinkt.openvpn"
    }

    interface Listener {
        fun onStatus(state: String, level: String)
        fun onServiceGone()
    }

    var listener: Listener? = null
    private var api: IOpenVPNAPIService? = null
    private var bound = false

    private val callback = object : IOpenVPNStatusCallback.Stub() {
        override fun newStatus(uuid: String?, state: String?, message: String?, level: String?) {
            listener?.onStatus(state ?: "", level ?: "")
        }
    }

    private val conn = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            api = IOpenVPNAPIService.Stub.asInterface(service)
            // نداءات binder متزامنة — نشغّلها خارج الخيط الرئيسي لتفادي التجمّد
            Thread {
                try {
                    val i = api?.prepare(ctx.packageName)
                    if (i != null) {
                        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        pendingPermission?.invoke(i)
                    } else {
                        api?.registerStatusCallback(callback)
                        onReady?.invoke()
                    }
                } catch (_: Exception) {}
            }.start()
        }
        override fun onServiceDisconnected(name: ComponentName?) {
            api = null; listener?.onServiceGone()
        }
    }

    private var onReady: (() -> Unit)? = null
    private var pendingPermission: ((Intent) -> Unit)? = null

    /** يتحقق إن كان محرك OpenVPN مثبتاً. */
    fun isEngineInstalled(): Boolean = try {
        ctx.packageManager.getPackageInfo(OPENVPN_PACKAGE, 0); true
    } catch (_: Exception) { false }

    /** يربط الخدمة. onReady عند الجاهزية، onNeedPermission لو طلب موافقة. */
    fun bind(onReady: () -> Unit, onNeedPermission: (Intent) -> Unit) {
        this.onReady = onReady
        this.pendingPermission = onNeedPermission
        if (!isEngineInstalled()) { listener?.onServiceGone(); return }
        val intent = Intent(API_ACTION).apply { setPackage(OPENVPN_PACKAGE) }
        bound = try { ctx.bindService(intent, conn, Context.BIND_AUTO_CREATE) } catch (_: Exception) { false }
    }

    /** يُستدعى بعد رجوع المستخدم من شاشة الموافقة. */
    fun onPermissionGranted() {
        try { api?.registerStatusCallback(callback); onReady?.invoke() } catch (_: RemoteException) {}
    }

    /** يطلب إذن نظام الـ VPN مسبقاً إن لزم. */
    fun prepareVpnService(): Intent? = try { api?.prepareVPNService() } catch (_: RemoteException) { null }

    /** يبدأ الاتصال من إعداد .ovpn نصّي (الشهادات والبيانات مضمّنة داخله). */
    fun start(inlineConfig: String): Boolean = try {
        api?.startVPN(inlineConfig); true
    } catch (e: RemoteException) { false }

    fun disconnect() { try { api?.disconnect() } catch (_: RemoteException) {} }

    fun unbind() {
        try { api?.unregisterStatusCallback(callback) } catch (_: Exception) {}
        if (bound) { try { ctx.unbindService(conn) } catch (_: Exception) {}; bound = false }
    }

    /** يفتح متجر تثبيت محرك OpenVPN. */
    fun openEngineInstall() {
        try {
            val i = Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$OPENVPN_PACKAGE"))
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK); ctx.startActivity(i)
        } catch (_: Exception) {
            val i = Intent(Intent.ACTION_VIEW, Uri.parse(MARKET_URL))
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK); ctx.startActivity(i)
        }
    }
}
