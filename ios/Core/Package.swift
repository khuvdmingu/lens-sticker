// swift-tools-version:5.7
// 시간, 장소, 판정 규칙만 따로 시험하는 꾸러미. 앱은 같은 소스 파일을 직접 넣어 컴파일한다.
// 안드로이드의 data/Plan.kt, Rules.kt 와 같은 규칙이다. 한쪽을 고치면 다른 쪽과 시험도 같이 고친다.
import PackageDescription

let package = Package(
    name: "LensCore",
    targets: [
        .target(name: "LensCore"),
        .testTarget(name: "LensCoreTests", dependencies: ["LensCore"]),
    ]
)
