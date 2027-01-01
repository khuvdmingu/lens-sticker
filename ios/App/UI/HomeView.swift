import SwiftUI

struct HomeView: View {
    @ObservedObject private var nav = Nav.shared
    @ObservedObject private var store = Store.shared
    @ObservedObject private var ready = Ready.shared
    @ObservedObject private var watcher = RouteWatcher.shared

    var body: some View {
        let s = store.snap
        NavigationStack(path: $nav.path) {
            ScrollView {
                VStack(spacing: 12) {
                    // 시간이 바뀌면 배너 글도 바뀌게 1분마다 다시 그린다
                    TimelineView(.everyMinute) { t in top(s, t.date) }
                    StatusCard(s: s)
                    if !ready.all { ReadyCard(ready: ready) }
                    ExpiryNote(at: ready.expires)
                    RouteCard(s: s)
                    LogCard(s: s)
                }
                .padding(.horizontal, 16)
                .padding(.bottom, 24)
                .page()
            }
            .background(Ink.bg)
            .navigationTitle("렌즈 스티커")
            .toolbar {
                ToolbarItemGroup(placement: .navigationBarTrailing) {
                    Button { nav.path = [.about] } label: { Image(systemName: "questionmark.circle") }.accessibilityLabel("앱 설명")
                    Button { nav.path = [.settings] } label: { Image(systemName: "gearshape") }.accessibilityLabel("설정")
                }
            }
            .navigationDestination(for: Nav.Screen.self) { p in
                switch p {
                case .settings: SettingsView()
                case .check: CheckView()
                case .about: AboutView()
                }
            }
        }
        .sheet(item: $nav.edit) { SpotView(orig: $0.spot) }
    }

    private func top(_ s: Snap, _ now: Date) -> some View {
        VStack(alignment: .leading, spacing: 4) {
            Banner(live: Live.of(s, now, photos: ready.photos == .full, problem: ready.problem, watching: watcher.watching))
            if s.armed && Rules.activeToday(s, now) {
                let rest = Rules.restToday(s, now)
                Button(rest ? "😴 오늘은 쉬는 날이에요. 취소" : "😴 오늘은 쉬어요 (재택, 휴가)") { Sticker.rest(!rest) }
                    .buttonStyle(LinkStyle(color: Ink.soft))
                    .padding(.horizontal, 4)
            }
        }
    }
}

/// 맨 위 배너: 켜짐, 꺼짐을 색, 이모지, 큰 글자로
private struct Banner: View {
    let live: Live
    @State private var pulse = false

    var body: some View {
        let c = Ink.of(live.kind)
        let shape = RoundedRectangle(cornerRadius: 28, style: .continuous)
        VStack(alignment: .leading, spacing: 8) {
            HStack(spacing: 12) {
                Text(live.emoji).font(.title)
                VStack(alignment: .leading, spacing: 2) {
                    HStack(spacing: 8) {
                        Text(live.word).font(.title2.weight(.bold)).foregroundColor(c)
                        if live.kind == .watching {
                            Dot(color: c, size: 12)
                                .opacity(pulse ? 0.25 : 1)
                                .animation(.easeInOut(duration: 0.9).repeatForever(autoreverses: true), value: pulse)
                                .onAppear { pulse = true }
                        }
                    }
                    Text(live.title).label()
                }
            }
            Text(live.sub).soft().wide()
        }
        .padding(20)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(c.opacity(live.kind == .off ? 0.08 : 0.16), in: shape)
        .overlay(shape.strokeBorder(c.opacity(0.7), lineWidth: 1.5))
        .accessibilityElement(children: .combine)
    }
}

private struct StatusCard: View {
    let s: Snap

    var body: some View {
        Card {
            Text("자세히").title()
            gap(8)
            if s.armed { on } else { off }
        }
    }

    @ViewBuilder
    private var on: some View {
        let how = ["사진", "영상"].contains(s.armedWhy) ? "찍은 \(s.armedWhy)을 보고 알았어요" : s.armedWhy
        Text("\(s.armedAt.map(Rules.whenText) ?? "") \(how) (\(Rules.sidesText(s.front, s.back)))").soft().wide()
        gap(4)
        Text(next).soft().wide()
        if Rules.holdToday(s, Date()) {
            Text("⏭ 오늘은 \(Rules.towerName(s) ?? "타워")에서 붙이기로 했어요").meta().wide().padding(.top, 4)
        }
        gap(16)
        Button("✅ 붙였어요, 전부 끄기") { Sticker.markOn("홈에서 '붙였어요'") }.buttonStyle(Pill(tone: .primary))
        gap(8)
        Button("🔍 붙였는지 확인") { Nav.shared.open(.check) }.buttonStyle(Pill())
        gap(8)
        Text("누르면 오늘 알림, 다시 울림, 위치 보기를 다 꺼요. 다음에 카메라로 찍으면 다시 켜져요.").meta().wide()
    }

    @ViewBuilder
    private var off: some View {
        Text(s.clearedAt.map { "마지막: \(Rules.whenText($0)), \(s.clearedWhy)" } ?? "이 아이폰 카메라로 사진을 찍으면 뗀 걸로 알아요.").soft().wide()
        gap(16)
        Button("🔍 덮임 확인해 보기") { Nav.shared.open(.check) }.buttonStyle(Pill())
        gap(4)
        Button("뗐어요") {
            if Sticker.markOff("'뗐어요'를 눌렀어요") { Store.shared.log("뗌으로 바꿨어요 ('뗐어요'를 눌렀어요)") }
            RouteWatcher.shared.poke()
        }
        .buttonStyle(Pill(tone: .ghost))
    }

    private var next: String {
        if s.spots.isEmpty { return "회사 가는 길을 정하면 평일에 장소마다 진동으로 알려 드려요." }
        if Rules.reminded(s, Date()) { return "이번에는 마지막 장소까지 알려 드렸어요." }
        return "\(Plan.text(s.days, s.spans)) 사이, 회사 가는 길 장소마다 진동으로 알려 드려요."
    }
}

struct ReadyCard: View {
    @ObservedObject var ready: Ready

    var body: some View {
        Card {
            Text("준비").section()
            gap(8)
            CheckRow(ok: ready.photos == .full, title: "사진 전체 접근", why: photoWhy, action: ready.photos == .unknown ? "허용" : "설정", fix: ready.askPhotos)
            CheckRow(ok: ready.always, title: "위치 항상 허용", why: placeWhy, action: "허용", fix: ready.askLocation)
            if ready.when {
                CheckRow(ok: ready.precise, title: "정확한 위치", why: "꺼져 있으면 게이트를 못 맞혀요", action: "설정", fix: Ready.openSettings)
            }
            CheckRow(ok: ready.notify, title: "알림", why: "진동 알림을 보내요", action: ready.notifyAsked ? "설정" : "허용", fix: ready.askNotify)
            CheckRow(ok: ready.refreshOn, title: "백그라운드 앱 새로 고침", why: "꺼져 있으면 지점에서 앱이 안 깨어나요. 저전력 모드면 꺼질 수 있어요", action: "설정", fix: Ready.openSettings)
        }
    }

    private var photoWhy: String {
        ready.photos == .limited
            ? "지금은 '선택한 사진만'이라 새 사진을 못 봐요. 설정에서 '전체 접근 허용'으로 바꿔요"
            : "새로 찍은 사진으로 뗀 걸 알아요. '전체 접근 허용'이어야 해요"
    }

    private var placeWhy: String {
        ready.when
            ? "이제 '항상 허용'으로 바꿔 주세요. 앱을 안 열어도 알려요"
            : "먼저 '앱을 사용하는 동안 허용'을 누르고, 한 번 더 눌러 '항상 허용'으로 바꿔요"
    }
}

/// 무료 계정으로 설치하면 7일 뒤 안 열린다. 남은 날을 늘 보여 준다
private struct ExpiryNote: View {
    let at: Date?

    var body: some View {
        if let at {
            let soon = at.timeIntervalSinceNow < 2 * 86400
            HStack(spacing: 8) {
                Dot(color: soon ? Ink.warn : Ink.faint)
                Text("\(Rules.whenText(at))까지 쓸 수 있어요\(soon ? ". SideStore에서 새로 고침하거나 Xcode로 다시 설치해 주세요" : "")").meta().wide()
            }
            .padding(.horizontal, 8)
        }
    }
}

private struct RouteCard: View {
    let s: Snap
    @State private var inside = false
    @State private var me: Fix?
    @State private var meText = ""
    @StateObject private var locator = Locator()

    var body: some View {
        Card {
            Text("회사 가는 길").section()
            gap(8)
            if s.spots.isEmpty {
                Text("아직 없어요. 장소를 하나씩 더해 주세요.").soft().wide()
            } else {
                map
                ForEach(s.spots.sorted { $0.kind < $1.kind }) { g in
                    Button { Nav.shared.edit = Nav.Edit(spot: g) } label: { row(g) }.buttonStyle(.plain)
                }
            }
            gap(12)
            Button("＋ 장소 더하기") { Nav.shared.edit = Nav.Edit(spot: nil) }.buttonStyle(Pill())
            gap(4)
            HStack {
                Text("🕘 \(Plan.text(s.days, s.spans))").meta().wide()
                Button("시간 바꾸기") { Nav.shared.path = [.settings] }.buttonStyle(LinkStyle())
            }
        }
    }

    @ViewBuilder
    private var map: some View {
        RouteMap(spots: s.spots, alertM: s.alertM, me: me, inside: inside)
        gap(12)
        HStack(spacing: 8) {
            Chip("전체", !inside) { inside = false }
            Chip("회사 안", inside) { inside = true }
            Spacer()
            Button("📍 내 위치", action: find).buttonStyle(LinkStyle())
        }
        if !meText.isEmpty { Text(meText).meta().wide().padding(.top, 4) }
        gap(8)
        Rectangle().fill(Ink.line).frame(height: 1)
        gap(4)
    }

    private func row(_ g: Spot) -> some View {
        HStack(spacing: 12) {
            Text(g.kind.emoji).font(.title3)
            VStack(alignment: .leading, spacing: 2) {
                Text(g.name).label()
                Text("\(g.kind.label), 반경 \(g.radius(s.alertM))m").meta()
                if let own = Plan.ownText(s, g) { Text("🕘 \(own)").meta().wide() }
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            Text(g.on ? "고치기" : "꺼짐").meta(Ink.faint)
        }
        .opacity(g.on ? 1 : 0.5)
        .padding(.vertical, 10)
        .contentShape(Rectangle())
    }

    private func find() {
        guard Ready.shared.when else {
            meText = "위치 권한을 먼저 허용해 주세요."
            // 그 자리에서 묻는다 (이미 거절했으면 설정으로 보낸다)
            Ready.shared.askLocation()
            return
        }
        meText = "위치를 찾는 중이에요"
        locator.here { f in
            me = f
            guard let f, let n = Approach.nearest(s.spots, f.lat, f.lng) else {
                meText = "위치를 못 잡았어요."
                return
            }
            meText = "가장 가까운 곳: \(n.spot.kind.emoji) \(n.spot.name) \(Int(n.d))m (정확도 \(Int(f.acc))m)"
        }
    }
}

private struct LogCard: View {
    let s: Snap
    @State private var preview = 0

    var body: some View {
        let kinds = s.spots.isEmpty ? Kind.allCases : Set(s.spots.map(\.kind)).sorted()
        Card {
            HStack {
                Text("기록").section()
                Spacer()
                Button("알림 미리 보기 \(kinds[preview % kinds.count].emoji)") {
                    Reminder.shared.test(kinds[preview % kinds.count], nil)
                    preview += 1
                }
                .buttonStyle(LinkStyle())
            }
            if s.log.isEmpty { Text("아직 없어요.").meta() }
            ForEach(Array(s.log.prefix(20).enumerated()), id: \.offset) { _, l in
                VStack(alignment: .leading, spacing: 2) {
                    Text(Rules.shortText(l.at)).font(.caption).foregroundColor(Ink.faint)
                    Text(l.text).meta().wide()
                }
                .padding(.vertical, 4)
            }
        }
    }
}
