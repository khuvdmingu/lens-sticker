package com.personal.lenssticker.remind

import android.Manifest
import android.annotation.SuppressLint
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.SystemClock
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.VibratorManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.personal.lenssticker.MainActivity
import com.personal.lenssticker.R
import com.personal.lenssticker.data.Rules
import com.personal.lenssticker.data.Store

/**
 * 알림과 진동. 진동은 알림 채널이 아니라 직접 알람 용도로 울린다 (무음 모드에서도 느껴지게, 두 번 울리지 않게).
 * 알림은 갤럭시 워치로도 간다.
 */
object Reminder {
    const val CH_REMIND = "remind"
    const val CH_WATCH = "watch"
    const val CH_STATE = "state"
    const val ID_REMIND = 10
    const val ID_WATCH = 11
    const val ID_STATE = 12

    /** 똑똑 뚜우, 두 번 (약 3초) */
    val PATTERN = longArrayOf(0, 160, 110, 160, 110, 620, 480, 160, 110, 160, 110, 620)

    private const val REPEAT_MS = 3 * 60_000L

    fun ensureChannels(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        val remind = NotificationChannel(CH_REMIND, "게이트 앞 스티커 알림", NotificationManager.IMPORTANCE_HIGH).apply {
            description = "평일 아침 게이트 앞에서 스티커를 붙이라고 알려요"
            enableVibration(false)
            setSound(null, null)
        }
        val watch = NotificationChannel(CH_WATCH, "게이트 가까이 살피는 중", NotificationManager.IMPORTANCE_LOW).apply {
            description = "게이트로 다가오는 몇 분 동안만 떠 있어요"
            setShowBadge(false)
        }
        val state = NotificationChannel(CH_STATE, "스티커 상태", NotificationManager.IMPORTANCE_LOW).apply {
            description = "스티커를 뗀 걸로 알았을 때 조용히 알려요"
            setShowBadge(false)
        }
        nm.createNotificationChannels(listOf(remind, watch, state))
    }

    private fun canPost(ctx: Context): Boolean =
        ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED &&
            NotificationManagerCompat.from(ctx).areNotificationsEnabled()

    private fun openCheck(ctx: Context): PendingIntent = PendingIntent.getActivity(
        ctx,
        1,
        Intent(ctx, MainActivity::class.java)
            .putExtra(MainActivity.EXTRA_OPEN, MainActivity.OPEN_CHECK)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun openHome(ctx: Context): PendingIntent = PendingIntent.getActivity(
        ctx,
        4,
        Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun action(ctx: Context, what: String, code: Int): PendingIntent = PendingIntent.getBroadcast(
        ctx,
        code,
        Intent(ctx, ActionReceiver::class.java).setAction(what),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    /** 게이트 앞 알림. [reason] 은 기록에만 남는다 (몇 m 앞에서 울렸나) */
    @SuppressLint("MissingPermission")
    fun fire(ctx: Context, reason: String, repeat: Boolean = false) {
        val s = Store.snap(ctx)
        val sides = Rules.sidesText(s.front, s.back)
        Store.log(ctx, if (repeat) "한 번 더 울렸어요" else "게이트 앞이라 울렸어요: $reason")
        vibrate(ctx)
        if (canPost(ctx)) {
            val check = openCheck(ctx)
            val n = NotificationCompat.Builder(ctx, CH_REMIND)
                .setSmallIcon(R.drawable.ic_stat)
                .setContentTitle("스티커 붙일 시간이에요")
                .setContentText("게이트 앞이에요. ${sides}에 스티커를 붙여 주세요")
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setCategory(NotificationCompat.CATEGORY_REMINDER)
                .setContentIntent(check)
                .addAction(0, "붙였는지 확인", check)
                .addAction(0, "붙였어요", action(ctx, ActionReceiver.DONE, 2))
                .setAutoCancel(true)
                .setOnlyAlertOnce(false)
                .build()
            NotificationManagerCompat.from(ctx).notify(ID_REMIND, n)
        }
        if (!repeat) {
            val am = ctx.getSystemService(AlarmManager::class.java)
            am?.setAndAllowWhileIdle(
                AlarmManager.ELAPSED_REALTIME_WAKEUP,
                SystemClock.elapsedRealtime() + REPEAT_MS,
                action(ctx, ActionReceiver.REPEAT, 3),
            )
        }
    }

    /** 뗀 걸로 알았을 때 조용한 알림 (소리, 진동 없음, 6시간 뒤 사라짐) */
    @SuppressLint("MissingPermission")
    fun armedNote(ctx: Context, text: String) {
        if (!canPost(ctx)) return
        val n = NotificationCompat.Builder(ctx, CH_STATE)
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle("스티커를 뗀 걸로 알았어요")
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText("$text\n평일 아침 게이트 앞에서 진동으로 알려 드릴게요."))
            .setContentIntent(openHome(ctx))
            .addAction(0, "아직 붙어 있어요", action(ctx, ActionReceiver.STILL_ON, 5))
            .setAutoCancel(true)
            .setSilent(true)
            .setTimeoutAfter(6 * 60 * 60_000L)
            .build()
        NotificationManagerCompat.from(ctx).notify(ID_STATE, n)
    }

    /** 정밀 위치를 도는 동안 떠 있는 알림 (포그라운드 서비스용) */
    fun watching(ctx: Context): Notification =
        NotificationCompat.Builder(ctx, CH_WATCH)
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle("게이트 가까이 왔는지 보는 중이에요")
            .setContentText("몇 분 안에 꺼져요")
            .setContentIntent(openHome(ctx))
            .setOngoing(true)
            .setSilent(true)
            .build()

    /** 시험 진동 */
    @SuppressLint("MissingPermission")
    fun test(ctx: Context) {
        vibrate(ctx)
        if (!canPost(ctx)) return
        val n = NotificationCompat.Builder(ctx, CH_REMIND)
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle("시험 진동이에요")
            .setContentText("게이트 앞에서는 이렇게 울려요")
            .setAutoCancel(true)
            .setTimeoutAfter(60_000L)
            .build()
        NotificationManagerCompat.from(ctx).notify(ID_REMIND, n)
    }

    /** 붙음이 되면 알림과 한 번 더 울림을 지운다 */
    fun cancel(ctx: Context) {
        NotificationManagerCompat.from(ctx).cancel(ID_REMIND)
        NotificationManagerCompat.from(ctx).cancel(ID_STATE)
        ctx.getSystemService(AlarmManager::class.java)?.cancel(action(ctx, ActionReceiver.REPEAT, 3))
    }

    fun vibrate(ctx: Context) {
        val v = ctx.getSystemService(VibratorManager::class.java)?.defaultVibrator ?: return
        if (!v.hasVibrator()) return
        v.vibrate(
            VibrationEffect.createWaveform(PATTERN, -1),
            VibrationAttributes.createForUsage(VibrationAttributes.USAGE_ALARM),
        )
    }
}
