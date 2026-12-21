import Vision
import AppKit
let url = URL(fileURLWithPath: CommandLine.arguments[1])
guard let img = NSImage(contentsOf: url), let cg = img.cgImage(forProposedRect: nil, context: nil, hints: nil) else { exit(1) }
let req = VNRecognizeTextRequest()
req.recognitionLevel = .accurate
req.recognitionLanguages = ["sk-SK", "cs-CZ", "en-US"]
req.usesLanguageCorrection = false
try VNImageRequestHandler(cgImage: cg).perform([req])
let W = Double(cg.width), H = Double(cg.height)
for o in req.results ?? [] {
  guard let c = o.topCandidates(1).first else { continue }
  let b = o.boundingBox
  print(String(format: "%d\t%d\t%d\t%d\t%.2f\t", Int(b.minX*W), Int((1-b.maxY)*H), Int(b.maxX*W), Int((1-b.minY)*H), c.confidence) + c.string)
}
