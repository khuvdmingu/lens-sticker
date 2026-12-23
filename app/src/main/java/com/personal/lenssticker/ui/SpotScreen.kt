package com.personal.lenssticker.ui

import android.Manifest
import android.os.SystemClock
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.personal.lenssticker.Sticker
import com.personal.lenssticker.data.Ap
import com.personal.lenssticker.data.Gate
import com.personal.lenssticker.data.Kind
import com.personal.lenssticker.data.Plan
import com.personal.lenssticker.data.Snap
import com.personal.lenssticker.data.Store
import com.personal.lenssticker.place.GatePlace
import com.personal.lenssticker.place.WifiPrint
import com.personal.lenssticker.remind.Reminder
import kotlinx.coroutines.delay

/** 종류마다 처음 이름 (회사 이름은 코드에 넣지 않는다) */
internal fun defaultName(k: Kind) = when (k) {
    Kind.EARLY -> "공원"
    Kind.ENTRY -> "입구"
    Kind.FOOD -> "식당"
    Kind.TOWER -> "타워"
    Kind.GATE -> "게이트"
}

private fun kindHint(k: Kind) = when (k) {
    Kind.EARLY -> "바깥. 셔틀이나 역처럼 미리 챙길 곳이에요."
    Kind.ENTRY -> "바깥. 회사 입구 쪽이에요."
    Kind.FOOD -> "건물 안. 밥이나 커피처럼 들른 날만 알릴 곳이에요."
    Kind.TOWER -> "건물 안. 게이트가 있는 건물이에요."
    Kind.GATE -> "건물 안. 붙여야 하는 마지막 자리예요. 가장 세게 울려요."
}

private data class Pos(val lat: Double, val lng: Double, val acc: Float)

/** 장소 한 곳: 종류, 이름, 위치, 반경, 요일과 시간, 켜고 끄기. [id] 가 없으면 새로 더한다 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SpotScreen(id: String?, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val app = ctx.applicationContext
    val s = remember { Store.snap(app) }
    val orig = remember { s.gates.firstOrNull { it.id == id } }
    val others = remember { s.gates.filter { it.id != orig?.id } }

    var kind by remember { mutableStateOf(orig?.kind ?: if (s.gates.none { it.kind == Kind.GATE }) Kind.GATE else Kind.FOOD) }
    var name by remember { mutableStateOf(orig?.name ?: "") }
    var pos by remember { mutableStateOf(orig?.let { Pos(it.lat, it.lng, it.accM) }) }
    var wifi by remember { mutableStateOf(orig?.wifi ?: emptyList<Ap>()) }
    var radiusM by remember { mutableIntStateOf(orig?.radiusM ?: 0) }
    var on by remember { mutableStateOf(orig?.on ?: true) }
    var own by remember { mutableStateOf(orig != null && (orig.days.isNotEmpty() || orig.spans.isNotEmpty())) }
    var days by remember { mutableStateOf(orig?.days?.ifEmpty { null } ?: s.days) }
    var spans by remember { mutableStateOf(orig?.spans?.ifEmpty { null } ?: s.spans) }

    var coord by remember { mutableStateOf("") }
    var msg by remember { mutableStateOf("") }
    var leaveAsk by remember { mutableStateOf(false) }
    var delAsk by remember { mutableStateOf(false) }

    // 이름을 비워 두면 '식당', 이미 있으면 '식당 2'
    val cleanName = name.replace('\n', ' ').trim().ifEmpty {
        val base = defaultName(kind)
        generateSequence(1) { it + 1 }.map { n -> if (n == 1) base else "$base $n" }.first { n -> others.none { it.kind == kind && it.name == n } }
    }
    val dup = others.any { it.kind == kind && it.name == cleanName }
    val draft = pos?.let { p ->
        Gate(
            cleanName,
            p.lat,
            p.lng,
            p.acc,
            wifi,
            orig?.savedAt ?: 0L,
            kind,
            radiusM,
            on,
            if (own) days else emptySet(),
            if (own) spans else emptyList(),
        )
    }
    val changed = if (orig == null) pos != null || name.isNotBlank() else draft != orig
    fun leave() {
        if (changed && !leaveAsk) {
            leaveAsk = true
            // 화면이 길어서 어디를 보고 있든 보이게 토스트로 알린다
            Toast.makeText(ctx, "저장하지 않았어요. 한 번 더 누르면 버리고 나가요", Toast.LENGTH_SHORT).show()
        } else {
            onBack()
        }
    }
    if (leaveAsk) {
        LaunchedEffect(Unit) {
            delay(4_000L)
            leaveAsk = false
        }
    }
    BackHandler { leave() }

    // ---- 그 자리에서 기록하기 ----
    var hasFine by remember { mutableStateOf(GatePlace.hasFine(app)) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        hasFine = GatePlace.hasFine(app)
    }
    val rec = remember { Recorder(app) }
    val tally = remember { WifiTally() }
    var recording by remember { mutableStateOf(false) }
    var elapsed by remember { mutableIntStateOf(0) }
    // 건물 안은 와이파이를 넉넉히 모으려고 45초, 바깥은 30초. 모으기 시작할 때 정한다
    var total by remember { mutableIntStateOf(30) }
    DisposableEffect(Unit) { onDispose { rec.stop() } }
    if (recording) {
        LaunchedEffect(Unit) {
            tally.reset()
            rec.start()
            val scans = mutableListOf<List<Ap>>()
            val t0 = SystemClock.elapsedRealtime()
            // 12초마다 검색하고 5초 뒤 결과를 모은다 (안드로이드는 2분에 4번까지). 초를 건너뛰어도 빠지지 않게 다음 때를 들고 있는다
            var nextScan = 0
            var nextRead = 5
            while (true) {
                if (elapsed >= nextScan) {
                    WifiPrint.requestScan(app)
                    nextScan += 12
                }
                if (elapsed >= nextRead) {
                    val got = WifiPrint.results(app, 15_000L)
                    tally.take(got, s.wifiKey)
                    scans += WifiPrint.fromScan(WifiPrint.pick(got, s.wifiKey))
                    tally.kept = WifiPrint.merge(scans).size
                    nextRead += 12
                }
                delay(1_000L)
                elapsed = ((SystemClock.elapsedRealtime() - t0) / 1000).toInt()
                val good = rec.fixes.count { it.acc <= 6f }
                if (elapsed >= total || (total <= 30 && elapsed >= 18 && good >= 10)) break
            }
            rec.stop()
            val merged = WifiPrint.merge(scans)
            val fix = rec.average()
            // 건물 안이라 흐린 위치가 원래 자리와 어긋나지 않으면, 더 정확한 원래 자리를 지킨다
            val old = pos
            val keep = fix != null && old != null && fix.acc > 25f && old.acc < fix.acc &&
                GatePlace.distance(old.lat, old.lng, fix.lat, fix.lng) <= fix.acc
            if (fix != null && !keep) pos = Pos(fix.lat, fix.lng, fix.acc)
            if (merged.isNotEmpty()) wifi = merged
            msg = when {
                fix == null && merged.isEmpty() -> "위치를 못 잡았어요. 폰 위치가 켜져 있는지 보고 다시 해 주세요."
                fix == null && pos != null -> "위치는 못 잡아서 그대로 두고, 와이파이 ${merged.size}개만 새로 담았어요."
                fix == null -> "와이파이만 담았어요. 위치는 좌표로 넣거나 다시 기록해 주세요."
                keep && merged.isEmpty() -> "위치가 약 ${fix.acc.toInt()}m로 흐려서 원래 자리를 그대로 뒀어요. 와이파이도 안 보여요."
                keep -> "위치는 약 ${fix.acc.toInt()}m로 흐려서 원래 자리를 두고, 와이파이 ${merged.size}개를 담았어요."
                fix.acc > 25f && merged.isEmpty() -> "정확도가 약 ${fix.acc.toInt()}m로 낮고 와이파이도 안 보여요. 조금 옮겨서 다시 해 보세요."
                fix.acc > 25f -> "정확도가 약 ${fix.acc.toInt()}m로 낮지만, 건물 안이면 와이파이 ${merged.size}개로 알아봐요."
                else -> "정확도 약 ${fix.acc.toInt()}m, 와이파이 ${merged.size}개를 담았어요."
            }
            recording = false
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(Ink.Bg)
            .systemBarsPadding()
            .verticalScroll(rememberScrollState())
            .page()
            .padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        TopBar(if (orig == null) "장소 더하기" else "장소 고치기") { leave() }
        VGap(8.dp)

        CardBox {
            Txt("어떤 곳인가요", Type.Title)
            VGap(12.dp)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Kind.entries.forEach { k -> Chip("${k.emoji} ${k.label}", kind == k) { if (!recording) kind = k } }
            }
            VGap(8.dp)
            Txt(kindHint(kind), Type.Meta)
            VGap(12.dp)
            Txt("이름", Type.Label)
            VGap(8.dp)
            InputBox(name, { name = it }, cleanName, singleLine = true)
            if (dup) {
                VGap(8.dp)
                Txt("같은 이름의 ${kind.label} 장소가 이미 있어요. 이름을 바꿔 주세요.", Type.Meta, color = Ink.Warn)
            }
        }

        VGap(12.dp)
        CardBox {
            Txt("위치", Type.Title)
            VGap(8.dp)
            val p = pos
            Row(verticalAlignment = Alignment.CenterVertically) {
                Dot(if (p != null) Ink.Good else Ink.Warn, size = 8.dp)
                HGap(8.dp)
                Txt(
                    when {
                        p == null -> "아직 정하지 않았어요"
                        p.acc > 0f -> "그 자리에서 기록함, 정확도 약 ${p.acc.toInt()}m"
                        else -> "좌표로 넣음"
                    },
                    Type.Label,
                    modifier = Modifier.weight(1f),
                )
                if (draft != null) LinkButton("지도") { openInMaps(ctx, draft) }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Txt("📶 저장한 와이파이 ${wifi.size}개", Type.Meta, modifier = Modifier.weight(1f))
                if (wifi.isNotEmpty() && !recording) LinkButton("와이파이 비우기", color = Ink.TextSoft) { wifi = emptyList() }
            }
            VGap(8.dp)
            if (recording) {
                Txt("📍 이 자리의 정보를 모으는 중이에요", Type.Label)
                VGap(8.dp)
                CollectPanel(rec, tally, elapsed, total, s.wifiKey)
            } else {
                Txt("그 자리에 서서 누르면 ${if (kind.indoor) 45 else 30}초 동안 GPS 위치와 주변 와이파이를 모아 평균 내요. 모으는 동안 무엇을 받는지 보여 줘요.", Type.Soft)
                VGap(12.dp)
                PillButton(if (hasFine) "📍 지금 이 자리로 기록하기" else "📍 정확한 위치 허용하기", Modifier.fillMaxWidth()) {
                    if (hasFine) {
                        msg = ""
                        elapsed = 0
                        total = if (kind.indoor) 45 else 30
                        recording = true
                    } else {
                        ask.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
                    }
                }
                VGap(16.dp)
                Txt("또는 좌표 넣기", Type.Label)
                VGap(8.dp)
                InputBox(
                    coord,
                    {
                        coord = it
                        val ll = parseLatLng(it)
                        if (ll != null) pos = Pos(ll.first, ll.second, 0f)
                        msg = when {
                            it.isBlank() -> ""
                            ll == null -> "위도와 경도를 쉼표로 나눠 넣어 주세요."
                            wifi.isNotEmpty() -> "이 좌표로 바꿨어요. 와이파이 기록은 그대로 둬요."
                            else -> "이 좌표로 정했어요."
                        }
                    },
                    "37.123456, 127.123456",
                    singleLine = true,
                )
            }
            if (msg.isNotEmpty()) {
                VGap(8.dp)
                Txt(msg, Type.Meta, color = Ink.Text)
            }
        }

        VGap(12.dp)
        CardBox {
            val base = if (kind == Kind.GATE) s.alertM else kind.defaultR
            val cur = if (radiusM > 0) radiusM else base
            Txt("알리는 반경", Type.Title)
            VGap(12.dp)
            Row(verticalAlignment = Alignment.CenterVertically) {
                PillButton("－", height = 44.dp) { radiusM = stepRadius(cur, -1) }
                Txt("${cur}m", Type.Display, modifier = Modifier.padding(horizontal = 16.dp))
                PillButton("＋", height = 44.dp) { radiusM = stepRadius(cur, 1) }
            }
            VGap(12.dp)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Chip("기본 ${base}m", radiusM == 0) { radiusM = 0 }
                listOf(30, 50, 80, 150, 300, 500).forEach { r -> Chip("${r}m", radiusM == r) { radiusM = r } }
            }
            VGap(8.dp)
            Txt(
                when {
                    kind == Kind.GATE && radiusM == 0 -> "기본은 설정의 '게이트 알릴 거리'를 따라요."
                    kind.indoor && wifi.isEmpty() -> "건물 안은 위치가 흐려요. 그 자리에서 와이파이까지 기록하면 더 정확해요."
                    kind.indoor -> "와이파이로도 알아보니까 반경은 좁아도 괜찮아요."
                    cur < 100 -> "셔틀처럼 빨리 지나가는 곳은 100m보다 넓게 잡아야 안 놓쳐요."
                    else -> "이 안에 들어오면 알려요."
                },
                Type.Meta,
            )
        }

        VGap(12.dp)
        CardBox {
            Txt("언제 알릴까요", Type.Title)
            VGap(12.dp)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Chip("전체 설정대로", !own) { own = false }
                Chip("이 장소만 따로", own) { own = true }
            }
            VGap(12.dp)
            if (own) {
                Txt("요일", Type.Label)
                VGap(8.dp)
                DayChips(days) { days = it }
                VGap(16.dp)
                Txt("시간대", Type.Label)
                VGap(4.dp)
                SpanEditor(spans) { spans = it }
            } else {
                Txt("${Plan.text(s.days, s.spans)}. ⚙️ 설정에서 한꺼번에 바꿔요.", Type.Meta)
            }
        }

        VGap(12.dp)
        CardBox {
            Txt("알림", Type.Title)
            VGap(12.dp)
            // 마지막 게이트까지 끄면 붙이라는 알림이 안 오니 하나는 남긴다
            val lastGate = orig != null && orig.on && orig.kind == Kind.GATE && others.none { it.kind == Kind.GATE && it.on }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Chip("켜짐", on) { on = true }
                HGap(8.dp)
                if (!lastGate) Chip("꺼짐", !on) { on = false }
                Spacer(Modifier.weight(1f))
                LinkButton("📳 미리 보기") { Reminder.test(ctx, kind, cleanName) }
            }
            VGap(8.dp)
            Txt(
                when {
                    lastGate -> "게이트가 하나뿐이라 끌 수 없어요."
                    on -> "들르면 진동과 알림으로 알려요."
                    else -> "저장은 해 두고 보지 않아요. 나중에 다시 켜면 돼요."
                },
                Type.Meta,
            )
        }

        VGap(16.dp)
        val why = when {
            recording -> "기록이 끝나면 저장할 수 있어요."
            pos == null -> "위치를 정하면 저장할 수 있어요."
            dup -> "이름이 겹쳐서 저장할 수 없어요."
            else -> ""
        }
        if (why.isNotEmpty()) {
            Txt(why, Type.Meta, color = Ink.Warn, modifier = Modifier.padding(horizontal = 4.dp))
            VGap(8.dp)
        }
        PillButton("저장", Modifier.fillMaxWidth(), tone = Tone.PRIMARY, enabled = draft != null && !dup && !recording) {
            val g = draft ?: return@PillButton
            if (Store.saveGate(app, orig?.id, g.copy(savedAt = System.currentTimeMillis()))) {
                Sticker.rearm(app)
                onBack()
            } else {
                Toast.makeText(ctx, "장소는 ${Store.GATE_MAX}곳까지예요. 안 쓰는 곳을 먼저 지워 주세요", Toast.LENGTH_LONG).show()
            }
        }
        if (orig != null) {
            VGap(8.dp)
            PillButton(
                if (delAsk) "한 번 더 누르면 지워요" else "이 장소 지우기",
                Modifier.fillMaxWidth(),
                tone = Tone.GHOST,
            ) {
                if (delAsk) {
                    Store.removeGate(app, orig.id)
                    Sticker.rearm(app)
                    onBack()
                } else {
                    delAsk = true
                }
            }
            if (delAsk && wifi.isNotEmpty()) {
                Txt("현장에서 모은 와이파이 ${wifi.size}개도 같이 지워져요.", Type.Meta, color = Ink.Warn, modifier = Modifier.padding(horizontal = 4.dp))
            }
        }
        VGap(24.dp)
    }
}

/** 100m 아래는 10m, 500m 아래는 50m, 그 위는 100m 씩 */
private fun stepRadius(cur: Int, dir: Int): Int {
    val step = when {
        cur < 100 || (cur == 100 && dir < 0) -> 10
        cur < 500 || (cur == 500 && dir < 0) -> 50
        else -> 100
    }
    val next = if (dir > 0) (cur / step + 1) * step else (cur - 1) / step * step
    return next.coerceIn(10, 3000)
}

/** 장소 한 줄 설명: 반경, 와이파이, 따로 정한 시간 */
internal fun spotMeta(s: Snap, g: Gate): String {
    val wifi = if (g.wifi.isNotEmpty()) ", 와이파이 ${g.wifi.size}개" else ""
    val own = Plan.ownText(s, g)?.let { "\n🕘 $it" } ?: ""
    return "${g.kind.label}, 반경 ${g.radius(s.alertM)}m$wifi$own"
}

private val LATLNG = Regex("""(-?\d{1,3}(?:\.\d+)?)\s*[, ]\s*(-?\d{1,3}(?:\.\d+)?)""")

internal fun parseLatLng(s: String): Pair<Double, Double>? {
    val m = LATLNG.find(s.trim()) ?: return null
    val la = m.groupValues[1].toDoubleOrNull() ?: return null
    val ln = m.groupValues[2].toDoubleOrNull() ?: return null
    if (la !in -90.0..90.0 || ln !in -180.0..180.0) return null
    return la to ln
}
