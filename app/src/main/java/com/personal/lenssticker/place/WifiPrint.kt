package com.personal.lenssticker.place

import android.annotation.SuppressLint
import android.content.Context
import android.net.wifi.ScanResult
import android.net.wifi.WifiManager
import com.personal.lenssticker.data.Ap
import kotlin.math.ceil
import kotlin.math.max

/**
 * 게이트 자리의 와이파이 지문. 접속하지 않고 보이는 BSSID 와 세기만 쓴다.
 * 건물 사이라 GPS 가 튈 때 '게이트에 왔다' 를 한 번 더 확인한다.
 */
object WifiPrint {
    data class Match(val seen: Int, val of: Int) {
        val ok: Boolean get() = of >= 2 && seen >= max(2, ceil(of * 0.4).toInt())
    }

    /** 센 것부터 [n] 개 */
    fun fromScan(results: List<ScanResult>, n: Int = 15): List<Ap> = results
        .filter { it.level >= -88 && !it.BSSID.isNullOrBlank() }
        .sortedByDescending { it.level }
        .distinctBy { it.BSSID.lowercase() }
        .take(n)
        .map { Ap(it.BSSID.lowercase(), it.level) }

    /** 저장한 것 가운데 센 8개 중 몇 개가 비슷한 세기(15dB 안)로 보이나 */
    fun match(saved: List<Ap>, now: List<ScanResult>): Match {
        val top = saved.sortedByDescending { it.rssi }.take(8)
        if (top.isEmpty()) return Match(0, 0)
        val levels = HashMap<String, Int>()
        now.forEach { r ->
            val b = r.BSSID?.lowercase() ?: return@forEach
            levels[b] = max(levels[b] ?: -200, r.level)
        }
        val seen = top.count { ap -> (levels[ap.bssid] ?: -200) >= ap.rssi - 15 }
        return Match(seen, top.size)
    }

    @SuppressLint("MissingPermission")
    fun results(ctx: Context): List<ScanResult> = runCatching {
        ctx.applicationContext.getSystemService(WifiManager::class.java)?.scanResults.orEmpty()
    }.getOrDefault(emptyList())

    /** 검색을 부탁한다. 안드로이드가 2분에 4번으로 막으므로 30초보다 자주 부르지 않는다 */
    @Suppress("DEPRECATION")
    fun requestScan(ctx: Context): Boolean = runCatching {
        ctx.applicationContext.getSystemService(WifiManager::class.java)?.startScan() == true
    }.getOrDefault(false)
}
