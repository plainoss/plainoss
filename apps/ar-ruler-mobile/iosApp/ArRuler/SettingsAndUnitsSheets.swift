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
                        .listRowBackground(RulerColors.ink)
                    }
                } header: {
                    Text(RulerStrings.localized("unit_sheet_subtitle"))
                        .foregroundStyle(RulerColors.muted)
                }
            }
            .scrollContentBackground(.hidden)
            .background(RulerColors.panel.ignoresSafeArea())
            .navigationTitle(RulerStrings.localized("unit_sheet_title"))
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button {
                        onDismiss()
                    } label: {
                        Image(systemName: "xmark")
                    }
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

    private var historySubtitle: String {
        if state.needsHistoryLimitChoice {
            return RulerStrings.pluralStringArg("settings_history_limit_choose", count: state.history.count)
        }
        return RulerStrings.pluralStringArg("settings_history_limit_body", count: Int(state.historyLimit))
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
                .listRowBackground(RulerColors.ink)

                Section {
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
                    Text(historySubtitle)
                        .font(.caption)
                        .foregroundStyle(RulerColors.muted)
                } header: {
                    Text(RulerStrings.localized("settings_history_limit"))
                }
                .listRowBackground(RulerColors.ink)

                Section {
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
                } header: {
                    Text(RulerStrings.localized("settings_angle_units"))
                }
                .listRowBackground(RulerColors.ink)

                Section {
                    Text(RulerStrings.localized("settings_guidance_body"))
                        .font(.subheadline)
                        .foregroundStyle(RulerColors.muted)
                        .fixedSize(horizontal: false, vertical: true)
                } header: {
                    Text(RulerStrings.localized("settings_guidance_title"))
                }
                .listRowBackground(RulerColors.ink)
            }
            .scrollContentBackground(.hidden)
            .background(RulerColors.panel.ignoresSafeArea())
            .navigationTitle(RulerStrings.localized("settings_title"))
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button {
                        onDismiss()
                    } label: {
                        Image(systemName: "xmark")
                    }
                }
            }
        }
        .preferredColorScheme(.dark)
        .environment(\.colorScheme, .dark)
        .tint(RulerColors.lime)
    }
}
