package com.personal.lenssticker.ui

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.personal.lenssticker.Sticker
import com.personal.lenssticker.data.Rules
import com.personal.lenssticker.data.Snap
import com.personal.lenssticker.data.Store
import com.personal.lenssticker.data.Window
import com.personal.lenssticker.detect.PhotoScanner
import com.personal.lenssticker.remind.Reminder
import kotlinx.coroutines.launch

@Composable
fun HomeScreen(onGate: () -> Unit, onCheck: () -> Unit) {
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
            .padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        VGap(12.dp)
        Txt("렌즈 스티커", Type.Display, modifier = Modifier.padding(horizontal = 4.dp))
        VGap(16.dp)
        StatusCard(s, onCheck)
        VGap(12.dp)
        if (!ready.all) {
            ReadyCard(
                ready,
                askMedia = { perms.launch(arrayOf(Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO)) },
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
        GateCard(s, onGate)
        VGap(12.dp)
        WindowCard(s)
        VGap(12.dp)
        LogCard(s)
        VGap(24.dp)
    }
}

@Composable
private fun StatusCard(s: Snap, onCheck: () -> Unit) {
    val ctx = LocalContext.current
    CardBox {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Dot(if (s.armed) Ink.Warn else Ink.Good)
            HGap(12.dp)
            Txt(if (s.armed) "스티커를 뗐어요" else "스티커 붙어 있어요", Type.Title)
        }
        VGap(8.dp)
        if (s.armed) {
            val how = when (s.armedWhy) {
                "사진", "영상" -> "찍은 ${s.armedWhy}을 보고 알았어요"
                else -> s.armedWhy
            }
            Txt("${Rules.whenText(s.armedAt)} $how (${Rules.sidesText(s.front, s.back)})", Type.Soft)
            VGap(4.dp)
            val next = when {
                s.gates.isEmpty() -> "게이트를 정하면 평일 아침 게이트 앞에서 진동으로 알려 드려요."
                s.remindedDay == Rules.today() -> "오늘은 게이트 앞에서 알려 드렸어요."
                s.window == Window.ALLDAY -> "평일에 게이트 앞에 오면 진동으로 알려 드려요."
                else -> "평일 ${s.window.label} 사이 게이트 앞에 오면 진동으로 알려 드려요."
            }
            Txt(next, Type.Soft)
            VGap(16.dp)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PillButton("붙였는지 확인", Modifier.weight(1f), tone = Tone.PRIMARY, onClick = onCheck)
                PillButton("붙였어요", Modifier.weight(1f)) { Sticker.markOn(ctx, "홈에서 '붙였어요'") }
            }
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
        ReadyRow(r.media, "사진과 영상 보기", "새 사진으로 뗀 걸 알아요. '모두 허용'이어야 해요", "허용", askMedia)
        ReadyRow(r.fine, "정확한 위치", "게이트를 저장하고 가까이 왔는지 봐요", "허용", askFine)
        ReadyRow(r.background, "위치 항상 허용", "앱을 안 열어도 게이트 앞에서 알려요", "허용", askBackground)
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
private fun GateCard(s: Snap, onGate: () -> Unit) {
    val ctx = LocalContext.current
    CardBox {
        Txt("게이트", Type.Section)
        VGap(8.dp)
        if (s.gates.isEmpty()) {
            Txt("아직 없어요. 게이트 바로 앞에 서서 저장하면 가장 정확해요.", Type.Soft)
        }
        s.gates.forEachIndexed { i, g ->
            Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Txt(g.name, Type.Label)
                    val acc = if (g.accM > 0f) "정확도 약 ${g.accM.toInt()}m" else "좌표로 넣음"
                    Txt("$acc, 와이파이 ${g.wifi.size}개, ${Rules.shortText(g.savedAt)}", Type.Meta)
                }
                LinkButton("지우기", color = Ink.Danger) {
                    Store.removeGate(ctx, i)
                    Sticker.rearm(ctx)
                }
            }
        }
        if (s.gates.size < Store.GATE_MAX) {
            VGap(8.dp)
            PillButton(if (s.gates.isEmpty()) "게이트 정하기" else "게이트 더하기", Modifier.fillMaxWidth(), onClick = onGate)
        }
        VGap(16.dp)
        Txt("게이트까지 남았을 때 알릴 거리", Type.Label)
        VGap(8.dp)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(30, 60, 90, 120).forEach { m ->
                Chip("${m}m", s.alertM == m) { Store.setAlert(ctx, m) }
            }
        }
        VGap(8.dp)
        Txt("걸어서 60m는 1분쯤 전이에요. 게이트를 지난 뒤 울리면 늘려 주세요.", Type.Meta)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WindowCard(s: Snap) {
    val ctx = LocalContext.current
    CardBox {
        Txt("알림 시간 (평일만)", Type.Section)
        VGap(8.dp)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Window.entries.forEach { w ->
                Chip(w.label, s.window == w) {
                    Store.setWindow(ctx, w)
                    Sticker.rearm(ctx)
                }
            }
        }
        VGap(8.dp)
        Txt("주말에는 알리지 않고 위치도 보지 않아요. 주말에 뗀 것은 월요일 아침에 알려요.", Type.Meta)
    }
}

@Composable
private fun LogCard(s: Snap) {
    val ctx = LocalContext.current
    CardBox {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Txt("기록", Type.Section, modifier = Modifier.weight(1f))
            LinkButton("진동 시험") { Reminder.test(ctx) }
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
