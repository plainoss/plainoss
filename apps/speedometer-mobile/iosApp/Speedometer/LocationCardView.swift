import PlainOssUI
import SpeedometerShared
import SwiftUI

struct LocationGateLayoutView: View {
    let gate: LocationGate
    let unit: SpeedUnit
    let canRequestTemporaryFullAccuracy: Bool
    let onRequestLocation: () -> Void
    let onRequestTemporaryFullAccuracy: () -> Void
    let onOpenAppSettings: () -> Void

    @Environment(\.speedColors) private var colors
    @Environment(\.locale) private var locale
    @Environment(\.layoutDirection) private var layoutDirection

    var body: some View {
        let formatter = SpeedFormatHelper(locale: locale, isRtl: layoutDirection == .rightToLeft)
        GeometryReader { geo in
            let landscape = geo.size.width > geo.size.height
            ZStack {
                colors.background.ignoresSafeArea()
                if landscape {
                    HStack(spacing: 20) {
                        previewContent(formatter: formatter)
                            .frame(maxWidth: .infinity, maxHeight: .infinity)
                        ScrollView(.vertical, showsIndicators: false) {
                            LocationCardView(
                                gate: gate,
                                canRequestTemporaryFullAccuracy: canRequestTemporaryFullAccuracy,
                                onRequestLocation: onRequestLocation,
                                onRequestTemporaryFullAccuracy: onRequestTemporaryFullAccuracy,
                                onOpenAppSettings: onOpenAppSettings
                            )
                            .frame(maxWidth: 460)
                        }
                    }
                    .padding(16)
                } else {
                    ScrollView(.vertical, showsIndicators: false) {
                        VStack(spacing: 16) {
                            Spacer(minLength: 16)
                            previewContent(formatter: formatter)
                                .frame(maxWidth: .infinity, minHeight: 140)
                                .frame(maxHeight: .infinity)
                            LocationCardView(
                                gate: gate,
                                canRequestTemporaryFullAccuracy: canRequestTemporaryFullAccuracy,
                                onRequestLocation: onRequestLocation,
                                onRequestTemporaryFullAccuracy: onRequestTemporaryFullAccuracy,
                                onOpenAppSettings: onOpenAppSettings
                            )
                        }
                        .frame(minHeight: max(0, geo.size.height - 16))
                        .padding(.horizontal, 16)
                        .padding(.bottom, 16)
                    }
                }
            }
        }
    }

    @ViewBuilder
    private func previewContent(formatter: SpeedFormatHelper) -> some View {
        VStack(spacing: 6) {
            Text(SpeedFormat.companion.BLANK)
                .font(SpeedTypography.numeral(size: 96, weight: .bold))
                .foregroundStyle(colors.dim)
            Text(formatter.speedSymbol(unit))
                .font(SpeedTypography.label(size: 16, weight: .semibold))
                .foregroundStyle(colors.muted)
        }
        .accessibilityHidden(true)
    }
}

struct LocationCardView: View {
    let gate: LocationGate
    let canRequestTemporaryFullAccuracy: Bool
    let onRequestLocation: () -> Void
    let onRequestTemporaryFullAccuracy: () -> Void
    let onOpenAppSettings: () -> Void

    @Environment(\.speedColors) private var colors

    var body: some View {
        VStack(alignment: .leading, spacing: 14) {
            switch gate {
            case .ask:
                Text(SpeedStrings.localized("location_intro"))
                    .font(.title3.weight(.semibold))
                    .foregroundStyle(colors.ink)
                    .multilineTextAlignment(.leading)

                Button(action: onRequestLocation) {
                    Text(SpeedStrings.localized("location_allow"))
                        .font(SpeedTypography.label(size: 16, weight: .semibold))
                        .foregroundStyle(colors.onAmber)
                        .frame(maxWidth: .infinity, minHeight: 50)
                        .background(colors.amber, in: RoundedRectangle(cornerRadius: 25, style: .continuous))
                }
                .buttonStyle(.plain)

                Text(SpeedStrings.localized("location_fine_print"))
                    .font(.caption)
                    .foregroundStyle(colors.muted)
                    .frame(maxWidth: .infinity, alignment: .center)

            case .denied:
                Text(SpeedStrings.localized("location_denied_title"))
                    .font(.title3.weight(.semibold))
                    .foregroundStyle(colors.ink)
                Text(SpeedStrings.localized("location_denied_text"))
                    .font(.subheadline)
                    .foregroundStyle(colors.muted)
                settingsButton(primary: true)

            case .approximate:
                Text(SpeedStrings.localized("location_approximate_title"))
                    .font(.title3.weight(.semibold))
                    .foregroundStyle(colors.ink)
                Text(SpeedStrings.localized("location_approximate_text"))
                    .font(.subheadline)
                    .foregroundStyle(colors.muted)

                if canRequestTemporaryFullAccuracy {
                    HStack(spacing: 10) {
                        Button(action: onRequestTemporaryFullAccuracy) {
                            Text(SpeedStrings.localized("action_try_again"))
                                .font(SpeedTypography.label(size: 15, weight: .semibold))
                                .foregroundStyle(colors.onAmber)
                                .frame(maxWidth: .infinity, minHeight: 50)
                                .background(colors.amber, in: RoundedRectangle(cornerRadius: 25, style: .continuous))
                        }
                        .buttonStyle(.plain)
                        settingsButton(primary: false)
                    }
                } else {
                    settingsButton(primary: true)
                }

            case .ready, .off:
                EmptyView()
            }
        }
        .padding(18)
        .plainGlassSurface(cornerRadius: 24, fallbackFill: colors.surface1)
        .readableWidth(maxWidth: 520)
    }

    private func settingsButton(primary: Bool) -> some View {
        Button(action: onOpenAppSettings) {
            Text(SpeedStrings.localized("action_open_settings"))
                .font(SpeedTypography.label(size: 15, weight: .semibold))
                .foregroundStyle(primary ? colors.onAmber : colors.ink)
                .frame(maxWidth: .infinity, minHeight: 50)
                .background(primary ? colors.amber : colors.surface2, in: RoundedRectangle(cornerRadius: 25, style: .continuous))
        }
        .buttonStyle(.plain)
    }
}
