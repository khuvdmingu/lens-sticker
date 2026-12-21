package com.personal.lenssticker.ui

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.view.View
import android.widget.RemoteViews
import com.personal.lenssticker.MainActivity
import com.personal.lenssticker.R
import com.personal.lenssticker.data.LiveKind
import com.personal.lenssticker.data.LiveState
import com.personal.lenssticker.data.Store
import com.personal.lenssticker.place.ApproachService
import com.personal.lenssticker.remind.ActionReceiver
import com.personal.lenssticker.remind.Reminder

/**
 * 홈 화면 상태 위젯 (4x1). 켜짐, 꺼짐을 색과 이모지로 보여 주고, 켜져 있으면 '붙였어요' 단추를 단다.
 * 상태가 바뀌는 곳(뗌, 붙임, 길 보기 시작과 끝, 단계 알림, 알림 시간 경계)에서 [refresh] 를 부른다. 30분마다도 고친다.
 */
class StateWidget : AppWidgetProvider() {
    override fun onUpdate(ctx: Context, mgr: AppWidgetManager, ids: IntArray) {
        runCatching { mgr.updateAppWidget(ids, views(ctx.applicationContext)) }
        // 30분마다 오는 갱신 때 켜짐 표시 알림 글(오늘, 내일 등)도 같이 고친다
        runCatching {
            val app = ctx.applicationContext
            val watching = ApproachService.running
            Reminder.live(app, LiveState.of(app, Store.snap(app), watching), watching)
        }
    }

    companion object {
        private fun component(ctx: Context) = ComponentName(ctx, StateWidget::class.java)

        fun refresh(ctx: Context) {
            val app = ctx.applicationContext
            runCatching {
                val mgr = AppWidgetManager.getInstance(app)
                val ids = mgr.getAppWidgetIds(component(app))
                if (ids.isNotEmpty()) mgr.updateAppWidget(ids, views(app))
            }
            runCatching {
                val watching = ApproachService.running
                Reminder.live(app, LiveState.of(app, Store.snap(app), watching), watching)
            }
        }

        fun placed(ctx: Context): Boolean = runCatching {
            AppWidgetManager.getInstance(ctx).getAppWidgetIds(component(ctx.applicationContext)).isNotEmpty()
        }.getOrDefault(false)

        /** 홈 화면에 놓아 달라고 런처에 부탁한다 (런처가 확인 창을 띄운다) */
        fun requestPin(ctx: Context): Boolean = runCatching {
            val mgr = AppWidgetManager.getInstance(ctx)
            mgr.isRequestPinAppWidgetSupported && mgr.requestPinAppWidget(component(ctx.applicationContext), null, null)
        }.getOrDefault(false)

        fun accent(kind: LiveKind): Int = when (kind) {
            LiveKind.OFF -> 0xFF9AA1AD.toInt()
            LiveKind.ON -> 0xFFF0B25A.toInt()
            LiveKind.WATCHING -> 0xFF8C9EFF.toInt()
            LiveKind.ALERT, LiveKind.PROBLEM -> 0xFFFF7B72.toInt()
        }

        private fun views(ctx: Context): RemoteViews {
            val s = Store.snap(ctx)
            val live = LiveState.of(ctx, s, ApproachService.running)
            val v = RemoteViews(ctx.packageName, R.layout.widget_state)
            val bg = when (live.kind) {
                LiveKind.OFF -> R.drawable.widget_bg_off
                LiveKind.ON -> R.drawable.widget_bg_on
                LiveKind.WATCHING -> R.drawable.widget_bg_watch
                LiveKind.ALERT, LiveKind.PROBLEM -> R.drawable.widget_bg_alert
            }
            v.setInt(R.id.w_root, "setBackgroundResource", bg)
            v.setTextViewText(R.id.w_emoji, live.emoji)
            v.setTextViewText(R.id.w_word, live.word)
            v.setTextColor(R.id.w_word, accent(live.kind))
            v.setTextViewText(R.id.w_sub, live.sub)
            v.setOnClickPendingIntent(
                R.id.w_root,
                PendingIntent.getActivity(
                    ctx, 21,
                    Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                ),
            )
            if (s.armed) {
                v.setViewVisibility(R.id.w_btn, View.VISIBLE)
                v.setOnClickPendingIntent(
                    R.id.w_btn,
                    PendingIntent.getBroadcast(
                        ctx, 20,
                        Intent(ctx, ActionReceiver::class.java).setAction(ActionReceiver.DONE_WIDGET),
                        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                    ),
                )
            } else {
                v.setViewVisibility(R.id.w_btn, View.GONE)
            }
            return v
        }
    }
}
