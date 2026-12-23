package com.personal.lenssticker.check

/**
 * 접는 폰의 상태. 앞 카메라가 화면마다 하나씩 있는데, 접으면 안쪽 카메라는 스티커가 없어도 까맣다.
 * 그래서 바깥은 접은 채로, 안쪽은 펼친 채로 봐야 한다.
 */
enum class Pose(val camera: String) {
    CLOSED("바깥 앞 카메라"),
    OPEN("안쪽 앞 카메라");

    val other: Pose get() = if (this == CLOSED) OPEN else CLOSED
}

/** 접는 폰 규칙 (안드로이드 없는 계산, FoldsTest) */
object Folds {
    const val OPEN_DEG = 80f
    const val CLOSED_DEG = 20f

    /** 펼친 화면의 짧은 변이 이보다 길면 책처럼 펴는 폰(바깥 화면에서도 앱을 씀). 플립은 펼쳐도 보통 폰 너비다 */
    const val WIDE_DP = 510

    /** 상태가 이만큼 그대로여야 보기 시작한다 */
    const val STABLE_MS = 800L

    /** 힌지 각도와 화면 너비로 본 상태. 둘이 어긋나거나 어중간하게 접혔으면 null (함부로 덮였다고 하지 않게) */
    fun pose(angle: Float?, wide: Boolean): Pose? = when {
        angle == null -> if (wide) Pose.OPEN else Pose.CLOSED
        angle >= OPEN_DEG -> Pose.OPEN
        angle <= CLOSED_DEG && !wide -> Pose.CLOSED
        else -> null
    }

    /** 봐야 하는 상태들. 지금 상태부터. 플립처럼 펼쳐도 좁으면 앞 카메라가 안쪽 하나라 펼친 채로만 본다 */
    fun needed(now: Pose, wide: Boolean): List<Pose> =
        if (now == Pose.OPEN && !wide) listOf(Pose.OPEN) else listOf(now, now.other)

    /** 카메라 여러 개를 한 줄로 묶을 때: 하나라도 보이면 보임, 모두 덮였을 때만 덮임 */
    fun worst(all: List<Verdict>): Verdict = when {
        all.isEmpty() -> Verdict.UNSURE
        Verdict.OPEN in all -> Verdict.OPEN
        all.all { it == Verdict.COVERED } -> Verdict.COVERED
        else -> Verdict.UNSURE
    }
}
