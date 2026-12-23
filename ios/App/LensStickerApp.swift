import SwiftUI
import UserNotifications

@main
struct LensStickerApp: App {
    @UIApplicationDelegateAdaptor(AppDelegate.self) private var delegate
    @Environment(\.scenePhase) private var phase

    var body: some Scene {
        WindowGroup {
            HomeView()
                .preferredColorScheme(.dark)
                .tint(Ink.primary)
        }
        .onChange(of: phase) { p in
            if p == .active { AppDelegate.refresh() }
        }
    }
}

/// 앱이 꺼져 있을 때 지점에 들어서면 아이폰이 화면 없이 앱을 깨운다. 그때도 여기부터 시작한다
final class AppDelegate: NSObject, UIApplicationDelegate {
    func application(_ app: UIApplication, didFinishLaunchingWithOptions opts: [UIApplication.LaunchOptionsKey: Any]? = nil) -> Bool {
        Reminder.shared.begin()
        DefaultRoute.applyIfNeeded()
        WidgetSync.takeDone()
        #if DEBUG
        Demo.apply()
        #endif
        RouteWatcher.shared.begin()
        PhotoScanner.shared.begin()
        WidgetSync.soon()
        return true
    }

    /// 앱을 열 때마다: 새 사진을 보고, 지켜볼 지점과 설치 기한 알림을 맞춘다
    static func refresh() {
        WidgetSync.takeDone()
        Ready.shared.refresh()
        PhotoScanner.shared.begin()
        RouteWatcher.shared.sync()
        Task { @MainActor in
            await PhotoScanner.shared.scan()
            RouteWatcher.shared.poke()
        }
    }
}

/// 화면 이동. 알림을 누르면 확인 화면으로 바로 간다
final class Nav: ObservableObject {
    static let shared = Nav()

    enum Screen: String, Hashable { case settings, check, about }

    struct Edit: Identifiable {
        let id = UUID()
        /// 없으면 새 장소
        let spot: Spot?
    }

    @Published var path: [Screen] = []
    @Published var edit: Edit?

    func open(_ s: Screen) {
        edit = nil
        path = [s]
    }
}
