package com.haitham.vpn

import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.GZIPInputStream

/**
 * يجلب قائمة سيرفرات VPN Gate من مرايا GitHub (نفس مصدر نسخة الويندوز).
 * الموقع الأصلي vpngate.net محجوب، لكن GitHub/CDN مفتوح، وكل إعداد يتصل
 * مباشرة بعنوان IP على المنفذ 443 فيتجاوز الحجب.
 */
object ServerRepo {

    private val SOURCES = listOf(
        BuildConfig.SERVERS_URL_1,
        BuildConfig.SERVERS_URL_2,
        BuildConfig.SERVERS_URL_3,
        "https://gcore.jsdelivr.net/gh/GeorgeXie2333/vpngate-list-mirror@main/data/vpngate.csv",
        "https://www.vpngate.net/api/iphone/"
    )

    /** يحاول كل مصدر بالترتيب ويعيد أول CSV ناجح، أو null. */
    fun fetchCsv(): String? {
        for (url in SOURCES) {
            try {
                val text = httpGet(url)
                if (text != null && text.contains("OpenVPN_ConfigData_Base64")) return text
            } catch (_: Exception) { }
        }
        return null
    }

    private fun httpGet(spec: String): String? {
        val conn = (URL(spec).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15000
            readTimeout = 20000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "HaithamVPN/1.0 (Android)")
            setRequestProperty("Accept-Encoding", "gzip")
        }
        try {
            if (conn.responseCode / 100 != 2) return null
            val raw = conn.inputStream
            val stream = if ("gzip".equals(conn.contentEncoding, true)) GZIPInputStream(raw) else raw
            BufferedReader(InputStreamReader(stream, Charsets.UTF_8)).use { r ->
                return r.readText()
            }
        } finally {
            conn.disconnect()
        }
    }
}
