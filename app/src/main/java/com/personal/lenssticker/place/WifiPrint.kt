package com.personal.lenssticker.place

import android.annotation.SuppressLint
import android.content.Context
import android.net.wifi.ScanResult
import android.net.wifi.WifiManager
import android.os.SystemClock
import com.personal.lenssticker.data.Ap
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * 지점 자리의 와이파이 지문. 접속하지 않고 보이는 BSSID 와 세기만 쓴다. 폰 밖으로 보내지 않는다.
 * 건물 안이라 GPS 가 흐릴 때 '이 지점에 왔다'를 알아본다.
 * 저장은 여러 번 검색해 평균 내고, 비교는 점수(0~1)로 해서 가장 닮은 지점 하나만 고른다.
 */
object WifiPrint {
    /** [seen] 비슷한 세기로 보인 수, [of] 비교한 수, [score] 닮음 (세기 차이 0dB 면 1, 20dB 넘거나 안 보이면 0 의 평균) */
    data class Match(val seen: Int, val of: Int, val score: Float) {
        val ok: Boolean get() = of >= 2 && seen >= max(2, ceil(of * 0.4).toInt()) && score >= 0.35f
        val pct: Int get() = (score * 100).roundToInt()
    }

    /** 비교용으로 이름을 고른다: 소문자, 글자와 숫자만 ('My-Net 5G' 와 'my net' 이 같게) */
    fun norm(s: String): String = s.lowercase().filter { it.isLetterOrDigit() }

    @Suppress("DEPRECATION")
    fun ssid(r: ScanResult): String = r.wifiSsid?.toString()?.removeSurrounding("\"") ?: r.SSID.orEmpty()

    /** 이름에 [key] 가 들어간 와이파이만 (회사 것). [key] 가 비었으면 빈 목록 */
    fun company(results: List<ScanResult>, key: String): List<ScanResult> {
        val k = norm(key)
        if (k.isEmpty()) return emptyList()
        return results.filter { norm(ssid(it)).contains(k) }
    }

    /**
     * 회사 와이파이가 둘 넘게 보이면 그것만, 아니면 전부.
     * 사람들 핫스팟처럼 움직이는 와이파이가 지문에 섞이지 않게 한다.
     */
    fun pick(results: List<ScanResult>, key: String): List<ScanResult> {
        val c = company(results, key)
        return if (c.size >= 2) c else results
    }

    /** 검색 결과 하나에서 센 것부터 [n] 개 */
    fun fromScan(results: List<ScanResult>, n: Int = 15): List<Ap> = results
        .filter { it.level >= -88 && !it.BSSID.isNullOrBlank() }
        .sortedByDescending { it.level }
        .distinctBy { it.BSSID.lowercase() }
        .take(n)
        .map { Ap(it.BSSID.lowercase(), it.level) }

    /** 여러 번 검색한 것을 합친다. 세 번 넘게 검색했으면 두 번 넘게 보인 것만, 세기는 평균 */
    fun merge(scans: List<List<Ap>>, n: Int = 15): List<Ap> {
        val good = scans.filter { it.isNotEmpty() }
        if (good.isEmpty()) return emptyList()
        val need = if (good.size >= 3) 2 else 1
        return good.flatten()
            .groupBy { it.bssid }
            .filter { it.value.size >= need }
            .map { (b, list) -> Ap(b, list.map { it.rssi }.average().roundToInt()) }
            .sortedByDescending { it.rssi }
            .take(n)
    }

    fun levels(now: List<ScanResult>): Map<String, Int> {
        val out = HashMap<String, Int>()
        now.forEach { r ->
            val b = r.BSSID?.lowercase() ?: return@forEach
            out[b] = max(out[b] ?: -200, r.level)
        }
        return out
    }

    fun match(saved: List<Ap>, now: List<ScanResult>): Match = match(saved, levels(now))

    /** 저장한 것 가운데 센 8개와 비교 */
    fun match(saved: List<Ap>, levels: Map<String, Int>): Match {
        val top = saved.sortedByDescending { it.rssi }.take(8)
        if (top.isEmpty()) return Match(0, 0, 0f)
        var seen = 0
        var sim = 0f
        top.forEach { ap ->
            val lv = levels[ap.bssid] ?: return@forEach
            if (lv >= ap.rssi - 15) seen++
            sim += (1f - abs(lv - ap.rssi) / 20f).coerceIn(0f, 1f)
        }
        return Match(seen, top.size, sim / top.size)
    }

    /** 최근 [maxAgeMs] 안에 검색된 것만 (오래 남은 결과로 엉뚱한 자리를 잡지 않게) */
    @SuppressLint("MissingPermission")
    fun results(ctx: Context, maxAgeMs: Long = 60_000L): List<ScanResult> = runCatching {
        val nowUs = SystemClock.elapsedRealtime() * 1000L
        ctx.applicationContext.getSystemService(WifiManager::class.java)?.scanResults.orEmpty()
            .filter { nowUs - it.timestamp <= maxAgeMs * 1000L }
    }.getOrDefault(emptyList())

    /** 검색을 부탁한다. 안드로이드가 2분에 4번으로 막으므로 30초보다 자주 부르지 않는다 */
    @Suppress("DEPRECATION")
    fun requestScan(ctx: Context): Boolean = runCatching {
        ctx.applicationContext.getSystemService(WifiManager::class.java)?.startScan() == true
    }.getOrDefault(false)
}
