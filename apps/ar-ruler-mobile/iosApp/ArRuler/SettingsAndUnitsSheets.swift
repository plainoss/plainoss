import ArRulerShared
import PlainOssUI
import SwiftUI

struct UnitsSheetView: View {
    let selectedUnit: DistanceUnit
    let onSelect: (DistanceUnit) -> Void
    let onDismiss: () -> Void

    var body: some View {
        NavigationStack {
            List {
                Section {
                    ForEach(DistanceUnit.allCases, id: \.self) { unit in
                        Button {
                            onSelect(unit)
                        } label: {
                            HStack {
                                VStack(alignment: .leading, spacing: 2) {
                                    Text(RulerStrings.unitName(unit))
                                        .foregroundStyle(RulerColors.onSurface)
                                    Text(unit.symbol)
                                        .font(.caption)
                                        .foregroundStyle(RulerColors.muted)
                                }
                                Spacer()
                                if unit == selectedUnit {
                                    Image(systemName: "checkmark")
                                        .foregroundStyle(RulerColors.lime)
                                        .fontWeight(.semibold)
                                }
                            }
                        }
                        .listRowBackground(RulerColors.panel)
                    }
                } header: {
                    Text(RulerStrings.localized("unit_sheet_subtitle"))
                        .foregroundStyle(RulerColors.muted)
                }
            }
            .scrollContentBackground(.hidden)
            .background(RulerColors.ink.ignoresSafeArea())
            .navigationTitle(RulerStrings.localized("unit_sheet_title"))
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button {
                        onDismiss()
                    } label: {
                        Image(systemName: "xmark")
                    }
                    .accessibilityLabel(RulerStrings.localized("common_close"))
                }
            }
        }
        .preferredColorScheme(.dark)
        .environment(\.colorScheme, .dark)
        .tint(RulerColors.lime)
    }
}

struct SettingsSheetView: View {
    let state: RulerUiState
    let onAction: (RulerUiAction) -> Void
    let onDismiss: () -> Void

    @Environment(\.dynamicTypeSize) private var dynamicTypeSize

    private var historySubtitle: String {
        if state.needsHistoryLimitChoice {
            return RulerStrings.pluralStringArg("settings_history_limit_choose", count: state.history.count)
        }
        return RulerStrings.pluralStringArg("settings_history_limit_body", count: Int(state.historyLimit))
    }

    private var guidanceLines: [String] {
        RulerStrings.localized("settings_guidance_body")
            .split(separator: "\n")
            .map { $0.trimmingCharacters(in: .whitespacesAndNewlines) }
            .filter { !$0.isEmpty }
    }

    var body: some View {
        NavigationStack {
            Form {
                Section {
                    Link(destination: URL(string: "https://github.com/plainoss/plainoss/blob/main/docs/ar-ruler-privacy.md")!) {
                        HStack {
                            Text(RulerStrings.localized("settings_app_privacy"))
                                .foregroundStyle(RulerColors.lime)
                            Spacer()
                            Image(systemName: "arrow.up.right")
                                .font(.caption)
                                .foregroundStyle(RulerColors.muted)
                        }
                    }
                } header: {
                    Text(RulerStrings.localized("settings_subtitle"))
                        .foregroundStyle(RulerColors.muted)
                }
                .listRowBackground(RulerColors.panel)

                Section {
                    if dynamicTypeSize.isAccessibilitySize {
                        WrappingFlowLayout(spacing: 8) {
                            ForEach(HistoryLimit.shared.CHOICES, id: \.self) { choice in
                                let val = choice.intValue
                                let isSelected = !state.needsHistoryLimitChoice && Int(state.historyLimit) == val
                                Button {
                                    onAction(RulerUiActionSelectHistoryLimit(limit: Int32(val)))
                                } label: {
                                    Text("\(val)")
                                        .font(.subheadline.weight(.semibold))
                                        .monospacedDigit()
                                        .foregroundStyle(isSelected ? RulerColors.ink : RulerColors.onSurface)
                                        .padding(.horizontal, 14)
                                        .padding(.vertical, 8)
                                        .background(
                                            Capsule().fill(isSelected ? RulerColors.lime : RulerColors.surfaceContainer)
                                        )
                                }
                                .buttonStyle(.plain)
                            }
                        }
                    } else {
                        Picker(
                            RulerStrings.localized("settings_history_limit"),
                            selection: Binding(
                                get: { state.needsHistoryLimitChoice ? -1 : Int(state.historyLimit) },
                                set: { newValue in
                                    if newValue > 0 {
                                        onAction(RulerUiActionSelectHistoryLimit(limit: Int32(newValue)))
                                    }
                                }
                            )
                        ) {
                            ForEach(HistoryLimit.shared.CHOICES, id: \.self) { choice in
                                Text("\(choice.intValue)").tag(choice.intValue)
                            }
                        }
                        .pickerStyle(.segmented)
                    }
                    Text(historySubtitle)
                        .font(.caption)
                        .monospacedDigit()
                        .foregroundStyle(RulerColors.muted)

                    if let pending = state.pendingLimit?.intValue {
                        let deleted = max(0, state.history.count - pending)
                        VStack(alignment: .leading, spacing: 6) {
                            Text(RulerStrings.pluralStringArg("settings_limit_confirm_title", count: pending))
                                .font(.subheadline.weight(.semibold))
                                .monospacedDigit()
                                .foregroundStyle(RulerColors.onSurface)
                            Text(RulerStrings.pluralStringArg("settings_limit_confirm_body", count: deleted))
                                .font(.caption)
                                .monospacedDigit()
                                .foregroundStyle(RulerColors.muted)
                            WrappingFlowLayout(spacing: 16) {
                                Button(RulerStrings.localized("settings_limit_confirm_action"), role: .destructive) {
                                    onAction(RulerUiActionConfirmHistoryLimit())
                                }
                                .disabled(state.saving)
                                Button(RulerStrings.localized("common_cancel")) {
                                    onAction(RulerUiActionDismissHistoryLimit())
                                }
                                .foregroundStyle(RulerColors.lime)
                            }
                            .font(.subheadline.weight(.medium))
                        }
                        .padding(.vertical, 4)
                    }
                } header: {
                    Text(RulerStrings.localized("settings_history_limit"))
                }
                .listRowBackground(RulerColors.panel)

                Section {
                    if dynamicTypeSize.isAccessibilitySize {
                        WrappingFlowLayout(spacing: 8) {
                            ForEach(AngleUnit.allCases, id: \.self) { unit in
                                let isSelected = state.angleUnit == unit
                                Button {
                                    onAction(RulerUiActionSelectAngleUnit(angleUnit: unit))
                                } label: {
                                    Text(RulerStrings.angleUnitName(unit))
                                        .font(.subheadline.weight(.semibold))
                                        .foregroundStyle(isSelected ? RulerColors.ink : RulerColors.onSurface)
                                        .padding(.horizontal, 14)
                                        .padding(.vertical, 8)
                                        .background(
                                            Capsule().fill(isSelected ? RulerColors.lime : RulerColors.surfaceContainer)
                                        )
                                }
                                .buttonStyle(.plain)
                            }
                        }
                    } else {
                        Picker(
                            RulerStrings.localized("settings_angle_units"),
                            selection: Binding(
                                get: { state.angleUnit },
                                set: { onAction(RulerUiActionSelectAngleUnit(angleUnit: $0)) }
                            )
                        ) {
                            ForEach(AngleUnit.allCases, id: \.self) { unit in
                                Text(RulerStrings.angleUnitName(unit)).tag(unit)
                            }
                        }
                        .pickerStyle(.segmented)
                    }
                } header: {
                    Text(RulerStrings.localized("settings_angle_units"))
                }
                .listRowBackground(RulerColors.panel)

                Section {
                    VStack(alignment: .leading, spacing: 8) {
                        ForEach(Array(guidanceLines.enumerated()), id: \.offset) { _, line in
                            Text(line)
                                .font(.subheadline)
                                .foregroundStyle(RulerColors.muted)
                                .fixedSize(horizontal: false, vertical: true)
                        }
                    }
                    .padding(.vertical, 2)
                } header: {
                    Text(RulerStrings.localized("settings_guidance_title"))
                }
                .listRowBackground(RulerColors.panel)
            }
            .scrollContentBackground(.hidden)
            .background(RulerColors.ink.ignoresSafeArea())
            .navigationTitle(RulerStrings.localized("settings_title"))
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button {
                        onDismiss()
                    } label: {
                        Image(systemName: "xmark")
                    }
                    .accessibilityLabel(RulerStrings.localized("common_close"))
                }
            }
        }
        .preferredColorScheme(.dark)
        .environment(\.colorScheme, .dark)
        .tint(RulerColors.lime)
    }
}
