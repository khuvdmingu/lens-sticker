#if DEBUG
import Foundation

/// 가상 아이폰에서 화면을 찍고 길 알림을 시험할 때만 쓴다.
/// 실행할 때 `-demo armed -screen settings` 처럼 넘긴 때만 움직인다
enum Demo {
    static func apply() {
        let d = UserDefaults.standard
        guard let mode = d.string(forKey: "demo") else { return }
        if !Store.shared.snap.spots.contains(where: { $0.name == "시험 역" }) { seed(mode) }
        switch d.string(forKey: "screen") {
        case "spot": Nav.shared.edit = Nav.Edit(spot: Store.shared.snap.spots.first { $0.kind == .food })
        case let s?: Nav.shared.path = Nav.Screen(rawValue: s).map { [$0] } ?? []
        default: break
        }
    }

    /// 남쪽에서 북쪽으로 걸어 들어가는 가짜 길
    private static func seed(_ mode: String) {
        func spot(_ n: String, _ k: Kind, _ lat: Double, _ r: Int) -> Spot { Spot(name: n, lat: lat, lng: 127, kind: k, radiusM: r) }
        Store.shared.edit {
            $0.spots = [
                spot("시험 역", .early, 37.000, 150), spot("시험 입구", .entry, 37.010, 200), spot("시험 식당", .food, 37.014, 70),
                spot("시험 타워", .tower, 37.020, 90), spot("시험 게이트", .gate, 37.0206, 30),
            ]
            $0.routeEdited = true
            if mode == "route" {
                $0.spans = [Span(0, 1440)]
                $0.photoSince = Date().addingTimeInterval(-3600)
                // 밥과 타워는 앞 알림과 2분을 띄우니 빼고 짧게 본다 (그 규칙은 CoreTests 가 본다)
                $0.spots[2].on = false
                $0.spots[3].on = false
            } else {
                $0.spots[2].spans = [Span(690, 780)]
            }
        }
        if mode == "armed" { Sticker.markOff("사진", front: false, back: true) }
    }
}
#endif
