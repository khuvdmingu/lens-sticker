package com.personal.lenssticker.place

import android.Manifest
import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import androidx.core.content.ContextCompat
import com.google.android.gms.location.Geofence
import com.google.android.gms.location.GeofencingRequest
import com.google.android.gms.location.LocationServices
import com.personal.lenssticker.data.Gate
import com.personal.lenssticker.data.Kind
import com.personal.lenssticker.data.Rules
import com.personal.lenssticker.data.Store
import kotlin.math.max

/**
 * 경로 울타리. 뗌이면서 평일 알림 시간 안일 때만 켜고, 그 밖에는 지운다 (배터리).
 * 회사(게이트) 둘레 2.5km 큰 울타리 하나와 지점마다 작은 울타리. 들어오면 [GeofenceReceiver] 가
 * 정밀 위치를 잠깐 켠다. 정밀 위치가 쉬다가도 다음 지점 울타리에서 다시 켜진다.
 */
object GatePlace {
    const val WAKE_M = 2500f
    const val INNER_M = 250f

    fun hasFine(ctx: Context) = granted(ctx, Manifest.permission.ACCESS_FINE_LOCATION)

    fun hasBackground(ctx: Context) = granted(ctx, Manifest.permission.ACCESS_BACKGROUND_LOCATION)

    fun locationOn(ctx: Context): Boolean =
        ctx.getSystemService(LocationManager::class.java)?.isLocationEnabled == true

    private fun granted(ctx: Context, p: String) =
        ContextCompat.checkSelfPermission(ctx, p) == PackageManager.PERMISSION_GRANTED

    private fun pending(ctx: Context): PendingIntent = PendingIntent.getBroadcast(
        ctx,
        6,
        Intent(ctx, GeofenceReceiver::class.java),
        // Play 서비스가 울타리 정보를 채워 넣으므로 MUTABLE 이어야 한다
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
    )

    /** 지금 상태에 맞게 울타리를 켜거나 지운다. 몇 번 불러도 된다 */
    @SuppressLint("MissingPermission")
    fun sync(ctx: Context) {
        val app = ctx.applicationContext
        val s = Store.snap(app)
        val client = LocationServices.getGeofencingClient(app)
        val want = Rules.shouldWatch(s) && hasFine(app) && hasBackground(app)
        val wasOn = Store.fenceOn(app)
        try {
            if (!want) {
                client.removeGeofences(pending(app))
                // 켜기 요청이 아직 안 끝났어도(wasOn 이 아직 false) 표시를 지워, 늦게 온 성공이 '켜짐'만 남기지 않게 한다
                Store.setFenceOn(app, false)
                Store.setFenceSig(app, "")
                if (wasOn) Store.log(app, "경로 울타리를 껐어요")
                return
            }
            // 오늘 이미 같은 울타리를 걸어 뒀으면 건드리지 않는다. 다시 넣으면 앱을 열 때마다 정밀 위치가 켜지고(배터리),
            // 처음 알림을 빼고 다시 넣으면 막 들어와서 아직 안 온 신호가 지워져 알림을 놓칠 수 있다
            val spots = Rules.watchGates(s)
            val sig = Rules.round(s) + "|" + spots.joinToString(";") { "${s.gates.indexOf(it)},${it.id},${it.lat},${it.lng},${it.radius(s.alertM)}" }
            if (wasOn && Store.fenceSig(app) == sig) return
            val anchor = spots.lastOrNull { it.kind == Kind.GATE }
                ?: spots.lastOrNull { it.kind == Kind.TOWER }
                ?: spots.last()
            val fences = listOf(fence("wake", anchor, WAKE_M, 30_000)) + spots.map { g ->
                // 울타리 이름은 전체 목록의 자리 번호 (GeofenceReceiver 가 이름을 찾을 때 쓴다)
                val i = s.gates.indexOf(g)
                // 100m 아래 울타리는 잘 안 맞아서 넉넉히 잡고, 정확한 판단은 정밀 위치가 한다.
                // 셔틀이 빨리 지나가니 지점 울타리는 10초 안에 알려 달라고 한다
                fence("s$i", g, max(g.radius(s.alertM) + 100, 200).toFloat(), 10_000)
            }
            val req = GeofencingRequest.Builder()
                // 켤 때 이미 안에 있으면 바로 한 번 알려 준다 (알림 시간이 시작될 때 게이트 근처인 경우)
                .setInitialTrigger(GeofencingRequest.INITIAL_TRIGGER_ENTER)
                .addGeofences(fences)
                .build()
            val add = {
                client.addGeofences(req, pending(app))
                    .addOnSuccessListener {
                        // 그사이 붙였거나 시간이 끝나 끄기가 먼저 돌았으면 방금 건 울타리를 다시 지운다
                        if (!Rules.shouldWatch(Store.snap(app))) {
                            client.removeGeofences(pending(app))
                            Store.setFenceOn(app, false)
                            Store.setFenceSig(app, "")
                            return@addOnSuccessListener
                        }
                        if (!wasOn) Store.log(app, "경로 울타리를 켰어요 (${spots.size}곳)")
                        Store.setFenceSig(app, sig)
                        Store.setFenceOn(app, true)
                    }
                    .addOnFailureListener { e ->
                        Store.setFenceOn(app, false)
                        Store.log(app, "울타리를 못 켰어요: ${e.message ?: e.javaClass.simpleName}")
                        // 폰 위치가 꺼져 있던 때 등. 10분 뒤 다시 걸어 본다
                        WindowAlarm.retrySoon(app)
                    }
            }
            if (wasOn) {
                // 장소가 줄었을 때 옛 울타리가 남지 않게 지우고 다시 건다. 그사이 붙였거나 시간이 끝났으면 안 건다
                client.removeGeofences(pending(app)).addOnCompleteListener {
                    if (Rules.shouldWatch(Store.snap(app))) runCatching { add() }
                }
            } else {
                add()
            }
        } catch (e: Exception) {
            Store.log(app, "울타리를 못 켰어요: ${e.javaClass.simpleName}")
        }
    }

    private fun fence(id: String, g: Gate, r: Float, responsiveMs: Int): Geofence = Geofence.Builder()
        .setRequestId(id)
        .setCircularRegion(g.lat, g.lng, r)
        .setExpirationDuration(Geofence.NEVER_EXPIRE)
        .setTransitionTypes(Geofence.GEOFENCE_TRANSITION_ENTER)
        .setNotificationResponsiveness(responsiveMs)
        .build()

    /** 가장 가까운 지점과 거리(m) */
    fun nearest(gates: List<Gate>, lat: Double, lng: Double): Pair<Gate, Float>? = gates
        .map { g -> g to distance(lat, lng, g.lat, g.lng) }
        .minByOrNull { it.second }

    fun distance(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Float {
        val out = FloatArray(1)
        Location.distanceBetween(lat1, lng1, lat2, lng2, out)
        return out[0]
    }
}
