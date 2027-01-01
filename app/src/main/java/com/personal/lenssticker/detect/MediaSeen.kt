package com.personal.lenssticker.detect

/**
 * 최근에 본 사진과 영상의 MediaStore _ID 와 DATE_ADDED(초). 안드로이드 기능을 쓰지 않는 계산만 둔다 (MediaSeenTest).
 *
 * DATE_ADDED 는 초 단위이고 저장 중(IS_PENDING)인 사진은 기본 쿼리에 안 나온다. 그래서 커서보다 큰 것만 보면
 * 같은 초에 들어온 사진이나, 다른 사진이 먼저 저장을 끝낸 뒤에 저장이 끝난 사진을 영영 못 본다.
 * 커서보다 [LOOKBACK_S] 초 앞까지 다시 훑고, 이미 본 _ID 는 건너뛴다.
 */
object MediaSeen {
    const val LOOKBACK_S = 120L
    private const val MAX = 300

    /** 'id:added;id:added' 를 읽는다. 망가진 조각은 버린다 */
    fun decode(s: String): Map<Long, Long> = s.split(';').mapNotNull { part ->
        val i = part.indexOf(':')
        if (i <= 0) return@mapNotNull null
        val id = part.substring(0, i).toLongOrNull() ?: return@mapNotNull null
        val added = part.substring(i + 1).toLongOrNull() ?: return@mapNotNull null
        id to added
    }.toMap()

    fun encode(seen: Map<Long, Long>): String = seen.entries.joinToString(";") { "${it.key}:${it.value}" }

    /** 이번에 훑을 아래 끝 (이 값보다 큰 DATE_ADDED). 본 목록이 아직 없으면(처음, 또는 옛 판에서 올라옴) 커서 그대로 */
    fun lower(cursor: Long, hasSeen: Boolean): Long = if (hasSeen) cursor - LOOKBACK_S else cursor

    /** 다시 훑을 범위에서 벗어난 것과 너무 많은 것을 버린다 (새 것부터 남김) */
    fun prune(seen: Map<Long, Long>, cursor: Long): Map<Long, Long> = seen
        .filter { it.value > cursor - LOOKBACK_S - 60 }
        .entries.sortedByDescending { it.value }
        .take(MAX)
        .associate { it.key to it.value }
}
