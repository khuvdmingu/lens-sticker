@preconcurrency import AVFoundation
import CoreMotion
import UIKit

/// 덮임 확인. 카메라를 하나씩 열어 밝기 숫자만 재고(미리보기 없음, 저장 없음), 그동안 돌린 각도와 세운 각도를 같이 본다.
/// 아이폰 듀오는 앞 카메라가 화면마다 하나씩 있다. 시스템은 둘을 하나로 묶어 보여 주고 앱이 떠 있는 화면 쪽만 켠다.
/// 그래서 접은 채로 한 번, 펼친 채로 한 번 보고, 둘 다 덮였을 때만 붙음으로 바꾼다.
final class CoverChecker: NSObject, ObservableObject, AVCaptureVideoDataOutputSampleBufferDelegate, @unchecked Sendable {
    enum Phase { case ready, running, done }

    enum Outcome { case covered, open, unsure, noCamera }

    struct Row: Identifiable {
        let id: String
        let label: String
        var verdict = Cover.wait
        var stats: CoverStats?
    }

    @Published private(set) var phase = Phase.ready
    @Published private(set) var rows: [Row] = []
    @Published private(set) var current = -1
    @Published private(set) var outcome: Outcome?
    @Published private(set) var rotDeg = 0.0
    @Published private(set) var upDeg = 90.0
    @Published private(set) var light: Float = 0
    /// 앞 카메라가 둘이라 접은 채로 한 번, 펼친 채로 한 번 봐야 한다
    @Published private(set) var twice = false
    /// 이 상태로 접거나 펼쳐 주기를 기다리는 중
    @Published private(set) var ask: Pose?

    private let motion = CMMotionManager()
    private let queue = DispatchQueue(label: "cover")
    private var task: Task<Void, Never>?

    // 돌린 각도 (메인)
    private var windowOn = false
    private var rot = 0.0
    private var upSum = 0.0
    private var upN = 0.0
    private var lastAt: TimeInterval?

    // 프레임 숫자 (queue)
    private var frames = Frames()

    private struct Frames {
        var on = false
        var ref: [Float]?
        var n: Float = 0
        var mean: Float = 0
        var edge: Float = 0
        var motion: Float = 0
        var live: Float = 0
    }

    func startSensors() {
        twice = front().map { $0.parts.count > 1 } ?? false
        guard motion.isDeviceMotionAvailable, !motion.isDeviceMotionActive else { return }
        motion.deviceMotionUpdateInterval = 1.0 / 50
        motion.startDeviceMotionUpdates(to: .main) { [weak self] m, _ in
            guard let self, let m else { return }
            // 화면이 하늘(또는 바닥)을 보면 0, 똑바로 세우면 90
            let up = acos(min(abs(m.gravity.z), 1)) * 180 / .pi
            if abs(up - self.upDeg) > 1 { self.upDeg = up }
            if self.windowOn {
                self.upSum += up
                self.upN += 1
                if let last = self.lastAt, m.timestamp - last < 0.2 {
                    let r = m.rotationRate
                    self.rot += sqrt(r.x * r.x + r.y * r.y + r.z * r.z) * (m.timestamp - last) * 180 / .pi
                }
            }
            self.lastAt = m.timestamp
        }
    }

    func stopSensors() {
        cancel()
        motion.stopDeviceMotionUpdates()
    }

    func cancel() {
        task?.cancel()
        task = nil
        windowOn = false
        phase = .ready
        rows = []
        outcome = nil
        ask = nil
    }

    func start() {
        cancel()
        task = Task { @MainActor in await run() }
    }

    private func find(_ types: [AVCaptureDevice.DeviceType], _ p: AVCaptureDevice.Position) -> [AVCaptureDevice] {
        AVCaptureDevice.DiscoverySession(deviceTypes: types, mediaType: .video, position: p).devices
    }

    /// 앞 카메라 자리. 보통은 진짜 카메라가 하나, 아이폰 듀오는 둘이다
    private struct Front {
        let dev: AVCaptureDevice
        let parts: [(id: String, label: String, pose: Pose?)]
    }

    private func front() -> Front? {
        guard let dev = find([.builtInWideAngleCamera, .builtInUltraWideCamera, .builtInTrueDepthCamera], .front).first else { return nil }
        func pair(_ all: [AVCaptureDevice]) -> [(id: String, label: String, pose: Pose?)] {
            all.compactMap { d in Pose(lensType: d.deviceType.rawValue).map { (d.uniqueID, $0.camera, $0) } }
        }
        // 묶음 안에서 바깥과 안쪽을 찾고, 안 보이면 이름으로 직접 찾는다. 접지 않는 아이폰은 둘 다 없다
        var parts = pair(dev.constituentDevices)
        if parts.count < 2, #available(iOS 27.1, *) {
            parts = pair(find(["Outer", "Inner"].map { .init(rawValue: "AVCaptureDeviceTypeBuiltIn\($0)UltraWideCamera") }, .front))
        }
        return Front(dev: dev, parts: parts.count < 2 ? [(dev.uniqueID, "앞 카메라", nil)] : parts)
    }

    @MainActor
    private func run() async {
        let names: [AVCaptureDevice.DeviceType: String] = [.builtInWideAngleCamera: "뒤 기본 카메라", .builtInUltraWideCamera: "뒤 초광각 카메라", .builtInTelephotoCamera: "뒤 망원 카메라"]
        let backs = find([.builtInWideAngleCamera, .builtInUltraWideCamera, .builtInTelephotoCamera], .back)
        let f = front()
        rows = backs.map { Row(id: $0.uniqueID, label: backs.count == 1 ? "뒤 카메라" : names[$0.deviceType] ?? "뒤 카메라") }
            + (f?.parts ?? []).map { Row(id: $0.id, label: $0.label) }
        phase = .running
        for dev in backs {
            await look(dev, [dev.uniqueID], nil)
            if Task.isCancelled { return }
        }
        if let f {
            await look(f.dev, f.parts.map(\.id), f.parts.count > 1 ? f : nil)
            if Task.isCancelled { return }
        }
        current = -1
        ask = nil
        phase = .done
        if rows.isEmpty || rows.allSatisfy({ $0.stats == nil }) {
            outcome = .noCamera
            return
        }
        outcome = rows.allSatisfy { $0.verdict == .covered } ? .covered : rows.contains { $0.verdict == .open } ? .open : .unsure
        Store.shared.log("덮임 확인: " + rows.map { "\($0.label) \($0.verdict.word)" + ($0.stats.map { " (\($0.line))" } ?? "") }.joined(separator: " / "))
        if outcome == .covered { Sticker.markOn("덮임 확인") }
    }

    /// 카메라를 열어 `ids` 를 모두 본다. 접는 아이폰의 앞 카메라(`pair`)면 켜진 쪽이 바뀌기를 기다려 가며 둘 다 본다.
    /// 끝내 못 본 것은 '모르겠어요'로 남긴다
    @MainActor
    private func look(_ dev: AVCaptureDevice, _ ids: [String], _ pair: Front?) async {
        var left = ids
        func done(_ id: String, _ st: CoverStats?) {
            left.removeAll { $0 == id }
            guard let i = rows.firstIndex(where: { $0.id == id }) else { return }
            rows[i].stats = st
            rows[i].verdict = st.map(CoverRules.decide) ?? .unsure
        }
        defer {
            let rest = Task.isCancelled ? [] : left
            rest.forEach { done($0, nil) }
        }

        let session = AVCaptureSession()
        guard let input = try? AVCaptureDeviceInput(device: dev), session.canAddInput(input) else { return }
        let out = AVCaptureVideoDataOutput()
        out.videoSettings = [kCVPixelBufferPixelFormatTypeKey as String: kCVPixelFormatType_420YpCbCr8BiPlanarFullRange]
        out.alwaysDiscardsLateVideoFrames = true
        out.setSampleBufferDelegate(self, queue: queue)
        session.beginConfiguration()
        session.addInput(input)
        guard session.canAddOutput(out) else { return }
        session.addOutput(out)
        if session.canSetSessionPreset(.vga640x480) { session.sessionPreset = .vga640x480 }
        session.commitConfiguration()
        queue.async { session.startRunning() }
        defer {
            windowOn = false
            queue.async { session.stopRunning() }
        }
        while !left.isEmpty && !Task.isCancelled {
            guard let pair else {
                let id = left[0]
                begin(id)
                done(id, await measure(dev) { true })
                continue
            }
            guard let id = await settle(pair, left) else { return }
            begin(id)
            // 보는 사이에 접거나 펼치거나 앱이 뒤로 가면 같은 카메라를 다시 본다
            let steady = { UIApplication.shared.applicationState == .active && pair.dev.activePrimaryConstituent?.uniqueID == id }
            let st = await measure(dev, steady)
            if steady() { done(id, st) } else if let i = rows.firstIndex(where: { $0.id == id }) { rows[i].verdict = .wait }
        }
    }

    @MainActor
    private func begin(_ id: String) {
        guard let i = rows.firstIndex(where: { $0.id == id }) else { return }
        current = i
        rows[i].verdict = .looking
    }

    /// 아직 안 본 앞 카메라가 켜져서 잠깐 그대로 있을 때까지 기다린다. 어느 쪽이 켜졌는지 시스템이 안 알려 주면 nil
    @MainActor
    private func settle(_ f: Front, _ left: [String]) async -> String? {
        var last: String?, since = Date(), unknown = Date()
        while !Task.isCancelled {
            let id = f.dev.activePrimaryConstituent?.uniqueID, now = Date()
            let shown = UIApplication.shared.applicationState == .active
            if id != nil || !shown { unknown = now }
            if now.timeIntervalSince(unknown) > 6 { return nil }
            if id != last || !shown {
                last = id
                since = now
            } else if let id, left.contains(id), now.timeIntervalSince(since) >= 0.8 {
                ask = nil
                return id
            }
            let wait = id.map { !left.contains($0) } ?? false
            ask = wait ? f.parts.first { left.contains($0.id) }?.pose : nil
            await nap(0.1)
        }
        return nil
    }

    /// 지금 켜진 카메라의 밝기 숫자를 잰다. `steady` 가 깨지면 그만둔다
    @MainActor
    private func measure(_ dev: AVCaptureDevice, _ steady: () -> Bool) async -> CoverStats? {
        queue.async { self.frames = Frames() }
        defer { windowOn = false }
        rotDeg = 0
        await nap(CoverRules.warmSec)
        rot = 0
        upSum = 0
        upN = 0
        lastAt = nil
        windowOn = true
        queue.async { self.frames.on = true }
        let t0 = Date()
        var iso = 0.0, exp = 0.0, n = 0.0
        while !Task.isCancelled {
            await nap(0.1)
            if !steady() { return nil }
            rotDeg = rot
            light = queue.sync { frames.live }
            iso += Double(dev.iso)
            exp += dev.exposureDuration.seconds
            n += 1
            let el = Date().timeIntervalSince(t0)
            if el >= CoverRules.maxSec || (el >= CoverRules.minSec && rot >= CoverRules.rotGoal) { break }
        }
        let f = queue.sync { () -> Frames in
            frames.on = false
            return frames
        }
        guard f.n > 0, n > 0 else { return nil }
        let mean = f.mean / f.n
        return CoverStats(
            mean: mean, edge: f.edge / f.n, motion: f.motion, rotDeg: rot, upDeg: upN > 0 ? upSum / upN : upDeg,
            camLux: CoverRules.camLux(iso: iso / n, exposure: exp / n, aperture: Double(dev.lensAperture), mean: mean)
        )
    }

    private func nap(_ sec: Double) async { try? await Task.sleep(nanoseconds: UInt64(sec * 1e9)) }

    func captureOutput(_ output: AVCaptureOutput, didOutput sample: CMSampleBuffer, from connection: AVCaptureConnection) {
        guard let buf = CMSampleBufferGetImageBuffer(sample) else { return }
        CVPixelBufferLockBaseAddress(buf, .readOnly)
        defer { CVPixelBufferUnlockBaseAddress(buf, .readOnly) }
        guard let p = CVPixelBufferGetBaseAddressOfPlane(buf, 0) else { return }
        let g = LumaGrid(p.assumingMemoryBound(to: UInt8.self), rowBytes: CVPixelBufferGetBytesPerRowOfPlane(buf, 0),
                         width: CVPixelBufferGetWidthOfPlane(buf, 0), height: CVPixelBufferGetHeightOfPlane(buf, 0))
        frames.live = g.mean
        guard frames.on else { return }
        frames.n += 1
        frames.mean += g.mean
        frames.edge += g.edge
        if let r = frames.ref { frames.motion = max(frames.motion, LumaGrid.diff(r, g.norm)) } else { frames.ref = g.norm }
    }
}
