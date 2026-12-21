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
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.personal.lenssticker.data.Gate
import com.personal.lenssticker.data.Kind
import com.personal.lenssticker.place.GatePlace
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** 지점 종류마다 색 */
fun kindColor(k: Kind): Color = when (k) {
    Kind.EARLY, Kind.ENTRY -> Ink.Warn
    Kind.FOOD -> Ink.Good
    Kind.TOWER -> Ink.Primary
    Kind.GATE -> Ink.Danger
}

/** 홈 목록과 지도의 번호 차례: 종류 차례, 같은 종류는 넣은 차례 */
fun routeOrder(spots: List<Gate>): List<Gate> = spots.sortedBy { it.kind.ordinal }

/** 지도 점과 같은 번호 동그라미 (홈 장소 목록에 쓴다) */
@Composable
fun NumBadge(n: Int, color: Color, modifier: Modifier = Modifier) {
    Box(modifier.size(22.dp).clip(CircleShape).background(color), contentAlignment = Alignment.Center) {
        Txt("$n", Type.Meta.copy(fontSize = 11.sp, lineHeight = 13.sp, fontWeight = FontWeight.Bold), color = Ink.OnPrimary, maxLines = 1)
    }
}

private const val MAX_ZOOM = 40f

/**
 * 위도, 경도를 그림 위 자리(px)로. 확대 전 바탕 배율은 고른 지점과 반경이 꼭 맞게 들어가는 크기.
 * [inside] 면 회사 안 지점(입구부터)만 맞춘다.
 */
private class Frame(spots: List<Gate>, alertM: Int, me: Location?, inside: Boolean, val w: Float, val h: Float, pad: Float) {
    private val lat0: Double
    private val lng0: Double
    private val kx: Double
    private val ky = 110_540.0
    val scale: Float
    private val cx: Float
    private val cy: Float

    init {
        val focus = if (inside) spots.filter { it.kind != Kind.EARLY }.ifEmpty { spots } else spots
        lat0 = focus.map { it.lat }.average()
        lng0 = focus.map { it.lng }.average()
        kx = 111_320.0 * cos(Math.toRadians(lat0))
        var minX = Float.MAX_VALUE
        var maxX = -Float.MAX_VALUE
        var minY = Float.MAX_VALUE
        var maxY = -Float.MAX_VALUE
        fun take(o: Offset, r: Float) {
            minX = min(minX, o.x - r); maxX = max(maxX, o.x + r)
            minY = min(minY, o.y - r); maxY = max(maxY, o.y + r)
        }
        focus.forEach { take(meters(it.lat, it.lng), it.radius(alertM).toFloat()) }
        // 가까이 있으면 내 위치도 들어오게
        val meM = me?.let { meters(it.latitude, it.longitude) }
        if (meM != null && meM.x in (minX - 800f)..(maxX + 800f) && meM.y in (minY - 800f)..(maxY + 800f)) take(meM, 20f)
        val spanX = max(maxX - minX, 120f)
        val spanY = max(maxY - minY, 120f)
        scale = min((w - 2 * pad) / spanX, (h - 2 * pad) / spanY)
        cx = (minX + maxX) / 2f
        cy = (minY + maxY) / 2f
    }

    fun meters(lat: Double, lng: Double) = Offset(((lng - lng0) * kx).toFloat(), (-(lat - lat0) * ky).toFloat())

    fun base(lat: Double, lng: Double): Offset {
        val m = meters(lat, lng)
        return Offset(w / 2f + (m.x - cx) * scale, h / 2f + (m.y - cy) * scale)
    }
}

/** 지도 위 점 하나. [real] 은 진짜 자리, [at] 은 겹쳐서 옆으로 벌려 놓은 자리 */
private class Mark(val g: Gate, val n: Int, val real: Offset, var at: Offset)

/** 경로 선 하나. [maybe] 는 들른 날만 지나는 길 (밥) */
private class Link(val a: Gate, val b: Gate, val maybe: Boolean)

/**
 * 경로 선: 미리, 입구, 타워, 게이트를 차례로 잇는다. 같은 단계에 여러 곳이면(타워 A, B) 앞 단계의 가장 가까운 곳에서 하나씩.
 * 밥은 점선으로 앞 단계에서 들렀다가 다음 단계로.
 */
private fun links(order: List<Gate>): List<Link> {
    val on = order.filter { it.on }
    val main = listOf(Kind.EARLY, Kind.ENTRY, Kind.TOWER, Kind.GATE).map { k -> on.filter { it.kind == k } }.filter { it.isNotEmpty() }
    fun nearest(from: Gate, list: List<Gate>) = list.minBy { GatePlace.distance(from.lat, from.lng, it.lat, it.lng) }
    val out = mutableListOf<Link>()
    for (i in 1 until main.size) main[i].forEach { b -> out += Link(nearest(b, main[i - 1]), b, false) }
    val before = main.lastOrNull { it.first().kind.ordinal < Kind.FOOD.ordinal }
    val after = main.firstOrNull { it.first().kind.ordinal > Kind.FOOD.ordinal }
    on.filter { it.kind == Kind.FOOD }.forEach { f ->
        before?.let { out += Link(nearest(f, it), f, true) }
        after?.let { out += Link(f, nearest(f, it), true) }
    }
    return out
}

/**
 * 경로 그림 지도. 인터넷을 쓰지 않으니 지도 타일 없이 지점, 알리는 반경, 경로 선, 내 위치만 위에서 본 그대로 그린다.
 * 위가 북쪽. 두 손가락으로 벌리거나 두 번 누르거나 ＋ 로 키우고, 키운 뒤에는 한 손가락으로 옮긴다.
 * 너무 가까워 겹치는 점은 둘레로 벌려 놓고 진짜 자리까지 가는 선을 긋는다. 점을 누르면 이름과 반경이 보인다.
 * 진짜 지도는 [openInMaps] 로 지도 앱에서 본다.
 */
@Composable
fun RouteMap(spots: List<Gate>, alertM: Int, me: Location?, inside: Boolean, modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    val tm = rememberTextMeasurer()
    val d = LocalDensity.current.density
    val labelStyle = TextStyle(color = Ink.Text, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
    val numStyle = TextStyle(color = Ink.OnPrimary, fontSize = 11.sp, fontWeight = FontWeight.Bold)
    val metaStyle = TextStyle(color = Ink.TextSoft, fontSize = 11.sp)
    val order = remember(spots) { routeOrder(spots) }
    val lines = remember(order) { links(order) }
    var zoom by remember { mutableFloatStateOf(1f) }
    var pan by remember { mutableStateOf(Offset.Zero) }
    var picked by remember { mutableStateOf<String?>(null) }
    var box by remember { mutableStateOf(IntSize.Zero) }
    LaunchedEffect(inside, order) {
        zoom = 1f
        pan = Offset.Zero
    }

    val frame = remember(order, alertM, me, inside, box) {
        if (box.width == 0 || order.isEmpty()) null else Frame(order, alertM, me, inside, box.width.toFloat(), box.height.toFloat(), 32 * d)
    }
    val center = Offset(box.width / 2f, box.height / 2f)
    fun screen(o: Offset) = center + (o - center) * zoom + pan

    // 점 자리: 확대한 자리에서 너무 가까운 것끼리 묶어 둘레로 벌린다
    val marks: List<Mark> = if (frame == null) emptyList() else {
        val list = order.mapIndexed { i, g -> screen(frame.base(g.lat, g.lng)).let { p -> Mark(g, i + 1, p, p) } }
        val groups = mutableListOf<MutableList<Mark>>()
        list.forEach { m ->
            val grp = groups.firstOrNull { gr -> gr.any { (it.real - m.real).getDistance() < 24 * d } }
            if (grp != null) grp += m else groups += mutableListOf(m)
        }
        groups.filter { it.size > 1 }.forEach { gr ->
            val c = gr.fold(Offset.Zero) { acc, m -> acc + m.real } / gr.size.toFloat()
            val r = (18 + 5 * (gr.size - 2)) * d
            gr.forEachIndexed { i, m ->
                val a = -PI / 2 + 2 * PI * i / gr.size
                m.at = c + Offset((cos(a) * r).toFloat(), (sin(a) * r).toFloat())
            }
        }
        list
    }
    val spread = marks.any { it.at != it.real }
    // 손가락 처리는 처음 한 번만 만들어지니, 바뀌는 값은 늘 지금 것을 읽게 한다
    val marksNow by rememberUpdatedState(marks)

    /** [g] 자리를 그대로 두고 [factor] 배 키운다 (1 아래면 줄인다). 1배로 돌아오면 가운데로 */
    fun zoomAt(g: Offset, factor: Float) {
        val c = Offset(box.width / 2f, box.height / 2f)
        val nz = (zoom * factor).coerceIn(1f, MAX_ZOOM)
        val k = nz / zoom
        pan = if (nz <= 1f) Offset.Zero else (pan + c - g) * k + g - c
        zoom = nz
    }

    Column(modifier.fillMaxWidth()) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(300.dp)
                .clip(RoundedCornerShape(20.dp))
                .background(Ink.Muted),
        ) {
            Canvas(
                Modifier
                    .matchParentSize()
                    .onSizeChanged { box = it }
                    // 두 손가락은 늘 확대와 옮기기. 한 손가락은 키운 뒤에만 옮기기 (안 키웠으면 화면이 내려가게 둔다)
                    .pointerInput(Unit) {
                        awaitEachGesture {
                            awaitFirstDown(requireUnconsumed = false)
                            do {
                                val ev = awaitPointerEvent()
                                val fingers = ev.changes.count { it.pressed }
                                if (fingers >= 2 || zoom > 1.01f) {
                                    val zc = ev.calculateZoom()
                                    val pc = ev.calculatePan()
                                    val g = ev.calculateCentroid(useCurrent = false)
                                    if (g.isSpecified && (zc != 1f || pc != Offset.Zero)) {
                                        zoomAt(g, zc)
                                        if (zoom > 1f) pan += pc
                                        ev.changes.forEach { if (it.positionChanged()) it.consume() }
                                    }
                                }
                            } while (ev.changes.any { it.pressed })
                        }
                    }
                    .pointerInput(Unit) {
                        detectTapGestures(
                            onDoubleTap = { p -> zoomAt(p, 2f) },
                            onTap = { p ->
                                val hit = marksNow.minByOrNull { (it.at - p).getDistance() }?.takeIf { (it.at - p).getDistance() <= 28 * d }
                                picked = if (hit == null || hit.g.id == picked) null else hit.g.id
                            },
                        )
                    },
            ) {
                if (frame == null) return@Canvas
                val scale = frame.scale * zoom
                val byId = marks.associateBy { it.g.id }

                // 반경 원
                marks.forEach { m ->
                    val col = if (m.g.on) kindColor(m.g.kind) else Ink.TextFaint
                    val r = m.g.radius(alertM) * scale
                    val sel = m.g.id == picked
                    drawCircle(col.copy(alpha = if (sel) 0.2f else 0.08f), r, m.real)
                    drawCircle(col.copy(alpha = if (sel) 0.9f else 0.45f), r, m.real, style = Stroke((if (sel) 2f else 1f) * d))
                }
                // 경로 선 (진짜 자리끼리)
                lines.forEach { l ->
                    val a = byId[l.a.id]?.real ?: return@forEach
                    val b = byId[l.b.id]?.real ?: return@forEach
                    arrowLine(a, b, Ink.Text.copy(alpha = if (l.maybe) 0.45f else 0.7f), l.maybe, d)
                }
                // 벌려 놓은 점은 진짜 자리에 작은 점을 두고 선으로 잇는다
                marks.filter { it.at != it.real }.forEach { m ->
                    val col = if (m.g.on) kindColor(m.g.kind) else Ink.TextFaint
                    drawLine(col.copy(alpha = 0.8f), m.real, m.at, strokeWidth = 1.5f * d)
                    drawCircle(col, 3f * d, m.real)
                }
                // 번호 점
                val pr = 11f * d
                marks.forEach { m ->
                    val col = if (m.g.on) kindColor(m.g.kind) else Ink.TextFaint
                    val sel = m.g.id == picked
                    drawCircle(if (sel) Ink.Text else Ink.Bg, pr + 2f * d, m.at)
                    drawCircle(col, pr, m.at)
                    val t = tm.measure("${m.n}", numStyle)
                    drawText(t, topLeft = m.at - Offset(t.size.width / 2f, t.size.height / 2f))
                }
                // 이름: 고른 곳, 안쪽 단계부터 빈 자리(오른쪽, 왼쪽, 위, 아래)에 둔다. 자리가 없으면 번호만
                val taken = marks.map { Rect(it.at - Offset(pr, pr), Size(2 * pr, 2 * pr)) }.toMutableList()
                val padH = 6f * d
                val padV = 3f * d
                marks.sortedWith(compareByDescending<Mark> { it.g.id == picked }.thenByDescending { it.g.kind.ordinal }).forEach { m ->
                    val sel = m.g.id == picked
                    val t = tm.measure("${m.g.kind.emoji} ${m.g.name}", if (m.g.on) labelStyle else labelStyle.copy(color = Ink.TextFaint))
                    val lw = t.size.width + 2 * padH
                    val lh = t.size.height + 2 * padV
                    val gap = pr + 4f * d
                    val cands = listOf(
                        Offset(m.at.x + gap, m.at.y - lh / 2f),
                        Offset(m.at.x - gap - lw, m.at.y - lh / 2f),
                        Offset(m.at.x - lw / 2f, m.at.y - gap - lh),
                        Offset(m.at.x - lw / 2f, m.at.y + gap),
                    )
                    fun fits(tl: Offset) = tl.x >= 0f && tl.y >= 0f && tl.x + lw <= size.width && tl.y + lh <= size.height
                    val free = cands.firstOrNull { tl -> fits(tl) && taken.none { it.overlaps(Rect(tl, Size(lw, lh))) } }
                    val tl = free ?: if (sel) {
                        Offset(cands[0].x.coerceIn(0f, max(0f, size.width - lw)), cands[0].y.coerceIn(0f, max(0f, size.height - lh)))
                    } else {
                        null
                    }
                    if (tl != null) {
                        taken += Rect(tl, Size(lw, lh))
                        drawRoundRect(Ink.Bg.copy(alpha = if (sel) 0.94f else 0.72f), tl, Size(lw, lh), CornerRadius(6f * d))
                        if (sel) drawRoundRect(kindColor(m.g.kind), tl, Size(lw, lh), CornerRadius(6f * d), style = Stroke(1.5f * d))
                        drawText(t, topLeft = tl + Offset(padH, padV))
                    }
                }
                // 내 위치
                var note: String? = if (spread && zoom <= 1.01f) "겹친 곳은 벌려 놓았어요. 벌리면 커져요" else null
                if (me != null) {
                    val c = screen(frame.base(me.latitude, me.longitude))
                    if (c.x in 0f..size.width && c.y in 0f..size.height) {
                        val acc = (if (me.hasAccuracy()) me.accuracy else 0f) * scale
                        if (acc > 6f * d) drawCircle(Color(0xFF4FC3F7).copy(alpha = 0.18f), acc, c)
                        drawCircle(Color.White, 7f * d, c)
                        drawCircle(Color(0xFF4FC3F7), 5f * d, c)
                    } else {
                        note = "📍 내 위치는 이 그림 밖이에요"
                    }
                }
                note?.let { drawText(tm.measure(it, metaStyle), topLeft = Offset(12f * d, 10f * d)) }
                // 북쪽 표시와 거리 막대
                drawText(tm.measure("북 ↑", metaStyle), topLeft = Offset(size.width - 44f * d, 10f * d))
                val want = size.width * 0.25f / scale
                val bar = listOf(5, 10, 20, 50, 100, 200, 500, 1000, 2000).lastOrNull { it <= want } ?: 5
                val y = size.height - 14f * d
                val x0 = 12f * d
                drawLine(Ink.TextSoft, Offset(x0, y), Offset(x0 + bar * scale, y), strokeWidth = 2f * d)
                val barText = if (bar >= 1000) "${bar / 1000}km" else "${bar}m"
                drawText(tm.measure(barText, metaStyle), topLeft = Offset(x0, y - 18f * d))
            }
            Column(
                Modifier.align(Alignment.BottomEnd).padding(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                horizontalAlignment = Alignment.End,
            ) {
                if (zoom > 1.01f) MapButton("맞춤", wide = true) { zoomAt(center, 0f) }
                MapButton("＋") { zoomAt(center, 2f) }
                MapButton("－") { zoomAt(center, 0.5f) }
            }
        }
        val pick = order.firstOrNull { it.id == picked }
        if (pick != null) {
            VGap(8.dp)
            Row(verticalAlignment = Alignment.CenterVertically) {
                NumBadge(order.indexOf(pick) + 1, if (pick.on) kindColor(pick.kind) else Ink.TextFaint)
                HGap(8.dp)
                Column(Modifier.weight(1f)) {
                    Txt("${pick.kind.emoji} ${pick.name}", Type.Label)
                    val wifi = if (pick.wifi.isNotEmpty()) ", 와이파이 ${pick.wifi.size}개" else ""
                    val off = if (pick.on) "" else ", 꺼 둠"
                    Txt("${pick.kind.label}, 반경 ${pick.radius(alertM)}m$wifi$off", Type.Meta)
                }
                LinkButton("지도 앱") { openInMaps(ctx, pick) }
            }
        }
    }
}

/** 지도 위 작은 단추 */
@Composable
private fun MapButton(label: String, wide: Boolean = false, onClick: () -> Unit) {
    Box(
        (if (wide) Modifier.height(36.dp) else Modifier.size(36.dp))
            .clip(CircleShape)
            .background(Ink.Card.copy(alpha = 0.92f))
            .press(onClick = onClick)
            .padding(horizontal = if (wide) 12.dp else 0.dp),
        contentAlignment = Alignment.Center,
    ) {
        Txt(label, Type.Label, maxLines = 1)
    }
}

/** 선과 가운데 화살촉 (a 에서 b 로). 점선이면 들른 날만 지나는 길 */
private fun DrawScope.arrowLine(a: Offset, b: Offset, color: Color, dashed: Boolean, d: Float) {
    drawLine(
        color,
        a,
        b,
        strokeWidth = 2f * d,
        cap = StrokeCap.Round,
        pathEffect = if (dashed) PathEffect.dashPathEffect(floatArrayOf(6f * d, 5f * d)) else null,
    )
    val v = b - a
    val len = v.getDistance()
    if (len < 36f * d) return
    val u = v / len
    val n = Offset(-u.y, u.x)
    val mid = a + v / 2f
    val tip = mid + u * (5f * d)
    val back = mid - u * (4f * d)
    val w = 4.5f * d
    val path = Path().apply {
        moveTo(tip.x, tip.y)
        lineTo(back.x + n.x * w, back.y + n.y * w)
        lineTo(back.x - n.x * w, back.y - n.y * w)
        close()
    }
    drawPath(path, color)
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
