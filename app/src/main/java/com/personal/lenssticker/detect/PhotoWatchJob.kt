package com.personal.lenssticker.detect

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.provider.MediaStore
import com.personal.lenssticker.data.Store
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * 사진, 영상이 MediaStore 에 들어올 때만 시스템이 깨우는 작업 (콘텐츠 트리거).
 * 앱이 꺼져 있어도 되고, 평소에는 아무것도 돌지 않는다. 한 번 돌면 사라지므로 끝날 때 다시 건다.
 * 폰을 다시 켜면 사라지므로 BootReceiver 가 다시 건다.
 */
class PhotoWatchJob : JobService() {
    companion object {
        private const val ID = 41

        fun schedule(ctx: Context, force: Boolean = false) {
            val js = ctx.getSystemService(JobScheduler::class.java) ?: return
            if (!force && js.getPendingJob(ID) != null) return
            val flag = JobInfo.TriggerContentUri.FLAG_NOTIFY_FOR_DESCENDANTS
            val job = JobInfo.Builder(ID, ComponentName(ctx, PhotoWatchJob::class.java))
                .addTriggerContentUri(JobInfo.TriggerContentUri(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, flag))
                .addTriggerContentUri(JobInfo.TriggerContentUri(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, flag))
                // 연속 사진처럼 한꺼번에 들어오면 묶어서 한 번만 깬다
                .setTriggerContentUpdateDelay(3_000L)
                .setTriggerContentMaxDelay(30_000L)
                .build()
            js.schedule(job)
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onStartJob(params: JobParameters): Boolean {
        scope.launch {
            try {
                val before = Store.mediaCursor(applicationContext)
                PhotoScanner.scan(applicationContext)
                if (Store.mediaCursor(applicationContext) == before) {
                    delay(5_000L)
                    PhotoScanner.scan(applicationContext)
                }
            } catch (_: Exception) {
                // 다음 사진 때 다시 본다
            }
            jobFinished(params, false)
            schedule(applicationContext, force = true)
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean = true
}
