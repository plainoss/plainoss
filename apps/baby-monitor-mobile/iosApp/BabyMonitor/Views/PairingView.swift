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
                    Button(L10n.tr("done")) { dismiss() }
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
            if showScanner {
                VStack(spacing: 12) {
                    QrScannerRepresentable { raw in
                        if model.applyPairingPayload(raw) {
                            showScanner = false
                        }
                    }
                    .frame(height: 240)
                    .clipShape(RoundedRectangle(cornerRadius: 20, style: .continuous))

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
