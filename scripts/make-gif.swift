// Turns a screen recording into a small looping GIF, with macOS's own frameworks
// (no ffmpeg needed).
//
//   swift scripts/make-gif.swift in.mp4 out.gif [width=720] [fps=10] [start=0] [end=video end]
//
// Record on the TV first, e.g.:
//   adb shell screenrecord --size 1280x720 --bit-rate 4000000 --time-limit 20 /sdcard/k.mp4
//   adb pull /sdcard/k.mp4
import AVFoundation
import Foundation
import ImageIO
import UniformTypeIdentifiers

let args = CommandLine.arguments
guard args.count >= 3 else {
    FileHandle.standardError.write("usage: make-gif.swift in.mp4 out.gif [width] [fps] [start] [end]\n".data(using: .utf8)!)
    exit(2)
}
let input = URL(fileURLWithPath: args[1])
let output = URL(fileURLWithPath: args[2])
let width = args.count > 3 ? Double(args[3]) ?? 720 : 720
let fps = args.count > 4 ? Double(args[4]) ?? 10 : 10

let asset = AVURLAsset(url: input)
let duration = CMTimeGetSeconds(asset.duration)
let start = args.count > 5 ? Double(args[5]) ?? 0 : 0
let end = min(args.count > 6 ? Double(args[6]) ?? duration : duration, duration)

let generator = AVAssetImageGenerator(asset: asset)
generator.appliesPreferredTrackTransform = true
generator.requestedTimeToleranceBefore = .zero
generator.requestedTimeToleranceAfter = .zero
generator.maximumSize = CGSize(width: width, height: width)

let count = max(1, Int((end - start) * fps))
guard let dest = CGImageDestinationCreateWithURL(output as CFURL, UTType.gif.identifier as CFString, count, nil) else {
    fatalError("can't write \(output.path)")
}
CGImageDestinationSetProperties(dest, [kCGImagePropertyGIFDictionary: [kCGImagePropertyGIFLoopCount: 0]] as CFDictionary)
let frameProps = [kCGImagePropertyGIFDictionary: [kCGImagePropertyGIFDelayTime: 1.0 / fps]] as CFDictionary

// screenrecord only writes a frame when the screen changes, so some times have
// no frame: show the last one again there, to keep the timing.
var last: CGImage?
for i in 0..<count {
    let t = CMTime(seconds: start + Double(i) / fps, preferredTimescale: 600)
    guard let image = (try? generator.copyCGImage(at: t, actualTime: nil)) ?? last else { continue }
    last = image
    CGImageDestinationAddImage(dest, image, frameProps)
}
guard CGImageDestinationFinalize(dest) else { fatalError("couldn't finish \(output.path)") }
let size = (try? FileManager.default.attributesOfItem(atPath: output.path)[.size] as? Int) ?? 0
print("\(output.lastPathComponent): \(count) frames, \(size / 1024) KB")
