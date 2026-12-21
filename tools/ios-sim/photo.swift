// 가상 아이폰 시험용: 이 맥에서 '아이폰 카메라로 찍은 것처럼' 표시가 든 사진을 만든다.
//   swift photo.swift <만들 파일> <제조사> <렌즈 이름>
import CoreGraphics
import Foundation
import ImageIO
import UniformTypeIdentifiers

let a = CommandLine.arguments
let w = 640, h = 480
let ctx = CGContext(data: nil, width: w, height: h, bitsPerComponent: 8, bytesPerRow: 0, space: CGColorSpace(name: CGColorSpace.sRGB)!, bitmapInfo: CGImageAlphaInfo.noneSkipLast.rawValue)!
for i in 0..<16 {
    ctx.setFillColor(red: CGFloat(i % 4) / 3, green: CGFloat(i / 4) / 3, blue: 0.5, alpha: 1)
    ctx.fill(CGRect(x: i % 4 * w / 4, y: i / 4 * h / 4, width: w / 4, height: h / 4))
}
let f = DateFormatter()
f.dateFormat = "yyyy:MM:dd HH:mm:ss"
let now = f.string(from: Date())
let props: [CFString: Any] = [
    kCGImagePropertyTIFFDictionary: [kCGImagePropertyTIFFMake: a[2], kCGImagePropertyTIFFModel: "iPhone", kCGImagePropertyTIFFDateTime: now],
    kCGImagePropertyExifDictionary: [kCGImagePropertyExifLensModel: a[3], kCGImagePropertyExifDateTimeOriginal: now],
]
let dst = CGImageDestinationCreateWithURL(URL(fileURLWithPath: a[1]) as CFURL, UTType.jpeg.identifier as CFString, 1, nil)!
CGImageDestinationAddImage(dst, ctx.makeImage()!, props as CFDictionary)
exit(CGImageDestinationFinalize(dst) ? 0 : 1)
