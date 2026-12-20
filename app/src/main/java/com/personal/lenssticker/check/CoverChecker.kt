package com.personal.lenssticker.check

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.CaptureResult
import android.hardware.camera2.TotalCaptureResult
import android.os.SystemClock
import android.util.Size
import androidx.camera.camera2.interop.Camera2CameraInfo
import androidx.camera.camera2.interop.Camera2Interop
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import com.personal.lenssticker.Sticker
import com.personal.lenssticker.data.Store
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import java.util.Locale
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.max
import kotlin.math.sqrt

enum class Verdict { WAIT, LOOKING, COVERED, OPEN, UNSURE }

enum class Phase { READY, RUNNING, DONE }

enum class Outcome { ALL_COVERED, SOME_OPEN, UNSURE, NO_CAMERA }

/** 카메라 하나를 본 숫자. 폰에서 기준을 고칠 때 기록에 남긴다 */
data class Stats(
    /** 화면 밝기 0~255 */
    val mean: Float,
    /** 결: 이웃 칸 밝기 차이 평균 */
    val edge: Float,
    /** 폰을 돌리는 동안 모양이 가장 많이 바뀐 정도 */
    val motion: Float,
    /** 자이로로 잰 돌린 각도(도) */
    val rotDeg: Float,
    /** 바닥에서 들린 각도(도). 90 이면 똑바로 세움 */
    val upDeg: Float,
    /** 조도 센서(주변 밝기, lux). -1 이면 센서 없음 */
    val lux: Float,
    /** 카메라 노출값(ISO, 셔터, 조리개)과 화면 밝기로 거꾸로 잰 밝기(lux). 모르면 null */
    val camLux: Float?,
) {
    fun line(): String = String.format(
        Locale.US,
        "밝기 %.0f, 결 %.1f, 움직임 %.1f, 돌림 %.0f도, 세움 %.0f도, 주변 %s, 카메라 %s",
        mean, edge, motion, rotDeg, upDeg,
        if (lux < 0f) "센서 없음" else String.format(Locale.US, "%.0f lux", lux),
        camLux?.let { String.format(Locale.US, "%.1f lux", it) } ?: "모름",
    )
}

data class CamRow(
    val id: String,
    val label: String,
    val front: Boolean,
    val verdict: Verdict = Verdict.WAIT,
    val stats: Stats? = null,
)

data class CheckUi(
    val phase: Phase = Phase.READY,
    val rows: List<CamRow> = emptyList(),
    val current: Int = -1,
    val rotDeg: Float = 0f,
    val liveMean: Float = 0f,
    val upDeg: Float = 90f,
    val lux: Float = -1f,
    val outcome: Outcome? = null,
)

/**
 * 판정 기준. 폰에서 스티커 있을 때와 없을 때 숫자를 보고 여기만 고친다 (지시서 10절 7번).
 */
object CoverRules {
    const val WARM_MS = 1_000L
    const val MIN_MS = 1_500L
    const val MAX_MS = 6_000L
    const val ROT_GOAL = 20f
    const val UP_MIN = 35f
    const val EDGE_OPEN = 7f
    const val EDGE_FLAT = 3.5f
    const val MOTION_OPEN = 10f
    const val MOTION_STILL = 5f
    const val DARK = 40f
    const val LUX_OK = 10f

    /** 주변(조도 센서)이 카메라가 본 것보다 이만큼 밝으면 '카메라만 깜깜' */
    const val LUX_RATIO = 30f

    fun decide(s: Stats): Verdict {
        // 탁자에 눕혀 두면 뒤 카메라는 원래 까맣다
        if (s.upDeg < UP_MIN) return Verdict.UNSURE
        val moved = s.rotDeg >= ROT_GOAL
        if (s.edge > EDGE_OPEN) return Verdict.OPEN
        if (moved && s.motion >= MOTION_OPEN) return Verdict.OPEN

        // 어두운 방이면 덮였는지 알 수 없다 (센서가 없으면 믿고 간다)
        val luxOk = s.lux < 0f || s.lux >= LUX_OK
        if (!luxOk || s.edge >= EDGE_FLAT) return Verdict.UNSURE
        val dark = s.mean < DARK
        val darkVsLux = s.lux >= LUX_OK && s.camLux != null && s.camLux * LUX_RATIO < s.lux
        if (!dark && !darkVsLux) return Verdict.UNSURE
        // 돌렸는데 그대로 + 어두움
        if (moved && s.motion < MOTION_STILL) return Verdict.COVERED
        // 덜 돌렸어도 화면도 까맣고 노출값도 '깜깜' 이면
        if (!moved && dark && darkVsLux) return Verdict.COVERED
        return Verdict.UNSURE
    }
}

/**
 * 덮임 확인. 카메라를 하나씩 열어 밝기 숫자만 재고(미리보기 없음, 저장 없음),
 * 그동안 자이로로 돌린 각도, 중력으로 세운 각도, 조도 센서로 주변 밝기를 같이 본다.
 * 센서 콜백과 [run] 은 모두 메인 스레드에서 돈다. 카메라 프레임만 분석 스레드.
 */
class CoverChecker(private val ctx: Context) : SensorEventListener {
    private val _ui = MutableStateFlow(CheckUi())
    val ui: StateFlow<CheckUi> = _ui

    private val sm = ctx.getSystemService(SensorManager::class.java)
    private val grav = FloatArray(3)
    private var upDeg = 90f
    private var lux = -1f
    private var luxMax = -1f
    private var rot = 0f
    private var upSum = 0f
    private var upN = 0
    private var lastGyroNs = 0L
    private var windowOn = false
    val hasLight: Boolean = sm?.getDefaultSensor(Sensor.TYPE_LIGHT) != null

    private class Target(val id: String, val label: String, val front: Boolean, val aperture: Float)

    fun startSensors() {
        val m = sm ?: return
        (m.getDefaultSensor(Sensor.TYPE_GRAVITY) ?: m.getDefaultSensor(Sensor.TYPE_ACCELEROMETER))
            ?.let { m.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME) }
        m.getDefaultSensor(Sensor.TYPE_GYROSCOPE)?.let { m.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME) }
        m.getDefaultSensor(Sensor.TYPE_LIGHT)?.let { m.registerListener(this, it, SensorManager.SENSOR_DELAY_NORMAL) }
    }

    fun stopSensors() {
        sm?.unregisterListener(this)
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    override fun onSensorChanged(e: SensorEvent) {
        when (e.sensor.type) {
            Sensor.TYPE_GRAVITY, Sensor.TYPE_ACCELEROMETER -> {
                val k = if (e.sensor.type == Sensor.TYPE_GRAVITY) 1f else 0.15f
                for (i in 0..2) grav[i] += k * (e.values[i] - grav[i])
                val g = sqrt(grav[0] * grav[0] + grav[1] * grav[1] + grav[2] * grav[2]).coerceAtLeast(0.001f)
                // 화면이 하늘(또는 바닥)을 보면 0, 똑바로 세우면 90
                upDeg = Math.toDegrees(acos((abs(grav[2]) / g).coerceIn(0f, 1f).toDouble())).toFloat()
                if (windowOn) {
                    upSum += upDeg
                    upN++
                }
            }
            Sensor.TYPE_GYROSCOPE -> {
                if (windowOn && lastGyroNs != 0L) {
                    val dt = (e.timestamp - lastGyroNs) / 1_000_000_000f
                    if (dt in 0f..0.2f) {
                        val w = sqrt(e.values[0] * e.values[0] + e.values[1] * e.values[1] + e.values[2] * e.values[2])
                        rot += Math.toDegrees((w * dt).toDouble()).toFloat()
                    }
                }
                lastGyroNs = e.timestamp
            }
            Sensor.TYPE_LIGHT -> {
                lux = e.values[0]
                if (windowOn) luxMax = max(luxMax, lux)
            }
        }
    }

    /** 시작 전 화면에 세움, 주변 밝기를 보여 준다 */
    fun liveTick() {
        if (_ui.value.phase == Phase.RUNNING) return
        _ui.value = _ui.value.copy(upDeg = upDeg, lux = lux)
    }

    fun reset() {
        _ui.value = CheckUi(upDeg = upDeg, lux = lux)
    }

    suspend fun run(owner: LifecycleOwner) {
        val prov = try {
            provider()
        } catch (e: Exception) {
            _ui.value = CheckUi(phase = Phase.DONE, outcome = Outcome.NO_CAMERA)
            return
        }
        val targets = targets(prov)
        if (targets.isEmpty()) {
            _ui.value = CheckUi(phase = Phase.DONE, outcome = Outcome.NO_CAMERA)
            return
        }
        var rows = targets.map { CamRow(it.id, it.label, it.front) }
        _ui.value = CheckUi(phase = Phase.RUNNING, rows = rows, current = 0, upDeg = upDeg, lux = lux)
        val exec = Executors.newSingleThreadExecutor()
        try {
            for ((i, t) in targets.withIndex()) {
                rows = rows.mapIndexed { j, r -> if (j == i) r.copy(verdict = Verdict.LOOKING) else r }
                _ui.value = _ui.value.copy(rows = rows, current = i, rotDeg = 0f)
                val st = look(prov, owner, t, exec)
                val v = st?.let { CoverRules.decide(it) } ?: Verdict.UNSURE
                rows = rows.mapIndexed { j, r -> if (j == i) r.copy(verdict = v, stats = st) else r }
                _ui.value = _ui.value.copy(rows = rows)
            }
        } finally {
            windowOn = false
            runCatching { prov.unbindAll() }
            exec.shutdown()
        }
        val outcome = when {
            rows.all { it.verdict == Verdict.COVERED } -> Outcome.ALL_COVERED
            rows.any { it.verdict == Verdict.OPEN } -> Outcome.SOME_OPEN
            else -> Outcome.UNSURE
        }
        val summary = rows.joinToString(" / ") { r ->
            "${r.label} ${verdictWord(r.verdict)}" + (r.stats?.let { " (${it.line()})" } ?: "")
        }
        Store.log(ctx, "덮임 확인: $summary")
        if (outcome == Outcome.ALL_COVERED) Sticker.markOn(ctx, "덮임 확인")
        _ui.value = _ui.value.copy(phase = Phase.DONE, outcome = outcome, current = -1)
    }

    private suspend fun provider(): ProcessCameraProvider = suspendCancellableCoroutine { cont ->
        val f = ProcessCameraProvider.getInstance(ctx)
        f.addListener({
            try {
                cont.resume(f.get())
            } catch (e: Exception) {
                cont.resumeWithException(e)
            }
        }, ContextCompat.getMainExecutor(ctx))
    }

    /** 뒤 카메라(기기가 열어 주는 것, 최대 3개)와 앞 카메라 하나 */
    @androidx.annotation.OptIn(markerClass = [ExperimentalCamera2Interop::class])
    private fun targets(prov: ProcessCameraProvider): List<Target> {
        val backs = mutableListOf<Target>()
        val fronts = mutableListOf<Target>()
        for (info in prov.availableCameraInfos) {
            val c2 = runCatching { Camera2CameraInfo.from(info) }.getOrNull() ?: continue
            val id = c2.cameraId
            val facing = runCatching { c2.getCameraCharacteristic(CameraCharacteristics.LENS_FACING) }.getOrNull()
            val ap = runCatching { c2.getCameraCharacteristic(CameraCharacteristics.LENS_INFO_AVAILABLE_APERTURES)?.firstOrNull() }
                .getOrNull() ?: 1.8f
            when (facing) {
                CameraCharacteristics.LENS_FACING_BACK -> if (backs.size < 3 && backs.none { it.id == id }) backs += Target(id, "", false, ap)
                CameraCharacteristics.LENS_FACING_FRONT -> if (fronts.isEmpty()) fronts += Target(id, "앞 카메라", true, ap)
            }
        }
        val named = backs.mapIndexed { i, t ->
            Target(t.id, if (backs.size == 1) "뒤 카메라" else "뒤 카메라 ${i + 1}", false, t.aperture)
        }
        return named + fronts
    }

    @androidx.annotation.OptIn(markerClass = [ExperimentalCamera2Interop::class])
    private suspend fun look(prov: ProcessCameraProvider, owner: LifecycleOwner, t: Target, exec: ExecutorService): Stats? {
        val frames = FrameAcc()
        val expo = ExposureBox()
        val builder = ImageAnalysis.Builder()
            .setResolutionSelector(
                ResolutionSelector.Builder()
                    .setResolutionStrategy(
                        ResolutionStrategy(Size(320, 240), ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER),
                    )
                    .build(),
            )
            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
        // 노출값(ISO, 셔터): 덮이면 카메라는 깜깜하다고 보고 끝까지 올린다
        Camera2Interop.Extender(builder).setSessionCaptureCallback(object : CameraCaptureSession.CaptureCallback() {
            override fun onCaptureCompleted(session: CameraCaptureSession, request: CaptureRequest, result: TotalCaptureResult) {
                val iso = result.get(CaptureResult.SENSOR_SENSITIVITY)
                val exp = result.get(CaptureResult.SENSOR_EXPOSURE_TIME)
                if (iso != null && exp != null) expo.add(iso, exp)
            }
        })
        val analysis = builder.build()
        analysis.setAnalyzer(exec) { img: ImageProxy ->
            try {
                frames.add(img)
            } finally {
                img.close()
            }
        }
        val selector = CameraSelector.Builder()
            .addCameraFilter { list -> list.filter { runCatching { Camera2CameraInfo.from(it).cameraId }.getOrNull() == t.id } }
            .build()
        try {
            prov.unbindAll()
            prov.bindToLifecycle(owner, selector, analysis)
        } catch (e: Exception) {
            analysis.clearAnalyzer()
            return null
        }
        try {
            delay(CoverRules.WARM_MS)
            windowOn = true
            rot = 0f
            upSum = 0f
            upN = 0
            luxMax = lux
            frames.startWindow()
            expo.reset()
            val t0 = SystemClock.elapsedRealtime()
            while (true) {
                delay(100L)
                val el = SystemClock.elapsedRealtime() - t0
                _ui.value = _ui.value.copy(rotDeg = rot, liveMean = frames.liveMean, upDeg = upDeg, lux = lux)
                if (el >= CoverRules.MIN_MS && rot >= CoverRules.ROT_GOAL) break
                if (el >= CoverRules.MAX_MS) break
            }
        } finally {
            windowOn = false
            analysis.clearAnalyzer()
            runCatching { prov.unbind(analysis) }
        }
        val r = frames.result() ?: return null
        val up = if (upN > 0) upSum / upN else upDeg
        val l = if (hasLight) max(luxMax, lux) else -1f
        return Stats(r.mean, r.edge, r.motion, rot, up, l, expo.camLux(t.aperture, r.mean))
    }

    companion object {
        fun verdictWord(v: Verdict): String = when (v) {
            Verdict.WAIT -> "기다림"
            Verdict.LOOKING -> "보는 중"
            Verdict.COVERED -> "덮였어요"
            Verdict.OPEN -> "보여요"
            Verdict.UNSURE -> "모르겠어요"
        }
    }
}

/** 분석 스레드에서 쌓는 프레임 숫자 */
private class FrameAcc {
    data class Result(val mean: Float, val edge: Float, val motion: Float)

    private val lock = Any()
    private var on = false
    private var ref: FloatArray? = null
    private var n = 0
    private var sumMean = 0.0
    private var sumEdge = 0.0
    private var maxMotion = 0f

    @Volatile
    var liveMean = 0f
        private set

    fun startWindow() = synchronized(lock) {
        on = true
        ref = null
        n = 0
        sumMean = 0.0
        sumEdge = 0.0
        maxMotion = 0f
    }

    fun add(img: ImageProxy) {
        val p = img.planes.firstOrNull() ?: return
        val g = LumaGrid.fromY(p.buffer, p.rowStride, p.pixelStride, img.width, img.height)
        liveMean = g.mean
        synchronized(lock) {
            if (!on) return
            n++
            sumMean += g.mean
            sumEdge += g.edge
            val r = ref
            if (r == null) ref = g.norm else maxMotion = max(maxMotion, LumaGrid.diff(r, g.norm))
        }
    }

    fun result(): Result? = synchronized(lock) {
        on = false
        if (n == 0) null else Result((sumMean / n).toFloat(), (sumEdge / n).toFloat(), maxMotion)
    }
}

/** 카메라 노출값을 모아 '카메라가 본 밝기(lux)' 로 바꾼다 */
private class ExposureBox {
    private val lock = Any()
    private var n = 0
    private var sumIso = 0.0
    private var sumExpS = 0.0

    fun reset() = synchronized(lock) {
        n = 0
        sumIso = 0.0
        sumExpS = 0.0
    }

    fun add(iso: Int, expNs: Long) = synchronized(lock) {
        n++
        sumIso += iso
        sumExpS += expNs / 1_000_000_000.0
    }

    /**
     * 빛 재기 공식 E = 2.5 x 2^EV100, EV100 = log2(N²/t) + log2(100/ISO).
     * 자동 노출이 중간 회색(118)을 맞추지 못했으면(덮여서 까만 화면) 화면 밝기 비율만큼 더 어둡게 본다.
     */
    fun camLux(aperture: Float, mean: Float): Float? = synchronized(lock) {
        if (n == 0) return@synchronized null
        val iso = sumIso / n
        val t = sumExpS / n
        if (iso <= 0.0 || t <= 0.0) return@synchronized null
        val n2 = aperture.toDouble() * aperture
        (2.5 * (n2 / t) * (100.0 / iso) * (max(mean, 1f) / 118.0)).toFloat()
    }
}
