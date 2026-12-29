import BabyMonitorCore
import PlainOssUI
import SwiftUI

/// In-session modal sheet for adding another phone from `NurseryView` or `ParentView`.
/// Reuses the same onboarding pairing components (`NurseryPairContent`, `ParentScanContent`, `ParentCodeContent`).
struct PairingView: View {
    @Bindable var model: AppModel
    @Environment(\.dismiss) private var dismiss
    @State private var showCodeEntry = false

    private var titleKey: String {
        if model.role == .parent {
            return showCodeEntry ? "code_title" : "scan_title"
        }
        return "pair_show_title"
    }

    var body: some View {
        NavigationStack {
            ZStack {
                BabyPalette.bg.ignoresSafeArea()
                Group {
                    if model.role == .parent {
                        if let checkNumber = model.waitingForApprovalCheck {
                            WaitingForApprovalContent(checkNumber: checkNumber) {
                                model.cancelParentJoin()
                                model.dismissPairingSheet()
                                dismiss()
                            }
                        } else if showCodeEntry {
                            ParentCodeContent(
                                model: model,
                                onScanInstead: { showCodeEntry = false },
                                onBack: nil
                            )
                        } else {
                            ParentScanContent(
                                model: model,
                                onTypeCode: { showCodeEntry = true },
                                onBack: nil
                            )
                        }
                    } else {
                        NurseryPairContent(
                            model: model,
                            onBack: nil,
                            onApproved: {
                                model.dismissPairingSheet()
                                dismiss()
                            }
                        )
                    }
                }
                .padding(24)
                .frame(maxWidth: 480)
                .frame(maxWidth: .infinity, maxHeight: .infinity)
            }
            .navigationTitle(L10n.tr(titleKey))
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .confirmationAction) {
                    Button(L10n.tr("done")) {
                        if model.waitingForApprovalCheck != nil {
                            model.cancelParentJoin()
                        }
                        model.dismissPairingSheet()
                        dismiss()
                    }
                }
            }
            .task {
                if model.role != .parent {
                    await model.ensureRoomInvite()
                }
            }
        }
        .preferredColorScheme(.dark)
    }
}
