package com.personal.lenssticker.ui

import android.Manifest
import android.content.pm.PackageManager
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.personal.lenssticker.Sticker
import com.personal.lenssticker.check.CheckUi
import com.personal.lenssticker.check.CoverChecker
import com.personal.lenssticker.check.CoverRules
import com.personal.lenssticker.check.Outcome
import com.personal.lenssticker.check.Folds
import com.personal.lenssticker.check.Phase
import com.personal.lenssticker.check.Pose
import com.personal.lenssticker.check.Verdict
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * 덮임 확인 화면. 카메라 미리보기는 띄우지 않는다 (밝기 숫자만 잰다, 저장 없음).
 */
@Composable
fun CheckScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    val app = ctx.applicationContext
    val owner = LocalLifecycleOwner.current
    val checker = remember {
        CoverChecker(app) {
            // 나눠 쓰는 화면이어도 폰 전체 화면의 짧은 변을 본다
            val b = ctx.getSystemService(WindowManager::class.java).maximumWindowMetrics.bounds
            minOf(b.width(), b.height()) * 160f / ctx.resources.configuration.densityDpi >= Folds.WIDE_DP
        }
    }
    val ui by checker.ui.collectAsState()
    val scope = rememberCoroutineScope()
    var job by remember { mutableStateOf<Job?>(null) }
    var hasCam by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(app, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
    }
    var details by remember { mutableStateOf(false) }
    // 한 번 거절하면 다시 물어도 창이 안 뜰 수 있어서, 그때는 앱 설정으로 보낸다
    var denied by remember { mutableStateOf(false) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        hasCam = it
        denied = !it
    }

    BackHandler { onBack() }
    LifecycleResumeEffect(Unit) {
        checker.startSensors()
        onPauseOrDispose { checker.stopSensors() }
    }
    DisposableEffect(Unit) { onDispose { job?.cancel() } }
    LaunchedEffect(Unit) {
        while (true) {
            checker.liveTick()
            delay(200L)
        }
    }
    val start = {
        job?.cancel()
        checker.reset()
        job = scope.launch { checker.run(owner) }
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
        TopBar("덮임 확인", onBack)
        VGap(8.dp)
        if (!hasCam) {
            CardBox {
                Txt("카메라 권한이 필요해요", Type.Title)
                VGap(8.dp)
                Txt("스티커가 렌즈를 덮었는지 밝기만 재요. 카메라 화면을 띄우지도, 저장하지도 않아요.", Type.Soft)
                VGap(16.dp)
                PillButton("허용", Modifier.fillMaxWidth(), tone = Tone.PRIMARY) { ask.launch(Manifest.permission.CAMERA) }
                if (denied) {
                    VGap(8.dp)
                    Txt("창이 안 뜨면 앱 설정의 권한에서 카메라를 허용해 주세요.", Type.Meta)
                    LinkButton("앱 설정 열기", color = Ink.TextSoft) { Ready.openAppSettings(ctx) }
                }
            }
            return@Column
        }

        CardBox {
            Headline(ui)
            val waiting = ui.ask != null || ui.half
            if (ui.phase == Phase.RUNNING && !waiting) {
                VGap(16.dp)
                Txt("돌린 각도 ${ui.rotDeg.toInt()}도 / ${CoverRules.ROT_GOAL.toInt()}도", Type.Meta)
                VGap(8.dp)
                Bar(ui.rotDeg / CoverRules.ROT_GOAL, Ink.Primary)
                VGap(12.dp)
                Txt("카메라에 들어오는 빛", Type.Meta)
                VGap(8.dp)
                Bar(ui.liveMean / 160f, Ink.TextSoft)
            }
            if (ui.phase != Phase.RUNNING) {
                VGap(16.dp)
                PostureRow(ui)
            }
        }

        if (ui.rows.isNotEmpty()) {
            VGap(12.dp)
            CardBox {
                ui.rows.forEachIndexed { i, r ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Dot(verdictColor(r.verdict))
                        HGap(12.dp)
                        Txt(r.label, Type.Label, modifier = Modifier.weight(1f))
                        Txt(CoverChecker.verdictWord(r.verdict), Type.Label, color = verdictColor(r.verdict))
                    }
                    if (details && r.stats != null) {
                        Txt(r.stats.line(), Type.Meta, modifier = Modifier.padding(start = 22.dp, bottom = 4.dp))
                    }
                    if (i < ui.rows.lastIndex) Hairline()
                }
                if (ui.phase == Phase.DONE) {
                    VGap(4.dp)
                    LinkButton(if (details) "숫자 숨기기" else "숫자 보기", color = Ink.TextSoft) { details = !details }
                }
            }
        }

        VGap(16.dp)
        when (ui.phase) {
            Phase.READY -> PillButton("시작", Modifier.fillMaxWidth(), tone = Tone.PRIMARY) { start() }
            Phase.RUNNING -> PillButton("그만하기", Modifier.fillMaxWidth(), tone = Tone.GHOST) {
                job?.cancel()
                checker.reset()
            }
            Phase.DONE -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (ui.outcome == Outcome.ALL_COVERED) {
                    PillButton("끝내기", Modifier.fillMaxWidth(), tone = Tone.PRIMARY, onClick = onBack)
                    PillButton("다시 하기", Modifier.fillMaxWidth(), tone = Tone.GHOST) { start() }
                } else {
                    PillButton("다시 하기", Modifier.fillMaxWidth(), tone = Tone.PRIMARY) { start() }
                    PillButton("그래도 붙였어요", Modifier.fillMaxWidth()) {
                        Sticker.markOn(app, "확인 화면에서 직접 '붙였어요'")
                        onBack()
                    }
                }
            }
        }
        VGap(16.dp)
        Txt("카메라 화면은 띄우지도 저장하지도 않아요. 밝기 숫자만 잠깐 재요. 게이트를 지나기 전에 해 주세요.", Type.Meta, color = Ink.TextFaint)
        VGap(24.dp)
    }
}

@Composable
private fun Headline(ui: CheckUi) {
    val (title, body) = when (ui.phase) {
        Phase.READY -> "스티커를 붙였으면 폰을 세워 들어 주세요" to
            if (ui.twice) {
                "접는 폰은 앞 카메라가 화면마다 하나씩 있어서 접은 채로 한 번, 펼친 채로 한 번 봐요. 접은 채로 시작하면 더 편해요."
            } else {
                "시작하면 뒤 카메라부터 하나씩 열어요. 그동안 폰을 천천히 좌우로 돌려 주세요."
            }
        Phase.RUNNING -> if (ui.ask == Pose.OPEN) {
            "이제 폰을 활짝 펼쳐 주세요" to "안쪽 앞 카메라가 남았어요. 펼치면 저절로 이어서 봐요."
        } else if (ui.ask == Pose.CLOSED) {
            "이제 폰을 접어 주세요" to "바깥 앞 카메라가 남았어요. 접고 바깥 화면에서 이 앱을 열면 저절로 이어서 봐요."
        } else if (ui.half) {
            "폰을 활짝 펼치거나 완전히 접어 주세요" to "반쯤 접혀 있으면 카메라가 가려져서 잘 볼 수 없어요."
        } else {
            val cur = ui.rows.getOrNull(ui.current)?.label ?: "카메라"
            "천천히 좌우로 돌려 주세요" to "$cur 보는 중이에요. 돌렸는데 화면이 그대로면 덮인 거예요."
        }
        Phase.DONE -> when (ui.outcome) {
            Outcome.ALL_COVERED -> "모두 잘 덮였어요" to "붙음으로 바꿨어요. 오늘 알림도 지웠어요."
            Outcome.SOME_OPEN -> {
                val open = ui.rows.filter { it.verdict == Verdict.OPEN }.joinToString(", ") { it.label }
                "보이는 카메라가 있어요" to "$open: 렌즈 위에 스티커를 다시 꼭 눌러 붙이고 다시 해 주세요."
            }
            Outcome.NO_CAMERA -> "카메라를 열 수 없어요" to "다른 앱이 카메라를 쓰고 있지 않은지 봐 주세요."
            else -> "잘 모르겠어요" to "밝은 곳에서 폰을 세워 들고, 조금 더 크게 돌려 주세요."
        }
    }
    val color = when {
        ui.phase != Phase.DONE -> Ink.Text
        ui.outcome == Outcome.ALL_COVERED -> Ink.Good
        ui.outcome == Outcome.SOME_OPEN -> Ink.Danger
        else -> Ink.Warn
    }
    Txt(title, Type.Title, color = color)
    VGap(8.dp)
    Txt(body, Type.Soft)
}

@Composable
private fun PostureRow(ui: CheckUi) {
    val up = ui.upDeg >= CoverRules.UP_MIN
    val bright = ui.lux < 0f || ui.lux >= CoverRules.LUX_OK
    Row(verticalAlignment = Alignment.CenterVertically) {
        Dot(if (up) Ink.Good else Ink.Warn, size = 8.dp)
        HGap(8.dp)
        Txt(if (up) "폰을 세워 들었어요" else "폰이 눕혀져 있어요", Type.Meta)
        HGap(16.dp)
        Dot(if (bright) Ink.Good else Ink.Warn, size = 8.dp)
        HGap(8.dp)
        Txt(if (ui.lux < 0f) "밝기 센서 없음" else if (bright) "주변이 밝아요" else "주변이 어두워요", Type.Meta)
    }
}

private fun verdictColor(v: Verdict): Color = when (v) {
    Verdict.WAIT -> Ink.TextFaint
    Verdict.LOOKING -> Ink.Primary
    Verdict.COVERED -> Ink.Good
    Verdict.OPEN -> Ink.Danger
    Verdict.UNSURE -> Ink.Warn
}
