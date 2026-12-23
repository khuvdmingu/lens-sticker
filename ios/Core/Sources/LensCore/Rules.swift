import Foundation

/// 언제 알리나. 시간 계산은 Plan 이 하고 여기서는 지금 상태와 묶는다 (안드로이드 data/Rules.kt)
enum Rules {
    static func inWindow(_ s: Snap, _ now: Date) -> Bool { !Plan.watch(s, now).isEmpty }

    /// 이번 차례에 마지막 단계까지 알렸나
    static func reminded(_ s: Snap, _ now: Date) -> Bool { s.remindedRound == Plan.roundKey(s, now) }

    static func activeToday(_ s: Snap, _ now: Date) -> Bool { !Plan.rounds(s, now).isEmpty }

    static func restToday(_ s: Snap, _ now: Date) -> Bool { s.restDay == Plan.dayKey(now) }

    static func holdToday(_ s: Snap, _ now: Date) -> Bool { s.holdDay == Plan.dayKey(now) }

    /// 지금 길을 살펴야 하나: 뗌, 지켜볼 장소 있음, 이번 차례 마지막 단계 아직, 쉬는 날 아님
    static func shouldWatch(_ s: Snap, _ now: Date) -> Bool {
        s.armed && inWindow(s, now) && !reminded(s, now) && !restToday(s, now)
    }

    static func stagesNow(_ s: Snap, _ now: Date) -> Set<Kind> { s.stageRound == Plan.roundKey(s, now) ? s.stages : [] }

    static func spotsNow(_ s: Snap, _ now: Date) -> Set<String> { s.stageRound == Plan.roundKey(s, now) ? s.stageSpots : [] }

    /// '타워에서 붙일게요' 단추에 쓸 타워 이름 (켜 둔 타워만)
    static func towerName(_ s: Snap) -> String? { s.spots.first { $0.kind == .tower && $0.on }?.name }

    static func sidesText(_ front: Bool, _ back: Bool) -> String {
        if front && !back { return "앞 카메라" }
        if back && !front { return "뒤 카메라" }
        return "앞과 뒤 카메라"
    }

    /// 받침이 있나. 한글이 아니면 nil
    private static func batchim(_ word: String) -> Bool? {
        guard let u = word.trimmingCharacters(in: .whitespaces).unicodeScalars.last?.value, (0xAC00...0xD7A3).contains(u) else { return nil }
        return (u - 0xAC00) % 28 != 0
    }

    static func eulReul(_ word: String) -> String { batchim(word) == false ? "를" : "을" }

    static func whenText(_ d: Date) -> String {
        let c = Plan.cal.dateComponents([.month, .day], from: d)
        return "\(c.month ?? 0)월 \(c.day ?? 0)일 \(Plan.clock(Plan.minute(d)))"
    }

    static func shortText(_ d: Date) -> String {
        let c = Plan.cal.dateComponents([.month, .day, .hour, .minute], from: d)
        return String(format: "%d/%d %02d:%02d", c.month ?? 0, c.day ?? 0, c.hour ?? 0, c.minute ?? 0)
    }
}

/// 켜짐, 꺼짐을 한눈에 (홈 맨 위 배너)
enum LiveKind { case off, on, watching, alert, problem }

/// `word` 크게 쓰는 한두 낱말, `title` 한 줄 설명, `sub` 다음에 일어날 일
struct Live: Equatable {
    var kind: LiveKind
    var emoji: String
    var word: String
    var title: String
    var sub: String

    /// `photos` 사진을 다 볼 수 있나, `problem` 권한처럼 알림을 막는 것, `fix` 막혔을 때 할 일
    static func of(_ s: Snap, _ now: Date, photos: Bool, problem: String?, watching: Bool, fix: String = "아래 준비 목록을 봐 주세요") -> Live {
        guard s.armed else {
            if !photos {
                return Live(kind: .problem, emoji: "⚠️", word: "꺼짐, 확인 필요", title: "사진을 못 봐서 뗀 걸 몰라요", sub: "사진 접근을 '전체 접근 허용'으로 바꿔 주세요")
            }
            return Live(kind: .off, emoji: "🔒", word: "꺼짐", title: "스티커 붙어 있어요", sub: "카메라로 찍으면 회사 가는 길에 알아채고 켜져요")
        }
        let why = s.spots.isEmpty ? "회사 가는 길이 없어요" : !s.spots.contains(where: \.on) ? "켜 둔 장소가 없어요" : problem
        if let why {
            return Live(kind: .problem, emoji: "⚠️", word: "켜짐, 확인 필요", title: "뗐지만 알림이 못 가요", sub: "\(why). \(fix)")
        }
        if Rules.reminded(s, now) {
            return Live(kind: .alert, emoji: "🚨", word: "붙여 주세요", title: "마지막 장소까지 알렸어요", sub: "붙였으면 ✅ 붙였어요를 눌러 꺼요")
        }
        if Rules.restToday(s, now) {
            return Live(kind: .on, emoji: "😴", word: "켜짐, 오늘은 쉬어요", title: "오늘은 알리지 않아요", sub: nextText(s, now))
        }
        if watching {
            let hold = Rules.holdToday(s, now) ? "⏭ \(Rules.towerName(s) ?? "타워") 전까지 조용히  " : ""
            return Live(kind: .watching, emoji: "🚌", word: "켜짐, 보는 중", title: "회사 가는 길을 보고 있어요", sub: hold + stageLine(s, now))
        }
        return Live(kind: .on, emoji: "🔔", word: "켜짐", title: "뗐어요, 출근길에 알려 드려요", sub: nextText(s, now))
    }

    /// 🚌✓  🏁  🍱  🏢  🚪 (이번에 지난 단계에 ✓)
    static func stageLine(_ s: Snap, _ now: Date) -> String {
        let done = Rules.stagesNow(s, now)
        return Set(s.spots.filter(\.on).map(\.kind)).sorted().map { done.contains($0) ? "\($0.emoji)✓" : $0.emoji }.joined(separator: "  ")
    }

    static func nextText(_ s: Snap, _ now: Date) -> String {
        let rest = Rules.restToday(s, now)
        if !rest && !Plan.live(s, now).isEmpty { return "지금 알림 시간이에요. 회사 2.5km 안에 오면 길을 봐요" }
        guard let at = Plan.nextOpen(s, now, skipToday: rest) else { return "알림이 올 시간이 없어요" }
        let gap = Plan.cal.dateComponents([.day], from: Plan.cal.startOfDay(for: now), to: Plan.cal.startOfDay(for: at)).day ?? 0
        let day = gap == 0 ? "오늘" : gap == 1 ? "내일" : "\(Plan.dayShort(Plan.weekday(at)))요일"
        let m = Plan.minute(at)
        return m == 0 ? "\(day) 회사 가는 길에 알려요" : "\(day) \(Plan.clock(m))부터 회사 가는 길에 알려요"
    }
}
