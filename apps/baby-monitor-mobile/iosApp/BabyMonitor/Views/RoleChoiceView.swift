import BabyMonitorCore
import PlainOssUI
import SwiftUI

struct RoleChoiceView: View {
    @Bindable var model: AppModel

    var body: some View {
        ZStack {
            BabyPalette.bg.ignoresSafeArea()
            VStack(spacing: 28) {
                Spacer(minLength: 16)
                VStack(spacing: 12) {
                    ZStack {
                        Circle()
                            .fill(BabyPalette.surfaceElevated)
                            .frame(width: 84, height: 84)
                        Image(systemName: "moon.stars.fill")
                            .font(.system(size: 38))
                            .foregroundStyle(BabyPalette.accent)
                    }
                    Text(L10n.tr("app_name"))
                        .font(.largeTitle.weight(.bold))
                        .foregroundStyle(BabyPalette.fg)
                    Text(L10n.tr("mode_back"))
                        .font(.subheadline)
                        .foregroundStyle(BabyPalette.muted)
                }

                VStack(spacing: 16) {
                    roleCard(
                        title: L10n.tr("mode_baby"),
                        subtitle: L10n.tr("nursery_listening"),
                        icon: "mic.fill",
                        tint: BabyPalette.accent
                    ) {
                        model.chooseRole(.baby)
                    }
                    roleCard(
                        title: L10n.tr("mode_parent"),
                        subtitle: L10n.tr("alert_body"),
                        icon: "ear.fill",
                        tint: BabyPalette.ok
                    ) {
                        model.chooseRole(.parent)
                    }
                }
                .frame(maxWidth: 480)
                Spacer()
            }
            .padding(.horizontal, 24)
            .padding(.vertical, 32)
        }
    }

    private func roleCard(
        title: String,
        subtitle: String,
        icon: String,
        tint: Color,
        action: @escaping () -> Void
    ) -> some View {
        Button(action: action) {
            HStack(spacing: 18) {
                ZStack {
                    RoundedRectangle(cornerRadius: 16, style: .continuous)
                        .fill(tint.opacity(0.16))
                        .frame(width: 56, height: 56)
                    Image(systemName: icon)
                        .font(.title2.weight(.semibold))
                        .foregroundStyle(tint)
                }
                VStack(alignment: .leading, spacing: 4) {
                    Text(title)
                        .font(.headline)
                        .foregroundStyle(BabyPalette.fg)
                    Text(subtitle)
                        .font(.subheadline)
                        .foregroundStyle(BabyPalette.muted)
                }
                Spacer()
                Image(systemName: "chevron.right")
                    .font(.subheadline.weight(.semibold))
                    .foregroundStyle(BabyPalette.muted)
            }
            .padding(20)
            .background(BabyPalette.surface, in: RoundedRectangle(cornerRadius: 22, style: .continuous))
            .overlay(
                RoundedRectangle(cornerRadius: 22, style: .continuous)
                    .strokeBorder(BabyPalette.divider, lineWidth: 1)
            )
        }
        .buttonStyle(.plain)
    }
}
