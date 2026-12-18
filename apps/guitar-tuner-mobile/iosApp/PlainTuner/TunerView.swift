import PlainOssUI
import PlainTunerShared
import SwiftUI

struct TunerView: View {
    let state: TunerUiState
    let mic: MicAccess
    let onAction: (TunerUiAction) -> Void
    let onRequestMic: () -> Void
    let onOpenSettings: () -> Void

    @Environment(\.tunerColors) private var colors
    @Environment(\.accessibilityReduceMotion) private var accessibilityReduceMotion
    @Environment(\.plainReduceMotion) private var plainReduceMotion
    @Environment(\.windowWidthClass) private var widthClass

    @State private var sheetOpen = false
    @State private var showDone = false
    @State private var doneShown = false
    @State private var lockFlash: Double = 0
    @State private var lastLock: Int32 = 0
    @State private var lockBaselineReady = false
    @State private var undoDeleted: (tuning: Tuning, wasSelected: Bool)?
    @State private var undoToken = 0

    private var settings: TunerSettings { state.settings }
    private var micGranted: Bool { mic == .granted }
    private var reduceMotion: Bool { accessibilityReduceMotion || plainReduceMotion }
    private var nonDefaultA4: Bool { settings.a4 != Int32(Pitches.shared.DEFAULT_A4) }
    private var showListeningPill: Bool { micGranted && state.problem == .none }

    var body: some View {
        let r = state.reading
        let active = TunerDisplayMath.shared.activeStringIndex(
            reading: r,
            mode: settings.mode,
            selected: state.selected
        )?.int32Value
        let lockedCurrent: Bool = {
            guard let target = r.targetIndex?.intValue, target < state.done.count else { return false }
            return state.done[target].boolValue
        }()
        let hint = TunerDisplayMath.shared.resolveHint(
            reading: r,
            tuning: state.tuning,
            mode: settings.mode,
            selected: state.selected,
            lockedCurrent: lockedCurrent,
            allDone: state.allDone,
            naming: settings.naming
        )
        let strobeHint = TunerDisplayMath.shared.resolveStrobeHint(reading: r, baseHint: hint)
        let a11y = TunerDisplayMath.shared.resolveReadingA11y(reading: r, naming: settings.naming)
        let model = DisplayModel(
            reading: r,
            hint: TunerStrings.hintText(hint),
            strobeHint: TunerStrings.strobeHintText(strobeHint),
            description: TunerStrings.readingA11yText(a11y, hint: hint),
            toleranceCents: settings.toleranceCents,
            naming: settings.naming,
            history: settings.style == .trace ? state.history : nil,
            compact: false
        )

        ZStack(alignment: .top) {
            colors.background.ignoresSafeArea()

            VStack(spacing: 0) {
                topBar(reading: r)
                    .padding(.top, 8)

                if widthClass == .compact && (showListeningPill || nonDefaultA4) {
                    HStack(spacing: 8) {
                        if showListeningPill {
                            ListeningStatusPillView(levelDb: r.levelDb, hasSignal: r.hasSignal)
                        }
                        if nonDefaultA4 {
                            A4BadgeView(a4: settings.a4) {
                                onAction(TunerUiActionNavigateTo(route: .settings))
                            }
                        }
                        Spacer(minLength: 0)
                    }
                    .padding(.top, 6)
                }

                if state.problem == .micUnavailable {
                    ProblemBannerView(
                        text: TunerStrings.localized("mic_unavailable"),
                        actionTitle: TunerStrings.localized("retry"),
                        onAction: { onAction(TunerUiActionStartListening()) }
                    )
                } else if !micGranted {
                    let blocked = mic == .blocked
                    ProblemBannerView(
                        text: TunerStrings.localized(blocked ? "mic_blocked_note" : "mic_title"),
                        actionTitle: TunerStrings.localized(blocked ? "mic_open_settings" : "mic_allow"),
                        onAction: blocked ? onOpenSettings : onRequestMic
                    )
                }

                GeometryReader { geo in
                    let geoWidthClass = WindowWidthClass.from(width: geo.size.width)
                    let split = geoWidthClass == .expanded || (geo.size.width > geo.size.height && geo.size.width > 560)
                    let compact = geo.size.height < 460
                    let sizedModel = DisplayModel(
                        reading: model.reading,
                        hint: model.hint,
                        strobeHint: model.strobeHint,
                        description: model.description,
                        toleranceCents: model.toleranceCents,
                        naming: model.naming,
                        history: model.history,
                        compact: compact
                    )

                    ZStack {
                        if lockFlash > 0 {
                            RoundedRectangle(cornerRadius: 28, style: .continuous)
                                .fill(colors.tuned.opacity(0.22 * lockFlash))
                        }

                        if split {
                            HStack(spacing: 16) {
                                displayView(sizedModel)
                                    .frame(maxWidth: .infinity, maxHeight: .infinity)
                                controlsView(active: active)
                                    .frame(maxWidth: .infinity)
                            }
                            .frame(maxWidth: 1040)
                            .frame(maxWidth: .infinity, maxHeight: .infinity)
                        } else {
                            VStack(spacing: 0) {
                                displayView(sizedModel)
                                    .frame(maxWidth: .infinity, maxHeight: .infinity)
                                controlsView(active: active)
                            }
                            .frame(maxWidth: geoWidthClass == .medium ? 600 : 520)
                            .frame(maxWidth: .infinity, maxHeight: .infinity)
                        }
                    }
                }
            }
            .padding(.horizontal, 12)

            if showDone {
                DoneBannerView(
                    tuning: state.tuning,
                    a4: settings.a4,
                    onAgain: {
                        showDone = false
                        onAction(TunerUiActionTuneAgain())
                    }
                )
                .padding(.top, 56)
                .transition(reduceMotion ? .opacity : .opacity.combined(with: .move(edge: .top)))
            }

            if !sheetOpen, let deleted = undoDeleted {
                VStack {
                    Spacer()
                    UndoBannerView(tuning: deleted.tuning) {
                        let item = undoDeleted
                        undoDeleted = nil
                        if let item {
                            onAction(TunerUiActionRestoreCustomTuning(tuning: item.tuning, select: item.wasSelected))
                        }
                    }
                    .padding(.horizontal, 16)
                    .padding(.bottom, 16)
                }
            }
        }
        .task(id: undoToken) {
            guard undoDeleted != nil else { return }
            try? await Task.sleep(for: .seconds(6))
            if !Task.isCancelled {
                undoDeleted = nil
            }
        }
        .sheet(isPresented: $sheetOpen) {
            TuningsSheet(
                current: state.tuning,
                custom: state.customTunings,
                naming: settings.naming,
                recent: settings.recentTunings.compactMap { id in
                    Tunings.shared.find(id: id, custom: state.customTunings)
                },
                undoTuning: undoDeleted?.tuning,
                onUndo: {
                    let item = undoDeleted
                    undoDeleted = nil
                    if let item {
                        onAction(TunerUiActionRestoreCustomTuning(tuning: item.tuning, select: item.wasSelected))
                    }
                },
                onPick: { t in
                    onAction(TunerUiActionSelectTuning(id: t.id))
                    sheetOpen = false
                },
                onDelete: { t in
                    undoDeleted = (tuning: t, wasSelected: t.id == state.tuning.id)
                    undoToken += 1
                    onAction(TunerUiActionDeleteCustomTuning(id: t.id))
                },
                onNew: {
                    sheetOpen = false
                    onAction(TunerUiActionNavigateTo(route: .customTuning))
                }
            )
            .presentationDetents([.medium, .large])
        }
        .onAppear {
            if !lockBaselineReady {
                lastLock = state.lockCount
                lockBaselineReady = true
            }
        }
        .onChange(of: state.lockCount) { _, newLock in
            if !lockBaselineReady {
                lastLock = newLock
                lockBaselineReady = true
                return
            }
            if newLock > lastLock {
                if reduceMotion {
                    lockFlash = 1
                    Task { @MainActor in
                        try? await Task.sleep(for: .milliseconds(250))
                        lockFlash = 0
                    }
                } else {
                    lockFlash = 1
                    withAnimation(.easeOut(duration: 0.45)) {
                        lockFlash = 0
                    }
                }
            }
            lastLock = newLock
        }
        .task(id: "\(state.allDone)-\(state.done.allSatisfy { !$0.boolValue })") {
            let nothingDone = state.done.allSatisfy { !$0.boolValue }
            if nothingDone {
                doneShown = false
                showDone = false
                return
            }
            guard state.allDone, !doneShown else { return }
            doneShown = true
            try? await Task.sleep(for: .milliseconds(400))
            guard !Task.isCancelled else { return }
            if reduceMotion {
                showDone = true
            } else {
                withAnimation(.easeOut(duration: 0.25)) { showDone = true }
            }
            try? await Task.sleep(for: .milliseconds(3500))
            guard !Task.isCancelled else { return }
            if reduceMotion {
                showDone = false
            } else {
                withAnimation(.easeIn(duration: 0.2)) { showDone = false }
            }
        }
    }

    @ViewBuilder
    private func topBar(reading: TunerReading) -> some View {
        HStack(spacing: 8) {
            TuningChipView(tuning: state.tuning, naming: settings.naming) {
                sheetOpen = true
            }
            Spacer(minLength: 4)
            if widthClass != .compact {
                if showListeningPill {
                    ListeningStatusPillView(levelDb: reading.levelDb, hasSignal: reading.hasSignal)
                }
                if nonDefaultA4 {
                    A4BadgeView(a4: settings.a4) {
                        onAction(TunerUiActionNavigateTo(route: .settings))
                    }
                }
            }
            Button {
                onAction(TunerUiActionNavigateTo(route: .reference))
            } label: {
                Image(systemName: "speaker.wave.2")
                    .font(.system(size: 16, weight: .semibold))
                    .foregroundStyle(colors.onSurface)
                    .frame(width: 44, height: 44)
                    .plainGlassPill(interactive: true, fallbackFill: colors.surface)
            }
            .buttonStyle(.plain)
            .accessibilityLabel(TunerStrings.localized("ref_title"))

            Button {
                onAction(TunerUiActionNavigateTo(route: .settings))
            } label: {
                Image(systemName: "gearshape")
                    .font(.system(size: 16, weight: .semibold))
                    .foregroundStyle(colors.onSurface)
                    .frame(width: 44, height: 44)
                    .plainGlassPill(interactive: true, fallbackFill: colors.surface)
            }
            .buttonStyle(.plain)
            .accessibilityLabel(TunerStrings.localized("settings"))
        }
    }

    @ViewBuilder
    private func displayView(_ model: DisplayModel) -> some View {
        switch settings.style {
        case .dial:
            DialCanvas(model: model)
        case .strobe:
            StrobeCanvas(model: model)
        case .field:
            FieldCanvas(model: model)
                .padding(.vertical, 10)
        case .trace:
            TraceCanvas(model: model)
        }
    }

    @ViewBuilder
    private func controlsView(active: Int32?) -> some View {
        VStack(spacing: 8) {
            Picker("", selection: Binding(
                get: { settings.mode },
                set: { onAction(TunerUiActionSetMode(mode: $0)) }
            )) {
                Text(TunerStrings.localized("mode_auto")).tag(DetectMode.auto)
                Text(TunerStrings.localized("mode_pick")).tag(DetectMode.pick)
                Text(TunerStrings.localized("mode_chromatic")).tag(DetectMode.chromatic)
            }
            .pickerStyle(.segmented)
            .frame(maxWidth: 400)
            .padding(.vertical, 6)

            HeadstockView(
                tuning: state.tuning,
                naming: settings.naming,
                active: active,
                done: state.done,
                leftHanded: settings.leftHanded,
                onSelect: { onAction(TunerUiActionSelectString(index: $0)) },
                onPlay: { onAction(TunerUiActionPlayReference(index: $0)) }
            )
            .environment(\.layoutDirection, .leftToRight)
            .padding(.bottom, 12)
        }
    }
}

private struct A4BadgeView: View {
    let a4: Int32
    let onTap: () -> Void

    @Environment(\.tunerColors) private var colors

    var body: some View {
        Button(action: onTap) {
            Text(TunerStrings.formatted("set_a4_value", Int64(a4)))
                .font(.system(size: 12, weight: .semibold, design: .monospaced))
                .foregroundStyle(colors.flat)
                .lineLimit(1)
                .padding(.horizontal, 10)
                .padding(.vertical, 5)
                .background(
                    Capsule(style: .continuous)
                        .fill(colors.surface)
                        .overlay(
                            Capsule(style: .continuous)
                                .strokeBorder(colors.flat.opacity(0.6), lineWidth: 1)
                        )
                )
                .frame(minHeight: 44)
                .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
    }
}

private struct UndoBannerView: View {
    let tuning: Tuning
    let onUndo: () -> Void

    @Environment(\.tunerColors) private var colors

    var body: some View {
        HStack(spacing: 8) {
            Text(TunerStrings.formatted("deleted_tuning", TunerStrings.tuningName(tuning)))
                .font(.system(size: 13))
                .foregroundStyle(colors.onSurface)
                .lineLimit(1)
            Spacer(minLength: 4)
            Button(TunerStrings.localized("undo"), action: onUndo)
                .font(.system(size: 13, weight: .semibold))
                .foregroundStyle(colors.tuned)
                .frame(minHeight: 44)
        }
        .padding(.leading, 14)
        .padding(.trailing, 10)
        .padding(.vertical, 4)
        .plainGlassSurface(cornerRadius: 14, fallbackFill: colors.surface2)
        .overlay(
            RoundedRectangle(cornerRadius: 14, style: .continuous)
                .strokeBorder(colors.track.opacity(0.5), lineWidth: 1)
        )
        .frame(maxWidth: 480)
    }
}

private struct TuningChipView: View {
    let tuning: Tuning
    let naming: NoteNaming
    let onTap: () -> Void

    @Environment(\.tunerColors) private var colors

    var body: some View {
        Button(action: onTap) {
            HStack(spacing: 8) {
                Text(TunerStrings.tuningName(tuning))
                    .font(.subheadline.weight(.semibold))
                    .foregroundStyle(colors.onSurface)
                    .lineLimit(1)
                Text(
                    tuning.notes
                        .map { naming.letter(pitchClass: NoteName.companion.of(midi: $0.int32Value).pitchClass) }
                        .joined(separator: " ")
                )
                .font(.caption2.monospaced())
                .foregroundStyle(colors.muted)
                .lineLimit(1)
                Image(systemName: "chevron.down")
                    .font(.caption2.weight(.semibold))
                    .foregroundStyle(colors.muted)
            }
            .padding(.horizontal, 14)
            .padding(.vertical, 10)
            .plainGlassPill(interactive: true, fallbackFill: colors.surface)
        }
        .buttonStyle(.plain)
    }
}

private struct ProblemBannerView: View {
    let text: String
    let actionTitle: String
    let onAction: () -> Void

    @Environment(\.tunerColors) private var colors

    var body: some View {
        HStack {
            Text(text)
                .font(.system(size: 13))
                .foregroundStyle(colors.onSurface)
            Spacer(minLength: 8)
            Button(actionTitle, action: onAction)
                .font(.system(size: 13, weight: .semibold))
                .foregroundStyle(colors.tuned)
                .frame(minHeight: 44)
        }
        .padding(.leading, 14)
        .padding(.trailing, 10)
        .padding(.vertical, 6)
        .plainGlassSurface(cornerRadius: 14, fallbackFill: colors.surface)
        .overlay(
            RoundedRectangle(cornerRadius: 14, style: .continuous)
                .strokeBorder(colors.isDark ? .clear : colors.track.opacity(0.45), lineWidth: 1)
        )
        .padding(.top, 10)
    }
}

private struct DoneBannerView: View {
    let tuning: Tuning
    let a4: Int32
    let onAgain: () -> Void

    @Environment(\.tunerColors) private var colors

    var body: some View {
        HStack(spacing: 12) {
            ZStack {
                Circle()
                    .fill(colors.tuned.opacity(0.2))
                Image(systemName: "checkmark")
                    .font(.system(size: 18, weight: .bold))
                    .foregroundStyle(colors.tuned)
            }
            .frame(width: 40, height: 40)

            VStack(alignment: .leading, spacing: 2) {
                Text(TunerStrings.doneTitle(stringsCount: tuning.strings))
                    .font(.system(size: 16, weight: .bold))
                    .foregroundStyle(colors.onSurface)
                Text(TunerStrings.doneSubtitle(tuning: tuning, a4: a4))
                    .font(.system(size: 12))
                    .foregroundStyle(colors.muted)
            }
            Spacer(minLength: 4)
            Button(TunerStrings.localized("tune_again"), action: onAgain)
                .font(.system(size: 14, weight: .semibold))
                .foregroundStyle(colors.tuned)
        }
        .padding(.leading, 16)
        .padding(.trailing, 12)
        .padding(.vertical, 12)
        .plainGlassSurface(cornerRadius: 22, tint: colors.tuned.opacity(0.2), fallbackFill: colors.surface)
        .overlay(
            RoundedRectangle(cornerRadius: 22, style: .continuous)
                .strokeBorder(colors.tuned.opacity(0.5), lineWidth: 1.5)
        )
        .frame(maxWidth: 480)
        .padding(.horizontal, 16)
    }
}

private struct TuningsSheet: View {
    let current: Tuning
    let custom: [Tuning]
    let naming: NoteNaming
    let recent: [Tuning]
    let undoTuning: Tuning?
    let onUndo: () -> Void
    let onPick: (Tuning) -> Void
    let onDelete: (Tuning) -> Void
    let onNew: () -> Void

    @Environment(\.tunerColors) private var colors
    @Environment(\.dismiss) private var dismiss
    @State private var instrument: Instrument

    init(
        current: Tuning,
        custom: [Tuning],
        naming: NoteNaming,
        recent: [Tuning],
        undoTuning: Tuning?,
        onUndo: @escaping () -> Void,
        onPick: @escaping (Tuning) -> Void,
        onDelete: @escaping (Tuning) -> Void,
        onNew: @escaping () -> Void
    ) {
        self.current = current
        self.custom = custom
        self.naming = naming
        self.recent = recent
        self.undoTuning = undoTuning
        self.onUndo = onUndo
        self.onPick = onPick
        self.onDelete = onDelete
        self.onNew = onNew
        _instrument = State(initialValue: current.instrument)
    }

    var body: some View {
        NavigationStack {
            ZStack(alignment: .bottom) {
                ScrollView {
                    VStack(alignment: .leading, spacing: 12) {
                        Picker("", selection: $instrument) {
                            Text(TunerStrings.instrumentName(.guitar)).tag(Instrument.guitar)
                            Text(TunerStrings.instrumentName(.bass)).tag(Instrument.bass)
                            Text(TunerStrings.instrumentName(.ukulele)).tag(Instrument.ukulele)
                        }
                        .pickerStyle(.segmented)

                        if !recent.isEmpty {
                            Text(TunerStrings.localized("recent_tunings"))
                                .font(.system(size: 13, weight: .semibold))
                                .foregroundStyle(colors.muted)
                                .padding(.top, 4)

                            ScrollView(.horizontal, showsIndicators: false) {
                                HStack(spacing: 8) {
                                    ForEach(recent, id: \.id) { t in
                                        Button { onPick(t) } label: {
                                            VStack(alignment: .leading, spacing: 2) {
                                                Text(TunerStrings.tuningName(t))
                                                    .font(.system(size: 14, weight: .semibold))
                                                    .foregroundStyle(colors.onSurface)
                                                Text(
                                                    t.notes
                                                        .map { naming.letter(pitchClass: NoteName.companion.of(midi: $0.int32Value).pitchClass) }
                                                        .joined(separator: " ")
                                                )
                                                .font(.system(size: 11, design: .monospaced))
                                                .foregroundStyle(colors.muted)
                                            }
                                            .padding(.horizontal, 14)
                                            .padding(.vertical, 9)
                                            .background(RoundedRectangle(cornerRadius: 14, style: .continuous).fill(colors.surface2))
                                        }
                                        .buttonStyle(.plain)
                                    }
                                }
                            }
                        }

                        VStack(spacing: 4) {
                            ForEach(Tunings.shared.presets(instrument: instrument), id: \.id) { t in
                                tuningRow(t, selected: t.id == current.id, deletable: false)
                            }
                        }

                        let mine = custom.filter { $0.instrument == instrument }
                        if !mine.isEmpty {
                            Text(TunerStrings.localized("your_tunings"))
                                .font(.system(size: 13, weight: .semibold))
                                .foregroundStyle(colors.muted)
                                .padding(.top, 8)
                            VStack(spacing: 4) {
                                ForEach(mine, id: \.id) { t in
                                    tuningRow(t, selected: t.id == current.id, deletable: true)
                                }
                            }
                        }

                        Button(action: onNew) {
                            HStack(spacing: 10) {
                                Image(systemName: "plus")
                                Text(TunerStrings.localized("new_custom"))
                                    .fontWeight(.semibold)
                            }
                            .foregroundStyle(colors.tuned)
                            .frame(maxWidth: .infinity, minHeight: 44, alignment: .leading)
                            .padding(.horizontal, 12)
                        }
                        .buttonStyle(.plain)
                    }
                    .padding(.horizontal, 16)
                    .padding(.bottom, undoTuning != nil ? 88 : 24)
                }

                if let undoTuning {
                    UndoBannerView(tuning: undoTuning, onUndo: onUndo)
                        .padding(.horizontal, 16)
                        .padding(.bottom, 16)
                }
            }
            .background(colors.surface)
            .navigationTitle(TunerStrings.localized("tuning_title"))
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .confirmationAction) {
                    Button(TunerStrings.localized("done")) { dismiss() }
                }
            }
        }
    }

    @ViewBuilder
    private func tuningRow(_ t: Tuning, selected: Bool, deletable: Bool) -> some View {
        HStack {
            Button { onPick(t) } label: {
                HStack {
                    VStack(alignment: .leading, spacing: 2) {
                        Text(TunerStrings.tuningName(t))
                            .font(.system(size: 15))
                            .foregroundStyle(colors.onSurface)
                        Text(t.notes.map { naming.name(midi: $0.int32Value) }.joined(separator: " "))
                            .font(.system(size: 11, design: .monospaced))
                            .foregroundStyle(colors.muted)
                    }
                    Spacer()
                    Image(systemName: selected ? "checkmark.circle.fill" : "circle")
                        .foregroundStyle(selected ? colors.tuned : colors.muted)
                }
                .contentShape(Rectangle())
            }
            .buttonStyle(.plain)

            if deletable {
                Button {
                    onDelete(t)
                } label: {
                    Image(systemName: "trash")
                        .foregroundStyle(colors.muted)
                        .frame(minWidth: 44, minHeight: 44)
                }
                .buttonStyle(.plain)
                .accessibilityLabel(TunerStrings.formatted("delete_tuning", t.name))
            }
        }
        .padding(.horizontal, 12)
        .padding(.vertical, 10)
        .background(
            RoundedRectangle(cornerRadius: 12, style: .continuous)
                .fill(selected ? colors.surface2 : colors.surface)
        )
    }
}
