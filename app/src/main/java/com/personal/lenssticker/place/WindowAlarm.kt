package com.personal.lenssticker.place

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.personal.lenssticker.data.Rules
import com.personal.lenssticker.data.Store
import com.personal.lenssticker.detect.PhotoScanner
import com.personal.lenssticker.ui.StateWidget
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.time.ZoneId

/**
 * 평일 알림 시간의 시작과 끝에 한 번씩 깬다 (정확하지 않은 알람 하나, 정확한 알람 권한 없음).
 * 시작 때: 놓친 사진이 있는지 훑고 울타리를 켠다. 끝날 때: 울타리를 지운다.
 * 게이트가 없으면 알람도 없다.
 */
class WindowAlarm : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val app = ctx.applicationContext
        val done = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                if (Rules.inWindow(Store.snap(app))) PhotoScanner.scan(app)
                GatePlace.sync(app)
                schedule(app)
                StateWidget.refresh(app)
            } finally {
                done.finish()
            }
        }
    }

    companion object {
        private fun pending(ctx: Context): PendingIntent = PendingIntent.getBroadcast(
            ctx,
            7,
            Intent(ctx, WindowAlarm::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        fun schedule(ctx: Context) {
            val app = ctx.applicationContext
            val am = app.getSystemService(AlarmManager::class.java) ?: return
            val s = Store.snap(app)
            if (s.gates.isEmpty()) {
                am.cancel(pending(app))
                return
            }
            val next = Rules.nextBoundary(s)
            val at = next.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli() + 5_000L
            // 폰이 밤새 가만히 있어도(잠자기) 울리게 AllowWhileIdle. 몇 분 늦을 수는 있다
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending(app))
        }
    }
}
