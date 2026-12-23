import Foundation

/// 회사 가는 길에서 언제 무엇을 알릴지 정하는 계산만 (안드로이드 place/ApproachService.kt 와 같은 기준).
/// 위치 받기, 알림 보내기는 앱의 RouteWatcher 가 한다.
struct Approach {
    static let maxSec = 50 * 60.0
    static let idleSec = 5 * 60.0
    static let nearM = 800.0
    /// 밥, 타워 알림은 앞 알림과 이만큼 띄운다
    static let gapSec = 2 * 60.0
    static let gateAfterTowerSec = 2 * 60.0
    static let nearFallbackSec = 6 * 60.0
    static let gateInnerM = 250.0
    /// 밥 장소는 반경 안에 이만큼 머물러야 들른 걸로 본다 (옆을 지나기만 하는 날은 안 알림)
    static let foodStaySec = 60.0

    struct Hit: Equatable {
        var spot: Spot
        var reason: String
    }

    /// 이번에 알릴 것 하나와, 그 뒤에 저장할 값
    struct Fire: Equatable {
        var spot: Spot
        var reason: String
        var round: String
        var stages: Set<Kind>
        var stageSpots: Set<String>
        var skipped: [Kind]
        /// 이번 차례 마지막 단계
        var final: Bool
        /// '타워에서 붙일게요'로 미뤄서 기록만 남긴다
        var quiet: Bool
    }

    private(set) var startedAt: Date
    /// 알릴 장소가 하나라도 열린 뒤로 센 시작
    private(set) var liveSince: Date
    private(set) var lastNearAt: Date
    private(set) var bestText = "위치 못 잡음"
    private var bestD = Double.greatestFiniteMagnitude
    private var lastFixAt: Date?
    private var nearGateSec = 0.0
    private var history: [(at: Date, d: Double)] = []
    /// 밥 장소마다 반경 안에 처음 들어온 때 (나가면 지운다)
    private var foodSince: [String: Date] = [:]

    init(_ now: Date) {
        startedAt = now
        liveSince = now
        lastNearAt = now
    }

    static func distance(_ la1: Double, _ ln1: Double, _ la2: Double, _ ln2: Double) -> Double {
        let r = Double.pi / 180
        let a = pow(sin((la2 - la1) * r / 2), 2) + cos(la1 * r) * cos(la2 * r) * pow(sin((ln2 - ln1) * r / 2), 2)
        return 6_371_000 * 2 * atan2(sqrt(a), sqrt(1 - a))
    }

    static func nearest(_ spots: [Spot], _ lat: Double, _ lng: Double) -> (spot: Spot, d: Double)? {
        spots.map { ($0, distance(lat, lng, $0.lat, $0.lng)) }.min { $0.1 < $1.1 }
    }

    /// 새 위치 하나. 지금 들어와 있는 장소들을 가까운 순서로 돌려준다
    mutating func onFix(_ s: Snap, _ now: Date, lat: Double, lng: Double, acc: Double) -> [Hit] {
        let dists = Plan.watch(s, now)
            .map { (g: $0, d: Approach.distance(lat, lng, $0.lat, $0.lng)) }
            .sorted { $0.d < $1.d }
        let live = Set(Plan.live(s, now).map(\.id))
        if let n = dists.first {
            if n.d <= Approach.nearM { lastNearAt = now }
            if n.d < bestD {
                bestD = n.d
                bestText = "\(n.g.kind.emoji) \(n.g.name) \(Int(n.d))m"
            }
        }

        // 게이트로 다가오는 중인지 (가장 가까운 게이트 기준)
        let gate = dists.first { $0.g.kind == .gate }
        var approaching = false
        if let gate {
            history.append((now, gate.d))
            history.removeAll { now.timeIntervalSince($0.at) > 90 }
            // 15초 넘게 지난 기록보다 10m 넘게 가까워졌으면 다가오는 중
            approaching = history.contains { now.timeIntervalSince($0.at) >= 15 && $0.d - gate.d >= 10 }
            if gate.d <= Approach.gateInnerM, let last = lastFixAt { nearGateSec += min(now.timeIntervalSince(last), 10) }
        }
        lastFixAt = now

        var hits: [Hit] = []
        // 시작 전이거나 끝난 장소는 지켜보기만 하고 알리지 않는다
        for (g, d) in dists where live.contains(g.id) {
            let r = Double(g.radius(s.alertM))
            let ok: Bool
            switch g.kind {
            case .gate: ok = d <= r && acc <= max(40, r * 0.75) && (approaching || d <= r / 2)
            case .early, .entry: ok = d <= r && acc <= max(r, 35)
            // 건물 안은 위치가 흐리니 정확도만큼 너그럽게 본다
            case .food, .tower: ok = d <= r + min(acc, 50) && acc <= 100
            }
            if g.kind == .food {
                guard ok else { foodSince[g.id] = nil; continue }
                let since = foodSince[g.id] ?? now
                foodSince[g.id] = since
                guard now.timeIntervalSince(since) >= Approach.foodStaySec else { continue }
                hits.append(Hit(spot: g, reason: "\(Int(d))m, 정확도 \(Int(acc))m, \(Int(now.timeIntervalSince(since)))초 머묾"))
                continue
            }
            if ok { hits.append(Hit(spot: g, reason: "\(Int(d))m, 정확도 \(Int(acc))m")) }
        }
        // 타워 지점이 없을 때만: 게이트 250m 안에 6분째면 알린다
        if let gate, live.contains(gate.g.id), !dists.contains(where: { $0.g.kind == .tower }), nearGateSec >= Approach.nearFallbackSec {
            hits.append(Hit(spot: gate.g, reason: "게이트 250m 안에 6분째"))
        }
        return hits
    }

    /// 들어온 지점들 가운데 이번에 알릴 단계를 고른다
    static func choose(_ s: Snap, _ now: Date, _ hits: [Hit]) -> Fire? {
        guard s.armed, !hits.isEmpty else { return nil }
        let done = Rules.stagesNow(s, now)
        guard let spot = Plan.pick(hits.map(\.spot), doneKinds: done, doneSpots: Rules.spotsNow(s, now)) else { return nil }
        if spot.kind.indoor, spot.kind != .gate, !done.isEmpty, let at = s.stageAt, now.timeIntervalSince(at) < gapSec { return nil }
        // 같은 단계의 장소가 겹쳐 있으면 한 번만 알린다
        let same = Set(hits.map(\.spot).filter { $0.kind == spot.kind }.map(\.id))
        return fire(s, now, spot, hits.first { $0.spot.id == spot.id }?.reason ?? "", same)
    }

    /// 타워까지 알렸는데 게이트를 못 잡으면 시간으로 알린다 (건물 안이라 위치가 약할 때)
    static func gateFallback(_ s: Snap, _ now: Date) -> Fire? {
        let done = Rules.stagesNow(s, now)
        guard s.armed, done.contains(.tower), !done.contains(.gate), let at = s.stageAt else { return nil }
        guard now.timeIntervalSince(at) >= gateAfterTowerSec, let g = Plan.live(s, now).first(where: { $0.kind == .gate }) else { return nil }
        return fire(s, now, g, "타워 알림 2분 뒤", [g.id])
    }

    private static func fire(_ s: Snap, _ now: Date, _ spot: Spot, _ reason: String, _ same: Set<String>) -> Fire {
        let done = Rules.stagesNow(s, now)
        let last = Plan.finalKind(s, now)
        let watch = Set(Plan.watch(s, now).map(\.kind))
        let skipped = Kind.allCases.filter { $0 < spot.kind && !done.contains($0) && watch.contains($0) }
        // '타워에서 붙일게요'로 조용히 하는 건 이번 차례에 타워나 게이트가 남아 있을 때만
        let later = last.map { $0 >= .tower } ?? false
        return Fire(
            spot: spot,
            reason: reason,
            round: Plan.roundKey(s, now),
            stages: done.union(skipped).union([spot.kind]),
            stageSpots: Rules.spotsNow(s, now).union(same),
            skipped: skipped,
            final: spot.kind == last,
            quiet: Rules.holdToday(s, now) && spot.kind < .tower && later
        )
    }

    /// 위치 보기를 멈출 때. nil 이면 계속, 빈 글이면 말없이 멈춘다
    mutating func stopReason(_ s: Snap, _ now: Date) -> String? {
        if Plan.live(s, now).isEmpty { liveSince = now }
        if !s.armed || Rules.reminded(s, now) || Rules.restToday(s, now) { return "" }
        if !Rules.inWindow(s, now) { return "알림 시간이 끝나 위치 보기를 껐어요" }
        if now.timeIntervalSince(liveSince) > Approach.maxSec { return "50분이 지나 위치 보기를 껐어요 (가장 가까이: \(bestText))" }
        if now.timeIntervalSince(startedAt) > Approach.idleSec, now.timeIntervalSince(lastNearAt) > Approach.idleSec {
            return "경로 근처가 아니라 위치 보기를 쉬어요 (가장 가까이: \(bestText))"
        }
        return nil
    }
}

/// 알림 글 (제목, 본문)
enum Words {
    static func of(_ kind: Kind, _ place: String, sides: String, again: Bool = false) -> (title: String, body: String) {
        if again { return ("🚨📸 아직 안 붙였어요! 🚨", "🚪 \(place) 앞이에요. \(sides)에 스티커 붙여 주세요 🔒") }
        switch kind {
        case .early: return ("🚌 \(place) 지나는 중 👀", "📸 \(sides) 스티커 챙길 시간이에요. 곧 회사예요!")
        case .entry: return ("🏁 \(place), 거의 다 왔어요 ✋", "📸 \(sides) 스티커를 미리 꺼내 두세요")
        case .food: return ("🍱 밥 받고 나오면서 붙여요 🙌", "📸 \(sides)에 스티커 붙이고 올라가요")
        case .tower: return ("🏢 \(place) 들어왔어요 🚨", "🚪 게이트 전에 \(sides)에 스티커 붙여요! 타워 지하 식당에서 밥 받으면 받고 올라가면서요")
        case .gate: return ("🚨🚪 \(place) 앞이에요! 🚪🚨", "🔒📸 \(sides) 스티커 붙였는지 꼭 봐요")
        }
    }

    /// 아이폰은 진동 모양을 정할 수 없어서 울리는 횟수로 세기를 나눈다. 안쪽으로 갈수록 여러 번
    static func buzz(_ kind: Kind, strong: Bool) -> Int {
        let n = kind == .gate ? 3 : kind == .tower ? 2 : 1
        return strong ? n + 1 : n
    }
}
