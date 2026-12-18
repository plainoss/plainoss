import SwiftUI
import ArRulerCore

public struct UnitsSheetView: View {
    @Binding public var selectedUnit: DistanceUnit
    @Environment(\.dismiss) private var dismiss

    public init(selectedUnit: Binding<DistanceUnit>) {
        self._selectedUnit = selectedUnit
    }

    public var body: some View {
        NavigationStack {
            List(DistanceUnit.allCases) { unit in
                Button {
                    selectedUnit = unit
                    dismiss()
                } label: {
                    HStack {
                        VStack(alignment: .leading) {
                            Text(RulerViewModel.unitLocalizedName(unit))
                                .foregroundStyle(RulerTheme.onSurface)
                            Text(unit.symbol)
                                .font(.caption)
                                .foregroundStyle(RulerTheme.muted)
                        }
                        Spacer()
                        if unit == selectedUnit {
                            Image(systemName: "checkmark")
                                .foregroundStyle(RulerTheme.lime)
                        }
                    }
                }
                .listRowBackground(RulerTheme.ink)
            }
            .scrollContentBackground(.hidden)
            .background(RulerTheme.panel.ignoresSafeArea())
            .navigationTitle(L10n.string("unit_sheet_title", default: "Measurement units"))
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .confirmationAction) {
                    Button(L10n.string("common_ok", default: "Done")) { dismiss() }
                        .foregroundStyle(RulerTheme.lime)
                }
            }
        }
    }
}

public struct SettingsSheetView: View {
    @Bindable public var viewModel: RulerViewModel
    @Environment(\.dismiss) private var dismiss
    @Environment(\.openURL) private var openURL

    public init(viewModel: RulerViewModel) {
        self.viewModel = viewModel
    }

    public var body: some View {
        NavigationStack {
            Form {
                Section(L10n.string("settings_angle_units", default: "Angle units")) {
                    Picker(L10n.string("settings_angle_units", default: "Angle units"), selection: $viewModel.angleUnit) {
                        Text(L10n.string("unit_degrees", default: "Degrees °")).tag(AngleUnit.degrees)
                        Text(L10n.string("unit_radians", default: "Radians")).tag(AngleUnit.radians)
                    }
                    .pickerStyle(.segmented)
                    .listRowBackground(RulerTheme.ink)
                }

                Section {
                    HStack(spacing: 8) {
                        ForEach(MeasurementStore.historyLimits, id: \.self) { limit in
                            let selected = !viewModel.choosingInitialLimit && viewModel.historyLimit == limit
                            Button {
                                if viewModel.history.count > limit {
                                    viewModel.pendingLimit = limit
                                } else {
                                    viewModel.updateHistory(viewModel.history, limit: limit)
                                }
                            } label: {
                                Text("\(limit)")
                                    .font(.subheadline.weight(.semibold))
                                    .frame(maxWidth: .infinity, minHeight: 36)
                                    .foregroundStyle(selected ? RulerTheme.ink : RulerTheme.onSurface)
                                    .background(selected ? RulerTheme.lime : RulerTheme.surfaceContainer, in: Capsule())
                            }
                            .buttonStyle(.plain)
                        }
                    }
                    .listRowBackground(RulerTheme.ink)
                } header: {
                    Text(L10n.string("settings_history_limit", default: "History limit"))
                } footer: {
                    Text(L10n.plural(
                        viewModel.choosingInitialLimit ? "settings_history_limit_choose" : "settings_history_limit_body",
                        count: viewModel.choosingInitialLimit ? viewModel.history.count : viewModel.historyLimit,
                        default: "Keep up to \(viewModel.historyLimit) saved measurements.",
                        "\(viewModel.choosingInitialLimit ? viewModel.history.count : viewModel.historyLimit)"
                    ))
                }

                if viewModel.developerTools {
                    Section(L10n.string("dev_practice_canvas_title", default: "Practice canvas")) {
                        Toggle(
                            L10n.string("dev_practice_canvas_title", default: "Practice canvas"),
                            isOn: Binding(
                                get: { viewModel.practiceEnabled },
                                set: { enabled in
                                    viewModel.setPractice(enabled)
                                    dismiss()
                                }
                            )
                        )
                        .tint(RulerTheme.lime)
                        .listRowBackground(RulerTheme.ink)

                        if viewModel.isPractice {
                            Toggle(L10n.string("dev_snap_grid", default: "Snap to grid"), isOn: $viewModel.snapToGridEnabled)
                                .tint(RulerTheme.lime)
                                .listRowBackground(RulerTheme.ink)
                        }
                    }

                    Section(L10n.string("dev_samples_title", default: "Sample measurements")) {
                        ForEach(MeasurementPresets.all) { preset in
                            Button(preset.label) {
                                viewModel.loadPreset(preset)
                                dismiss()
                            }
                            .foregroundStyle(RulerTheme.lime)
                            .listRowBackground(RulerTheme.ink)
                        }
                    }
                }

                Section(L10n.string("settings_guidance_title", default: "How to measure")) {
                    Text(L10n.string("settings_guidance_body", default: "Move your device slowly over a well-lit, textured surface and tap + to place points."))
                        .font(.footnote)
                        .foregroundStyle(RulerTheme.muted)
                        .listRowBackground(RulerTheme.ink)

                    Button(L10n.string("settings_app_privacy", default: "Privacy policy")) {
                        if let url = URL(string: "https://github.com/plainoss/plainoss/blob/main/docs/ar-ruler-privacy.md") {
                            openURL(url)
                        }
                    }
                    .foregroundStyle(RulerTheme.lime)
                    .listRowBackground(RulerTheme.ink)
                }
            }
            .scrollContentBackground(.hidden)
            .background(RulerTheme.panel.ignoresSafeArea())
            .navigationTitle(L10n.string("settings_title", default: "Settings"))
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .confirmationAction) {
                    Button(L10n.string("common_ok", default: "Done")) { dismiss() }
                        .foregroundStyle(RulerTheme.lime)
                }
            }
            .alert(
                L10n.plural("settings_limit_confirm_title", count: viewModel.pendingLimit ?? 20, default: "Keep the latest %@ measurements?", "\(viewModel.pendingLimit ?? 20)"),
                isPresented: Binding(
                    get: { viewModel.pendingLimit != nil },
                    set: { if !$0 { viewModel.pendingLimit = nil } }
                )
            ) {
                Button(L10n.string("settings_limit_confirm_action", default: "Delete older records"), role: .destructive) {
                    if let limit = viewModel.pendingLimit {
                        viewModel.updateHistory(viewModel.history, limit: limit)
                    }
                }
                Button(L10n.string("common_cancel", default: "Cancel"), role: .cancel) {
                    viewModel.pendingLimit = nil
                }
            }
        }
    }
}
