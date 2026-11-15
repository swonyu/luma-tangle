import SwiftUI

enum Palette {
    static let ink = Color(red: 0.035, green: 0.042, blue: 0.095)
    static let panel = Color(red: 0.085, green: 0.092, blue: 0.16)
    static let mint = Color(red: 0.56, green: 0.98, blue: 0.83)
    static let lavender = Color(red: 0.75, green: 0.69, blue: 1)
    static let cream = Color(red: 1, green: 0.87, blue: 0.59)
    static let muted = Color(red: 0.80, green: 0.82, blue: 0.90)
    static let chapters = ["First light", "Branches", "Cross currents", "In harmony"]
    static let chapterNotes = ["Find the quiet way through.", "One light. More than one path.", "Paths meet, then carry on.", "Separate pieces. A shared rhythm."]
}

struct NightSky: View {
    var body: some View {
        GeometryReader { proxy in
            ZStack {
                Palette.ink
                RadialGradient(colors: [Palette.lavender.opacity(0.13), .clear], center: .init(x: 0.8, y: 0.1), startRadius: 0, endRadius: proxy.size.height * 0.65)
                RadialGradient(colors: [Palette.mint.opacity(0.055), .clear], center: .init(x: 0.1, y: 0.7), startRadius: 0, endRadius: proxy.size.width)
                Canvas { context, size in
                    for index in 0..<48 {
                        let x = CGFloat((index * 73 + 17) % 997) / 997 * size.width
                        let y = CGFloat((index * 137 + 53) % 991) / 991 * size.height
                        let diameter: CGFloat = index % 7 == 0 ? 2 : 1
                        context.fill(Path(ellipseIn: CGRect(x: x, y: y, width: diameter, height: diameter)), with: .color(.white.opacity(index % 3 == 0 ? 0.3 : 0.12)))
                    }
                }
            }
        }.ignoresSafeArea().accessibilityHidden(true)
    }
}

struct SoftButton: ButtonStyle {
    var prominent = false
    func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .font(.system(.body, design: .rounded, weight: .semibold))
            .padding(.horizontal, 18).padding(.vertical, 15)
            .frame(minHeight: 48)
            .foregroundStyle(prominent ? Palette.ink : .white)
            .background(prominent ? Palette.mint : Palette.panel, in: RoundedRectangle(cornerRadius: 18))
            .overlay(RoundedRectangle(cornerRadius: 18).strokeBorder(.white.opacity(prominent ? 0 : 0.1)))
            .opacity(configuration.isPressed ? 0.65 : 1)
    }
}

struct SmallControl: View {
    let symbol: String
    let label: String
    var action: () -> Void
    var body: some View {
        Button(action: action) {
            Image(systemName: symbol).font(.system(size: 18, weight: .medium))
                .frame(width: 48, height: 48)
                .background(.white.opacity(0.055), in: Circle())
                .overlay(Circle().strokeBorder(.white.opacity(0.09)))
        }.buttonStyle(.plain).foregroundStyle(.white).accessibilityLabel(label)
    }
}

struct LoomMark: View {
    var body: some View {
        Canvas { context, size in
            let s = min(size.width, size.height)
            let origin = CGPoint(x: (size.width - s) / 2, y: (size.height - s) / 2)
            for row in 0..<3 {
                for col in 0..<3 {
                    let rect = CGRect(x: origin.x + s * (0.08 + Double(col) * 0.285), y: origin.y + s * (0.08 + Double(row) * 0.285), width: s * 0.26, height: s * 0.26)
                    context.fill(Path(roundedRect: rect, cornerRadius: s * 0.055), with: .color(Palette.lavender.opacity(0.055)))
                    context.stroke(Path(roundedRect: rect, cornerRadius: s * 0.055), with: .color(Palette.lavender.opacity(0.13)), lineWidth: 1)
                }
            }
            var path = Path()
            func pt(_ x: Double, _ y: Double) -> CGPoint { .init(x: origin.x + s * x, y: origin.y + s * y) }
            path.move(to: pt(0.065, 0.5)); path.addLine(to: pt(0.21, 0.5))
            path.addQuadCurve(to: pt(0.355, 0.355), control: pt(0.355, 0.5))
            path.addQuadCurve(to: pt(0.5, 0.21), control: pt(0.355, 0.21))
            path.addQuadCurve(to: pt(0.645, 0.355), control: pt(0.645, 0.21))
            path.addLine(to: pt(0.645, 0.645))
            path.addQuadCurve(to: pt(0.79, 0.79), control: pt(0.645, 0.79))
            path.addLine(to: pt(0.935, 0.79))
            context.drawLayer { glow in
                glow.addFilter(.blur(radius: 12))
                glow.stroke(path, with: .color(Palette.mint.opacity(0.6)), style: StrokeStyle(lineWidth: 12, lineCap: .round, lineJoin: .round))
            }
            context.stroke(path, with: .linearGradient(Gradient(colors: [Palette.mint, Palette.mint, Palette.lavender]), startPoint: pt(0,0), endPoint: pt(1,1)), style: StrokeStyle(lineWidth: s * 0.027, lineCap: .round, lineJoin: .round))
            context.fill(Path(ellipseIn: CGRect(x: origin.x + s * 0.045, y: origin.y + s * 0.48, width: s * 0.04, height: s * 0.04)), with: .color(.white))
        }
        .overlay(alignment: .top) {
            Image(systemName: "sparkle").font(.system(size: 29, weight: .light)).foregroundStyle(Palette.cream)
                .offset(x: -1, y: 40)
        }.accessibilityHidden(true)
    }
}
