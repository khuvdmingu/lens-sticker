import XCTest
@testable import LensCore

/// 안드로이드 PlanTest 와 같은 경우에 아이폰에만 있는 판정을 더했다. 2026-12-21 은 월요일이다
final class CoreTests: XCTestCase {
    override func setUp() { Plan.cal.timeZone = TimeZone(secondsFromGMT: 9 * 3600)! }

    private func at(_ day: Int, _ h: Int, _ m: Int = 0, _ s: Int = 0) -> Date {
        Plan.cal.date(from: DateComponents(year: 2026, month: 12, day: day, hour: h, minute: m, second: s))!
    }

    private func g(_ name: String, _ k: Kind, lat: Double = 37, on: Bool = true, days: Set<Int> = [], spans: [Span] = [], r: Int = 0) -> Spot {
        Spot(name: name, lat: lat, lng: 127, kind: k, radiusM: r, on: on, days: days, spans: spans)
    }

    private var route: [Spot] { [g("역", .early), g("타워", .tower), g("게이트", .gate)] }

    private var base: Snap {
        var s = Snap()
        s.armed = true
        s.spots = route
        return s
    }

    private func with(_ s: Snap, _ f: (inout Snap) -> Void) -> Snap { var x = s; f(&x); return x }

    // MARK: 시간

    func test기본은_평일_5시에서_12시() {
        XCTAssertEqual(Plan.live(base, at(21, 4, 59)).count, 0)
        XCTAssertEqual(Plan.live(base, at(21, 5)).count, 3)
        XCTAssertEqual(Plan.live(base, at(21, 11, 59)).count, 3)
        XCTAssertEqual(Plan.live(base, at(21, 12)).count, 0)
        XCTAssertEqual(Plan.live(base, at(26, 8)).count, 0)
        XCTAssertEqual(Plan.live(base, at(27, 8)).count, 0)
        XCTAssertEqual(Plan.watch(base, at(21, 4, 44)).count, 0)
        XCTAssertEqual(Plan.watch(base, at(21, 4, 45)).count, 3)
    }

    func test장소만의_요일과_시간() {
        let s = with(base) { $0.spots.append(g("식당", .food, days: [1], spans: [Span(690, 780)])) }
        XCTAssertEqual(Plan.live(s, at(21, 12, 30)).map(\.name), ["식당"])
        XCTAssertEqual(Plan.live(s, at(22, 12, 30)).count, 0)
        XCTAssertFalse(Plan.live(s, at(21, 8)).contains { $0.name == "식당" })
        let off = with(base) { $0.spots = [g("역", .early, on: false), g("게이트", .gate)] }
        XCTAssertEqual(Plan.live(off, at(21, 8)).map(\.name), ["게이트"])
    }

    func test떨어진_시간대는_다른_차례() {
        let s = with(base) { $0.spans = [Span(300, 600), Span(720, 780)] }
        XCTAssertEqual(Plan.rounds(s, at(21, 0)).count, 2)
        XCTAssertNotEqual(Plan.roundKey(s, at(21, 8)), Plan.roundKey(s, at(21, 12, 30)))
        XCTAssertEqual(Plan.roundKey(s, at(21, 8)), Plan.roundKey(s, at(21, 11)))
        XCTAssertEqual(Plan.roundKey(s, at(21, 11, 45)), Plan.roundKey(s, at(21, 12, 30)))
        XCTAssertNotEqual(Plan.roundKey(s, at(21, 8)), Plan.roundKey(s, at(22, 8)))
        XCTAssertEqual(Plan.merge([Span(610, 780), Span(300, 600)]), [Span(300, 780)])
        XCTAssertEqual(Plan.merge([Span(300, 600), Span(616, 780)]).count, 2)
    }

    func test마지막_단계는_이번_차례에서만() {
        XCTAssertEqual(Plan.finalKind(base, at(21, 8)), .gate)
        let s = with(base) { $0.spots.append(g("식당", .food, spans: [Span(750, 810)])) }
        XCTAssertEqual(Plan.finalKind(s, at(21, 8)), .gate)
        XCTAssertEqual(Plan.finalKind(s, at(21, 12, 40)), .food)
        XCTAssertNil(Plan.finalKind(base, at(26, 8)))
    }

    func test다음_알림이_시작하는_때() {
        XCTAssertEqual(Plan.nextOpen(base, at(21, 0), skipToday: false), at(21, 5))
        XCTAssertEqual(Plan.nextOpen(base, at(21, 0), skipToday: true), at(22, 5))
        XCTAssertEqual(Plan.nextOpen(base, at(25, 13), skipToday: false), at(28, 5))
        XCTAssertNil(Plan.nextOpen(Snap(), at(21, 8), skipToday: false))
        XCTAssertEqual(Live.nextText(base, at(25, 13)), "월요일 오전 5시부터 회사 가는 길에 알려요")
        XCTAssertEqual(Live.nextText(base, at(21, 13)), "내일 오전 5시부터 회사 가는 길에 알려요")
    }

    func test알릴_장소_고르기() {
        let a = g("식당 1", .food), b = g("식당 2", .food), early = g("역", .early), gate = g("게이트", .gate)
        XCTAssertEqual(Plan.pick([a, b], doneKinds: [], doneSpots: []), a)
        XCTAssertEqual(Plan.pick([a, b], doneKinds: [.food], doneSpots: [a.id]), b)
        XCTAssertNil(Plan.pick([a], doneKinds: [.food], doneSpots: [a.id]))
        XCTAssertNil(Plan.pick([early], doneKinds: [.early, .food], doneSpots: [a.id]))
        XCTAssertEqual(Plan.pick([early, gate], doneKinds: [], doneSpots: []), gate)
    }

    func test시간대_더하기와_글() {
        XCTAssertEqual(Plan.suggest([Span(300, 720)]), Span(780, 840))
        XCTAssertNil(Plan.suggest([Span(0, 1440)]))
        XCTAssertEqual(Plan.clock(300), "오전 5시")
        XCTAssertEqual(Plan.clock(785), "오후 1시 5분")
        XCTAssertEqual(Plan.clock(1440), "밤 12시")
        XCTAssertEqual(Plan.text(base.days, base.spans), "평일 오전 5시에서 낮 12시")
        XCTAssertEqual(Plan.text([3, 1], [Span(0, 1440)]), "월, 수 하루 종일")
        XCTAssertNil(Plan.ownText(base, route[0]))
    }

    // MARK: 저장

    func test저장했다_읽어도_같다() throws {
        let s = with(base) {
            $0.spots.append(Spot(name: "식당", lat: 37.5, lng: 127.5, accM: 4, kind: .food, radiusM: 70, on: false, days: [1, 5], spans: [Span(690, 780)]))
            $0.stages = [.early]
            $0.stageAt = at(21, 8)
            $0.log = [LogLine(at: at(21, 8), text: "글")]
        }
        XCTAssertEqual(try JSONDecoder().decode(Snap.self, from: JSONEncoder().encode(s)), s)
        // 칸이 모자라거나 망가진 저장값도 기본값으로 읽는다
        let old = #"{"armed":true,"days":[6,9],"spans":[{"from":700,"to":600}],"spots":[{"name":"역","lat":37.1,"lng":127.1,"kind":"EARLY"}]}"#
        let r = try JSONDecoder().decode(Snap.self, from: Data(old.utf8))
        XCTAssertTrue(r.armed)
        XCTAssertEqual(r.days, [1, 2, 3, 4, 5])
        XCTAssertEqual(r.spans, [Span(300, 720)])
        XCTAssertEqual(r.spots.first?.on, true)
    }

    // MARK: 길에서 알리기

    /// 남쪽에서 북쪽으로 걸어 들어간다. 위도 0.001 도가 약 111m
    private var walk: Snap {
        with(base) {
            $0.spots = [
                g("역", .early, lat: 37.000, r: 150),
                g("입구", .entry, lat: 37.010, r: 200),
                g("식당", .food, lat: 37.014, r: 70),
                g("타워", .tower, lat: 37.020, r: 90),
                g("게이트", .gate, lat: 37.0206, r: 30),
            ]
        }
    }

    /// 위치를 차례로 넣고 알린 단계를 모은다
    private func run(_ s0: Snap, from: Double, to: Double, stepSec: Int = 5, step: Double = 0.0001, acc: Double = 12, hold: Bool = false) -> [Approach.Fire] {
        var s = s0, now = at(21, 8), out: [Approach.Fire] = []
        if hold { s.holdDay = Plan.dayKey(now) }
        var a = Approach(now), lat = from
        while lat <= to {
            let hits = a.onFix(s, now, lat: lat, lng: 127, acc: acc)
            if let f = Approach.choose(s, now, hits) ?? Approach.gateFallback(s, now) {
                out.append(f)
                s.stageRound = f.round
                s.stages = f.stages
                s.stageSpots = f.stageSpots
                s.stageAt = now
                if f.final { s.remindedRound = f.round; break }
            }
            now = now.addingTimeInterval(Double(stepSec))
            lat += step
        }
        return out
    }

    func test길을_걸으면_단계마다_한_번씩() {
        let f = run(walk, from: 36.996, to: 37.03)
        XCTAssertEqual(f.map(\.spot.kind), [.early, .entry, .food, .tower, .gate])
        XCTAssertEqual(f.map(\.final), [false, false, false, false, true])
        XCTAssertTrue(f.allSatisfy { !$0.quiet })
    }

    func test밥을_안_들르면_건너뛴다() {
        let s = with(walk) { $0.spots[2].lng = 127.01 }
        let f = run(s, from: 36.996, to: 37.03)
        XCTAssertEqual(f.map(\.spot.kind), [.early, .entry, .tower, .gate])
        XCTAssertEqual(f[2].skipped, [.food])
    }

    func test타워에서_붙이기로_하면_그_전까지_조용히() {
        let f = run(walk, from: 36.996, to: 37.03, hold: true)
        XCTAssertEqual(f.filter(\.quiet).map(\.spot.kind), [.early, .entry, .food])
        // 이번 차례에 타워도 게이트도 없으면 조용히 하지 않는다
        let only = with(walk) { $0.spots = [$0.spots[2]] }
        XCTAssertEqual(run(only, from: 37.01, to: 37.02, hold: true).map(\.quiet), [false])
    }

    func test게이트를_못_잡으면_타워_2분_뒤() {
        var s = walk
        let t = at(21, 8)
        s.stageRound = Plan.roundKey(s, t)
        s.stages = [.early, .tower]
        s.stageAt = t
        XCTAssertNil(Approach.gateFallback(s, t.addingTimeInterval(119)))
        XCTAssertEqual(Approach.gateFallback(s, t.addingTimeInterval(120))?.spot.kind, .gate)
    }

    func test위치_보기를_멈추는_때() {
        var a = Approach(at(21, 8))
        XCTAssertNil(a.stopReason(walk, at(21, 8, 4)))
        XCTAssertNotNil(a.stopReason(walk, at(21, 8, 6)))
        XCTAssertEqual(a.stopReason(with(walk) { $0.armed = false }, at(21, 8, 1)), "")
        // 준비 시간(시작 15분 전)은 50분에 넣지 않는다. 가까이 있으면 쉬지 않는다
        var b = Approach(at(21, 4, 45))
        XCTAssertEqual(b.onFix(walk, at(21, 4, 58), lat: 37.02, lng: 127, acc: 10), [])
        XCTAssertNil(b.stopReason(walk, at(21, 4, 59)))
        _ = b.onFix(walk, at(21, 5, 40), lat: 37.02, lng: 127, acc: 10)
        XCTAssertNil(b.stopReason(walk, at(21, 5, 40)))
        _ = b.onFix(walk, at(21, 5, 50), lat: 37.02, lng: 127, acc: 10)
        XCTAssertNotNil(b.stopReason(walk, at(21, 5, 50)))
    }

    // MARK: 배너

    func test배너() {
        func live(_ s: Snap, _ now: Date, photos: Bool = true, problem: String? = nil, watching: Bool = false) -> LiveKind {
            Live.of(s, now, photos: photos, problem: problem, watching: watching).kind
        }
        XCTAssertEqual(live(Snap(), at(21, 8)), .off)
        XCTAssertEqual(live(Snap(), at(21, 8), photos: false), .problem)
        XCTAssertEqual(live(base, at(21, 8)), .on)
        XCTAssertEqual(live(base, at(21, 8), watching: true), .watching)
        XCTAssertEqual(live(base, at(21, 8), problem: "알림이 꺼져 있어요"), .problem)
        XCTAssertEqual(live(with(base) { $0.remindedRound = Plan.roundKey($0, at(21, 8)) }, at(21, 8)), .alert)
    }

    // MARK: 사진

    func test위젯에_건네는_것() throws {
        var s = with(base) { $0.log = [LogLine(at: at(21, 7), text: "기록")]; $0.photoSince = at(21, 7) }
        let g = Glance(s, photos: true, problem: nil, watching: true, expires: nil)
        XCTAssertTrue(g.snap.log.isEmpty)
        XCTAssertTrue(g.snap.spots.allSatisfy { $0.lat == 0 && $0.lng == 0 && $0.accM == 0 })
        XCTAssertEqual(try JSONDecoder().decode(Glance.self, from: JSONEncoder().encode(g)), g)
        // '보는 중'은 시간 안에서만
        XCTAssertEqual(g.live(at(21, 8)).kind, .watching)
        XCTAssertEqual(g.live(at(21, 13)).kind, .on)
        // 막혔으면 앱을 열라고 하고, 붙어 있으면 권한 때문에 달라지지 않는다
        XCTAssertEqual(Glance(s, photos: true, problem: "알림이 꺼져 있어요", watching: false, expires: nil).live(at(21, 8)).sub, "알림이 꺼져 있어요. 앱을 열어 주세요")
        s.armed = false
        XCTAssertEqual(Glance(s, photos: true, problem: "알림이 꺼져 있어요", watching: false, expires: nil), Glance(s, photos: true, problem: nil, watching: false, expires: nil))
    }

    func test위젯이_저절로_바뀌는_때() {
        let g = Glance(base, photos: true, problem: nil, watching: false, expires: nil)
        XCTAssertEqual(Array(g.changes(after: at(21, 8)).prefix(4)), [at(21, 12), at(22, 0), at(22, 4, 45), at(22, 5)])
        XCTAssertEqual(g.live(at(21, 20)).sub, "내일 오전 5시부터 회사 가는 길에 알려요")
        XCTAssertEqual(g.live(at(22, 0)).sub, "오늘 오전 5시부터 회사 가는 길에 알려요")
        // 주말에는 자정만 남는다
        XCTAssertEqual(g.changes(after: at(26, 9)), [at(27, 0), at(28, 0), at(28, 4, 45), at(28, 5), at(28, 12)])
        // 설치 기한이 지나면 멈췄다고 알린다. 며칠 뒤여도 미리 넣어 둔다
        let short = Glance(base, photos: true, problem: nil, watching: false, expires: at(21, 10))
        XCTAssertEqual(short.changes(after: at(21, 8)), [at(21, 10)])
        XCTAssertEqual(short.live(at(21, 10)).kind, .problem)
        XCTAssertEqual(Glance(base, photos: true, problem: nil, watching: false, expires: at(31, 9)).changes(after: at(21, 8)).last, at(31, 9))
    }

    func test카메라로_찍은_것만_센다() {
        let shot = PhotoFacts(filename: "IMG_0001.HEIC", readable: true, make: "Apple", lens: "iPhone 17 back dual wide camera 5.96mm f/1.6")
        XCTAssertEqual(PhotoRules.judge(shot).side, .back)
        func change(_ f: (inout PhotoFacts) -> Void) -> PhotoVerdict { var x = shot; f(&x); return PhotoRules.judge(x) }
        XCTAssertEqual(change { $0.lens = "iPhone 17 front camera 2.69mm f/1.9" }.side, .front)
        XCTAssertEqual(change { $0.video = true; $0.lens = "" }.side, .unknown)
        XCTAssertNil(change { $0.screenshot = true }.side)
        XCTAssertNil(change { $0.filename = "RPReplay_Final1.MP4" }.side)
        XCTAssertNil(change { $0.make = "samsung" }.side)
        XCTAssertNil(change { $0.make = "" }.side)
        XCTAssertNil(change { $0.dark = true }.side)
        XCTAssertNil(change { $0.mine = false }.side)
        // iCloud 에만 있어서 못 읽어도 라이브 포토면 센다
        XCTAssertNil(change { $0.make = ""; $0.lens = ""; $0.readable = false }.side)
        XCTAssertEqual(change { $0.make = ""; $0.lens = ""; $0.readable = false; $0.cameraKind = true }.side, .unknown)
    }

    // MARK: 덮임

    func test덮임_판정() {
        let covered = CoverStats(mean: 3, edge: 0.4, motion: 0.8, rotDeg: 30, upDeg: 80, camLux: 0.1)
        XCTAssertEqual(CoverRules.decide(covered), .covered)
        func change(_ f: (inout CoverStats) -> Void) -> Cover { var x = covered; f(&x); return CoverRules.decide(x) }
        XCTAssertEqual(change { $0.edge = 9; $0.mean = 110 }, .open)
        XCTAssertEqual(change { $0.motion = 14 }, .open)
        XCTAssertEqual(change { $0.upDeg = 5 }, .unsure)
        XCTAssertEqual(change { $0.rotDeg = 3 }, .unsure)
        XCTAssertEqual(change { $0.mean = 120 }, .unsure)
        XCTAssertEqual(change { $0.camLux = 60 }, .unsure)
        XCTAssertEqual(CoverRules.camLux(iso: 100, exposure: 0.01, aperture: 1.8, mean: 118)!, 810, accuracy: 1)
    }

    func test접는_아이폰의_앞_카메라() {
        XCTAssertEqual(Pose(lensType: "AVCaptureDeviceTypeBuiltInOuterUltraWideCamera"), .closed)
        XCTAssertEqual(Pose(lensType: "AVCaptureDeviceTypeBuiltInInnerUltraWideCamera"), .open)
        // 다른 아이폰의 카메라는 접는 폰으로 보지 않는다
        for t in ["WideAngle", "UltraWide", "TrueDepth", "Telephoto"] { XCTAssertNil(Pose(lensType: "AVCaptureDeviceTypeBuiltIn\(t)Camera")) }
    }

    func test밝기_칸() {
        var px = [UInt8](repeating: 0, count: 64 * 48)
        XCTAssertTrue(LumaGrid(px, rowBytes: 64, width: 64, height: 48).black)
        for i in px.indices where (i % 64) / 8 % 2 == 0 { px[i] = 200 }
        let g = LumaGrid(px, rowBytes: 64, width: 64, height: 48)
        XCTAssertFalse(g.black)
        XCTAssertGreaterThan(g.edge, 7)
    }

    // MARK: 자리

    func test자리_평균과_좌표_읽기() {
        let a = Fix.average([Fix(lat: 37, lng: 127, acc: 5), Fix(lat: 37.0002, lng: 127, acc: 5), Fix(lat: 38, lng: 128, acc: 80)])!
        XCTAssertEqual(a.lat, 37.0001, accuracy: 1e-6)
        XCTAssertEqual(a.acc, 5)
        XCTAssertNil(Fix.average([]))
        XCTAssertEqual(Fix.parse(" 37.123456, 127.5 ")?.lng, 127.5)
        XCTAssertNil(Fix.parse("37.1"))
        XCTAssertNil(Fix.parse("127.1, 37.2"))
    }

    func test조사와_이름() {
        XCTAssertEqual(Rules.eulReul("식당"), "을")
        XCTAssertEqual(Rules.eulReul("타워"), "를")
        XCTAssertEqual(Rules.sidesText(true, false), "앞 카메라")
        XCTAssertEqual(Words.buzz(.gate, strong: false), 3)
        XCTAssertEqual(Words.buzz(.early, strong: true), 2)
    }
}
