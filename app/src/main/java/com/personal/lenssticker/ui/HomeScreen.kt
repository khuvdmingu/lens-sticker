package com.personal.lenssticker.ui

import android.Manifest
import android.location.Location
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.personal.lenssticker.Sticker
import com.personal.lenssticker.data.Kind
import com.personal.lenssticker.data.Live
import com.personal.lenssticker.data.LiveKind
import com.personal.lenssticker.data.LiveState
import com.personal.lenssticker.data.Plan
import com.personal.lenssticker.data.Rules
import com.personal.lenssticker.data.Snap
import com.personal.lenssticker.data.Store
import com.personal.lenssticker.detect.PhotoScanner
import com.personal.lenssticker.place.ApproachService
import com.personal.lenssticker.place.GatePlace
import com.personal.lenssticker.remind.Reminder
import kotlinx.coroutines.launch

@Composable
fun HomeScreen(
    onSettings: () -> Unit, onSpot: (String?) -> Unit, onGate: () -> Unit, onCheck: () -> Unit, onAbout: () -> Unit) {
    val ctx = LocalContext.current
    val app = ctx.applicationContext
    val s by remember { Store.flow(app) }.collectAsState()
    var tick by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { tick++ }
    val ready = remember(tick, s) { Ready.check(ctx) }
    val perms = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        tick++
        Store.initMediaCursor(app)
        Sticker.rearm(app)
        scope.launch { PhotoScanner.scan(app) }
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(Ink.Bg)
            .systemBarsPadding()
            .verticalScroll(rememberScrollState())
            .page()
            .padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        VGap(12.dp)
        Row(Modifier.padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Txt("렌즈 스티커", Type.Display, modifier = Modifier.weight(1f))
            LinkButton("앱 설명", color = Ink.TextSoft, onClick = onAbout)
            LinkButton("⚙️ 설정", color = Ink.TextSoft, onClick = onSettings)
        }
        VGap(16.dp)
        val watching by ApproachService.watching.collectAsState()
        LiveBanner(LiveState.of(ctx, s, watching), tick)
        if (s.armed && Rules.activeToday(s)) {
            VGap(4.dp)
            val rest = Rules.restToday(s)
            LinkButton(if (rest) "😴 오늘은 쉬는 날이에요. 취소" else "😴 오늘은 쉬어요 (재택, 휴가)", color = Ink.TextSoft) {
                Sticker.rest(ctx, !rest)
            }
        }
        VGap(12.dp)
        StatusCard(s, onCheck)
        VGap(12.dp)
        if (!ready.all) {
            ReadyCard(
                ready,
                askMedia = {
                    perms.launch(
                        arrayOf(
                            Manifest.permission.READ_MEDIA_IMAGES,
                            Manifest.permission.READ_MEDIA_VIDEO,
                            Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED,
                        ),
                    )
                },
                askFine = { perms.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)) },
                askBackground = {
                    if (!ready.fine) {
                        perms.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
                    } else {
                        perms.launch(arrayOf(Manifest.permission.ACCESS_BACKGROUND_LOCATION))
                    }
                },
                askNotify = { perms.launch(arrayOf(Manifest.permission.POST_NOTIFICATIONS)) },
            )
            VGap(12.dp)
        }
        RouteCard(s, onSpot, onGate, onSettings)
        VGap(12.dp)
        LogCard(s)
        VGap(24.dp)
    }
}

/** 맨 위 배너: 켜짐, 꺼짐을 색, 이모지, 큰 글자로. 위젯과 같은 상태를 보여 준다 */
@Composable
private fun LiveBanner(live: Live, tick: Int) {
    val ctx = LocalContext.current
    val accent = Color(StateWidget.accent(live.kind))
    val shape = remember { SquircleShape(Radii.Card, Radii.SMOOTHING) }
    val pulse = rememberInfiniteTransition(label = "live")
    val alpha by pulse.animateFloat(
        initialValue = 1f,
        targetValue = 0.25f,
        animationSpec = infiniteRepeatable(tween(900), RepeatMode.Reverse),
        label = "dot",
    )
    var placed by remember(tick) { mutableStateOf(StateWidget.placed(ctx)) }
    Column(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(accent.copy(alpha = if (live.kind == LiveKind.OFF) 0.08f else 0.16f))
            .border(1.5.dp, accent.copy(alpha = 0.7f), shape)
            .padding(20.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Txt(live.emoji, Type.Display)
            HGap(12.dp)
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Txt(live.word, Type.Display.copy(color = accent))
                    if (live.kind == LiveKind.WATCHING) {
                        HGap(8.dp)
                        Dot(accent.copy(alpha = alpha), size = 12.dp)
                    }
                }
                Txt(live.title, Type.Label)
            }
        }
        VGap(8.dp)
        Txt(live.sub, Type.Soft)
        if (!placed) {
            VGap(8.dp)
            LinkButton("📌 홈 화면에 상태 위젯 놓기", color = accent) {
                if (!StateWidget.requestPin(ctx)) placed = true
            }
        }
    }
}

@Composable
private fun StatusCard(s: Snap, onCheck: () -> Unit) {
    val ctx = LocalContext.current
    CardBox {
        Txt("자세히", Type.Title)
        VGap(8.dp)
        if (s.armed) {
            val how = when (s.armedWhy) {
                "사진", "영상" -> "찍은 ${s.armedWhy}을 보고 알았어요"
                else -> s.armedWhy
            }
            Txt("${Rules.whenText(s.armedAt)} $how (${Rules.sidesText(s.front, s.back)})", Type.Soft)
            VGap(4.dp)
            val next = when {
                s.gates.isEmpty() -> "회사 가는 길을 정하면 평일에 장소마다 진동으로 알려 드려요."
                Rules.reminded(s) -> "이번에는 마지막 장소까지 알려 드렸어요."
                else -> "${Plan.text(s.days, s.spans)} 사이, 회사 가는 길 장소마다 진동으로 알려 드려요."
            }
            Txt(next, Type.Soft)
            val kinds = s.gates.filter { it.on }.map { it.kind }.distinct().sortedBy { it.ordinal }
            if (kinds.isNotEmpty()) {
                val done = Rules.stagesToday(s)
                VGap(8.dp)
                val line = kinds.joinToString("   ") { k -> if (k in done) "${k.emoji}✓" else k.emoji }
                Txt("오늘  $line", Type.Label)
                if (Rules.holdToday(s)) Txt("⏭ 오늘은 ${Rules.towerName(s) ?: "타워"}에서 붙이기로 했어요", Type.Meta)
            }
            VGap(16.dp)
            PillButton("✅ 붙였어요, 전부 끄기", Modifier.fillMaxWidth(), tone = Tone.PRIMARY) {
                Sticker.markOn(ctx, "홈에서 '붙였어요, 전부 끄기'")
            }
            VGap(8.dp)
            PillButton("🔍 붙였는지 확인", Modifier.fillMaxWidth(), onClick = onCheck)
            VGap(8.dp)
            Txt("누르면 오늘 알림, 다시 울림, 위치 보기를 다 꺼요. 다음에 카메라로 찍으면 다시 켜져요.", Type.Meta)
        } else {
            val last = if (s.clearedAt > 0L) "마지막: ${Rules.whenText(s.clearedAt)}, ${s.clearedWhy}" else "이 폰 카메라로 사진을 찍으면 뗀 걸로 알아요."
            Txt(last, Type.Soft)
            VGap(16.dp)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                PillButton("덮임 확인해 보기", Modifier.weight(1f), onClick = onCheck)
                LinkButton("뗐어요") { Sticker.markOff(ctx, "'뗐어요'를 눌렀어요") }
            }
        }
    }
}

@Composable
private fun ReadyCard(
    r: Ready,
    askMedia: () -> Unit,
    askFine: () -> Unit,
    askBackground: () -> Unit,
    askNotify: () -> Unit,
) {
    val ctx = LocalContext.current
    CardBox {
        Txt("준비", Type.Section)
        VGap(8.dp)
        val partial = PhotoScanner.access(ctx) == PhotoScanner.Access.PARTIAL
        if (partial) {
            ReadyRow(false, "사진과 영상 모두 허용", "지금은 '선택한 사진만'이라 새 사진을 못 봐요. 앱 설정에서 '모두 허용'으로 바꿔요", "앱 설정") { Ready.openAppSettings(ctx) }
        } else {
            ReadyRow(r.media, "사진과 영상 보기", "새 사진으로 뗀 걸 알아요. '모두 허용'이어야 해요", "허용", askMedia)
        }
        ReadyRow(r.fine, "정확한 위치", "회사 가는 길 지점을 저장하고 가까이 왔는지 봐요", "허용", askFine)
        ReadyRow(r.background, "위치 항상 허용", "앱을 안 열어도 지점마다 알려요", "허용", askBackground)
        ReadyRow(r.notify, "알림", "진동 알림이 워치로도 가요", "허용", askNotify)
        ReadyRow(r.battery, "배터리 제한 없음", "삼성 '잠자는 앱'에 들어가지 않게요. 평소에는 아무 일도 안 해요", "바꾸기") { Ready.openBattery(ctx) }
        ReadyRow(r.locationOn, "폰 위치 켜짐", "빠른 설정의 위치가 켜져 있어야 해요", "켜기") { Ready.openLocationSettings(ctx) }
        if (!r.background && r.fine) {
            VGap(4.dp)
            LinkButton("앱 설정 열기", color = Ink.TextSoft) { Ready.openAppSettings(ctx) }
        }
    }
}

@Composable
private fun ReadyRow(ok: Boolean, title: String, why: String, action: String, onFix: () -> Unit) {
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RouteCard(s: Snap, onSpot: (String?) -> Unit, onGate: () -> Unit, onSettings: () -> Unit) {
    val ctx = LocalContext.current
    var inside by remember { mutableStateOf(false) }
    var me by remember { mutableStateOf<Location?>(null) }
    var meText by remember { mutableStateOf("") }
    CardBox {
        Txt("회사 가는 길", Type.Section)
        VGap(8.dp)
        if (s.gates.isEmpty()) {
            Txt("아직 없어요. 장소를 하나씩 더하거나, '경로 전체와 와이파이'에서 한 번에 넣어요.", Type.Soft)
        } else {
            RouteMap(s.gates, s.alertM, me, inside)
            VGap(12.dp)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Chip("전체", !inside) { inside = false }
                HGap(8.dp)
                Chip("회사 안", inside) { inside = true }
                Spacer(Modifier.weight(1f))
                LinkButton("📍 내 위치") {
                    if (!GatePlace.hasFine(ctx)) {
                        meText = "위치 권한을 먼저 허용해 주세요."
                        return@LinkButton
                    }
                    meText = "📡 지금 위치를 한 번 받는 중이에요. GPS와 주변 와이파이로 찾아요"
                    currentFix(ctx) { loc ->
                        me = loc
                        meText = if (loc == null) {
                            "위치를 못 잡았어요."
                        } else {
                            val n = GatePlace.nearest(s.gates, loc.latitude, loc.longitude)
                            val acc = if (loc.hasAccuracy()) " (정확도 ${loc.accuracy.toInt()}m)" else ""
                            n?.let { (g, d) -> "가장 가까운 곳: ${g.kind.emoji} ${g.name} ${d.toInt()}m$acc" } ?: "위치를 잡았어요$acc"
                        }
                    }
                }
            }
            if (meText.isNotEmpty()) {
                VGap(4.dp)
                Txt(meText, Type.Meta)
            }
            VGap(4.dp)
            Txt(
                if (s.wifiKey.isNotBlank()) "📶 회사 와이파이 이름을 정했어요. 건물 안은 와이파이로 알아봐요." else "📶 회사 와이파이 이름을 정하면 건물 안에서 더 정확해요.",
                Type.Meta,
            )
            VGap(8.dp)
            Hairline()
            VGap(4.dp)
            routeOrder(s.gates).forEachIndexed { i, g ->
                Row(
                    Modifier.fillMaxWidth().press { onSpot(g.id) }.padding(vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    // 지도 점과 같은 번호
                    NumBadge(i + 1, if (g.on) kindColor(g.kind) else Ink.TextFaint)
                    HGap(8.dp)
                    Txt(g.kind.emoji, Type.Title, modifier = Modifier.dim(!g.on))
                    HGap(12.dp)
                    Column(Modifier.weight(1f).dim(!g.on)) {
                        Txt(g.name, Type.Label)
                        Txt(spotMeta(s, g), Type.Meta)
                    }
                    HGap(8.dp)
                    Txt(if (g.on) "고치기" else "꺼짐", Type.Meta, color = Ink.TextFaint)
                }
            }
        }
        VGap(12.dp)
        PillButton("＋ 장소 더하기", Modifier.fillMaxWidth()) { onSpot(null) }
        VGap(8.dp)
        PillButton("경로 전체와 와이파이", Modifier.fillMaxWidth(), tone = Tone.GHOST, onClick = onGate)
        VGap(4.dp)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Txt("🕘 ${Plan.text(s.days, s.spans)}", Type.Meta, modifier = Modifier.weight(1f))
            LinkButton("시간 바꾸기", onClick = onSettings)
        }
    }
}

@Composable
private fun LogCard(s: Snap) {
    val ctx = LocalContext.current
    var preview by remember { mutableIntStateOf(0) }
    CardBox {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Txt("기록", Type.Section, modifier = Modifier.weight(1f))
            val kinds = s.gates.map { it.kind }.distinct().sortedBy { it.ordinal }.ifEmpty { Kind.entries.toList() }
            LinkButton("알림 미리 보기 ${kinds[preview % kinds.size].emoji}") {
                Reminder.test(ctx, kinds[preview % kinds.size])
                preview++
            }
        }
        VGap(4.dp)
        if (s.log.isEmpty()) Txt("아직 없어요.", Type.Meta)
        s.log.take(20).forEach { line ->
            Row(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                Txt(Rules.shortText(line.at), Type.Meta, color = Ink.TextFaint, modifier = Modifier.width(84.dp), maxLines = 1)
                Txt(line.text, Type.Meta, color = Ink.TextSoft, modifier = Modifier.weight(1f))
            }
        }
    }
}
