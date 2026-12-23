package com.personal.lenssticker.detect

import android.content.Context
import android.content.pm.PackageManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import androidx.exifinterface.media.ExifInterface
import kotlin.math.abs

enum class Side { FRONT, BACK, UNKNOWN }

/**
 * 사진이 앞 카메라인지 뒤 카메라인지 EXIF 로 짐작한다.
 * 1) 렌즈 이름에 front, selfie 가 있으면 앞
 * 2) 초점 거리 4.5mm 이상이면 뒤 (폰 앞 카메라는 대개 3mm 안팎)
 * 3) 아니면 이 폰 카메라들의 초점 거리 표와 가장 가까운 쪽. 앞과 뒤가 0.15mm 안으로 붙어 있으면 모름
 * 모름이면 앞뒤 둘 다 뗀 것으로 본다. 카메라 특성 읽기는 카메라 권한이 필요 없다.
 */
object CameraSides {
    @Volatile private var table: List<Pair<Float, Side>>? = null

    fun guess(ctx: Context, exif: ExifInterface?): Side {
        exif ?: return Side.UNKNOWN
        val lens = (exif.getAttribute(ExifInterface.TAG_LENS_MODEL) ?: "").lowercase()
        if ("front" in lens || "selfie" in lens) return Side.FRONT
        if ("rear" in lens || "back" in lens) return Side.BACK
        val f = exif.getAttributeDouble(ExifInterface.TAG_FOCAL_LENGTH, -1.0).toFloat()
        if (f <= 0f) return Side.UNKNOWN
        if (f >= 4.5f) return Side.BACK
        val t = table(ctx)
        if (t.isEmpty()) return Side.UNKNOWN
        val sorted = t.sortedBy { abs(it.first - f) }
        val best = sorted.first()
        if (abs(best.first - f) > 0.8f) return Side.UNKNOWN
        val rival = sorted.firstOrNull { it.second != best.second } ?: return best.second
        return if (abs(rival.first - f) - abs(best.first - f) < 0.15f) Side.UNKNOWN else best.second
    }

    /** 이 폰이 앱에 알려 주는 카메라(물리 카메라 포함)의 초점 거리와 방향. 접는 폰은 접고 펼칠 때 앞 카메라가 바뀔 수 있어 볼 때마다 모아 더한다 */
    fun table(ctx: Context): List<Pair<Float, Side>> {
        val old = table
        if (old != null && !ctx.packageManager.hasSystemFeature(PackageManager.FEATURE_SENSOR_HINGE_ANGLE)) return old
        val out = old.orEmpty().toMutableList()
        runCatching {
            val cm = ctx.getSystemService(CameraManager::class.java) ?: return@runCatching
            for (id in cm.cameraIdList) {
                val ch = cm.getCameraCharacteristics(id)
                add(out, ch)
                for (pid in ch.physicalCameraIds) runCatching { add(out, cm.getCameraCharacteristics(pid)) }
            }
        }
        val t = out.distinct()
        table = t
        return t
    }

    private fun add(out: MutableList<Pair<Float, Side>>, ch: CameraCharacteristics) {
        val side = when (ch.get(CameraCharacteristics.LENS_FACING)) {
            CameraCharacteristics.LENS_FACING_FRONT -> Side.FRONT
            CameraCharacteristics.LENS_FACING_BACK -> Side.BACK
            else -> return
        }
        ch.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)?.forEach { out += it to side }
    }
}
