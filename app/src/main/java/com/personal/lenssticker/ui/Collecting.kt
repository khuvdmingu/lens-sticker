package com.personal.lenssticker.ui

import android.annotation.SuppressLint
import android.content.Context
import android.location.GnssStatus
import android.location.LocationManager
import android.net.wifi.ScanResult
import android.os.Handler
import android.os.Looper
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.personal.lenssticker.place.WifiPrint
import kotlin.math.max

/**
 * 위치를 1초마다 모은다 (기록 화면이 열려 있는 동안만). 보이는 위성 수도 같이 본다.
 * 위성 수는 이미 켠 GPS 의 상태를 읽기만 해서 배터리를 더 쓰지 않는다.
 */
internal class Recorder(private val ctx: Context) {
    data class Fix(val lat: Double, val lng: Double, val acc: Float)

    val fixes = mutableStateListOf<Fix>()

    /** 하늘에 보이는 위성, 그 가운데 위치 계산에 쓴 위성 */
    var satsSeen by mutableIntStateOf(-1)
        private set
    var satsUsed by mutableIntStateOf(0)
        private set

    private var cb: LocationCallback? = null
    private var gnss: GnssStatus.Callback? = null

    @SuppressLint("MissingPermission")
    fun start() {
        stop()
        fixes.clear()
        satsSeen = -1
        satsUsed = 0
        val client = LocationServices.getFusedLocationProviderClient(ctx)
        val req = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 1_000L)
            .setMinUpdateIntervalMillis(500L)
            .build()
        val c = object : LocationCallback() {
            override fun onLocationResult(result: LocationResult) {
                result.locations.forEach { l -> if (l.hasAccuracy()) fixes += Fix(l.latitude, l.longitude, l.accuracy) }
            }
        }
        cb = c
        runCatching { client.requestLocationUpdates(req, c, Looper.getMainLooper()) }
        val g = object : GnssStatus.Callback() {
            override fun onSatelliteStatusChanged(status: GnssStatus) {
                satsSeen = status.satelliteCount
                satsUsed = (0 until status.satelliteCount).count { status.usedInFix(it) }
            }
        }
        gnss = g
        runCatching { ctx.getSystemService(LocationManager::class.java)?.registerGnssStatusCallback(g, Handler(Looper.getMainLooper())) }
    }

    fun stop() {
        cb?.let { c -> runCatching { LocationServices.getFusedLocationProviderClient(ctx).removeLocationUpdates(c) } }
        cb = null
        gnss?.let { g -> runCatching { ctx.getSystemService(LocationManager::class.java)?.unregisterGnssStatusCallback(g) } }
        gnss = null
    }

    /** 정확한 것만 골라 (정확도 제곱의 역수로) 가중 평균. 정확도는 고른 것의 가운데 값 */
    fun average(): Fix? {
        if (fixes.isEmpty()) return null
        val best = fixes.minOf { it.acc }
        val keep = fixes.filter { it.acc <= max(best * 2f, best + 3f) }
        var w = 0.0
        var la = 0.0
        var ln = 0.0
        keep.forEach {
            val k = 1.0 / (it.acc * it.acc).coerceAtLeast(0.25f)
            w += k
            la += it.lat * k
            ln += it.lng * k
        }
        val accs = keep.map { it.acc }.sorted()
        return Fix(la / w, ln / w, accs[accs.size / 2])
    }
}

/** 기록하는 동안 와이파이를 몇 번 읽었고 무엇이 보였는지 (화면에 보여 줄 숫자만) */
internal class WifiTally {
    var reads by mutableIntStateOf(0)
        private set
    var seen by mutableIntStateOf(0)
        private set
    var company by mutableIntStateOf(0)
        private set
    var strongest by mutableIntStateOf(0)
        private set
    /** 지금까지 합쳐서 저장될 수 */
    var kept by mutableIntStateOf(0)

    fun reset() {
        reads = 0
        seen = 0
        company = 0
        strongest = 0
        kept = 0
    }

    fun take(results: List<ScanResult>, key: String) {
        reads++
        seen = results.size
        company = WifiPrint.company(results, key).size
        strongest = results.maxOfOrNull { it.level } ?: 0
    }
}

/**
 * 기록하는 동안 무엇을 받고 있는지 줄마다 보여 준다: GPS 위치, 위성, 와이파이, 남은 시간.
 * 맨 아래에 무엇을 저장하는지 적는다.
 */
@Composable
internal fun CollectPanel(rec: Recorder, wifi: WifiTally, elapsed: Int, total: Int, wifiKey: String, saving: Boolean = true) {
    val last = rec.fixes.lastOrNull()
    val best = rec.fixes.minOfOrNull { it.acc }
    val good = rec.fixes.count { it.acc <= 6f }
    Column(Modifier.fillMaxWidth()) {
        CollectRow(
            "📡",
            "GPS 위치",
            when {
                last == null -> "위치를 기다리는 중이에요"
                else -> "${rec.fixes.size}번 받았어요. 지금 약 ${last.acc.toInt()}m, 가장 좋을 때 약 ${(best ?: last.acc).toInt()}m"
            },
            when {
                last == null -> Ink.TextFaint
                last.acc <= 10f -> Ink.Good
                else -> Ink.Warn
            },
        )
        CollectRow(
            "🛰",
            "위성",
            when {
                rec.satsSeen < 0 -> "위성 신호를 찾는 중이에요"
                rec.satsSeen == 0 -> "위성이 안 보여요. 건물 안이면 와이파이로 알아봐요"
                else -> "${rec.satsSeen}개 보이고, ${rec.satsUsed}개로 위치를 계산해요"
            },
            when {
                rec.satsUsed >= 6 -> Ink.Good
                rec.satsSeen < 0 -> Ink.TextFaint
                else -> Ink.Warn
            },
        )
        CollectRow(
            "📶",
            "주변 와이파이",
            when {
                wifi.reads == 0 -> "첫 검색 결과를 기다리는 중이에요"
                else -> {
                    val comp = if (wifiKey.isNotBlank()) ", 회사 와이파이 ${wifi.company}개" else ""
                    val strong = if (wifi.seen > 0) ". 가장 센 것 ${wifi.strongest}dBm" else ""
                    "검색 ${wifi.reads}번, 지금 ${wifi.seen}개 보여요$comp$strong"
                }
            },
            when {
                wifi.reads == 0 -> Ink.TextFaint
                wifi.seen >= 3 -> Ink.Good
                else -> Ink.Warn
            },
        )
        if (saving) {
            CollectRow(
                "🧮",
                "저장할 것",
                buildString {
                    append(if (rec.fixes.isEmpty()) "아직 평균 낼 위치가 없어요" else "정확한 위치 ${good}개 (6m 안)")
                    if (wifi.kept > 0) append(", 와이파이 ${wifi.kept}개")
                },
                if (good >= 5 || wifi.kept >= 3) Ink.Good else Ink.TextFaint,
            )
        }
        VGap(8.dp)
        Bar(elapsed / total.toFloat().coerceAtLeast(1f), Ink.Primary)
        VGap(8.dp)
        Txt("⏱ ${max(0, total - elapsed)}초 남았어요. 가만히 들고 있어 주세요.", Type.Meta, color = Ink.Text)
        VGap(4.dp)
        Txt(
            if (saving) {
                "저장하는 것: 위치 평균(위도, 경도), 정확도, 주변 와이파이의 기기 번호(BSSID)와 세기 15개까지. 와이파이에 접속하지 않고, 폰 밖으로 보내지 않아요."
            } else {
                "재기만 하고 저장하지 않아요. 와이파이에 접속하지 않고, 폰 밖으로 보내지 않아요."
            },
            Type.Meta,
            color = Ink.TextFaint,
        )
    }
}

@Composable
private fun CollectRow(emoji: String, title: String, value: String, dot: Color) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Txt(emoji, Type.Body, modifier = Modifier.width(28.dp))
        Column(Modifier.weight(1f)) {
            Txt(title, Type.Label)
            Txt(value, Type.Meta)
        }
        HGap(8.dp)
        Dot(dot, size = 8.dp)
    }
}
