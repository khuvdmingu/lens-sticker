import AVFoundation
import CoreLocation
import Photos
import UIKit
import UserNotifications

/// 준비 점검: 권한, 백그라운드 새로고침, 설치 기한
final class Ready: ObservableObject {
    static let shared = Ready()

    @Published private(set) var photos = PhotoScanner.Access.unknown
    @Published private(set) var when = false
    @Published private(set) var always = false
    @Published private(set) var precise = false
    @Published private(set) var notify = false
    @Published private(set) var refreshOn = true
    private(set) var locationAsked = false
    private(set) var notifyAsked = false
    private let lm = CLLocationManager()

    /// 무료 계정이면 설치하고 7일 뒤. 가상 아이폰에는 없다
    let expires: Date? = {
        guard let u = Bundle.main.url(forResource: "embedded", withExtension: "mobileprovision"), let d = try? Data(contentsOf: u),
              let a = d.range(of: Data("<?xml".utf8)), let b = d.range(of: Data("</plist>".utf8)),
              let p = try? PropertyListSerialization.propertyList(from: d[a.lowerBound..<b.upperBound], format: nil) as? [String: Any] else { return nil }
        return p["ExpirationDate"] as? Date
    }()

    private init() { refresh() }

    var all: Bool { photos == .full && always && precise && notify && refreshOn }

    /// 뗐는데 알림을 막는 것
    var problem: String? {
        if !always || !precise { return "위치 권한이 모자라요" }
        if !notify { return "알림이 꺼져 있어요" }
        return nil
    }

    func refresh() {
        photos = PhotoScanner.shared.access
        let st = lm.authorizationStatus
        when = st == .authorizedWhenInUse || st == .authorizedAlways
        always = st == .authorizedAlways
        locationAsked = st != .notDetermined
        precise = lm.accuracyAuthorization == .fullAccuracy
        refreshOn = UIApplication.shared.backgroundRefreshStatus == .available
        UNUserNotificationCenter.current().getNotificationSettings { s in
            DispatchQueue.main.async {
                let ok = s.authorizationStatus == .authorized && s.alertSetting == .enabled
                self.notifyAsked = s.authorizationStatus != .notDetermined
                if ok, !self.notify, let e = self.expires { Reminder.shared.expiry(e) }
                self.notify = ok
            }
        }
    }

    func askPhotos() {
        guard photos == .unknown else { return Self.openSettings() }
        PHPhotoLibrary.requestAuthorization(for: .readWrite) { _ in DispatchQueue.main.async { AppDelegate.refresh() } }
    }

    /// 아이폰은 '앱을 사용하는 동안'을 먼저 허용해야 '항상'을 물어볼 수 있고, 그것도 한 번뿐이다
    func askLocation() {
        if !locationAsked {
            lm.requestWhenInUseAuthorization()
        } else if when && !always && !UserDefaults.standard.bool(forKey: "alwaysAsked") {
            UserDefaults.standard.set(true, forKey: "alwaysAsked")
            lm.requestAlwaysAuthorization()
        } else {
            Self.openSettings()
        }
    }

    func askNotify() {
        guard !notifyAsked else { return Self.openSettings() }
        UNUserNotificationCenter.current().requestAuthorization(options: [.alert, .sound, .badge]) { _, _ in
            DispatchQueue.main.async {
                self.refresh()
                Reminder.shared.badge()
            }
        }
    }

    static func openSettings() {
        if let u = URL(string: UIApplication.openSettingsURLString) { UIApplication.shared.open(u) }
    }
}
