import AppIntents
import Foundation

/// 앱과 위젯이 함께 쓰는 칸. 앱이 상태를 적으면 위젯이 읽는다
enum WidgetLink {
    static let kind = "state"

    /// 없으면 위젯과 앱이 이어지지 않게 설치된 것이다
    static let dir = FileManager.default.containerURL(forSecurityApplicationGroupIdentifier: Profile.group)
    private static var state: URL? { dir?.appendingPathComponent("glance.json") }
    private static var done: URL? { dir?.appendingPathComponent("done.json") }

    static func read() -> Glance? { load(state) }

    @discardableResult
    static func write(_ g: Glance) -> Bool { save(g, state) }

    /// 위젯 쪽에서 '붙였어요'가 돌았을 때: 위젯부터 꺼짐으로 바꾸고, 앱이 다음에 깨어나면 마저 끄게 적어 둔다
    static func requestDone() {
        guard var g = read() else { return }
        g.snap.armed = false
        g.problem = nil
        g.watching = false
        write(g)
        save(Date(), done)
    }

    /// 위젯이 적어 둔 '붙였어요'를 꺼내고 지운다
    static func takeDone() -> Date? {
        guard let done, let at: Date = load(done) else { return nil }
        try? FileManager.default.removeItem(at: done)
        return at
    }

    private static func load<T: Decodable>(_ u: URL?) -> T? {
        guard let u, let d = try? Data(contentsOf: u) else { return nil }
        return try? JSONDecoder().decode(T.self, from: d)
    }

    @discardableResult
    private static func save<T: Encodable>(_ v: T, _ u: URL?) -> Bool {
        guard let u, let d = try? JSONEncoder().encode(v) else { return false }
        return (try? d.write(to: u, options: [.atomic, .completeFileProtectionUntilFirstUserAuthentication])) != nil
    }
}

/// 위젯의 '붙였어요'. 위치 보기와 알림까지 꺼야 해서 앱 쪽에서 돌아야 한다.
/// LiveActivityIntent 는 위젯에서 눌러도 아이폰이 앱을 화면 없이 깨워 거기서 돌린다
@available(iOS 17.0, *)
struct WidgetDoneIntent: LiveActivityIntent {
    static var title: LocalizedStringResource = "위젯에서 붙였어요"
    static var isDiscoverable = false

    @MainActor
    func perform() async throws -> some IntentResult {
        #if WIDGET
        WidgetLink.requestDone()
        #else
        Sticker.markOn("위젯에서 '붙였어요'")
        WidgetSync.now()
        #endif
        return .result()
    }
}
