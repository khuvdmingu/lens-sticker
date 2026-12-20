package com.personal.lenssticker.remind

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.personal.lenssticker.Sticker
import com.personal.lenssticker.data.Rules
import com.personal.lenssticker.data.Store

/** 알림 단추('붙였어요', '아직 붙어 있어요')와 3분 뒤 한 번 더 울림 */
class ActionReceiver : BroadcastReceiver() {
    companion object {
        const val DONE = "com.personal.lenssticker.DONE"
        const val REPEAT = "com.personal.lenssticker.REPEAT"
        const val STILL_ON = "com.personal.lenssticker.STILL_ON"
    }

    override fun onReceive(ctx: Context, intent: Intent) {
        val app = ctx.applicationContext
        when (intent.action) {
            DONE -> Sticker.markOn(app, "알림에서 '붙였어요'")
            STILL_ON -> Sticker.markOn(app, "알림에서 '아직 붙어 있어요'")
            REPEAT -> {
                val s = Store.snap(app)
                if (s.armed && s.remindedDay == Rules.today()) Reminder.fire(app, "3분 뒤", repeat = true)
            }
        }
    }
}
