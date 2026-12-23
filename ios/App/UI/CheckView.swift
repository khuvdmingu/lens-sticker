import AVFoundation
import SwiftUI

/// 덮임 확인 화면. 카메라 화면은 띄우지 않는다 (밝기 숫자만 잰다, 저장 없음)
struct CheckView: View {
    @Environment(\.dismiss) private var dismiss
    @StateObject private var c = CoverChecker()
    @State private var cam = AVCaptureDevice.authorizationStatus(for: .video)
    @State private var details = false

    var body: some View {
        ScrollView {
            VStack(spacing: 12) {
                if cam == .authorized {
                    status
                    if !c.rows.isEmpty { rows }
                    buttons
                } else {
                    permission
                }
                Text("카메라 화면은 띄우지도 저장하지도 않아요. 밝기 숫자만 잠깐 재요. 불이 켜진 밝은 곳에서, 게이트를 지나기 전에 해 주세요.").meta(Ink.faint).wide()
            }
            .padding(16)
            .page()
        }
        .background(Ink.bg)
        .navigationTitle("덮임 확인")
        .navigationBarTitleDisplayMode(.inline)
        .onAppear { c.startSensors() }
        .onDisappear { c.stopSensors() }
    }

    private var permission: some View {
        Card {
            Text("카메라 권한이 필요해요").title()
            gap(8)
            Text("스티커가 렌즈를 덮었는지 밝기만 재요. 카메라 화면을 띄우지도, 저장하지도 않아요.").soft().wide()
            gap(16)
            Button(cam == .notDetermined ? "허용" : "설정 열기") {
                if cam == .notDetermined {
                    AVCaptureDevice.requestAccess(for: .video) { _ in
                        DispatchQueue.main.async { cam = AVCaptureDevice.authorizationStatus(for: .video) }
                    }
                } else {
                    Ready.openSettings()
                }
            }
            .buttonStyle(Pill(tone: .primary))
        }
    }

    private var status: some View {
        let h = headline
        return Card {
            Text(h.title).title(h.color).wide()
            gap(8)
            Text(h.body).soft().wide()
            if c.ask == nil { gap(16) }
            if c.ask != nil {
                EmptyView()
            } else if c.phase == .running {
                Text("돌린 각도 \(Int(c.rotDeg))도 / \(Int(CoverRules.rotGoal))도").meta()
                gap(8)
                Bar(value: c.rotDeg / CoverRules.rotGoal, color: Ink.primary)
                gap(12)
                Text("카메라에 들어오는 빛").meta()
                gap(8)
                Bar(value: Double(c.light) / 160, color: Ink.soft)
            } else {
                let up = c.upDeg >= CoverRules.upMin
                HStack(spacing: 8) {
                    Dot(color: up ? Ink.good : Ink.warn)
                    Text(up ? "폰을 세워 들었어요" : "폰이 눕혀져 있어요").meta()
                }
            }
        }
    }

    private var rows: some View {
        Card {
            ForEach(c.rows) { r in
                HStack(spacing: 12) {
                    Dot(color: color(r.verdict), size: 10)
                    Text(r.label).label()
                    Spacer()
                    Text(r.verdict.word).label(color(r.verdict))
                }
                .padding(.vertical, 6)
                if details, let st = r.stats { Text(st.line).meta().wide().padding(.bottom, 4) }
            }
            if c.phase == .done {
                Button(details ? "숫자 숨기기" : "숫자 보기") { details.toggle() }.buttonStyle(LinkStyle(color: Ink.soft))
            }
        }
    }

    @ViewBuilder
    private var buttons: some View {
        switch c.phase {
        case .ready:
            Button("시작") { c.start() }.buttonStyle(Pill(tone: .primary))
        case .running:
            Button("그만하기") { c.cancel() }.buttonStyle(Pill(tone: .ghost))
        case .done:
            if c.outcome == .covered {
                Button("끝내기") { dismiss() }.buttonStyle(Pill(tone: .primary))
                Button("다시 하기") { c.start() }.buttonStyle(Pill(tone: .ghost))
            } else {
                Button("다시 하기") { c.start() }.buttonStyle(Pill(tone: .primary))
                Button("그래도 붙였어요") {
                    Sticker.markOn("확인 화면에서 직접 '붙였어요'")
                    dismiss()
                }
                .buttonStyle(Pill())
            }
        }
    }

    private var headline: (title: String, body: String, color: Color) {
        switch c.phase {
        case .ready:
            return ("스티커를 붙였으면 폰을 세워 들어 주세요", c.twice
                ? "접는 아이폰은 앞 카메라가 화면마다 하나씩 있어서 접은 채로 한 번, 펼친 채로 한 번 봐요. 접은 채로 시작하면 더 편해요."
                : "시작하면 뒤 카메라부터 하나씩 열어요. 그동안 폰을 천천히 좌우로 돌려 주세요.", Ink.text)
        case .running:
            switch c.ask {
            case .open: return ("이제 아이폰을 펼쳐 주세요", "안쪽 앞 카메라가 남았어요. 펼치면 저절로 이어서 봐요.", Ink.text)
            case .closed: return ("이제 아이폰을 접어 주세요", "바깥 앞 카메라가 남았어요. 접고 바깥 화면에서 이 앱을 열면 저절로 이어서 봐요.", Ink.text)
            case nil: break
            }
            let now = c.rows.indices.contains(c.current) ? c.rows[c.current].label : "카메라"
            return ("천천히 좌우로 돌려 주세요", "\(now) 보는 중이에요. 돌렸는데 화면이 그대로면 덮인 거예요.", Ink.text)
        case .done:
            break
        }
        switch c.outcome {
        case .covered:
            return ("모두 잘 덮였어요", "붙음으로 바꿨어요. 오늘 알림도 지웠어요.", Ink.good)
        case .open:
            let open = c.rows.filter { $0.verdict == .open }.map(\.label).joined(separator: ", ")
            return ("보이는 카메라가 있어요", "\(open): 렌즈 위에 스티커를 다시 꼭 눌러 붙이고 다시 해 주세요.", Ink.danger)
        case .noCamera:
            return ("카메라를 열 수 없어요", "다른 앱이 카메라를 쓰고 있지 않은지 봐 주세요.", Ink.warn)
        default:
            return ("잘 모르겠어요", "밝은 곳에서 폰을 세워 들고, 조금 더 크게 돌려 주세요.", Ink.warn)
        }
    }

    private func color(_ v: Cover) -> Color {
        switch v {
        case .wait: return Ink.faint
        case .looking: return Ink.primary
        case .covered: return Ink.good
        case .open: return Ink.danger
        case .unsure: return Ink.warn
        }
    }
}
