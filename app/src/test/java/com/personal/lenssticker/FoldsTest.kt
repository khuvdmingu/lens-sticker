package com.personal.lenssticker

import com.personal.lenssticker.check.Folds
import com.personal.lenssticker.check.Pose
import com.personal.lenssticker.check.Verdict
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** 접는 폰: 앞 카메라 두 개를 빠뜨리지 않는지 */
class FoldsTest {
    @Test
    fun 폴드는_접었을_때와_펼쳤을_때를_가린다() {
        assertEquals(Pose.CLOSED, Folds.pose(0f, wide = false))
        assertEquals(Pose.OPEN, Folds.pose(180f, wide = true))
        // 화면을 나눠 쓰거나 플립이면 펼쳐도 좁다
        assertEquals(Pose.OPEN, Folds.pose(175f, wide = false))
    }

    @Test
    fun 어중간하거나_어긋나면_모른다() {
        assertNull(Folds.pose(45f, wide = true))
        assertNull(Folds.pose(45f, wide = false))
        // 막 접는 중: 각도는 접혔는데 화면은 아직 안쪽
        assertNull(Folds.pose(0f, wide = true))
    }

    @Test
    fun 각도를_모르면_화면_너비로_본다() {
        assertEquals(Pose.OPEN, Folds.pose(null, wide = true))
        assertEquals(Pose.CLOSED, Folds.pose(null, wide = false))
    }

    @Test
    fun 폴드는_두_번_플립은_펼친_채로_한_번() {
        assertEquals(listOf(Pose.CLOSED, Pose.OPEN), Folds.needed(Pose.CLOSED, wide = false))
        assertEquals(listOf(Pose.OPEN, Pose.CLOSED), Folds.needed(Pose.OPEN, wide = true))
        assertEquals(listOf(Pose.OPEN), Folds.needed(Pose.OPEN, wide = false))
    }

    @Test
    fun 하나라도_보이면_덮인_게_아니다() {
        assertEquals(Verdict.COVERED, Folds.worst(listOf(Verdict.COVERED, Verdict.COVERED)))
        assertEquals(Verdict.OPEN, Folds.worst(listOf(Verdict.COVERED, Verdict.OPEN)))
        assertEquals(Verdict.UNSURE, Folds.worst(listOf(Verdict.COVERED, Verdict.UNSURE)))
        assertEquals(Verdict.UNSURE, Folds.worst(emptyList()))
    }
}
