package com.personal.lenssticker

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.personal.lenssticker.detect.PhotoWatchJob

/**
 * 폰을 다시 켰거나 앱을 업데이트했을 때. 콘텐츠 트리거 작업과 지오펜스는 다시 켜면 사라지므로 다시 건다.
 * (보내는 쪽이 시스템뿐인 보호된 방송이라 exported 여도 남이 흉내 낼 수 없다)
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED -> {
                PhotoWatchJob.schedule(ctx.applicationContext, force = true)
                // 다시 켜면 울타리가 지워져 있으니 '처음 켜기'로 넣는다 (이미 안에 있으면 바로 한 번 알림)
                com.personal.lenssticker.data.Store.setFenceOn(ctx, false)
                Sticker.rearm(ctx)
            }
        }
    }
}
