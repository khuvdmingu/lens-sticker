package com.personal.lenssticker.ui

import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.location.Location
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.personal.lenssticker.data.Gate
import com.personal.lenssticker.data.Kind
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min

/** 지점 종류마다 색 */
fun kindColor(k: Kind): Color = when (k) {
    Kind.EARLY, Kind.ENTRY -> Ink.Warn
    Kind.FOOD -> Ink.Good
    Kind.TOWER -> Ink.Primary
    Kind.GATE -> Ink.Danger
}

/**
 * 경로 그림 지도. 인터넷을 쓰지 않으니 지도 타일 없이 지점, 알리는 반경, 내 위치만 위에서 본 그대로 그린다.
 * 위가 북쪽. 진짜 지도는 [openInMaps] 로 지도 앱에서 본다.
 * [inside] 면 회사 안 지점(입구부터)만 크게 본다.
 */
@Composable
fun RouteMap(spots: List<Gate>, alertM: Int, me: Location?, inside: Boolean, modifier: Modifier = Modifier) {
    val tm = rememberTextMeasurer()
    val labelStyle = TextStyle(color = Ink.Text, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
    val metaStyle = TextStyle(color = Ink.TextSoft, fontSize = 11.sp)
    Canvas(
        modifier
            .fillMaxWidth()
            .height(260.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(Ink.Muted),
    ) {
        if (spots.isEmpty()) return@Canvas
        val focus = if (inside) spots.filter { it.kind != Kind.EARLY }.ifEmpty { spots } else spots
        val lat0 = focus.map { it.lat }.average()
        val lng0 = focus.map { it.lng }.average()
        val kx = 111_320.0 * cos(Math.toRadians(lat0))
        val ky = 110_540.0
        fun meters(lat: Double, lng: Double) = Offset(((lng - lng0) * kx).toFloat(), (-(lat - lat0) * ky).toFloat())

        // 보이는 범위: 고른 지점과 그 반경 (+ 가까이 있으면 내 위치)
        var minX = Float.MAX_VALUE
        var maxX = -Float.MAX_VALUE
        var minY = Float.MAX_VALUE
        var maxY = -Float.MAX_VALUE
        fun take(o: Offset, r: Float) {
            minX = min(minX, o.x - r); maxX = max(maxX, o.x + r)
            minY = min(minY, o.y - r); maxY = max(maxY, o.y + r)
        }
        focus.forEach { take(meters(it.lat, it.lng), it.radius(alertM).toFloat()) }
        val meM = me?.let { meters(it.latitude, it.longitude) }
        if (meM != null && meM.x in (minX - 800f)..(maxX + 800f) && meM.y in (minY - 800f)..(maxY + 800f)) take(meM, 20f)
        val spanX = max(maxX - minX, 120f)
        val spanY = max(maxY - minY, 120f)
        val pad = 28.dp.toPx()
        val scale = min((size.width - 2 * pad) / spanX, (size.height - 2 * pad) / spanY)
        val cx = (minX + maxX) / 2f
        val cy = (minY + maxY) / 2f
        fun px(o: Offset) = Offset(size.width / 2f + (o.x - cx) * scale, size.height / 2f + (o.y - cy) * scale)

        // 반경 원
        spots.forEach { g ->
            val c = px(meters(g.lat, g.lng))
            val r = g.radius(alertM) * scale
            val col = kindColor(g.kind)
            drawCircle(col.copy(alpha = 0.14f), r, c)
            drawCircle(col.copy(alpha = 0.5f), r, c, style = Stroke(1.dp.toPx()))
        }
        // 지점 점과 이름
        spots.forEach { g ->
            val c = px(meters(g.lat, g.lng))
            drawCircle(Ink.Bg, 7.dp.toPx(), c)
            drawCircle(kindColor(g.kind), 5.dp.toPx(), c)
            val text = "${g.kind.emoji} ${g.name}"
            val layout = tm.measure(text, labelStyle)
            val tl = Offset(
                (c.x + 9.dp.toPx()).coerceAtMost(size.width - layout.size.width - 4.dp.toPx()),
                (c.y - layout.size.height / 2f).coerceIn(4.dp.toPx(), size.height - layout.size.height - 4.dp.toPx()),
            )
            if (c.x in -40f..size.width + 40f && c.y in -40f..size.height + 40f) drawText(layout, topLeft = tl)
        }
        // 내 위치
        if (me != null && meM != null) {
            val c = px(meM)
            if (c.x in 0f..size.width && c.y in 0f..size.height) {
                val acc = (if (me.hasAccuracy()) me.accuracy else 0f) * scale
                if (acc > 6.dp.toPx()) drawCircle(Color(0xFF4FC3F7).copy(alpha = 0.18f), acc, c)
                drawCircle(Color.White, 7.dp.toPx(), c)
                drawCircle(Color(0xFF4FC3F7), 5.dp.toPx(), c)
            } else {
                drawText(tm.measure("📍 내 위치는 이 그림 밖이에요", metaStyle), topLeft = Offset(12.dp.toPx(), 10.dp.toPx()))
            }
        }
        // 북쪽 표시와 거리 막대
        drawText(tm.measure("북 ↑", metaStyle), topLeft = Offset(size.width - 44.dp.toPx(), 10.dp.toPx()))
        val want = size.width * 0.25f / scale
        val bar = listOf(20, 50, 100, 200, 500, 1000, 2000).lastOrNull { it <= want } ?: 20
        val y = size.height - 14.dp.toPx()
        val x0 = 12.dp.toPx()
        drawLine(Ink.TextSoft, Offset(x0, y), Offset(x0 + bar * scale, y), strokeWidth = 2.dp.toPx())
        val barText = if (bar >= 1000) "${bar / 1000}km" else "${bar}m"
        drawText(tm.measure(barText, metaStyle), topLeft = Offset(x0, y - 18.dp.toPx()))
    }
}

/** 지도 앱(구글 지도 등)에서 이 지점을 핀으로 연다. 앱은 인터넷을 쓰지 않고 지도 앱에 넘기기만 한다 */
fun openInMaps(ctx: Context, g: Gate) {
    val q = "${g.lat},${g.lng}"
    val uri = Uri.parse("geo:$q?q=$q(${Uri.encode(g.name)})")
    try {
        ctx.startActivity(Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (e: ActivityNotFoundException) {
        Toast.makeText(ctx, "지도 앱이 없어요", Toast.LENGTH_SHORT).show()
    }
}

/** 지금 위치 한 번 (지도에 내 위치를 찍을 때만) */
@SuppressLint("MissingPermission")
fun currentFix(ctx: Context, onFix: (Location?) -> Unit) {
    try {
        LocationServices.getFusedLocationProviderClient(ctx)
            .getCurrentLocation(Priority.PRIORITY_HIGH_ACCURACY, null)
            .addOnSuccessListener { onFix(it) }
            .addOnFailureListener { onFix(null) }
    } catch (e: SecurityException) {
        onFix(null)
    }
}
