import Foundation

/// 상태, 경로, 설정, 기록을 폰 안의 파일 하나에 둔다 (iCloud 백업에서 뺀다). 메인 스레드에서만 고친다
final class Store: ObservableObject {
    static let shared = Store()
    static let spotMax = 20
    private static let logMax = 80

    @Published private(set) var snap = Snap()
    private var url: URL
    /// 있는 파일을 못 읽었으면 기본값으로 덮어쓰지 않는다
    private var canSave = true

    private init() {
        var dir = FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask)[0]
        try? FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        var no = URLResourceValues()
        no.isExcludedFromBackup = true
        try? dir.setResourceValues(no)
        url = dir.appendingPathComponent("state.json")
        guard FileManager.default.fileExists(atPath: url.path) else { return }
        if let d = try? Data(contentsOf: url), let s = try? JSONDecoder().decode(Snap.self, from: d) {
            snap = s
        } else {
            canSave = false
        }
    }

    func edit(_ f: (inout Snap) -> Void) {
        var s = snap
        f(&s)
        // 시간대나 장소를 바꿔도 끝난 차례가 다시 울리지 않게 (Plan.carried)
        s = Plan.carried(snap, s, Date())
        guard s != snap else { return }
        snap = s
        guard canSave, let d = try? JSONEncoder().encode(s) else { return }
        // 잠긴 화면에서도 쓸 수 있어야 한다
        try? d.write(to: url, options: [.atomic, .completeFileProtectionUntilFirstUserAuthentication])
    }

    func log(_ text: String) {
        edit { $0.log = Array(([LogLine(at: Date(), text: text)] + $0.log).prefix(Store.logMax)) }
    }

    // MARK: 장소

    /// `oldId` 가 있으면 그 자리를 고치고, 없으면 더한다. 자리가 없으면 false
    func saveSpot(_ oldId: String?, _ g: Spot) -> Bool {
        let i = snap.spots.firstIndex { $0.id == (oldId ?? g.id) }
        if i == nil && snap.spots.count >= Store.spotMax { return false }
        edit {
            if let i { $0.spots[i] = g } else { $0.spots.append(g) }
            $0.routeEdited = true
        }
        log("\(g.kind.emoji) '\(g.name)'\(Rules.eulReul(g.name)) \(i != nil ? "고쳤어요" : "더했어요") (\(g.on ? "켜짐" : "꺼짐"))")
        return true
    }

    func setSpotOn(_ id: String, _ on: Bool) {
        edit {
            guard let i = $0.spots.firstIndex(where: { $0.id == id }) else { return }
            $0.spots[i].on = on
            $0.routeEdited = true
        }
    }

    func removeSpot(_ g: Spot) {
        edit {
            $0.spots.removeAll { $0.id == g.id }
            $0.routeEdited = true
        }
        log("\(g.kind.emoji) '\(g.name)'\(Rules.eulReul(g.name)) 지웠어요")
    }
}

/// 회사 기준 기본 경로. 좌표는 안드로이드의 data/DefaultRoute.kt 한 곳에만 두고,
/// 빌드할 때 tools/ios_route.py 가 앱 안의 route.json 으로 옮긴다 (저장소에는 넣지 않는다)
enum DefaultRoute {
    private struct File: Decodable {
        var ver: Int
        var spots: [Spot]
    }

    private static func load() -> File? {
        guard let u = Bundle.main.url(forResource: "route", withExtension: "json"), let d = try? Data(contentsOf: u) else { return nil }
        return try? JSONDecoder().decode(File.self, from: d)
    }

    /// 처음 열 때, 또는 기본값 판이 올랐을 때 넣는다. 직접 고친 경로는 덮어쓰지 않는다
    static func applyIfNeeded() {
        let store = Store.shared
        guard let f = load(), store.snap.routeVer < f.ver else { return }
        let put = !store.snap.routeEdited && !f.spots.isEmpty
        store.edit {
            if put { $0.spots = f.spots }
            $0.routeVer = f.ver
        }
        if put { store.log("회사 기본 경로를 넣었어요 (\(f.spots.count)곳)") }
    }

    static func reset() {
        // 회사 밖에 나눠 주려고 기본 경로를 비운 판이면 되돌리기가 장소를 전부 지우므로 하지 않는다
        guard let f = load(), !f.spots.isEmpty else { return }
        Store.shared.edit {
            $0.spots = f.spots
            $0.routeVer = f.ver
            $0.routeEdited = false
        }
        Store.shared.log("회사 기본 경로로 되돌렸어요 (\(f.spots.count)곳)")
    }
}

/// 붙음, 뗌을 바꿀 때 위치 보기와 알림까지 같이 맞춘다
enum Sticker {
    /// 붙였어요 = 전부 끄기
    static func markOn(_ why: String) {
        let was = Store.shared.snap.armed
        Store.shared.edit {
            $0.armed = false
            $0.front = false
            $0.back = false
            $0.clearedAt = Date()
            $0.clearedWhy = why
            // 붙이기 전에 찍은 사진으로 다시 켜지지 않게
            $0.photoSince = Date()
        }
        if was { Store.shared.log("🔒 붙음으로 바꿨어요 (\(why))") }
        RouteWatcher.shared.stop(nil)
        Reminder.shared.cancel()
        Reminder.shared.badge()
    }

    /// 뗌으로 바꾼다. 이미 뗌이면 앞뒤 표시만 더한다. 새로 뗌이 됐으면 true
    @discardableResult
    static func markOff(_ why: String, front: Bool = true, back: Bool = true, at: Date = Date()) -> Bool {
        let was = Store.shared.snap.armed
        Store.shared.edit {
            $0.front = (was && $0.front) || front
            $0.back = (was && $0.back) || back
            guard !was else { return }
            $0.armed = true
            $0.armedAt = at
            $0.armedWhy = why
            // 붙였다가 같은 날 다시 떼면 처음부터 다시 알린다
            $0.remindedRound = ""
            $0.stageRound = ""
            $0.holdDay = ""
        }
        Reminder.shared.badge()
        return !was
    }

    /// 오늘은 쉬어요 (재택, 휴가)
    static func rest(_ on: Bool) {
        Store.shared.edit { $0.restDay = on ? Plan.dayKey(Date()) : "" }
        Store.shared.log(on ? "😴 오늘은 쉬는 날로 했어요. 오늘은 알리지 않아요" : "오늘 쉬기를 취소했어요")
        if on {
            RouteWatcher.shared.stop(nil)
            Reminder.shared.cancel()
        } else {
            RouteWatcher.shared.poke()
        }
    }

    static func hold() {
        Store.shared.edit { $0.holdDay = Plan.dayKey(Date()) }
        Store.shared.log("⏭ 오늘은 \(Rules.towerName(Store.shared.snap) ?? "타워")에서 붙이기로 했어요. 그 전까지 조용히 할게요")
        Reminder.shared.cancel()
    }
}
