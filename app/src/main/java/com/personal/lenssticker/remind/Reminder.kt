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
import com.personal.lenssticker.data.Kind
import com.personal.lenssticker.data.Rules
import com.personal.lenssticker.data.Store
import com.personal.lenssticker.ui.StateWidget

/**
 * 알림과 진동. 소리는 늘 없다. 진동은 알림 채널이 아니라 직접 알람 용도로 울린다
 * (무음 모드에서도 느껴지게, 두 번 울리지 않게). 알림은 갤럭시 워치로도 간다.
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
        val remind = NotificationChannel(CH_REMIND, "회사 가는 길 스티커 알림", NotificationManager.IMPORTANCE_HIGH).apply {
            description = "평일 아침 회사 가는 길 지점마다 진동으로 알려요 (소리 없음)"
            enableVibration(false)
            setSound(null, null)
        }
        val watch = NotificationChannel(CH_WATCH, "회사 가는 길 보는 중", NotificationManager.IMPORTANCE_LOW).apply {
            description = "회사 가는 동안만 떠 있어요"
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

    /** 단계마다 진동 모양 (소리는 늘 없음). 안쪽으로 갈수록 세게 */
    fun pattern(kind: Kind): LongArray = when (kind) {
        // 톡 톡
        Kind.EARLY -> longArrayOf(0, 120, 140, 120)
        // 톡톡 톡톡
        Kind.ENTRY, Kind.FOOD -> longArrayOf(0, 140, 100, 140, 360, 140, 100, 140)
        // 뚜우 뚜우
        Kind.TOWER -> longArrayOf(0, 420, 220, 420)
        // 똑똑 뚜우, 두 번
        Kind.GATE -> PATTERN
    }

    /** 알림 글 (제목, 본문). 눈에 띄게 이모지를 넣는다 */
    private fun words(kind: Kind, place: String, sides: String, repeat: Boolean): Pair<String, String> = when {
        repeat -> "🚨📸 아직 안 붙였어요! 🚨" to "🚪 $place 앞이에요. ${sides}에 스티커 붙여 주세요 🔒"
        kind == Kind.EARLY -> "🚌 $place 지나는 중 👀" to "📸 ${sides} 스티커 챙길 시간이에요. 곧 회사예요!"
        kind == Kind.ENTRY -> "🏁 $place, 거의 다 왔어요 ✋" to "📸 ${sides} 스티커를 미리 꺼내 두세요"
        kind == Kind.FOOD -> "🍱 밥 받고 나오면서 붙여요 🙌" to "📸 ${sides}에 스티커 붙이고 올라가요"
        kind == Kind.TOWER -> "🏢 $place 들어왔어요 🚨" to "🚪 게이트 전에 ${sides}에 스티커 붙여요! 지하에서 밥 받으면 받고 올라가면서요"
        else -> "🚨🚪 $place 앞이에요! 🚪🚨" to "🔒📸 ${sides} 스티커 붙였는지 꼭 봐요"
    }

    private fun repeatIntent(ctx: Context, kind: Kind, place: String): PendingIntent = PendingIntent.getBroadcast(
        ctx,
        3,
        Intent(ctx, ActionReceiver::class.java)
            .setAction(ActionReceiver.REPEAT)
            .putExtra(ActionReceiver.EXTRA_KIND, kind.name)
            .putExtra(ActionReceiver.EXTRA_PLACE, place),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    /**
     * 경로 단계 알림. 진동(알람 용도, 소리 없음) + 눈에 띄는 알림 (워치로도 감).
     * [quiet] 면 '타워에서 붙일게요'로 미룬 단계라 기록만 남긴다. [final] 이면 3분 뒤 한 번 더 울린다.
     * [reason] 은 기록에만 남는다 (몇 m 앞에서 울렸나).
     */
    @SuppressLint("MissingPermission")
    fun stage(ctx: Context, kind: Kind, place: String, reason: String, quiet: Boolean = false, final: Boolean = false, repeat: Boolean = false) {
        val s = Store.snap(ctx)
        val sides = Rules.sidesText(s.front, s.back)
        Store.log(
            ctx,
            when {
                repeat -> "${kind.emoji} 한 번 더 울렸어요"
                quiet -> "${kind.emoji} $place: 타워에서 붙이기로 해서 조용히 넘겼어요 ($reason)"
                else -> "${kind.emoji} $place 알림 ($reason)"
            },
        )
        if (quiet) return
        vibrate(ctx, pattern(kind))
        if (canPost(ctx)) {
            val (title, text) = words(kind, place, sides, repeat)
            val check = openCheck(ctx)
            val b = NotificationCompat.Builder(ctx, CH_REMIND)
                .setSmallIcon(R.drawable.ic_stat)
                .setContentTitle(title)
                .setContentText(text)
                .setStyle(NotificationCompat.BigTextStyle().bigText(text))
                .setColor(if (kind.ordinal >= Kind.TOWER.ordinal) 0xFFFF7B72.toInt() else 0xFFF0B25A.toInt())
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setCategory(NotificationCompat.CATEGORY_REMINDER)
                .setContentIntent(check)
                .setAutoCancel(true)
                .setSilent(false)
                .setOnlyAlertOnce(false)
                .setTimeoutAfter(if (final) 30 * 60_000L else 20 * 60_000L)
                .addAction(0, "✅ 붙였어요, 끄기", action(ctx, ActionReceiver.DONE, 2))
            val tower = Rules.towerName(s)
            if (tower != null && kind.ordinal < Kind.TOWER.ordinal) {
                b.addAction(0, "⏭ ${tower.take(8)}에서 붙일게요", action(ctx, ActionReceiver.HOLD, 6))
            }
            b.addAction(0, "🔍 확인", check)
            NotificationManagerCompat.from(ctx).notify(ID_REMIND, b.build())
        }
        StateWidget.refresh(ctx)
        if (final && !repeat) {
            ctx.getSystemService(AlarmManager::class.java)?.setAndAllowWhileIdle(
                AlarmManager.ELAPSED_REALTIME_WAKEUP,
                SystemClock.elapsedRealtime() + REPEAT_MS,
                repeatIntent(ctx, kind, place),
            )
        }
    }

    /** 뗀 걸로 알았을 때 조용한 알림 (소리, 진동 없음, 6시간 뒤 사라짐) */
    @SuppressLint("MissingPermission")
    fun armedNote(ctx: Context, text: String) {
        if (!canPost(ctx)) return
        val n = NotificationCompat.Builder(ctx, CH_STATE)
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle("📸 스티커를 뗀 걸로 알았어요")
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText("$text\n평일 아침 회사 가는 길에 진동으로 알려 드릴게요."))
            .setContentIntent(openHome(ctx))
            .addAction(0, "✅ 아직 붙어 있어요", action(ctx, ActionReceiver.STILL_ON, 5))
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
            .setContentTitle("🚌 회사 가는 길을 보는 중이에요")
            .setContentText("지점에 오면 진동으로 알려요. 길어도 50분이면 꺼져요")
            .setContentIntent(openHome(ctx))
            .addAction(0, "✅ 붙였어요, 전부 끄기", action(ctx, ActionReceiver.DONE, 2))
            .setOngoing(true)
            .setSilent(true)
            .build()

    /** 알림 미리 보기: 단계 하나를 그대로 보여 준다 (상태는 바꾸지 않는다) */
    @SuppressLint("MissingPermission")
    fun test(ctx: Context, kind: Kind) {
        val s = Store.snap(ctx)
        val place = s.gates.firstOrNull { it.kind == kind }?.name ?: kind.label
        vibrate(ctx, pattern(kind))
        if (!canPost(ctx)) return
        val (title, text) = words(kind, place, Rules.sidesText(s.front || !s.armed, s.back), false)
        val n = NotificationCompat.Builder(ctx, CH_REMIND)
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText("$text\n(미리 보기예요)"))
            .setColor(if (kind.ordinal >= Kind.TOWER.ordinal) 0xFFFF7B72.toInt() else 0xFFF0B25A.toInt())
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setTimeoutAfter(60_000L)
            .build()
        NotificationManagerCompat.from(ctx).notify(ID_REMIND, n)
    }

    /** 붙음이 되면 알림과 한 번 더 울림을 지운다 */
    fun cancel(ctx: Context) {
        NotificationManagerCompat.from(ctx).cancel(ID_REMIND)
        NotificationManagerCompat.from(ctx).cancel(ID_STATE)
        NotificationManagerCompat.from(ctx).cancel(ID_WATCH)
        ctx.getSystemService(AlarmManager::class.java)?.cancel(repeatIntent(ctx, Kind.GATE, ""))
    }

    /** 확인 단추를 눌렀을 때 짧게 한 번 */
    fun tick(ctx: Context) = vibrate(ctx, longArrayOf(0, 40))

    fun vibrate(ctx: Context, pattern: LongArray = PATTERN) {
        val v = ctx.getSystemService(VibratorManager::class.java)?.defaultVibrator ?: return
        if (!v.hasVibrator()) return
        v.vibrate(
            VibrationEffect.createWaveform(pattern, -1),
            VibrationAttributes.createForUsage(VibrationAttributes.USAGE_ALARM),
        )
    }
}
