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
import com.personal.lenssticker.data.Rules
import com.personal.lenssticker.data.Store

/**
 * 게이트 울타리. 뗌이면서 평일 알림 시간 안일 때만 켜고, 그 밖에는 지운다 (배터리).
 * 게이트마다 큰 울타리 1km 와 안쪽 울타리 250m. 들어오면 [GeofenceReceiver] 가 정밀 위치를 잠깐 켠다.
 */
object GatePlace {
    const val OUTER_M = 1000f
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
                if (wasOn) {
                    Store.setFenceOn(app, false)
                    Store.log(app, "게이트 울타리를 껐어요")
                }
                return
            }
            val fences = s.gates.flatMapIndexed { i, g ->
                listOf(fence("g$i-outer", g, OUTER_M), fence("g$i-inner", g, INNER_M))
            }
            val req = GeofencingRequest.Builder()
                // 켤 때 이미 안에 있으면 바로 한 번 알려 준다 (알림 시간이 시작될 때 게이트 근처인 경우)
                .setInitialTrigger(GeofencingRequest.INITIAL_TRIGGER_ENTER)
                .addGeofences(fences)
                .build()
            client.addGeofences(req, pending(app))
                .addOnSuccessListener {
                    if (!wasOn) Store.log(app, "게이트 울타리를 켰어요 (${s.gates.size}곳)")
                    Store.setFenceOn(app, true)
                }
                .addOnFailureListener { e ->
                    Store.setFenceOn(app, false)
                    Store.log(app, "울타리를 못 켰어요: ${e.message ?: e.javaClass.simpleName}")
                }
        } catch (e: Exception) {
            Store.log(app, "울타리를 못 켰어요: ${e.javaClass.simpleName}")
        }
    }

    private fun fence(id: String, g: Gate, r: Float): Geofence = Geofence.Builder()
        .setRequestId(id)
        .setCircularRegion(g.lat, g.lng, r)
        .setExpirationDuration(Geofence.NEVER_EXPIRE)
        .setTransitionTypes(Geofence.GEOFENCE_TRANSITION_ENTER)
        .setNotificationResponsiveness(30_000)
        .build()

    /** 가장 가까운 게이트와 거리(m) */
    fun nearest(gates: List<Gate>, lat: Double, lng: Double): Pair<Gate, Float>? = gates
        .map { g -> g to distance(lat, lng, g.lat, g.lng) }
        .minByOrNull { it.second }

    fun distance(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Float {
        val out = FloatArray(1)
        Location.distanceBetween(lat1, lng1, lat2, lng2, out)
        return out[0]
    }
}
