package com.personal.lenssticker.place

import android.annotation.SuppressLint
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.location.Location
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.google.android.gms.location.FusedLocationProviderClient
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.personal.lenssticker.data.Gate
import com.personal.lenssticker.data.Kind
import com.personal.lenssticker.data.Plan
import com.personal.lenssticker.data.Rules
import com.personal.lenssticker.data.Snap
import com.personal.lenssticker.data.Store
import com.personal.lenssticker.remind.Reminder
import com.personal.lenssticker.ui.StateWidget
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlin.math.max
import kotlin.math.min

/**
 * 회사 가는 길에만 잠깐 도는 정밀 위치 (포그라운드 서비스, 위치 종류). GPS 3초마다 + 와이파이 30초마다.
 * 10초 넘게 묵은 위치와 1분 넘게 묵은 와이파이 결과는 쓰지 않는다. 와이파이는 가장 닮은 지점 하나만 본다.
 * 회사 와이파이 이름(폰에 저장)을 정했으면 그 와이파이만 비교하고, 세게 보이면 캠퍼스 안(입구 단계)으로 본다.
 *
 * 지점 순서: 🚌 미리 → 🏁 입구 → 🍱 밥 → 🏢 타워 → 🚪 게이트. 단계마다 한 번씩 진동과 알림.
 * - 미리, 입구(바깥): 그 지점 반경 안에 들어오면 바로. 이미 더 안쪽이면 조용히 건너뛴다.
 * - 밥, 타워(실내): GPS 가 흐려서 반경을 넉넉히 보고, 실제로 들른 곳만 알리고, 앞 알림과 2분은 띄운다.
 * - 게이트: 알릴 거리 안에서 다가오는 중이거나, 게이트 와이파이가 보이면 바로.
 *   못 잡으면 타워 알림 2분 뒤(게이트 와이파이를 저장했으면 5분 뒤)에 알린다.
 * 장소마다 켜 둔 요일과 시간에만 알린다 ([Plan]). 같은 단계에 장소가 여럿이면 들른 곳마다 한 번씩.
 * 마지막 단계가 울리면 이번 차례는 끝. 5분 동안 어느 지점 근처(800m)도 아니면 쉬고(다음 지점 울타리에서 다시 켬),
 * 길어도 50분이면 끈다.
 */
class ApproachService : Service() {
    companion object {
        private const val MAX_MS = 50 * 60_000L
        private const val IDLE_MS = 5 * 60_000L
        private const val NEAR_M = 800f
        private const val GAP_MS = 2 * 60_000L
        private const val GATE_AFTER_TOWER_MS = 2 * 60_000L
        private const val GATE_AFTER_TOWER_WIFI_MS = 5 * 60_000L
        private const val NEAR_FALLBACK_MS = 6 * 60_000L
        // 안드로이드는 앞에 떠 있는 앱도 와이파이 검색을 2분에 4번까지만 받는다. 30초면 경계라 가끔 거절돼서 조금 띄운다
        private const val WIFI_EVERY_MS = 35_000L
        private const val TICK_MS = 10_000L

        /** 밥 장소는 반경 안에 이만큼 머물러야 들른 걸로 본다 (옆을 지나기만 하는 날은 안 알림) */
        private const val FOOD_STAY_MS = 60_000L

        private val watchingFlow = MutableStateFlow(false)

        /** 앱 배너가 지켜보는 '지금 길을 보는 중' */
        val watching: StateFlow<Boolean> = watchingFlow

        @Volatile
        var running = false
            private set(value) {
                field = value
                watchingFlow.value = value
            }

        /** 돌고 있으면 멈춘다 (포그라운드 알림도 같이 사라진다). 멈췄으면 true */
        fun stop(ctx: Context): Boolean {
            if (!running) return false
            return runCatching { ctx.stopService(Intent(ctx, ApproachService::class.java)) }.getOrDefault(false)
        }

        fun start(ctx: Context) {
            try {
                ContextCompat.startForegroundService(ctx, Intent(ctx, ApproachService::class.java))
            } catch (e: Exception) {
                Store.log(ctx, "정밀 위치를 못 켰어요 (${e.javaClass.simpleName})")
            }
        }
    }

    private val main = Handler(Looper.getMainLooper())
    private var fused: FusedLocationProviderClient? = null
    private var callback: LocationCallback? = null
    private var startedAt = 0L

    /** 알릴 장소가 하나라도 열린 뒤로 센 시작. 시작 15분 전 준비 시간은 50분에 넣지 않는다 */
    private var liveSince = 0L
    private var lastNearAt = 0L
    private var lastFixAt = 0L
    private var nearGateMs = 0L
    private var bestText = "위치 못 잡음"
    private var bestD = Float.MAX_VALUE
    private val history = ArrayDeque<Pair<Long, Float>>()

    /** 밥 장소마다 반경 안에 처음 들어온 때 (나가면 지운다) */
    private val foodSince = HashMap<String, Long>()
    private var finished = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        try {
            ServiceCompat.startForeground(
                this,
                Reminder.ID_WATCH,
                Reminder.watching(this),
                ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION,
            )
        } catch (e: Exception) {
            Store.log(this, "정밀 위치를 못 켰어요 (${e.javaClass.simpleName})")
            stopSelf()
            return START_NOT_STICKY
        }
        if (running) return START_NOT_STICKY
        if (!GatePlace.hasFine(this)) {
            stopAll("위치 권한이 없어 정밀 위치를 못 켰어요")
            return START_NOT_STICKY
        }
        running = true
        StateWidget.refresh(this)
        finished = false
        val now = SystemClock.elapsedRealtime()
        startedAt = now
        liveSince = now
        lastNearAt = now
        Store.log(this, "회사 가는 길을 보기 시작했어요")
        startLocation()
        main.post(wifiTick)
        main.postDelayed(watchdog, TICK_MS)
        return START_NOT_STICKY
    }

    @SuppressLint("MissingPermission")
    private fun startLocation() {
        val client = LocationServices.getFusedLocationProviderClient(this)
        fused = client
        val req = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 3_000L)
            .setMinUpdateIntervalMillis(1_500L)
            .setWaitForAccurateLocation(false)
            // 예전에 잡아 둔 위치를 다시 받지 않는다
            .setMaxUpdateAgeMillis(0L)
            // 서비스가 어떻게든 안 멈춰도 GPS 는 준비 15분 + 50분 + 여유 뒤에 스스로 끊기게 (배터리 안전장치)
            .setDurationMillis(MAX_MS + 20 * 60_000L)
            .build()
        val cb = object : LocationCallback() {
            override fun onLocationResult(result: LocationResult) {
                result.lastLocation?.let { onFix(it) }
            }
        }
        callback = cb
        try {
            client.requestLocationUpdates(req, cb, Looper.getMainLooper())
        } catch (e: SecurityException) {
            stopAll("위치 권한이 없어 정밀 위치를 못 켰어요")
        }
    }

    private fun onFix(loc: Location) {
        if (finished) return
        val s = Store.snap(this)
        if (!s.armed) {
            stopAll(null)
            return
        }
        // 10초 넘게 묵은 위치는 버린다 (셔틀처럼 빨리 움직일 때 엉뚱한 단계를 막는다)
        val ageMs = (SystemClock.elapsedRealtimeNanos() - loc.elapsedRealtimeNanos) / 1_000_000L
        if (ageMs > 10_000L) return
        val acc = if (loc.hasAccuracy()) loc.accuracy else 999f
        val t = SystemClock.elapsedRealtime()
        val dists = Rules.watchGates(s)
            .map { it to GatePlace.distance(loc.latitude, loc.longitude, it.lat, it.lng) }
            .sortedBy { it.second }
        val live = Rules.liveGates(s).map { it.id }.toSet()
        dists.firstOrNull()?.let { (g, d) ->
            if (d <= NEAR_M) lastNearAt = t
            if (d < bestD) {
                bestD = d
                bestText = "${g.kind.emoji} ${g.name} ${d.toInt()}m"
            }
        }

        // 게이트로 다가오는 중인지 (가장 가까운 게이트 기준)
        val gate = dists.filter { it.first.kind == Kind.GATE }.minByOrNull { it.second }
        var approaching = false
        if (gate != null) {
            val d = gate.second
            history.addLast(t to d)
            while (history.isNotEmpty() && t - history.first().first > 90_000L) history.removeFirst()
            // 15초 넘게 지난 기록보다 10m 넘게 가까워졌으면 다가오는 중
            approaching = history.any { (ht, hd) -> t - ht >= 15_000L && hd - d >= 10f }
            if (d <= GatePlace.INNER_M && lastFixAt > 0L) nearGateMs += min(t - lastFixAt, 10_000L)
        }
        lastFixAt = t

        val hits = mutableListOf<Pair<Gate, String>>()
        for ((g, d) in dists) {
            // 시작 전이거나 끝난 장소는 지켜보기만 하고 알리지 않는다
            if (g.id !in live) continue
            val r = g.radius(s.alertM).toFloat()
            val ok = when (g.kind) {
                Kind.GATE -> d <= r && acc <= max(40f, r * 0.75f) && (approaching || d <= r / 2f)
                Kind.EARLY, Kind.ENTRY -> d <= r && acc <= max(r, 35f)
                // 건물 안은 GPS 가 흐리니 정확도만큼 너그럽게 본다
                Kind.FOOD, Kind.TOWER -> d <= r + min(acc, 50f) && acc <= 100f
            }
            if (g.kind == Kind.FOOD) {
                if (!ok) {
                    foodSince.remove(g.id)
                    continue
                }
                val since = foodSince.getOrPut(g.id) { t }
                if (t - since < FOOD_STAY_MS) continue
                hits += g to "${d.toInt()}m, 정확도 ${acc.toInt()}m, ${(t - since) / 1000}초 머묾"
                continue
            }
            if (ok) hits += g to "${d.toInt()}m, 정확도 ${acc.toInt()}m"
        }
        // 타워 지점이 없을 때만: 게이트 250m 안에 6분째면 알린다 (예전 방식)
        if (gate != null && gate.first.id in live && dists.none { it.first.kind == Kind.TOWER } && nearGateMs >= NEAR_FALLBACK_MS) {
            hits += gate.first to "게이트 250m 안에 6분째"
        }
        consider(hits)
    }

    /** 이번에 들어온 지점들 가운데 알릴 단계를 고른다 */
    private fun consider(hits: List<Pair<Gate, String>>) {
        if (hits.isEmpty() || finished) return
        val s = Store.snap(this)
        if (!s.armed) return
        val done = Rules.stagesToday(s)
        // 이미 지나온 단계면 다시 알리지 않는다 (점심에 공원 쪽으로 나가도 조용히). 실제로 들른 장소만 알린다.
        // 밥을 안 먹고 타워로 바로 가는 날은 밥 단계를 조용히 건너뛴다
        val spot = Plan.pick(hits.map { it.first }, done, Rules.spotsToday(s)) ?: return
        val kind = spot.kind
        if (kind.indoor && kind != Kind.GATE && done.isNotEmpty() && System.currentTimeMillis() - s.stageAt < GAP_MS) return
        // 같은 단계의 장소가 겹쳐 있으면 한 번만 알린다
        val same = hits.map { it.first }.filter { it.kind == kind }.map { it.id }.toSet()
        fire(spot, hits.first { it.first.id == spot.id }.second, same)
    }

    private fun fire(spot: Gate, reason: String, same: Set<String> = setOf(spot.id)) {
        if (finished) return
        val s = Store.snap(this)
        val kind = spot.kind
        val done = Rules.stagesToday(s)
        val round = Rules.round(s)
        val final = kind == Rules.finalKind(s)
        val watch = Rules.watchGates(s)
        val skipped = Kind.entries.filter { it.ordinal < kind.ordinal && it !in done && watch.any { g -> g.kind == it } }
        Store.markStages(this, round, done + skipped + kind, Rules.spotsToday(s) + same, System.currentTimeMillis())
        if (skipped.isNotEmpty()) Store.log(this, "${skipped.joinToString(", ") { it.emoji + " " + it.label }} 단계는 지나쳐서 건너뛰었어요")
        // '타워에서 붙일게요'로 조용히 하는 건 이번 차례에 타워나 게이트가 남아 있을 때만 (점심에 식당만 보는 차례는 알린다)
        val later = Rules.finalKind(s)?.let { it.ordinal >= Kind.TOWER.ordinal } == true
        val quiet = Rules.holdToday(s) && kind.ordinal < Kind.TOWER.ordinal && later
        Reminder.stage(this, kind, spot.name, reason, quiet = quiet, final = final)
        if (final) {
            finished = true
            Store.setReminded(this, round)
            stopAll(null)
            // 이번 차례는 끝났으니 울타리를 지운다
            GatePlace.sync(this)
        }
    }

    private val wifiTick = object : Runnable {
        override fun run() {
            if (finished) return
            WifiPrint.requestScan(this@ApproachService)
            main.postDelayed({ checkWifi() }, 5_000L)
            main.postDelayed(this, WIFI_EVERY_MS)
        }
    }

    private fun checkWifi() {
        if (finished) return
        val s = Store.snap(this)
        if (!s.armed) return
        val raw = WifiPrint.results(this)
        if (raw.isEmpty()) return
        val comp = WifiPrint.company(raw, s.wifiKey)
        if (comp.isNotEmpty()) lastNearAt = SystemClock.elapsedRealtime()
        val levels = WifiPrint.levels(WifiPrint.pick(raw, s.wifiKey))
        val live = Rules.liveGates(s)
        val hits = mutableListOf<Pair<Gate, String>>()
        // 회사 와이파이가 둘 넘게 세게(-75dBm 위) 보이면 캠퍼스 건물 안이다. 어느 건물인지는 몰라서 입구 단계까지만 본다
        val strong = comp.maxOfOrNull { it.level } ?: -200
        // 어느 입구인지도 모르니, 입구 장소가 여럿이어도 한 번만 쓴다
        if (comp.size >= 2 && strong >= -75 && Kind.ENTRY !in Rules.stagesToday(s)) {
            live.firstOrNull { it.kind == Kind.ENTRY }?.let { hits += it to "회사 와이파이 ${comp.size}개 (가장 센 것 ${strong}dBm)" }
        }
        // 여러 지점이 맞으면 가장 닮은 한 곳만 (타워 입구에서 게이트로 잘못 잡지 않게)
        val best = s.gates.filter { it.wifi.isNotEmpty() }
            .map { g -> g to WifiPrint.match(g.wifi, levels) }
            .filter { it.second.ok }
            .maxByOrNull { it.second.score }
        // 꺼 둔 곳이나 시간이 아닌 곳과 가장 닮았으면 거기 있는 것이니 다른 곳으로 잡지 않는다
        if (best != null && live.any { it.id == best.first.id }) hits += best.first to "와이파이 닮음 ${best.second.pct}% (${best.second.seen}/${best.second.of})"
        consider(hits)
    }

    private val watchdog = object : Runnable {
        override fun run() {
            if (finished) return
            val t = SystemClock.elapsedRealtime()
            val s = Store.snap(this@ApproachService)
            if (Rules.liveGates(s).isEmpty()) liveSince = t
            when {
                !s.armed -> stopAll(null)
                Rules.reminded(s) -> stopAll(null)
                !Rules.inWindow(s) -> stopAll("알림 시간이 끝나 위치 보기를 껐어요")
                t - liveSince > MAX_MS -> stopAll("50분이 지나 위치 보기를 껐어요 (가장 가까이: $bestText)")
                t - startedAt > IDLE_MS && t - lastNearAt > IDLE_MS ->
                    stopAll("경로 근처가 아니라 위치 보기를 쉬어요 (가장 가까이: $bestText)")
                else -> {
                    gateFallback(s)
                    if (!finished) main.postDelayed(this, TICK_MS)
                }
            }
        }
    }

    /** 타워까지 알렸는데 게이트를 못 잡으면 시간으로 알린다 (실내라 GPS 가 약할 때) */
    private fun gateFallback(s: Snap) {
        val done = Rules.stagesToday(s)
        if (Kind.TOWER !in done || Kind.GATE in done) return
        val gates = Rules.liveGates(s).filter { it.kind == Kind.GATE }
        if (gates.isEmpty()) return
        val wait = if (gates.any { it.wifi.isNotEmpty() }) GATE_AFTER_TOWER_WIFI_MS else GATE_AFTER_TOWER_MS
        if (System.currentTimeMillis() - s.stageAt >= wait) {
            fire(gates.first(), "타워 알림 ${wait / 60_000L}분 뒤")
        }
    }

    private fun stopAll(msg: String?) {
        finished = true
        msg?.let { Store.log(this, it) }
        callback?.let { cb -> runCatching { fused?.removeLocationUpdates(cb) } }
        callback = null
        main.removeCallbacksAndMessages(null)
        running = false
        StateWidget.refresh(this)
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        callback?.let { cb -> runCatching { fused?.removeLocationUpdates(cb) } }
        callback = null
        main.removeCallbacksAndMessages(null)
        running = false
        StateWidget.refresh(this)
        super.onDestroy()
    }
}
