import SwiftUI

/// 디자인 토큰. 안드로이드 ui/Tokens.kt 와 같은 색. 간격은 4pt 단위, 글은 왼쪽 정렬
enum Ink {
    static let bg = Color(hex: 0x0F1115)
    static let card = Color(hex: 0x181B21)
    static let muted = Color(hex: 0x22262E)
    static let line = Color(hex: 0x2B3038)
    static let text = Color(hex: 0xECEEF2)
    static let soft = Color(hex: 0x9AA1AD)
    static let faint = Color(hex: 0x7C8493)
    static let primary = Color(hex: 0x8C9EFF)
    static let onPrimary = Color(hex: 0x0F1115)
    static let secondary = Color(hex: 0x252A3D)
    static let onSecondary = Color(hex: 0xC5CAE9)
    static let good = Color(hex: 0x5FD08F)
    static let warn = Color(hex: 0xF0B25A)
    static let danger = Color(hex: 0xFF7B72)

    static func of(_ k: LiveKind) -> Color {
        switch k {
        case .off: return soft
        case .on: return warn
        case .watching: return primary
        case .alert, .problem: return danger
        }
    }

    static func of(_ k: Kind) -> Color {
        switch k {
        case .early, .entry: return warn
        case .food: return good
        case .tower: return primary
        case .gate: return danger
        }
    }
}

extension Color {
    init(hex: UInt32) {
        self.init(red: Double(hex >> 16 & 0xFF) / 255, green: Double(hex >> 8 & 0xFF) / 255, blue: Double(hex & 0xFF) / 255)
    }
}

/// 글자는 아이폰의 글자 크기 설정을 따라 커진다
extension View {
    func big() -> some View { font(.title2.weight(.bold)).foregroundColor(Ink.text) }
    func title(_ c: Color = Ink.text) -> some View { font(.headline).foregroundColor(c) }
    func soft() -> some View { font(.subheadline).foregroundColor(Ink.soft) }
    func meta(_ c: Color = Ink.soft) -> some View { font(.footnote).foregroundColor(c) }
    func label(_ c: Color = Ink.text) -> some View { font(.subheadline.weight(.semibold)).foregroundColor(c) }
    func section() -> some View { font(.footnote.weight(.semibold)).foregroundColor(Ink.faint) }

    /// 넓은 화면(펼친 아이폰 듀오)에서는 줄이 너무 길어지지 않게 가운데 600pt 만 쓴다. 보통 아이폰은 그대로
    func page() -> some View { frame(maxWidth: 600).frame(maxWidth: .infinity) }

    /// 여러 줄 글이 잘리지 않고 왼쪽에 붙게
    func wide() -> some View { frame(maxWidth: .infinity, alignment: .leading).fixedSize(horizontal: false, vertical: true) }
}

struct Card<Content: View>: View {
    @ViewBuilder var content: Content

    var body: some View {
        VStack(alignment: .leading, spacing: 0) { content }
            .padding(20)
            .frame(maxWidth: .infinity, alignment: .leading)
            .background(Ink.card, in: RoundedRectangle(cornerRadius: 28, style: .continuous))
    }
}

func gap(_ h: CGFloat) -> some View { Color.clear.frame(width: 1, height: h) }

/// 큰 알약 단추
struct Pill: ButtonStyle {
    enum Tone { case primary, secondary, ghost }

    var tone = Tone.secondary
    @Environment(\.isEnabled) private var on

    init(tone: Tone = .secondary) { self.tone = tone }

    func makeBody(configuration c: Configuration) -> some View {
        let bg: Color = tone == .primary ? Ink.primary : tone == .secondary ? Ink.secondary : .clear
        let fg: Color = tone == .primary ? Ink.onPrimary : tone == .secondary ? Ink.onSecondary : Ink.soft
        c.label
            .font(.subheadline.weight(.semibold))
            .foregroundColor(fg)
            .padding(.horizontal, 20)
            .frame(maxWidth: .infinity, minHeight: 52)
            .background(bg, in: Capsule())
            .contentShape(Capsule())
            .opacity(on ? 1 : 0.4)
            .scaleEffect(c.isPressed ? 0.96 : 1)
            .animation(.spring(response: 0.25, dampingFraction: 0.6), value: c.isPressed)
    }
}

/// 글자만 있는 단추 (누르는 넓이 44pt)
struct LinkStyle: ButtonStyle {
    var color = Ink.onSecondary

    func makeBody(configuration c: Configuration) -> some View {
        c.label
            .label(color)
            .frame(minHeight: 44)
            .contentShape(Rectangle())
            .opacity(c.isPressed ? 0.5 : 1)
    }
}

/// 고르기 칩
struct Chip: View {
    let label: String
    let on: Bool
    let tap: () -> Void

    init(_ label: String, _ on: Bool, _ tap: @escaping () -> Void) {
        self.label = label
        self.on = on
        self.tap = tap
    }

    var body: some View {
        Button(action: tap) {
            Text(label)
                .label(on ? Ink.onPrimary : Ink.text)
                .padding(.horizontal, 14)
                .frame(minHeight: 40)
                .background(on ? Ink.primary : Ink.muted, in: Capsule())
        }
        .buttonStyle(.plain)
        .accessibilityAddTraits(on ? .isSelected : [])
    }
}

/// 줄이 차면 다음 줄로 넘어가는 칩 묶음
struct Flow: Layout {
    var gap: CGFloat = 8

    private func rows(_ width: CGFloat, _ subs: Subviews) -> (at: [CGPoint], size: CGSize) {
        var at: [CGPoint] = []
        var x: CGFloat = 0, y: CGFloat = 0, h: CGFloat = 0, w: CGFloat = 0
        for s in subs {
            let z = s.sizeThatFits(.unspecified)
            if x > 0, x + z.width > width {
                x = 0
                y += h + gap
                h = 0
            }
            at.append(CGPoint(x: x, y: y))
            x += z.width + gap
            h = max(h, z.height)
            w = max(w, x - gap)
        }
        return (at, CGSize(width: w, height: y + h))
    }

    func sizeThatFits(proposal p: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize {
        rows(p.width ?? .infinity, subviews).size
    }

    func placeSubviews(in b: CGRect, proposal p: ProposedViewSize, subviews: Subviews, cache: inout ()) {
        for (s, a) in zip(subviews, rows(b.width, subviews).at) {
            s.place(at: CGPoint(x: b.minX + a.x, y: b.minY + a.y), proposal: .unspecified)
        }
    }
}

struct Dot: View {
    let color: Color
    var size: CGFloat = 8

    var body: some View { Circle().fill(color).frame(width: size, height: size) }
}

struct Bar: View {
    let value: Double
    let color: Color

    var body: some View {
        GeometryReader { g in
            ZStack(alignment: .leading) {
                Capsule().fill(Ink.muted)
                Capsule().fill(color).frame(width: g.size.width * min(max(value, 0), 1))
            }
        }
        .frame(height: 8)
    }
}

/// 준비 목록 한 줄
struct CheckRow: View {
    let ok: Bool
    let title: String
    let why: String
    let action: String
    let fix: () -> Void

    var body: some View {
        HStack(spacing: 12) {
            Dot(color: ok ? Ink.good : Ink.warn)
            VStack(alignment: .leading, spacing: 2) {
                Text(title).label()
                if !ok { Text(why).meta().wide() }
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            if !ok { Button(action, action: fix).buttonStyle(LinkStyle()) }
        }
        .padding(.vertical, 6)
    }
}

/// 월에서 금까지 고르기. 마지막 하나는 뺄 수 없다
struct DayChips: View {
    let days: Set<Int>
    let change: (Set<Int>) -> Void

    var body: some View {
        Flow {
            ForEach(Plan.workdays, id: \.self) { d in
                Chip(Plan.dayShort(d), days.contains(d)) {
                    let next = days.symmetricDifference([d])
                    if !next.isEmpty { change(next) }
                }
            }
        }
    }
}

/// 시간대 여러 개 고치기. 분까지 고르고, 마지막 하나는 뺄 수 없다
struct SpanEditor: View {
    let spans: [Span]
    let change: ([Span]) -> Void
    @State private var msg = ""

    init(_ spans: [Span], change: @escaping ([Span]) -> Void) {
        self.spans = spans
        self.change = change
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 4) {
            ForEach(Array(spans.enumerated()), id: \.offset) { i, sp in row(i, sp) }
            if !msg.isEmpty { Text(msg).meta(Ink.warn).wide() }
            if Plan.merge(spans).count < spans.count { Text("겹치거나 바로 이어지는 시간대는 하나로 봐요.").meta().wide() }
            if let more = Plan.suggest(spans) {
                Button("＋ 시간대 더하기") {
                    msg = ""
                    change((spans + [more]).sorted { $0.from < $1.from })
                }
                .buttonStyle(LinkStyle())
            }
        }
    }

    private func row(_ i: Int, _ sp: Span) -> some View {
        HStack(spacing: 8) {
            picker("시작", sp.from) { m in
                // 시작을 끝보다 뒤로 옮기면 끝도 한 시간 뒤로 같이 옮긴다
                put(i, Span(m, m < sp.to ? sp.to : min(m + 60, 1440)))
            }
            Text("에서").soft()
            picker("끝", sp.to) { m in
                let to = m == 0 ? 1440 : m
                if to > sp.from {
                    put(i, Span(sp.from, to))
                } else {
                    msg = "끝나는 시간은 시작보다 늦어야 해요. 밤 12시를 넘기려면 시간대를 둘로 나눠 주세요."
                }
            }
            Spacer(minLength: 0)
            if spans.count > 1 {
                Button("빼기") {
                    msg = ""
                    var s = spans
                    s.remove(at: i)
                    change(s)
                }
                .buttonStyle(LinkStyle(color: Ink.soft))
            }
        }
    }

    private func put(_ i: Int, _ x: Span) {
        msg = ""
        var s = spans
        s[i] = x
        change(s.sorted { $0.from < $1.from })
    }

    private func picker(_ name: String, _ min: Int, _ pick: @escaping (Int) -> Void) -> some View {
        let day = Plan.cal.startOfDay(for: Date())
        let time = Binding<Date>(
            get: { Plan.cal.date(bySettingHour: min / 60 % 24, minute: min % 60, second: 0, of: day) ?? day },
            set: { pick(Plan.minute($0)) }
        )
        return DatePicker(name, selection: time, displayedComponents: .hourAndMinute)
            .labelsHidden()
            .environment(\.locale, Locale(identifier: "ko_KR"))
    }
}
