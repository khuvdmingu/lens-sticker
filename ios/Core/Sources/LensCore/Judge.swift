import Foundation

/// 사진 한 장에서 읽은 것
struct PhotoFacts: Equatable {
    var video = false
    /// 스크린샷 표시가 있다
    var screenshot = false
    /// 내 보관함 사진 (공유 앨범이나 컴퓨터에서 넣은 것이 아님)
    var mine = true
    var filename = ""
    /// 카메라만 만드는 종류: 라이브 포토, 인물 사진, 파노라마, 슬로 모션, 타임랩스
    var cameraKind = false
    /// 파일 안의 정보(EXIF 등)를 읽었나. 사진이 iCloud 에만 있으면 못 읽는다
    var readable = false
    var make = ""
    var lens = ""
    /// 아주 어둡고 무늬가 없다 (스티커를 붙인 채 찍힘)
    var dark = false
}

enum Side { case front, back, unknown }

struct PhotoVerdict: Equatable {
    /// 뗀 걸로 보면 앞뒤 짐작, 아니면 nil
    var side: Side?
    var why: String
}

/// 아이폰 카메라로 찍은 것만 뗌으로 센다. 받은 사진, 저장한 그림, 스크린샷, 화면 녹화는 뺀다
enum PhotoRules {
    static func judge(_ f: PhotoFacts) -> PhotoVerdict {
        let name = f.filename.lowercased()
        if f.screenshot { return PhotoVerdict(side: nil, why: "스크린샷") }
        if name.hasPrefix("rpreplay") || name.hasPrefix("screenrecording") { return PhotoVerdict(side: nil, why: "화면 녹화") }
        if !f.mine { return PhotoVerdict(side: nil, why: "내 보관함 사진이 아님") }
        let make = f.make.lowercased()
        if !make.isEmpty, !make.contains("apple") { return PhotoVerdict(side: nil, why: "다른 기기로 찍은 것 (\(f.make))") }
        // 정보를 읽었는데 카메라 이름이 없으면 저장했거나 받은 것이다. 못 읽었으면 카메라만 만드는 종류일 때만 센다
        if make.isEmpty, f.readable || !f.cameraKind {
            return PhotoVerdict(side: nil, why: f.readable ? "카메라로 찍은 정보가 없음 (저장했거나 받은 것)" : "사진 정보를 읽지 못함 (iCloud에만 있음)")
        }
        let what = f.video ? "영상" : "사진"
        if f.dark { return PhotoVerdict(side: nil, why: "까만 \(what) (스티커를 붙인 채 찍힌 것 같아요)") }
        return PhotoVerdict(side: side(f), why: "카메라 \(what)이라 뗌으로 봐요")
    }

    /// 아이폰은 렌즈 이름에 'front camera', 'back camera' 를 적는다. 영상은 없어서 둘 다로 본다
    static func side(_ f: PhotoFacts) -> Side {
        let l = f.lens.lowercased()
        if l.contains("front") { return .front }
        return l.contains("back") ? .back : .unknown
    }
}

/// 밝기를 작은 칸으로 줄인 것. `edge` 는 이웃 칸끼리 밝기 차이의 평균 (장면이 보이면 크고 덮이면 거의 0)
struct LumaGrid {
    static let gw = 32, gh = 24
    let cells: [Float]
    let mean: Float
    let edge: Float
    /// 평균을 뺀 모양. 노출이 바뀌어도 모양 변화만 비교하려고
    let norm: [Float]

    init(cells: [Float], w: Int, h: Int) {
        self.cells = cells
        let m = cells.isEmpty ? 0 : cells.reduce(0, +) / Float(cells.count)
        mean = m
        norm = cells.map { $0 - m }
        var sum: Float = 0, n = 0
        for y in 0..<h {
            for x in 0..<w {
                let c = cells[y * w + x]
                if x + 1 < w { sum += abs(cells[y * w + x + 1] - c); n += 1 }
                if y + 1 < h { sum += abs(cells[(y + 1) * w + x] - c); n += 1 }
            }
        }
        edge = n == 0 ? 0 : sum / Float(n)
    }

    /// 밝기만 담긴 바이트에서. 칸마다 몇 점만 골라 읽어 가볍게
    init(_ p: UnsafePointer<UInt8>, rowBytes: Int, width: Int, height: Int, gw: Int = LumaGrid.gw, gh: Int = LumaGrid.gh) {
        var sums = [Float](repeating: 0, count: gw * gh)
        var counts = [Float](repeating: 0, count: gw * gh)
        let step = max(1, min(width / (gw * 4), height / (gh * 4)))
        for y in stride(from: 0, to: height, by: step) {
            let cy = min(y * gh / height, gh - 1)
            for x in stride(from: 0, to: width, by: step) {
                let k = cy * gw + min(x * gw / width, gw - 1)
                sums[k] += Float(p[y * rowBytes + x])
                counts[k] += 1
            }
        }
        self.init(cells: zip(sums, counts).map { $1 > 0 ? $0 / $1 : 0 }, w: gw, h: gh)
    }

    /// 두 모양의 평균 차이
    static func diff(_ a: [Float], _ b: [Float]) -> Float {
        guard a.count == b.count, !a.isEmpty else { return 0 }
        return zip(a, b).reduce(0) { $0 + abs($1.0 - $1.1) } / Float(a.count)
    }

    /// 까만 사진인가
    var black: Bool { mean < 16 && edge < 3 }
}

enum Cover { case wait, looking, covered, open, unsure

    var word: String {
        switch self {
        case .wait: return "기다림"
        case .looking: return "보는 중"
        case .covered: return "덮였어요"
        case .open: return "보여요"
        case .unsure: return "모르겠어요"
        }
    }
}

/// 접는 아이폰의 앞 카메라 자리. 접으면 바깥 것, 펼치면 안쪽 것만 켜진다 (안드로이드 check/Folds.kt 의 Pose)
enum Pose { case closed, open

    /// 시스템이 준 카메라 종류 이름으로 가린다. 새 이름이라 옛 Xcode 에서도 컴파일되게 글자로 본다
    init?(lensType: String) {
        if lensType.contains("Outer") { self = .closed } else if lensType.contains("Inner") { self = .open } else { return nil }
    }

    var camera: String { self == .closed ? "바깥 앞 카메라" : "안쪽 앞 카메라" }
}

/// 카메라 하나를 본 숫자
struct CoverStats: Equatable {
    var mean: Float
    var edge: Float
    /// 폰을 돌리는 동안 모양이 가장 많이 바뀐 정도
    var motion: Float
    var rotDeg: Double
    /// 바닥에서 들린 각도. 90 이면 똑바로 세움
    var upDeg: Double
    /// 노출값(ISO, 셔터, 조리개)과 화면 밝기로 거꾸로 잰 밝기(lux). 모르면 nil
    var camLux: Double?

    var line: String {
        String(format: "밝기 %.0f, 결 %.1f, 움직임 %.1f, 돌림 %.0f도, 세움 %.0f도, 카메라 ", Double(mean), Double(edge), Double(motion), rotDeg, upDeg)
            + (camLux.map { String(format: "%.1f lux", $0) } ?? "모름")
    }
}

/// 덮임 판정 기준 (안드로이드 CoverRules 와 같은 숫자). 폰에서 숫자를 보고 여기만 고친다.
/// 아이폰은 조도 센서 값을 앱에 주지 않는다. 대신 카메라가 스스로 잰 밝기가 아주 깜깜할 때만 덮였다고 본다.
enum CoverRules {
    static let warmSec = 1.0
    static let minSec = 1.5
    static let maxSec = 6.0
    static let rotGoal = 20.0
    static let upMin = 35.0
    static let edgeOpen: Float = 7
    static let edgeFlat: Float = 3.5
    static let motionOpen: Float = 10
    static let motionStill: Float = 5
    static let dark: Float = 40
    /// 불 켜진 실내는 어두워도 수십 lux 다. 이보다 어두우면 덮였거나 불 꺼진 방
    static let camDark = 8.0

    static func decide(_ s: CoverStats) -> Cover {
        // 탁자에 눕혀 두면 뒤 카메라는 원래 까맣다
        if s.upDeg < upMin { return .unsure }
        let moved = s.rotDeg >= rotGoal
        if s.edge > edgeOpen { return .open }
        if moved && s.motion >= motionOpen { return .open }
        if s.edge >= edgeFlat || s.mean >= dark { return .unsure }
        if let lux = s.camLux, lux >= camDark { return .unsure }
        return moved && s.motion < motionStill ? .covered : .unsure
    }

    /// 빛 재기 공식 E = 2.5 x 2^EV100. 자동 노출이 중간 회색(118)을 못 맞췄으면 그 비율만큼 더 어둡게 본다
    static func camLux(iso: Double, exposure: Double, aperture: Double, mean: Float) -> Double? {
        guard iso > 0, exposure > 0 else { return nil }
        return 2.5 * (aperture * aperture / exposure) * (100 / iso) * Double(max(mean, 1)) / 118
    }
}

/// 한 자리에서 모은 위치들을 평균 낸다 (안드로이드 Recorder.average)
struct Fix: Equatable {
    var lat: Double
    var lng: Double
    var acc: Double

    /// 정확한 것만 골라 정확도 제곱의 역수로 가중 평균. 정확도는 고른 것의 가운데 값
    static func average(_ fixes: [Fix]) -> Fix? {
        guard let best = fixes.map(\.acc).min() else { return nil }
        let keep = fixes.filter { $0.acc <= max(best * 2, best + 3) }
        var w = 0.0, la = 0.0, ln = 0.0
        for f in keep {
            let k = 1 / max(f.acc * f.acc, 0.25)
            w += k
            la += f.lat * k
            ln += f.lng * k
        }
        return Fix(lat: la / w, lng: ln / w, acc: keep.map(\.acc).sorted()[keep.count / 2])
    }

    /// '37.123456, 127.123456' 같은 글에서 위도와 경도를 읽는다
    static func parse(_ text: String) -> (lat: Double, lng: Double)? {
        let n = text.split(whereSeparator: { !"-.0123456789".contains($0) }).compactMap { Double($0) }
        guard n.count == 2, abs(n[0]) <= 90, abs(n[1]) <= 180 else { return nil }
        return (n[0], n[1])
    }
}
