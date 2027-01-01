import CoreLocation
import UIKit

/// 회사 가는 길 보기. 평소에는 아이폰에 지점만 맡겨 두고(배터리를 거의 안 씀) 앱은 꺼져 있다.
/// 지점에 들어서면 아이폰이 앱을 깨우고, 그때 새 사진을 확인해서 뗀 상태면 정밀 위치를 잠깐 켠다.
///
/// 안드로이드와 다른 점: 아이폰은 정해 둔 시각에 앱을 깨울 수 없어서 지점은 늘 맡겨 두고,
/// 깨어났을 때 요일과 시간을 보고 아니면 바로 다시 잔다 (주말에는 아무것도 하지 않는다).
final class RouteWatcher: NSObject, ObservableObject, CLLocationManagerDelegate {
    static let shared = RouteWatcher()
    private static let wakeId = "wake"
    private static let wakeM = 2500.0
    /// 아이폰은 앱 하나에 지점을 20곳까지만 맡아 준다
    private static let regionMax = 20

    @Published private(set) var watching = false
    private let lm = CLLocationManager()
    private var approach: Approach?
    private var timer: Timer?
    private var waking = false

    func begin() {
        lm.delegate = self
        lm.desiredAccuracy = kCLLocationAccuracyBest
        lm.activityType = .otherNavigation
        lm.pausesLocationUpdatesAutomatically = false
        sync()
    }

    // MARK: 지점 맡기기

    /// 켜 둔 장소에 맞게 지점을 맡기거나 뺀다. 바뀐 것만 건드린다
    func sync() {
        guard CLLocationManager.isMonitoringAvailable(for: CLCircularRegion.self), Ready.shared.always else { return }
        let s = Store.shared.snap
        // 자리가 모자라면 회사 안쪽부터 챙긴다
        let on = s.spots.filter(\.on).sorted { $0.kind > $1.kind }
        var want: [CLCircularRegion] = []
        if let a = on.first(where: { $0.kind == .gate }) ?? on.first {
            want.append(region(Self.wakeId, a, Self.wakeM))
        }
        for g in on.prefix(Self.regionMax - 1) {
            // 정확한 판단은 정밀 위치가 한다. 셔틀은 빨리 지나가니 바깥은 넓게, 건물은 서로 가까우니 좁게
            let r = Double(g.radius(s.alertM))
            want.append(region(g.id, g, g.kind.indoor ? max(r + 50, 100) : max(r + 100, 200)))
        }
        func same(_ a: CLCircularRegion, _ b: CLCircularRegion) -> Bool {
            a.identifier == b.identifier && a.radius == b.radius
                && a.center.latitude == b.center.latitude && a.center.longitude == b.center.longitude
        }
        let have = lm.monitoredRegions.compactMap { $0 as? CLCircularRegion }
        for r in have where !want.contains(where: { same($0, r) }) { lm.stopMonitoring(for: r) }
        for r in want where !have.contains(where: { same($0, r) }) { lm.startMonitoring(for: r) }
    }

    private func region(_ id: String, _ g: Spot, _ r: Double) -> CLCircularRegion {
        let c = CLCircularRegion(center: CLLocationCoordinate2D(latitude: g.lat, longitude: g.lng), radius: min(r, lm.maximumRegionMonitoringDistance), identifier: id)
        c.notifyOnEntry = true
        c.notifyOnExit = true
        return c
    }

    /// 이미 지점 안에 있을 수도 있을 때 (사진을 막 찍었거나 설정을 바꿨을 때) 한 번 물어본다
    func poke() {
        guard approach == nil, Rules.shouldWatch(Store.shared.snap, Date()) else { return }
        lm.monitoredRegions.forEach { lm.requestState(for: $0) }
    }

    // MARK: 깨어나기

    private func woke(_ id: String, _ how: String) {
        let s = Store.shared.snap, now = Date()
        guard approach == nil, !waking, Rules.inWindow(s, now), !Rules.restToday(s, now), !(s.armed && Rules.reminded(s, now)) else { return }
        waking = true
        let bg = UIApplication.shared.beginBackgroundTask(withName: "route")
        Task { @MainActor in
            if !Store.shared.snap.armed { await PhotoScanner.shared.scan() }
            if Rules.shouldWatch(Store.shared.snap, Date()) {
                let name = id == Self.wakeId ? "회사 2.5km" : s.spots.first { $0.id == id }.map { "\($0.kind.emoji) \($0.name)" } ?? "?"
                Store.shared.log("\(how): \(name)")
                start()
            }
            waking = false
            UIApplication.shared.endBackgroundTask(bg)
        }
    }

    private func start() {
        guard approach == nil else { return }
        approach = Approach(Date())
        watching = true
        lm.allowsBackgroundLocationUpdates = true
        // 보는 동안 화면 위에 파란 표시가 떠서 켜진 걸 알 수 있다
        lm.showsBackgroundLocationIndicator = true
        lm.startUpdatingLocation()
        timer = Timer.scheduledTimer(withTimeInterval: 10, repeats: true) { [weak self] _ in self?.tick() }
        Store.shared.log("회사 가는 길을 보기 시작했어요")
    }

    func stop(_ msg: String?) {
        guard approach != nil else { return }
        approach = nil
        watching = false
        timer?.invalidate()
        timer = nil
        lm.stopUpdatingLocation()
        lm.allowsBackgroundLocationUpdates = false
        if let msg, !msg.isEmpty { Store.shared.log(msg) }
    }

    private func tick() {
        let now = Date()
        guard approach != nil else { return }
        // 멈출 때를 먼저 본다 (안드로이드 ApproachService 의 watchdog 과 같은 순서). 50분이 지난 뒤에 게이트 알림이 가지 않게
        if let why = approach?.stopReason(Store.shared.snap, now) {
            stop(why)
            return
        }
        if let f = Approach.gateFallback(Store.shared.snap, now) { fire(f, now) }
    }

    private func fire(_ f: Approach.Fire, _ now: Date) {
        Store.shared.edit {
            $0.stageRound = f.round
            $0.stages = f.stages
            $0.stageSpots = f.stageSpots
            $0.stageAt = now
            if f.final { $0.remindedRound = f.round }
        }
        if !f.skipped.isEmpty {
            Store.shared.log("\(f.skipped.map { "\($0.emoji) \($0.label)" }.joined(separator: ", ")) 단계는 지나쳐서 건너뛰었어요")
        }
        Reminder.shared.stage(f)
        if f.final { stop(nil) }
    }

    // MARK: 위치 알림 받기

    func locationManager(_ m: CLLocationManager, didUpdateLocations locs: [CLLocation]) {
        let now = Date()
        // 10초 넘게 묵은 위치는 버린다 (셔틀처럼 빨리 움직일 때 엉뚱한 단계를 막는다)
        guard approach != nil, let l = locs.last, l.horizontalAccuracy >= 0, now.timeIntervalSince(l.timestamp) <= 10 else { return }
        let s = Store.shared.snap
        let hits = approach?.onFix(s, now, lat: l.coordinate.latitude, lng: l.coordinate.longitude, acc: l.horizontalAccuracy) ?? []
        if let f = Approach.choose(s, now, hits) { fire(f, now) }
    }

    func locationManager(_ m: CLLocationManager, didStartMonitoringFor r: CLRegion) {
        // 맡길 때 이미 안에 있으면 들어섰다는 소식이 안 온다
        if Rules.shouldWatch(Store.shared.snap, Date()) { m.requestState(for: r) }
    }

    func locationManager(_ m: CLLocationManager, didDetermineState state: CLRegionState, for r: CLRegion) {
        if state == .inside { woke(r.identifier, "지점 안") }
    }

    func locationManager(_ m: CLLocationManager, didEnterRegion r: CLRegion) { woke(r.identifier, "지점 들어옴") }

    /// 점심처럼 이미 회사 안에서 시간이 시작되면 들어오는 소식이 없다. 건물을 나설 때도 한 번 본다
    func locationManager(_ m: CLLocationManager, didExitRegion r: CLRegion) {
        if r.identifier != Self.wakeId { woke(r.identifier, "지점 나옴") }
    }

    func locationManager(_ m: CLLocationManager, monitoringDidFailFor r: CLRegion?, withError e: Error) {
        Store.shared.log("지점을 맡기지 못했어요 (\((e as NSError).code))")
    }

    func locationManager(_ m: CLLocationManager, didFailWithError e: Error) {
        if (e as? CLError)?.code == .denied { stop("위치 권한이 없어 위치 보기를 껐어요") }
    }

    func locationManagerDidChangeAuthorization(_ m: CLLocationManager) {
        Ready.shared.refresh()
        sync()
        poke()
    }
}

/// 화면에서 쓰는 위치: 지금 내 위치 한 번, 그 자리에서 여러 번 모아 평균 내기
final class Locator: NSObject, ObservableObject, CLLocationManagerDelegate {
    @Published private(set) var fixes: [Fix] = []
    private let lm = CLLocationManager()
    private var once: ((Fix?) -> Void)?

    override init() {
        super.init()
        lm.delegate = self
        lm.desiredAccuracy = kCLLocationAccuracyBest
    }

    func start() {
        fixes = []
        lm.startUpdatingLocation()
    }

    func stop() { lm.stopUpdatingLocation() }

    func here(_ f: @escaping (Fix?) -> Void) {
        once = f
        lm.requestLocation()
    }

    func locationManager(_ m: CLLocationManager, didUpdateLocations locs: [CLLocation]) {
        for l in locs where l.horizontalAccuracy >= 0 && Date().timeIntervalSince(l.timestamp) <= 10 {
            let f = Fix(lat: l.coordinate.latitude, lng: l.coordinate.longitude, acc: l.horizontalAccuracy)
            if let o = once {
                once = nil
                o(f)
            } else {
                fixes.append(f)
            }
        }
    }

    func locationManager(_ m: CLLocationManager, didFailWithError e: Error) {
        once?(nil)
        once = nil
    }
}
