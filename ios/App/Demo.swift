#if DEBUG
import SwiftUI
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
        case "widget":
            Task { @MainActor in
                try? await Task.sleep(nanoseconds: 700_000_000)
                showWidgets()
            }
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

    /// 위젯을 홈 화면에 놓는 일은 시험 도구로 못 해서, 같은 그림을 상태마다 앱 화면에 늘어놓는다
    @MainActor
    private static func showWidgets() {
        guard #available(iOS 17.0, *) else { return }
        let scene = UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }.first
        let vc = UIHostingController(rootView: WidgetSheet())
        vc.modalPresentationStyle = .fullScreen
        scene?.windows.first?.rootViewController?.present(vc, animated: false)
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

/// 작은 것(158x158)과 가로로 긴 것(338x158). 요즘 아이폰에서 가장 좁은 크기다.
/// `-scroll 0` 은 작은 것 여덟, 1에서 3은 긴 것 셋씩, 3에는 마지막 작은 것도 나온다
@available(iOS 17.0, *)
private struct WidgetSheet: View {
    private struct Case: Identifiable {
        let id: Int
        let live: Live
        let armed: Bool
    }

    private var cases: [Case] {
        let names: [(String, Kind)] = [("시험 역", .early), ("시험 입구", .entry), ("시험 식당", .food), ("시험 타워", .tower), ("시험 게이트", .gate)]
        // 2026-12-21 은 월요일
        func at(_ h: Int, _ m: Int = 0) -> Date { Plan.cal.date(from: DateComponents(year: 2026, month: 12, day: 21, hour: h, minute: m)) ?? Date() }
        func one(_ now: Date, armed: Bool = true, photos: Bool = true, problem: String? = nil, watching: Bool = false, dead: Bool = false, _ f: (inout Snap) -> Void = { _ in }) -> (Live, Bool) {
            var s = Snap()
            s.armed = armed
            s.spots = names.map { Spot(name: $0.0, lat: 0, lng: 0, kind: $0.1) }
            f(&s)
            return (Glance(s, photos: photos, problem: problem, watching: watching, expires: dead ? now : nil).live(now), armed && !dead)
        }
        let all = [
            one(at(20), armed: false), one(at(20)), one(at(8)),
            one(at(8), watching: true) { $0.holdDay = Plan.dayKey(at(8)); $0.stageRound = Plan.roundKey($0, at(8)); $0.stages = [.early] },
            one(at(9)) { $0.remindedRound = Plan.roundKey($0, at(9)) },
            one(at(9)) { $0.restDay = Plan.dayKey(at(9)) },
            one(at(9), problem: "위치 권한이 모자라요"), one(at(9), armed: false, photos: false), one(at(9), dead: true),
        ]
        return all.enumerated().map { Case(id: $0.offset, live: $0.element.0, armed: $0.element.1) }
    }

    var body: some View {
        let page = UserDefaults.standard.integer(forKey: "scroll")
        VStack(alignment: .leading, spacing: 8) {
            if page == 0 {
                LazyVGrid(columns: [GridItem(.fixed(158), spacing: 8), GridItem(.fixed(158))], alignment: .leading, spacing: 8) {
                    ForEach(cases.prefix(8)) { tile($0, false) }
                }
            } else {
                ForEach(cases.dropFirst((page - 1) * 3).prefix(3)) { tile($0, true) }
                if page == 3 { ForEach(cases.suffix(1)) { tile($0, false) } }
            }
        }
        .padding(8)
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
        .background(Color.black)
    }

    private func tile(_ c: Case, _ wide: Bool) -> some View {
        StateView(live: c.live, armed: c.armed, wide: wide)
            .padding(16)
            .frame(width: wide ? 338 : 158, height: 158)
            .background(StateView.ground(c.live.kind))
            .clipShape(RoundedRectangle(cornerRadius: 24, style: .continuous))
    }
}
#endif
