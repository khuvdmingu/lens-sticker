package com.personal.lenssticker.data

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime

/** 하루 안의 시간대. 자정부터 센 분이고 [to] 는 들어가지 않는다. 밤 12시는 1440 */
data class Span(val from: Int, val to: Int) {
    val ok: Boolean get() = from in 0..1439 && to in (from + 1)..1440

    operator fun contains(min: Int): Boolean = min in from until to

    /** '오전 5시에서 낮 12시' */
    fun text(): String = if (from == 0 && to == 1440) "하루 종일" else "${Plan.clock(from)}에서 ${Plan.clock(to)}"
}

/**
 * 언제, 어느 장소를 보나. 요일과 시간대는 전체 설정([Snap.days], [Snap.spans])이 있고 장소마다 따로 정할 수도 있다.
 * 따로 정한 장소는 전체 설정 대신 자기 것만 따른다. 토요일과 일요일은 늘 끈다.
 *
 * 켜진 장소들의 시간대를 합친 한 덩어리를 '차례'라고 부른다 (아침, 점심처럼). 단계 알림은 차례마다 한 번씩 돈다.
 * 안드로이드 기능을 쓰지 않는 계산만 둔다 (PlanTest 가 빌드 때마다 확인한다).
 */
object Plan {
    /** 울타리와 정밀 위치는 이만큼 먼저 준비한다. 시스템 알람이 몇 분 늦어도 시작 시간을 놓치지 않게 */
    const val LEAD = 15

    const val SPAN_MAX = 4

    val WORKDAYS: List<DayOfWeek> = listOf(
        DayOfWeek.MONDAY,
        DayOfWeek.TUESDAY,
        DayOfWeek.WEDNESDAY,
        DayOfWeek.THURSDAY,
        DayOfWeek.FRIDAY,
    )

    private fun minute(t: LocalDateTime) = t.hour * 60 + t.minute

    /** 이 장소를 이 날 보는 시간대 (꺼 둔 장소, 주말, 고르지 않은 요일이면 없음) */
    fun spansOn(s: Snap, g: Gate, d: LocalDate): List<Span> = when {
        !g.on || d.dayOfWeek !in WORKDAYS -> emptyList()
        d.dayOfWeek !in g.days.ifEmpty { s.days } -> emptyList()
        else -> g.spans.ifEmpty { s.spans }
    }

    /** 지금 알릴 수 있는 장소 */
    fun live(s: Snap, now: LocalDateTime): List<Gate> {
        val m = minute(now)
        return s.gates.filter { g -> spansOn(s, g, now.toLocalDate()).any { m in it } }
    }

    /** 지금 울타리를 걸고 지켜볼 장소. 곧 시작할 곳도 [LEAD] 분 먼저 넣는다 (알리는 건 [live] 만) */
    fun watch(s: Snap, now: LocalDateTime): List<Gate> {
        val m = minute(now)
        return s.gates.filter { g -> spansOn(s, g, now.toLocalDate()).any { m >= it.from - LEAD && m < it.to } }
    }

    /** 이 날의 차례들. 겹치거나 [LEAD] 분 안에 이어지는 시간대는 하나로 본다 */
    fun rounds(s: Snap, d: LocalDate): List<Span> = merge(s.gates.flatMap { spansOn(s, it, d) })

    fun merge(spans: List<Span>): List<Span> {
        val out = mutableListOf<Span>()
        spans.filter { it.ok }.sortedBy { it.from }.forEach { x ->
            val last = out.lastOrNull()
            if (last != null && x.from - last.to <= LEAD) {
                out[out.lastIndex] = Span(last.from, maxOf(last.to, x.to))
            } else {
                out += x
            }
        }
        return out
    }

    /** 지금 도는 차례, 아니면 오늘 마지막으로 돈 차례 */
    private fun roundAt(s: Snap, now: LocalDateTime): Span? {
        val m = minute(now)
        return rounds(s, now.toLocalDate()).lastOrNull { it.from - LEAD <= m }
    }

    /** 차례 이름표. 오늘 알린 단계와 '다 알렸어요'를 이것으로 적어서, 다음 차례에는 처음부터 다시 알린다 */
    fun roundKey(s: Snap, now: LocalDateTime): String = "${now.toLocalDate()}@${roundAt(s, now)?.from ?: "-"}"

    /**
     * 시간대나 장소를 바꿔서 지금 차례 이름표가 바뀌었을 때, 같은 때를 가리키면 새 이름표를 준다 (아니면 null).
     * 차례 이름표는 시작 분으로 만들어서, 9시 반에 '5시에서 12시'를 '6시에서 10시'로 바꾸면 이미 끝난 차례가
     * 새 차례로 보여 처음부터 다시 울렸다. 바꾸기 전과 뒤의 차례가 겹치면 같은 차례로 보고 기록을 옮긴다.
     */
    fun carry(before: Snap, after: Snap, now: LocalDateTime): String? {
        val old = roundAt(before, now) ?: return null
        val new = roundAt(after, now) ?: return null
        val key = roundKey(after, now)
        if (key == roundKey(before, now)) return null
        return if (old.from < new.to && new.from < old.to) key else null
    }

    /** 이번 차례에서 마지막으로 알릴 단계. 시간이 이미 끝난 장소는 기다리지 않는다 */
    fun finalKind(s: Snap, now: LocalDateTime): Kind? {
        val r = roundAt(s, now) ?: return null
        val m = minute(now)
        return s.gates
            .filter { g -> spansOn(s, g, now.toLocalDate()).any { it.to > m && it.from < r.to && it.to > r.from } }
            .maxByOrNull { it.kind.ordinal }?.kind
    }

    /** 다음에 깨어나 울타리를 맞출 때: 장소마다 시작([LEAD] 분 먼저)과 끝 */
    fun nextBoundary(s: Snap, now: LocalDateTime): LocalDateTime {
        for (i in 0..8) {
            val d = now.toLocalDate().plusDays(i.toLong())
            val day = d.atStartOfDay()
            s.gates.flatMap { spansOn(s, it, d) }
                .flatMap { listOf(maxOf(0, it.from - LEAD), it.to) }
                .map { day.plusMinutes(it.toLong()) }
                .filter { it.isAfter(now) }
                .minOrNull()?.let { return it }
        }
        return now.plusDays(1)
    }

    /** 다음 차례가 시작하는 때. [skipToday] 면 내일부터 찾는다. 알림이 올 시간이 아예 없으면 null */
    fun nextOpen(s: Snap, now: LocalDateTime, skipToday: Boolean): LocalDateTime? {
        for (i in (if (skipToday) 1 else 0)..8) {
            val d = now.toLocalDate().plusDays(i.toLong())
            rounds(s, d).map { d.atStartOfDay().plusMinutes(it.from.toLong()) }.firstOrNull { it.isAfter(now) }?.let { return it }
        }
        return null
    }

    /**
     * 들어온 장소들([hits], 가까운 순서) 가운데 이번에 알릴 곳. 이미 지나온 단계는 다시 알리지 않고,
     * 같은 단계에 장소가 여럿이면 아직 안 알린 곳만 알린다.
     */
    fun pick(hits: List<Gate>, doneKinds: Set<Kind>, doneSpots: Set<String>): Gate? {
        val reached = doneKinds.maxOfOrNull { it.ordinal } ?: -1
        return hits
            .filter { it.kind.ordinal > reached || (it.kind.ordinal == reached && it.id !in doneSpots) }
            .maxByOrNull { it.kind.ordinal }
    }

    /** '시간대 더하기'를 눌렀을 때 넣을 한 시간. 뒤에 자리가 없으면 앞에서 찾고, 없으면 null */
    fun suggest(spans: List<Span>): Span? {
        if (spans.size >= SPAN_MAX) return null
        val all = merge(spans)
        val last = all.lastOrNull() ?: return Span(300, 720)
        val from = (last.to + 60 + 29) / 30 * 30
        if (from + 60 <= 1440) return Span(from, from + 60)
        val first = all.first()
        return if (first.from >= 120) Span(first.from - 120, first.from - 60) else null
    }

    // ---- 글 ----

    /** '오전 5시', '오후 1시 30분', '낮 12시', '밤 12시' */
    fun clock(min: Int): String {
        val h = (min / 60) % 24
        val m = min % 60
        return "${part(h)} ${hour12(h)}시" + if (m > 0) " ${m}분" else ""
    }

    /** 단추에 쓰는 짧은 꼴: '오전 5:00' */
    fun clockShort(min: Int): String {
        val h = (min / 60) % 24
        return "${part(h)} ${hour12(h)}:${(min % 60).toString().padStart(2, '0')}"
    }

    private fun hour12(h: Int) = if (h % 12 == 0) 12 else h % 12

    private fun part(h: Int) = when {
        h == 0 -> "밤"
        h < 12 -> "오전"
        h == 12 -> "낮"
        else -> "오후"
    }

    fun dayShort(d: DayOfWeek): String = "월화수목금토일"[d.value - 1].toString()

    /** '평일' 또는 '월, 수, 금' */
    fun daysText(days: Set<DayOfWeek>): String =
        if (days.containsAll(WORKDAYS)) "평일" else WORKDAYS.filter { it in days }.joinToString(", ") { dayShort(it) }

    /** '평일 오전 5시에서 낮 12시' */
    fun text(days: Set<DayOfWeek>, spans: List<Span>): String =
        "${daysText(days)} ${spans.joinToString(", ") { it.text() }}"

    /** 이 장소만의 시간. 전체 설정을 따르면 null */
    fun ownText(s: Snap, g: Gate): String? =
        if (g.days.isEmpty() && g.spans.isEmpty()) null else text(g.days.ifEmpty { s.days }, g.spans.ifEmpty { s.spans })

    // ---- 저장하는 꼴 ----

    fun encodeDays(days: Set<DayOfWeek>): String = days.sorted().joinToString(",") { it.value.toString() }

    /** 월요일 1 에서 금요일 5 까지만 읽는다 */
    fun decodeDays(s: String): Set<DayOfWeek> =
        s.split(',').mapNotNull { it.trim().toIntOrNull() }.filter { it in 1..5 }.map { DayOfWeek.of(it) }.toSet()

    fun encodeSpans(spans: List<Span>): String = spans.joinToString(";") { "${it.from}-${it.to}" }

    fun decodeSpans(s: String): List<Span> = s.split(';').mapNotNull { part ->
        val p = part.split('-').mapNotNull { it.trim().toIntOrNull() }
        if (p.size == 2) Span(p[0], p[1]).takeIf { it.ok } else null
    }.sortedBy { it.from }.take(SPAN_MAX)
}
