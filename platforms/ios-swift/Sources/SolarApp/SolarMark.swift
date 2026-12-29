// Solar for iOS 1.0.0 — the dynamic Solar header mark (Solar Android 3.4.7 BrandMarkMotion.kt):
// the container, coral background and dark head NEVER move — only the white eyes and small smile
// animate on the idle face. Every other state cross-fades to its genuine Solar state artwork
// (ANONYMOUS spy · LISTENING cupped hands + waves · DEVICE phone · CREATING_IMAGE painter ·
// READING_PAGES open paper · SEARCHING detective glass · REVIEWING_FILES glasses + files ·
// WRITING laptop · THINKING hands under chin).
import SwiftUI
import SolarCore

struct BrandMarkView: View {
    let state: BrandMarkState
    var size: CGFloat = 31

    var body: some View {
        ZStack {
            if state == .idle {
                SolarIdleMark(size: size)
            } else {
                Image(state.assetName)
                    .resizable()
                    .interpolation(.high)
                    .antialiased(true)
                    .scaledToFit()
                    .frame(width: size, height: size)
            }
        }
        .frame(width: size, height: size)
        .animation(.easeInOut(duration: 0.22), value: state)
        .accessibilityLabel(state.label)
    }
}

// MARK: - Idle face motion (eyes and smile only, 512×512 viewBox units)

struct SolarFaceFrame: Equatable {
    var tx: Double = 0
    var ty: Double = 0
    var eyeScaleYLeft: Double = 1
    var eyeScaleYRight: Double = 1
    var eyeScaleX: Double = 1
    var mouthCurveOffset: Double = 0
    var mouthScaleX: Double = 1
    var mouthShakeY: Double = 0
}

enum SolarFaceMotion {
    static let blinkClosed = 0.08
    static let poseDurations: [Double] = [1.9, 0.62, 1.65, 1.7, 1.05, 1.7, 1.5]
    static let cycleTotal: Double = poseDurations.reduce(0, +)   // 10.12 s

    private static func env(_ p: Double) -> Double { sin(Double.pi * max(0, min(1, p))) }

    private static func pulse(_ p: Double, center: Double, halfWidth: Double) -> Double {
        let d = abs(p - center) / halfWidth
        return d >= 1 ? 0 : 0.5 * (1 + cos(Double.pi * d))
    }

    static func frame(at time: Double) -> SolarFaceFrame {
        let t = time.truncatingRemainder(dividingBy: cycleTotal)
        var start = 0.0
        var index = 0
        for (i, d) in poseDurations.enumerated() {
            if t < start + d { index = i; break }
            start += d
        }
        let p = max(0, min(1, (t - start) / poseDurations[index]))
        let e = env(p)
        switch index {
        case 0: // LOOK_LEFT_RIGHT
            return SolarFaceFrame(tx: 34 * sin(2 * Double.pi * p) * e)
        case 1: // BLINK
            let close = pulse(p, center: 0.5, halfWidth: 0.5)
            let eye = 1 - (1 - blinkClosed) * close
            return SolarFaceFrame(eyeScaleYLeft: eye, eyeScaleYRight: eye)
        case 2: // CORNER_LOOK_SHAKE
            return SolarFaceFrame(tx: 26 * e, ty: -22 * e, eyeScaleYLeft: 1 - 0.06 * e, eyeScaleYRight: 1 - 0.06 * e,
                                  mouthCurveOffset: -5 * e, mouthScaleX: 1 - 0.05 * e, mouthShakeY: 1.5 * sin(6 * Double.pi * p) * e)
        case 3: // LOOK_UP_DOWN
            return SolarFaceFrame(ty: -30 * sin(2 * Double.pi * p) * e)
        case 4: // DOUBLE_BLINK
            let close = max(pulse(p, center: 0.28, halfWidth: 0.20), pulse(p, center: 0.74, halfWidth: 0.20))
            let eye = 1 - (1 - blinkClosed) * close
            return SolarFaceFrame(eyeScaleYLeft: eye, eyeScaleYRight: eye)
        case 5: // HAPPY_SMILE
            return SolarFaceFrame(ty: -6 * e, eyeScaleYLeft: 1 - 0.24 * e, eyeScaleYRight: 1 - 0.24 * e,
                                  mouthCurveOffset: 12 * e, mouthScaleX: 1 + 0.08 * e)
        default: // CURIOUS_PEEK
            return SolarFaceFrame(tx: 22 * e, eyeScaleYLeft: 1 - 0.40 * e, eyeScaleYRight: 1,
                                  mouthCurveOffset: -6 * e, mouthScaleX: 1 + 0.04 * e)
        }
    }
}

/// Vector idle mark — identical artwork to the Solar app icon, with only eyes & smile moving.
struct SolarIdleMark: View {
    var size: CGFloat

    var body: some View {
        TimelineView(.animation(minimumInterval: 1.0 / 30.0)) { context in
            let t = context.date.timeIntervalSinceReferenceDate
            let frame = SolarFaceMotion.frame(at: t)
            Canvas { ctx, canvasSize in
                let w = min(canvasSize.width, canvasSize.height)
                let s = w / 512.0

                // Coral rounded-square background (radius 115/512).
                let bgRect = CGRect(x: 0, y: 0, width: w, height: w)
                let bgPath = Path(roundedRect: bgRect, cornerRadius: 115 * s, style: .continuous)
                ctx.fill(bgPath, with: .linearGradient(
                    Gradient(colors: [Color(hex: "#FF8364"), Color(hex: "#FF6D4D")]),
                    startPoint: CGPoint(x: w / 2, y: 0), endPoint: CGPoint(x: w / 2, y: w * 0.55)))

                ctx.clip(to: bgPath)

                // Dark head silhouette + hair tuft (stationary).
                var head = Path()
                func hp(_ x: Double, _ y: Double) -> CGPoint { CGPoint(x: x * s, y: y * s) }
                head.move(to: hp(-10, 218))
                head.addCurve(to: hp(178, 122), control1: hp(35, 162), control2: hp(102, 126))
                head.addCurve(to: hp(232, 42), control1: hp(182, 88), control2: hp(198, 44))
                head.addCurve(to: hp(272, 78), control1: hp(256, 41), control2: hp(270, 60))
                head.addCurve(to: hp(326, 84), control1: hp(286, 68), control2: hp(308, 66))
                head.addCurve(to: hp(344, 148), control1: hp(340, 99), control2: hp(344, 124))
                head.addCurve(to: hp(522, 252), control1: hp(418, 164), control2: hp(474, 198))
                head.addLine(to: hp(522, 522))
                head.addLine(to: hp(-10, 522))
                head.closeSubpath()
                ctx.fill(head, with: .linearGradient(
                    Gradient(colors: [Color(hex: "#0E0505"), Color(hex: "#1E0807"), Color(hex: "#3B0D0B"), Color(hex: "#4A110E")]),
                    startPoint: hp(0, 40), endPoint: hp(0, 522)))

                // Face — translated by (tx, ty) in 512 coords; eyes scale around the eyelid y = 292.
                let eyeWhite = Color(hex: "#FFFFFF")
                func facePoint(_ x: Double, _ y: Double) -> CGPoint {
                    CGPoint(x: (x + frame.tx) * s, y: (y + frame.ty) * s)
                }
                // Left eye (half-moon)
                var leftEye = Path()
                func le(_ x: Double, _ y: Double) -> CGPoint {
                    let sx = 151 + (x - 151) * frame.eyeScaleX
                    let sy = 292 + (y - 292) * frame.eyeScaleYLeft
                    return facePoint(sx, sy)
                }
                leftEye.move(to: le(88, 308))
                leftEye.addCurve(to: le(104, 292), control1: le(84, 300), control2: le(92, 292))
                leftEye.addLine(to: le(198, 292))
                leftEye.addCurve(to: le(214, 310), control1: le(210, 292), control2: le(218, 300))
                leftEye.addCurve(to: le(148, 368), control1: le(206, 346), control2: le(180, 368))
                leftEye.addCurve(to: le(88, 308), control1: le(118, 368), control2: le(94, 342))
                leftEye.closeSubpath()
                ctx.fill(leftEye, with: .linearGradient(
                    Gradient(colors: [Color(hex: "#FFFFFF"), Color(hex: "#E2DADB")]),
                    startPoint: facePoint(150, 292), endPoint: facePoint(150, 368)))

                // Right eye (half-moon)
                var rightEye = Path()
                func re(_ x: Double, _ y: Double) -> CGPoint {
                    let sx = 361 + (x - 361) * frame.eyeScaleX
                    let sy = 292 + (y - 292) * frame.eyeScaleYRight
                    return facePoint(sx, sy)
                }
                rightEye.move(to: re(298, 310))
                rightEye.addCurve(to: re(314, 292), control1: re(294, 300), control2: re(302, 292))
                rightEye.addLine(to: re(408, 292))
                rightEye.addCurve(to: re(424, 308), control1: re(420, 292), control2: re(428, 300))
                rightEye.addCurve(to: re(364, 368), control1: re(418, 342), control2: re(394, 368))
                rightEye.addCurve(to: re(298, 310), control1: re(332, 368), control2: re(306, 346))
                rightEye.closeSubpath()
                ctx.fill(rightEye, with: .linearGradient(
                    Gradient(colors: [Color(hex: "#FFFFFF"), Color(hex: "#E2DADB")]),
                    startPoint: facePoint(361, 292), endPoint: facePoint(361, 368)))

                // Small smile
                var smile = Path()
                func mp(_ x: Double, _ y: Double) -> CGPoint {
                    let sx = 256 + (x - 256) * frame.mouthScaleX
                    let sy = y + frame.mouthShakeY
                    return facePoint(sx, sy)
                }
                smile.move(to: mp(236, 355))
                smile.addCurve(to: mp(276, 355), control1: mp(238, 372 + frame.mouthCurveOffset),
                               control2: mp(274, 372 + frame.mouthCurveOffset))
                ctx.stroke(smile, with: .color(eyeWhite), style: StrokeStyle(lineWidth: max(1.2, 17 * s), lineCap: .round))
            }
            .frame(width: size, height: size)
        }
    }
}
