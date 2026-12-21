package com.personal.lenssticker

import com.personal.lenssticker.data.DarkPhoto
import com.personal.lenssticker.data.Sun
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.math.abs

/** 해 뜨고 지는 때 (서울, 한국 시간). 기상청 값과 3분 안으로 맞아야 한다 */
class SunTest {
    private val kst = ZoneId.of("Asia/Seoul")

    private fun minuteOf(ms: Long): Int = ZonedDateTime.ofInstant(java.time.Instant.ofEpochMilli(ms), kst).let { it.hour * 60 + it.minute }

    private fun near(want: Int, got: Int) = assertTrue("$want 분을 바랐는데 $got 분", abs(want - got) <= 3)

    private fun at(y: Int, mo: Int, d: Int, h: Int, mi: Int) = ZonedDateTime.of(y, mo, d, h, mi, 0, 0, kst).toInstant().toEpochMilli()

    @Test
    fun 동지_무렵_서울() {
        val day = Sun.day(LocalDate.of(2026, 12, 22), Sun.SEOUL_LAT, Sun.SEOUL_LNG)
        assertNotNull(day)
        near(7 * 60 + 43, minuteOf(day!!.rise))
        near(17 * 60 + 17, minuteOf(day.set))
    }

    @Test
    fun 하지_무렵_서울() {
        val day = Sun.day(LocalDate.of(2026, 6, 21), Sun.SEOUL_LAT, Sun.SEOUL_LNG)!!
        near(5 * 60 + 11, minuteOf(day.rise))
        near(19 * 60 + 57, minuteOf(day.set))
    }

    @Test
    fun 밤과_낮() {
        val lat = Sun.SEOUL_LAT
        val lng = Sun.SEOUL_LNG
        assertTrue(Sun.isNight(at(2026, 12, 22, 6, 30), lat, lng, kst))
        assertFalse(Sun.isNight(at(2026, 12, 22, 12, 0), lat, lng, kst))
        assertTrue(Sun.isNight(at(2026, 12, 22, 18, 0), lat, lng, kst))
        assertTrue(Sun.isNight(at(2026, 12, 22, 23, 50), lat, lng, kst))
        // 여름 저녁 7시는 아직 낮
        assertFalse(Sun.isNight(at(2026, 6, 21, 19, 0), lat, lng, kst))
    }

    @Test
    fun 극지방은_계산하지_않는다() {
        assertNull(Sun.day(LocalDate.of(2026, 12, 22), 80.0, 15.0))
    }

    @Test
    fun 까만_사진_설정_기본은_밤() {
        assertEquals(DarkPhoto.NIGHT, DarkPhoto.of(null))
        assertEquals(DarkPhoto.NIGHT, DarkPhoto.of("모름"))
        assertEquals(DarkPhoto.SKIP, DarkPhoto.of("SKIP"))
    }
}
