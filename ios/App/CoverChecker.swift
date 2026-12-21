@preconcurrency import AVFoundation
import CoreMotion
import Foundation

/// 덮임 확인. 카메라를 하나씩 열어 밝기 숫자만 재고(미리보기 없음, 저장 없음), 그동안 돌린 각도와 세운 각도를 같이 본다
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
    }

    func start() {
        cancel()
        task = Task { @MainActor in await run() }
    }

    /// 뒤 카메라 전부와 앞 카메라 하나
    private func cameras() -> [(AVCaptureDevice, String)] {
        func find(_ types: [AVCaptureDevice.DeviceType], _ p: AVCaptureDevice.Position) -> [AVCaptureDevice] {
            AVCaptureDevice.DiscoverySession(deviceTypes: types, mediaType: .video, position: p).devices
        }
        let names: [AVCaptureDevice.DeviceType: String] = [.builtInWideAngleCamera: "뒤 기본 카메라", .builtInUltraWideCamera: "뒤 초광각 카메라", .builtInTelephotoCamera: "뒤 망원 카메라"]
        let back = find([.builtInWideAngleCamera, .builtInUltraWideCamera, .builtInTelephotoCamera], .back)
        let front = find([.builtInWideAngleCamera, .builtInUltraWideCamera, .builtInTrueDepthCamera], .front).prefix(1)
        return back.map { ($0, back.count == 1 ? "뒤 카메라" : names[$0.deviceType] ?? "뒤 카메라") } + front.map { ($0, "앞 카메라") }
    }

    @MainActor
    private func run() async {
        let cams = cameras()
        rows = cams.map { Row(id: $0.0.uniqueID, label: $0.1) }
        phase = .running
        for (i, c) in cams.enumerated() {
            current = i
            rows[i].verdict = .looking
            let st = await look(c.0)
            if Task.isCancelled { return }
            rows[i].stats = st
            rows[i].verdict = st.map(CoverRules.decide) ?? .unsure
        }
        current = -1
        phase = .done
        if rows.isEmpty || rows.allSatisfy({ $0.stats == nil }) {
            outcome = .noCamera
            return
        }
        outcome = rows.allSatisfy { $0.verdict == .covered } ? .covered : rows.contains { $0.verdict == .open } ? .open : .unsure
        Store.shared.log("덮임 확인: " + rows.map { "\($0.label) \($0.verdict.word)" + ($0.stats.map { " (\($0.line))" } ?? "") }.joined(separator: " / "))
        if outcome == .covered { Sticker.markOn("덮임 확인") }
    }

    @MainActor
    private func look(_ dev: AVCaptureDevice) async -> CoverStats? {
        let session = AVCaptureSession()
        guard let input = try? AVCaptureDeviceInput(device: dev), session.canAddInput(input) else { return nil }
        let out = AVCaptureVideoDataOutput()
        out.videoSettings = [kCVPixelBufferPixelFormatTypeKey as String: kCVPixelFormatType_420YpCbCr8BiPlanarFullRange]
        out.alwaysDiscardsLateVideoFrames = true
        out.setSampleBufferDelegate(self, queue: queue)
        session.beginConfiguration()
        session.addInput(input)
        guard session.canAddOutput(out) else { return nil }
        session.addOutput(out)
        if session.canSetSessionPreset(.vga640x480) { session.sessionPreset = .vga640x480 }
        session.commitConfiguration()
        queue.async {
            self.frames = Frames()
            session.startRunning()
        }
        defer {
            windowOn = false
            queue.async { session.stopRunning() }
        }
        await nap(CoverRules.warmSec)
        rot = 0
        upSum = 0
        upN = 0
        rotDeg = 0
        lastAt = nil
        windowOn = true
        queue.async { self.frames.on = true }
        let t0 = Date()
        var iso = 0.0, exp = 0.0, n = 0.0
        while !Task.isCancelled {
            await nap(0.1)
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
