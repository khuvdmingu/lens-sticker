package com.personal.lenssticker.data

import java.text.SimpleDateFormat
import java.time.LocalDate
import java.time.LocalDateTime
import java.util.Date
import java.util.Locale

/** 언제 알리나. 시간 계산은 [Plan] 이 하고 여기서는 지금 상태와 묶는다. 주말에 뗀 것은 다음 알림 요일에 알린다 */
object Rules {
    /** 지금 지켜볼 장소가 있나 (시작 15분 전부터) */
    fun inWindow(s: Snap, now: LocalDateTime = LocalDateTime.now()): Boolean = Plan.watch(s, now).isNotEmpty()

    fun today(): String = LocalDate.now().toString()

    /** 지금 차례 이름표 (오늘 날짜와 시간대) */
    fun round(s: Snap): String = Plan.roundKey(s, LocalDateTime.now())

    /** 이번 차례에 마지막 단계까지 알렸나 */
    fun reminded(s: Snap): Boolean = s.remindedDay == round(s)

    /** 오늘 알림이 있는 날인가 */
    fun activeToday(s: Snap): Boolean = Plan.rounds(s, LocalDate.now()).isNotEmpty()

    /** 지금 경로를 살펴야 하나: 뗌, 지켜볼 장소 있음, 이번 차례 마지막 단계 아직 안 울림, 쉬는 날 아님 */
    fun shouldWatch(s: Snap): Boolean = s.armed && inWindow(s) && !reminded(s) && !restToday(s)

    /** 지금 울타리를 걸 장소 */
    fun watchGates(s: Snap): List<Gate> = Plan.watch(s, LocalDateTime.now())

    /** 지금 알려도 되는 장소 */
    fun liveGates(s: Snap): List<Gate> = Plan.live(s, LocalDateTime.now())

    /** 오늘은 쉬는 날로 했나 (재택, 휴가) */
    fun restToday(s: Snap): Boolean = s.restDay == today()

    /** 이번 차례에 알린(또는 지나친) 단계 */
    fun stagesToday(s: Snap): Set<Kind> = if (s.stageDay == round(s)) s.stages else emptySet()

    /** 이번 차례에 알린 장소 */
    fun spotsToday(s: Snap): Set<String> = if (s.stageDay == round(s)) s.stageSpots else emptySet()

    /** 오늘은 타워 전까지 조용히 하기로 했나 */
    fun holdToday(s: Snap): Boolean = s.holdDay == today()

    /** 이번 차례에서 마지막으로 알릴 단계 (보통 게이트). 이게 울리면 이번 차례는 끝 */
    fun finalKind(s: Snap): Kind? = Plan.finalKind(s, LocalDateTime.now())

    /** '타워에서 붙일게요' 단추에 쓸 타워 이름 (켜 둔 타워만) */
    fun towerName(s: Snap): String? = s.gates.firstOrNull { it.kind == Kind.TOWER && it.on }?.name

    /** 다음에 울타리를 켜거나 지울 때 */
    fun nextBoundary(s: Snap, now: LocalDateTime = LocalDateTime.now()): LocalDateTime = Plan.nextBoundary(s, now)

    fun sidesText(front: Boolean, back: Boolean): String = when {
        front && !back -> "앞 카메라"
        back && !front -> "뒤 카메라"
        else -> "앞과 뒤 카메라"
    }

    /** 받침이 있으면 '을', 없으면 '를' (한글이 아니면 '을') */
    fun eulReul(word: String): String {
        val c = word.trim().lastOrNull() ?: return "을"
        if (c !in '가'..'힣') return "을"
        return if ((c - '가') % 28 != 0) "을" else "를"
    }

    /** 받침이 있으면 '이', 없으면 '가' (한글이 아니면 '가') */
    fun iGa(word: String): String {
        val c = word.trim().lastOrNull() ?: return "가"
        if (c !in '가'..'힣') return "가"
        return if ((c - '가') % 28 != 0) "이" else "가"
    }

    /** 받침이 있으면 '이에요', 없으면 '예요' (한글이 아니면 '예요') */
    fun iEyo(word: String): String {
        val c = word.trim().lastOrNull() ?: return "예요"
        if (c !in '가'..'힣') return "예요"
        return if ((c - '가') % 28 != 0) "이에요" else "예요"
    }

    private val whenFmt = SimpleDateFormat("M월 d일 a h:mm", Locale.KOREAN)
    private val shortFmt = SimpleDateFormat("M/d HH:mm", Locale.KOREAN)

    fun whenText(ms: Long): String = synchronized(whenFmt) { whenFmt.format(Date(ms)) }

    fun shortText(ms: Long): String = synchronized(shortFmt) { shortFmt.format(Date(ms)) }
}
