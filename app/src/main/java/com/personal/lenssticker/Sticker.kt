package com.personal.lenssticker

import android.content.Context
import com.personal.lenssticker.data.Store
import com.personal.lenssticker.place.ApproachService
import com.personal.lenssticker.place.GatePlace
import com.personal.lenssticker.place.WindowAlarm
import com.personal.lenssticker.remind.Reminder
import com.personal.lenssticker.ui.StateWidget

/** 붙음, 뗌을 바꿀 때 울타리, 알람, 알림까지 같이 맞춘다 */
object Sticker {
    /** 붙였어요 = 전부 끄기: 붙음으로 바꾸고, 알림, 다시 울림, 정밀 위치, 울타리, 알림 시간 알람을 모두 끈다 */
    fun markOn(ctx: Context, why: String) {
        val app = ctx.applicationContext
        Store.clear(app, why)
        Reminder.cancel(app)
        if (ApproachService.stop(app)) Store.log(app, "🔒 정밀 위치도 껐어요")
        GatePlace.sync(app)
        WindowAlarm.schedule(app)
        StateWidget.refresh(app)
    }

    fun markOff(ctx: Context, why: String, front: Boolean = true, back: Boolean = true) {
        val app = ctx.applicationContext
        if (Store.arm(app, front, back, why, System.currentTimeMillis())) Store.log(app, "뗌으로 바꿨어요 ($why)")
        GatePlace.sync(app)
        WindowAlarm.schedule(app)
        StateWidget.refresh(app)
    }

    /** 오늘은 쉬어요 (재택, 휴가): 오늘 알림과 위치를 끈다. [on] 이 false 면 되돌린다 */
    fun rest(ctx: Context, on: Boolean) {
        val app = ctx.applicationContext
        Store.setRest(app, if (on) com.personal.lenssticker.data.Rules.today() else "")
        if (on) {
            ApproachService.stop(app)
            Reminder.cancel(app)
        }
        Store.log(app, if (on) "😴 오늘은 쉬는 날로 했어요. 오늘은 알리지 않아요" else "오늘 쉬기를 취소했어요")
        GatePlace.sync(app)
        WindowAlarm.schedule(app)
        StateWidget.refresh(app)
    }

    /** 처음 켤 때, 다시 켜졌을 때, 앱을 열 때: 감지와 알람을 다시 건다 */
    fun rearm(ctx: Context) {
        val app = ctx.applicationContext
        com.personal.lenssticker.detect.PhotoWatchJob.schedule(app)
        GatePlace.sync(app)
        WindowAlarm.schedule(app)
        StateWidget.refresh(app)
    }
}
