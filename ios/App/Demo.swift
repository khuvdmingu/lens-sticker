#if DEBUG
import UIKit
import UserNotifications

/// 가상 아이폰에서 화면을 찍고 길 알림을 시험할 때만 쓴다.
/// 실행할 때 `-demo armed -screen settings -scroll 700` 처럼 넘긴 때만 움직인다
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
        let y = d.double(forKey: "scroll")
        if y > 0 { DispatchQueue.main.asyncAfter(deadline: .now() + 1.5) { scroll(to: y) } }
        if mode == "route" {
            // 묻는 창 없이 받는 조용한 알림. 가상 아이폰에는 알림 권한을 넣어 줄 방법이 없다
            UNUserNotificationCenter.current().requestAuthorization(options: [.alert, .sound, .badge, .provisional]) { _, _ in }
        }
        if mode == "report" { report() }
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

    private static func scroll(to y: Double) {
        func find(_ v: UIView) -> UIScrollView? {
            if let s = v as? UIScrollView, s.contentSize.height > s.bounds.height { return s }
            return v.subviews.reversed().lazy.compactMap(find).first
        }
        let windows = UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }.flatMap(\.windows)
        guard let s = windows.reversed().lazy.compactMap(find).first else { return }
        let end = s.contentSize.height - s.bounds.height + s.adjustedContentInset.bottom
        s.setContentOffset(CGPoint(x: 0, y: min(y, end)), animated: false)
    }

    /// 권한과 사진 판정, 보낸 알림을 기록에 남긴다
    private static func report() {
        Task { @MainActor in
            Store.shared.log("점검: 사진 접근 \(PhotoScanner.shared.access.text), 위치 항상 \(Ready.shared.always)")
            for l in await PhotoScanner.shared.diagnose(3) { Store.shared.log("점검: \(l)") }
            for n in await UNUserNotificationCenter.current().deliveredNotifications() { Store.shared.log("점검: 온 알림 \(n.request.content.title)") }
        }
    }
}
#endif
