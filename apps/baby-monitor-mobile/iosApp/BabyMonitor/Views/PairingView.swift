import BabyMonitorCore
import CoreImage.CIFilterBuiltins
import SwiftUI

struct PairingView: View {
    @Bindable var model: AppModel
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        NavigationStack {
            ZStack {
                BabyPalette.bg.ignoresSafeArea()
                VStack(spacing: 24) {
                    if let qr = generateQRCode(from: model.currentInvitePayload) {
                        Image(uiImage: qr)
                            .interpolation(.none)
                            .resizable()
                            .scaledToFit()
                            .frame(width: 210, height: 210)
                            .padding(16)
                            .background(Color.white, in: RoundedRectangle(cornerRadius: 20, style: .continuous))
                    }

                    VStack(spacing: 6) {
                        Text(model.formattedPairingCode)
                            .font(.system(size: 32, weight: .bold, design: .monospaced))
                            .foregroundStyle(BabyPalette.accent)
                        Text(L10n.tr("approve_body"))
                            .font(.subheadline)
                            .foregroundStyle(BabyPalette.muted)
                            .multilineTextAlignment(.center)
                    }

                    if model.role == .parent {
                        TextField("123 456", text: $model.enteredCode)
                            .keyboardType(.numberPad)
                            .font(.title3.monospaced())
                            .multilineTextAlignment(.center)
                            .padding(14)
                            .background(BabyPalette.surface, in: RoundedRectangle(cornerRadius: 14, style: .continuous))
                            .foregroundStyle(BabyPalette.fg)
                            .frame(maxWidth: 220)
                    }
                    Spacer()
                }
                .padding(24)
            }
            .navigationTitle(L10n.tr("picker_add"))
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .confirmationAction) {
                    Button(L10n.tr("done")) { dismiss() }
                }
            }
        }
        .preferredColorScheme(.dark)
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
