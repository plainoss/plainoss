import SwiftUI
import ArRulerCore

public struct UnitsSheetView: View {
    @Binding public var selectedUnit: DistanceUnit
    @Binding public var selectedAngleUnit: AngleUnit
    public let mode: MeasurementMode
    @Environment(\.dismiss) private var dismiss

    public init(
        selectedUnit: Binding<DistanceUnit>,
        selectedAngleUnit: Binding<AngleUnit>,
        mode: MeasurementMode = .distance
    ) {
        self._selectedUnit = selectedUnit
        self._selectedAngleUnit = selectedAngleUnit
        self.mode = mode
    }

    @ViewBuilder
    private var distanceSection: some View {
        Section {
            ForEach(DistanceUnit.allCases) { unit in
                Button {
                    selectedUnit = unit
                    dismiss()
                } label: {
                    HStack(spacing: 12) {
                        Image(systemName: unit == selectedUnit ? "largecircle.fill.circle" : "circle")
                            .font(.title3)
                            .foregroundStyle(unit == selectedUnit ? RulerTheme.lime : RulerTheme.muted)
                        VStack(alignment: .leading) {
                            Text(RulerViewModel.unitLocalizedName(unit))
                                .foregroundStyle(RulerTheme.onSurface)
                            Text(unit.symbol)
                                .font(.caption)
                                .foregroundStyle(RulerTheme.muted)
                        }
                        Spacer()
                    }
                }
                .accessibilityAddTraits(unit == selectedUnit ? .isSelected : [])
                .accessibilityIdentifier("units.distance.\(unit.rawValue)")
                .listRowBackground(RulerTheme.ink)
            }
        }
    }

    @ViewBuilder
    private var angleSection: some View {
        Section(L10n.string("settings_angle_units", default: "Angle units")) {
            ForEach(AngleUnit.allCases, id: \.self) { candidate in
                Button {
                    selectedAngleUnit = candidate
                    dismiss()
                } label: {
                    HStack(spacing: 12) {
                        Image(systemName: candidate == selectedAngleUnit ? "largecircle.fill.circle" : "circle")
                            .font(.title3)
                            .foregroundStyle(candidate == selectedAngleUnit ? RulerTheme.lime : RulerTheme.muted)
                        VStack(alignment: .leading) {
                            Text(
                                candidate == .degrees
                                    ? L10n.string("unit_degrees", default: "Degrees °")
                                    : L10n.string("unit_radians", default: "Radians")
                            )
                            .foregroundStyle(RulerTheme.onSurface)
                            Text(candidate.symbol)
                                .font(.caption)
                                .foregroundStyle(RulerTheme.muted)
                        }
                        Spacer()
                    }
                }
                .accessibilityAddTraits(candidate == selectedAngleUnit ? .isSelected : [])
                .accessibilityIdentifier("units.angle.\(candidate.rawValue)")
                .listRowBackground(RulerTheme.ink)
            }
        }
    }

    public var body: some View {
        NavigationStack {
            VStack(spacing: 0) {
                Text(L10n.string("unit_sheet_subtitle", default: "Your choice is saved for next time."))
                    .font(.subheadline)
                    .foregroundStyle(RulerTheme.muted)
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .padding(.horizontal, 20)
                    .padding(.top, 8)
                    .padding(.bottom, 4)

                List {
                    if mode == .angle {
                        angleSection
                        distanceSection
                    } else {
                        distanceSection
                        angleSection
                    }
                }
                .scrollContentBackground(.hidden)
            }
            .background(RulerTheme.panel.ignoresSafeArea())
            .navigationTitle(L10n.string("unit_sheet_title", default: "Measurement units"))
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .confirmationAction) {
                    Button(L10n.string("common_done", default: "Done")) { dismiss() }
                        .foregroundStyle(RulerTheme.lime)
                        .accessibilityIdentifier("units.doneButton")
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
                Section {
                    Button(L10n.string("settings_app_privacy", default: "Privacy policy")) {
                        if let url = URL(string: "https://github.com/plainoss/plainoss/blob/main/docs/ar-ruler-privacy.md") {
                            openURL(url)
                        }
                    }
                    .foregroundStyle(RulerTheme.lime)
                    .listRowBackground(RulerTheme.ink)
                } header: {
                    Text(L10n.string("settings_subtitle", default: "Simple tools. Nothing extra."))
                }

                if viewModel.developerTools {
                    Section {
                        Toggle(
                            isOn: Binding(
                                get: { viewModel.practiceEnabled },
                                set: { enabled in
                                    viewModel.setPractice(enabled)
                                    dismiss()
                                }
                            )
                        ) {
                            VStack(alignment: .leading, spacing: 2) {
                                Text(L10n.string("dev_practice_canvas_title", default: "Developer practice canvas"))
                                    .foregroundStyle(RulerTheme.onSurface)
                                Text(L10n.string("dev_debug_only", default: "Debug builds only"))
                                    .font(.caption)
                                    .foregroundStyle(RulerTheme.muted)
                            }
                        }
                        .tint(RulerTheme.lime)
                        .accessibilityLabel(L10n.string("dev_practice_canvas", default: "Practice canvas"))
                        .accessibilityIdentifier("settings.practiceToggle")
                        .listRowBackground(RulerTheme.ink)

                        if viewModel.isPractice {
                            Toggle(L10n.string("dev_snap_grid", default: "Snap to 0.5 m grid"), isOn: $viewModel.snapToGridEnabled)
                                .tint(RulerTheme.lime)
                                .accessibilityLabel(L10n.string("dev_snap_grid_description", default: "Snap to 0.5 meter grid"))
                                .accessibilityIdentifier("settings.snapToggle")
                                .listRowBackground(RulerTheme.ink)
                        }
                    } header: {
                        Text(L10n.string("dev_practice_canvas_title", default: "Developer practice canvas"))
                    }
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
                                    .frame(maxWidth: .infinity, minHeight: 44)
                                    .foregroundStyle(selected ? RulerTheme.ink : RulerTheme.onSurface)
                                    .background(selected ? RulerTheme.lime : RulerTheme.surfaceContainer, in: Capsule())
                            }
                            .buttonStyle(.plain)
                            .accessibilityIdentifier("settings.limit.\(limit)")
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

                Section(L10n.string("settings_angle_units", default: "Angle units")) {
                    Picker(L10n.string("settings_angle_units", default: "Angle units"), selection: $viewModel.angleUnit) {
                        Text(L10n.string("unit_degrees", default: "Degrees °")).tag(AngleUnit.degrees)
                        Text(L10n.string("unit_radians", default: "Radians")).tag(AngleUnit.radians)
                    }
                    .pickerStyle(.segmented)
                    .accessibilityIdentifier("settings.anglePicker")
                    .listRowBackground(RulerTheme.ink)
                }

                if viewModel.developerTools {
                    Section {
                        ForEach(MeasurementPresets.all) { preset in
                            Button(preset.label) {
                                viewModel.loadPreset(preset)
                                dismiss()
                            }
                            .foregroundStyle(RulerTheme.lime)
                            .accessibilityIdentifier("settings.preset.\(preset.id)")
                            .listRowBackground(RulerTheme.ink)
                        }
                    } header: {
                        Text(L10n.string("dev_samples_title", default: "Developer samples"))
                    } footer: {
                        Text(L10n.string("dev_samples_body", default: "Samples open in the practice canvas."))
                    }
                }

                Section(L10n.string("settings_guidance_title", default: "A little guidance")) {
                    Text(L10n.string("settings_guidance_body", default: "Move your device slowly over a well-lit, textured surface and tap + to place points."))
                        .font(.footnote)
                        .foregroundStyle(RulerTheme.muted)
                        .listRowBackground(RulerTheme.ink)
                }
            }
            .scrollContentBackground(.hidden)
            .background(RulerTheme.panel.ignoresSafeArea())
            .navigationTitle(L10n.string("settings_title", default: "Settings"))
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .confirmationAction) {
                    Button(L10n.string("common_done", default: "Done")) { dismiss() }
                        .foregroundStyle(RulerTheme.lime)
                        .accessibilityIdentifier("settings.doneButton")
                }
            }
            .alert(
                L10n.plural("settings_limit_confirm_title", count: viewModel.pendingLimit ?? 20, default: "Keep the latest %@ measurements?", "\(viewModel.pendingLimit ?? 20)"),
                isPresented: Binding(
                    get: { viewModel.pendingLimit != nil },
                    set: { if !$0 { viewModel.pendingLimit = nil } }
                )
            ) {
                Button(L10n.string("settings_limit_confirm_action", default: "Delete older measurements"), role: .destructive) {
                    if let limit = viewModel.pendingLimit {
                        viewModel.updateHistory(viewModel.history, limit: limit)
                    }
                }
                .disabled(viewModel.saving)
                Button(L10n.string("common_cancel", default: "Cancel"), role: .cancel) {
                    viewModel.pendingLimit = nil
                }
            } message: {
                let limit = viewModel.pendingLimit ?? viewModel.history.count
                let deleted = max(0, viewModel.history.count - limit)
                Text(L10n.plural(
                    "settings_limit_confirm_body",
                    count: deleted,
                    default: "This deletes \(deleted) older measurements and their photos.",
                    "\(deleted)"
                ))
            }
        }
    }
}
