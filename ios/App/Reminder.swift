import UIKit
import UserNotifications

/// 알림과 진동. 소리는 늘 없다: 소리 없는 파일을 알림 소리로 넣어 진동만 오게 한다.
/// 아이폰은 진동 모양을 앱이 정할 수 없어서 울리는 횟수로 세기를 나눈다. 애플 워치로도 간다.
final class Reminder: NSObject, UNUserNotificationCenterDelegate {
    static let shared = Reminder()
    private static let main = "remind", again = "again", armedId = "armed"
    /// 알림 미리 보기. 진짜 단계 알림("remind")을 덮거나 그 진동을 끊지 않게 따로 둔다
    private static let previewId = "preview"
    private static let gapSec = 3.0
    private let center = UNUserNotificationCenter.current()
    private var burst: Task<Void, Never>?

    func begin() {
        center.delegate = self
        categories()
        badge()
    }

    private func categories() {
        let done = UNNotificationAction(identifier: "done", title: "✅ 붙였어요, 끄기")
        let check = UNNotificationAction(identifier: "check", title: "🔍 확인", options: .foreground)
        let still = UNNotificationAction(identifier: "still", title: "✅ 아직 붙어 있어요")
        let tower = Rules.towerName(Store.shared.snap).map { String($0.prefix(8)) }
        let hold = tower.map { UNNotificationAction(identifier: "hold", title: "⏭ \($0)에서 붙일게요") }
        center.setNotificationCategories([
            UNNotificationCategory(identifier: "before", actions: [done] + (hold.map { [$0] } ?? []) + [check], intentIdentifiers: []),
            UNNotificationCategory(identifier: "stage", actions: [done, check], intentIdentifiers: []),
            UNNotificationCategory(identifier: "armed", actions: [still], intentIdentifiers: []),
        ])
    }

    private func content(_ w: (title: String, body: String), _ category: String) -> UNMutableNotificationContent {
        let c = UNMutableNotificationContent()
        c.title = w.title
        c.body = w.body
        c.categoryIdentifier = category
        c.sound = UNNotificationSound(named: UNNotificationSoundName("silence.wav"))
        c.badge = 1
        return c
    }

    private func post(_ id: String, _ c: UNNotificationContent, after sec: Double? = nil) {
        let t = sec.map { UNTimeIntervalNotificationTrigger(timeInterval: max($0, 1), repeats: false) }
        center.add(UNNotificationRequest(identifier: id, content: c, trigger: t)) { e in
            guard let e else { return }
            DispatchQueue.main.async { Store.shared.log("알림을 못 보냈어요 (\((e as NSError).code))") }
        }
    }

    /// 같은 알림을 몇 초 간격으로 다시 보내면 알림은 한 줄인 채로 진동이 여러 번 온다
    private func buzz(_ c: UNNotificationContent, times: Int) {
        burst?.cancel()
        let bg = UIApplication.shared.beginBackgroundTask(withName: "buzz")
        burst = Task { @MainActor in
            for i in 0..<times {
                if i > 0 { try? await Task.sleep(nanoseconds: UInt64(Self.gapSec * 1e9)) }
                if Task.isCancelled { break }
                post(Self.main, c)
            }
            UIApplication.shared.endBackgroundTask(bg)
        }
    }

    /// 경로 단계 알림. 마지막 단계면 몇 분 뒤 한 번 더 울리게 아이폰에 맡겨 둔다
    func stage(_ f: Approach.Fire) {
        let s = Store.shared.snap, kind = f.spot.kind, name = f.spot.name
        if f.quiet {
            Store.shared.log("\(kind.emoji) \(name): 타워에서 붙이기로 해서 조용히 넘겼어요 (\(f.reason))")
            return
        }
        Store.shared.log("\(kind.emoji) \(name) 알림 (\(f.reason))")
        categories()
        let sides = Rules.sidesText(s.front, s.back)
        buzz(content(Words.of(kind, name, sides: sides), kind < .tower ? "before" : "stage"), times: Words.buzz(kind, strong: s.strong))
        if f.final && s.repeatMin > 0 {
            post(Self.again, content(Words.of(kind, name, sides: sides, again: true), "stage"), after: Double(s.repeatMin) * 60)
        }
    }

    /// 알림 미리 보기 (상태는 바꾸지 않는다)
    func test(_ kind: Kind, _ name: String?) {
        let s = Store.shared.snap
        let place = name ?? s.spots.first { $0.kind == kind }?.name ?? kind.label
        var w = Words.of(kind, place, sides: s.armed ? Rules.sidesText(s.front, s.back) : "앞과 뒤 카메라")
        w.body += "\n(미리 보기예요)"
        let c = content(w, "")
        c.badge = nil
        let times = Words.buzz(kind, strong: s.strong)
        Task { @MainActor in
            for i in 0..<times {
                if i > 0 { try? await Task.sleep(nanoseconds: UInt64(Self.gapSec * 1e9)) }
                post(Self.previewId, c)
            }
        }
    }

    /// 뗀 걸로 알았을 때 조용한 알림 (진동 없음)
    func armedNote(_ text: String) {
        let c = content(("📸 스티커를 뗀 걸로 알았어요", "\(text)\n정해 둔 요일과 시간에 회사 가는 길에서 진동으로 알려 드릴게요."), "armed")
        c.sound = nil
        c.interruptionLevel = .passive
        post(Self.armedId, c)
    }

    /// 무료 계정으로 설치한 앱은 7일 뒤 안 열린다. 그러면 알림도 조용히 끊기니 미리 알린다
    func expiry(_ at: Date) {
        let day = Rules.whenText(at)
        for (id, before, title) in [("expire1", 24.0, "⏳ 내일이면 렌즈 스티커가 안 열려요"), ("expire2", 3.0, "⏳ 곧 렌즈 스티커가 안 열려요")] {
            let sec = at.timeIntervalSinceNow - before * 3600
            guard sec > 0 else { continue }
            let c = content((title, "\(day)까지예요. SideStore에서 새로 고침하거나 맥북 Xcode에서 ▶를 누르면 7일 더 써요."), "")
            c.badge = nil
            post(id, c, after: sec)
        }
    }

    /// 붙음이 되면 떠 있는 알림과 한 번 더 울림을 지운다
    func cancel() {
        burst?.cancel()
        let ids = [Self.main, Self.again, Self.armedId]
        center.removePendingNotificationRequests(withIdentifiers: ids)
        center.removeDeliveredNotifications(withIdentifiers: ids)
    }

    /// 뗀 동안 앱 아이콘에 빨간 1
    func badge() { center.setBadgeCount(Store.shared.snap.armed ? 1 : 0) { _ in } }

    // MARK: 알림 단추

    func userNotificationCenter(_ c: UNUserNotificationCenter, willPresent n: UNNotification, withCompletionHandler done: @escaping (UNNotificationPresentationOptions) -> Void) {
        done([.banner, .list, .sound, .badge])
    }

    func userNotificationCenter(_ c: UNUserNotificationCenter, didReceive r: UNNotificationResponse, withCompletionHandler done: @escaping () -> Void) {
        let what = r.actionIdentifier, id = r.notification.request.identifier
        DispatchQueue.main.async {
            switch what {
            case "done": Sticker.markOn("알림에서 '붙였어요'")
            case "still": Sticker.markOn("알림에서 '아직 붙어 있어요'")
            case "hold": Sticker.hold()
            case "check": Nav.shared.open(.check)
            case UNNotificationDefaultActionIdentifier where id == Self.main || id == Self.again: Nav.shared.open(.check)
            default: break
            }
            done()
        }
    }
}
