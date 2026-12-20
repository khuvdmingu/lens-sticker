package com.personal.lenssticker.detect

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.BaseColumns
import android.provider.MediaStore
import android.util.Size
import androidx.core.content.ContextCompat
import androidx.exifinterface.media.ExifInterface
import com.personal.lenssticker.check.LumaGrid
import com.personal.lenssticker.data.Rules
import com.personal.lenssticker.data.Store
import com.personal.lenssticker.place.GatePlace
import com.personal.lenssticker.place.WindowAlarm
import com.personal.lenssticker.remind.Reminder
import com.personal.lenssticker.ui.StateWidget
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max

/**
 * 마지막으로 본 뒤 새로 들어온 사진과 영상을 훑어, 이 폰 카메라로 방금 찍은 것이 있으면 뗌으로 바꾼다.
 * 카메라 앱이 찍어 저장한 것만 센다. 다운로드, 스크린샷과 화면 녹화, 메신저로 받은 사진, 갤러리에서 고친 사본,
 * 다른 기기 사진, 30분보다 오래된 사진, 까만 사진은 거른다.
 */
object PhotoScanner {
    private val mutex = Mutex()

    /** 찍은 시각이 지금에서 이만큼 안이어야 '방금 찍은' 사진 */
    private const val RECENT_MS = 30 * 60_000L

    /** 영상은 길게 찍을 수 있어서 넉넉히 */
    private const val RECENT_VIDEO_MS = 3 * 60 * 60_000L

    private data class Found(val at: Long, val side: Side, val what: String)

    fun canReadImages(ctx: Context) = granted(ctx, Manifest.permission.READ_MEDIA_IMAGES)

    fun canReadVideos(ctx: Context) = granted(ctx, Manifest.permission.READ_MEDIA_VIDEO)

    private fun granted(ctx: Context, p: String) =
        ContextCompat.checkSelfPermission(ctx, p) == PackageManager.PERMISSION_GRANTED

    suspend fun scan(ctx: Context) = withContext(Dispatchers.IO) {
        mutex.withLock { scanLocked(ctx.applicationContext) }
    }

    private fun scanLocked(ctx: Context) {
        if (!canReadImages(ctx) && !canReadVideos(ctx)) return
        val cursor0 = Store.mediaCursor(ctx)
        val nowSec = System.currentTimeMillis() / 1000
        if (cursor0 < 0) {
            Store.setMediaCursor(ctx, nowSec)
            return
        }
        val s = Store.snap(ctx)
        // 이미 앞뒤 둘 다 뗌이면 사진을 열어 볼 필요가 없다 (커서만 옮긴다)
        val needLook = !(s.armed && s.front && s.back)
        var maxAdded = cursor0
        val found = mutableListOf<Found>()

        if (canReadImages(ctx)) {
            maxAdded = max(maxAdded, query(ctx, MediaStore.Images.Media.EXTERNAL_CONTENT_URI, cursor0) { id, added, taken, path, owner ->
                if (needLook && nowSec - added < 2 * 3600) judgeImage(ctx, id, added, taken, path, owner)?.let(found::add)
            })
        }
        if (canReadVideos(ctx)) {
            maxAdded = max(maxAdded, query(ctx, MediaStore.Video.Media.EXTERNAL_CONTENT_URI, cursor0) { id, added, taken, path, owner ->
                if (needLook) judgeVideo(ctx, id, added, taken, path, owner)?.let(found::add)
            })
        }
        if (maxAdded != cursor0) Store.setMediaCursor(ctx, maxAdded)
        if (found.isEmpty()) return

        val front = found.any { it.side != Side.BACK }
        val back = found.any { it.side != Side.FRONT }
        val first = found.minBy { it.at }
        val sideText = Rules.sidesText(front, back)
        val newly = Store.arm(ctx, front, back, first.what, first.at)
        if (newly) {
            Store.log(ctx, "${first.what}을 보고 뗀 걸로 알았어요 ($sideText)")
            Reminder.armedNote(ctx, "${Rules.whenText(first.at)} ${first.what}을 보고 알았어요 ($sideText)")
        } else if ((front && !s.front) || (back && !s.back)) {
            Store.log(ctx, "${first.what}을 보고 뗀 쪽을 더했어요 ($sideText)")
        }
        GatePlace.sync(ctx)
        WindowAlarm.schedule(ctx)
        StateWidget.refresh(ctx)
    }

    /** DATE_ADDED 가 커서보다 큰 줄을 차례로 넘기고, 본 것 중 가장 큰 DATE_ADDED 를 돌려준다 */
    private fun query(
        ctx: Context,
        uri: Uri,
        after: Long,
        each: (id: Long, added: Long, taken: Long, path: String, owner: String?) -> Unit,
    ): Long {
        var maxAdded = after
        val cols = arrayOf(
            BaseColumns._ID,
            MediaStore.MediaColumns.DATE_ADDED,
            MediaStore.MediaColumns.DATE_TAKEN,
            MediaStore.MediaColumns.RELATIVE_PATH,
            MediaStore.MediaColumns.OWNER_PACKAGE_NAME,
        )
        runCatching {
            ctx.contentResolver.query(
                uri,
                cols,
                "${MediaStore.MediaColumns.DATE_ADDED} > ?",
                arrayOf(after.toString()),
                "${MediaStore.MediaColumns.DATE_ADDED} ASC",
            )?.use { c ->
                val iId = c.getColumnIndexOrThrow(BaseColumns._ID)
                val iAdded = c.getColumnIndexOrThrow(MediaStore.MediaColumns.DATE_ADDED)
                val iTaken = c.getColumnIndex(MediaStore.MediaColumns.DATE_TAKEN)
                val iPath = c.getColumnIndex(MediaStore.MediaColumns.RELATIVE_PATH)
                val iOwner = c.getColumnIndex(MediaStore.MediaColumns.OWNER_PACKAGE_NAME)
                while (c.moveToNext()) {
                    val added = c.getLong(iAdded)
                    maxAdded = max(maxAdded, added)
                    val taken = if (iTaken >= 0 && !c.isNull(iTaken)) c.getLong(iTaken) else 0L
                    val path = if (iPath >= 0) c.getString(iPath) ?: "" else ""
                    val owner = if (iOwner >= 0) c.getString(iOwner) else null
                    runCatching { each(c.getLong(iId), added, taken, path, owner) }
                }
            }
        }
        return maxAdded
    }

    private fun isScreenCapture(path: String): Boolean {
        val p = path.lowercase()
        return "screenshot" in p || "screen record" in p || "screenrecord" in p || "screen_record" in p
    }

    /** 찍는 앱: 삼성 카메라(com.sec.android.app.camera) 같은 카메라 앱, Expert RAW, 사진 코치 */
    private fun isCameraApp(owner: String?): Boolean {
        val o = owner?.lowercase() ?: return false
        return "camera" in o || "galaxyraw" in o || "photocoach" in o
    }

    /** 카메라 앱이 저장하는 폴더 (DCIM/Screenshots 같은 다른 DCIM 폴더는 아니다) */
    private fun isCameraFolder(path: String): Boolean {
        val p = path.lowercase()
        return p.startsWith("dcim/camera") || p.startsWith("pictures/photocoach")
    }

    private fun isDownload(path: String): Boolean = path.lowercase().let { it.startsWith("download") || "/download" in it }

    /**
     * 카메라로 찍은 것인가: 스크린샷과 다운로드가 아니고, 카메라 앱이 저장했거나
     * (저장한 앱을 모르면) 카메라 폴더에 있는 것. 갤러리, 메신저, 브라우저가 저장한 것은 아니다.
     */
    private fun isCameraShot(path: String, owner: String?): Boolean {
        if (isScreenCapture(path) || isDownload(path)) return false
        if (owner != null) return isCameraApp(owner)
        return isCameraFolder(path)
    }

    private fun judgeImage(ctx: Context, id: Long, added: Long, taken: Long, path: String, owner: String?): Found? {
        if (!isCameraShot(path, owner)) return null
        val uri = ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id)
        val exif = runCatching { ctx.contentResolver.openInputStream(uri)?.use { ExifInterface(it) } }.getOrNull()

        val at = exifTime(exif) ?: taken.takeIf { it > 0 } ?: (added * 1000)
        if (abs(System.currentTimeMillis() - at) > RECENT_MS) return null

        val model = exif?.getAttribute(ExifInterface.TAG_MODEL)?.trim()
        if (!model.isNullOrBlank() && !model.equals(Build.MODEL, ignoreCase = true)) {
            Store.log(ctx, "다른 기기 사진이라 넘겼어요 ($model)")
            return null
        }
        // 저장한 앱을 모르는 사진은 이 폰 기종 이름이 EXIF 에 있어야 카메라로 찍은 것으로 본다
        if (owner == null && model.isNullOrBlank()) return null
        if (isDark(ctx, uri)) {
            Store.log(ctx, "까만 사진은 넘겼어요 (스티커를 붙인 채 찍힌 것 같아요)")
            return null
        }
        return Found(at, CameraSides.guess(ctx, exif), "사진")
    }

    private fun judgeVideo(ctx: Context, id: Long, added: Long, taken: Long, path: String, owner: String?): Found? {
        if (!isCameraShot(path, owner)) return null
        val at = taken.takeIf { it > 0 } ?: (added * 1000)
        if (abs(System.currentTimeMillis() - at) > RECENT_VIDEO_MS) return null
        val uri = ContentUris.withAppendedId(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, id)
        if (isDark(ctx, uri)) {
            Store.log(ctx, "까만 영상은 넘겼어요 (스티커를 붙인 채 찍힌 것 같아요)")
            return null
        }
        // 영상은 EXIF 가 없어 앞뒤를 모른다 → 둘 다
        return Found(at, Side.UNKNOWN, "영상")
    }

    /** 96px 썸네일이 아주 어둡고 결이 없으면 까만 사진 */
    private fun isDark(ctx: Context, uri: Uri): Boolean {
        val bmp = runCatching { ctx.contentResolver.loadThumbnail(uri, Size(96, 96), null) }.getOrNull() ?: return false
        val g = LumaGrid.fromBitmap(bmp)
        bmp.recycle()
        return g.mean < 16f && g.edge < 3f
    }

    private fun exifTime(exif: ExifInterface?): Long? {
        val s = exif?.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL)
            ?: exif?.getAttribute(ExifInterface.TAG_DATETIME)
            ?: return null
        return runCatching { SimpleDateFormat("yyyy:MM:dd HH:mm:ss", Locale.US).parse(s.trim())?.time }.getOrNull()
    }
}
