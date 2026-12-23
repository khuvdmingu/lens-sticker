import SwiftUI
import WidgetKit

/// 홈 화면 위젯 '스티커 상태'. 안드로이드 ui/StateWidget 과 같은 일을 한다
@main
struct StateWidget: Widget {
    var body: some WidgetConfiguration {
        StaticConfiguration(kind: WidgetLink.kind, provider: Provider()) { StateBody(entry: $0) }
            .configurationDisplayName("스티커 상태")
            .description("스티커가 붙어 있는지 보여 줘요. 뗀 상태면 '붙였어요'로 바로 끌 수 있어요.")
            .supportedFamilies([.systemSmall, .systemMedium])
    }
}

private struct StateBody: View {
    let entry: Moment
    @Environment(\.widgetFamily) private var family

    var body: some View {
        StateView(live: entry.live, armed: entry.armed, wide: family == .systemMedium)
            .containerBackground(for: .widget) { StateView.ground(entry.live.kind) }
    }
}

struct Moment: TimelineEntry {
    let date: Date
    let live: Live
    let armed: Bool

    init(_ date: Date, _ g: Glance?) {
        self.date = date
        if let g {
            live = g.live(date)
            armed = g.snap.armed && live.emoji != "⏳"
        } else {
            armed = false
            live = WidgetLink.dir == nil
                ? Live(kind: .problem, emoji: "⚠️", word: "앱과 못 이었어요", title: "위젯이 상태를 못 읽어요", sub: "위젯까지 함께 다시 설치해 주세요")
                : Live(kind: .off, emoji: "📱", word: "앱을 열어 주세요", title: "아직 상태를 몰라요", sub: "한 번 열면 여기에 상태가 보여요")
        }
    }

    /// 위젯 고르는 화면에 나오는 보기
    static var sample: Moment {
        var s = Snap()
        s.armed = true
        s.spots = [Spot(name: "게이트", lat: 0, lng: 0, kind: .gate)]
        return Moment(Date(), Glance(s, photos: true, problem: nil, watching: false, expires: nil))
    }
}

struct Provider: TimelineProvider {
    func placeholder(in context: Context) -> Moment { .sample }

    func getSnapshot(in context: Context, completion: @escaping (Moment) -> Void) {
        completion(context.isPreview ? .sample : Moment(Date(), WidgetLink.read()))
    }

    func getTimeline(in context: Context, completion: @escaping (Timeline<Moment>) -> Void) {
        let now = Date(), g = WidgetLink.read()
        let entries = ([now] + (g?.changes(after: now) ?? [])).map { Moment($0, g) }
        let midnight = Plan.cal.date(byAdding: .day, value: 1, to: Plan.cal.startOfDay(for: now)) ?? now.addingTimeInterval(86400)
        completion(Timeline(entries: entries, policy: .after(midnight)))
    }
}
