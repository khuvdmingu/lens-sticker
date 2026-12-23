import Foundation
import WidgetKit

/// 앱의 상태를 위젯에 건넨다. 메인 스레드에서만 부른다
enum WidgetSync {
    private static var last = WidgetLink.read()
    private static var queued = false

    /// 여러 곳이 한꺼번에 바꿔도 한 번만 건넨다. 뒤에서 깨어난 앱은 몇 초 만에 다시 멈출 수 있어서 권한을 기다리지 않는다
    static func soon() {
        guard !queued else { return }
        queued = true
        DispatchQueue.main.async {
            queued = false
            now()
        }
    }

    static func now() {
        let s = Store.shared.snap, r = Ready.shared
        let g = Glance(s, photos: r.photos == .full, problem: r.problem, watching: RouteWatcher.shared.watching, expires: Profile.expires)
        guard g != last, WidgetLink.write(g) else { return }
        last = g
        WidgetCenter.shared.reloadTimelines(ofKind: WidgetLink.kind)
    }

    /// 위젯이 앱 없이 적어 둔 '붙였어요'를 마저 한다. 그 뒤에 다시 뗐으면 넘긴다
    static func takeDone() {
        guard let at = WidgetLink.takeDone(), Store.shared.snap.armed, (Store.shared.snap.armedAt ?? .distantPast) < at else { return }
        Sticker.markOn("위젯에서 '붙였어요'")
    }
}
