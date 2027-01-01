package com.personal.lenssticker.data

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.time.DayOfWeek
import java.time.LocalDateTime

/** 와이파이 하나 (접속하지 않고 보이는 것만 적는다) */
data class Ap(val bssid: String, val rssi: Int)

/**
 * 회사 가는 길의 지점 종류. 이 순서대로 한 번씩 알린다.
 * [defaultR] 은 이만큼 안에 들어오면 알리는 반경(m). 게이트는 0 이고 '알릴 거리' 설정을 쓴다.
 */
enum class Kind(val emoji: String, val label: String, val defaultR: Int, val indoor: Boolean) {
    EARLY("🚌", "미리", 500, false),
    ENTRY("🏁", "입구", 200, false),
    FOOD("🍱", "밥", 150, true),
    TOWER("🏢", "타워", 80, true),
    GATE("🚪", "게이트", 0, true),
    ;

    companion object {
        /** '미리', '🚌' 같은 글에서 종류를 찾는다 */
        fun find(text: String): Kind? {
            val t = text.trim()
            return entries.firstOrNull { t.contains(it.emoji) || t.contains(it.label) }
        }
    }
}

/** 경로 지점 한 곳 (이름은 옛 이름 Gate 그대로). 좌표와 와이파이 목록은 폰 안에만 둔다 */
data class Gate(
    val name: String,
    val lat: Double,
    val lng: Double,
    /** 저장할 때 정확도(m). 좌표를 붙여 넣었으면 0 */
    val accM: Float,
    val wifi: List<Ap>,
    val savedAt: Long,
    val kind: Kind = Kind.GATE,
    /** 알리는 반경(m). 0 이면 종류의 기본값 (게이트는 알릴 거리) */
    val radiusM: Int = 0,
    /** 이 장소를 볼까. 끄면 울타리도 걸지 않는다 */
    val on: Boolean = true,
    /** 이 장소만의 요일. 비어 있으면 전체 설정을 따른다 */
    val days: Set<DayOfWeek> = emptySet(),
    /** 이 장소만의 시간대. 비어 있으면 전체 설정을 따른다 */
    val spans: List<Span> = emptyList(),
) {
    /** 같은 종류에 같은 이름은 하나만 둔다 */
    val id: String get() = "${kind.name}/$name"

    /** 지우거나 통째로 바꾸면 아까운 곳: 현장 와이파이 기록이나 따로 정한 설정이 있다 */
    val precious: Boolean get() = wifi.isNotEmpty() || !on || days.isNotEmpty() || spans.isNotEmpty()

    fun radius(alertM: Int): Int = when {
        radiusM > 0 -> radiusM
        kind == Kind.GATE -> alertM
        else -> kind.defaultR
    }
}

data class LogLine(val at: Long, val text: String)

/**
 * 까만 사진(스티커를 붙인 채 찍힌 것처럼 아주 까맣고 무늬가 없는 사진과 영상)을 어떻게 볼까.
 * 밤에 찍은 사진도 까말 수 있어서 고르게 한다 (12-22 사용자 요청). 기본은 [NIGHT].
 */
enum class DarkPhoto(val emoji: String, val label: String, val hint: String) {
    NIGHT("🌙", "밤에는 뗀 걸로", "해 진 뒤부터 해 뜨기 전까지 찍은 까만 사진은 뗀 걸로 봐요. 낮에 찍은 까만 사진은 알림으로 물어봐요."),
    ASK("🔔", "늘 물어봐요", "까만 사진이 들어오면 낮이든 밤이든 조용한 알림으로 물어봐요. 📸 뗐어요를 누르면 켜져요."),
    COUNT("📸", "늘 뗀 걸로", "까만 사진도 다른 사진처럼 뗀 걸로 봐요. 붙인 채 찍혔으면 ✅ 아직 붙어 있어요를 눌러요."),
    SKIP("⏭", "늘 넘겨요", "까만 사진은 스티커를 붙인 채 찍힌 걸로 보고 세지 않아요. 예전 방식이에요."),
    ;

    companion object {
        fun of(name: String?): DarkPhoto = entries.firstOrNull { it.name == name } ?: NIGHT
    }
}

/** 지금 상태 한 장 */
data class Snap(
    val armed: Boolean = false,
    val front: Boolean = false,
    val back: Boolean = false,
    val armedAt: Long = 0L,
    val armedWhy: String = "",
    val clearedAt: Long = 0L,
    val clearedWhy: String = "",
    val gates: List<Gate> = emptyList(),
    val alertM: Int = 60,
    /** 알리는 요일 (월요일에서 금요일 가운데) */
    val days: Set<DayOfWeek> = Plan.WORKDAYS.toSet(),
    /** 알리는 시간대 */
    val spans: List<Span> = listOf(Span(300, 720)),
    /** 마지막 단계까지 알린 차례 ([Plan.roundKey]) */
    val remindedDay: String = "",
    val log: List<LogLine> = emptyList(),
    /** 이번 차례에 알린(또는 지나친) 단계. [stageDay] 가 지금 차례([Plan.roundKey])일 때만 뜻이 있다 */
    val stageDay: String = "",
    val stages: Set<Kind> = emptySet(),
    /** 이번 차례에 알린 장소들 ([Gate.id]) */
    val stageSpots: Set<String> = emptySet(),
    /** 마지막 단계를 알린 때 (벽시계 ms) */
    val stageAt: Long = 0L,
    /** 이 날은 타워 전까지 조용히 ('타워에서 붙일게요') */
    val holdDay: String = "",
    /** 회사 와이파이 이름에 들어가는 말. 폰 안에만 둔다 (코드와 저장소에 넣지 않음) */
    val wifiKey: String = "",
    /** 마지막 단계 뒤 다시 울림 (분). 0 이면 안 울림 */
    val repeatMin: Int = 3,
    /** 진동을 두 번 이어서 세게 */
    val strongVibe: Boolean = false,
    /** 켜져 있는 동안 알림 줄에 조용한 켜짐 알림을 둔다 */
    val liveNote: Boolean = true,
    /** 이 날은 쉬는 날 (재택, 휴가): 알림과 위치를 끈다 */
    val restDay: String = "",
    /** 까만 사진을 어떻게 볼까 */
    val dark: DarkPhoto = DarkPhoto.NIGHT,
)

/**
 * 상태, 게이트, 설정, 기록. SharedPreferences 하나에 둔다 (백업과 기기 이전에서 빠짐).
 * 화면은 [flow] 를 보고, 백그라운드 작업은 [snap] 으로 바로 읽는다.
 */
object Store {
    private const val NAME = "lens_sticker"
    private const val K_ARMED = "armed"
    private const val K_FRONT = "front"
    private const val K_BACK = "back"
    private const val K_ARMED_AT = "armed_at"
    private const val K_ARMED_WHY = "armed_why"
    private const val K_CLEARED_AT = "cleared_at"
    private const val K_CLEARED_WHY = "cleared_why"
    private const val K_GATES = "gates"
    private const val K_ALERT = "alert_m"
    /** 옛 설정 (12-21 전): 시간 셋 중 하나. 새 값이 없을 때만 읽는다 */
    private const val K_WINDOW = "window"
    private const val K_DAYS = "days"
    private const val K_SPANS = "spans"
    private const val K_REMINDED = "reminded_day"
    private const val K_LOG = "log"
    private const val K_MEDIA = "media_cursor"
    private const val K_MEDIA_SEEN = "media_seen"
    private const val K_FENCE = "fence_on"
    private const val K_FENCE_SIG = "fence_sig"
    private const val K_STAGE_DAY = "stage_day"
    private const val K_STAGES = "stages"
    private const val K_STAGE_SPOTS = "stage_spots"
    private const val K_STAGE_AT = "stage_at"
    private const val K_HOLD = "hold_day"
    private const val K_WIFI_KEY = "wifi_key"
    private const val K_DEFAULT_VER = "default_ver"
    /** 옛 설정 (12-21 전): 끈 단계. 이제 장소마다 켜고 끈다 */
    private const val K_MUTED = "muted"
    private const val K_ROUTE_EDITED = "route_edited"
    private const val K_REPEAT = "repeat_min"
    private const val K_STRONG = "strong_vibe"
    private const val K_LIVE_NOTE = "live_note"
    private const val K_REST = "rest_day"
    private const val K_DARK = "dark_photo"
    private const val LOG_MAX = 80
    const val GATE_MAX = 20

    private var cached: MutableStateFlow<Snap>? = null

    // 약한 참조로만 들고 있는 SharedPreferences 가 리스너를 잃지 않게 여기서 붙잡아 둔다
    private var listener: SharedPreferences.OnSharedPreferenceChangeListener? = null

    fun prefs(ctx: Context): SharedPreferences =
        ctx.applicationContext.getSharedPreferences(NAME, Context.MODE_PRIVATE)

    fun snap(ctx: Context): Snap = read(prefs(ctx))

    @Synchronized
    fun flow(ctx: Context): StateFlow<Snap> {
        cached?.let { return it }
        val p = prefs(ctx)
        val f = MutableStateFlow(read(p))
        val l = SharedPreferences.OnSharedPreferenceChangeListener { sp, _ -> f.value = read(sp) }
        p.registerOnSharedPreferenceChangeListener(l)
        listener = l
        cached = f
        return f
    }

    private fun read(p: SharedPreferences): Snap = Snap(
        armed = p.getBoolean(K_ARMED, false),
        front = p.getBoolean(K_FRONT, false),
        back = p.getBoolean(K_BACK, false),
        armedAt = p.getLong(K_ARMED_AT, 0L),
        armedWhy = p.getString(K_ARMED_WHY, "") ?: "",
        clearedAt = p.getLong(K_CLEARED_AT, 0L),
        clearedWhy = p.getString(K_CLEARED_WHY, "") ?: "",
        gates = decodeGates(p.getString(K_GATES, null), kindsOf(p.getString(K_MUTED, "")) - Kind.GATE),
        alertM = p.getInt(K_ALERT, 60),
        days = Plan.decodeDays(p.getString(K_DAYS, "") ?: "").ifEmpty { Plan.WORKDAYS.toSet() },
        spans = Plan.decodeSpans(p.getString(K_SPANS, "") ?: "").ifEmpty { oldWindow(p.getString(K_WINDOW, null)) },
        remindedDay = p.getString(K_REMINDED, "") ?: "",
        log = decodeLog(p.getString(K_LOG, null)),
        stageDay = p.getString(K_STAGE_DAY, "") ?: "",
        stages = kindsOf(p.getString(K_STAGES, "")),
        stageSpots = (p.getString(K_STAGE_SPOTS, "") ?: "").split('\n').filter { it.isNotEmpty() }.toSet(),
        stageAt = p.getLong(K_STAGE_AT, 0L),
        holdDay = p.getString(K_HOLD, "") ?: "",
        wifiKey = p.getString(K_WIFI_KEY, "") ?: "",
        repeatMin = p.getInt(K_REPEAT, 3),
        strongVibe = p.getBoolean(K_STRONG, false),
        liveNote = p.getBoolean(K_LIVE_NOTE, true),
        restDay = p.getString(K_REST, "") ?: "",
        dark = DarkPhoto.of(p.getString(K_DARK, null)),
    )

    private fun kindsOf(s: String?): Set<Kind> =
        (s ?: "").split(',').mapNotNull { n -> Kind.entries.firstOrNull { it.name == n } }.toSet()

    /** 옛 알림 시간 셋을 시간대로 */
    internal fun oldWindow(name: String?): List<Span> = when (name) {
        "EARLY" -> listOf(Span(360, 600))
        "ALLDAY" -> listOf(Span(0, 1440))
        else -> listOf(Span(300, 720))
    }

    // ---- 붙음, 뗌 ----

    /** 뗌으로 바꾼다. 이미 뗌이면 앞뒤 표시만 더한다. 새로 뗌이 됐으면 true */
    @Synchronized
    fun arm(ctx: Context, front: Boolean, back: Boolean, why: String, at: Long): Boolean {
        val p = prefs(ctx)
        val was = p.getBoolean(K_ARMED, false)
        // 붙였어요를 누르기 전에 찍은 사진이 늦게 들어와도 다시 켜지 않는다 (사진 감지 작업은 몇 초에서 몇 분 늦게 돈다)
        if (!was && at <= p.getLong(K_CLEARED_AT, 0L)) return false
        val f = (was && p.getBoolean(K_FRONT, false)) || front
        val b = (was && p.getBoolean(K_BACK, false)) || back
        p.edit().apply {
            putBoolean(K_ARMED, true)
            putBoolean(K_FRONT, f)
            putBoolean(K_BACK, b)
            if (!was) {
                putLong(K_ARMED_AT, at)
                putString(K_ARMED_WHY, why)
                // 붙였다가 같은 날 다시 떼면 그날 처음부터 다시 알려야 한다
                putString(K_REMINDED, "")
                putString(K_STAGE_DAY, "")
                putString(K_HOLD, "")
            }
        }.apply()
        return !was
    }

    /** 붙음으로 바꾼다 */
    @Synchronized
    fun clear(ctx: Context, why: String) {
        val p = prefs(ctx)
        val was = p.getBoolean(K_ARMED, false)
        p.edit()
            .putBoolean(K_ARMED, false)
            .putBoolean(K_FRONT, false)
            .putBoolean(K_BACK, false)
            .putLong(K_CLEARED_AT, System.currentTimeMillis())
            .putString(K_CLEARED_WHY, why)
            .apply()
        if (was) log(ctx, "붙음으로 바꿨어요 ($why)")
    }

    /** [round] 는 [Rules.round] */
    fun setReminded(ctx: Context, round: String) = prefs(ctx).edit().putString(K_REMINDED, round).apply()

    /** 이번 차례에 알린 단계와 장소를 적는다 (지나친 앞 단계도 같이) */
    fun markStages(ctx: Context, round: String, kinds: Set<Kind>, spots: Set<String>, at: Long) {
        prefs(ctx).edit()
            .putString(K_STAGE_DAY, round)
            .putString(K_STAGES, kinds.joinToString(",") { it.name })
            .putString(K_STAGE_SPOTS, spots.joinToString("\n"))
            .putLong(K_STAGE_AT, at)
            .apply()
    }

    fun setHold(ctx: Context, day: String) = prefs(ctx).edit().putString(K_HOLD, day).apply()

    fun setRepeat(ctx: Context, min: Int) = prefs(ctx).edit().putInt(K_REPEAT, min).apply()

    fun setStrong(ctx: Context, on: Boolean) = prefs(ctx).edit().putBoolean(K_STRONG, on).apply()

    fun setLiveNote(ctx: Context, on: Boolean) = prefs(ctx).edit().putBoolean(K_LIVE_NOTE, on).apply()

    fun setRest(ctx: Context, day: String) = prefs(ctx).edit().putString(K_REST, day).apply()

    fun setDark(ctx: Context, d: DarkPhoto) = prefs(ctx).edit().putString(K_DARK, d.name).apply()

    fun defaultVer(ctx: Context): Int = prefs(ctx).getInt(K_DEFAULT_VER, 0)

    fun setDefaultVer(ctx: Context, v: Int) = prefs(ctx).edit().putInt(K_DEFAULT_VER, v).apply()

    fun setWifiKey(ctx: Context, key: String) {
        val k = key.trim()
        prefs(ctx).edit().putString(K_WIFI_KEY, k).apply()
        log(ctx, if (k.isEmpty()) "📶 회사 와이파이 이름을 지웠어요" else "📶 '$k'${Rules.iGa(k)} 들어간 와이파이를 회사 것으로 봐요")
    }

    /**
     * 시간대나 장소를 바꾼 뒤 부른다. 지금 차례가 같은 때를 가리키면 '다 알렸어요'와 '알린 단계' 기록을 새 이름표로 옮긴다
     * ([Plan.carry]). 그러지 않으면 설정을 바꾼 순간 끝난 차례가 처음부터 다시 울린다
     */
    private fun carryRound(ctx: Context, before: Snap) {
        val now = LocalDateTime.now()
        val key = Plan.carry(before, snap(ctx), now) ?: return
        val old = Plan.roundKey(before, now)
        val e = prefs(ctx).edit()
        if (before.remindedDay == old) e.putString(K_REMINDED, key)
        if (before.stageDay == old) e.putString(K_STAGE_DAY, key)
        e.apply()
    }

    // ---- 경로 지점 ----

    /** 장소를 저장한다. [oldId] 가 있으면 그 자리를 고치고, 없으면 더한다. 자리가 없으면 false */
    @Synchronized
    fun saveGate(ctx: Context, oldId: String?, g: Gate): Boolean {
        val before = snap(ctx)
        val list = before.gates.toMutableList()
        val i = list.indexOfFirst { it.id == (oldId ?: g.id) }
        if (i < 0 && list.size >= GATE_MAX) return false
        if (i >= 0) list[i] = g else list += g
        prefs(ctx).edit().putString(K_GATES, encodeGates(list)).putBoolean(K_ROUTE_EDITED, true).apply()
        carryRound(ctx, before)
        val how = if (i >= 0) "고쳤어요" else "더했어요"
        log(ctx, "${g.kind.emoji} '${g.name}'${Rules.eulReul(g.name)} $how (${if (g.on) "켜짐" else "꺼짐"}, 와이파이 ${g.wifi.size}개)")
        return true
    }

    /** 장소 하나를 켜거나 끈다 */
    @Synchronized
    fun setGateOn(ctx: Context, id: String, on: Boolean) {
        val before = snap(ctx)
        val list = before.gates.map { if (it.id == id) it.copy(on = on) else it }
        prefs(ctx).edit().putString(K_GATES, encodeGates(list)).putBoolean(K_ROUTE_EDITED, true).apply()
        carryRound(ctx, before)
    }

    /** 경로를 직접 고쳤나. 고쳤으면 기본 경로 판이 올라도 덮어쓰지 않는다 */
    fun routeEdited(ctx: Context): Boolean = prefs(ctx).getBoolean(K_ROUTE_EDITED, false)

    fun setRouteEdited(ctx: Context, on: Boolean) = prefs(ctx).edit().putBoolean(K_ROUTE_EDITED, on).apply()

    /** 경로를 통째로 바꾼다 (한 번에 붙여넣기) */
    @Synchronized
    fun replaceRoute(ctx: Context, list: List<Gate>) {
        val before = snap(ctx)
        prefs(ctx).edit().putString(K_GATES, encodeGates(list.take(GATE_MAX))).apply()
        carryRound(ctx, before)
        log(ctx, "경로를 한 번에 넣었어요 (${list.size}곳)")
    }

    @Synchronized
    fun removeGate(ctx: Context, id: String) {
        val before = snap(ctx)
        val list = before.gates.toMutableList()
        val g = list.firstOrNull { it.id == id } ?: return
        list.remove(g)
        prefs(ctx).edit().putString(K_GATES, encodeGates(list)).putBoolean(K_ROUTE_EDITED, true).apply()
        carryRound(ctx, before)
        log(ctx, "${g.kind.emoji} '${g.name}'${Rules.eulReul(g.name)} 지웠어요")
    }

    fun setAlert(ctx: Context, m: Int) = prefs(ctx).edit().putInt(K_ALERT, m).apply()

    /** 요일은 적어도 하나 남긴다 */
    @Synchronized
    fun setDays(ctx: Context, days: Set<DayOfWeek>) {
        if (days.isEmpty()) return
        val before = snap(ctx)
        prefs(ctx).edit().putString(K_DAYS, Plan.encodeDays(days)).apply()
        carryRound(ctx, before)
    }

    /** 시간대는 적어도 하나 남긴다 */
    @Synchronized
    fun setSpans(ctx: Context, spans: List<Span>) {
        val ok = spans.filter { it.ok }.sortedBy { it.from }
        if (ok.isEmpty()) return
        val before = snap(ctx)
        prefs(ctx).edit().putString(K_SPANS, Plan.encodeSpans(ok)).apply()
        carryRound(ctx, before)
    }

    // ---- 사진 커서, 울타리 표시 (화면에 안 보이는 값) ----

    /** 마지막으로 본 MediaStore DATE_ADDED(초). -1 이면 아직 처음 */
    fun mediaCursor(ctx: Context): Long = prefs(ctx).getLong(K_MEDIA, -1L)

    fun setMediaCursor(ctx: Context, sec: Long) = prefs(ctx).edit().putLong(K_MEDIA, sec).apply()

    /** 최근에 본 사진의 _ID 와 DATE_ADDED ([com.personal.lenssticker.detect.MediaSeen]). 아직 적은 적이 없으면 null */
    fun mediaSeen(ctx: Context): String? = prefs(ctx).getString(K_MEDIA_SEEN, null)

    fun setMediaSeen(ctx: Context, s: String) = prefs(ctx).edit().putString(K_MEDIA_SEEN, s).apply()

    /** 처음 켰을 때 지금부터 들어오는 사진만 보게 한다 (옛 사진으로 뗌이 되지 않게) */
    fun initMediaCursor(ctx: Context) {
        if (mediaCursor(ctx) < 0) setMediaCursor(ctx, System.currentTimeMillis() / 1000)
    }

    fun fenceOn(ctx: Context): Boolean = prefs(ctx).getBoolean(K_FENCE, false)

    fun setFenceOn(ctx: Context, on: Boolean) = prefs(ctx).edit().putBoolean(K_FENCE, on).apply()

    /** 지금 걸려 있는 울타리의 날짜와 지점 (바뀐 게 없으면 다시 넣지 않으려고) */
    fun fenceSig(ctx: Context): String = prefs(ctx).getString(K_FENCE_SIG, "") ?: ""

    fun setFenceSig(ctx: Context, sig: String) = prefs(ctx).edit().putString(K_FENCE_SIG, sig).apply()

    // ---- 기록 ----

    @Synchronized
    fun log(ctx: Context, text: String) {
        val p = prefs(ctx)
        val old = decodeLog(p.getString(K_LOG, null))
        val list = (listOf(LogLine(System.currentTimeMillis(), text)) + old).take(LOG_MAX)
        val arr = JSONArray()
        list.forEach { arr.put(JSONObject().put("t", it.at).put("m", it.text)) }
        p.edit().putString(K_LOG, arr.toString()).apply()
    }

    private fun decodeLog(s: String?): List<LogLine> = runCatching {
        val arr = JSONArray(s ?: "[]")
        (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            LogLine(o.getLong("t"), o.getString("m"))
        }
    }.getOrDefault(emptyList())

    internal fun encodeGates(list: List<Gate>): String {
        val arr = JSONArray()
        list.forEach { g ->
            arr.put(
                JSONObject()
                    .put("n", g.name)
                    .put("la", g.lat)
                    .put("ln", g.lng)
                    .put("a", g.accM.toDouble())
                    .put("t", g.savedAt)
                    .put("k", g.kind.name)
                    .put("r", g.radiusM)
                    .put("on", g.on)
                    .put("d", Plan.encodeDays(g.days))
                    .put("s", Plan.encodeSpans(g.spans))
                    .put("w", g.wifi.joinToString(";") { "${it.bssid}|${it.rssi}" }),
            )
        }
        return arr.toString()
    }

    /** [oldMuted] 는 옛 설정에서 꺼 둔 단계. '켜짐'이 안 적힌 옛 지점에만 쓴다 */
    internal fun decodeGates(s: String?, oldMuted: Set<Kind> = emptySet()): List<Gate> = runCatching {
        val arr = JSONArray(s ?: "[]")
        (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            val kind = Kind.entries.firstOrNull { it.name == o.optString("k", "") } ?: Kind.GATE
            Gate(
                name = o.optString("n", "게이트"),
                lat = o.getDouble("la"),
                lng = o.getDouble("ln"),
                accM = o.optDouble("a", 0.0).toFloat(),
                wifi = decodeAps(o.optString("w", "")),
                savedAt = o.optLong("t", 0L),
                kind = kind,
                radiusM = o.optInt("r", 0),
                on = o.optBoolean("on", kind !in oldMuted),
                days = Plan.decodeDays(o.optString("d", "")),
                spans = Plan.decodeSpans(o.optString("s", "")),
            )
        }
    }.getOrDefault(emptyList())

    private fun decodeAps(s: String): List<Ap> = s.split(';').mapNotNull { part ->
        val i = part.lastIndexOf('|')
        if (i <= 0) null else part.substring(i + 1).toIntOrNull()?.let { Ap(part.substring(0, i), it) }
    }
}
