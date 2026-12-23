package com.personal.lenssticker

import com.personal.lenssticker.data.Ap
import com.personal.lenssticker.data.Gate
import com.personal.lenssticker.data.Kind
import com.personal.lenssticker.data.Plan
import com.personal.lenssticker.data.Snap
import com.personal.lenssticker.data.Span
import com.personal.lenssticker.data.Store
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDateTime

/** 요일, 시간대, 장소별 설정, 저장 꼴. 2026-12-21 은 월요일이다 */
class PlanTest {
    private fun g(name: String, kind: Kind, on: Boolean = true, days: Set<DayOfWeek> = emptySet(), spans: List<Span> = emptyList()) =
        Gate(name, 37.0, 127.0, 0f, emptyList(), 0L, kind, 0, on, days, spans)

    private fun at(day: Int, h: Int, m: Int = 0) = LocalDateTime.of(2026, 12, day, h, m)

    private val lunch = listOf(Span(690, 780))
    private val route = listOf(g("역", Kind.EARLY), g("타워", Kind.TOWER), g("게이트", Kind.GATE))
    private val base = Snap(armed = true, gates = route)

    @Test
    fun 기본은_평일_5시에서_12시() {
        assertEquals(0, Plan.live(base, at(21, 4, 59)).size)
        assertEquals(3, Plan.live(base, at(21, 5)).size)
        assertEquals(3, Plan.live(base, at(21, 11, 59)).size)
        assertEquals(0, Plan.live(base, at(21, 12)).size)
        // 토, 일은 늘 끔
        assertEquals(0, Plan.live(base, at(26, 8)).size)
        assertEquals(0, Plan.live(base, at(27, 8)).size)
    }

    @Test
    fun 준비는_15분_먼저() {
        assertEquals(0, Plan.watch(base, at(21, 4, 44)).size)
        assertEquals(3, Plan.watch(base, at(21, 4, 45)).size)
        assertEquals(0, Plan.watch(base, at(21, 12)).size)
    }

    @Test
    fun 장소만의_요일과_시간() {
        val s = base.copy(gates = route + g("식당", Kind.FOOD, days = setOf(DayOfWeek.MONDAY), spans = lunch))
        assertEquals(listOf("식당"), Plan.live(s, at(21, 12, 30)).map { it.name })
        assertEquals(0, Plan.live(s, at(22, 12, 30)).size)
        // 따로 정한 장소는 전체 시간을 따르지 않는다
        assertTrue(Plan.live(s, at(21, 8)).none { it.name == "식당" })
    }

    @Test
    fun 끈_장소는_보지_않는다() {
        val s = base.copy(gates = listOf(g("역", Kind.EARLY, on = false), g("게이트", Kind.GATE)))
        assertEquals(listOf("게이트"), Plan.live(s, at(21, 8)).map { it.name })
        assertEquals(0, Plan.live(base.copy(gates = route.map { it.copy(on = false) }), at(21, 8)).size)
    }

    @Test
    fun 떨어진_시간대는_다른_차례() {
        val s = base.copy(spans = listOf(Span(300, 600), Span(720, 780)))
        assertEquals(2, Plan.rounds(s, at(21, 0).toLocalDate()).size)
        assertNotEquals(Plan.roundKey(s, at(21, 8)), Plan.roundKey(s, at(21, 12, 30)))
        // 쉬는 사이에는 앞 차례, 준비 시간부터는 다음 차례
        assertEquals(Plan.roundKey(s, at(21, 8)), Plan.roundKey(s, at(21, 11)))
        assertEquals(Plan.roundKey(s, at(21, 11, 45)), Plan.roundKey(s, at(21, 12, 30)))
        // 날이 바뀌면 다른 차례
        assertNotEquals(Plan.roundKey(s, at(21, 8)), Plan.roundKey(s, at(22, 8)))
    }

    @Test
    fun 이어진_시간대는_한_차례() {
        assertEquals(listOf(Span(300, 780)), Plan.merge(listOf(Span(610, 780), Span(300, 600))))
        assertEquals(2, Plan.merge(listOf(Span(300, 600), Span(616, 780))).size)
    }

    @Test
    fun 마지막_단계는_이번_차례에서만() {
        assertEquals(Kind.GATE, Plan.finalKind(base, at(21, 8)))
        val s = base.copy(gates = route + g("식당", Kind.FOOD, spans = listOf(Span(750, 810))))
        assertEquals(Kind.GATE, Plan.finalKind(s, at(21, 8)))
        assertEquals(Kind.FOOD, Plan.finalKind(s, at(21, 12, 40)))
        // 게이트 시간이 먼저 끝나면 남은 단계가 마지막
        val t = base.copy(gates = listOf(g("타워", Kind.TOWER), g("게이트", Kind.GATE, spans = listOf(Span(300, 480)))))
        assertEquals(Kind.GATE, Plan.finalKind(t, at(21, 7)))
        assertEquals(Kind.TOWER, Plan.finalKind(t, at(21, 9)))
        assertNull(Plan.finalKind(base, at(26, 8)))
    }

    @Test
    fun 시간을_바꿔도_끝난_차례는_그대로() {
        val now = at(21, 9, 30)
        // 5시에서 12시를 6시에서 10시로 바꾸면 같은 때라 새 이름표로 옮긴다
        val after = base.copy(spans = listOf(Span(360, 600)))
        assertNotEquals(Plan.roundKey(base, now), Plan.roundKey(after, now))
        assertEquals(Plan.roundKey(after, now), Plan.carry(base, after, now))
        // 이름표가 같으면 옮길 것이 없다
        assertNull(Plan.carry(base, base.copy(alertM = 90), now))
        // 아침 차례가 끝난 뒤 낮 시간대를 새로 더하면 다른 차례라 옮기지 않는다
        val noon = at(21, 12, 30)
        val lunchToo = base.copy(spans = listOf(Span(300, 720), Span(750, 840)))
        assertNull(Plan.carry(base, lunchToo, noon))
        // 시간대가 없는 날이면 옮기지 않는다
        assertNull(Plan.carry(base, base.copy(gates = emptyList()), now))
    }

    @Test
    fun 다음에_깨어날_때() {
        assertEquals(at(21, 4, 45), Plan.nextBoundary(base, at(21, 0)))
        assertEquals(at(21, 12), Plan.nextBoundary(base, at(21, 8)))
        assertEquals(at(22, 4, 45), Plan.nextBoundary(base, at(21, 12)))
        // 금요일 낮 다음은 월요일
        assertEquals(at(28, 4, 45), Plan.nextBoundary(base, at(25, 12)))
        val s = base.copy(gates = route + g("식당", Kind.FOOD, spans = listOf(Span(600, 780))))
        assertEquals(at(21, 9, 45), Plan.nextBoundary(s, at(21, 8)))
        // 하루 종일은 밤 12시에 끝난다
        assertEquals(at(22, 0), Plan.nextBoundary(base.copy(spans = listOf(Span(0, 1440))), at(21, 8)))
    }

    @Test
    fun 다음_알림이_시작하는_때() {
        assertEquals(at(21, 5), Plan.nextOpen(base, at(21, 0), false))
        assertEquals(at(22, 5), Plan.nextOpen(base, at(21, 0), true))
        assertEquals(at(28, 5), Plan.nextOpen(base, at(25, 13), false))
        assertEquals(at(23, 5), Plan.nextOpen(base.copy(days = setOf(DayOfWeek.WEDNESDAY)), at(21, 8), false))
        assertNull(Plan.nextOpen(base.copy(gates = emptyList()), at(21, 8), false))
    }

    @Test
    fun 알릴_장소_고르기() {
        val a = g("식당 1", Kind.FOOD)
        val b = g("식당 2", Kind.FOOD)
        val early = g("역", Kind.EARLY)
        val gate = g("게이트", Kind.GATE)
        assertEquals(a, Plan.pick(listOf(a), emptySet(), emptySet()))
        // 같은 단계의 다른 장소는 알리고, 이미 알린 장소는 조용히
        assertEquals(b, Plan.pick(listOf(a, b), setOf(Kind.FOOD), setOf(a.id)))
        assertNull(Plan.pick(listOf(a), setOf(Kind.FOOD), setOf(a.id)))
        // 지나온 단계는 다시 알리지 않는다
        assertNull(Plan.pick(listOf(early), setOf(Kind.EARLY, Kind.FOOD), setOf(a.id)))
        assertEquals(gate, Plan.pick(listOf(early, gate), emptySet(), emptySet()))
    }

    @Test
    fun 시간대_더하기는_겹치지_않는다() {
        assertEquals(Span(780, 840), Plan.suggest(listOf(Span(300, 720))))
        assertNull(Plan.suggest(listOf(Span(0, 1440))))
        val late = listOf(Span(600, 1440))
        val more = Plan.suggest(late)!!
        assertEquals(2, Plan.merge(late + more).size)
        assertNull(Plan.suggest(listOf(Span(0, 60), Span(120, 180), Span(240, 300), Span(360, 420))))
    }

    @Test
    fun 시간_글() {
        assertEquals("오전 5시", Plan.clock(300))
        assertEquals("낮 12시", Plan.clock(720))
        assertEquals("오후 1시 5분", Plan.clock(785))
        assertEquals("밤 12시", Plan.clock(1440))
        assertEquals("오전 5:00", Plan.clockShort(300))
        assertEquals("평일 오전 5시에서 낮 12시", Plan.text(base.days, base.spans))
        assertEquals("월, 수 하루 종일", Plan.text(setOf(DayOfWeek.WEDNESDAY, DayOfWeek.MONDAY), listOf(Span(0, 1440))))
        assertNull(Plan.ownText(base, route[0]))
        assertEquals("월 오전 5시에서 낮 12시", Plan.ownText(base, g("식당", Kind.FOOD, days = setOf(DayOfWeek.MONDAY))))
    }

    @Test
    fun 저장했다_읽어도_같다() {
        val spot = Gate("식당", 37.5, 127.5, 4f, listOf(Ap("aa:bb", -60)), 5L, Kind.FOOD, 70, false, setOf(DayOfWeek.MONDAY, DayOfWeek.FRIDAY), lunch)
        assertEquals(listOf(spot), Store.decodeGates(Store.encodeGates(listOf(spot))))
        assertEquals(listOf(Span(300, 600), Span(720, 780)), Plan.decodeSpans(Plan.encodeSpans(listOf(Span(300, 600), Span(720, 780)))))
        // 망가진 값은 버린다
        assertEquals(emptyList<Span>(), Plan.decodeSpans("x;700-600;5"))
        assertEquals(setOf(DayOfWeek.MONDAY), Plan.decodeDays("1,6,9,x"))
    }

    @Test
    fun 옛_저장값도_그대로_읽는다() {
        val old = """[{"n":"역","la":37.1,"ln":127.1,"a":0,"t":1,"k":"EARLY","r":150,"w":[]},{"n":"게이트","la":37.2,"ln":127.2,"a":3,"t":1,"k":"GATE","r":0,"w":[]}]"""
        val list = Store.decodeGates(old, setOf(Kind.EARLY))
        assertEquals(2, list.size)
        // 단계로 꺼 뒀던 설정은 그 장소가 꺼진 것으로 옮긴다
        assertEquals(listOf(false, true), list.map { it.on })
        assertTrue(list.all { it.days.isEmpty() && it.spans.isEmpty() })
        assertEquals(150, list[0].radiusM)
        assertEquals(listOf(Span(360, 600)), Store.oldWindow("EARLY"))
        assertEquals(listOf(Span(300, 720)), Store.oldWindow(null))
    }
}
