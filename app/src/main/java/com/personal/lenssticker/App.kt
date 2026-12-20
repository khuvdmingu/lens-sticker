package com.personal.lenssticker

import android.app.Application
import com.personal.lenssticker.data.DefaultRoute
import com.personal.lenssticker.place.GatePlace
import com.personal.lenssticker.place.WindowAlarm
import com.personal.lenssticker.remind.Reminder
import com.personal.lenssticker.ui.StateWidget

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        Reminder.ensureChannels(this)
        // 처음 열 때 회사 기본 경로와 회사 와이파이를 넣는다
        if (DefaultRoute.applyIfNeeded(this)) {
            GatePlace.sync(this)
            WindowAlarm.schedule(this)
        }
        StateWidget.refresh(this)
    }
}
