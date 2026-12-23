import Foundation

/// 설치할 때 앱과 위젯에 하나씩 붙는 설치 정보. 가상 아이폰에는 없다
enum Profile {
    static let baseGroup = "group.com.khuvdmingu.lenssticker"

    private static let info: [String: Any]? = {
        guard let u = Bundle.main.url(forResource: "embedded", withExtension: "mobileprovision"), let d = try? Data(contentsOf: u),
              let a = d.range(of: Data("<?xml".utf8)), let b = d.range(of: Data("</plist>".utf8)) else { return nil }
        return try? PropertyListSerialization.propertyList(from: d[a.lowerBound..<b.upperBound], format: nil) as? [String: Any]
    }()

    /// 무료 계정이면 설치하고 7일 뒤
    static var expires: Date? { info?["ExpirationDate"] as? Date }

    /// 앱과 위젯이 함께 쓰는 칸의 이름. iloader 는 뒤에 팀 번호를 붙이므로 정해 둔 이름을 쓰지 않고 읽는다
    static var group: String {
        let all = (info?["Entitlements"] as? [String: Any])?["com.apple.security.application-groups"] as? [String] ?? []
        return all.first { $0.hasPrefix(baseGroup) } ?? all.first ?? baseGroup
    }
}
