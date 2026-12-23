package com.personal.lenssticker.place

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.google.android.gms.location.Geofence
import com.google.android.gms.location.GeofenceStatusCodes
import com.google.android.gms.location.GeofencingEvent
import com.personal.lenssticker.data.Rules
import com.personal.lenssticker.data.Store

/** 경로 울타리에 들어왔을 때. 조건이 맞으면 정밀 위치를 켠다 */
class GeofenceReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val app = ctx.applicationContext
        val ev = GeofencingEvent.fromIntent(intent) ?: return
        if (ev.hasError()) {
            Store.log(app, "울타리 오류: ${GeofenceStatusCodes.getStatusCodeString(ev.errorCode)}")
            // 폰 위치를 끄면 Play 서비스가 울타리를 모두 지운다. 다음에 맞출 때 '처음 켜기'로 다시 넣게 한다
            if (ev.errorCode == GeofenceStatusCodes.GEOFENCE_NOT_AVAILABLE) {
                Store.setFenceOn(app, false)
                // 앱을 안 열면 다음 시간 경계까지 울타리가 없으니 10분 뒤 다시 걸어 본다
                WindowAlarm.retrySoon(app)
            }
            return
        }
        if (ev.geofenceTransition != Geofence.GEOFENCE_TRANSITION_ENTER) return
        val s = Store.snap(app)
        if (!Rules.shouldWatch(s)) return
        val ids = ev.triggeringGeofences?.map { it.requestId }.orEmpty()
        val names = ids.mapNotNull { id ->
            if (id == "wake") "회사 2.5km" else id.removePrefix("s").toIntOrNull()?.let { s.gates.getOrNull(it) }?.let { "${it.kind.emoji} ${it.name}" }
        }
        if (!ApproachService.running) Store.log(app, "울타리 들어옴: ${names.joinToString(", ").ifEmpty { "?" }}")
        // 울타리 들어옴은 백그라운드에서 포그라운드 서비스를 켤 수 있는 예외다
        ApproachService.start(app)
    }
}
