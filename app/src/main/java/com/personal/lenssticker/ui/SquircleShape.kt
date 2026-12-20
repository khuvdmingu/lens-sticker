package com.personal.lenssticker.ui

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * Figma "corner smoothing" 알고리즘 기반 스쿼클.
 * smoothing 0.6 = Figma의 iOS 프리셋(애플 continuous corner 근사).
 * 각 코너 = 베지어(직선→곡률 서서히 증가) + 원호 + 베지어. 곡률이 끊기지 않아 일반 라운드보다 매끈함.
 */
class SquircleShape(
    private val radius: Dp,
    private val smoothing: Float = 0.6f,
) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val r = with(density) { radius.toPx() }
        return Outline.Generic(squirclePath(size.width, size.height, r, smoothing))
    }

    override fun equals(other: Any?): Boolean =
        other is SquircleShape && other.radius == radius && other.smoothing == smoothing

    override fun hashCode(): Int = 31 * radius.hashCode() + smoothing.hashCode()
}

private fun rad(deg: Float): Float = (deg * Math.PI / 180.0).toFloat()

fun squirclePath(w: Float, h: Float, radius: Float, smoothing: Float, path: Path = Path()): Path {
    path.reset()
    if (w <= 0f || h <= 0f) return path
    val budget = min(w, h) / 2f
    val r = radius.coerceIn(0f, budget)
    if (r < 0.5f) {
        path.addRect(Rect(0f, 0f, w, h))
        return path
    }

    // 예산(짧은 변의 절반)을 넘지 않도록 smoothing을 줄임 (Figma preserveSmoothing=false 동작)
    var s = smoothing.coerceIn(0f, 1f)
    var p = (1f + s) * r
    s = min(s, budget / r - 1f).coerceAtLeast(0f)
    p = min(p, budget)

    val arcMeasure = 90f * (1f - s)
    val arcLen = sin(rad(arcMeasure / 2f)) * r * sqrt(2f)
    val alpha = (90f - arcMeasure) / 2f
    val p3ToP4 = r * tan(rad(alpha / 2f))
    val beta = 45f * s
    val c = p3ToP4 * cos(rad(beta))
    val d = c * tan(rad(beta))
    val b = (p - arcLen - c - d) / 3f
    val a = 2f * b
    val abc = a + b + c

    path.moveTo(p, 0f)
    path.lineTo(w - p, 0f)
    // top-right
    path.relativeCubicTo(a, 0f, a + b, 0f, abc, d)
    path.arcTo(Rect(w - 2f * r, 0f, w, 2f * r), -90f + alpha, arcMeasure, false)
    path.relativeCubicTo(d, c, d, b + c, d, abc)
    path.lineTo(w, h - p)
    // bottom-right
    path.relativeCubicTo(0f, a, 0f, a + b, -d, abc)
    path.arcTo(Rect(w - 2f * r, h - 2f * r, w, h), alpha, arcMeasure, false)
    path.relativeCubicTo(-c, d, -(b + c), d, -abc, d)
    path.lineTo(p, h)
    // bottom-left
    path.relativeCubicTo(-a, 0f, -(a + b), 0f, -abc, -d)
    path.arcTo(Rect(0f, h - 2f * r, 2f * r, h), 90f + alpha, arcMeasure, false)
    path.relativeCubicTo(-d, -c, -d, -(b + c), -d, -abc)
    path.lineTo(0f, p)
    // top-left
    path.relativeCubicTo(0f, -a, 0f, -(a + b), d, -abc)
    path.arcTo(Rect(0f, 0f, 2f * r, 2f * r), 180f + alpha, arcMeasure, false)
    path.relativeCubicTo(c, -d, b + c, -d, abc, -d)
    path.close()
    return path
}
