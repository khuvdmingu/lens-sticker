package com.personal.lenssticker.check

import android.graphics.Bitmap
import java.nio.ByteBuffer
import kotlin.math.abs
import kotlin.math.max

/**
 * 밝기를 작은 칸(기본 32x24)으로 줄인 것.
 * - mean: 전체 밝기 (0~255)
 * - edge: 이웃 칸끼리 밝기 차이의 평균. 장면이 보이면 크고, 스티커로 덮이면 거의 0
 * - norm: 칸 밝기에서 평균을 뺀 것. 노출이 바뀌어도 모양 변화만 비교하려고
 */
class Grid(val cells: FloatArray, val w: Int, val h: Int) {
    val mean: Float = if (cells.isEmpty()) 0f else cells.sum() / cells.size
    val edge: Float
    val norm: FloatArray = FloatArray(cells.size) { cells[it] - mean }

    init {
        var sum = 0f
        var n = 0
        for (y in 0 until h) {
            for (x in 0 until w) {
                val c = cells[y * w + x]
                if (x + 1 < w) {
                    sum += abs(cells[y * w + x + 1] - c)
                    n++
                }
                if (y + 1 < h) {
                    sum += abs(cells[(y + 1) * w + x] - c)
                    n++
                }
            }
        }
        edge = if (n == 0) 0f else sum / n
    }
}

object LumaGrid {
    const val GW = 32
    const val GH = 24

    /** 카메라 YUV 의 Y 평면에서. 칸마다 4x4 쯤만 골라 읽어 가볍게 */
    fun fromY(buf: ByteBuffer, rowStride: Int, pixelStride: Int, width: Int, height: Int, gw: Int = GW, gh: Int = GH): Grid {
        val sums = FloatArray(gw * gh)
        val counts = IntArray(gw * gh)
        val step = max(1, minOf(width / (gw * 4), height / (gh * 4)))
        val limit = buf.limit()
        var y = 0
        while (y < height) {
            val cy = (y * gh / height).coerceAtMost(gh - 1)
            val row = y * rowStride
            var x = 0
            while (x < width) {
                val i = row + x * pixelStride
                if (i < limit) {
                    val cx = (x * gw / width).coerceAtMost(gw - 1)
                    val k = cy * gw + cx
                    sums[k] += (buf.get(i).toInt() and 0xFF).toFloat()
                    counts[k]++
                }
                x += step
            }
            y += step
        }
        for (k in sums.indices) sums[k] = if (counts[k] > 0) sums[k] / counts[k] else 0f
        return Grid(sums, gw, gh)
    }

    /** 썸네일 그림에서 (까만 사진 거르기) */
    fun fromBitmap(src: Bitmap, gw: Int = 16, gh: Int = 12): Grid {
        val b = if (src.config == Bitmap.Config.HARDWARE) src.copy(Bitmap.Config.ARGB_8888, false) else src
        val w = b.width
        val h = b.height
        val px = IntArray(w * h)
        b.getPixels(px, 0, w, 0, 0, w, h)
        val sums = FloatArray(gw * gh)
        val counts = IntArray(gw * gh)
        for (y in 0 until h) {
            val cy = (y * gh / h).coerceAtMost(gh - 1)
            for (x in 0 until w) {
                val c = px[y * w + x]
                val r = (c shr 16) and 0xFF
                val g = (c shr 8) and 0xFF
                val bl = c and 0xFF
                val k = cy * gw + (x * gw / w).coerceAtMost(gw - 1)
                sums[k] += 0.299f * r + 0.587f * g + 0.114f * bl
                counts[k]++
            }
        }
        if (b !== src) b.recycle()
        for (k in sums.indices) sums[k] = if (counts[k] > 0) sums[k] / counts[k] else 0f
        return Grid(sums, gw, gh)
    }

    /** 두 칸 모양의 평균 차이 */
    fun diff(a: FloatArray, b: FloatArray): Float {
        if (a.size != b.size || a.isEmpty()) return 0f
        var s = 0f
        for (i in a.indices) s += abs(a[i] - b[i])
        return s / a.size
    }
}
