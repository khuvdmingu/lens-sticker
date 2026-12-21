package com.personal.lenssticker.data

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject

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
) {
    fun radius(alertM: Int): Int = when {
        radiusM > 0 -> radiusM
        kind == Kind.GATE -> alertM
        else -> kind.defaultR
    }
}

data class LogLine(val at: Long, val text: String)

/** 알림 시간. 주말은 늘 끈다 */
enum class Window(val label: String, val startH: Int, val endH: Int) {
    MORNING("아침 5시에서 12시", 5, 12),
    EARLY("아침 6시에서 10시", 6, 10),
    ALLDAY("하루 종일", 0, 24),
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
    val window: Window = Window.MORNING,
    val remindedDay: String = "",
    val log: List<LogLine> = emptyList(),
    /** 오늘 알린(또는 지나친) 단계. [stageDay] 가 오늘일 때만 뜻이 있다 */
    val stageDay: String = "",
    val stages: Set<Kind> = emptySet(),
    /** 마지막 단계를 알린 때 (벽시계 ms) */
    val stageAt: Long = 0L,
    /** 이 날은 타워 전까지 조용히 ('타워에서 붙일게요') */
    val holdDay: String = "",
    /** 회사 와이파이 이름에 들어가는 말. 폰 안에만 둔다 (코드와 저장소에 넣지 않음) */
    val wifiKey: String = "",
    /** 알림을 끈 단계 (게이트는 끌 수 없다). 지나가면 기록만 남긴다 */
    val muted: Set<Kind> = emptySet(),
    /** 마지막 단계 뒤 다시 울림 (분). 0 이면 안 울림 */
    val repeatMin: Int = 3,
    /** 진동을 두 번 이어서 세게 */
    val strongVibe: Boolean = false,
    /** 켜져 있는 동안 알림 줄에 조용한 켜짐 알림을 둔다 */
    val liveNote: Boolean = true,
    /** 이 날은 쉬는 날 (재택, 휴가): 알림과 위치를 끈다 */
    val restDay: String = "",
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
    private const val K_WINDOW = "window"
    private const val K_REMINDED = "reminded_day"
    private const val K_LOG = "log"
    private const val K_MEDIA = "media_cursor"
    private const val K_FENCE = "fence_on"
    private const val K_FENCE_SIG = "fence_sig"
    private const val K_STAGE_DAY = "stage_day"
    private const val K_STAGES = "stages"
    private const val K_STAGE_AT = "stage_at"
    private const val K_HOLD = "hold_day"
    private const val K_WIFI_KEY = "wifi_key"
    private const val K_DEFAULT_VER = "default_ver"
    private const val K_MUTED = "muted"
    private const val K_REPEAT = "repeat_min"
    private const val K_STRONG = "strong_vibe"
    private const val K_LIVE_NOTE = "live_note"
    private const val K_REST = "rest_day"
    private const val LOG_MAX = 80
    const val GATE_MAX = 10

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
        gates = decodeGates(p.getString(K_GATES, null)),
        alertM = p.getInt(K_ALERT, 60),
        window = Window.entries.firstOrNull { it.name == p.getString(K_WINDOW, null) } ?: Window.MORNING,
        remindedDay = p.getString(K_REMINDED, "") ?: "",
        log = decodeLog(p.getString(K_LOG, null)),
        stageDay = p.getString(K_STAGE_DAY, "") ?: "",
        stages = (p.getString(K_STAGES, "") ?: "").split(',').mapNotNull { n -> Kind.entries.firstOrNull { it.name == n } }.toSet(),
        stageAt = p.getLong(K_STAGE_AT, 0L),
        holdDay = p.getString(K_HOLD, "") ?: "",
        wifiKey = p.getString(K_WIFI_KEY, "") ?: "",
        muted = (p.getString(K_MUTED, "") ?: "").split(',').mapNotNull { n -> Kind.entries.firstOrNull { it.name == n } }.toSet() - Kind.GATE,
        repeatMin = p.getInt(K_REPEAT, 3),
        strongVibe = p.getBoolean(K_STRONG, false),
        liveNote = p.getBoolean(K_LIVE_NOTE, true),
        restDay = p.getString(K_REST, "") ?: "",
    )

    // ---- 붙음, 뗌 ----

    /** 뗌으로 바꾼다. 이미 뗌이면 앞뒤 표시만 더한다. 새로 뗌이 됐으면 true */
    @Synchronized
    fun arm(ctx: Context, front: Boolean, back: Boolean, why: String, at: Long): Boolean {
        val p = prefs(ctx)
        val was = p.getBoolean(K_ARMED, false)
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

    fun setReminded(ctx: Context, day: String) = prefs(ctx).edit().putString(K_REMINDED, day).apply()

    /** 오늘 알린 단계를 적는다 (지나친 앞 단계도 같이) */
    fun markStages(ctx: Context, kinds: Set<Kind>, at: Long) {
        prefs(ctx).edit()
            .putString(K_STAGE_DAY, Rules.today())
            .putString(K_STAGES, kinds.joinToString(",") { it.name })
            .putLong(K_STAGE_AT, at)
            .apply()
    }

    fun setHold(ctx: Context, day: String) = prefs(ctx).edit().putString(K_HOLD, day).apply()

    fun setMuted(ctx: Context, kind: Kind, mute: Boolean) {
        if (kind == Kind.GATE) return
        val now = snap(ctx).muted
        val next = if (mute) now + kind else now - kind
        prefs(ctx).edit().putString(K_MUTED, next.joinToString(",") { it.name }).apply()
    }

    fun setRepeat(ctx: Context, min: Int) = prefs(ctx).edit().putInt(K_REPEAT, min).apply()

    fun setStrong(ctx: Context, on: Boolean) = prefs(ctx).edit().putBoolean(K_STRONG, on).apply()

    fun setLiveNote(ctx: Context, on: Boolean) = prefs(ctx).edit().putBoolean(K_LIVE_NOTE, on).apply()

    fun setRest(ctx: Context, day: String) = prefs(ctx).edit().putString(K_REST, day).apply()

    fun defaultVer(ctx: Context): Int = prefs(ctx).getInt(K_DEFAULT_VER, 0)

    fun setDefaultVer(ctx: Context, v: Int) = prefs(ctx).edit().putInt(K_DEFAULT_VER, v).apply()

    fun setWifiKey(ctx: Context, key: String) {
        val k = key.trim()
        prefs(ctx).edit().putString(K_WIFI_KEY, k).apply()
        log(ctx, if (k.isEmpty()) "📶 회사 와이파이 이름을 지웠어요" else "📶 '$k'${Rules.iGa(k)} 들어간 와이파이를 회사 것으로 봐요")
    }

    // ---- 경로 지점 ----

    /** 지점을 저장한다. 같은 종류에 같은 이름이 있으면 그 자리를 새것으로 바꾼다 (반경은 그대로) */
    @Synchronized
    fun addGate(ctx: Context, g: Gate) {
        val old = snap(ctx).gates
        val i = old.indexOfFirst { it.kind == g.kind && it.name == g.name }
        val list = if (i >= 0) {
            old.toMutableList().also { it[i] = g.copy(radiusM = if (g.radiusM > 0) g.radiusM else old[i].radiusM) }
        } else {
            (old + g).takeLast(GATE_MAX)
        }
        prefs(ctx).edit().putString(K_GATES, encodeGates(list)).apply()
        val acc = if (g.accM > 0f) "정확도 약 ${g.accM.toInt()}m" else "좌표 붙여넣기"
        val how = if (i >= 0) "새로 고쳤어요" else "저장했어요"
        log(ctx, "${g.kind.emoji} '${g.name}'${Rules.eulReul(g.name)} $how ($acc, 와이파이 ${g.wifi.size}개)")
    }

    /** 경로를 통째로 바꾼다 (한 번에 붙여넣기) */
    @Synchronized
    fun replaceRoute(ctx: Context, list: List<Gate>) {
        prefs(ctx).edit().putString(K_GATES, encodeGates(list.take(GATE_MAX))).apply()
        log(ctx, "경로를 한 번에 넣었어요 (${list.size}곳)")
    }

    @Synchronized
    fun removeGate(ctx: Context, index: Int) {
        val list = snap(ctx).gates.toMutableList()
        if (index !in list.indices) return
        val g = list.removeAt(index)
        prefs(ctx).edit().putString(K_GATES, encodeGates(list)).apply()
        log(ctx, "${g.kind.emoji} '${g.name}'${Rules.eulReul(g.name)} 지웠어요")
    }

    fun setAlert(ctx: Context, m: Int) = prefs(ctx).edit().putInt(K_ALERT, m).apply()

    fun setWindow(ctx: Context, w: Window) = prefs(ctx).edit().putString(K_WINDOW, w.name).apply()

    // ---- 사진 커서, 울타리 표시 (화면에 안 보이는 값) ----

    /** 마지막으로 본 MediaStore DATE_ADDED(초). -1 이면 아직 처음 */
    fun mediaCursor(ctx: Context): Long = prefs(ctx).getLong(K_MEDIA, -1L)

    fun setMediaCursor(ctx: Context, sec: Long) = prefs(ctx).edit().putLong(K_MEDIA, sec).apply()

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

    private fun encodeGates(list: List<Gate>): String {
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
                    .put("w", g.wifi.joinToString(";") { "${it.bssid}|${it.rssi}" }),
            )
        }
        return arr.toString()
    }

    private fun decodeGates(s: String?): List<Gate> = runCatching {
        val arr = JSONArray(s ?: "[]")
        (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            Gate(
                name = o.optString("n", "게이트"),
                lat = o.getDouble("la"),
                lng = o.getDouble("ln"),
                accM = o.optDouble("a", 0.0).toFloat(),
                wifi = decodeAps(o.optString("w", "")),
                savedAt = o.optLong("t", 0L),
                kind = Kind.entries.firstOrNull { it.name == o.optString("k", "") } ?: Kind.GATE,
                radiusM = o.optInt("r", 0),
            )
        }
    }.getOrDefault(emptyList())

    private fun decodeAps(s: String): List<Ap> = s.split(';').mapNotNull { part ->
        val i = part.lastIndexOf('|')
        if (i <= 0) null else part.substring(i + 1).toIntOrNull()?.let { Ap(part.substring(0, i), it) }
    }
}
