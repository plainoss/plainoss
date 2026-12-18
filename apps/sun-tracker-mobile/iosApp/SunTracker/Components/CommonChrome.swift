import PlainOssUI
import SunTrackerCore
import SwiftUI

/// Tappable place chip opening LocationSearchSheet.
struct LocationChipView: View {
    let place: Place
    let onTap: () -> Void
    var tint: Color? = nil
    var contentColor: Color = .primary
    var fallbackFill: Color = Color(.secondarySystemBackground)

    var body: some View {
        Button(action: onTap) {
            HStack(spacing: 8) {
                Image(systemName: "mappin.and.ellipse")
                    .font(.subheadline)
                VStack(alignment: .leading, spacing: 1) {
                    Text(place.name)
                        .font(.subheadline.weight(.semibold))
                        .lineLimit(1)
                    if !place.detail.isEmpty {
                        Text(place.detail)
                            .font(.caption2)
                            .foregroundStyle(contentColor.opacity(0.75))
                            .lineLimit(1)
                    }
                }
                Spacer(minLength: 4)
                Image(systemName: "chevron.down")
                    .font(.caption.weight(.semibold))
                    .foregroundStyle(contentColor.opacity(0.8))
            }
            .foregroundStyle(contentColor)
            .padding(.horizontal, 14)
            .padding(.vertical, 8)
            .frame(minHeight: 44)
            .plainGlassPill(interactive: true, tint: tint, fallbackFill: fallbackFill)
        }
        .buttonStyle(.plain)
        .accessibilityLabel(SunStrings.formatted("app_location_chip", place.name, place.detail))
    }
}

/// Version, credits, and open-source links shown at the bottom of the Sky details card.
struct AboutFooterView: View {
    @Environment(\.openURL) private var openURL

    private static let privacyURL = URL(string: "https://github.com/plainoss/plainoss/blob/main/docs/sun-tracker-privacy.md")!
    private static let sourceURL = URL(string: "https://github.com/plainoss/plainoss/tree/main/apps/sun-tracker-mobile")!
    private static let issuesURL = URL(string: "https://github.com/plainoss/plainoss/issues")!

    private var appName: String {
        (Bundle.main.object(forInfoDictionaryKey: "CFBundleDisplayName") as? String) ?? "Sun Tracker"
    }

    private var versionName: String {
        (Bundle.main.object(forInfoDictionaryKey: "CFBundleShortVersionString") as? String) ?? "1.2.0"
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            Divider()
                .overlay(SunPaletteColors.panelContent.opacity(0.16))
            Text(SunStrings.formatted("about_version", appName, versionName))
                .font(.subheadline.weight(.semibold))
                .foregroundStyle(SunPaletteColors.panelContent)
            Text(SunStrings.localized("about_summary"))
                .font(.caption)
                .foregroundStyle(SunPaletteColors.panelContent.opacity(0.72))
            Text(SunStrings.localized("about_credits"))
                .font(.caption)
                .foregroundStyle(SunPaletteColors.panelContent.opacity(0.72))

            HStack(spacing: 16) {
                Button(SunStrings.localized("about_privacy_policy")) {
                    openURL(Self.privacyURL)
                }
                Button(SunStrings.localized("about_source_code")) {
                    openURL(Self.sourceURL)
                }
                Button(SunStrings.localized("about_report_issue")) {
                    openURL(Self.issuesURL)
                }
            }
            .font(.footnote.weight(.medium))
            .foregroundStyle(SunPaletteColors.amber)
            .padding(.top, 4)
        }
    }
}
