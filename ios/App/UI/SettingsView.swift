import SwiftUI

struct SettingsView: View {
    @ObservedObject private var store = Store.shared
    @ObservedObject private var ready = Ready.shared
    @State private var lines: [String] = []
    @State private var busy = false
    @State private var askReset = false

    private static let presets: [(name: String, spans: [Span])] = [
        ("아침 5시에서 12시", [Span(300, 720)]),
        ("아침 6시에서 10시", [Span(360, 600)]),
        ("하루 종일", [Span(0, 1440)]),
    ]

    private static let steps = [
        "단축어 앱을 열고 '자동화'에서 ＋를 눌러요",
        "'앱'을 고르고 '카메라'를 선택해요",
        "'닫힘'과 '즉시 실행'을 고르고 '다음'을 눌러요",
        "렌즈 스티커의 '찍은 사진 확인'을 골라요",
    ]

    var body: some View {
        let s = store.snap
        ScrollView {
            VStack(spacing: 12) {
                rest(s)
                time(s)
                spots(s)
                feel(s)
                faster
                photos
                ReadyCard(ready: ready)
                Button("회사 기본 경로로 되돌리기") { askReset = true }.buttonStyle(Pill(tone: .ghost))
            }
            .padding(16)
            .page()
        }
        .background(Ink.bg)
        .navigationTitle("설정")
        .navigationBarTitleDisplayMode(.inline)
        .alert("기본 경로로 되돌릴까요?", isPresented: $askReset) {
            Button("되돌리기", role: .destructive) {
                DefaultRoute.reset()
                RouteWatcher.shared.sync()
            }
            Button("취소", role: .cancel) {}
        } message: {
            Text("직접 더하거나 고친 장소와 시간이 사라져요.")
        }
    }

    private func rest(_ s: Snap) -> some View {
        let on = Rules.restToday(s, Date())
        return Card {
            Text("😴 오늘은 쉬어요").title()
            gap(4)
            Text(on ? "오늘은 알리지 않고 위치도 보지 않아요. 내일부터 다시 알려요." : "재택이나 휴가인 날 눌러요. 오늘 하루만 알림과 위치를 꺼요. 뗀 건 그대로 기억해요.").soft().wide()
            gap(12)
            Button(on ? "오늘 쉬기 취소" : "오늘은 쉬어요") { Sticker.rest(!on) }.buttonStyle(Pill(tone: on ? .secondary : .primary))
        }
    }

    private func put(_ f: (inout Snap) -> Void) {
        store.edit(f)
        RouteWatcher.shared.sync()
        RouteWatcher.shared.poke()
    }

    private func time(_ s: Snap) -> some View {
        Card {
            Text("알림 요일").section()
            gap(8)
            DayChips(days: s.days) { d in put { $0.days = d } }
            gap(8)
            Text("주말에는 알리지 않고 정밀 위치도 켜지 않아요. 주말에 뗀 것은 다음 알림 요일에 알려요.").meta().wide()
            gap(16)
            Text("알림 시간대").section()
            gap(4)
            SpanEditor(s.spans) { x in put { $0.spans = x } }
            gap(8)
            Flow {
                ForEach(Self.presets, id: \.name) { p in
                    Chip(p.name, s.spans == p.spans) { put { $0.spans = p.spans } }
                }
            }
            gap(8)
            Text("시간대가 떨어져 있으면(아침과 점심) 시간대마다 처음부터 다시 알려요. 장소마다 따로 정하려면 홈에서 그 장소를 눌러요.").meta().wide()
            gateDistance(s)
        }
    }

    @ViewBuilder
    private func gateDistance(_ s: Snap) -> some View {
        let own = s.spots.contains { $0.kind == .gate && $0.radiusM > 0 }
        gap(16)
        Text("게이트까지 남았을 때 알릴 거리").section()
        gap(8)
        Flow {
            ForEach([30, 60, 90, 120], id: \.self) { m in
                Chip("\(m)m", s.alertM == m) { put { $0.alertM = m } }
            }
        }
        gap(8)
        Text(own ? "반경을 따로 정한 게이트는 그 반경을 써요. 홈에서 그 장소를 눌러 바꿔요." : "건물 안이라 위치가 흐리면 타워 알림 2분 뒤에 게이트 알림을 보내요.").meta().wide()
    }

    private func spots(_ s: Snap) -> some View {
        let gates = s.spots.filter { $0.kind == .gate && $0.on }.count
        return Card {
            Text("장소별 알림").section()
            gap(4)
            Text("끈 장소는 알리지도 살펴보지도 않아요.").meta().wide()
            gap(8)
            if s.spots.isEmpty { Text("아직 장소가 없어요.").soft() }
            ForEach(s.spots.sorted { $0.kind < $1.kind }) { g in
                spotRow(s, g, last: g.kind == .gate && g.on && gates == 1)
            }
        }
    }

    private func spotRow(_ s: Snap, _ g: Spot, last: Bool) -> some View {
        let on = Binding<Bool>(get: { g.on }, set: { v in
            store.setSpotOn(g.id, v)
            RouteWatcher.shared.sync()
            RouteWatcher.shared.poke()
        })
        let sub = last ? "게이트가 하나뿐이라 끌 수 없어요" : Plan.ownText(s, g).map { "🕘 \($0)" } ?? "전체 설정대로"
        return Toggle(isOn: on) {
            HStack(spacing: 12) {
                Text(g.kind.emoji).font(.title3)
                VStack(alignment: .leading, spacing: 2) {
                    Text(g.name).label()
                    Text(sub).meta().wide()
                }
            }
        }
        .tint(Ink.primary)
        .disabled(last)
        .padding(.vertical, 6)
    }

    private func feel(_ s: Snap) -> some View {
        Card {
            Text("게이트 알림 다시 울림").section()
            gap(8)
            Flow {
                ForEach([0, 3, 5], id: \.self) { m in
                    Chip(m == 0 ? "안 울림" : "\(m)분 뒤", s.repeatMin == m) { store.edit { $0.repeatMin = m } }
                }
            }
            gap(8)
            Text("게이트 알림 뒤에도 붙였어요를 안 누르면 한 번 더 울려요.").meta().wide()
            gap(16)
            Text("진동").section()
            gap(8)
            Flow {
                Chip("보통", !s.strong) { store.edit { $0.strong = false } }
                Chip("한 번 더", s.strong) { store.edit { $0.strong = true } }
            }
            gap(4)
            Button("📳 울려 보기") { Reminder.shared.test(.gate, nil) }.buttonStyle(LinkStyle())
            Text("게이트는 세 번, 타워는 두 번, 나머지는 한 번 울려요. 소리는 늘 없어요. 진동이 안 오면 아이폰 설정의 '사운드 및 햅틱'에서 햅틱이 켜져 있는지 봐 주세요.").meta().wide()
        }
    }

    /// 아이폰은 사진을 찍은 순간 앱을 깨워 주지 않는다. 단축어 자동화로 메운다
    private var faster: some View {
        Card {
            Text("⚡ 찍자마자 알아채기").title()
            gap(4)
            Text("그냥 두면 앱을 열거나 회사 가는 길에 새 사진을 확인해요. 단축어 자동화를 한 번 만들어 두면 카메라를 닫을 때마다 바로 확인해요.").soft().wide()
            gap(12)
            ForEach(Self.steps.indices, id: \.self) { i in
                HStack(alignment: .firstTextBaseline, spacing: 8) {
                    Text("\(i + 1)").label(Ink.primary).frame(width: 16, alignment: .leading)
                    Text(Self.steps[i]).font(.subheadline).foregroundColor(Ink.text).wide()
                }
                .padding(.vertical, 4)
            }
            gap(8)
            if let u = URL(string: "shortcuts://") {
                Link(destination: u) { Text("단축어 앱 열기").label(Ink.onSecondary).frame(minHeight: 44) }
            }
        }
    }

    private var photos: some View {
        Card {
            Text("📸 사진 감지 점검").title()
            gap(4)
            Text("찍었는데 안 켜질 때 눌러요. 최근 사진마다 왜 셌는지, 왜 넘겼는지 보여 줘요.").soft().wide()
            gap(12)
            Button(busy ? "보는 중" : "점검하기") {
                busy = true
                Task { @MainActor in
                    await PhotoScanner.shared.scan()
                    lines = await PhotoScanner.shared.diagnose()
                    busy = false
                }
            }
            .buttonStyle(Pill())
            .disabled(busy)
            if !lines.isEmpty {
                gap(12)
                ForEach(lines.indices, id: \.self) { i in Text(lines[i]).meta().wide().padding(.vertical, 4) }
                Text("✅ 는 뗌으로 세는 사진이에요. 이미 본 사진은 다시 세지 않아서, 새로 찍어야 켜져요.").meta(Ink.faint).wide()
            }
        }
    }
}
