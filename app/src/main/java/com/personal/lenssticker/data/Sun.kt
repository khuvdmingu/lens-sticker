package com.personal.lenssticker.data

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.sin

/**
 * 해 뜨는 때와 지는 때. 인터넷 없이 날짜와 좌표로 계산한다 (일출 방정식, 오차 1~2분).
 * 까만 사진을 '밤에 찍은 것'으로 볼지 정할 때 쓴다.
 */
object Sun {
    /** 장소가 하나도 없을 때 쓰는 자리 (서울시청 근처, 회사 좌표가 아니다) */
    const val SEOUL_LAT = 37.5665
    const val SEOUL_LNG = 126.978

    /** 그날 해 뜨는 때와 지는 때 (벽시계 ms) */
    data class Day(val rise: Long, val set: Long)

    /** [date] 의 해 뜨고 지는 때. 해가 안 지거나 안 뜨는 곳(극지방)이면 null */
    fun day(date: LocalDate, lat: Double, lng: Double): Day? {
        val n = date.toEpochDay() - 10957.0
        val j = n - lng / 360.0
        val m = Math.toRadians((357.5291 + 0.98560028 * j).mod(360.0))
        val c = 1.9148 * sin(m) + 0.02 * sin(2 * m) + 0.0003 * sin(3 * m)
        val l = Math.toRadians((Math.toDegrees(m) + c + 180 + 102.9372).mod(360.0))
        val transit = 2451545.0 + j + 0.0053 * sin(m) - 0.0069 * sin(2 * l)
        val sinD = sin(l) * sin(Math.toRadians(23.4397))
        val cosD = cos(asin(sinD))
        val phi = Math.toRadians(lat)
        val cosW = (sin(Math.toRadians(-0.833)) - sin(phi) * sinD) / (cos(phi) * cosD)
        if (cosW < -1.0 || cosW > 1.0) return null
        val w = Math.toDegrees(acos(cosW)) / 360.0
        return Day(ms(transit - w), ms(transit + w))
    }

    /** [at] 이 해 진 뒤부터 해 뜨기 전까지인가 */
    fun isNight(at: Long, lat: Double, lng: Double, zone: ZoneId = ZoneId.systemDefault()): Boolean {
        val date = Instant.ofEpochMilli(at).atZone(zone).toLocalDate()
        val d = day(date, lat, lng) ?: return false
        return at < d.rise || at >= d.set
    }

    /** 경로의 첫 장소 자리 (없으면 서울) */
    fun place(s: Snap): Pair<Double, Double> =
        s.gates.firstOrNull()?.let { it.lat to it.lng } ?: (SEOUL_LAT to SEOUL_LNG)

    /** 율리우스일을 벽시계 ms 로 */
    private fun ms(jd: Double): Long = ((jd - 2440587.5) * 86_400_000.0).toLong()
}
