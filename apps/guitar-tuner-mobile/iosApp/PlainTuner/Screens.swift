import PlainOssUI
import PlainTunerShared
import SwiftUI
import UIKit

struct WelcomeView: View {
    let onStart: () -> Void

    @Environment(\.tunerColors) private var colors

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 28) {
                Canvas { context, size in
                    context.fill(
                        Path(roundedRect: CGRect(origin: .zero, size: size), cornerRadius: 18),
                        with: .color(colors.surface)
                    )
                    let w = size.width
                    let r = w * 0.3
                    let pivot = CGPoint(x: w / 2, y: w * 0.68)
                    var arc = Path()
                    arc.addArc(center: pivot, radius: r, startAngle: .degrees(205), endAngle: .degrees(335), clockwise: false)
                    context.stroke(arc, with: .color(colors.muted), style: StrokeStyle(lineWidth: 2.5, lineCap: .round))

                    var needle = Path()
                    needle.move(to: pivot)
                    needle.addLine(to: CGPoint(x: pivot.x, y: pivot.y - r * 1.15))
                    context.stroke(needle, with: .color(colors.tuned), style: StrokeStyle(lineWidth: 3.5, lineCap: .round))
                    context.fill(
                        Path(ellipseIn: CGRect(x: pivot.x - 4, y: pivot.y - 4, width: 8, height: 8)),
                        with: .color(colors.tuned)
                    )
                }
                .frame(width: 64, height: 64)

                VStack(alignment: .leading, spacing: 10) {
                    Text(TunerStrings.localized("app_title"))
                        .font(.system(size: 40, weight: .black))
                        .foregroundStyle(colors.onSurface)
                        .accessibilityAddTraits(.isHeader)
                    Text(TunerStrings.localized("welcome_body"))
                        .font(.system(size: 17))
                        .foregroundStyle(colors.muted)
                }

                VStack(alignment: .leading, spacing: 14) {
                    ForEach(["welcome_point_offline", "welcome_point_ads", "welcome_point_private"], id: \.self) { key in
                        HStack(alignment: .top, spacing: 12) {
                            Circle()
                                .fill(colors.tuned)
                                .frame(width: 8, height: 8)
                                .padding(.top, 6)
                            Text(TunerStrings.localized(String.LocalizationValue(key)))
                                .font(.system(size: 15))
                                .foregroundStyle(colors.onSurface)
                        }
                    }
                }

                Spacer(minLength: 12)

                VStack(spacing: 10) {
                    Button(action: onStart) {
                        Text(TunerStrings.localized("welcome_start"))
                            .font(.system(size: 16, weight: .semibold))
                            .foregroundStyle(colors.onTuned)
                            .frame(maxWidth: .infinity)
                            .frame(height: 54)
                            .background(Capsule(style: .continuous).fill(colors.tuned))
                    }
                    .buttonStyle(.plain)

                    Text(TunerStrings.localized("welcome_mic_note"))
                        .font(.system(size: 12))
                        .foregroundStyle(colors.muted)
                        .multilineTextAlignment(.center)
                }
            }
            .padding(.horizontal, 28)
            .padding(.vertical, 32)
            .readableWidth()
        }
        .background(colors.background.ignoresSafeArea())
    }
}

struct MicPermissionView: View {
    let blocked: Bool
    let onAllow: () -> Void
    let onByEar: () -> Void

    @Environment(\.tunerColors) private var colors

    var body: some View {
        ScrollView {
            VStack(spacing: 16) {
                ZStack {
                    Circle().fill(colors.surface)
                    Image(systemName: "mic.slash")
                        .font(.system(size: 30))
                        .foregroundStyle(colors.muted)
                }
                .frame(width: 76, height: 76)

                Text(TunerStrings.localized("mic_title"))
                    .font(.system(size: 24, weight: .bold))
                    .foregroundStyle(colors.onSurface)
                    .multilineTextAlignment(.center)
                    .accessibilityAddTraits(.isHeader)

                Text(TunerStrings.localized("mic_body"))
                    .foregroundStyle(colors.muted)
                    .multilineTextAlignment(.center)

                if blocked {
                    Text(TunerStrings.localized("mic_blocked_note"))
                        .font(.system(size: 13))
                        .foregroundStyle(colors.muted)
                        .multilineTextAlignment(.center)
                }

                Button(action: onAllow) {
                    Text(TunerStrings.localized(blocked ? "mic_open_settings" : "mic_allow"))
                        .fontWeight(.semibold)
                        .foregroundStyle(colors.onTuned)
                        .frame(maxWidth: 420)
                        .frame(height: 52)
                        .background(Capsule(style: .continuous).fill(colors.tuned))
                }
                .buttonStyle(.plain)

                Button(action: onByEar) {
                    Text(TunerStrings.localized("mic_by_ear"))
                        .fontWeight(.semibold)
                        .foregroundStyle(colors.onSurface)
                        .frame(maxWidth: 420)
                        .frame(height: 52)
                        .background(Capsule(style: .continuous).fill(colors.surface2))
                }
                .buttonStyle(.plain)
            }
            .padding(28)
            .frame(maxWidth: .infinity)
            .readableWidth()
        }
        .background(colors.background.ignoresSafeArea())
    }
}

struct ReferenceView: View {
    let tuning: Tuning
    let naming: NoteNaming
    let onPlay: (Int32) -> Void
    let showUseMic: Bool
    let onUseMic: () -> Void

    @Environment(\.tunerColors) private var colors
    @State private var playing: Int32?

    private let columns = [GridItem(.flexible(), spacing: 12), GridItem(.flexible(), spacing: 12)]

    var body: some View {
        VStack(alignment: .leading, spacing: 12) {
            Text(TunerStrings.localized("ref_body"))
                .foregroundStyle(colors.muted)
                .padding(.horizontal, 20)

            ScrollView {
                LazyVGrid(columns: columns, spacing: 12) {
                    ForEach(0..<Int(tuning.strings), id: \.self) { i in
                        let idx = Int32(i)
                        let midi = tuning.notes[i].int32Value
                        let active = playing == idx
                        Button {
                            playing = idx
                            onPlay(idx)
                        } label: {
                            VStack(spacing: 4) {
                                Text(naming.letter(pitchClass: NoteName.companion.of(midi: midi).pitchClass))
                                    .font(.system(size: 32, weight: .black))
                                    .foregroundStyle(active ? colors.tuned : colors.onSurface)
                                Text(
                                    TunerStrings.formatted("custom_string", Int64(tuning.stringNumber(index: idx)))
                                        + " · "
                                        + naming.name(midi: midi)
                                )
                                .font(.system(size: 11, design: .monospaced))
                                .foregroundStyle(colors.muted)
                            }
                            .frame(maxWidth: .infinity)
                            .frame(height: 92)
                            .background(
                                RoundedRectangle(cornerRadius: 20, style: .continuous)
                                    .fill(active ? colors.tuned.opacity(0.25) : colors.surface)
                            )
                        }
                        .buttonStyle(.plain)
                    }
                }
                .padding(16)
            }

            if showUseMic {
                Button(action: onUseMic) {
                    Text(TunerStrings.localized("ref_use_mic"))
                        .fontWeight(.semibold)
                        .foregroundStyle(colors.tuned)
                }
                .frame(maxWidth: .infinity)
                .padding(.bottom, 16)
            }
        }
        .readableWidth()
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .background(colors.background.ignoresSafeArea())
        .navigationTitle(TunerStrings.localized("ref_title"))
        .navigationBarTitleDisplayMode(.inline)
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
    let onAction: (TunerUiAction) -> Void

    @Environment(\.tunerColors) private var colors

    private var isPad: Bool {
        UIDevice.current.userInterfaceIdiom == .pad
    }

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 20) {
                settingBlock(
                    title: TunerStrings.localized("set_a4"),
                    description: TunerStrings.localized("set_a4_desc")
                ) {
                    HStack(spacing: 12) {
                        stepButton("minus", label: TunerStrings.localized("set_a4_lower"), enabled: settings.a4 > Pitches.shared.MIN_A4) {
                            onAction(TunerUiActionSetA4(a4: settings.a4 - 1))
                        }
                        Text(TunerStrings.formatted("set_a4_value", Int64(settings.a4)))
                            .font(.system(size: 15, weight: .semibold, design: .monospaced))
                            .foregroundStyle(colors.onSurface)
                            .frame(minWidth: 110)
                        stepButton("plus", label: TunerStrings.localized("set_a4_raise"), enabled: settings.a4 < Pitches.shared.MAX_A4) {
                            onAction(TunerUiActionSetA4(a4: settings.a4 + 1))
                        }
                    }
                    HStack(spacing: 12) {
                        ForEach([432, 440, 442], id: \.self) { hz in
                            Button("\(hz) Hz") {
                                onAction(TunerUiActionSetA4(a4: Int32(hz)))
                            }
                            .font(.system(size: 14, design: .monospaced))
                            .foregroundStyle(settings.a4 == Int32(hz) ? colors.tuned : colors.muted)
                        }
                    }
                }

                settingBlock(
                    title: TunerStrings.localized("set_display"),
                    description: TunerStrings.localized("set_display_desc")
                ) {
                    Picker("", selection: Binding(
                        get: { settings.style },
                        set: { onAction(TunerUiActionSetDisplayStyle(style: $0)) }
                    )) {
                        Text(TunerStrings.localized("style_dial")).tag(DisplayStyle.dial)
                        Text(TunerStrings.localized("style_strobe")).tag(DisplayStyle.strobe)
                        Text(TunerStrings.localized("style_field")).tag(DisplayStyle.field)
                        Text(TunerStrings.localized("style_trace")).tag(DisplayStyle.trace)
                    }
                    .pickerStyle(.segmented)
                }

                settingBlock(
                    title: TunerStrings.localized("set_precision"),
                    description: TunerStrings.localized("set_precision_desc")
                ) {
                    Picker("", selection: Binding(
                        get: { settings.toleranceCents },
                        set: { onAction(TunerUiActionSetTolerance(toleranceCents: $0)) }
                    )) {
                        ForEach([1, 3, 5], id: \.self) { tol in
                            Text(TunerStrings.formatted("precision_value", Int64(tol))).tag(Int32(tol))
                        }
                    }
                    .pickerStyle(.segmented)
                }

                toggleRow(
                    title: TunerStrings.localized("set_advance"),
                    description: TunerStrings.localized("set_advance_desc"),
                    isOn: Binding(
                        get: { settings.autoAdvance },
                        set: { onAction(TunerUiActionSetAutoAdvance(enabled: $0)) }
                    )
                )

                if !isPad {
                    toggleRow(
                        title: TunerStrings.localized("set_haptics"),
                        description: nil,
                        isOn: Binding(
                            get: { settings.haptics },
                            set: { onAction(TunerUiActionSetHaptics(enabled: $0)) }
                        )
                    )
                }

                toggleRow(
                    title: TunerStrings.localized("set_lock_sound"),
                    description: nil,
                    isOn: Binding(
                        get: { settings.lockSound },
                        set: { onAction(TunerUiActionSetLockSound(enabled: $0)) }
                    )
                )

                toggleRow(
                    title: TunerStrings.localized("set_keep_on"),
                    description: nil,
                    isOn: Binding(
                        get: { settings.keepScreenOn },
                        set: { onAction(TunerUiActionSetKeepScreenOn(enabled: $0)) }
                    )
                )

                settingBlock(title: TunerStrings.localized("set_tone"), description: nil) {
                    Picker("", selection: Binding(
                        get: { settings.tone },
                        set: { onAction(TunerUiActionSetToneKind(tone: $0)) }
                    )) {
                        Text(TunerStrings.localized("tone_pluck")).tag(ToneKind.pluck)
                        Text(TunerStrings.localized("tone_sine")).tag(ToneKind.sine)
                    }
                    .pickerStyle(.segmented)
                }

                settingBlock(title: TunerStrings.localized("set_naming"), description: nil) {
                    Picker("", selection: Binding(
                        get: { settings.naming },
                        set: { onAction(TunerUiActionSetNoteNaming(naming: $0)) }
                    )) {
                        Text(TunerStrings.localized("naming_english")).tag(NoteNaming.english)
                        Text(TunerStrings.localized("naming_german")).tag(NoteNaming.german)
                        Text(TunerStrings.localized("naming_solfege")).tag(NoteNaming.solfege)
                    }
                    .pickerStyle(.segmented)
                }

                toggleRow(
                    title: TunerStrings.localized("set_left"),
                    description: nil,
                    isOn: Binding(
                        get: { settings.leftHanded },
                        set: { onAction(TunerUiActionSetLeftHanded(enabled: $0)) }
                    )
                )

                settingBlock(title: TunerStrings.localized("set_theme"), description: nil) {
                    Picker("", selection: Binding(
                        get: { settings.theme },
                        set: { onAction(TunerUiActionSetTheme(theme: $0)) }
                    )) {
                        Text(TunerStrings.localized("theme_system")).tag(ThemeChoice.system)
                        Text(TunerStrings.localized("theme_light")).tag(ThemeChoice.light)
                        Text(TunerStrings.localized("theme_dark")).tag(ThemeChoice.dark)
                        Text(TunerStrings.localized("theme_black")).tag(ThemeChoice.black)
                    }
                    .pickerStyle(.segmented)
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
                .frame(width: 40, height: 40)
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
    let onPlay: (Int32) -> Void
    let onSave: (Tuning) -> Void

    @Environment(\.tunerColors) private var colors
    @FocusState private var nameFocused: Bool
    @State private var notes: [Int32]
    @State private var name: String = ""

    init(
        base: Tuning,
        naming: NoteNaming,
        onPlay: @escaping (Int32) -> Void,
        onSave: @escaping (Tuning) -> Void
    ) {
        self.base = base
        self.naming = naming
        self.onPlay = onPlay
        self.onSave = onSave
        _notes = State(initialValue: base.notes.map { $0.int32Value })
    }

    var body: some View {
        let minNote = TunerDisplayMath.shared.MIN_NOTE
        let maxNote = TunerDisplayMath.shared.MAX_NOTE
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
                        .onChange(of: name) { _, updated in
                            let clean = TunerDisplayMath.shared.sanitizeCustomTuningName(raw: updated)
                            if clean != updated { name = clean }
                        }
                }

                HStack {
                    Text(TunerStrings.localized("custom_string_count"))
                        .font(.system(size: 15, weight: .semibold))
                        .foregroundStyle(colors.onSurface)
                    Spacer()
                    stepButton("minus", label: TunerStrings.localized("custom_fewer"), enabled: notes.count > Int(base.instrument.minStrings)) {
                        notes.removeLast()
                    }
                    Text("\(notes.count)")
                        .font(.system(size: 15, design: .monospaced))
                        .foregroundStyle(colors.onSurface)
                        .frame(minWidth: 36)
                    stepButton("plus", label: TunerStrings.localized("custom_more"), enabled: notes.count < Int(base.instrument.maxStrings)) {
                        let next = min((notes.last ?? 40) + 5, maxNote)
                        notes.append(next)
                    }
                }
                .padding(.top, 6)

                Text(TunerStrings.localized("custom_strings").uppercased())
                    .font(.system(size: 11, weight: .medium))
                    .tracking(1)
                    .foregroundStyle(colors.muted)
                    .padding(.top, 8)

                ForEach(Array(notes.enumerated()), id: \.offset) { idx, midi in
                    let number = Int32(notes.count - idx)
                    HStack(spacing: 10) {
                        Text(TunerStrings.formatted("custom_string", Int64(number)))
                            .font(.system(size: 13, design: .monospaced))
                            .foregroundStyle(colors.muted)
                        Spacer()
                        Button { onPlay(midi) } label: {
                            Image(systemName: "play.fill")
                                .foregroundStyle(colors.tuned)
                                .frame(width: 36, height: 36)
                        }
                        .buttonStyle(.plain)
                        .accessibilityLabel(TunerStrings.formatted("custom_play", Int64(number)))

                        stepButton("minus", label: TunerStrings.formatted("custom_lower", Int64(number)), enabled: midi > minNote) {
                            notes[idx] = midi - 1
                        }
                        Text(naming.name(midi: midi))
                            .font(.system(size: 15, weight: .semibold, design: .monospaced))
                            .foregroundStyle(colors.onSurface)
                            .frame(minWidth: 52)
                        stepButton("plus", label: TunerStrings.formatted("custom_raise", Int64(number)), enabled: midi < maxNote) {
                            notes[idx] = midi + 1
                        }
                    }
                }

                Text(TunerStrings.localized("ref_hint"))
                    .font(.system(size: 12))
                    .foregroundStyle(colors.muted)
                    .padding(.top, 8)
            }
            .padding(20)
            .readableWidth()
        }
        .contentShape(Rectangle())
        .onTapGesture { nameFocused = false }
        .background(colors.background.ignoresSafeArea())
        .navigationTitle(TunerStrings.localized("custom_title"))
        .navigationBarTitleDisplayMode(.inline)
        .toolbar {
            ToolbarItem(placement: .confirmationAction) {
                Button(TunerStrings.localized("save")) {
                    let clean = TunerDisplayMath.shared.sanitizeCustomTuningName(raw: name).trimmingCharacters(in: .whitespacesAndNewlines)
                    let finalName = clean.isEmpty ? defaultName : clean
                    let id = "c" + String(UInt64.random(in: 1..<(1 << 40)), radix: 36)
                    let kotlinNotes = notes.map { KotlinInt(int: $0) }
                    onSave(Tuning(id: id, name: finalName, instrument: base.instrument, notes: kotlinNotes, custom: true))
                }
            }
        }
    }

    @ViewBuilder
    private func stepButton(_ symbol: String, label: String, enabled: Bool, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            Image(systemName: symbol)
                .foregroundStyle(enabled ? colors.onSurface : colors.muted)
                .frame(width: 40, height: 40)
                .background(RoundedRectangle(cornerRadius: 12, style: .continuous).fill(colors.surface2))
        }
        .buttonStyle(.plain)
        .disabled(!enabled)
        .accessibilityLabel(label)
    }
}
