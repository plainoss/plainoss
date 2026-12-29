import PlainOssUI
import SwiftUI
import TunerCore
import UIKit

enum TunerAction: Sendable {
    case startListening
    case stopListening
    case stopTone
    case selectTuning(id: String)
    case setMode(DetectMode)
    case selectString(index: Int)
    case tuneAgain
    case playReference(index: Int)
    case playNote(midi: Int)
    case saveCustomTuning(Tuning)
    case deleteCustomTuning(id: String)
    case restoreCustomTuning(Tuning, select: Bool)
    case setA4(Int)
    case setDisplayStyle(DisplayStyle)
    case setTolerance(Int)
    case setAutoAdvance(Bool)
    case setHaptics(Bool)
    case setLockSound(Bool)
    case setKeepScreenOn(Bool)
    case setToneKind(ToneKind)
    case setNoteNaming(NoteNaming)
    case setLeftHanded(Bool)
    case setTheme(ThemeChoice)
    case navigate(to: TunerRoute)
    case navigateBack
}

struct ReferenceView: View {
    let tuning: Tuning
    let naming: NoteNaming
    let onPlay: (Int) -> Void
    let showUseMic: Bool
    let onUseMic: () -> Void
    var onStopTone: () -> Void = {}

    @Environment(\.tunerColors) private var colors
    @Environment(\.windowWidthClass) private var widthClass
    @State private var playing: Int?

    private var columns: [GridItem] {
        let count = widthClass == .compact ? 2 : 3
        return Array(repeating: GridItem(.flexible(), spacing: 12), count: count)
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 12) {
            Text(TunerStrings.localized("ref_body"))
                .foregroundStyle(colors.muted)
                .padding(.horizontal, 20)

            Text(TunerStrings.localized("ref_hint"))
                .font(.system(size: 12))
                .foregroundStyle(colors.muted)
                .padding(.horizontal, 20)

            ScrollView {
                LazyVGrid(columns: columns, spacing: 12) {
                    ForEach(0..<tuning.strings, id: \.self) { idx in
                        let midi = tuning.notes[idx]
                        let active = playing == idx
                        Button {
                            playing = idx
                            onPlay(idx)
                        } label: {
                            VStack(spacing: 4) {
                                Text(naming.letter(NoteName.of(midi).pitchClass))
                                    .font(.system(size: 32, weight: .black))
                                    .foregroundStyle(active ? colors.tuned : colors.onSurface)
                                Text(
                                    TunerStrings.formatted("custom_string", Int64(tuning.stringNumber(idx)))
                                        + " · "
                                        + naming.name(midi)
                                )
                                .font(.system(size: 11, design: .monospaced))
                                .foregroundStyle(colors.muted)
                                .environment(\.layoutDirection, .leftToRight)
                            }
                            .frame(maxWidth: .infinity)
                            .frame(height: 92)
                            .background(
                                RoundedRectangle(cornerRadius: 20, style: .continuous)
                                    .fill(active ? colors.tuned.opacity(0.25) : colors.surface)
                                    .overlay(
                                        RoundedRectangle(cornerRadius: 20, style: .continuous)
                                            .strokeBorder(colors.isDark ? .clear : colors.track.opacity(0.45), lineWidth: 1)
                                    )
                            )
                        }
                        .buttonStyle(.plain)
                        .accessibilityIdentifier("reference.string.\(idx)")
                    }
                }
                .padding(16)
            }

            if showUseMic {
                Button(action: onUseMic) {
                    Text(TunerStrings.localized("ref_use_mic"))
                        .fontWeight(.semibold)
                        .foregroundStyle(colors.tuned)
                        .padding(.horizontal, 16)
                        .frame(minHeight: 44)
                        .contentShape(Rectangle())
                }
                .frame(maxWidth: .infinity)
                .padding(.bottom, 16)
                .accessibilityIdentifier("reference.useMic")
            }
        }
        .readableWidth()
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .background(colors.background.ignoresSafeArea())
        .navigationTitle(TunerStrings.localized("ref_title"))
        .navigationBarTitleDisplayMode(.inline)
        .onDisappear {
            onStopTone()
        }
        .task(id: playing) {
            guard playing != nil else { return }
            try? await Task.sleep(for: .milliseconds(2500))
            if !Task.isCancelled {
                playing = nil
            }
        }
    }
}

struct SettingsView: View {
    let settings: TunerSettings
    let onAction: (TunerAction) -> Void

    @Environment(\.tunerColors) private var colors

    private var isPad: Bool {
        UIDevice.current.userInterfaceIdiom == .pad
    }

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 20) {
                settingBlock(
                    title: TunerStrings.localized("set_a4"),
                    description: nil
                ) {
                    HStack(spacing: 12) {
                        stepButton("minus", label: TunerStrings.localized("set_a4_lower"), enabled: settings.a4 > Pitches.minA4) {
                            onAction(.setA4(settings.a4 - 1))
                        }
                        Text(TunerStrings.formatted("set_a4_value", Int64(settings.a4)))
                            .font(.system(size: 15, weight: .semibold, design: .monospaced))
                            .foregroundStyle(colors.onSurface)
                            .frame(minWidth: 110)
                        stepButton("plus", label: TunerStrings.localized("set_a4_raise"), enabled: settings.a4 < Pitches.maxA4) {
                            onAction(.setA4(settings.a4 + 1))
                        }
                    }
                    FlowHStack(spacing: 8, rowSpacing: 8) {
                        ForEach([432, 440, 442], id: \.self) { hz in
                            let selected = settings.a4 == hz
                            Button {
                                onAction(.setA4(hz))
                            } label: {
                                HStack(spacing: 6) {
                                    if selected {
                                        Image(systemName: "checkmark")
                                            .font(.system(size: 12, weight: .bold))
                                    }
                                    Text("\(hz) Hz")
                                        .font(.system(size: 13, weight: selected ? .bold : .medium, design: .monospaced))
                                }
                                .foregroundStyle(selected ? colors.tuned : colors.onSurface)
                                .padding(.horizontal, 12)
                                .frame(minWidth: 72, minHeight: 44)
                                .background(
                                    RoundedRectangle(cornerRadius: 12, style: .continuous)
                                        .fill(selected ? colors.tuned.opacity(0.16) : colors.surface)
                                )
                                .overlay(
                                    RoundedRectangle(cornerRadius: 12, style: .continuous)
                                        .strokeBorder(selected ? colors.tuned : colors.track, lineWidth: selected ? 1.5 : 1)
                                )
                            }
                            .buttonStyle(.plain)
                            .accessibilityAddTraits(selected ? [.isSelected] : [])
                            .accessibilityIdentifier("settings.a4.\(hz)")
                        }
                    }
                }

                let displayTitle = TunerStrings.localized("set_display")
                settingBlock(
                    title: displayTitle,
                    description: nil
                ) {
                    Picker(displayTitle, selection: Binding(
                        get: { settings.style },
                        set: { onAction(.setDisplayStyle($0)) }
                    )) {
                        Text(TunerStrings.localized("style_dial")).tag(DisplayStyle.dial)
                        Text(TunerStrings.localized("style_strobe")).tag(DisplayStyle.strobe)
                        Text(TunerStrings.localized("style_field")).tag(DisplayStyle.field)
                        Text(TunerStrings.localized("style_trace")).tag(DisplayStyle.trace)
                    }
                    .pickerStyle(.segmented)
                    .controlSize(.large)
                    .labelsHidden()
                    .accessibilityIdentifier("settings.displayPicker")
                }

                let precisionTitle = TunerStrings.localized("set_precision")
                settingBlock(
                    title: precisionTitle,
                    description: nil
                ) {
                    Picker(precisionTitle, selection: Binding(
                        get: { settings.toleranceCents },
                        set: { onAction(.setTolerance($0)) }
                    )) {
                        ForEach(TunerSettings.tolerances, id: \.self) { tol in
                            Text(TunerStrings.formatted("precision_value", Int64(tol))).tag(tol)
                        }
                    }
                    .pickerStyle(.segmented)
                    .controlSize(.large)
                    .labelsHidden()
                }

                toggleRow(
                    title: TunerStrings.localized("set_advance"),
                    description: TunerStrings.localized("set_advance_desc"),
                    isOn: Binding(
                        get: { settings.autoAdvance },
                        set: { onAction(.setAutoAdvance($0)) }
                    )
                )

                if !isPad {
                    toggleRow(
                        title: TunerStrings.localized("set_haptics"),
                        description: nil,
                        isOn: Binding(
                            get: { settings.haptics },
                            set: { onAction(.setHaptics($0)) }
                        )
                    )
                }

                toggleRow(
                    title: TunerStrings.localized("set_lock_sound"),
                    description: nil,
                    isOn: Binding(
                        get: { settings.lockSound },
                        set: { onAction(.setLockSound($0)) }
                    )
                )

                toggleRow(
                    title: TunerStrings.localized("set_keep_on"),
                    description: nil,
                    isOn: Binding(
                        get: { settings.keepScreenOn },
                        set: { onAction(.setKeepScreenOn($0)) }
                    )
                )

                let toneTitle = TunerStrings.localized("set_tone")
                settingBlock(title: toneTitle, description: nil) {
                    Picker(toneTitle, selection: Binding(
                        get: { settings.tone },
                        set: { onAction(.setToneKind($0)) }
                    )) {
                        Text(TunerStrings.localized("tone_pluck")).tag(ToneKind.pluck)
                        Text(TunerStrings.localized("tone_sine")).tag(ToneKind.sine)
                    }
                    .pickerStyle(.segmented)
                    .controlSize(.large)
                    .labelsHidden()
                }

                let namingTitle = TunerStrings.localized("set_naming")
                settingBlock(title: namingTitle, description: nil) {
                    Picker(namingTitle, selection: Binding(
                        get: { settings.naming },
                        set: { onAction(.setNoteNaming($0)) }
                    )) {
                        Text(TunerStrings.localized("naming_english")).tag(NoteNaming.english)
                        Text(TunerStrings.localized("naming_german")).tag(NoteNaming.german)
                        Text(TunerStrings.localized("naming_solfege")).tag(NoteNaming.solfege)
                    }
                    .pickerStyle(.segmented)
                    .controlSize(.large)
                    .labelsHidden()
                }

                toggleRow(
                    title: TunerStrings.localized("set_left"),
                    description: nil,
                    isOn: Binding(
                        get: { settings.leftHanded },
                        set: { onAction(.setLeftHanded($0)) }
                    )
                )

                let themeTitle = TunerStrings.localized("set_theme")
                settingBlock(title: themeTitle, description: nil) {
                    Picker(themeTitle, selection: Binding(
                        get: { settings.theme },
                        set: { onAction(.setTheme($0)) }
                    )) {
                        Text(TunerStrings.localized("theme_system")).tag(ThemeChoice.system)
                        Text(TunerStrings.localized("theme_light")).tag(ThemeChoice.light)
                        Text(TunerStrings.localized("theme_dark")).tag(ThemeChoice.dark)
                        Text(TunerStrings.localized("theme_black")).tag(ThemeChoice.black)
                    }
                    .pickerStyle(.segmented)
                    .controlSize(.large)
                    .labelsHidden()
                    .accessibilityIdentifier("settings.themePicker")
                }

                Text(TunerStrings.localized("about"))
                    .font(.system(size: 12))
                    .foregroundStyle(colors.muted)
                    .padding(.top, 4)
            }
            .padding(.horizontal, 20)
            .padding(.vertical, 16)
            .readableWidth()
        }
        .background(colors.background.ignoresSafeArea())
        .navigationTitle(TunerStrings.localized("settings"))
        .navigationBarTitleDisplayMode(.inline)
    }

    @ViewBuilder
    private func settingBlock<Content: View>(title: String, description: String?, @ViewBuilder content: () -> Content) -> some View {
        VStack(alignment: .leading, spacing: 8) {
            Text(title)
                .font(.system(size: 15, weight: .semibold))
                .foregroundStyle(colors.onSurface)
            content()
            if let description {
                Text(description)
                    .font(.system(size: 12))
                    .foregroundStyle(colors.muted)
            }
        }
    }

    @ViewBuilder
    private func toggleRow(title: String, description: String?, isOn: Binding<Bool>) -> some View {
        Toggle(isOn: isOn) {
            VStack(alignment: .leading, spacing: 2) {
                Text(title)
                    .font(.system(size: 15, weight: .semibold))
                    .foregroundStyle(colors.onSurface)
                if let description {
                    Text(description)
                        .font(.system(size: 12))
                        .foregroundStyle(colors.muted)
                }
            }
        }
        .tint(colors.tuned)
    }

    @ViewBuilder
    private func stepButton(_ symbol: String, label: String, enabled: Bool, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            Image(systemName: symbol)
                .foregroundStyle(enabled ? colors.onSurface : colors.muted)
                .frame(width: 44, height: 44)
                .background(RoundedRectangle(cornerRadius: 12, style: .continuous).fill(colors.surface2))
        }
        .buttonStyle(.plain)
        .disabled(!enabled)
        .accessibilityLabel(label)
    }
}

struct CustomTuningView: View {
    let base: Tuning
    let naming: NoteNaming
    let onPlay: (Int) -> Void
    let onSave: (Tuning) -> Void

    @Environment(\.tunerColors) private var colors
    @FocusState private var nameFocused: Bool
    @State private var notes: [Int]
    @State private var name: String = ""

    init(
        base: Tuning,
        naming: NoteNaming,
        onPlay: @escaping (Int) -> Void,
        onSave: @escaping (Tuning) -> Void
    ) {
        self.base = base
        self.naming = naming
        self.onPlay = onPlay
        self.onSave = onSave
        _notes = State(initialValue: base.notes)
    }

    var body: some View {
        let minNote = TunerDisplayMath.minNote
        let maxNote = TunerDisplayMath.maxNote
        let defaultName = TunerStrings.localized("custom_name_default")

        ScrollView {
            VStack(alignment: .leading, spacing: 14) {
                VStack(alignment: .leading, spacing: 6) {
                    Text(TunerStrings.localized("custom_name"))
                        .font(.system(size: 13, weight: .medium))
                        .foregroundStyle(colors.muted)
                    TextField(defaultName, text: $name)
                        .textFieldStyle(.roundedBorder)
                        .submitLabel(.done)
                        .focused($nameFocused)
                        .onSubmit { nameFocused = false }
                        .onChange(of: name) { _, updated in
                            let clean = TunerDisplayMath.sanitizeCustomTuningName(updated)
                            if clean != updated { name = clean }
                        }
                        .accessibilityIdentifier("custom.nameField")
                }

                HStack {
                    Text(TunerStrings.localized("custom_string_count"))
                        .font(.system(size: 15, weight: .semibold))
                        .foregroundStyle(colors.onSurface)
                    Spacer()
                    stepButton("minus", label: TunerStrings.localized("custom_fewer"), enabled: notes.count > base.instrument.minStrings) {
                        notes.removeLast()
                    }
                    Text("\(notes.count)")
                        .font(.system(size: 15, design: .monospaced))
                        .foregroundStyle(colors.onSurface)
                        .frame(minWidth: 36)
                    stepButton("plus", label: TunerStrings.localized("custom_more"), enabled: notes.count < base.instrument.maxStrings) {
                        let next = min((notes.last ?? 40) + 5, maxNote)
                        notes.append(next)
                    }
                }
                .padding(.top, 6)

                Text(TunerStrings.localized("custom_strings"))
                    .font(.system(size: 13, weight: .semibold))
                    .foregroundStyle(colors.muted)
                    .padding(.top, 8)

                ForEach(Array(notes.enumerated()), id: \.offset) { idx, midi in
                    let number = notes.count - idx
                    HStack(spacing: 10) {
                        Text(TunerStrings.formatted("custom_string", Int64(number)))
                            .font(.system(size: 13, design: .monospaced))
                            .foregroundStyle(colors.muted)
                        Spacer()
                        Button { onPlay(midi) } label: {
                            Image(systemName: "play.fill")
                                .foregroundStyle(colors.tuned)
                                .frame(width: 44, height: 44)
                        }
                        .buttonStyle(.plain)
                        .accessibilityLabel(TunerStrings.formatted("custom_play", Int64(number)))

                        stepButton("minus", label: TunerStrings.formatted("custom_lower", Int64(number)), enabled: midi > minNote) {
                            notes[idx] = midi - 1
                        }
                        Text(naming.name(midi))
                            .font(.system(size: 15, weight: .semibold, design: .monospaced))
                            .foregroundStyle(colors.onSurface)
                            .frame(minWidth: 52)
                        stepButton("plus", label: TunerStrings.formatted("custom_raise", Int64(number)), enabled: midi < maxNote) {
                            notes[idx] = midi + 1
                        }
                    }
                }
            }
            .padding(20)
            .readableWidth()
        }
        .scrollDismissesKeyboard(.interactively)
        .contentShape(Rectangle())
        .onTapGesture { nameFocused = false }
        .background(colors.background.ignoresSafeArea())
        .navigationTitle(TunerStrings.localized("custom_title"))
        .navigationBarTitleDisplayMode(.inline)
        .toolbar {
            ToolbarItem(placement: .confirmationAction) {
                Button(TunerStrings.localized("save")) {
                    let clean = TunerDisplayMath.sanitizeCustomTuningName(name).trimmingCharacters(in: .whitespacesAndNewlines)
                    let finalName = clean.isEmpty ? defaultName : clean
                    let id = "c" + String(UInt64.random(in: 1..<(1 << 40)), radix: 36)
                    onSave(Tuning(id: id, name: finalName, instrument: base.instrument, notes: notes, custom: true))
                }
                .accessibilityIdentifier("custom.saveButton")
            }
        }
    }

    @ViewBuilder
    private func stepButton(_ symbol: String, label: String, enabled: Bool, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            Image(systemName: symbol)
                .foregroundStyle(enabled ? colors.onSurface : colors.muted)
                .frame(width: 44, height: 44)
                .background(RoundedRectangle(cornerRadius: 12, style: .continuous).fill(colors.surface2))
        }
        .buttonStyle(.plain)
        .disabled(!enabled)
        .accessibilityLabel(label)
    }
}
