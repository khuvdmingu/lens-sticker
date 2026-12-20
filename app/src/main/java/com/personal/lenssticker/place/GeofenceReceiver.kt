package com.personal.lenssticker.place

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.google.android.gms.location.Geofence
import com.google.android.gms.location.GeofenceStatusCodes
import com.google.android.gms.location.GeofencingEvent
import com.personal.lenssticker.data.Rules
import com.personal.lenssticker.data.Store

/** 게이트 울타리에 들어왔을 때. 조건이 맞으면 정밀 위치를 몇 분만 켠다 */
class GeofenceReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val app = ctx.applicationContext
        val ev = GeofencingEvent.fromIntent(intent) ?: return
        if (ev.hasError()) {
            Store.log(app, "울타리 오류: ${GeofenceStatusCodes.getStatusCodeString(ev.errorCode)}")
            return
        }
        if (ev.geofenceTransition != Geofence.GEOFENCE_TRANSITION_ENTER) return
        val s = Store.snap(app)
        if (!Rules.shouldWatch(s)) return
        val ids = ev.triggeringGeofences?.joinToString(",") { it.requestId }.orEmpty()
        Store.log(app, if ("inner" in ids) "게이트 250m 안으로 들어왔어요" else "게이트 1km 안으로 들어왔어요")
        // 울타리 들어옴은 백그라운드에서 포그라운드 서비스를 켤 수 있는 예외다
        ApproachService.start(app)
    }
}
