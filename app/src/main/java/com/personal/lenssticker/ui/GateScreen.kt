package com.personal.lenssticker.ui

import android.Manifest
import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.personal.lenssticker.Sticker
import com.personal.lenssticker.data.DefaultRoute
import com.personal.lenssticker.data.Gate
import com.personal.lenssticker.data.Kind
import com.personal.lenssticker.data.Store
import com.personal.lenssticker.place.GatePlace
import com.personal.lenssticker.place.WifiPrint
import kotlinx.coroutines.delay

/** 경로 전체를 다루는 곳: 통째로 넣기, 기본 경로로 되돌리기, 회사 와이파이, 여기서 재 보기. 한 곳씩은 [SpotScreen] */
@Composable
fun GateScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    val app = ctx.applicationContext
    BackHandler { onBack() }
    var hasFine by remember { mutableStateOf(GatePlace.hasFine(app)) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        hasFine = GatePlace.hasFine(app)
    }
    var paste by remember { mutableStateOf("") }
    var pasteMsg by remember { mutableStateOf("") }
    var resetAsk by remember { mutableStateOf(false) }
    var replaceAsk by remember { mutableStateOf(false) }

    Column(
        Modifier
            .fillMaxSize()
            .background(Ink.Bg)
            .systemBarsPadding()
            .verticalScroll(rememberScrollState())
            .page()
            .padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        TopBar("경로 전체와 와이파이", onBack)
        VGap(8.dp)
        if (Store.snap(app).gates.isNotEmpty()) {
            if (hasFine) {
                CheckHereCard(app)
            } else {
                CardBox {
                    Txt("정확한 위치가 필요해요", Type.Title)
                    VGap(8.dp)
                    Txt("여기서 재 보고, 평일에 가까이 왔는지 볼 때만 써요. 위치는 폰 밖으로 나가지 않아요.", Type.Soft)
                    VGap(16.dp)
                    PillButton("허용", Modifier.fillMaxWidth(), tone = Tone.PRIMARY) {
                        ask.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
                    }
                }
            }
            VGap(12.dp)
        }
        WifiKeyCard(app)

        VGap(12.dp)
        CardBox {
            Txt("경로 한 번에 넣기", Type.Title)
            VGap(8.dp)
            Txt("한 줄에 한 곳씩: 종류 | 이름 | 위도, 경도 | 반경(m). 종류는 미리, 입구, 밥, 타워, 게이트. '📶 와이파이 | 이름에 들어가는 말' 줄로 회사 와이파이도 정해요. 넣으면 지금 경로를 통째로 바꿔요.", Type.Soft)
            VGap(12.dp)
            InputBox(paste, { paste = it; replaceAsk = false }, "🚌 미리 | 공원 | 37.1, 127.1 | 500", singleLine = false)
            if (pasteMsg.isNotEmpty()) {
                VGap(8.dp)
                Txt(pasteMsg, Type.Meta, color = Ink.Warn)
            }
            VGap(12.dp)
            PillButton(if (replaceAsk) "한 번 더 누르면 바꿔요" else "이 경로로 바꾸기", Modifier.fillMaxWidth(), tone = Tone.PRIMARY) {
                val r = parseRoute(paste)
                val precious = Store.snap(app).gates.count { it.precious }
                if (r.err != null) {
                    pasteMsg = r.err
                } else if (precious > 0 && !replaceAsk) {
                    // 현장 와이파이 기록이나 따로 정한 시간이 통째로 사라지므로 한 번 더 묻는다
                    replaceAsk = true
                    pasteMsg = "장소 ${precious}곳에 저장한 와이파이나 시간 설정도 같이 지워져요. 맞으면 한 번 더 눌러 주세요."
                } else {
                    Store.replaceRoute(app, r.gates)
                    Store.setRouteEdited(app, true)
                    r.wifiKey?.let { Store.setWifiKey(app, it) }
                    Sticker.rearm(app)
                    onBack()
                }
            }
        }

        // 회사 밖에 나눠 주려고 기본 경로를 비운 판이면 되돌리기가 경로를 전부 지우므로 숨긴다
        if (DefaultRoute.gates(0L).isNotEmpty()) {
            VGap(12.dp)
            CardBox {
                Txt("🏢 회사 기본 경로", Type.Title)
                VGap(8.dp)
                Txt("처음 열 때 들어간 회사 경로 ${DefaultRoute.gates(0L).size}곳과 회사 와이파이로 되돌려요. 더한 장소, 현장 기록, 장소마다 정한 시간은 지워져요.", Type.Soft)
                VGap(12.dp)
                PillButton(if (resetAsk) "한 번 더 누르면 되돌려요" else "회사 기본 경로로 되돌리기", Modifier.fillMaxWidth()) {
                    if (!resetAsk) {
                        resetAsk = true
                    } else {
                        DefaultRoute.reset(app)
                        Sticker.rearm(app)
                        onBack()
                    }
                }
            }
        }
        VGap(24.dp)
    }
}

/** 둥근 입력 칸 */
@Composable
internal fun InputBox(value: String, onChange: (String) -> Unit, hint: String, singleLine: Boolean) {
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

/** 회사 와이파이 이름에 들어가는 말. 폰 안에만 저장한다 */
@Composable
private fun WifiKeyCard(app: Context) {
    var key by remember { mutableStateOf(Store.snap(app).wifiKey) }
    var msg by remember { mutableStateOf("") }
    CardBox {
        Txt("📶 회사 와이파이", Type.Title)
        VGap(8.dp)
        Txt("이름에 이 말이 들어간 와이파이만 회사 것으로 봐요. 사람들 핫스팟이 섞이지 않고, 세게 보이면 건물 안인 걸 알아요. 폰 안에만 저장해요.", Type.Soft)
        VGap(12.dp)
        InputBox(key, { key = it }, "이름에 들어가는 말", singleLine = true)
        if (msg.isNotEmpty()) {
            VGap(8.dp)
            Txt(msg, Type.Meta)
        }
        VGap(12.dp)
        PillButton("저장", Modifier.fillMaxWidth()) {
            Store.setWifiKey(app, key)
            val n = WifiPrint.company(WifiPrint.results(app, 5 * 60_000L), key).size
            msg = if (key.isBlank()) "지웠어요." else "저장했어요. 최근 검색에서 회사 와이파이 ${n}개가 보였어요."
        }
    }
}

/**
 * 지금 여기서 재기: 15초 동안 GPS 와 와이파이를 보고, 지점마다 GPS 거리와 와이파이 닮음을 보여 준다.
 * 현장에서 '여기서 무엇으로 알아보나'를 확인하는 용도.
 */
@Composable
private fun CheckHereCard(app: Context) {
    val rec = remember { Recorder(app) }
    val tally = remember { WifiTally() }
    var running by remember { mutableStateOf(false) }
    var elapsed by remember { mutableIntStateOf(0) }
    var lines by remember { mutableStateOf<List<String>>(emptyList()) }
    var verdict by remember { mutableStateOf("") }
    val key = remember { Store.snap(app).wifiKey }
    DisposableEffect(Unit) { onDispose { rec.stop() } }
    if (running) {
        LaunchedEffect(Unit) {
            elapsed = 0
            tally.reset()
            val s0 = Store.snap(app)
            rec.start()
            // 1초마다 남은 시간을 줄이며 6초, 9초, 15초에 와이파이를 읽는다
            suspend fun wait(sec: Int) = repeat(sec) {
                delay(1_000L)
                elapsed++
            }
            WifiPrint.requestScan(app)
            wait(6)
            val first = WifiPrint.results(app, 10_000L)
            tally.take(first, s0.wifiKey)
            wait(3)
            WifiPrint.requestScan(app)
            wait(6)
            rec.stop()
            val second = WifiPrint.results(app, 10_000L)
            tally.take(second, s0.wifiKey)
            val raw = (first + second)
            val comp = WifiPrint.company(raw, s0.wifiKey)
            val levels = WifiPrint.levels(WifiPrint.pick(raw, s0.wifiKey))
            val fix = rec.average()
            val out = mutableListOf<String>()
            out += if (fix == null) "📡 GPS를 못 잡았어요" else "📡 GPS 정확도 ${fix.acc.toInt()}m"
            if (s0.wifiKey.isNotBlank()) {
                out += if (comp.isEmpty()) "📶 회사 와이파이가 안 보여요" else "📶 회사 와이파이 ${comp.size}개 (가장 센 것 ${comp.maxOf { it.level }}dBm)"
            }
            var best: Pair<Gate, Int>? = null
            var gpsIn: Gate? = null
            s0.gates.sortedBy { it.kind.ordinal }.forEach { g ->
                val d = fix?.let { GatePlace.distance(it.lat, it.lng, g.lat, g.lng).toInt() }
                val m = if (g.wifi.isNotEmpty()) WifiPrint.match(g.wifi, levels) else null
                val gps = d?.let { "GPS ${it}m" } ?: "GPS 없음"
                val wf = m?.let { "와이파이 ${it.pct}%${if (it.ok) " 맞음" else ""}" } ?: "와이파이 저장 안 함"
                out += "${g.kind.emoji} ${g.name}: $gps, $wf"
                if (m != null && m.ok && (best == null || m.pct > best!!.second)) best = g to m.pct
                if (d != null && d <= g.radius(s0.alertM) && (gpsIn == null || g.kind.ordinal > gpsIn!!.kind.ordinal)) gpsIn = g
            }
            lines = out
            verdict = when {
                best != null -> "지금이라면: ${best!!.first.kind.emoji} ${best!!.first.name} (와이파이로)"
                gpsIn != null -> "지금이라면: ${gpsIn!!.kind.emoji} ${gpsIn!!.name} (GPS로)"
                comp.size >= 2 -> "지금이라면: 회사 건물 안 (회사 와이파이로)"
                else -> "지금이라면: 어느 지점도 아니에요"
            }
            running = false
        }
    }
    CardBox {
        Txt("🎯 지금 여기서 재기", Type.Title)
        VGap(8.dp)
        Txt("15초 동안 GPS와 와이파이를 보고, 지점마다 얼마나 맞는지 보여 줘요. 현장에서 알림이 제자리에서 울릴지 확인할 때 써요.", Type.Soft)
        if (running) {
            VGap(12.dp)
            CollectPanel(rec, tally, elapsed, 15, key, saving = false)
        }
        if (lines.isNotEmpty()) {
            VGap(12.dp)
            lines.forEach { Txt(it, Type.Meta, color = Ink.TextSoft) }
            VGap(8.dp)
            Txt(verdict, Type.Label)
        }
        VGap(12.dp)
        PillButton(if (running) "15초 재는 중" else "재기", Modifier.fillMaxWidth(), enabled = !running) {
            lines = emptyList()
            running = true
        }
    }
}

private class RouteText(val gates: List<Gate>, val wifiKey: String?, val err: String?)

/** '종류 | 이름 | 위도, 경도 | 반경' 줄들을 지점 목록으로. '📶 와이파이 | 말' 줄은 회사 와이파이 이름 */
private fun parseRoute(text: String): RouteText {
    val now = System.currentTimeMillis()
    val out = mutableListOf<Gate>()
    var key: String? = null
    fun fail(msg: String) = RouteText(emptyList(), null, msg)
    text.lines().map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("#") }.forEachIndexed { i, line ->
        val parts = line.split('|').map { it.trim() }
        val n = i + 1
        if (parts[0].contains("와이파이") || parts[0].contains("📶")) {
            key = parts.getOrNull(1)?.takeIf { it.isNotEmpty() } ?: return fail("${n}번째 줄: 와이파이 이름에 들어가는 말을 넣어 주세요.")
            return@forEachIndexed
        }
        if (parts.size < 3) return fail("${n}번째 줄: '|'로 종류, 이름, 좌표를 나눠 주세요.")
        val kind = Kind.find(parts[0]) ?: return fail("${n}번째 줄: 종류를 모르겠어요 (미리, 입구, 밥, 타워, 게이트).")
        // 같은 종류에 같은 이름이 또 있으면 '타워 2'처럼 붙인다 (장소는 종류와 이름으로 찾아서, 겹치면 하나만 고쳐지고 하나만 알림)
        val base = parts[1].replace('\n', ' ').ifEmpty { defaultName(kind) }
        val name = generateSequence(1) { it + 1 }.map { k -> if (k == 1) base else "$base $k" }
            .first { cand -> out.none { it.kind == kind && it.name == cand } }
        val ll = parseLatLng(parts[2]) ?: return fail("${n}번째 줄: 좌표를 모르겠어요.")
        val r = parts.getOrNull(3)?.filter { it.isDigit() }?.toIntOrNull() ?: 0
        out += Gate(name, ll.first, ll.second, 0f, emptyList(), now, kind, r.coerceIn(0, 3000))
    }
    if (out.isEmpty()) return fail("넣을 지점 줄이 없어요.")
    if (out.size > Store.GATE_MAX) return fail("${Store.GATE_MAX}곳까지 넣을 수 있어요.")
    return RouteText(out, key, null)
}
