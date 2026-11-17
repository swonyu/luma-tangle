#!/usr/bin/env python3
"""Generate Luma Tangle's original, procedural icon. macOS + Xcode, no packages."""
from pathlib import Path
import json
import subprocess
import tempfile

ROOT = Path(__file__).resolve().parents[1]
ASSETS = ROOT / "App" / "Assets.xcassets"
OUT = ROOT / "Release" / "Assets"
OUT.mkdir(parents=True, exist_ok=True)
ICON = ASSETS / "AppIcon.appiconset"
ICON.mkdir(parents=True, exist_ok=True)

# Coordinates are authored on a 1024-unit canvas. The icon has an opaque square
# canvas: iOS supplies its own corner mask. Paths are drawn by Core Graphics.
SWIFT = r'''
import CoreGraphics
import ImageIO
import Foundation

let output = CommandLine.arguments[1]
let size = 1024
let space = CGColorSpaceCreateDeviceRGB()
let c = CGContext(data:nil,width:size,height:size,bitsPerComponent:8,
    bytesPerRow:size*4,space:space,bitmapInfo:CGImageAlphaInfo.noneSkipLast.rawValue)!
c.setAllowsAntialiasing(true)
c.translateBy(x: 0, y: 1024)
c.scaleBy(x: 1, y: -1)
func color(_ r: CGFloat, _ g: CGFloat, _ b: CGFloat, _ a: CGFloat = 1) -> CGColor {
    CGColor(colorSpace: space, components: [r,g,b,a])!
}
let gradient = CGGradient(colorsSpace: space,
    colors: [color(0.105,0.087,0.198), color(0.035,0.047,0.100)] as CFArray,
    locations: [0,1])!
c.setFillColor(color(0.035,0.047,0.100)); c.fill(CGRect(x:0,y:0,width:1024,height:1024))
c.drawLinearGradient(gradient, start: CGPoint(x: 100,y: 0), end: CGPoint(x: 850,y:1024),
    options: [.drawsBeforeStartLocation,.drawsAfterEndLocation])
let halo = CGGradient(colorsSpace: space,
    colors: [color(0.38,0.26,0.65,0.23),color(0.09,0.08,0.17,0)] as CFArray,
    locations: [0,1])!
c.drawRadialGradient(halo, startCenter: CGPoint(x: 530,y:420), startRadius: 15,
    endCenter: CGPoint(x:530,y:420), endRadius: 660,
    options: [.drawsBeforeStartLocation,.drawsAfterEndLocation])
func rounded(_ x:CGFloat,_ y:CGFloat,_ w:CGFloat,_ h:CGFloat,_ r:CGFloat) -> CGPath {
    CGPath(roundedRect:CGRect(x:x,y:y,width:w,height:h),cornerWidth:r,cornerHeight:r,transform:nil)
}
// Frosted optical cells: generous relief, no tiny lettering or stock symbols.
for (x,y) in [(CGFloat(190),CGFloat(190)),(CGFloat(538),CGFloat(190)),
              (CGFloat(190),CGFloat(538)),(CGFloat(538),CGFloat(538))] {
    let tile = rounded(x,y,296,296,64)
    c.setFillColor(color(0.37,0.32,0.55,0.14)); c.addPath(tile); c.fillPath()
    c.setStrokeColor(color(0.65,0.57,0.83,0.27)); c.setLineWidth(2)
    c.addPath(tile); c.strokePath()
    c.setStrokeColor(color(0.71,0.65,0.90,0.10)); c.setLineWidth(5)
    c.move(to:CGPoint(x:x+72,y:y+3)); c.addLine(to:CGPoint(x:x+224,y:y+3)); c.strokePath()
}
let route = CGMutablePath()
route.move(to:CGPoint(x:338,y:768))
route.addLine(to:CGPoint(x:338,y:420))
route.addQuadCurve(to:CGPoint(x:420,y:338),control:CGPoint(x:338,y:338))
route.addLine(to:CGPoint(x:604,y:338))
route.addQuadCurve(to:CGPoint(x:686,y:420),control:CGPoint(x:686,y:338))
route.addLine(to:CGPoint(x:686,y:686))
// A route folded back across the field makes a legible inverted-U silhouette.
func stroke(_ path:CGPath,_ width:CGFloat,_ ink:CGColor,_ blur:CGFloat=0) {
    c.saveGState(); c.setLineCap(.round); c.setLineJoin(.round)
    c.setLineWidth(width); c.setStrokeColor(ink)
    if blur > 0 { c.setShadow(offset:.zero,blur:blur,color:ink) }
    c.addPath(path); c.strokePath(); c.restoreGState()
}
stroke(route, 42, color(0.24,0.88,0.75,0.16), 48)
stroke(route, 21, color(0.40,0.98,0.84), 15)
stroke(route, 7, color(0.85,1.0,0.94))
// Source and destination have distinct silhouettes as in the game.
c.setFillColor(color(0.56,1.0,0.86)); c.fillEllipse(in:CGRect(x:318,y:748,width:40,height:40))
c.setStrokeColor(color(0.54,1.0,0.87,0.4)); c.setLineWidth(3)
c.strokeEllipse(in:CGRect(x:300,y:730,width:76,height:76))
c.setFillColor(color(0.11,0.13,0.22)); c.fillEllipse(in:CGRect(x:652,y:652,width:68,height:68))
c.setStrokeColor(color(0.62,0.55,1.0)); c.setLineWidth(9)
c.strokeEllipse(in:CGRect(x:654,y:654,width:64,height:64))
c.setFillColor(color(0.81,0.75,1.0)); c.fillEllipse(in:CGRect(x:676,y:676,width:20,height:20))
// Four-point pearl spark. Its concave sides are our original shared visual mark.
let star = CGMutablePath()
star.move(to:CGPoint(x:512,y:255))
star.addCurve(to:CGPoint(x:590,y:338),control1:CGPoint(x:527,y:317),control2:CGPoint(x:534,y:323))
star.addCurve(to:CGPoint(x:512,y:421),control1:CGPoint(x:534,y:353),control2:CGPoint(x:527,y:359))
star.addCurve(to:CGPoint(x:434,y:338),control1:CGPoint(x:497,y:359),control2:CGPoint(x:490,y:353))
star.addCurve(to:CGPoint(x:512,y:255),control1:CGPoint(x:490,y:323),control2:CGPoint(x:497,y:317))
star.closeSubpath()
c.saveGState(); c.setShadow(offset:.zero,blur:40,color:color(1,0.84,0.52,0.64))
c.setFillColor(color(1,0.90,0.67)); c.addPath(star); c.fillPath(); c.restoreGState()
// Warm-white inner gleam remains clear at Springboard sizes.
c.setFillColor(color(1,0.98,0.90)); c.fillEllipse(in:CGRect(x:505,y:331,width:14,height:14))
let destination = CGImageDestinationCreateWithURL(URL(fileURLWithPath:output) as CFURL,
    "public.png" as CFString,1,nil)!
CGImageDestinationAddImage(destination,c.makeImage()!,nil)
if !CGImageDestinationFinalize(destination) { fatalError("PNG encoding failed") }
'''

with tempfile.TemporaryDirectory(prefix="lumatangle-assets-") as tmp:
    source = Path(tmp) / "Icon.swift"
    source.write_text(SWIFT)
    subprocess.run(["xcrun", "swift", "-module-cache-path", str(Path(tmp) / "cache"),
                    str(source), str(OUT / "icon-master.png")], check=True)
(ICON / "AppIcon.png").write_bytes((OUT / "icon-master.png").read_bytes())
(ICON / "Contents.json").write_text(json.dumps({"images":[{
    "filename":"AppIcon.png", "idiom":"universal", "platform":"ios", "size":"1024x1024"
}],"info":{"author":"xcode","version":1}}, indent=2) + "\n")
(ASSETS / "Contents.json").write_text(json.dumps({"info":{"author":"xcode","version":1}}, indent=2) + "\n")

SVG = '''<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 1024 1024">
  <title>Luma Tangle original optical path mark</title>
  <defs><linearGradient id="bg" x2="1" y2="1"><stop stop-color="#1b1632"/><stop offset="1" stop-color="#090c1a"/></linearGradient></defs>
  <rect width="1024" height="1024" fill="url(#bg)"/>
  <g fill="#5e528c" fill-opacity=".14" stroke="#a692d4" stroke-opacity=".27" stroke-width="2">
    <rect x="190" y="190" width="296" height="296" rx="64"/>
    <rect x="538" y="190" width="296" height="296" rx="64"/>
    <rect x="190" y="538" width="296" height="296" rx="64"/>
    <rect x="538" y="538" width="296" height="296" rx="64"/>
  </g>
  <path d="M338 768V420Q338 338 420 338H604Q686 338 686 420V686" fill="none" stroke="#66fad6" stroke-width="21" stroke-linecap="round"/>
  <path d="M338 768V420Q338 338 420 338H604Q686 338 686 420V686" fill="none" stroke="#d9ffef" stroke-width="7" stroke-linecap="round"/>
  <circle cx="338" cy="768" r="38" fill="none" stroke="#8affde" stroke-width="3" stroke-opacity=".4"/>
  <circle cx="338" cy="768" r="20" fill="#8fffdc"/>
  <circle cx="686" cy="686" r="32" fill="#1c2138" stroke="#9e8cff" stroke-width="9"/>
  <circle cx="686" cy="686" r="10" fill="#cfbfff"/>
  <path d="M512 255C527 317 534 323 590 338C534 353 527 359 512 421C497 359 490 353 434 338C490 323 497 317 512 255Z" fill="#ffe6ab"/>
</svg>\n'''
(OUT / "brandmark.svg").write_text(SVG)
print("Created original opaque 1024px icon and vector brand mark.")
