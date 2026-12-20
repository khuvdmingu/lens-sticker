package com.personal.lenssticker

import android.app.Application
import com.personal.lenssticker.remind.Reminder

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        Reminder.ensureChannels(this)
    }
}
