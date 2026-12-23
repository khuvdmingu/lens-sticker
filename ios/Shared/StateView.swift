import SwiftUI
import WidgetKit

/// 위젯 그림: 색, 이모지, 큰 글자는 홈 맨 위 배너와 같고, 켜져 있으면 '붙였어요' 단추를 단다
@available(iOS 17.0, *)
struct StateView: View {
    let live: Live
    let armed: Bool
    /// 가로로 긴 크기인가
    let wide: Bool
    @Environment(\.widgetRenderingMode) private var mode

    /// 홈 화면을 한 가지 색이나 투명으로 바꾸면 이모지와 칠한 단추가 하얗게 뭉개져서 기호와 옅은 바탕을 쓴다
    private var full: Bool { mode == .fullColor }

    var body: some View {
        Group {
            if wide { medium } else { small }
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: armed || !wide ? .topLeading : .leading)
        .dynamicTypeSize(...DynamicTypeSize.large)
    }

    private var small: some View {
        VStack(alignment: .leading, spacing: 0) {
            icon(24)
            word(.headline).padding(.top, 4)
            Text(short).font(.caption).foregroundColor(Ink.soft).lineLimit(armed ? 2 : 3).minimumScaleFactor(0.85).padding(.top, 2)
            if armed {
                Spacer(minLength: 4)
                button(32)
            }
        }
    }

    private var medium: some View {
        VStack(alignment: .leading, spacing: 0) {
            HStack(spacing: 12) {
                icon(32)
                VStack(alignment: .leading, spacing: 2) {
                    word(.title3.weight(.bold))
                    Text(live.title).label().lineLimit(1).minimumScaleFactor(0.8)
                }
            }
            Text(sub).meta().lineLimit(2).minimumScaleFactor(0.85).padding(.top, 8)
            if armed {
                Spacer(minLength: 4)
                button(36)
            }
        }
    }

    private func word(_ f: Font) -> some View {
        Text(live.word).font(f).foregroundColor(Ink.of(live.kind)).lineLimit(1).minimumScaleFactor(0.65).widgetAccentable()
    }

    @ViewBuilder
    private func icon(_ size: CGFloat) -> some View {
        if full {
            Text(live.emoji).font(.system(size: size)).accessibilityHidden(true)
        } else {
            Image(systemName: Self.symbols[live.emoji] ?? "bell.fill").font(.system(size: size * 0.85)).widgetAccentable().accessibilityHidden(true)
        }
    }

    private func button(_ height: CGFloat) -> some View {
        Button(intent: WidgetDoneIntent()) {
            Group {
                if full { Text("✅ 붙였어요") } else { Label("붙였어요", systemImage: "checkmark") }
            }
            .font(.subheadline.weight(.semibold))
            .foregroundColor(full ? Ink.onPrimary : Ink.text)
            .frame(maxWidth: .infinity, minHeight: height)
            .background(full ? Ink.primary : Color.white.opacity(0.2), in: Capsule())
        }
        .buttonStyle(.plain)
    }

    private var sub: String { !full && live.kind == .watching ? live.title : live.sub }

    /// 작은 크기에서는 '지금 알림 시간이에요. 회사 2.5km...' 가 잘려서 첫 문장만 쓴다
    private var short: String { live.kind == .on ? sub.components(separatedBy: ". ")[0] : sub }

    static func ground(_ k: LiveKind) -> some View { Ink.card.overlay(Ink.of(k).opacity(k == .off ? 0.08 : 0.16)) }

    private static let symbols = [
        "🔒": "lock.fill", "🔔": "bell.fill", "😴": "moon.zzz.fill", "🚌": "bus.fill", "🚨": "exclamationmark.bubble.fill",
        "⚠️": "exclamationmark.triangle.fill", "⏳": "hourglass", "📱": "iphone",
    ]
}
