package com.personal.lenssticker.remind

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationManagerCompat
import com.personal.lenssticker.Sticker
import com.personal.lenssticker.data.Kind
import com.personal.lenssticker.data.Rules
import com.personal.lenssticker.data.Store
import com.personal.lenssticker.ui.StateWidget

/**
 * 알림 단추 (워치에서도 눌림).
 * - ✅ 붙였어요: 바로 붙음으로 바꾸고 오늘 남은 알림과 위치 보기를 모두 끈다
 * - ⏭ 타워에서 붙일게요: 오늘은 타워 전까지 조용히 (타워, 게이트 알림은 그대로)
 * - 3분 뒤 한 번 더 울림
 */
class ActionReceiver : BroadcastReceiver() {
    companion object {
        const val DONE = "com.personal.lenssticker.DONE"
        const val DONE_WIDGET = "com.personal.lenssticker.DONE_WIDGET"
        const val REPEAT = "com.personal.lenssticker.REPEAT"
        const val STILL_ON = "com.personal.lenssticker.STILL_ON"
        const val HOLD = "com.personal.lenssticker.HOLD"
        const val EXTRA_KIND = "kind"
        const val EXTRA_PLACE = "place"
    }

    override fun onReceive(ctx: Context, intent: Intent) {
        val app = ctx.applicationContext
        when (intent.action) {
            DONE -> {
                Reminder.tick(app)
                Sticker.markOn(app, "알림에서 '붙였어요'")
            }
            DONE_WIDGET -> {
                Reminder.tick(app)
                Sticker.markOn(app, "위젯에서 '붙였어요'")
            }
            STILL_ON -> {
                Reminder.tick(app)
                Sticker.markOn(app, "알림에서 '아직 붙어 있어요'")
            }
            HOLD -> {
                Reminder.tick(app)
                Store.setHold(app, Rules.today())
                NotificationManagerCompat.from(app).cancel(Reminder.ID_REMIND)
                val tower = Rules.towerName(Store.snap(app)) ?: "타워"
                Store.log(app, "⏭ 오늘은 ${tower}에서 붙이기로 했어요. 그 전까지 조용히 할게요")
                StateWidget.refresh(app)
            }
            REPEAT -> {
                val s = Store.snap(app)
                val kind = Kind.entries.firstOrNull { it.name == intent.getStringExtra(EXTRA_KIND) } ?: Kind.GATE
                val place = intent.getStringExtra(EXTRA_PLACE) ?: kind.label
                if (s.armed && s.remindedDay == Rules.today()) {
                    Reminder.stage(app, kind, place, "${s.repeatMin}분 뒤", final = true, repeat = true)
                }
            }
        }
    }
}
