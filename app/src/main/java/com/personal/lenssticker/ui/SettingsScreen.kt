package com.personal.lenssticker.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.personal.lenssticker.Sticker
import com.personal.lenssticker.data.DarkPhoto
import com.personal.lenssticker.data.Kind
import com.personal.lenssticker.data.Plan
import com.personal.lenssticker.data.Rules
import com.personal.lenssticker.data.Snap
import com.personal.lenssticker.data.Span
import com.personal.lenssticker.data.Store
import com.personal.lenssticker.data.Sun
import com.personal.lenssticker.detect.PhotoScanner
import com.personal.lenssticker.remind.Reminder
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** 설정 묶음. 맨 위 칩을 누르면 그 묶음으로 내려간다 */
private enum class Group(val emoji: String, val chip: String, val title: String) {
    WHEN("⏰", "시간", "언제 알릴까요"),
    WHERE("📍", "장소", "어디서 알릴까요"),
    HOW("📳", "진동", "어떻게 알릴까요"),
    PHOTO("📸", "사진", "사진으로 뗀 걸 알기"),
    READY("🔐", "권한", "권한과 배터리"),
}

/**
 * 설정: 쉬는 날, 그리고 다섯 묶음 (언제, 어디서, 어떻게, 사진, 권한).
 * 길어서 맨 위에 묶음 칩을 두고 누르면 그 자리로 내려간다
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(onBack: () -> Unit) {
    BackHandler { onBack() }
    val ctx = LocalContext.current
    val app = ctx.applicationContext
    val s by remember { Store.flow(app) }.collectAsState()
    var tick by remember { mutableIntStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { tick++ }
    val scroll = rememberScrollState()
    val scope = rememberCoroutineScope()
    val tops = remember { mutableStateMapOf<Group, Int>() }
    @Composable
    fun Head(g: Group) {
        VGap(20.dp)
        Row(
            Modifier
                .fillMaxWidth()
                .onGloballyPositioned { tops[g] = it.positionInParent().y.toInt() }
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Txt(g.emoji, Type.Title)
            HGap(8.dp)
            Txt(g.title, Type.Title)
        }
        VGap(8.dp)
    }
    Column(
        Modifier
            .fillMaxSize()
            .background(Ink.Bg)
            .systemBarsPadding()
            .verticalScroll(scroll)
            .page()
            .padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        TopBar("설정", onBack)
        VGap(8.dp)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Group.entries.forEach { g ->
                Chip("${g.emoji} ${g.chip}", false) {
                    tops[g]?.let { y -> scope.launch { scroll.animateScrollTo(y) } }
                }
            }
        }
        VGap(12.dp)
        RestCard(s)
        Head(Group.WHEN)
        TimeCard(s)
        Head(Group.WHERE)
        SpotsCard(s)
        Head(Group.HOW)
        FeelCard(s)
        Head(Group.PHOTO)
        DarkCard(s)
        VGap(12.dp)
        PhotoCard(tick)
        Head(Group.READY)
        ReadyListCard(tick)
        VGap(24.dp)
    }
}

/** 🌑 까만 사진: 스티커를 붙인 채 찍힌 것인지, 밤에 찍은 것인지 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DarkCard(s: Snap) {
    val ctx = LocalContext.current
    CardBox {
        Txt("🌑 까만 사진", Type.Title)
        VGap(4.dp)
        Txt("스티커를 붙인 채 찍으면 사진이 까매요. 그런데 밤에 찍어도 까말 수 있어요. 까만 사진을 어떻게 볼지 골라요.", Type.Soft)
        VGap(12.dp)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            DarkPhoto.entries.forEach { d -> Chip("${d.emoji} ${d.label}", s.dark == d) { Store.setDark(ctx, d) } }
        }
        VGap(8.dp)
        Txt(s.dark.hint, Type.Meta, color = Ink.Text)
        if (s.dark == DarkPhoto.NIGHT) {
            val (lat, lng) = Sun.place(s)
            val zone = ZoneId.systemDefault()
            val day = remember(lat, lng) { Sun.day(LocalDate.now(zone), lat, lng) }
            if (day != null) {
                fun hm(ms: Long) = Instant.ofEpochMilli(ms).atZone(zone).let { Plan.clock(it.hour * 60 + it.minute) }
                VGap(8.dp)
                Txt("☀️ 오늘 해 뜨는 때 ${hm(day.rise)}, 해 지는 때 ${hm(day.set)}", Type.Meta)
                Txt(if (s.gates.isEmpty()) "서울 기준으로 계산해요. 장소를 넣으면 그 자리로 계산해요." else "첫 장소 자리로 인터넷 없이 계산해요.", Type.Meta, color = Ink.TextFaint)
            }
        }
        VGap(8.dp)
        Txt("아주 까맣고 무늬가 없는 사진만 까만 사진이에요. 불빛이 보이는 밤 풍경은 보통 사진처럼 뗀 걸로 봐요.", Type.Meta, color = Ink.TextFaint)
    }
}

/** 😴 오늘은 쉬어요: 재택, 휴가인 날 하루만 알림과 위치를 끈다 */
@Composable
private fun RestCard(s: Snap) {
    val ctx = LocalContext.current
    val rest = Rules.restToday(s)
    CardBox {
        Txt("😴 오늘은 쉬어요", Type.Title)
        VGap(4.dp)
        Txt(
            if (rest) "오늘은 알리지 않고 위치도 보지 않아요. 내일부터 다시 알려요." else "재택이나 휴가인 날 눌러요. 오늘 하루만 알림과 위치를 꺼요. 뗀 건 그대로 기억해요.",
            Type.Soft,
        )
        VGap(12.dp)
        PillButton(
            if (rest) "오늘 쉬기 취소" else "오늘은 쉬어요",
            Modifier.fillMaxWidth(),
            tone = if (rest) Tone.SECONDARY else Tone.PRIMARY,
        ) { Sticker.rest(ctx, !rest) }
    }
}

private val PRESETS = listOf(
    "아침 5시에서 12시" to listOf(Span(300, 720)),
    "아침 6시에서 10시" to listOf(Span(360, 600)),
    "하루 종일" to listOf(Span(0, 1440)),
)

/** 전체 알림 요일과 시간대. 따로 정하지 않은 장소가 모두 따른다 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TimeCard(s: Snap) {
    val ctx = LocalContext.current
    fun put(spans: List<Span>) {
        Store.setSpans(ctx, spans)
        Sticker.rearm(ctx)
    }
    CardBox {
        Txt("📅 알림 요일", Type.Label)
        VGap(8.dp)
        DayChips(s.days) {
            Store.setDays(ctx, it)
            Sticker.rearm(ctx)
        }
        VGap(8.dp)
        Txt("주말에는 알리지 않고 위치도 보지 않아요. 주말에 뗀 것은 다음 알림 요일에 알려요.", Type.Meta)
        VGap(16.dp)
        Txt("🕘 알림 시간대", Type.Label)
        VGap(4.dp)
        SpanEditor(s.spans) { put(it) }
        VGap(8.dp)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            PRESETS.forEach { (label, spans) -> Chip(label, s.spans == spans) { put(spans) } }
        }
        VGap(8.dp)
        Txt("시간을 누르면 분까지 고를 수 있어요. 시간대가 떨어져 있으면(아침과 점심) 시간대마다 처음부터 다시 알려요.", Type.Meta)
        VGap(16.dp)
        Txt("📏 게이트까지 남았을 때 알릴 거리", Type.Label)
        VGap(8.dp)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(30, 60, 90, 120).forEach { m ->
                Chip("${m}m", s.alertM == m) {
                    Store.setAlert(ctx, m)
                    Sticker.rearm(ctx)
                }
            }
        }
        VGap(8.dp)
        Txt(
            if (s.gates.any { it.kind == Kind.GATE && it.radiusM > 0 }) {
                "반경을 따로 정한 게이트는 그 반경을 써요. 홈에서 그 장소를 눌러 바꿔요."
            } else {
                "걸어서 60m는 1분쯤 전이에요. 건물 안이라 위치가 흐리면 타워 알림 2분 뒤에 게이트 알림을 보내요."
            },
            Type.Meta,
        )
    }
}

/** 장소마다 켜고 끄기. 켜진 게이트가 하나뿐이면 끌 수 없다 */
@Composable
private fun SpotsCard(s: Snap) {
    val ctx = LocalContext.current
    CardBox {
        Txt("🗺 장소별 알림", Type.Label)
        VGap(4.dp)
        Txt("끈 장소는 알리지도 살펴보지도 않아요. 요일, 시간대, 반경은 홈에서 장소를 눌러 하나씩 정해요.", Type.Meta)
        VGap(8.dp)
        if (s.gates.isEmpty()) Txt("아직 장소가 없어요.", Type.Soft)
        val gatesOn = s.gates.count { it.kind == Kind.GATE && it.on }
        s.gates.sortedBy { it.kind.ordinal }.forEach { g ->
            Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Txt(g.kind.emoji, Type.Title)
                HGap(12.dp)
                Column(Modifier.weight(1f)) {
                    Txt(g.name, Type.Label)
                    Txt(Plan.ownText(s, g)?.let { "🕘 $it" } ?: "전체 설정대로", Type.Meta)
                }
                HGap(8.dp)
                if (g.kind == Kind.GATE && g.on && gatesOn == 1) {
                    Txt("늘 켜짐", Type.Meta, color = Ink.TextFaint)
                } else {
                    Chip("켜짐", g.on) {
                        Store.setGateOn(ctx, g.id, true)
                        Sticker.rearm(ctx)
                    }
                    HGap(8.dp)
                    Chip("꺼짐", !g.on) {
                        Store.setGateOn(ctx, g.id, false)
                        Sticker.rearm(ctx)
                    }
                }
            }
        }
    }
}

/** 다시 울림, 진동 세기, 켜짐 표시 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FeelCard(s: Snap) {
    val ctx = LocalContext.current
    CardBox {
        Txt("🔁 게이트 알림 다시 울림", Type.Label)
        VGap(8.dp)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(0 to "안 울림", 3 to "3분 뒤", 5 to "5분 뒤").forEach { (m, label) ->
                Chip(label, s.repeatMin == m) { Store.setRepeat(ctx, m) }
            }
        }
        VGap(8.dp)
        Txt("게이트 알림 뒤에도 붙였어요를 안 누르면 한 번 더 울려요.", Type.Meta)
        VGap(16.dp)
        Txt("📳 진동 세기", Type.Label)
        VGap(8.dp)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Chip("보통", !s.strongVibe) { Store.setStrong(ctx, false) }
            HGap(8.dp)
            Chip("세게", s.strongVibe) { Store.setStrong(ctx, true) }
            HGap(8.dp)
            LinkButton("📳 울려 보기") { Reminder.vibrate(ctx, Reminder.strong(s, Reminder.pattern(Kind.GATE))) }
        }
        VGap(8.dp)
        Txt("세게는 같은 진동을 두 번 이어서 울려요. 소리는 늘 없어요.", Type.Meta)
        VGap(16.dp)
        Txt("🔔 켜짐 표시 알림", Type.Label)
        VGap(8.dp)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Chip("보여요", s.liveNote) {
                Store.setLiveNote(ctx, true)
                StateWidget.refresh(ctx)
            }
            HGap(8.dp)
            Chip("숨겨요", !s.liveNote) {
                Store.setLiveNote(ctx, false)
                StateWidget.refresh(ctx)
            }
        }
        VGap(8.dp)
        Txt("뗀 동안 알림 줄에 🔔 켜짐을 조용히 띄워 둬요. 소리와 진동은 없고, ✅ 붙였어요로 바로 꺼요.", Type.Meta)
    }
}

/** 📸 사진 감지 점검: 최근 사진을 어떻게 판정하는지 보여 준다 */
@Composable
private fun PhotoCard(tick: Int) {
    val ctx = LocalContext.current
    val app = ctx.applicationContext
    val scope = rememberCoroutineScope()
    var lines by remember { mutableStateOf<List<String>>(emptyList()) }
    var busy by remember { mutableStateOf(false) }
    val access = remember(tick) { PhotoScanner.access(ctx) }
    CardBox {
        Txt("📸 사진 감지 점검", Type.Title)
        VGap(4.dp)
        Txt("찍었는데 안 켜질 때 눌러요. 최근 사진마다 왜 셌는지, 왜 넘겼는지 보여 줘요.", Type.Soft)
        VGap(8.dp)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Dot(if (access == PhotoScanner.Access.FULL) Ink.Good else Ink.Warn, size = 8.dp)
            HGap(8.dp)
            Txt("사진, 동영상 접근: ${access.text}", Type.Label, modifier = Modifier.weight(1f))
            if (access != PhotoScanner.Access.FULL) LinkButton("바꾸기") { Ready.openAppSettings(ctx) }
        }
        VGap(12.dp)
        Row {
            PillButton(if (busy) "보는 중" else "점검하기", Modifier.weight(1f), enabled = !busy) {
                busy = true
                scope.launch {
                    lines = PhotoScanner.diagnose(app)
                    busy = false
                }
            }
            HGap(8.dp)
            PillButton("지금 다시 훑기", Modifier.weight(1f), enabled = !busy) {
                busy = true
                scope.launch {
                    PhotoScanner.scan(app)
                    StateWidget.refresh(app)
                    lines = PhotoScanner.diagnose(app)
                    busy = false
                }
            }
        }
        if (lines.isNotEmpty()) {
            VGap(12.dp)
            lines.forEach { l ->
                Txt(l, Type.Meta, color = Ink.TextSoft, modifier = Modifier.padding(vertical = 4.dp))
            }
            VGap(4.dp)
            Txt("✅ 는 뗌으로 세는 사진이에요. 이미 본 사진은 다시 세지 않아서, 새로 찍어야 켜져요.", Type.Meta, color = Ink.TextFaint)
        }
    }
}

/** 권한과 배터리 점검 목록 */
@Composable
private fun ReadyListCard(tick: Int) {
    val ctx = LocalContext.current
    val r = remember(tick) { Ready.check(ctx) }
    val access = remember(tick) { PhotoScanner.access(ctx) }
    CardBox {
        Txt("초록 점은 됐고, 노란 점은 고칠 것이에요.", Type.Meta)
        VGap(8.dp)
        Item(access == PhotoScanner.Access.FULL, "사진과 동영상 모두 허용", "선택한 사진만이면 새 사진을 못 봐요", "앱 설정") { Ready.openAppSettings(ctx) }
        Item(r.fine, "정확한 위치", "대략적인 위치면 게이트를 못 맞혀요", "앱 설정") { Ready.openAppSettings(ctx) }
        Item(r.background, "위치 항상 허용", "앱을 안 열어도 지점마다 알려요", "앱 설정") { Ready.openAppSettings(ctx) }
        Item(r.notify, "알림", "진동 알림이 워치로도 가요", "앱 설정") { Ready.openAppSettings(ctx) }
        Item(r.battery, "배터리 제한 없음", "삼성 '잠자는 앱'에 들어가면 사진 감지가 늦어요", "바꾸기") { Ready.openBattery(ctx) }
        Item(r.locationOn, "폰 위치 켜짐", "빠른 설정의 위치가 켜져 있어야 해요", "켜기") { Ready.openLocationSettings(ctx) }
        VGap(4.dp)
        if (!StateWidget.placed(ctx)) {
            LinkButton("📌 홈 화면에 상태 위젯 놓기") { StateWidget.requestPin(ctx) }
        }
    }
}

@Composable
private fun Item(ok: Boolean, title: String, why: String, action: String, onFix: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Dot(if (ok) Ink.Good else Ink.Warn, size = 8.dp)
        HGap(12.dp)
        Column(Modifier.weight(1f)) {
            Txt(title, Type.Label)
            if (!ok) Txt(why, Type.Meta)
        }
        if (!ok) LinkButton(action, onClick = onFix)
    }
}
