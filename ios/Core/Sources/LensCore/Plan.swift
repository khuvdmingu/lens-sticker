import Foundation

/// 언제, 어느 장소를 보나. 안드로이드 data/Plan.kt 와 같은 규칙이다.
/// 요일과 시간대는 전체 설정이 있고 장소마다 따로 정할 수도 있다. 토요일과 일요일은 늘 끈다.
/// 켜진 장소들의 시간대를 합친 한 덩어리를 '차례'라고 부른다. 단계 알림은 차례마다 한 번씩 돈다.
enum Plan {
    /// 위치는 이만큼 먼저 보기 시작한다
    static let lead = 15
    static let spanMax = 4
    /// 월 1 에서 금 5
    static let workdays = [1, 2, 3, 4, 5]

    static var cal: Calendar = {
        var c = Calendar(identifier: .gregorian)
        c.timeZone = .autoupdatingCurrent
        return c
    }()

    static func minute(_ t: Date) -> Int {
        let c = cal.dateComponents([.hour, .minute], from: t)
        return (c.hour ?? 0) * 60 + (c.minute ?? 0)
    }

    /// 월 1 에서 일 7
    static func weekday(_ t: Date) -> Int { (cal.component(.weekday, from: t) + 5) % 7 + 1 }

    static func dayKey(_ t: Date) -> String {
        let c = cal.dateComponents([.year, .month, .day], from: t)
        return String(format: "%04d-%02d-%02d", c.year ?? 0, c.month ?? 0, c.day ?? 0)
    }

    /// 이 장소를 이 날 보는 시간대 (꺼 둔 장소, 주말, 고르지 않은 요일이면 없음)
    static func spansOn(_ s: Snap, _ g: Spot, _ day: Date) -> [Span] {
        let w = weekday(day)
        guard g.on, workdays.contains(w) else { return [] }
        guard (g.days.isEmpty ? s.days : g.days).contains(w) else { return [] }
        return g.spans.isEmpty ? s.spans : g.spans
    }

    /// 지금 알릴 수 있는 장소
    static func live(_ s: Snap, _ now: Date) -> [Spot] {
        let m = minute(now)
        return s.spots.filter { g in spansOn(s, g, now).contains { $0.contains(m) } }
    }

    /// 지금 지켜볼 장소. 곧 시작할 곳도 `lead` 분 먼저 넣는다 (알리는 건 `live` 만)
    static func watch(_ s: Snap, _ now: Date) -> [Spot] {
        let m = minute(now)
        return s.spots.filter { g in spansOn(s, g, now).contains { m >= $0.from - lead && m < $0.to } }
    }

    /// 이 날의 차례들. 겹치거나 `lead` 분 안에 이어지는 시간대는 하나로 본다
    static func rounds(_ s: Snap, _ day: Date) -> [Span] { merge(s.spots.flatMap { spansOn(s, $0, day) }) }

    static func merge(_ spans: [Span]) -> [Span] {
        var out: [Span] = []
        for x in spans.filter(\.ok).sorted(by: { $0.from < $1.from }) {
            if let last = out.last, x.from - last.to <= lead {
                out[out.count - 1] = Span(last.from, max(last.to, x.to))
            } else {
                out.append(x)
            }
        }
        return out
    }

    /// 지금 도는 차례, 아니면 오늘 마지막으로 돈 차례
    private static func roundAt(_ s: Snap, _ now: Date) -> Span? {
        let m = minute(now)
        return rounds(s, now).last { $0.from - lead <= m }
    }

    /// 차례 이름표. 다음 차례에는 처음부터 다시 알린다
    static func roundKey(_ s: Snap, _ now: Date) -> String {
        "\(dayKey(now))@\(roundAt(s, now).map { String($0.from) } ?? "-")"
    }

    /// 시간대나 장소를 바꿔 지금 차례 이름표가 바뀌었을 때, 같은 때를 가리키면 새 이름표 (안드로이드 Plan.carry).
    /// 그러지 않으면 9시 반에 '5시에서 12시'를 '6시에서 10시'로 바꾸는 순간 끝난 차례가 처음부터 다시 울린다
    static func carry(_ before: Snap, _ after: Snap, _ now: Date) -> String? {
        guard let old = roundAt(before, now), let new = roundAt(after, now) else { return nil }
        let key = roundKey(after, now)
        guard key != roundKey(before, now) else { return nil }
        return old.from < new.to && new.from < old.to ? key : nil
    }

    /// [carry] 를 적용한 저장값: '다 알렸어요'와 '알린 단계' 기록을 새 이름표로 옮긴다
    static func carried(_ before: Snap, _ after: Snap, _ now: Date) -> Snap {
        guard let key = carry(before, after, now) else { return after }
        let old = roundKey(before, now)
        var s = after
        if before.remindedRound == old, s.remindedRound == old { s.remindedRound = key }
        if before.stageRound == old, s.stageRound == old { s.stageRound = key }
        return s
    }

    /// 이번 차례에서 마지막으로 알릴 단계. 시간이 이미 끝난 장소는 기다리지 않는다
    static func finalKind(_ s: Snap, _ now: Date) -> Kind? {
        guard let r = roundAt(s, now) else { return nil }
        let m = minute(now)
        return s.spots
            .filter { g in spansOn(s, g, now).contains { $0.to > m && $0.from < r.to && $0.to > r.from } }
            .map(\.kind).max()
    }

    /// 다음 차례가 시작하는 때. 알림이 올 시간이 아예 없으면 nil
    static func nextOpen(_ s: Snap, _ now: Date, skipToday: Bool) -> Date? {
        let today = cal.startOfDay(for: now)
        for i in (skipToday ? 1 : 0)...8 {
            guard let d = cal.date(byAdding: .day, value: i, to: today) else { continue }
            for r in rounds(s, d) {
                if let t = cal.date(byAdding: .minute, value: r.from, to: d), t > now { return t }
            }
        }
        return nil
    }

    /// 들어온 장소들(`hits`, 가까운 순서) 가운데 이번에 알릴 곳. 이미 지나온 단계는 다시 알리지 않고,
    /// 같은 단계에 장소가 여럿이면 아직 안 알린 곳만 알린다
    static func pick(_ hits: [Spot], doneKinds: Set<Kind>, doneSpots: Set<String>) -> Spot? {
        let reached = doneKinds.map(\.order).max() ?? -1
        let left = hits.filter { $0.kind.order > reached || ($0.kind.order == reached && !doneSpots.contains($0.id)) }
        guard let top = left.map(\.kind).max() else { return nil }
        return left.first { $0.kind == top }
    }

    /// '시간대 더하기'를 눌렀을 때 넣을 한 시간. 뒤에 자리가 없으면 앞에서 찾고, 없으면 nil
    static func suggest(_ spans: [Span]) -> Span? {
        if spans.count >= spanMax { return nil }
        let all = merge(spans)
        guard let last = all.last, let first = all.first else { return Span(300, 720) }
        let from = (last.to + 60 + 29) / 30 * 30
        if from + 60 <= 1440 { return Span(from, from + 60) }
        return first.from >= 120 ? Span(first.from - 120, first.from - 60) : nil
    }

    // MARK: 글

    /// '오전 5시', '오후 1시 30분', '낮 12시', '밤 12시'
    static func clock(_ min: Int) -> String {
        let h = (min / 60) % 24, m = min % 60
        return "\(part(h)) \(hour12(h))시" + (m > 0 ? " \(m)분" : "")
    }

    private static func hour12(_ h: Int) -> Int { h % 12 == 0 ? 12 : h % 12 }

    private static func part(_ h: Int) -> String {
        if h == 0 { return "밤" }
        if h < 12 { return "오전" }
        return h == 12 ? "낮" : "오후"
    }

    static func dayShort(_ d: Int) -> String { ["월", "화", "수", "목", "금", "토", "일"][d - 1] }

    /// '평일' 또는 '월, 수, 금'
    static func daysText(_ days: Set<Int>) -> String {
        days.isSuperset(of: workdays) ? "평일" : workdays.filter(days.contains).map(dayShort).joined(separator: ", ")
    }

    /// '평일 오전 5시에서 낮 12시'
    static func text(_ days: Set<Int>, _ spans: [Span]) -> String {
        "\(daysText(days)) \(spans.map(\.text).joined(separator: ", "))"
    }

    /// 이 장소만의 시간. 전체 설정을 따르면 nil
    static func ownText(_ s: Snap, _ g: Spot) -> String? {
        g.days.isEmpty && g.spans.isEmpty ? nil : text(g.days.isEmpty ? s.days : g.days, g.spans.isEmpty ? s.spans : g.spans)
    }
}
