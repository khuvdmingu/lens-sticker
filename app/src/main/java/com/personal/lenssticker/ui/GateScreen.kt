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
import androidx.compose.foundation.layout.heightIn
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
import com.personal.lenssticker.data.Kind
import com.personal.lenssticker.data.Rules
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

/** 종류마다 처음 이름 (회사 이름은 코드에 넣지 않는다) */
private fun defaultName(k: Kind) = when (k) {
    Kind.EARLY -> "공원"
    Kind.ENTRY -> "입구"
    Kind.FOOD -> "식당"
    Kind.TOWER -> "타워"
    Kind.GATE -> "게이트"
}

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
    val first = remember { if (Store.snap(app).gates.none { it.kind == Kind.GATE }) Kind.GATE else Kind.TOWER }
    var kind by remember { mutableStateOf(first) }
    var name by remember { mutableStateOf(Store.snap(app).gates.firstOrNull { it.kind == first }?.name ?: defaultName(first)) }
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
    val cleanName = name.trim().ifEmpty { defaultName(kind) }
    val existing = Store.snap(app).gates.any { it.kind == kind && it.name == cleanName }

    Column(
        Modifier
            .fillMaxSize()
            .background(Ink.Bg)
            .systemBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        TopBar("회사 가는 길 정하기", onBack)
        VGap(8.dp)
        if (!hasFine) {
            CardBox {
                Txt("정확한 위치가 필요해요", Type.Title)
                VGap(8.dp)
                Txt("지점을 저장하고, 평일 아침에 가까이 왔는지 볼 때만 써요. 위치는 폰 밖으로 나가지 않아요.", Type.Soft)
                VGap(16.dp)
                PillButton("허용", Modifier.fillMaxWidth(), tone = Tone.PRIMARY) {
                    ask.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
                }
            }
            return@Column
        }

        // 어떤 지점인지
        CardBox {
            Txt("어떤 지점인가요", Type.Title)
            VGap(12.dp)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Kind.entries.forEach { k ->
                    Chip("${k.emoji} ${k.label}", kind == k) {
                        kind = k
                        name = Store.snap(app).gates.firstOrNull { it.kind == k }?.name ?: defaultName(k)
                    }
                }
            }
            VGap(12.dp)
            Txt("이름", Type.Label)
            VGap(8.dp)
            InputBox(name, { name = it }, "이름", singleLine = true)
            val names = Store.snap(app).gates.filter { it.kind == kind }.map { it.name }.distinct()
            if (names.size > 1) {
                VGap(8.dp)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    names.forEach { n -> Chip(n, name == n) { name = n } }
                }
            }
            VGap(8.dp)
            Txt(
                when {
                    existing -> "같은 이름이 있어요. 저장하면 그 자리를 새로 고쳐요."
                    kind == Kind.GATE -> "새 지점으로 더해요. 알리는 반경은 홈의 '알릴 거리'를 따라요."
                    else -> "새 지점으로 더해요. 알리는 반경은 ${kind.defaultR}m예요."
                },
                Type.Meta,
            )
        }

        VGap(12.dp)
        CardBox {
            when (step) {
                Step.IDLE -> {
                    Txt("그 자리에 서서 눌러 주세요", Type.Title)
                    VGap(8.dp)
                    Txt("30초 동안 위치를 모아 정확한 것만 평균 내요. 그 자리의 와이파이 목록도 같이 저장해서 건물 안에서도 알아봐요 (접속은 안 해요).", Type.Soft)
                    VGap(16.dp)
                    PillButton("여기가 $cleanName${Rules.iEyo(cleanName)}", Modifier.fillMaxWidth(), tone = Tone.PRIMARY) {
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
                    Txt("가만히 들고 있어 주세요.", Type.Meta)
                }
                Step.REVIEW -> {
                    val r = result
                    if (r == null) {
                        Txt("위치를 못 잡았어요", Type.Title)
                        VGap(8.dp)
                        Txt("폰 위치가 켜져 있는지 보고 다시 해 주세요.", Type.Soft)
                    } else {
                        Txt("${kind.emoji} $cleanName: 정확도 약 ${r.acc.toInt()}m, 와이파이 ${wifi.size}개", Type.Title)
                        if (r.acc > 25f) {
                            VGap(8.dp)
                            Txt("정확도가 낮아요. 건물 안이면 괜찮아요. 와이파이 목록으로 알아봐요.", Type.Soft, color = Ink.Warn)
                        }
                        VGap(16.dp)
                        PillButton(if (existing) "이 자리로 고치기" else "저장", Modifier.fillMaxWidth(), tone = Tone.PRIMARY) {
                            Store.addGate(app, Gate(cleanName, r.lat, r.lng, r.acc, wifi, System.currentTimeMillis(), kind))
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
            Txt("경로 한 번에 넣기", Type.Title)
            VGap(8.dp)
            Txt("한 줄에 한 곳씩: 종류 | 이름 | 위도, 경도 | 반경(m). 종류는 미리, 입구, 밥, 타워, 게이트. 넣으면 지금 경로를 통째로 바꿔요.", Type.Soft)
            VGap(12.dp)
            InputBox(paste, { paste = it }, "🚌 미리 | 공원 | 37.1, 127.1 | 500", singleLine = false)
            if (pasteMsg.isNotEmpty()) {
                VGap(8.dp)
                Txt(pasteMsg, Type.Meta, color = Ink.Warn)
            }
            VGap(12.dp)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PillButton("이 경로로 바꾸기", Modifier.weight(1f), tone = Tone.PRIMARY) {
                    val (list, err) = parseRoute(paste)
                    if (err != null) {
                        pasteMsg = err
                    } else {
                        Store.replaceRoute(app, list)
                        Sticker.rearm(app)
                        onBack()
                    }
                }
                PillButton("좌표 하나만", Modifier.weight(1f)) {
                    val ll = parseLatLng(paste)
                    if (ll == null) {
                        pasteMsg = "위도와 경도를 쉼표로 나눠 넣어 주세요."
                    } else {
                        Store.addGate(app, Gate(cleanName, ll.first, ll.second, 0f, emptyList(), System.currentTimeMillis(), kind))
                        Sticker.rearm(app)
                        onBack()
                    }
                }
            }
            VGap(8.dp)
            Txt("'좌표 하나만'은 위에서 고른 종류와 이름으로 한 곳만 넣어요. 지도 앱에서 길게 눌러 복사한 좌표를 쓰면 돼요.", Type.Meta)
        }

        if (Store.snap(app).gates.isNotEmpty()) {
            VGap(12.dp)
            MeasureCard(app)
        }
        VGap(24.dp)
    }
}

/** 둥근 입력 칸 */
@Composable
private fun InputBox(value: String, onChange: (String) -> Unit, hint: String, singleLine: Boolean) {
    val shape = remember { RoundedCornerShape(16.dp) }
    Box(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(Ink.Muted)
            .padding(horizontal = 16.dp, vertical = 14.dp),
    ) {
        if (value.isEmpty()) Txt(hint, Type.Body, color = Ink.TextFaint)
        BasicTextField(
            value = value,
            onValueChange = onChange,
            textStyle = if (singleLine) Type.Body else Type.Meta.copy(color = Ink.Text),
            cursorBrush = SolidColor(Ink.Primary),
            singleLine = singleLine,
            modifier = Modifier.fillMaxWidth().then(if (singleLine) Modifier else Modifier.heightIn(min = 120.dp)),
        )
    }
}

/** 지금 자리에서 가장 가까운 지점까지 거리 재기 (알릴 거리를 고를 때) */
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
            text = if (r == null || g == null) "위치를 못 잡았어요" else "${g.first.kind.emoji} '${g.first.name}'까지 약 ${g.second.toInt()}m"
            acc = r?.acc ?: 0f
            running = false
        }
    }
    CardBox {
        Txt("지금 거리 재기", Type.Title)
        VGap(8.dp)
        Txt("알림을 받고 싶은 자리에 서서 재 보면, 알릴 거리를 고르기 쉬워요.", Type.Soft)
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

private val LATLNG = Regex("""(-?\d{1,3}(?:\.\d+)?)\s*[, ]\s*(-?\d{1,3}(?:\.\d+)?)""")

private fun parseLatLng(s: String): Pair<Double, Double>? {
    val m = LATLNG.find(s.trim()) ?: return null
    val la = m.groupValues[1].toDoubleOrNull() ?: return null
    val ln = m.groupValues[2].toDoubleOrNull() ?: return null
    if (la !in -90.0..90.0 || ln !in -180.0..180.0) return null
    return la to ln
}

/** '종류 | 이름 | 위도, 경도 | 반경' 줄들을 지점 목록으로. 틀리면 (빈 목록, 까닭) */
private fun parseRoute(text: String): Pair<List<Gate>, String?> {
    val now = System.currentTimeMillis()
    val out = mutableListOf<Gate>()
    text.lines().map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("#") }.forEachIndexed { i, line ->
        val parts = line.split('|').map { it.trim() }
        val n = i + 1
        if (parts.size < 3) return emptyList<Gate>() to "${n}번째 줄: '|'로 종류, 이름, 좌표를 나눠 주세요."
        val kind = Kind.find(parts[0]) ?: return emptyList<Gate>() to "${n}번째 줄: 종류를 모르겠어요 (미리, 입구, 밥, 타워, 게이트)."
        val name = parts[1].ifEmpty { defaultName(kind) }
        val ll = parseLatLng(parts[2]) ?: return emptyList<Gate>() to "${n}번째 줄: 좌표를 모르겠어요."
        val r = parts.getOrNull(3)?.filter { it.isDigit() }?.toIntOrNull() ?: 0
        out += Gate(name, ll.first, ll.second, 0f, emptyList(), now, kind, r.coerceIn(0, 3000))
    }
    if (out.isEmpty()) return emptyList<Gate>() to "넣을 줄이 없어요."
    if (out.size > Store.GATE_MAX) return emptyList<Gate>() to "${Store.GATE_MAX}곳까지 넣을 수 있어요."
    return out to null
}
