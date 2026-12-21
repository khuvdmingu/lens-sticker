import Foundation

/// 회사 가는 길의 지점 종류. 이 순서대로 한 번씩 알린다.
/// `defaultR` 은 이만큼 안에 들어오면 알리는 반경(m). 게이트는 0 이고 '알릴 거리' 설정을 쓴다.
enum Kind: String, Codable, CaseIterable, Comparable {
    case early = "EARLY", entry = "ENTRY", food = "FOOD", tower = "TOWER", gate = "GATE"

    var order: Int { Kind.allCases.firstIndex(of: self)! }

    static func < (a: Kind, b: Kind) -> Bool { a.order < b.order }

    var emoji: String {
        switch self {
        case .early: return "🚌"
        case .entry: return "🏁"
        case .food: return "🍱"
        case .tower: return "🏢"
        case .gate: return "🚪"
        }
    }

    var label: String {
        switch self {
        case .early: return "미리"
        case .entry: return "입구"
        case .food: return "밥"
        case .tower: return "타워"
        case .gate: return "게이트"
        }
    }

    var defaultR: Int {
        switch self {
        case .early: return 500
        case .entry: return 200
        case .food: return 150
        case .tower: return 80
        case .gate: return 0
        }
    }

    var indoor: Bool { self >= .food }
}

/// 하루 안의 시간대. 자정부터 센 분이고 `to` 는 들어가지 않는다. 밤 12시는 1440
struct Span: Codable, Hashable {
    var from: Int
    var to: Int

    init(_ from: Int, _ to: Int) {
        self.from = from
        self.to = to
    }

    var ok: Bool { (0...1439).contains(from) && to > from && to <= 1440 }

    func contains(_ min: Int) -> Bool { min >= from && min < to }

    /// '오전 5시에서 낮 12시'
    var text: String { from == 0 && to == 1440 ? "하루 종일" : "\(Plan.clock(from))에서 \(Plan.clock(to))" }
}

/// 경로 지점 한 곳. 좌표는 폰 안에만 둔다
struct Spot: Codable, Hashable, Identifiable {
    var name: String
    var lat: Double
    var lng: Double
    /// 저장할 때 정확도(m). 좌표를 붙여 넣었으면 0
    var accM: Double = 0
    var kind: Kind
    /// 알리는 반경(m). 0 이면 종류의 기본값 (게이트는 알릴 거리)
    var radiusM: Int = 0
    var on: Bool = true
    /// 이 장소만의 요일 (월 1 에서 금 5). 비어 있으면 전체 설정을 따른다
    var days: Set<Int> = []
    /// 이 장소만의 시간대. 비어 있으면 전체 설정을 따른다
    var spans: [Span] = []

    /// 같은 종류에 같은 이름은 하나만 둔다
    var id: String { "\(kind.rawValue)/\(name)" }

    func radius(_ alertM: Int) -> Int {
        if radiusM > 0 { return radiusM }
        return kind == .gate ? alertM : kind.defaultR
    }
}

extension Spot {
    private enum Key: String, CodingKey { case name, lat, lng, accM, kind, radiusM, on, days, spans }

    /// 나중에 칸이 늘어도 옛 저장값을 그대로 읽는다
    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: Key.self)
        name = try c.decode(String.self, forKey: .name)
        lat = try c.decode(Double.self, forKey: .lat)
        lng = try c.decode(Double.self, forKey: .lng)
        kind = try c.decode(Kind.self, forKey: .kind)
        accM = (try? c.decode(Double.self, forKey: .accM)) ?? 0
        radiusM = (try? c.decode(Int.self, forKey: .radiusM)) ?? 0
        on = (try? c.decode(Bool.self, forKey: .on)) ?? true
        days = Set(((try? c.decode([Int].self, forKey: .days)) ?? []).filter { Plan.workdays.contains($0) })
        spans = Array(((try? c.decode([Span].self, forKey: .spans)) ?? []).filter(\.ok).prefix(Plan.spanMax))
    }
}

struct LogLine: Codable, Hashable {
    var at: Date
    var text: String
}

/// 지금 상태 한 장. 파일 하나에 통째로 저장한다
struct Snap: Equatable {
    var armed = false
    var front = false
    var back = false
    var armedAt: Date?
    var armedWhy = ""
    var clearedAt: Date?
    var clearedWhy = ""
    var spots: [Spot] = []
    var alertM = 60
    /// 알리는 요일 (월 1 에서 금 5 가운데)
    var days: Set<Int> = Set(Plan.workdays)
    var spans: [Span] = [Span(300, 720)]
    /// 마지막 단계까지 알린 차례 (Plan.roundKey)
    var remindedRound = ""
    /// 이번 차례에 알린(또는 지나친) 단계. `stageRound` 가 지금 차례일 때만 뜻이 있다
    var stageRound = ""
    var stages: Set<Kind> = []
    var stageSpots: Set<String> = []
    var stageAt: Date?
    /// 이 날은 타워 전까지 조용히 ('타워에서 붙일게요')
    var holdDay = ""
    /// 이 날은 쉬는 날 (재택, 휴가)
    var restDay = ""
    /// 마지막 단계 뒤 다시 울림 (분). 0 이면 안 울림
    var repeatMin = 3
    /// 진동을 더 여러 번
    var strong = false
    /// 이 때보다 나중에 찍은 사진만 본다
    var photoSince: Date?
    var routeVer = 0
    /// 경로를 직접 고쳤으면 기본 경로 판이 올라도 덮어쓰지 않는다
    var routeEdited = false
    var log: [LogLine] = []
}

extension Snap: Codable {
    private enum Key: String, CodingKey {
        case armed, front, back, armedAt, armedWhy, clearedAt, clearedWhy, spots, alertM, days, spans, remindedRound
        case stageRound, stages, stageSpots, stageAt, holdDay, restDay, repeatMin, strong, photoSince, routeVer, routeEdited, log
    }

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: Key.self)
        func get<T: Decodable>(_ k: Key, _ d: T) -> T { (try? c.decodeIfPresent(T.self, forKey: k)) ?? d }
        self.init()
        armed = get(.armed, false)
        front = get(.front, false)
        back = get(.back, false)
        armedAt = get(.armedAt, nil as Date?)
        armedWhy = get(.armedWhy, "")
        clearedAt = get(.clearedAt, nil as Date?)
        clearedWhy = get(.clearedWhy, "")
        spots = get(.spots, [])
        alertM = get(.alertM, 60)
        let d = Set(get(.days, [Int]()).filter { Plan.workdays.contains($0) })
        days = d.isEmpty ? Set(Plan.workdays) : d
        let sp = get(.spans, [Span]()).filter(\.ok)
        spans = sp.isEmpty ? [Span(300, 720)] : Array(sp.prefix(Plan.spanMax))
        remindedRound = get(.remindedRound, "")
        stageRound = get(.stageRound, "")
        stages = Set(get(.stages, [Kind]()))
        stageSpots = Set(get(.stageSpots, [String]()))
        stageAt = get(.stageAt, nil as Date?)
        holdDay = get(.holdDay, "")
        restDay = get(.restDay, "")
        repeatMin = get(.repeatMin, 3)
        strong = get(.strong, false)
        photoSince = get(.photoSince, nil as Date?)
        routeVer = get(.routeVer, 0)
        routeEdited = get(.routeEdited, false)
        log = get(.log, [])
    }

    func encode(to encoder: Encoder) throws {
        var c = encoder.container(keyedBy: Key.self)
        try c.encode(armed, forKey: .armed)
        try c.encode(front, forKey: .front)
        try c.encode(back, forKey: .back)
        try c.encodeIfPresent(armedAt, forKey: .armedAt)
        try c.encode(armedWhy, forKey: .armedWhy)
        try c.encodeIfPresent(clearedAt, forKey: .clearedAt)
        try c.encode(clearedWhy, forKey: .clearedWhy)
        try c.encode(spots, forKey: .spots)
        try c.encode(alertM, forKey: .alertM)
        try c.encode(days.sorted(), forKey: .days)
        try c.encode(spans, forKey: .spans)
        try c.encode(remindedRound, forKey: .remindedRound)
        try c.encode(stageRound, forKey: .stageRound)
        try c.encode(stages.sorted(), forKey: .stages)
        try c.encode(stageSpots.sorted(), forKey: .stageSpots)
        try c.encodeIfPresent(stageAt, forKey: .stageAt)
        try c.encode(holdDay, forKey: .holdDay)
        try c.encode(restDay, forKey: .restDay)
        try c.encode(repeatMin, forKey: .repeatMin)
        try c.encode(strong, forKey: .strong)
        try c.encodeIfPresent(photoSince, forKey: .photoSince)
        try c.encode(routeVer, forKey: .routeVer)
        try c.encode(routeEdited, forKey: .routeEdited)
        try c.encode(log, forKey: .log)
    }
}
