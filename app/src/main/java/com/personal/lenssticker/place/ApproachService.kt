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
import com.personal.lenssticker.data.Rules
import com.personal.lenssticker.data.Store
import com.personal.lenssticker.remind.Reminder
import kotlin.math.max
import kotlin.math.min

/**
 * 게이트로 다가오는 몇 분만 도는 정밀 위치 (포그라운드 서비스, 위치 종류).
 * GPS 2초마다 + 와이파이 30초마다. 다음 중 하나면 진동하고 바로 꺼진다.
 * - 게이트까지 거리가 알릴 거리 안, 정확도 괜찮음, 다가오는 중(또는 알릴 거리의 절반 안)
 * - 게이트 와이파이가 비슷한 세기로 보임
 * - 안쪽 울타리(250m) 안에 6분째인데 아직 못 잡음
 * 3분 동안 다가오지 않고 250m 밖이면 쉬고(안쪽 울타리에서 다시 켬), 길어도 20분이면 끈다.
 */
class ApproachService : Service() {
    companion object {
        private const val MAX_MS = 20 * 60_000L
        private const val IDLE_MS = 3 * 60_000L
        private const val NEAR_FALLBACK_MS = 6 * 60_000L
        private const val WIFI_EVERY_MS = 30_000L
        private const val TICK_MS = 15_000L

        @Volatile
        var running = false
            private set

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
    private var lastApproachAt = 0L
    private var lastFixAt = 0L
    private var nearMs = 0L
    private var lastDistance = Float.MAX_VALUE
    private var bestDistance = Float.MAX_VALUE
    private val history = ArrayDeque<Pair<Long, Float>>()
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
        finished = false
        val now = SystemClock.elapsedRealtime()
        startedAt = now
        lastApproachAt = now
        startLocation()
        main.post(wifiTick)
        main.postDelayed(watchdog, TICK_MS)
        return START_NOT_STICKY
    }

    @SuppressLint("MissingPermission")
    private fun startLocation() {
        val client = LocationServices.getFusedLocationProviderClient(this)
        fused = client
        val req = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 2_000L)
            .setMinUpdateIntervalMillis(1_000L)
            .setWaitForAccurateLocation(false)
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
        val (gate, d) = GatePlace.nearest(s.gates, loc.latitude, loc.longitude) ?: return
        val acc = if (loc.hasAccuracy()) loc.accuracy else 999f
        val t = SystemClock.elapsedRealtime()

        history.addLast(t to d)
        while (history.isNotEmpty() && t - history.first().first > 90_000L) history.removeFirst()
        // 15초 넘게 지난 기록보다 10m 넘게 가까워졌으면 다가오는 중
        val approaching = history.any { (ht, hd) -> t - ht >= 15_000L && hd - d >= 10f }
        if (approaching) lastApproachAt = t
        if (d <= GatePlace.INNER_M && lastFixAt > 0L) nearMs += min(t - lastFixAt, 10_000L)
        lastFixAt = t
        lastDistance = d
        bestDistance = min(bestDistance, d)

        val alert = s.alertM.toFloat()
        val accOk = acc <= max(40f, alert * 0.75f)
        if (d <= alert && accOk && (approaching || d <= alert / 2f)) {
            hit("'${gate.name}' 게이트 ${d.toInt()}m 앞 (정확도 ${acc.toInt()}m)")
        } else if (nearMs >= NEAR_FALLBACK_MS) {
            hit("'${gate.name}' 게이트 250m 안에 6분째 (${d.toInt()}m, 정확도 ${acc.toInt()}m)")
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
        val now = WifiPrint.results(this)
        if (now.isEmpty()) return
        for (g in s.gates) {
            if (g.wifi.isEmpty()) continue
            val m = WifiPrint.match(g.wifi, now)
            if (m.ok) {
                val dist = if (lastDistance < Float.MAX_VALUE) ", GPS ${lastDistance.toInt()}m" else ""
                hit("'${g.name}' 게이트 와이파이가 보여요 (${m.seen}/${m.of}$dist)")
                return
            }
        }
    }

    private val watchdog = object : Runnable {
        override fun run() {
            if (finished) return
            val t = SystemClock.elapsedRealtime()
            val s = Store.snap(this@ApproachService)
            when {
                !s.armed -> stopAll(null)
                !Rules.inWindow(s) -> stopAll("알림 시간이 끝나 정밀 위치를 껐어요")
                t - startedAt > MAX_MS -> stopAll("20분이 지나 정밀 위치를 껐어요 (가장 가까이 ${distText(bestDistance)})")
                t - startedAt > IDLE_MS && t - lastApproachAt > IDLE_MS && lastDistance > GatePlace.INNER_M ->
                    stopAll("게이트로 다가오지 않아 정밀 위치를 쉬어요 (${distText(lastDistance)})")
                else -> main.postDelayed(this, TICK_MS)
            }
        }
    }

    private fun distText(d: Float) = if (d < Float.MAX_VALUE) "${d.toInt()}m" else "위치 못 잡음"

    private fun hit(reason: String) {
        if (finished) return
        finished = true
        Store.setReminded(this, Rules.today())
        Reminder.fire(this, reason)
        stopAll(null)
        // 오늘은 울렸으니 울타리를 지운다
        GatePlace.sync(this)
    }

    private fun stopAll(msg: String?) {
        finished = true
        msg?.let { Store.log(this, it) }
        callback?.let { cb -> runCatching { fused?.removeLocationUpdates(cb) } }
        callback = null
        main.removeCallbacksAndMessages(null)
        running = false
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        callback?.let { cb -> runCatching { fused?.removeLocationUpdates(cb) } }
        callback = null
        main.removeCallbacksAndMessages(null)
        running = false
        super.onDestroy()
    }
}
