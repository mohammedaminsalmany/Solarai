// Solar for iOS 1.0.0 — shared Solar UI kit: the icon-only 4-tab bottom bar with its 28 pt fog,
// the 64×28 pill switch, the floating detached 34 pt modal card, header/footer mist scrims,
// circular header buttons and the dots-only typing pill.
import SwiftUI
import SolarCore

// MARK: - Bottom 4-tab bar (icon-only, 54 pt, 28 pt fog, NO tab dot)

struct SolarTabBar: View {
    let current: String
    let onSelect: (String) -> Void
    @Environment(\.solarPalette) private var pal

    var body: some View {
        VStack(spacing: 0) {
            // 28 pt fog zone above the icons: transparent → 55 % → 88 % background.
            LinearGradient(
                stops: [
                    .init(color: pal.bgColor.opacity(0.0), location: 0.0),
                    .init(color: pal.bgColor.opacity(0.55), location: 0.55),
                    .init(color: pal.bgColor.opacity(0.88), location: 1.0)
                ],
                startPoint: .top, endPoint: .bottom
            )
            .frame(height: SolarTabSpec.fogZone)
            .allowsHitTesting(false)

            HStack(spacing: 0) {
                ForEach(SolarTabs.all) { tab in
                    TabBarButton(tab: tab, selected: SolarTabs.normalize(current) == tab.id) {
                        SolarHaptic.tap()
                        onSelect(tab.id)
                    }
                }
            }
            .frame(height: SolarTabSpec.barHeight)
            .background(
                LinearGradient(colors: [pal.bgColor.opacity(0.88), pal.bgColor], startPoint: .top, endPoint: .bottom)
            )
        }
        .background(pal.bgColor.opacity(SolarTabSpec.frostedAlpha).ignoresSafeArea(edges: .bottom))
    }
}

private struct TabBarButton: View {
    let tab: SolarTabs.Tab
    let selected: Bool
    let action: () -> Void
    @Environment(\.solarPalette) private var pal
    @State private var bounce: CGFloat = 1.0

    private var iconName: String {
        switch tab.id {
        case SolarTabs.news: return selected ? SolarIcons.tabNewsBold : SolarIcons.tabNews
        case SolarTabs.ideas: return selected ? SolarIcons.tabIdeasBold : SolarIcons.tabIdeas
        case SolarTabs.tasks: return selected ? SolarIcons.tabTasksBold : SolarIcons.tabTasks
        default: return selected ? SolarIcons.tabChatBold : SolarIcons.tabChat
        }
    }

    var body: some View {
        Button(action: action) {
            SolarIcon(iconName, size: SolarTabSpec.iconSize, tint: selected ? pal.tabActiveColor : pal.tabInactiveColor)
                .frame(maxWidth: .infinity, maxHeight: .infinity)
                .contentShape(Rectangle())
                .scaleEffect(bounce)
        }
        .buttonStyle(PressScaleButtonStyle(scale: 0.90))
        .animation(.easeInOut(duration: 0.2), value: selected)
        .onChange(of: selected) { _, now in
            guard now else { bounce = 1; return }
            withAnimation(.easeOut(duration: 0.12)) { bounce = CGFloat(SolarTabSpec.tabBounceScale) }
            DispatchQueue.main.asyncAfter(deadline: .now() + 0.12) {
                withAnimation(.spring(response: 0.3, dampingFraction: 0.6)) { bounce = 1.0 }
            }
        }
        .accessibilityLabel(selected ? "\(tab.label), selected" : tab.label)
    }
}

// MARK: - Pill switch (64×28, #0061D2 / #66676B, white 38.5×23.5 thumb, 200 ms)

struct SolarPillSwitch: View {
    let isOn: Bool
    var enabled: Bool = true
    let onChange: (Bool) -> Void

    var body: some View {
        Button {
            guard enabled else { return }
            SolarHaptic.select()
            onChange(!isOn)
        } label: {
            ZStack(alignment: .leading) {
                Capsule()
                    .fill(isOn ? Color(hex: SolarSwitchSpec.onColor) : Color(hex: SolarSwitchSpec.offColor))
                    .frame(width: SolarSwitchSpec.trackWidth, height: SolarSwitchSpec.trackHeight)
                Capsule()
                    .fill(Color.white)
                    .frame(width: SolarSwitchSpec.thumbWidth, height: SolarSwitchSpec.thumbHeight)
                    .offset(x: isOn ? SolarSwitchSpec.rim + SolarSwitchSpec.travel : SolarSwitchSpec.rim)
            }
            .frame(width: SolarSwitchSpec.trackWidth, height: SolarSwitchSpec.touchHeight)
            .contentShape(Rectangle())
            .animation(.easeInOut(duration: Double(SolarSwitchSpec.animMs) / 1000.0), value: isOn)
            .opacity(enabled ? 1 : SolarSwitchSpec.disabledAlpha)
        }
        .buttonStyle(.plain)
        .accessibilityAddTraits(isOn ? [.isButton, .isSelected] : .isButton)
        .accessibilityValue(isOn ? "On" : "Off")
    }
}

// MARK: - Floating detached modal card (34 pt corners, 10/14/13 margins, grabber, 22%/55% scrim)

struct SolarModalSheet<Content: View>: View {
    var title: String? = nil
    var subtitle: String? = nil
    var tall: Bool = false
    let onDismiss: () -> Void
    @ViewBuilder let content: () -> Content

    @Environment(\.solarPalette) private var pal
    @State private var shown = false
    @State private var dragOffset: CGFloat = 0

    var body: some View {
        GeometryReader { geo in
            ZStack(alignment: .bottom) {
                Color.black
                    .opacity(shown ? pal.scrimAlpha : 0)
                    .ignoresSafeArea()
                    .onTapGesture { dismiss() }

                VStack(spacing: 0) {
                    Capsule()
                        .fill(pal.grabberColor)
                        .frame(width: SolarSheetMetrics.grabberWidth, height: SolarSheetMetrics.grabberHeight)
                        .padding(.top, SolarSheetMetrics.grabberTop)
                        .padding(.bottom, SolarSheetMetrics.grabberBottom)
                    ScrollView(showsIndicators: false) {
                        VStack(alignment: .leading, spacing: 0) {
                            if let title {
                                VStack(alignment: .leading, spacing: 2) {
                                    Text(title)
                                        .font(.system(size: 17, weight: .bold))
                                        .foregroundStyle(pal.textColor)
                                    if let subtitle {
                                        Text(subtitle)
                                            .font(.system(size: 12))
                                            .foregroundStyle(pal.mutedColor)
                                    }
                                }
                                .padding(.horizontal, 14)
                                .padding(.bottom, 8)
                            }
                            content()
                        }
                        .padding(.horizontal, 12)
                        .padding(.bottom, 16)
                    }
                }
                .frame(maxHeight: tall ? (geo.size.height - 27) * SolarSheetMetrics.tallHeightFraction : geo.size.height - 27)
                .background(pal.sheetSurfaceColor)
                .clipShape(RoundedRectangle(cornerRadius: SolarSheetMetrics.cornerRadius, style: .continuous))
                .padding(.horizontal, SolarSheetMetrics.sideMargin)
                .padding(.top, SolarSheetMetrics.topMargin)
                .padding(.bottom, SolarSheetMetrics.bottomMargin)
                .offset(y: shown ? max(0, dragOffset) : geo.size.height)
                .gesture(
                    DragGesture(minimumDistance: 12)
                        .onChanged { value in
                            if value.translation.height > 0 { dragOffset = value.translation.height }
                        }
                        .onEnded { value in
                            let limit = min(Double(geo.size.height) * SolarSheetMetrics.dismissDragFraction, SolarSheetMetrics.dismissDragPt)
                            if Double(value.translation.height) > limit {
                                dismiss()
                            } else {
                                withAnimation(.spring(response: 0.3, dampingFraction: 0.8)) { dragOffset = 0 }
                            }
                        }
                )
            }
        }
        .onAppear {
            withAnimation(.spring(response: 0.36, dampingFraction: 0.86)) { shown = true }
        }
        .transition(.opacity)
    }

    private func dismiss() {
        withAnimation(.easeOut(duration: 0.18)) {
            shown = false
            dragOffset = 0
        }
        DispatchQueue.main.asyncAfter(deadline: .now() + 0.18) { onDismiss() }
    }
}

// MARK: - Mist scrims

struct HeaderMistScrim: View {
    @Environment(\.solarPalette) private var pal
    var height: CGFloat = 128
    var body: some View {
        LinearGradient(
            stops: [
                .init(color: pal.bgColor.opacity(0.96), location: 0.0),
                .init(color: pal.bgColor.opacity(0.82), location: 0.55),
                .init(color: pal.bgColor.opacity(0.0), location: 1.0)
            ],
            startPoint: .top, endPoint: .bottom
        )
        .frame(height: height)
        .frame(maxWidth: .infinity, alignment: .top)
        .ignoresSafeArea(edges: .top)
        .allowsHitTesting(false)
    }
}

struct FooterMistScrim: View {
    @Environment(\.solarPalette) private var pal
    var height: CGFloat = 132
    var body: some View {
        LinearGradient(
            stops: [
                .init(color: pal.bgColor.opacity(0.0), location: 0.0),
                .init(color: pal.bgColor.opacity(0.84), location: 0.45),
                .init(color: pal.bgColor.opacity(0.98), location: 1.0)
            ],
            startPoint: .top, endPoint: .bottom
        )
        .frame(height: height)
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .bottom)
        .ignoresSafeArea(edges: .bottom)
        .allowsHitTesting(false)
    }
}

/// 28 pt top-down fog directly below every non-home page header.
struct HeaderFogBand: View {
    @Environment(\.solarPalette) private var pal
    var body: some View {
        LinearGradient(
            stops: [
                .init(color: pal.bgColor.opacity(0.92), location: 0.0),
                .init(color: pal.bgColor.opacity(0.0), location: 1.0)
            ],
            startPoint: .top, endPoint: .bottom
        )
        .frame(height: SolarTabSpec.headerFog)
        .allowsHitTesting(false)
    }
}

// MARK: - Circular header button (48 pt, soft flat gray)

struct SolarCircleButton: View {
    let icon: String
    let label: String
    var size: CGFloat = 48
    var iconSize: CGFloat = 24
    var container: Color? = nil
    var tint: Color? = nil
    let action: () -> Void
    @Environment(\.solarPalette) private var pal

    var body: some View {
        Button {
            SolarHaptic.tap()
            action()
        } label: {
            ZStack {
                Circle()
                    .fill(container ?? pal.tertiaryColor)
                    .frame(width: size, height: size)
                SolarIcon(icon, size: iconSize, tint: tint ?? pal.textColor)
            }
        }
        .buttonStyle(PressScaleButtonStyle(scale: 0.93))
        .accessibilityLabel(label)
    }
}

// MARK: - Dots-only typing pill (no text inside the pill)

struct TypingDotsPill: View {
    @Environment(\.solarPalette) private var pal

    var body: some View {
        TimelineView(.animation(minimumInterval: 1.0 / 30.0)) { context in
            let phase = (context.date.timeIntervalSinceReferenceDate.truncatingRemainder(dividingBy: 1.15)) / 1.15
            HStack(spacing: 6.5) {
                ForEach(0..<3, id: \.self) { i in
                    let wave = (cos((phase + Double(i) * 0.17) * 2 * Double.pi) + 1) / 2
                    Circle()
                        .fill(pal.isDark
                              ? pal.mutedColor.opacity(0.28 + 0.42 * wave)
                              : Color(hex: "#A6A6A6").opacity(0.55 + 0.45 * wave))
                        .frame(width: 9.5, height: 9.5)
                }
            }
            .padding(.horizontal, 20)
            .padding(.vertical, 14)
            .background(pal.elevatedColor, in: Capsule())
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .accessibilityLabel("Solar is typing")
    }
}

// MARK: - Small shared bits

struct SolarBadge: View {
    let icon: String
    var size: CGFloat = 36
    var iconSize: CGFloat = 18
    var tint: Color
    var container: Color
    var radius: CGFloat = 12

    var body: some View {
        ZStack {
            RoundedRectangle(cornerRadius: radius, style: .continuous).fill(container)
            SolarIcon(icon, size: iconSize, tint: tint)
        }
        .frame(width: size, height: size)
    }
}

/// Grouped 22 pt Settings card.
struct SettingsGroupCard<Content: View>: View {
    let title: String?
    @ViewBuilder let content: () -> Content
    @Environment(\.solarPalette) private var pal

    var body: some View {
        VStack(alignment: .leading, spacing: 6) {
            if let title {
                Text(title)
                    .font(.system(size: 11.8, weight: .semibold))
                    .foregroundStyle(pal.mutedColor)
                    .padding(.leading, 8)
            }
            VStack(spacing: 0) { content() }
                .background(pal.elevatedColor, in: RoundedRectangle(cornerRadius: 22, style: .continuous))
        }
    }
}
