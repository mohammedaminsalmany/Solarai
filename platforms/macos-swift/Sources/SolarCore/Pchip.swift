// Solar for macOS 6.0.0 — Monotone cubic (PCHIP) interpolation for Swift Charts weather curves.
import Foundation

public struct PchipPoint: Sendable, Hashable {
    public var x: Double
    public var y: Double
    public init(x: Double, y: Double) {
        self.x = x
        self.y = y
    }
}

public enum Pchip {
    /// Fritsch–Carlson monotone piecewise cubic Hermite interpolation. Returns `samplesPerSegment`
    /// intermediate points per input segment (including both endpoints of the full domain).
    public static func interpolate(_ values: [Double], samplesPerSegment: Int = 8) -> [PchipPoint] {
        let n = values.count
        guard n > 0 else { return [] }
        if n == 1 { return [PchipPoint(x: 0, y: values[0])] }
        let xs: [Double] = (0..<n).map { Double($0) }
        return interpolate(points: zip(xs, values).map { PchipPoint(x: $0, y: $1) }, samplesPerSegment: samplesPerSegment)
    }

    public static func interpolate(points: [PchipPoint], samplesPerSegment: Int = 8) -> [PchipPoint] {
        let n = points.count
        guard n > 0 else { return [] }
        if n == 1 { return points }
        let x = points.map { $0.x }
        let y = points.map { $0.y }
        let h: [Double] = (0..<(n - 1)).map { x[$0 + 1] - x[$0] }
        var delta: [Double] = (0..<(n - 1)).map { h[$0] == 0 ? 0 : (y[$0 + 1] - y[$0]) / h[$0] }
        var m = [Double](repeating: 0, count: n)

        if n == 2 {
            m[0] = delta[0]
            m[1] = delta[0]
        } else {
            // Interior slopes: weighted harmonic mean when the signs agree, otherwise flat.
            for i in 1..<(n - 1) {
                if delta[i - 1] * delta[i] > 0 {
                    let h0 = h[i - 1]
                    let h1 = h[i]
                    let w1 = 2 * h1 + h0
                    let w2 = h1 + 2 * h0
                    m[i] = (w1 + w2) / (w1 / delta[i - 1] + w2 / delta[i])
                } else {
                    m[i] = 0
                }
            }
            func endpointSlope(_ h0: Double, _ h1: Double, _ d0: Double, _ d1: Double) -> Double {
                var d = ((2 * h0 + h1) * d0 - h0 * d1) / (h0 + h1)
                if d * d0 <= 0 {
                    d = 0
                } else if d0 * d1 <= 0 && abs(d) > 3 * abs(d0) {
                    d = 3 * d0
                }
                return d
            }
            m[0] = endpointSlope(h[0], h[1], delta[0], delta[1])
            m[n - 1] = endpointSlope(h[n - 2], h[n - 3], delta[n - 2], delta[n - 3])
        }

        var out: [PchipPoint] = []
        let samples = max(1, samplesPerSegment)
        for i in 0..<(n - 1) {
            let hh = h[i]
            if hh == 0 { continue }
            for s in 0..<samples {
                let t = Double(s) / Double(samples)
                let t2 = t * t
                let t3 = t2 * t
                let h00 = 2 * t3 - 3 * t2 + 1
                let h10 = t3 - 2 * t2 + t
                let h01 = -2 * t3 + 3 * t2
                let h11 = t3 - t2
                let v = h00 * y[i] + h10 * hh * m[i] + h01 * y[i + 1] + h11 * hh * m[i + 1]
                out.append(PchipPoint(x: x[i] + t * hh, y: v))
            }
        }
        if let last = points.last {
            out.append(last)
        }
        // `delta` is kept mutable only during setup; silence the unused-var warning cleanly.
        delta.removeAll()
        return out
    }
}
