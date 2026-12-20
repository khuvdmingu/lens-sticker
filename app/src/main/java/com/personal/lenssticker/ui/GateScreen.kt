package com.personal.lenssticker.ui

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.os.Looper
import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.personal.lenssticker.Sticker
import com.personal.lenssticker.data.Ap
import com.personal.lenssticker.data.Gate
import com.personal.lenssticker.data.Store
import com.personal.lenssticker.place.GatePlace
import com.personal.lenssticker.place.WifiPrint
import kotlinx.coroutines.delay
import kotlin.math.max

/** 위치를 1초마다 모은다 (이 화면이 열려 있는 동안만) */
private class Recorder(private val ctx: Context) {
    data class Fix(val lat: Double, val lng: Double, val acc: Float)

    val fixes = mutableStateListOf<Fix>()
    private var cb: LocationCallback? = null

    @SuppressLint("MissingPermission")
    fun start() {
        stop()
        fixes.clear()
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
    }

    fun stop() {
        cb?.let { c -> runCatching { LocationServices.getFusedLocationProviderClient(ctx).removeLocationUpdates(c) } }
        cb = null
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

private enum class Step { IDLE, COLLECTING, REVIEW }

private val NAMES = listOf("정문", "후문", "동문", "서문", "게이트")

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun GateScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    val app = ctx.applicationContext
    BackHandler { onBack() }
    var hasFine by remember { mutableStateOf(GatePlace.hasFine(app)) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        hasFine = GatePlace.hasFine(app)
    }
    val rec = remember { Recorder(app) }
    var step by remember { mutableStateOf(Step.IDLE) }
    var elapsed by remember { mutableIntStateOf(0) }
    var result by remember { mutableStateOf<Recorder.Fix?>(null) }
    var wifi by remember { mutableStateOf<List<Ap>>(emptyList()) }
    var name by remember { mutableStateOf(NAMES[Store.snap(app).gates.size.coerceAtMost(NAMES.size - 1)]) }
    var paste by remember { mutableStateOf("") }
    var pasteMsg by remember { mutableStateOf("") }
    DisposableEffect(Unit) { onDispose { rec.stop() } }

    if (step == Step.COLLECTING) {
        LaunchedEffect(Unit) {
            rec.start()
            WifiPrint.requestScan(app)
            val t0 = SystemClock.elapsedRealtime()
            while (true) {
                delay(1_000L)
                elapsed = ((SystemClock.elapsedRealtime() - t0) / 1000).toInt()
                val good = rec.fixes.count { it.acc <= 6f }
                if (elapsed >= 30 || (elapsed >= 10 && good >= 10)) break
            }
            rec.stop()
            result = rec.average()
            wifi = WifiPrint.fromScan(WifiPrint.results(app))
            step = Step.REVIEW
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(Ink.Bg)
            .systemBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        TopBar("게이트 정하기", onBack)
        VGap(8.dp)
        if (!hasFine) {
            CardBox {
                Txt("정확한 위치가 필요해요", Type.Title)
                VGap(8.dp)
                Txt("게이트 자리를 저장하고, 평일 아침에 가까이 왔는지 볼 때만 써요. 위치는 폰 밖으로 나가지 않아요.", Type.Soft)
                VGap(16.dp)
                PillButton("허용", Modifier.fillMaxWidth(), tone = Tone.PRIMARY) {
                    ask.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
                }
            }
            return@Column
        }

        CardBox {
            when (step) {
                Step.IDLE -> {
                    Txt("게이트 바로 앞에 서서 눌러 주세요", Type.Title)
                    VGap(8.dp)
                    Txt("스티커를 붙이는 자리에서 30초 동안 위치를 모아 정확한 것만 평균 내요. 그 자리의 와이파이 목록도 같이 저장해요 (접속은 안 해요).", Type.Soft)
                    VGap(16.dp)
                    PillButton("여기가 게이트예요", Modifier.fillMaxWidth(), tone = Tone.PRIMARY) {
                        elapsed = 0
                        step = Step.COLLECTING
                    }
                }
                Step.COLLECTING -> {
                    Txt("위치를 모으는 중이에요", Type.Title)
                    VGap(8.dp)
                    val last = rec.fixes.lastOrNull()
                    val now = last?.let { "지금 정확도 ${it.acc.toInt()}m" } ?: "위치를 기다리는 중"
                    Txt("${rec.fixes.size}개 모았어요. $now", Type.Soft)
                    VGap(12.dp)
                    Bar(elapsed / 30f, Ink.Primary)
                    VGap(8.dp)
                    Txt("하늘이 트인 쪽에서 가만히 들고 있어 주세요.", Type.Meta)
                }
                Step.REVIEW -> {
                    val r = result
                    if (r == null) {
                        Txt("위치를 못 잡았어요", Type.Title)
                        VGap(8.dp)
                        Txt("폰 위치가 켜져 있는지 보고 다시 해 주세요.", Type.Soft)
                    } else {
                        Txt("정확도 약 ${r.acc.toInt()}m, 와이파이 ${wifi.size}개", Type.Title)
                        if (r.acc > 25f) {
                            VGap(8.dp)
                            Txt("정확도가 낮아요. 건물에서 조금 떨어져 하늘이 트인 곳에서 다시 모아 보세요.", Type.Soft, color = Ink.Warn)
                        }
                        VGap(16.dp)
                        Txt("이름", Type.Label)
                        VGap(8.dp)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            NAMES.forEach { n -> Chip(n, name == n) { name = n } }
                        }
                        VGap(16.dp)
                        PillButton("저장", Modifier.fillMaxWidth(), tone = Tone.PRIMARY) {
                            Store.addGate(app, Gate(name, r.lat, r.lng, r.acc, wifi, System.currentTimeMillis()))
                            Sticker.rearm(app)
                            onBack()
                        }
                    }
                    VGap(8.dp)
                    PillButton("다시 모으기", Modifier.fillMaxWidth(), tone = Tone.GHOST) {
                        elapsed = 0
                        step = Step.COLLECTING
                    }
                }
            }
        }

        VGap(12.dp)
        CardBox {
            Txt("좌표 붙여넣기", Type.Title)
            VGap(8.dp)
            Txt("지도 앱에서 게이트를 길게 눌러 복사한 좌표를 넣어요. 예: 37.12345, 127.12345. 와이파이 확인은 빠져요.", Type.Soft)
            VGap(12.dp)
            val shape = remember { RoundedCornerShape(16.dp) }
            Box(
                Modifier
                    .fillMaxWidth()
                    .clip(shape)
                    .background(Ink.Muted)
                    .padding(horizontal = 16.dp, vertical = 14.dp),
            ) {
                if (paste.isEmpty()) Txt("위도, 경도", Type.Body, color = Ink.TextFaint)
                BasicTextField(
                    value = paste,
                    onValueChange = { paste = it },
                    textStyle = Type.Body,
                    cursorBrush = SolidColor(Ink.Primary),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            if (pasteMsg.isNotEmpty()) {
                VGap(8.dp)
                Txt(pasteMsg, Type.Meta, color = Ink.Warn)
            }
            VGap(12.dp)
            PillButton("이 좌표로 저장", Modifier.fillMaxWidth()) {
                val ll = parseLatLng(paste)
                if (ll == null) {
                    pasteMsg = "위도와 경도를 쉼표로 나눠 넣어 주세요."
                } else {
                    Store.addGate(app, Gate(name, ll.first, ll.second, 0f, emptyList(), System.currentTimeMillis()))
                    Sticker.rearm(app)
                    onBack()
                }
            }
        }

        if (Store.snap(app).gates.isNotEmpty()) {
            VGap(12.dp)
            MeasureCard(app)
        }
        VGap(24.dp)
    }
}

/** 지금 자리에서 가장 가까운 게이트까지 거리 재기 (알릴 거리를 고를 때) */
@Composable
private fun MeasureCard(app: Context) {
    val rec = remember { Recorder(app) }
    var running by remember { mutableStateOf(false) }
    var text by remember { mutableStateOf("") }
    var acc by remember { mutableFloatStateOf(0f) }
    DisposableEffect(Unit) { onDispose { rec.stop() } }
    if (running) {
        LaunchedEffect(Unit) {
            rec.start()
            delay(10_000L)
            rec.stop()
            val r = rec.average()
            val g = r?.let { GatePlace.nearest(Store.snap(app).gates, it.lat, it.lng) }
            text = if (r == null || g == null) "위치를 못 잡았어요" else "'${g.first.name}'까지 약 ${g.second.toInt()}m"
            acc = r?.acc ?: 0f
            running = false
        }
    }
    CardBox {
        Txt("지금 거리 재기", Type.Title)
        VGap(8.dp)
        Txt("평소 스티커를 붙이고 싶은 자리에 서서 재 보면, 알릴 거리를 고르기 쉬워요.", Type.Soft)
        if (text.isNotEmpty()) {
            VGap(12.dp)
            Row {
                Txt(text, Type.Label)
                if (acc > 0f) {
                    HGap(8.dp)
                    Txt("(정확도 ${acc.toInt()}m)", Type.Meta)
                }
            }
        }
        VGap(12.dp)
        PillButton(if (running) "10초 재는 중" else "재기", Modifier.fillMaxWidth(), enabled = !running) {
            text = ""
            running = true
        }
    }
}

private fun parseLatLng(s: String): Pair<Double, Double>? {
    val m = Regex("""(-?\d{1,3}(?:\.\d+)?)\s*[, ]\s*(-?\d{1,3}(?:\.\d+)?)""").find(s.trim()) ?: return null
    val la = m.groupValues[1].toDoubleOrNull() ?: return null
    val ln = m.groupValues[2].toDoubleOrNull() ?: return null
    if (la !in -90.0..90.0 || ln !in -180.0..180.0) return null
    return la to ln
}
