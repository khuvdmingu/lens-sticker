package com.personal.lenssticker.data

import android.content.Context
import androidx.core.app.NotificationManagerCompat
import com.personal.lenssticker.detect.PhotoScanner
import com.personal.lenssticker.place.GatePlace
import java.time.DayOfWeek
import java.time.LocalDateTime

/** 켜짐, 꺼짐을 한눈에. 앱 맨 위 배너와 홈 화면 위젯이 같은 것을 보여 준다 */
enum class LiveKind { OFF, ON, WATCHING, ALERT, PROBLEM }

/** [word] 크게 쓰는 한두 낱말, [title] 한 줄 설명, [sub] 다음에 일어날 일 */
data class Live(val kind: LiveKind, val emoji: String, val word: String, val title: String, val sub: String)

object LiveState {
    fun of(ctx: Context, s: Snap, watching: Boolean): Live {
        if (!s.armed) {
            val access = PhotoScanner.access(ctx)
            if (access != PhotoScanner.Access.FULL) {
                return Live(LiveKind.PROBLEM, "⚠️", "꺼짐, 확인 필요", "사진을 못 봐서 뗀 걸 몰라요", "사진과 동영상 접근을 '모두 허용'으로 바꿔 주세요")
            }
            return Live(LiveKind.OFF, "🔒", "꺼짐", "스티커 붙어 있어요", "카메라로 찍으면 저절로 켜져요")
        }
        val problem = when {
            s.gates.isEmpty() -> "회사 가는 길이 없어요"
            !GatePlace.hasFine(ctx) || !GatePlace.hasBackground(ctx) -> "위치 권한이 모자라요"
            !NotificationManagerCompat.from(ctx).areNotificationsEnabled() -> "알림이 꺼져 있어요"
            else -> null
        }
        if (problem != null) return Live(LiveKind.PROBLEM, "⚠️", "켜짐, 확인 필요", "뗐지만 알림이 못 가요", "$problem. 앱을 열어 주세요")
        if (s.remindedDay == Rules.today()) return Live(LiveKind.ALERT, "🚨", "붙여 주세요", "게이트까지 알렸어요", "붙였으면 ✅ 붙였어요를 눌러 꺼요")
        if (Rules.restToday(s)) return Live(LiveKind.ON, "😴", "켜짐, 오늘은 쉬어요", "오늘은 알리지 않아요", nextText(s))
        if (watching) {
            val hold = if (Rules.holdToday(s)) "⏭ ${Rules.towerName(s) ?: "타워"} 전까지 조용히  " else ""
            return Live(LiveKind.WATCHING, "🚌", "켜짐, 보는 중", "회사 가는 길을 보고 있어요", hold + stageLine(s))
        }
        return Live(LiveKind.ON, "🔔", "켜짐", "뗐어요, 출근길에 알려 드려요", nextText(s))
    }

    /** 🚌✓  🏁  🍱  🏢  🚪 (오늘 지난 단계에 ✓) */
    fun stageLine(s: Snap): String {
        val done = Rules.stagesToday(s)
        return s.gates.map { it.kind }.distinct().sortedBy { it.ordinal }
            .joinToString("  ") { k -> if (k in done) "${k.emoji}✓" else k.emoji }
    }

    /** 다음에 언제 알리나 */
    fun nextText(s: Snap, now: LocalDateTime = LocalDateTime.now()): String {
        val rest = Rules.restToday(s)
        if (!rest && Rules.inWindow(s, now)) return "지금 알림 시간이에요. 회사 2.5km 안에 오면 길을 봐요"
        for (i in 0..8) {
            val d = now.toLocalDate().plusDays(i.toLong())
            if (!Rules.isWeekday(d)) continue
            if (i == 0 && (rest || now.hour >= s.window.endH)) continue
            val day = when (i) {
                0 -> "오늘"
                1 -> "내일"
                else -> dayName(d.dayOfWeek)
            }
            return if (s.window == Window.ALLDAY) "$day 회사 가는 길에 알려요" else "$day 아침 ${s.window.startH}시부터 회사 가는 길에 알려요"
        }
        return "평일 아침 회사 가는 길에 알려요"
    }

    private fun dayName(d: DayOfWeek): String = when (d) {
        DayOfWeek.MONDAY -> "월요일"
        DayOfWeek.TUESDAY -> "화요일"
        DayOfWeek.WEDNESDAY -> "수요일"
        DayOfWeek.THURSDAY -> "목요일"
        DayOfWeek.FRIDAY -> "금요일"
        DayOfWeek.SATURDAY -> "토요일"
        DayOfWeek.SUNDAY -> "일요일"
    }
}
