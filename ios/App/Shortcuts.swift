import AppIntents

/// 단축어 앱에서 쓰는 동작. '카메라를 닫을 때' 자동화에 걸면 찍자마자 뗀 걸 알아챈다
struct CheckPhotosIntent: AppIntent {
    static var title: LocalizedStringResource = "찍은 사진 확인"
    static var description = IntentDescription("카메라로 새로 찍은 사진이 있으면 스티커를 뗀 걸로 바꿔요.")

    @MainActor
    func perform() async throws -> some IntentResult {
        // 카메라를 막 닫았으면 사진이 아직 저장되는 중일 수 있다
        try? await Task.sleep(nanoseconds: 2_000_000_000)
        await PhotoScanner.shared.scan()
        RouteWatcher.shared.poke()
        return .result()
    }
}

struct StuckIntent: AppIntent {
    static var title: LocalizedStringResource = "스티커 붙였어요"
    static var description = IntentDescription("붙음으로 바꾸고 남은 알림과 위치 보기를 모두 꺼요.")

    @MainActor
    func perform() async throws -> some IntentResult {
        Sticker.markOn("단축어에서 '붙였어요'")
        return .result()
    }
}

struct LensShortcuts: AppShortcutsProvider {
    static var appShortcuts: [AppShortcut] {
        AppShortcut(intent: StuckIntent(), phrases: ["\(.applicationName) 붙였어요"], shortTitle: "붙였어요", systemImageName: "checkmark.circle")
        AppShortcut(intent: CheckPhotosIntent(), phrases: ["\(.applicationName) 사진 확인"], shortTitle: "찍은 사진 확인", systemImageName: "photo")
    }
}
