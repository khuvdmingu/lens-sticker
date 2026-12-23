import Foundation

/// 앱이 위젯에 건네는 상태 한 장. 좌표와 기록은 넣지 않는다
struct Glance: Codable, Equatable {
    var snap: Snap
    /// 사진을 다 볼 수 있나
    var photos: Bool
    /// 뗐는데 알림을 막는 것 (권한)
    var problem: String?
    /// 회사 가는 길을 보고 있나
    var watching: Bool
    /// 무료 계정으로 설치한 앱이 멈추는 때
    var expires: Date?

    init(_ s: Snap, photos: Bool, problem: String?, watching: Bool, expires: Date?) {
        snap = s
        snap.log = []
        snap.photoSince = nil
        snap.stageAt = nil
        snap.stageSpots = []
        for i in snap.spots.indices {
            snap.spots[i].lat = 0
            snap.spots[i].lng = 0
            snap.spots[i].accM = 0
        }
        self.photos = photos
        // 붙어 있으면 권한은 글에 안 나온다. 넣어 두면 위젯을 쓸데없이 다시 그린다
        self.problem = s.armed ? problem : nil
        self.watching = watching
        self.expires = expires
    }

    func live(_ now: Date) -> Live {
        if let expires, now >= expires {
            return Live(kind: .problem, emoji: "⏳", word: "다시 설치해 주세요", title: "7일이 지나 앱이 멈췄어요", sub: "다시 설치할 때까지 알림이 안 와요")
        }
        // 앱이 갑자기 꺼지면 '보는 중'이 남을 수 있어서 시간 안에서만 믿는다
        return Live.of(snap, now, photos: photos, problem: problem, watching: watching && Rules.inWindow(snap, now), fix: "앱을 열어 주세요")
    }

    /// 글이 바뀌는 때: 자정, 시간대가 시작하고 끝나는 때, 설치 기한. 앱이 꺼져 있어도 위젯이 이때마다 바뀐다
    func changes(after now: Date) -> [Date] {
        let today = Plan.cal.startOfDay(for: now)
        var at = Set<Date>()
        for i in 0..<3 {
            guard let d = Plan.cal.date(byAdding: .day, value: i, to: today) else { continue }
            at.insert(d)
            for x in snap.spots.flatMap({ Plan.spansOn(snap, $0, d) }) {
                for m in [x.from - Plan.lead, x.from, x.to] {
                    if let t = Plan.cal.date(byAdding: .minute, value: m, to: d) { at.insert(t) }
                }
            }
        }
        let soon = at.filter { $0 > now }.sorted().prefix(40)
        guard let expires, expires > now else { return Array(soon) }
        return soon.filter { $0 < expires } + [expires]
    }
}
