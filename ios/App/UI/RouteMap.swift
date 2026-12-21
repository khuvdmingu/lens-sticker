import SwiftUI

/// 경로 그림 지도. 인터넷을 쓰지 않으니 지도 그림 없이 지점, 알리는 반경, 내 위치만 위에서 본 그대로 그린다. 위가 북쪽.
/// `inside` 면 회사 안 지점(입구부터)만 크게 본다
struct RouteMap: View {
    let spots: [Spot]
    let alertM: Int
    let me: Fix?
    let inside: Bool

    var body: some View {
        Canvas { ctx, size in draw(ctx, size) }
            .frame(height: 260)
            .background(Ink.muted)
            .clipShape(RoundedRectangle(cornerRadius: 20, style: .continuous))
            .accessibilityLabel("회사 가는 길 그림 지도")
    }

    private func circle(_ c: CGPoint, _ r: Double) -> Path {
        Path(ellipseIn: CGRect(x: c.x - r, y: c.y - r, width: 2 * r, height: 2 * r))
    }

    private func draw(_ ctx: GraphicsContext, _ size: CGSize) {
        let some = spots.filter { $0.kind != .early }
        let focus = inside && !some.isEmpty ? some : spots
        guard !focus.isEmpty else { return }
        let lat0 = focus.map(\.lat).reduce(0, +) / Double(focus.count)
        let lng0 = focus.map(\.lng).reduce(0, +) / Double(focus.count)
        let kx = 111_320 * cos(lat0 * .pi / 180), ky = 110_540.0
        func meters(_ la: Double, _ ln: Double) -> CGPoint { CGPoint(x: (ln - lng0) * kx, y: -(la - lat0) * ky) }

        // 보이는 범위: 고른 지점과 그 반경 (가까이 있으면 내 위치도)
        var box = CGRect.null
        func take(_ p: CGPoint, _ r: Double) { box = box.union(CGRect(x: p.x - r, y: p.y - r, width: 2 * r, height: 2 * r)) }
        focus.forEach { take(meters($0.lat, $0.lng), Double($0.radius(alertM))) }
        let mine = me.map { meters($0.lat, $0.lng) }
        if let mine, box.insetBy(dx: -800, dy: -800).contains(mine) { take(mine, 20) }
        let scale = min((size.width - 56) / max(box.width, 120), (size.height - 56) / max(box.height, 120))
        let mid = CGPoint(x: box.midX, y: box.midY)
        func px(_ p: CGPoint) -> CGPoint {
            CGPoint(x: size.width / 2 + (p.x - mid.x) * scale, y: size.height / 2 + (p.y - mid.y) * scale)
        }

        for g in spots {
            let p = circle(px(meters(g.lat, g.lng)), Double(g.radius(alertM)) * scale)
            let c = Ink.of(g.kind)
            ctx.fill(p, with: .color(c.opacity(g.on ? 0.14 : 0.05)))
            ctx.stroke(p, with: .color(c.opacity(g.on ? 0.5 : 0.2)), lineWidth: 1)
        }
        names(ctx, size) { px(meters($0.lat, $0.lng)) }
        if let me, let mine { drawMe(ctx, size, px(mine), me.acc * scale) }

        // 북쪽 표시와 거리 막대
        ctx.draw(note(ctx, "북 ↑"), at: CGPoint(x: size.width - 12, y: 10), anchor: .topTrailing)
        let want = size.width * 0.25 / scale
        let bar = [20.0, 50, 100, 200, 500, 1000, 2000].last { $0 <= want } ?? 20
        var line = Path()
        line.move(to: CGPoint(x: 12, y: size.height - 14))
        line.addLine(to: CGPoint(x: 12 + bar * scale, y: size.height - 14))
        ctx.stroke(line, with: .color(Ink.soft), lineWidth: 2)
        ctx.draw(note(ctx, bar >= 1000 ? "\(Int(bar / 1000))km" : "\(Int(bar))m"), at: CGPoint(x: 12, y: size.height - 18), anchor: .bottomLeading)
    }

    private func note(_ ctx: GraphicsContext, _ s: String) -> GraphicsContext.ResolvedText {
        ctx.resolve(Text(s).font(.system(size: 11)).foregroundColor(Ink.soft))
    }

    /// 지점 점과 이름. 이름이 겹치면 아래로 민다 (타워와 게이트는 같은 자리다)
    private func names(_ ctx: GraphicsContext, _ size: CGSize, _ at: (Spot) -> CGPoint) {
        let view = CGRect(origin: .zero, size: size)
        var used: [CGRect] = []
        for g in spots {
            let c = at(g)
            guard view.insetBy(dx: -40, dy: -40).contains(c) else { continue }
            ctx.fill(circle(c, 7), with: .color(Ink.bg))
            ctx.fill(circle(c, 5), with: .color(Ink.of(g.kind)))
            let t = ctx.resolve(Text("\(g.kind.emoji) \(g.name)").font(.system(size: 12, weight: .semibold)).foregroundColor(Ink.text))
            let z = t.measure(in: size)
            let x = max(4, min(c.x + 9, size.width - z.width - 4))
            let y = min(max(c.y - z.height / 2, 4), size.height - z.height - 4)
            var r = CGRect(x: x, y: y, width: z.width, height: z.height)
            while let hit = used.first(where: { $0.intersects(r) }), hit.maxY + z.height + 1 < size.height { r.origin.y = hit.maxY + 1 }
            used.append(r)
            ctx.draw(t, in: r)
        }
    }

    private func drawMe(_ ctx: GraphicsContext, _ size: CGSize, _ c: CGPoint, _ acc: Double) {
        guard CGRect(origin: .zero, size: size).contains(c) else {
            ctx.draw(note(ctx, "📍 내 위치는 이 그림 밖이에요"), at: CGPoint(x: 12, y: 10), anchor: .topLeading)
            return
        }
        let blue = Color(hex: 0x4FC3F7)
        if acc > 6 { ctx.fill(circle(c, acc), with: .color(blue.opacity(0.18))) }
        ctx.fill(circle(c, 7), with: .color(.white))
        ctx.fill(circle(c, 5), with: .color(blue))
    }
}
