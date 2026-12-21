package com.personal.lenssticker.data

import android.content.Context

/**
 * 테스터(앱 주인) 회사 기준 기본 경로. 2026-12-20 사용자 결정으로 코드에 넣었다 (저장소는 비공개).
 * 좌표는 OpenStreetMap 건물 윤곽 중심과 정류장 자리에서 가져왔고, 입구는 짐작이다.
 * 밥은 D,E동에서 받는 날도, B타워 지하에서 받는 날도 있다. B타워 지하는 타워 알림이 맡는다 (같은 자리라 따로 두지 않음).
 * 현장에서 '여기가 ○○예요'로 기록하면 그 지점은 정확한 자리와 와이파이로 바뀐다.
 * 저장소를 공개하거나 앱을 남에게 줄 때는 이 파일을 비운다.
 */
object DefaultRoute {
    /** 기본값을 바꾸면 올린다. 현장에서 기록한 지점(와이파이 있음)이 없을 때만 새 기본값으로 바꾼다 */
    const val VER = 3

    /** 회사 와이파이 이름에 들어가는 말 */
    const val WIFI_KEY = "S wave"

    private const val TOWER_LAT = 37.465131
    private const val TOWER_LNG = 127.022936

    fun gates(now: Long): List<Gate> = listOf(
        // 카카오맵 역 출구 정보 (2번 출구, 매헌시민의숲.양재꽃시장 정류장 앞)
        Gate("양재시민의숲역 2번 출구", 37.470465, 127.039145, 0f, emptyList(), now, Kind.EARLY, 150),
        Gate("미래기술육성센터 입구", 37.465100, 127.025200, 0f, emptyList(), now, Kind.ENTRY, 200),
        Gate("D,E동 식당", 37.466527, 127.023101, 0f, emptyList(), now, Kind.FOOD, 70),
        Gate("A,B타워", TOWER_LAT, TOWER_LNG, 0f, emptyList(), now, Kind.TOWER, 90),
        Gate("게이트", TOWER_LAT, TOWER_LNG, 0f, emptyList(), now, Kind.GATE, 30),
    )

    /** 처음 열 때, 또는 기본값 판이 올랐을 때 넣는다. 경로를 바꿨으면 true */
    fun applyIfNeeded(ctx: Context): Boolean {
        if (Store.defaultVer(ctx) >= VER) return false
        val s = Store.snap(ctx)
        // 현장 기록이 있거나 직접 고친 경로는 덮어쓰지 않는다
        val recorded = s.gates.any { it.precious } || Store.routeEdited(ctx)
        if (!recorded) Store.replaceRoute(ctx, gates(System.currentTimeMillis()))
        if (s.wifiKey.isBlank()) Store.setWifiKey(ctx, WIFI_KEY)
        Store.setDefaultVer(ctx, VER)
        if (!recorded) Store.log(ctx, "🏢 회사 기본 경로 ${gates(0L).size}곳을 넣었어요")
        return !recorded
    }

    /** 경로 화면의 '회사 기본 경로로 되돌리기' */
    fun reset(ctx: Context) {
        Store.replaceRoute(ctx, gates(System.currentTimeMillis()))
        Store.setRouteEdited(ctx, false)
        Store.setWifiKey(ctx, WIFI_KEY)
        Store.setDefaultVer(ctx, VER)
        Store.log(ctx, "🏢 회사 기본 경로로 되돌렸어요")
    }
}
