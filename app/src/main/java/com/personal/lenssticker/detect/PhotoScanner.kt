package com.personal.lenssticker.detect

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.BaseColumns
import android.provider.MediaStore
import android.util.Size
import androidx.core.content.ContextCompat
import androidx.exifinterface.media.ExifInterface
import com.personal.lenssticker.check.LumaGrid
import com.personal.lenssticker.data.DarkPhoto
import com.personal.lenssticker.data.Rules
import com.personal.lenssticker.data.Snap
import com.personal.lenssticker.data.Store
import com.personal.lenssticker.data.Sun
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
 * 마지막으로 본 뒤 새로 들어온 사진과 영상을 훑어, 카메라로 방금 찍은 것이 있으면 뗌으로 바꾼다.
 * 카메라 앱이 저장한 것만 센다. 저장한 앱을 모르면 카메라 폴더(DCIM/Camera)에 있는 것만. 기종은 가리지 않는다 (12-20 결정).
 * 거르는 것: 다운로드, 스크린샷과 화면 녹화, 메신저나 갤러리가 저장한 것, 30분보다 오래된 사진.
 * 까만 사진은 설정([DarkPhoto])대로: 밤이면 뗌, 아니면 알림으로 묻기가 기본.
 */
object PhotoScanner {
    private val mutex = Mutex()

    /** 찍은 시각이 지금에서 이만큼 안이어야 '방금 찍은' 사진 */
    private const val RECENT_MS = 30 * 60_000L

    /** 영상은 길게 찍을 수 있어서 넉넉히 */
    private const val RECENT_VIDEO_MS = 3 * 60 * 60_000L

    private data class Found(val at: Long, val side: Side, val what: String)

    /**
     * 판정 하나. [found] 가 있으면 뗌, 없으면 [why] 가 넘긴 까닭. [log] 는 기록에 남길 문장.
     * [ask] 가 있으면 까만 사진이라 알림으로 물어볼 것
     */
    private class Verdict(val found: Found?, val why: String, val log: String? = null, val ask: Found? = null)

    /** 사진, 동영상 접근: 모두 허용, 선택한 것만, 없음 */
    enum class Access(val text: String) {
        FULL("모두 허용"),
        PARTIAL("선택한 사진만 허용 (새 사진을 못 봐요)"),
        NONE("허용 안 됨"),
    }

    fun canReadImages(ctx: Context) = granted(ctx, Manifest.permission.READ_MEDIA_IMAGES)

    fun canReadVideos(ctx: Context) = granted(ctx, Manifest.permission.READ_MEDIA_VIDEO)

    fun access(ctx: Context): Access = when {
        canReadImages(ctx) -> Access.FULL
        granted(ctx, Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED) -> Access.PARTIAL
        else -> Access.NONE
    }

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
        // 커서 2분 앞까지 다시 훑고 이미 본 것은 건너뛴다 (같은 초에 들어온 사진, 늦게 저장이 끝난 사진을 놓치지 않게)
        val seenText = Store.mediaSeen(ctx)
        val seen = MediaSeen.decode(seenText ?: "").toMutableMap()
        val lower = MediaSeen.lower(cursor0, seenText != null)
        var maxAdded = cursor0
        val found = mutableListOf<Found>()
        val asks = mutableListOf<Found>()

        if (canReadImages(ctx)) {
            maxAdded = max(maxAdded, query(ctx, MediaStore.Images.Media.EXTERNAL_CONTENT_URI, lower) { id, added, taken, path, owner ->
                if (seen.put(id, added) != null) return@query
                if (needLook && nowSec - added < 2 * 3600) {
                    val v = judgeImage(ctx, s, id, added, taken, path, owner)
                    v.log?.let { Store.log(ctx, it) }
                    v.found?.let(found::add)
                    v.ask?.let(asks::add)
                }
            })
        }
        if (canReadVideos(ctx)) {
            maxAdded = max(maxAdded, query(ctx, MediaStore.Video.Media.EXTERNAL_CONTENT_URI, lower) { id, added, taken, path, owner ->
                if (seen.put(id, added) != null) return@query
                if (needLook) {
                    val v = judgeVideo(ctx, s, id, added, taken, path, owner)
                    v.log?.let { Store.log(ctx, it) }
                    v.found?.let(found::add)
                    v.ask?.let(asks::add)
                }
            })
        }
        if (maxAdded != cursor0) Store.setMediaCursor(ctx, maxAdded)
        Store.setMediaSeen(ctx, MediaSeen.encode(MediaSeen.prune(seen, maxAdded)))
        // 붙였어요를 누르기 전에 찍은 것은 세지 않는다 (사진 감지 작업이 늦게 돌아도 막 붙인 걸 다시 켜지 않게)
        val late = found.count { it.at <= s.clearedAt } + asks.count { it.at <= s.clearedAt }
        found.removeAll { it.at <= s.clearedAt }
        asks.removeAll { it.at <= s.clearedAt }
        if (late > 0) Store.log(ctx, "붙였어요를 누르기 전에 찍은 사진 ${late}장은 넘겼어요")
        if (found.isEmpty() && asks.isNotEmpty()) {
            // 다른 사진으로 이미 뗌이 되면 물을 필요가 없다. 물을 때는 까만 것들을 한 알림으로
            val first = asks.minBy { it.at }
            val front = asks.any { it.side != Side.BACK }
            val back = asks.any { it.side != Side.FRONT }
            Store.log(ctx, "🌑 까만 ${first.what}${Rules.iGa(first.what)} 들어와서 뗐는지 알림으로 물어봤어요")
            Reminder.darkAsk(ctx, first.what, first.at, front, back)
        }
        if (found.isEmpty()) return

        val front = found.any { it.side != Side.BACK }
        val back = found.any { it.side != Side.FRONT }
        val first = found.minBy { it.at }
        val sideText = Rules.sidesText(front, back)
        val newly = Store.arm(ctx, front, back, first.what, first.at)
        if (newly) {
            Store.log(ctx, "📸 ${first.what}을 보고 뗀 걸로 알았어요 ($sideText)")
            Reminder.armedNote(ctx, "${Rules.whenText(first.at)} ${first.what}을 보고 알았어요 ($sideText)")
        } else if ((front && !s.front) || (back && !s.back)) {
            Store.log(ctx, "📸 ${first.what}을 보고 뗀 쪽을 더했어요 ($sideText)")
        }
        GatePlace.sync(ctx)
        WindowAlarm.schedule(ctx)
        StateWidget.refresh(ctx)
    }

    /**
     * 사진 감지 점검: 최근 사진과 영상 [n] 개를 어떻게 판정하는지 보여 준다 (상태는 바꾸지 않는다).
     * 설정 화면에서 '왜 안 켜지나'를 볼 때 쓴다.
     */
    suspend fun diagnose(ctx: Context, n: Int = 6): List<String> = withContext(Dispatchers.IO) {
        val app = ctx.applicationContext
        val s = Store.snap(app)
        val out = mutableListOf<String>()
        out += "사진, 동영상 접근: ${access(app).text}"
        out += "까만 사진: ${s.dark.emoji} ${s.dark.label}"
        if (!canReadImages(app) && !canReadVideos(app)) return@withContext out
        val rows = mutableListOf<Pair<Long, String>>()
        fun collect(uri: Uri, video: Boolean) {
            latest(app, uri, n) { id, added, taken, path, owner ->
                val v = if (video) judgeVideo(app, s, id, added, taken, path, owner) else judgeImage(app, s, id, added, taken, path, owner)
                val mark = when {
                    v.found != null -> "✅"
                    v.ask != null -> "🔔"
                    else -> "⏭"
                }
                val kind = if (video) "영상" else "사진"
                rows += added to "$mark ${Rules.shortText(added * 1000)} $kind, ${path.ifBlank { "폴더 모름" }}: ${v.why}"
            }
        }
        if (canReadImages(app)) collect(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, false)
        if (canReadVideos(app)) collect(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, true)
        if (rows.isEmpty()) out += "최근 사진이 없어요"
        out += rows.sortedByDescending { it.first }.take(n).map { it.second }
        out
    }

    private val COLS = arrayOf(
        BaseColumns._ID,
        MediaStore.MediaColumns.DATE_ADDED,
        MediaStore.MediaColumns.DATE_TAKEN,
        MediaStore.MediaColumns.RELATIVE_PATH,
        MediaStore.MediaColumns.OWNER_PACKAGE_NAME,
    )

    /** DATE_ADDED 가 커서보다 큰 줄을 차례로 넘기고, 본 것 중 가장 큰 DATE_ADDED 를 돌려준다 */
    private fun query(
        ctx: Context,
        uri: Uri,
        after: Long,
        each: (id: Long, added: Long, taken: Long, path: String, owner: String?) -> Unit,
    ): Long {
        var maxAdded = after
        runCatching {
            ctx.contentResolver.query(
                uri,
                COLS,
                "${MediaStore.MediaColumns.DATE_ADDED} > ?",
                arrayOf(after.toString()),
                "${MediaStore.MediaColumns.DATE_ADDED} ASC",
            )?.use { c ->
                read(c, Int.MAX_VALUE) { id, added, taken, path, owner ->
                    maxAdded = max(maxAdded, added)
                    each(id, added, taken, path, owner)
                }
            }
        }
        return maxAdded
    }

    /** 가장 최근 [n] 개 */
    private fun latest(
        ctx: Context,
        uri: Uri,
        n: Int,
        each: (id: Long, added: Long, taken: Long, path: String, owner: String?) -> Unit,
    ) {
        runCatching {
            ctx.contentResolver.query(uri, COLS, null, null, "${MediaStore.MediaColumns.DATE_ADDED} DESC")?.use { c ->
                read(c, n, each)
            }
        }
    }

    private fun read(
        c: android.database.Cursor,
        limit: Int,
        each: (id: Long, added: Long, taken: Long, path: String, owner: String?) -> Unit,
    ) {
        val iId = c.getColumnIndexOrThrow(BaseColumns._ID)
        val iAdded = c.getColumnIndexOrThrow(MediaStore.MediaColumns.DATE_ADDED)
        val iTaken = c.getColumnIndex(MediaStore.MediaColumns.DATE_TAKEN)
        val iPath = c.getColumnIndex(MediaStore.MediaColumns.RELATIVE_PATH)
        val iOwner = c.getColumnIndex(MediaStore.MediaColumns.OWNER_PACKAGE_NAME)
        var count = 0
        while (count < limit && c.moveToNext()) {
            count++
            val added = c.getLong(iAdded)
            val taken = if (iTaken >= 0 && !c.isNull(iTaken)) c.getLong(iTaken) else 0L
            val path = if (iPath >= 0) c.getString(iPath) ?: "" else ""
            val owner = if (iOwner >= 0) c.getString(iOwner) else null
            runCatching { each(c.getLong(iId), added, taken, path, owner) }
        }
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

    /** 카메라로 찍은 게 아니면 그 까닭 (null 이면 카메라로 찍은 것) */
    private fun notCamera(path: String, owner: String?): String? = when {
        isScreenCapture(path) -> "스크린샷이나 화면 녹화"
        isDownload(path) -> "다운로드"
        isCameraApp(owner) -> null
        // 저장한 앱을 모를 때만 폴더로 본다. 갤러리에서 고친 사본이나 동기화된 사진은 카메라 폴더에 있어도 뺀다
        owner.isNullOrBlank() && isCameraFolder(path) -> null
        else -> "카메라로 찍은 게 아님 (저장한 앱 ${owner ?: "모름"})"
    }

    private fun judgeImage(ctx: Context, s: Snap, id: Long, added: Long, taken: Long, path: String, owner: String?): Verdict {
        notCamera(path, owner)?.let { return Verdict(null, it) }
        val uri = ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id)
        val exif = runCatching { ctx.contentResolver.openInputStream(uri)?.use { ExifInterface(it) } }.getOrNull()
        val at = exifTime(exif) ?: taken.takeIf { it > 0 } ?: (added * 1000)
        if (abs(System.currentTimeMillis() - at) > RECENT_MS) return Verdict(null, "찍은 지 30분이 지났어요")
        val f = Found(at, CameraSides.guess(ctx, exif), "사진")
        if (isDark(ctx, uri)) return dark(s, f)
        return Verdict(f, "카메라 사진이라 뗌으로 봐요")
    }

    private fun judgeVideo(ctx: Context, s: Snap, id: Long, added: Long, taken: Long, path: String, owner: String?): Verdict {
        notCamera(path, owner)?.let { return Verdict(null, it) }
        val at = taken.takeIf { it > 0 } ?: (added * 1000)
        if (abs(System.currentTimeMillis() - at) > RECENT_VIDEO_MS) return Verdict(null, "찍은 지 3시간이 지났어요")
        val uri = ContentUris.withAppendedId(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, id)
        // 영상은 EXIF 가 없어 앞뒤를 모른다 → 둘 다
        val f = Found(at, Side.UNKNOWN, "영상")
        if (isDark(ctx, uri)) return dark(s, f)
        return Verdict(f, "카메라 영상이라 뗌으로 봐요")
    }

    /** 까만 사진과 영상: 설정과 찍은 때(해 지고 뜨는 때)에 따라 뗌, 묻기, 넘기기 */
    private fun dark(s: Snap, f: Found): Verdict {
        val w = f.what
        val night = Sun.place(s).let { (lat, lng) -> Sun.isNight(f.at, lat, lng) }
        return when {
            s.dark == DarkPhoto.COUNT -> Verdict(f.copy(what = "까만 $w"), "까만 ${w}이지만 늘 뗀 걸로 봐요")
            s.dark == DarkPhoto.NIGHT && night -> Verdict(f.copy(what = "밤에 찍은 $w"), "해 진 뒤 찍은 까만 ${w}이라 뗀 걸로 봐요")
            s.dark == DarkPhoto.SKIP -> Verdict(null, "까만 $w (스티커를 붙인 채 찍힌 것 같아요)", "까만 ${w}은 넘겼어요 (스티커를 붙인 채 찍힌 것 같아요)")
            else -> Verdict(null, "까만 ${w}이라 뗐는지 알림으로 물어봐요", ask = f)
        }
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
