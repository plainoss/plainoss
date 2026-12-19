import BabyMonitorCore
import CoreImage.CIFilterBuiltins
import PlainOssUI
import SwiftUI

struct PairingView: View {
    @Bindable var model: AppModel
    @Environment(\.dismiss) private var dismiss
    @State private var showScanner = false

    private var canSubmitCode: Bool {
        Pairing.normaliseCode(model.enteredCode).count == Pairing.codeLength && !model.isPairingBusy
    }

    var body: some View {
        NavigationStack {
            ZStack {
                BabyPalette.bg.ignoresSafeArea()
                ScrollView {
                    VStack(spacing: 22) {
                        if model.role == .parent {
                            parentPairingContent
                        } else {
                            babyPairingContent
                        }
                    }
                    .padding(24)
                    .frame(maxWidth: 460)
                    .frame(maxWidth: .infinity)
                }
            }
            .navigationTitle(model.role == .parent ? L10n.tr("code_title") : L10n.tr("pair_show_title"))
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .confirmationAction) {
                    Button(L10n.tr("done")) {
                        model.dismissPairingSheet()
                        dismiss()
                    }
                }
            }
            .task {
                if model.role != .parent {
                    await model.prepareInvite()
                }
            }
        }
        .preferredColorScheme(.dark)
    }

    private var babyPairingContent: some View {
        VStack(spacing: 20) {
            if let check = model.pendingPairingCheck {
                VStack(alignment: .leading, spacing: 12) {
                    Text(L10n.tr("approve_title", model.pendingPairingName ?? L10n.tr("mode_parent")))
                        .font(.headline)
                        .foregroundStyle(BabyPalette.fg)
                    Text(L10n.tr("approve_check", check))
                        .font(.subheadline)
                        .foregroundStyle(BabyPalette.muted)
                    HStack(spacing: 12) {
                        Button(L10n.tr("approve_deny")) {
                            model.denyPendingPairing()
                        }
                        .frame(maxWidth: .infinity, minHeight: 44)
                        .background(BabyPalette.surfaceElevated, in: RoundedRectangle(cornerRadius: 12, style: .continuous))
                        .foregroundStyle(BabyPalette.fg)

                        Button(L10n.tr("approve_allow")) {
                            model.approvePendingPairing()
                            dismiss()
                        }
                        .frame(maxWidth: .infinity, minHeight: 44)
                        .background(BabyPalette.ok, in: RoundedRectangle(cornerRadius: 12, style: .continuous))
                        .foregroundStyle(Color.black)
                        .fontWeight(.semibold)
                    }
                }
                .padding(18)
                .background(BabyPalette.surface, in: RoundedRectangle(cornerRadius: 20, style: .continuous))
            } else {
                babyQrAndCodeContent
            }
        }
    }

    private var babyQrAndCodeContent: some View {
        VStack(spacing: 20) {
            if let qr = generateQRCode(from: model.currentInvitePayload) {
                Image(uiImage: qr)
                    .interpolation(.none)
                    .resizable()
                    .scaledToFit()
                    .frame(width: 210, height: 210)
                    .padding(16)
                    .background(Color.white, in: RoundedRectangle(cornerRadius: 20, style: .continuous))
            }

            Text(L10n.tr("pair_show_body"))
                .font(.subheadline)
                .foregroundStyle(BabyPalette.muted)
                .multilineTextAlignment(.center)

            VStack(spacing: 8) {
                Text(L10n.tr("pair_or_code"))
                    .font(.caption)
                    .foregroundStyle(BabyPalette.muted)

                if model.isPairingBusy && model.pairingCode.isEmpty {
                    HStack(spacing: 10) {
                        ProgressView()
                            .tint(BabyPalette.accent)
                        Text(L10n.tr("pair_preparing"))
                            .font(.subheadline)
                            .foregroundStyle(BabyPalette.muted)
                    }
                    .padding(.vertical, 8)
                } else {
                    Text(model.formattedPairingCode)
                        .font(.system(size: 32, weight: .bold, design: .monospaced))
                        .foregroundStyle(BabyPalette.accent)
                }

                if let error = model.pairingError {
                    Text(error)
                        .font(.footnote)
                        .foregroundStyle(BabyPalette.alert)
                        .multilineTextAlignment(.center)
                }

                Button {
                    model.refreshInvite()
                } label: {
                    Label(
                        model.pairingError == nil ? L10n.tr("pair_new_code") : L10n.tr("pair_retry"),
                        systemImage: "arrow.clockwise"
                    )
                    .font(.subheadline.weight(.medium))
                    .foregroundStyle(BabyPalette.accent)
                    .padding(.horizontal, 16)
                    .padding(.vertical, 10)
                }
                .plainGlassPill(interactive: true, fallbackFill: BabyPalette.surface)
                .disabled(model.isPairingBusy)
            }
            .frame(maxWidth: .infinity)
            .padding(18)
            .plainGlassSurface(cornerRadius: 20, fallbackFill: BabyPalette.surface)

            Text(L10n.tr("pair_waiting"))
                .font(.caption)
                .foregroundStyle(BabyPalette.muted)
        }
    }

    private var parentPairingContent: some View {
        VStack(spacing: 20) {
            if let checkNumber = model.waitingForApprovalCheck {
                waitingForApprovalView(checkNumber: checkNumber)
            } else if showScanner {
                VStack(spacing: 12) {
                    QrScannerRepresentable { raw in
                        Task {
                            let ok = await model.submitPairingPayload(raw)
                            if ok {
                                showScanner = false
                            }
                        }
                    }
                    .frame(height: 240)
                    .clipShape(RoundedRectangle(cornerRadius: 20, style: .continuous))

                    if model.isPairingBusy {
                        HStack(spacing: 8) {
                            ProgressView()
                                .tint(BabyPalette.accent)
                            Text(L10n.tr("joining"))
                                .font(.subheadline)
                                .foregroundStyle(BabyPalette.muted)
                        }
                    }

                    if let error = model.pairingError {
                        Text(error)
                            .font(.footnote)
                            .foregroundStyle(BabyPalette.alert)
                            .multilineTextAlignment(.center)
                    }

                    Button(L10n.tr("scan_type_code")) {
                        showScanner = false
                    }
                    .font(.subheadline.weight(.medium))
                    .foregroundStyle(BabyPalette.accent)
                }
            } else {
                Text(L10n.tr("code_body"))
                    .font(.subheadline)
                    .foregroundStyle(BabyPalette.muted)
                    .multilineTextAlignment(.center)

                TextField("123 456", text: $model.enteredCode)
                    .keyboardType(.numberPad)
                    .font(.title2.weight(.semibold).monospaced())
                    .multilineTextAlignment(.center)
                    .padding(14)
                    .background(BabyPalette.surface, in: RoundedRectangle(cornerRadius: 14, style: .continuous))
                    .foregroundStyle(BabyPalette.fg)
                    .frame(maxWidth: 240)
                    .onChange(of: model.enteredCode) { _, newValue in
                        let digits = Pairing.normaliseCode(newValue)
                        if digits != newValue.filter(\.isNumber) || digits.count > Pairing.codeLength {
                            model.enteredCode = digits
                        }
                        if model.pairingError != nil {
                            model.pairingError = nil
                        }
                    }
                    .onSubmit {
                        guard canSubmitCode else { return }
                        Task { await model.submitPairingCode() }
                    }

                if let error = model.pairingError {
                    Text(error)
                        .font(.footnote)
                        .foregroundStyle(BabyPalette.alert)
                        .multilineTextAlignment(.center)
                }

                Button {
                    Task { await model.submitPairingCode() }
                } label: {
                    HStack(spacing: 8) {
                        if model.isPairingBusy {
                            ProgressView()
                                .tint(Color.black)
                        }
                        Text(model.isPairingBusy ? L10n.tr("joining") : L10n.tr("picker_add"))
                            .fontWeight(.semibold)
                    }
                    .frame(maxWidth: 240, minHeight: 48)
                    .background(canSubmitCode ? BabyPalette.accent : BabyPalette.surfaceElevated, in: Capsule())
                    .foregroundStyle(canSubmitCode ? Color.black : BabyPalette.muted)
                }
                .disabled(!canSubmitCode)
                .accessibilityIdentifier("submit_pairing_code")

                Button {
                    showScanner = true
                } label: {
                    Label(L10n.tr("code_scan_instead"), systemImage: "qrcode.viewfinder")
                        .font(.subheadline.weight(.medium))
                        .foregroundStyle(BabyPalette.accent)
                        .padding(.horizontal, 16)
                        .padding(.vertical, 10)
                }
                .plainGlassPill(interactive: true, fallbackFill: BabyPalette.surface)
            }
        }
    }

    private func waitingForApprovalView(checkNumber: String) -> some View {
        VStack(spacing: 18) {
            ProgressView()
                .tint(BabyPalette.accent)
                .scaleEffect(1.2)
            Text(L10n.tr("wait_title"))
                .font(.headline)
                .foregroundStyle(BabyPalette.fg)
                .multilineTextAlignment(.center)
            Text(checkNumber)
                .font(.system(size: 40, weight: .bold, design: .monospaced))
                .foregroundStyle(BabyPalette.accent)
                .padding(.vertical, 8)
                .padding(.horizontal, 24)
                .background(BabyPalette.surface, in: RoundedRectangle(cornerRadius: 16, style: .continuous))
            Text(L10n.tr("wait_body"))
                .font(.subheadline)
                .foregroundStyle(BabyPalette.muted)
                .multilineTextAlignment(.center)
            Button(L10n.tr("done")) {
                model.dismissPairingSheet()
                dismiss()
            }
            .padding(.horizontal, 24)
            .padding(.vertical, 12)
            .background(BabyPalette.surfaceElevated, in: Capsule())
            .foregroundStyle(BabyPalette.fg)
        }
        .frame(maxWidth: .infinity)
        .padding(20)
        .plainGlassSurface(cornerRadius: 20, fallbackFill: BabyPalette.surface)
    }

    private func generateQRCode(from string: String) -> UIImage? {
        let context = CIContext()
        let filter = CIFilter.qrCodeGenerator()
        filter.message = Data(string.utf8)
        guard let output = filter.outputImage,
              let cg = context.createCGImage(output, from: output.extent) else {
            return nil
        }
        return UIImage(cgImage: cg)
    }
}
