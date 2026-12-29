// Solar for iOS 1.0.0 — the pure-white 4-step welcome flow (Solar Android 3.2.2+):
// text-only, NO Skip button, dot indicator (active dot becomes a 20×8 pill) and a crisp
// #111111 pill button (Next  →  / Get started). Always pure white in Light and Dark.
import SwiftUI
import SolarCore

struct WelcomeView: View {
    let onFinish: () -> Void

    @State private var index = 0
    private let pages: [(title: String, subtitle: String)] = [
        ("Meet Solar", "Your private, thoughtful AI."),
        ("Live search & news", "Google, Yahoo, and trusted sources in one place."),
        ("Right on your home screen", "Add Solar widgets or hold the app icon for shortcuts."),
        ("Chat, Ideas & Tasks", "Everything you need, neatly in four tabs.")
    ]

    private let ink = Color(hex: "#111111")
    private let muted = Color(hex: "#6E6E73")
    private let dotIdle = Color(hex: "#D1D1D6")

    var body: some View {
        ZStack {
            Color.white.ignoresSafeArea()
            VStack(spacing: 0) {
                TabView(selection: $index) {
                    ForEach(0..<pages.count, id: \.self) { i in
                        VStack(alignment: .center, spacing: 12) {
                            Spacer(minLength: 0)
                            Text(pages[i].title)
                                .font(.system(size: 27, weight: .extraBold))
                                .tracking(-0.4)
                                .foregroundStyle(ink)
                                .multilineTextAlignment(.center)
                            Text(pages[i].subtitle)
                                .font(.system(size: 15))
                                .lineSpacing(4)
                                .foregroundStyle(muted)
                                .multilineTextAlignment(.center)
                            Spacer(minLength: 0)
                        }
                        .padding(.horizontal, 28)
                        .frame(maxWidth: .infinity, maxHeight: .infinity)
                        .tag(i)
                    }
                }
                .tabViewStyle(.page(indexDisplayMode: .never))
                .animation(.easeInOut(duration: 0.28), value: index)

                // Footer — dots + crisp #111111 pill button (no Skip button).
                VStack(spacing: 18) {
                    HStack(spacing: 7) {
                        ForEach(0..<pages.count, id: \.self) { i in
                            Capsule()
                                .fill(i == index ? ink : dotIdle)
                                .frame(width: i == index ? 20 : 7, height: 8)
                        }
                    }
                    .animation(.spring(response: 0.32, dampingFraction: 0.72), value: index)

                    Button {
                        SolarHaptic.tap()
                        if index < pages.count - 1 {
                            withAnimation(.easeInOut(duration: 0.28)) { index += 1 }
                        } else {
                            onFinish()
                        }
                    } label: {
                        Text(index == pages.count - 1 ? WelcomeCopy.getStarted : WelcomeCopy.next)
                            .font(.system(size: 15.5, weight: .bold))
                            .tracking(0.2)
                            .foregroundStyle(Color.white)
                            .frame(maxWidth: .infinity)
                            .frame(height: 54)
                            .background(ink, in: Capsule())
                    }
                    .buttonStyle(PressScaleButtonStyle(scale: 0.96))
                }
                .padding(.horizontal, 24)
                .padding(.top, 12)
                .padding(.bottom, 20)
            }
        }
    }
}
