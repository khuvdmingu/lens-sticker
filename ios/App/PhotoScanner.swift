import AVFoundation
import ImageIO
import Photos
import UIKit

/// 마지막으로 본 뒤 새로 찍은 사진과 영상을 보고, 이 아이폰 카메라로 찍은 것이 있으면 뗌으로 바꾼다.
/// 아이폰은 앱이 꺼져 있으면 새 사진이 생긴 걸 알려 주지 않는다. 그래서 앱을 열 때, 회사 가는 길에 깨어날 때,
/// 단축어 자동화('카메라를 닫을 때')에서 부를 때 본다. 사진을 iCloud 에서 받아 오지 않는다 (인터넷을 쓰지 않음).
final class PhotoScanner: NSObject, PHPhotoLibraryChangeObserver {
    static let shared = PhotoScanner()

    enum Access { case full, limited, none, unknown

        var text: String {
            switch self {
            case .full: return "전체 접근 허용"
            case .limited: return "선택한 사진만 (새 사진을 못 봐요)"
            case .none: return "허용 안 됨"
            case .unknown: return "아직 안 물어봤어요"
            }
        }
    }

    /// 한 번에 이만큼까지만 연다 (지점에서 깨어나면 시간이 짧다)
    private static let lookMax = 40
    private var running: Task<Void, Never>?
    private var watching = false

    var access: Access {
        switch PHPhotoLibrary.authorizationStatus(for: .readWrite) {
        case .authorized: return .full
        case .limited: return .limited
        case .notDetermined: return .unknown
        default: return .none
        }
    }

    func begin() {
        // 처음 켰을 때는 지금부터 찍는 사진만 본다
        if Store.shared.snap.photoSince == nil { Store.shared.edit { $0.photoSince = Date() } }
        if access == .full && !watching {
            watching = true
            PHPhotoLibrary.shared().register(self)
        }
    }

    /// 앱이 켜져 있는 동안에는 새 사진이 들어오면 바로 온다
    func photoLibraryDidChange(_ change: PHChange) {
        Task { @MainActor in
            await scan()
            RouteWatcher.shared.poke()
        }
    }

    /// 여러 곳에서 불러도 한 번에 하나만 돈다
    @MainActor
    func scan() async {
        if let r = running { return await r.value }
        let t = Task { @MainActor in await scanOnce() }
        running = t
        await t.value
        running = nil
    }

    @MainActor
    private func scanOnce() async {
        let s = Store.shared.snap
        guard access == .full || access == .limited, let since = s.photoSince, !(s.armed && s.front && s.back) else { return }
        var front = false, back = false, first: (at: Date, what: String)?, newest = since, black = 0
        for a in fetch(after: since, Self.lookMax) {
            guard let at = a.creationDate else { continue }
            newest = max(newest, at)
            // 앞뒤를 다 알았으면 더 열어 볼 필요가 없다
            if front && back { break }
            let f = await facts(a)
            if f.dark { black += 1 }
            guard let side = PhotoRules.judge(f).side else { continue }
            front = front || side != .back
            back = back || side != .front
            if first == nil || at < first!.at { first = (at, f.video ? "영상" : "사진") }
        }
        // 보는 사이에 '붙였어요'를 눌렀으면 그쪽이 맞다
        guard Store.shared.snap.photoSince == since else { return }
        if newest > since { Store.shared.edit { $0.photoSince = newest } }
        if black > 0 { Store.shared.log("까만 사진 \(black)장은 넘겼어요 (스티커를 붙인 채 찍힌 것 같아요)") }
        guard let first else { return }
        let sides = Rules.sidesText(front, back)
        if Sticker.markOff(first.what, front: front, back: back, at: first.at) {
            Store.shared.log("📸 \(first.what)을 보고 뗀 걸로 알았어요 (\(sides))")
            if UIApplication.shared.applicationState != .active {
                Reminder.shared.armedNote("\(Rules.whenText(first.at)) \(first.what)을 보고 알았어요 (\(sides))")
            }
        }
    }

    /// 사진 감지 점검: 최근 사진을 어떻게 판정하는지 보여 준다 (상태는 바꾸지 않는다)
    @MainActor
    func diagnose(_ n: Int = 6) async -> [String] {
        guard access == .full || access == .limited else { return ["사진 접근: \(access.text)"] }
        var out: [String] = []
        for a in fetch(after: nil, n) {
            let f = await facts(a), v = PhotoRules.judge(f)
            out.append("\(v.side != nil ? "✅" : "⏭") \(a.creationDate.map(Rules.shortText) ?? "?") \(f.video ? "영상" : "사진"): \(v.why)")
        }
        return out.isEmpty ? ["최근 사진이 없어요"] : out
    }

    /// 최근 것부터
    private func fetch(after: Date?, _ limit: Int) -> [PHAsset] {
        let o = PHFetchOptions()
        o.sortDescriptors = [NSSortDescriptor(key: "creationDate", ascending: false)]
        if let after { o.predicate = NSPredicate(format: "creationDate > %@", after as NSDate) }
        o.fetchLimit = limit
        var out: [PHAsset] = []
        PHAsset.fetchAssets(with: o).enumerateObjects { a, _, _ in out.append(a) }
        return out
    }

    // MARK: 사진 한 장 읽기

    private func facts(_ a: PHAsset) async -> PhotoFacts {
        var f = PhotoFacts()
        f.video = a.mediaType == .video
        f.screenshot = a.mediaSubtypes.contains(.photoScreenshot)
        f.mine = a.sourceType.contains(.typeUserLibrary)
        f.filename = PHAssetResource.assetResources(for: a).first?.originalFilename ?? ""
        f.cameraKind = !a.mediaSubtypes.isDisjoint(with: [.photoLive, .photoPanorama, .photoDepthEffect, .videoHighFrameRate, .videoTimelapse, .videoCinematic])
        // 뻔히 아닌 것은 열어 보지 않는다
        if f.screenshot || !f.mine { return f }
        if f.video { await readVideo(a, &f) } else { await readImage(a, &f) }
        if PhotoRules.judge(f).side != nil { f.dark = await isDark(a) }
        return f
    }

    private func readImage(_ a: PHAsset, _ f: inout PhotoFacts) async {
        let o = PHImageRequestOptions()
        o.isNetworkAccessAllowed = false
        o.version = .original
        o.deliveryMode = .highQualityFormat
        let data: Data? = await withCheckedContinuation { c in
            PHImageManager.default().requestImageDataAndOrientation(for: a, options: o) { d, _, _, _ in c.resume(returning: d) }
        }
        guard let data, let src = CGImageSourceCreateWithData(data as CFData, nil),
              let p = CGImageSourceCopyPropertiesAtIndex(src, 0, nil) as? [CFString: Any] else { return }
        f.readable = true
        f.make = (p[kCGImagePropertyTIFFDictionary] as? [CFString: Any])?[kCGImagePropertyTIFFMake] as? String ?? ""
        f.lens = (p[kCGImagePropertyExifDictionary] as? [CFString: Any])?[kCGImagePropertyExifLensModel] as? String ?? ""
    }

    private func readVideo(_ a: PHAsset, _ f: inout PhotoFacts) async {
        let o = PHVideoRequestOptions()
        o.isNetworkAccessAllowed = false
        o.version = .original
        let asset: AVAsset? = await withCheckedContinuation { c in
            PHImageManager.default().requestAVAsset(forVideo: a, options: o) { v, _, _ in c.resume(returning: v) }
        }
        guard let asset, let items = try? await asset.load(.metadata) else { return }
        f.readable = true
        for id in [AVMetadataIdentifier.quickTimeMetadataMake, .commonIdentifierMake] {
            guard let item = AVMetadataItem.metadataItems(from: items, filteredByIdentifier: id).first else { continue }
            f.make = ((try? await item.load(.stringValue)) ?? nil) ?? ""
            if !f.make.isEmpty { break }
        }
    }

    private func isDark(_ a: PHAsset) async -> Bool {
        let o = PHImageRequestOptions()
        o.isNetworkAccessAllowed = false
        o.deliveryMode = .fastFormat
        let img: UIImage? = await withCheckedContinuation { c in
            PHImageManager.default().requestImage(for: a, targetSize: CGSize(width: 96, height: 96), contentMode: .aspectFill, options: o) { i, _ in c.resume(returning: i) }
        }
        guard let cg = img?.cgImage else { return false }
        let w = 64, h = 48
        var px = [UInt8](repeating: 0, count: w * h)
        let drawn = px.withUnsafeMutableBytes { b -> Bool in
            guard let ctx = CGContext(data: b.baseAddress, width: w, height: h, bitsPerComponent: 8, bytesPerRow: w,
                                      space: CGColorSpaceCreateDeviceGray(), bitmapInfo: CGImageAlphaInfo.none.rawValue) else { return false }
            ctx.draw(cg, in: CGRect(x: 0, y: 0, width: w, height: h))
            return true
        }
        return drawn && LumaGrid(px, rowBytes: w, width: w, height: h, gw: 16, gh: 12).black
    }
}
