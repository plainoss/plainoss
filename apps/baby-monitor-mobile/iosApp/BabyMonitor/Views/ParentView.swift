import BabyMonitorCore
import PlainOssUI
import SwiftUI

struct ParentView: View {
    @Bindable var model: AppModel

    private var statusColor: Color {
        switch model.sessionState {
        case .quiet: return BabyPalette.ok
        case .stirring: return BabyPalette.warn
        case .alert: return BabyPalette.alert
        }
    }

    var body: some View {
        ZStack {
            BabyPalette.bg.ignoresSafeArea()
            ScrollView {
                VStack(spacing: 20) {
                    header
                    monitorHero
                    if model.howlCutDb > 0 {
                        howlBanner
                    }
                    hearsCard
                    controlsGrid
                    babyPhonesSection
                }
                .padding(.horizontal, 20)
                .padding(.vertical, 16)
                .frame(maxWidth: 640)
                .frame(maxWidth: .infinity)
            }
        }
    }

    private var header: some View {
        HStack {
            Button {
                model.returnToRoleChoice()
            } label: {
                Image(systemName: "chevron.left")
                    .font(.headline)
                    .foregroundStyle(BabyPalette.fg)
                    .frame(width: 44, height: 44)
                    .background(BabyPalette.surface, in: Circle())
            }
            .accessibilityLabel(L10n.tr("back"))

            Spacer()
            Text(L10n.tr("mode_parent"))
                .font(.headline)
                .foregroundStyle(BabyPalette.fg)
            Spacer()

            HStack(spacing: 8) {
                Button {
                    model.showPairing = true
                } label: {
                    Image(systemName: "plus")
                        .font(.headline)
                        .foregroundStyle(BabyPalette.fg)
                        .frame(width: 44, height: 44)
                        .background(BabyPalette.surface, in: Circle())
                }
                .accessibilityLabel(L10n.tr("picker_add"))

                Button {
                    model.showSettings = true
                } label: {
                    Image(systemName: "gearshape.fill")
                        .font(.headline)
                        .foregroundStyle(BabyPalette.fg)
                        .frame(width: 44, height: 44)
                        .background(BabyPalette.surface, in: Circle())
                }
                .accessibilityLabel(L10n.tr("settings"))
            }
        }
    }

    private var monitorHero: some View {
        VStack(spacing: 14) {
            ZStack {
                Circle()
                    .fill(statusColor.opacity(0.14))
                    .frame(width: 148, height: 148)
                    .overlay(Circle().strokeBorder(statusColor, lineWidth: 2.5))
                Image(systemName: model.sessionState == .alert ? "bell.and.waves.left.and.right.fill" : "ear.fill")
                    .font(.system(size: 48, weight: .semibold))
                    .foregroundStyle(statusColor)
            }
            Text(
                model.sessionState == .alert
                    ? L10n.tr("alert_crying", model.activeBabyName)
                    : L10n.tr("hears_now", model.heardLabel(model.heard))
            )
            .font(.title3.weight(.semibold))
            .foregroundStyle(BabyPalette.fg)
            .multilineTextAlignment(.center)

            Text(L10n.tr("mode_alerts", model.alertModeTitle(model.settings.alertMode)))
                .font(.subheadline)
                .foregroundStyle(BabyPalette.muted)

            if model.sessionState == .alert {
                HStack(spacing: 12) {
                    Button(L10n.tr("alert_going")) {
                        model.acknowledgeAlert()
                    }
                    .padding(.horizontal, 20)
                    .padding(.vertical, 12)
                    .background(BabyPalette.accent, in: Capsule())
                    .foregroundStyle(Color.black)
                    .fontWeight(.semibold)

                    Button(L10n.tr("alert_snooze")) {
                        model.acknowledgeAlert()
                    }
                    .padding(.horizontal, 16)
                    .padding(.vertical, 12)
                    .background(BabyPalette.surfaceElevated, in: Capsule())
                    .foregroundStyle(BabyPalette.fg)
                }
            }
        }
        .frame(maxWidth: .infinity)
        .padding(24)
        .background(BabyPalette.surface, in: RoundedRectangle(cornerRadius: 24, style: .continuous))
    }

    private var howlBanner: some View {
        HStack {
            Image(systemName: "speaker.wave.1.fill")
                .foregroundStyle(BabyPalette.warn)
            Text(L10n.tr("st_dropped_title"))
                .font(.subheadline)
                .foregroundStyle(BabyPalette.fg)
            Spacer()
            Button(L10n.tr("done")) {
                model.restoreHowlVolume()
            }
            .foregroundStyle(BabyPalette.accent)
            .fontWeight(.semibold)
        }
        .padding(14)
        .background(BabyPalette.warn.opacity(0.14), in: RoundedRectangle(cornerRadius: 16, style: .continuous))
    }

    private var hearsCard: some View {
        HStack {
            Label(L10n.tr("hears_detail_title"), systemImage: "waveform.path.ecg")
                .font(.subheadline.weight(.medium))
                .foregroundStyle(BabyPalette.fg)
            Spacer()
            Text(model.heardLabel(model.heard))
                .font(.subheadline)
                .foregroundStyle(BabyPalette.accent)
        }
        .padding(16)
        .background(BabyPalette.surface, in: RoundedRectangle(cornerRadius: 18, style: .continuous))
    }

    private var controlsGrid: some View {
        HStack(spacing: 12) {
            Button {
                model.isTalking.toggle()
            } label: {
                VStack(spacing: 6) {
                    Image(systemName: model.isTalking ? "mic.fill" : "mic")
                        .font(.title3)
                    Text(L10n.tr("act_talk"))
                        .font(.caption.weight(.medium))
                        .lineLimit(1)
                }
                .frame(maxWidth: .infinity, minHeight: 72)
                .foregroundStyle(model.isTalking ? Color.black : BabyPalette.fg)
                .background(
                    model.isTalking ? BabyPalette.accent : BabyPalette.surface,
                    in: RoundedRectangle(cornerRadius: 18, style: .continuous)
                )
            }

            Button {
                model.isVideoActive.toggle()
            } label: {
                VStack(spacing: 6) {
                    Image(systemName: model.isVideoActive ? "video.fill" : "video")
                        .font(.title3)
                    Text(L10n.tr("act_watch"))
                        .font(.caption.weight(.medium))
                }
                .frame(maxWidth: .infinity, minHeight: 72)
                .foregroundStyle(model.isVideoActive ? BabyPalette.ok : BabyPalette.fg)
                .background(BabyPalette.surface, in: RoundedRectangle(cornerRadius: 18, style: .continuous))
            }

            Button {
                model.triggerTestAlert()
            } label: {
                VStack(spacing: 6) {
                    Image(systemName: "bell.badge")
                        .font(.title3)
                    Text(L10n.tr("alert_test"))
                        .font(.caption.weight(.medium))
                }
                .frame(maxWidth: .infinity, minHeight: 72)
                .foregroundStyle(BabyPalette.accent)
                .background(BabyPalette.surface, in: RoundedRectangle(cornerRadius: 18, style: .continuous))
            }
        }
    }

    private var babyPhonesSection: some View {
        VStack(alignment: .leading, spacing: 10) {
            Text(L10n.tr("mode_baby"))
                .font(.footnote.weight(.semibold))
                .foregroundStyle(BabyPalette.muted)
                .padding(.horizontal, 4)

            if model.babyPhones.isEmpty {
                Button {
                    model.showPairing = true
                } label: {
                    HStack {
                        Image(systemName: "qrcode.viewfinder")
                            .foregroundStyle(BabyPalette.accent)
                        Text(L10n.tr("picker_add"))
                            .foregroundStyle(BabyPalette.fg)
                        Spacer()
                        Image(systemName: "chevron.right")
                            .foregroundStyle(BabyPalette.muted)
                    }
                    .padding(16)
                    .background(BabyPalette.surface, in: RoundedRectangle(cornerRadius: 18, style: .continuous))
                }
            } else {
                ForEach(model.babyPhones) { phone in
                    HStack {
                        Circle()
                            .fill(phone.status == .listening ? BabyPalette.ok : BabyPalette.muted)
                            .frame(width: 10, height: 10)
                        VStack(alignment: .leading, spacing: 2) {
                            Text(phone.name)
                                .font(.body.weight(.medium))
                                .foregroundStyle(BabyPalette.fg)
                            Text(phone.status == .listening ? L10n.tr("nursery_listening") : L10n.tr("bp_checking"))
                                .font(.caption)
                                .foregroundStyle(BabyPalette.muted)
                        }
                        Spacer()
                        if model.activeRoomId == phone.roomId {
                            Image(systemName: "checkmark.circle.fill")
                                .foregroundStyle(BabyPalette.ok)
                        }
                    }
                    .padding(16)
                    .background(BabyPalette.surface, in: RoundedRectangle(cornerRadius: 18, style: .continuous))
                }
            }
        }
    }
}
