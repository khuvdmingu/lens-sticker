package com.personal.lenssticker

import com.personal.lenssticker.detect.MediaSeen
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaSeenTest {
    @Test
    fun 읽고_쓰면_같다() {
        val m = mapOf(10L to 1000L, 11L to 1001L)
        assertEquals(m, MediaSeen.decode(MediaSeen.encode(m)))
    }

    @Test
    fun 망가진_조각은_버린다() {
        assertEquals(mapOf(5L to 7L), MediaSeen.decode("5:7;x:1;3;;:9;4:"))
        assertTrue(MediaSeen.decode("").isEmpty())
    }

    @Test
    fun 본_목록이_없으면_커서부터() {
        assertEquals(1000L, MediaSeen.lower(1000L, hasSeen = false))
        assertEquals(1000L - MediaSeen.LOOKBACK_S, MediaSeen.lower(1000L, hasSeen = true))
    }

    @Test
    fun 오래된_것은_버린다() {
        val cursor = 10_000L
        val seen = mapOf(1L to cursor, 2L to cursor - MediaSeen.LOOKBACK_S, 3L to cursor - 1_000L)
        val kept = MediaSeen.prune(seen, cursor)
        assertTrue(1L in kept && 2L in kept)
        assertTrue(3L !in kept)
    }

    @Test
    fun 너무_많으면_새_것부터_남긴다() {
        val seen = (1L..500L).associateWith { 10_000L - (500L - it) / 10 }
        val kept = MediaSeen.prune(seen, 10_000L)
        assertEquals(300, kept.size)
        assertTrue(500L in kept)
    }
}
