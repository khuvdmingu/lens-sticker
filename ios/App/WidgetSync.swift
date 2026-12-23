import Foundation
import WidgetKit

/// 앱의 상태를 위젯에 건넨다. 메인 스레드에서만 부른다
enum WidgetSync {
    private static var last = WidgetLink.read()
    private static var queued = false

    /// 여러 곳이 한꺼번에 바꿔도 한 번만 건넨다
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
        // 알림 권한은 조금 늦게 알 수 있다. 뗀 상태에서 그 전에 건네면 '확인 필요'가 잠깐 보인다
        guard r.loaded || !s.armed else { return }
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
