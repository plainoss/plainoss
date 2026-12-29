import BabyMonitorCore
import PlainOssUI
import SwiftUI

struct RoleChoiceView: View {
    @Bindable var model: AppModel

    var body: some View {
        ZStack {
            BabyPalette.bg.ignoresSafeArea()
            GeometryReader { geo in
                ScrollView(showsIndicators: false) {
                    VStack(alignment: .leading, spacing: 20) {
                        HStack(spacing: 10) {
                            Image(systemName: "moon.stars.fill")
                                .font(.system(size: 24))
                                .foregroundStyle(BabyPalette.accent)
                            Text(L10n.tr("app_name"))
                                .font(.headline)
                                .foregroundStyle(BabyPalette.fg)
                                .fixedSize(horizontal: false, vertical: true)
                        }
                        .padding(.top, 10)

                        VStack(alignment: .leading, spacing: 10) {
                            Text(L10n.tr("role_title"))
                                .font(.largeTitle.weight(.bold))
                                .foregroundStyle(BabyPalette.fg)
                                .fixedSize(horizontal: false, vertical: true)
                            Text(L10n.tr("role_subtitle"))
                                .font(.subheadline)
                                .foregroundStyle(BabyPalette.muted)
                                .fixedSize(horizontal: false, vertical: true)
                        }
                        .padding(.top, 8)

                        VStack(spacing: 14) {
                            if model.hasPairedNursery {
                                resumeCard(
                                    title: L10n.tr("resume_baby_phone"),
                                    icon: "play.fill",
                                    tint: BabyPalette.accent
                                ) {
                                    model.resumeRole(.baby)
                                }
                            }
                            if !model.babyPhones.isEmpty {
                                resumeCard(
                                    title: L10n.tr("resume_parent_phone"),
                                    icon: "play.fill",
                                    tint: BabyPalette.ok
                                ) {
                                    model.resumeRole(.parent)
                                }
                            }
                            roleCard(
                                title: L10n.tr("mode_baby"),
                                subtitle: L10n.tr("role_nursery_hint"),
                                icon: "mic.fill",
                                tint: BabyPalette.accent
                            ) {
                                model.chooseRole(.baby)
                            }
                            roleCard(
                                title: L10n.tr("mode_parent"),
                                subtitle: L10n.tr("role_parent_hint"),
                                icon: "ear.fill",
                                tint: BabyPalette.ok
                            ) {
                                model.chooseRole(.parent)
                            }
                        }
                        .frame(maxWidth: 480)
                        Spacer(minLength: 16)
                        Text(L10n.tr("role_privacy"))
                            .font(.caption)
                            .foregroundStyle(BabyPalette.muted)
                            .multilineTextAlignment(.center)
                            .fixedSize(horizontal: false, vertical: true)
                            .frame(maxWidth: .infinity)
                            .padding(.horizontal, 16)
                    }
                    .padding(.horizontal, 24)
                    .padding(.vertical, 20)
                    .frame(maxWidth: 540)
                    .frame(minHeight: geo.size.height)
                    .frame(maxWidth: .infinity)
                }
            }
        }
    }

    private func resumeCard(
        title: String,
        icon: String,
        tint: Color,
        action: @escaping () -> Void
    ) -> some View {
        Button(action: action) {
            HStack(spacing: 14) {
                ZStack {
                    Circle()
                        .fill(tint.opacity(0.20))
                        .frame(width: 40, height: 40)
                    Image(systemName: icon)
                        .font(.subheadline.weight(.bold))
                        .foregroundStyle(tint)
                }
                Text(title)
                    .font(.headline)
                    .foregroundStyle(BabyPalette.fg)
                    .multilineTextAlignment(.leading)
                    .fixedSize(horizontal: false, vertical: true)
                Spacer(minLength: 8)
                Image(systemName: "chevron.forward")
                    .font(.subheadline.weight(.semibold))
                    .foregroundStyle(tint)
            }
            .padding(.horizontal, 18)
            .padding(.vertical, 14)
            .frame(minHeight: 56)
            .contentShape(RoundedRectangle(cornerRadius: 20, style: .continuous))
            .background(tint.opacity(0.10), in: RoundedRectangle(cornerRadius: 20, style: .continuous))
            .overlay(
                RoundedRectangle(cornerRadius: 20, style: .continuous)
                    .strokeBorder(tint.opacity(0.42), lineWidth: 1.5)
            )
        }
        .buttonStyle(.plain)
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
                        .multilineTextAlignment(.leading)
                        .fixedSize(horizontal: false, vertical: true)
                    Text(subtitle)
                        .font(.subheadline)
                        .foregroundStyle(BabyPalette.muted)
                        .multilineTextAlignment(.leading)
                        .fixedSize(horizontal: false, vertical: true)
                }
                Spacer(minLength: 8)
                Image(systemName: "chevron.forward")
                    .font(.subheadline.weight(.semibold))
                    .foregroundStyle(BabyPalette.muted)
            }
            .padding(20)
            .contentShape(RoundedRectangle(cornerRadius: 22, style: .continuous))
            .background(BabyPalette.surface, in: RoundedRectangle(cornerRadius: 22, style: .continuous))
            .overlay(
                RoundedRectangle(cornerRadius: 22, style: .continuous)
                    .strokeBorder(BabyPalette.divider, lineWidth: 1)
            )
        }
        .buttonStyle(.plain)
    }
}
