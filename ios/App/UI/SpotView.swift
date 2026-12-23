import SwiftUI

/// 장소 한 곳: 종류, 이름, 위치, 반경, 요일과 시간, 켜고 끄기. `orig` 가 없으면 새로 더한다
struct SpotView: View {
    let orig: Spot?
    @Environment(\.dismiss) private var dismiss
    @StateObject private var rec = Locator()

    @State private var kind: Kind
    @State private var name: String
    @State private var pos: Fix?
    @State private var radiusM: Int
    @State private var on: Bool
    @State private var own: Bool
    @State private var days: Set<Int>
    @State private var spans: [Span]

    @State private var coord = ""
    @State private var msg = ""
    @State private var progress: Double?
    @State private var recTask: Task<Void, Never>?
    @State private var askLeave = false
    @State private var askDelete = false
    @State private var full = false

    private let s = Store.shared.snap

    init(orig: Spot?) {
        self.orig = orig
        let s = Store.shared.snap
        let ownDays = orig?.days ?? [], ownSpans = orig?.spans ?? []
        _kind = State(initialValue: orig?.kind ?? (s.spots.contains { $0.kind == .gate } ? .food : .gate))
        _name = State(initialValue: orig?.name ?? "")
        _pos = State(initialValue: orig.map { Fix(lat: $0.lat, lng: $0.lng, acc: $0.accM) })
        _radiusM = State(initialValue: orig?.radiusM ?? 0)
        _on = State(initialValue: orig?.on ?? true)
        _own = State(initialValue: !ownDays.isEmpty || !ownSpans.isEmpty)
        _days = State(initialValue: ownDays.isEmpty ? s.days : ownDays)
        _spans = State(initialValue: ownSpans.isEmpty ? s.spans : ownSpans)
    }

    // MARK: 지금 값

    private var others: [Spot] { s.spots.filter { $0.id != orig?.id } }

    private static func base(_ k: Kind) -> String {
        switch k {
        case .early: return "공원"
        case .entry: return "입구"
        case .food: return "식당"
        case .tower: return "타워"
        case .gate: return "게이트"
        }
    }

    private static func hint(_ k: Kind) -> String {
        switch k {
        case .early: return "바깥. 셔틀이나 역처럼 미리 챙길 곳이에요."
        case .entry: return "바깥. 회사 입구 쪽이에요."
        case .food: return "건물 안. 밥이나 커피처럼 들른 날만 알릴 곳이에요."
        case .tower: return "건물 안. 게이트가 있는 건물이에요."
        case .gate: return "건물 안. 붙여야 하는 마지막 자리예요. 가장 여러 번 울려요."
        }
    }

    /// 이름을 비워 두면 '식당', 이미 있으면 '식당 2'
    private var cleanName: String {
        let n = name.trimmingCharacters(in: .whitespacesAndNewlines)
        if !n.isEmpty { return n }
        let used = Set(others.filter { $0.kind == kind }.map(\.name))
        let b = Self.base(kind)
        for i in 1...99 {
            let x = i == 1 ? b : "\(b) \(i)"
            if !used.contains(x) { return x }
        }
        return b
    }

    private var dup: Bool { others.contains { $0.kind == kind && $0.name == cleanName } }

    private var draft: Spot? {
        guard let pos else { return nil }
        return Spot(name: cleanName, lat: pos.lat, lng: pos.lng, accM: pos.acc, kind: kind, radiusM: radiusM, on: on,
                    days: own ? days : [], spans: own ? spans : [])
    }

    private var changed: Bool { orig == nil ? pos != nil || !name.isEmpty : draft != orig }

    /// 마지막 게이트까지 끄면 붙이라는 알림이 안 오니 하나는 남긴다
    private var lastGate: Bool {
        guard let orig, orig.on, orig.kind == .gate else { return false }
        return !others.contains { $0.kind == .gate && $0.on }
    }

    private var block: String? {
        if progress != nil { return "기록이 끝나면 저장할 수 있어요." }
        if pos == nil { return "위치를 정하면 저장할 수 있어요." }
        return dup ? "같은 이름의 \(kind.label) 장소가 이미 있어요. 이름을 바꿔 주세요." : nil
    }

    // MARK: 화면

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(spacing: 12) {
                    kindCard
                    placeCard
                    radiusCard
                    timeCard
                    alertCard
                    if let block { Text(block).meta(Ink.warn).wide().padding(.horizontal, 4) }
                    if orig != nil && !lastGate {
                        Button("이 장소 지우기") { askDelete = true }.buttonStyle(Pill(tone: .ghost))
                    }
                }
                .padding(16)
                .page()
            }
            .scrollDismissesKeyboard(.interactively)
            .background(Ink.bg)
            .navigationTitle(orig == nil ? "장소 더하기" : "장소 고치기")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("닫기") { if changed { askLeave = true } else { dismiss() } }
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button("저장", action: save).disabled(block != nil)
                }
            }
            .confirmationDialog("저장하지 않고 나갈까요?", isPresented: $askLeave, titleVisibility: .visible) {
                Button("버리고 나가기", role: .destructive) { dismiss() }
                Button("계속 고치기", role: .cancel) {}
            }
            .alert("이 장소를 지울까요?", isPresented: $askDelete) {
                Button("지우기", role: .destructive, action: remove)
                Button("취소", role: .cancel) {}
            }
            .alert("장소는 \(Store.spotMax)곳까지예요", isPresented: $full) {
                Button("확인", role: .cancel) {}
            } message: {
                Text("안 쓰는 곳을 먼저 지워 주세요.")
            }
        }
        .interactiveDismissDisabled(changed)
        .onDisappear {
            recTask?.cancel()
            rec.stop()
        }
    }

    private var kindCard: some View {
        Card {
            Text("어떤 곳인가요").title()
            gap(12)
            Flow {
                ForEach(Kind.allCases, id: \.self) { k in
                    Chip("\(k.emoji) \(k.label)", kind == k) { if progress == nil { kind = k } }
                }
            }
            gap(8)
            Text(Self.hint(kind)).meta().wide()
            gap(12)
            Text("이름").label()
            gap(8)
            field(cleanName, $name)
        }
    }

    private var placeCard: some View {
        Card {
            Text("위치").title()
            gap(8)
            HStack(spacing: 8) {
                Dot(color: pos != nil ? Ink.good : Ink.warn)
                Text(posText).label().wide()
                if let d = draft, let u = mapURL(d) {
                    Link(destination: u) { Text("지도").label(Ink.onSecondary).frame(minHeight: 44) }
                }
            }
            gap(8)
            if let progress { recordingView(progress) } else { recordView }
            if !msg.isEmpty { Text(msg).meta(Ink.text).wide().padding(.top, 8) }
        }
    }

    private var posText: String {
        guard let pos else { return "아직 정하지 않았어요" }
        return pos.acc > 0 ? "그 자리에서 기록함, 정확도 약 \(Int(pos.acc))m" : "좌표로 넣음"
    }

    @ViewBuilder
    private func recordingView(_ p: Double) -> some View {
        let now = rec.fixes.last.map { "지금 정확도 \(Int($0.acc))m" } ?? "위치를 기다리는 중"
        Text("\(rec.fixes.count)개 모았어요. \(now)").soft().wide()
        gap(12)
        Bar(value: p, color: Ink.primary)
        gap(8)
        Text("가만히 들고 있어 주세요.").meta()
    }

    @ViewBuilder
    private var recordView: some View {
        Text("그 자리에 서서 누르면 30초 동안 위치를 모아 평균 내요. 건물 안은 창가나 입구 쪽이 더 정확해요.").soft().wide()
        gap(12)
        Button("📍 지금 이 자리로 기록하기", action: record).buttonStyle(Pill())
        gap(16)
        Text("또는 좌표 넣기").label()
        gap(8)
        field("37.123456, 127.123456", $coord)
            .keyboardType(.numbersAndPunctuation)
            .onChange(of: coord) { t in typed(t) }
    }

    private var radiusCard: some View {
        let base = kind == .gate ? s.alertM : kind.defaultR
        let cur = radiusM > 0 ? radiusM : base
        return Card {
            Text("알리는 반경").title()
            gap(12)
            Stepper {
                Text("\(cur)m").big()
            } onIncrement: {
                radiusM = step(cur, 1)
            } onDecrement: {
                radiusM = step(cur, -1)
            }
            gap(12)
            Flow {
                Chip("기본 \(base)m", radiusM == 0) { radiusM = 0 }
                ForEach([30, 50, 80, 150, 300, 500], id: \.self) { r in
                    Chip("\(r)m", radiusM == r) { radiusM = r }
                }
            }
            gap(8)
            Text(radiusHint(cur)).meta().wide()
        }
    }

    private func radiusHint(_ cur: Int) -> String {
        if kind == .gate && radiusM == 0 { return "기본은 설정의 '게이트 알릴 거리'를 따라요." }
        if kind.indoor { return "건물 안은 위치가 흐려서, 너무 좁으면 못 잡을 수 있어요." }
        return cur < 100 ? "셔틀처럼 빨리 지나가는 곳은 100m보다 넓게 잡아야 안 놓쳐요." : "이 안에 들어오면 알려요."
    }

    private var timeCard: some View {
        Card {
            Text("언제 알릴까요").title()
            gap(12)
            Flow {
                Chip("전체 설정대로", !own) { own = false }
                Chip("이 장소만 따로", own) { own = true }
            }
            gap(12)
            if own {
                Text("요일").label()
                gap(8)
                DayChips(days: days) { days = $0 }
                gap(16)
                Text("시간대").label()
                gap(4)
                SpanEditor(spans) { spans = $0 }
            } else {
                Text("\(Plan.text(s.days, s.spans)). 설정에서 한꺼번에 바꿔요.").meta().wide()
            }
        }
    }

    private var alertCard: some View {
        Card {
            Toggle(isOn: $on) { Text("이 장소에서 알리기").title() }
                .tint(Ink.primary)
                .disabled(lastGate)
            gap(8)
            Text(lastGate ? "게이트가 하나뿐이라 끌 수 없어요." : on ? "들르면 진동과 알림으로 알려요." : "저장은 해 두고 보지 않아요. 나중에 다시 켜면 돼요.").meta().wide()
            gap(4)
            Button("📳 알림 미리 보기") { Reminder.shared.test(kind, cleanName) }.buttonStyle(LinkStyle())
        }
    }

    private func field(_ hint: String, _ text: Binding<String>) -> some View {
        TextField("", text: text, prompt: Text(hint).foregroundColor(Ink.faint))
            .foregroundColor(Ink.text)
            .padding(.horizontal, 16)
            .frame(minHeight: 52)
            .background(Ink.muted, in: RoundedRectangle(cornerRadius: 16, style: .continuous))
            .autocorrectionDisabled()
    }

    // MARK: 하는 일

    private func typed(_ t: String) {
        if t.isEmpty {
            msg = ""
        } else if let ll = Fix.parse(t) {
            pos = Fix(lat: ll.lat, lng: ll.lng, acc: 0)
            msg = "이 좌표로 정했어요."
        } else {
            msg = "위도와 경도를 쉼표로 나눠 넣어 주세요."
        }
    }

    /// 100m 아래는 10m, 500m 아래는 50m, 그 위는 100m 씩
    private func step(_ cur: Int, _ dir: Int) -> Int {
        let st = cur < 100 || (cur == 100 && dir < 0) ? 10 : cur < 500 || (cur == 500 && dir < 0) ? 50 : 100
        let next = dir > 0 ? (cur / st + 1) * st : (cur - 1) / st * st
        return min(max(next, 10), 3000)
    }

    /// 애플 지도 앱에 넘기기만 한다
    private func mapURL(_ g: Spot) -> URL? {
        var c = URLComponents(string: "maps://")
        c?.queryItems = [URLQueryItem(name: "ll", value: "\(g.lat),\(g.lng)"), URLQueryItem(name: "q", value: g.name)]
        return c?.url
    }

    private func record() {
        guard Ready.shared.when else {
            Ready.shared.askLocation()
            return
        }
        msg = ""
        progress = 0
        rec.start()
        recTask = Task { @MainActor in
            let t0 = Date()
            while !Task.isCancelled {
                try? await Task.sleep(nanoseconds: 500_000_000)
                let el = Date().timeIntervalSince(t0)
                progress = el / 30
                let good = rec.fixes.filter { $0.acc <= 6 }.count
                if el >= 30 || (el >= 18 && good >= 10) { break }
            }
            rec.stop()
            progress = nil
            if !Task.isCancelled { recorded(Fix.average(rec.fixes)) }
        }
    }

    private func recorded(_ fix: Fix?) {
        guard let f = fix else {
            msg = "위치를 못 잡았어요. 위치 서비스가 켜져 있는지 보고 다시 해 주세요."
            return
        }
        // 건물 안이라 흐린 위치가 원래 자리와 어긋나지 않으면, 더 정확한 원래 자리를 지킨다
        if let old = pos, f.acc > 25, old.acc < f.acc, Approach.distance(old.lat, old.lng, f.lat, f.lng) <= f.acc {
            msg = "위치가 약 \(Int(f.acc))m로 흐려서 원래 자리를 그대로 뒀어요."
            return
        }
        pos = f
        msg = f.acc > 25 ? "정확도가 약 \(Int(f.acc))m로 낮아요. 창가나 입구 쪽에서 다시 해 보세요." : "정확도 약 \(Int(f.acc))m로 담았어요."
    }

    private func save() {
        guard let g = draft else { return }
        guard Store.shared.saveSpot(orig?.id, g) else {
            full = true
            return
        }
        RouteWatcher.shared.sync()
        RouteWatcher.shared.poke()
        dismiss()
    }

    private func remove() {
        if let orig { Store.shared.removeSpot(orig) }
        RouteWatcher.shared.sync()
        dismiss()
    }
}
