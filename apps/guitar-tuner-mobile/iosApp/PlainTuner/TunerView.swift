import PlainOssUI
import SwiftUI
import TunerCore
#if canImport(UIKit)
import UIKit
#endif

struct TunerView: View {
    let tuning: Tuning
    let done: [Bool]
    let selected: Int
    let lockCount: Int
    let activeStringIndex: Int?
    let settings: TunerSettings
    let customTunings: [Tuning]
    let problem: InputProblem
    let live: LiveAudioModel
    let mic: MicAccess?
    let onAction: (TunerAction) -> Void
    let onRequestMic: () -> Void
    let onOpenSettings: () -> Void

    @Environment(\.tunerColors) private var colors
    @Environment(\.accessibilityReduceMotion) private var accessibilityReduceMotion
    @Environment(\.plainReduceMotion) private var plainReduceMotion
    @Environment(\.windowWidthClass) private var widthClass
    @Environment(\.dynamicTypeSize) private var dynamicTypeSize

    @State private var sheetOpen = false
    @State private var showDone = false
    @State private var doneShown = false
    @State private var lockFlash: Double = 0
    @State private var lastLock: Int = 0
    @State private var lockBaselineReady = false
    @State private var undoDeleted: (tuning: Tuning, wasSelected: Bool)?
    @State private var undoToken = 0

    init(
        tuning: Tuning,
        done: [Bool],
        selected: Int,
        lockCount: Int,
        activeStringIndex: Int?,
        settings: TunerSettings,
        customTunings: [Tuning],
        problem: InputProblem,
        live: LiveAudioModel,
        mic: MicAccess?,
        onAction: @escaping (TunerAction) -> Void,
        onRequestMic: @escaping () -> Void,
        onOpenSettings: @escaping () -> Void
    ) {
        self.tuning = tuning
        self.done = done
        self.selected = selected
        self.lockCount = lockCount
        self.activeStringIndex = activeStringIndex
        self.settings = settings
        self.customTunings = customTunings
        self.problem = problem
        self.live = live
        self.mic = mic
        self.onAction = onAction
        self.onRequestMic = onRequestMic
        self.onOpenSettings = onOpenSettings
    }

    init(
        state: TunerUiState,
        mic: MicAccess?,
        onAction: @escaping (TunerAction) -> Void,
        onRequestMic: @escaping () -> Void,
        onOpenSettings: @escaping () -> Void
    ) {
        self.init(
            tuning: state.tuning,
            done: state.done,
            selected: state.selected,
            lockCount: state.lockCount,
            activeStringIndex: TunerDisplayMath.activeStringIndex(
                reading: state.reading,
                mode: state.settings.mode,
                selected: state.selected
            ),
            settings: state.settings,
            customTunings: state.customTunings,
            problem: state.problem,
            live: LiveAudioModel(reading: state.reading, history: state.history),
            mic: mic,
            onAction: onAction,
            onRequestMic: onRequestMic,
            onOpenSettings: onOpenSettings
        )
    }

    private var allDone: Bool { !done.isEmpty && done.allSatisfy { $0 } }
    private var micGranted: Bool { mic == .granted }
    private var reduceMotion: Bool { accessibilityReduceMotion || plainReduceMotion }
    private var nonDefaultA4: Bool { settings.a4 != Int(Pitches.defaultA4) }
    private var showListeningPill: Bool { micGranted && problem == .none }

    var body: some View {
        ZStack(alignment: .top) {
            colors.background.ignoresSafeArea()

            VStack(spacing: 0) {
                topBar
                    .padding(.top, 8)

                if widthClass == .compact && nonDefaultA4 {
                    FlowHStack(spacing: 8, rowSpacing: 6) {
                        if showListeningPill {
                            LiveListeningPillSlot(live: live)
                        }
                        A4BadgeView(a4: settings.a4) {
                            onAction(.navigate(to: .settings))
                        }
                    }
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .padding(.top, 6)
                }

                if problem == .micUnavailable {
                    ProblemBannerView(
                        text: TunerStrings.localized("mic_unavailable"),
                        actionTitle: TunerStrings.localized("retry"),
                        onAction: { onAction(.startListening) }
                    )
                } else if let mic, mic != .granted {
                    let blocked = mic == .blocked
                    ProblemBannerView(
                        text: TunerStrings.localized(blocked ? "mic_blocked_note" : "mic_title"),
                        actionTitle: TunerStrings.localized(blocked ? "mic_open_settings" : "mic_allow"),
                        onAction: blocked ? onOpenSettings : onRequestMic
                    )
                }

                if showDone {
                    DoneBannerView(
                        tuning: tuning,
                        a4: settings.a4,
                        onAgain: {
                            showDone = false
                            onAction(.tuneAgain)
                        }
                    )
                    .padding(.top, 10)
                    .transition(reduceMotion ? .opacity : .opacity.combined(with: .move(edge: .top)))
                }

                GeometryReader { geo in
                    let geoWidthClass = WindowWidthClass.from(width: geo.size.width)
                    let isTabletCanvas = geo.size.width >= 660 && geo.size.height >= 620
                    let split = geoWidthClass == .expanded || (geo.size.width > geo.size.height && geo.size.width > 560)
                    let compact = geo.size.height < 460

                    ZStack {
                        if lockFlash > 0 {
                            RoundedRectangle(cornerRadius: 28, style: .continuous)
                                .fill(colors.tuned.opacity(0.22 * lockFlash))
                        }

                        if isTabletCanvas {
                            tabletStudioLayout(size: geo.size, active: activeStringIndex)
                        } else if split {
                            HStack(spacing: 16) {
                                LiveDisplaySlot(
                                    live: live,
                                    tuning: tuning,
                                    settings: settings,
                                    done: done,
                                    selected: selected,
                                    allDone: allDone,
                                    compact: compact
                                )
                                .frame(maxWidth: .infinity, maxHeight: .infinity)
                                controlsView(active: activeStringIndex)
                                    .frame(maxWidth: .infinity)
                            }
                            .frame(maxWidth: 1040)
                            .frame(maxWidth: .infinity, maxHeight: .infinity)
                        } else {
                            VStack(spacing: 0) {
                                LiveDisplaySlot(
                                    live: live,
                                    tuning: tuning,
                                    settings: settings,
                                    done: done,
                                    selected: selected,
                                    allDone: allDone,
                                    compact: compact
                                )
                                .frame(maxWidth: .infinity, maxHeight: .infinity)
                                controlsView(active: activeStringIndex)
                            }
                            .frame(maxWidth: geoWidthClass == .medium ? 600 : 520)
                            .frame(maxWidth: .infinity, maxHeight: .infinity)
                        }
                    }
                }
            }
            .padding(.horizontal, 12)

            if !sheetOpen, let deleted = undoDeleted {
                VStack {
                    Spacer()
                    UndoBannerView(tuning: deleted.tuning) {
                        let item = undoDeleted
                        undoDeleted = nil
                        if let item {
                            onAction(.restoreCustomTuning(item.tuning, select: item.wasSelected))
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
                current: tuning,
                custom: customTunings,
                naming: settings.naming,
                recent: settings.recentTunings.compactMap { id in
                    Tunings.find(id, custom: customTunings)
                },
                undoTuning: undoDeleted?.tuning,
                onUndo: {
                    let item = undoDeleted
                    undoDeleted = nil
                    if let item {
                        onAction(.restoreCustomTuning(item.tuning, select: item.wasSelected))
                    }
                },
                onPick: { t in
                    onAction(.selectTuning(id: t.id))
                    sheetOpen = false
                },
                onDelete: { t in
                    undoDeleted = (tuning: t, wasSelected: t.id == tuning.id)
                    undoToken += 1
                    onAction(.deleteCustomTuning(id: t.id))
                },
                onNew: { instrument in
                    sheetOpen = false
                    Task { @MainActor in
                        onAction(.navigate(to: .customTuning(instrument)))
                    }
                }
            )
            .presentationDetents([.medium, .large])
        }
        .onAppear {
            if !lockBaselineReady {
                lastLock = lockCount
                lockBaselineReady = true
            }
        }
        .onChange(of: lockCount) { _, newLock in
            if !lockBaselineReady {
                lastLock = newLock
                lockBaselineReady = true
                return
            }
            if newLock > lastLock && !reduceMotion {
                lockFlash = 1
                withAnimation(.easeOut(duration: 0.45)) {
                    lockFlash = 0
                }
            }
            lastLock = newLock
        }
        .task(id: "\(allDone)-\(done.allSatisfy { !$0 })") {
            let nothingDone = done.allSatisfy { !$0 }
            if nothingDone {
                doneShown = false
                showDone = false
                return
            }
            guard allDone, !doneShown else { return }
            doneShown = true
            try? await Task.sleep(for: .milliseconds(400))
            guard !Task.isCancelled else { return }
            if reduceMotion {
                showDone = true
            } else {
                withAnimation(.easeOut(duration: 0.25)) { showDone = true }
            }
            #if DEBUG
            let holdMs = ProcessInfo.processInfo.arguments.contains("--uitest") ? 15_000 : 3_500
            #else
            let holdMs = 3_500
            #endif
            try? await Task.sleep(for: .milliseconds(holdMs))
            guard !Task.isCancelled else { return }
            if reduceMotion {
                showDone = false
            } else {
                withAnimation(.easeIn(duration: 0.2)) { showDone = false }
            }
        }
    }

    @ViewBuilder
    private var topBar: some View {
        TopBarGlassGroup {
            TuningChipView(tuning: tuning, naming: settings.naming) {
                sheetOpen = true
            }
            Spacer(minLength: 4)
            if widthClass != .compact {
                if showListeningPill {
                    LiveListeningPillSlot(live: live)
                }
                if nonDefaultA4 {
                    A4BadgeView(a4: settings.a4) {
                        onAction(.navigate(to: .settings))
                    }
                }
            }
            Button {
                onAction(.navigate(to: .reference))
            } label: {
                Image(systemName: "speaker.wave.2")
                    .font(.system(size: 16, weight: .semibold))
                    .foregroundStyle(colors.onSurface)
                    .frame(width: 44, height: 44)
                    .plainGlassPill(interactive: true, fallbackFill: colors.surface)
            }
            .buttonStyle(.plain)
            .accessibilityLabel(TunerStrings.localized("ref_title"))
            .accessibilityIdentifier("tuner.referenceButton")

            Button {
                onAction(.navigate(to: .settings))
            } label: {
                Image(systemName: "gearshape")
                    .font(.system(size: 16, weight: .semibold))
                    .foregroundStyle(colors.onSurface)
                    .frame(width: 44, height: 44)
                    .plainGlassPill(interactive: true, fallbackFill: colors.surface)
            }
            .buttonStyle(.plain)
            .accessibilityLabel(TunerStrings.localized("settings"))
            .accessibilityIdentifier("tuner.settingsButton")
        }
    }

    @ViewBuilder
    private func controlsView(active: Int?) -> some View {
        VStack(spacing: 8) {
            ModePickerView(mode: settings.mode) { mode in
                onAction(.setMode(mode))
            }
            .equatable()
            .frame(maxWidth: 400)
            .padding(.vertical, 6)

            HeadstockView(
                tuning: tuning,
                naming: settings.naming,
                active: active,
                done: done,
                leftHanded: settings.leftHanded,
                onSelect: { onAction(.selectString(index: $0)) },
                onPlay: { onAction(.playReference(index: $0)) }
            )
            .environment(\.layoutDirection, .leftToRight)
            .padding(.bottom, 12)
        }
    }

    @ViewBuilder
    private func tabletStudioLayout(size: CGSize, active: Int?) -> some View {
        let isLandscape = size.width > size.height
        let bodyH = max(0, size.height - 20)

        Group {
            if isLandscape {
                let leftW = max(0, (size.width - 14) * 0.60)
                HStack(spacing: 14) {
                    if settings.style == .trace {
                        tabletMeterCard
                            .frame(width: leftW, height: bodyH)
                    } else {
                        let topH = max(0, (bodyH - 14) * 0.58)
                        VStack(spacing: 14) {
                            tabletMeterCard
                                .frame(height: topH)
                            tabletTraceCard
                                .frame(maxWidth: .infinity, maxHeight: .infinity)
                        }
                        .frame(width: leftW, height: bodyH)
                    }

                    tabletRackCard(active: active, horizontalCompact: false)
                        .frame(maxWidth: .infinity, maxHeight: .infinity)
                }
            } else {
                let meterH = settings.style == .trace ? max(0, (bodyH - 14) * 0.68) : max(0, (bodyH - 28) * 0.48)
                VStack(spacing: 14) {
                    tabletMeterCard
                        .frame(height: meterH)

                    if settings.style != .trace {
                        tabletTraceCard
                            .frame(height: max(0, (bodyH - 28) * 0.24))
                    }

                    tabletRackCard(active: active, horizontalCompact: true)
                        .frame(maxWidth: .infinity, maxHeight: .infinity)
                }
            }
        }
        .padding(.vertical, 10)
        .frame(maxWidth: .infinity, maxHeight: .infinity)
    }

    private var tabletMeterCard: some View {
        tabletCard {
            VStack(spacing: 10) {
                HStack(spacing: 12) {
                    Text(TunerStrings.localized("set_display"))
                        .font(.system(size: 11, weight: .bold))
                        .tracking(0.6)
                        .textCase(.uppercase)
                        .foregroundStyle(colors.muted)
                    Spacer(minLength: 8)
                    DisplayStylePickerView(style: settings.style) { style in
                        onAction(.setDisplayStyle(style))
                    }
                    .equatable()
                    .frame(maxWidth: 340)
                }

                LiveDisplaySlot(
                    live: live,
                    tuning: tuning,
                    settings: settings,
                    done: done,
                    selected: selected,
                    allDone: allDone,
                    compact: false,
                    expanded: true
                )
                .frame(maxWidth: .infinity, maxHeight: .infinity)
            }
        }
    }

    private var tabletTraceCard: some View {
        tabletCard {
            LiveStabilityTraceSlot(live: live, toleranceCents: settings.toleranceCents)
        }
    }

    private func tabletRackCard(active: Int?, horizontalCompact: Bool) -> some View {
        tabletCard {
            VStack(spacing: 12) {
                QuickTuningChipsView(
                    current: tuning,
                    custom: customTunings,
                    recentIds: settings.recentTunings,
                    onSelect: { onAction(.selectTuning(id: $0)) }
                )

                ModePickerView(mode: settings.mode) { mode in
                    onAction(.setMode(mode))
                }
                .equatable()

                HeadstockView(
                    tuning: tuning,
                    naming: settings.naming,
                    active: active,
                    done: done,
                    leftHanded: settings.leftHanded,
                    onSelect: { onAction(.selectString(index: $0)) },
                    onPlay: { onAction(.playReference(index: $0)) },
                    expanded: true,
                    horizontalCompact: horizontalCompact,
                    a4: settings.a4
                )
                .environment(\.layoutDirection, .leftToRight)
                .frame(maxWidth: .infinity, maxHeight: .infinity)
            }
        }
    }

    private func tabletCard<Content: View>(@ViewBuilder content: () -> Content) -> some View {
        content()
            .padding(16)
            .frame(maxWidth: .infinity, maxHeight: .infinity)
            .background(
                RoundedRectangle(cornerRadius: 24, style: .continuous)
                    .fill(colors.surface)
                    .overlay(
                        RoundedRectangle(cornerRadius: 24, style: .continuous)
                            .strokeBorder(colors.track.opacity(colors.isDark ? 0.22 : 0.45), lineWidth: 1)
                    )
            )
    }
}

private struct TopBarGlassGroup<Content: View>: View {
    @ViewBuilder let content: () -> Content

    var body: some View {
        if #available(iOS 26, *) {
            GlassEffectContainer(spacing: 8) {
                HStack(spacing: 8) {
                    content()
                }
            }
        } else {
            HStack(spacing: 8) {
                content()
            }
        }
    }
}

private struct ModePickerView: View, Equatable {
    let mode: DetectMode
    let onSelect: @MainActor (DetectMode) -> Void

    nonisolated static func == (lhs: Self, rhs: Self) -> Bool {
        lhs.mode == rhs.mode
    }

    var body: some View {
        Picker("", selection: Binding(
            get: { mode },
            set: { onSelect($0) }
        )) {
            Text(TunerStrings.localized("mode_auto")).tag(DetectMode.auto)
            Text(TunerStrings.localized("mode_pick")).tag(DetectMode.pick)
            Text(TunerStrings.localized("mode_chromatic")).tag(DetectMode.chromatic)
        }
        .pickerStyle(.segmented)
        .controlSize(.large)
        .labelsHidden()
        .accessibilityIdentifier("tuner.modePicker")
    }
}

private struct DisplayStylePickerView: View, Equatable {
    let style: DisplayStyle
    let onSelect: @MainActor (DisplayStyle) -> Void

    nonisolated static func == (lhs: Self, rhs: Self) -> Bool {
        lhs.style == rhs.style
    }

    var body: some View {
        Picker("", selection: Binding(
            get: { style },
            set: { onSelect($0) }
        )) {
            Text(TunerStrings.localized("style_dial")).tag(DisplayStyle.dial)
            Text(TunerStrings.localized("style_strobe")).tag(DisplayStyle.strobe)
            Text(TunerStrings.localized("style_field")).tag(DisplayStyle.field)
            Text(TunerStrings.localized("style_trace")).tag(DisplayStyle.trace)
        }
        .pickerStyle(.segmented)
        .controlSize(.large)
        .labelsHidden()
        .accessibilityIdentifier("tuner.stylePicker")
    }
}

private struct QuickTuningChipsView: View {
    let current: Tuning
    let custom: [Tuning]
    let recentIds: [String]
    let onSelect: (String) -> Void

    @Environment(\.tunerColors) private var colors

    private var slots: [Tuning] {
        var result: [Tuning] = []
        var seen = Set<String>()
        func appendIfNew(_ tuning: Tuning?) {
            guard let tuning, !seen.contains(tuning.id), result.count < 3 else { return }
            seen.insert(tuning.id)
            result.append(tuning)
        }
        for id in recentIds {
            appendIfNew(Tunings.find(id, custom: custom))
        }
        for preset in Tunings.presets(current.instrument) {
            appendIfNew(preset)
        }
        return result
    }

    var body: some View {
        HStack(spacing: 8) {
            ForEach(slots, id: \.id) { t in
                let selected = t.id == current.id
                Button {
                    onSelect(t.id)
                } label: {
                    Text(TunerStrings.tuningName(t))
                        .font(.system(size: 13, weight: selected ? .bold : .semibold))
                        .foregroundStyle(selected ? colors.tuned : colors.onSurface)
                        .lineLimit(1)
                        .minimumScaleFactor(0.8)
                        .padding(.horizontal, 12)
                        .frame(maxWidth: .infinity, minHeight: 44)
                        .background(
                            Capsule(style: .continuous)
                                .fill(selected ? colors.tuned.opacity(0.18) : colors.surface2)
                        )
                        .overlay(
                            Capsule(style: .continuous)
                                .strokeBorder(selected ? colors.tuned.opacity(0.75) : colors.track.opacity(0.35), lineWidth: 1)
                        )
                }
                .buttonStyle(.plain)
                .accessibilityAddTraits(selected ? [.isSelected] : [])
            }
        }
    }
}

private struct LiveListeningPillSlot: View {
    let live: LiveAudioModel

    var body: some View {
        ListeningStatusPillView(levelDb: live.reading.levelDb, hasSignal: live.reading.hasSignal)
    }
}

private struct LiveStabilityTraceSlot: View {
    let live: LiveAudioModel
    let toleranceCents: Int

    var body: some View {
        StabilityTraceCanvas(
            reading: live.reading,
            history: live.history,
            toleranceCents: toleranceCents
        )
    }
}

private struct LiveDisplaySlot: View {
    let live: LiveAudioModel
    let tuning: Tuning
    let settings: TunerSettings
    let done: [Bool]
    let selected: Int
    let allDone: Bool
    let compact: Bool
    var expanded: Bool = false

    var body: some View {
        let r = live.reading
        let lockedCurrent = r.targetIndex.map { $0 < done.count && done[$0] } ?? false
        let hint = TunerDisplayMath.resolveHint(
            reading: r,
            tuning: tuning,
            mode: settings.mode,
            selected: selected,
            lockedCurrent: lockedCurrent,
            allDone: allDone,
            naming: settings.naming
        )
        let strobeHint = TunerDisplayMath.resolveStrobeHint(reading: r, baseHint: hint)
        let a11y = TunerDisplayMath.resolveReadingA11y(reading: r, naming: settings.naming)
        let model = DisplayModel(
            reading: r,
            hint: TunerStrings.hintText(hint),
            strobeHint: TunerStrings.strobeHintText(strobeHint),
            description: TunerStrings.readingA11yText(a11y, hint: hint),
            toleranceCents: settings.toleranceCents,
            naming: settings.naming,
            history: settings.style == .trace ? live.history : nil,
            compact: compact,
            expanded: expanded
        )

        switch settings.style {
        case .dial:
            DialCanvas(model: model)
        case .strobe:
            StrobeCanvas(model: model)
        case .field:
            FieldCanvas(model: model)
                .padding(.vertical, expanded ? 0 : 10)
        case .trace:
            TraceCanvas(model: model)
        }
    }
}

private struct A4BadgeView: View {
    let a4: Int
    let onTap: () -> Void

    @Environment(\.tunerColors) private var colors

    var body: some View {
        Button(action: onTap) {
            Text(TunerStrings.formatted("set_a4_value", Int64(a4)))
                .font(.system(size: 12, weight: .semibold, design: .monospaced))
                .foregroundStyle(colors.onSurface)
                .lineLimit(1)
                .padding(.horizontal, 10)
                .padding(.vertical, 5)
                .background(
                    Capsule(style: .continuous)
                        .fill(colors.surface)
                        .overlay(
                            Capsule(style: .continuous)
                                .strokeBorder(colors.track.opacity(0.6), lineWidth: 1)
                        )
                )
                .frame(minHeight: 44)
                .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityIdentifier("tuner.a4Badge")
    }
}

@MainActor
private func postAccessibilityAnnouncement(_ message: String) {
    #if canImport(UIKit)
    UIAccessibility.post(notification: .announcement, argument: message)
    #endif
}

private struct UndoBannerView: View {
    let tuning: Tuning
    let onUndo: () -> Void

    @Environment(\.tunerColors) private var colors

    private var message: String {
        TunerStrings.formatted("deleted_tuning", TunerStrings.tuningName(tuning))
    }

    var body: some View {
        HStack(spacing: 8) {
            Text(message)
                .font(.system(size: 13))
                .foregroundStyle(colors.onSurface)
                .lineLimit(1)
            Spacer(minLength: 4)
            Button(TunerStrings.localized("undo"), action: onUndo)
                .font(.system(size: 13, weight: .semibold))
                .foregroundStyle(colors.tuned)
                .frame(minHeight: 44)
                .contentShape(Rectangle())
                .accessibilityIdentifier("tuner.undoButton")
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
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("tuner.undoBanner")
        .onAppear {
            postAccessibilityAnnouncement(message)
        }
        .onChange(of: tuning.id) { _, _ in
            postAccessibilityAnnouncement(message)
        }
    }
}

private struct TuningChipView: View {
    let tuning: Tuning
    let naming: NoteNaming
    let onTap: () -> Void

    @Environment(\.tunerColors) private var colors
    @Environment(\.dynamicTypeSize) private var dynamicTypeSize

    private var notesText: String {
        tuning.notes
            .map { naming.letter(NoteName.of($0).pitchClass) }
            .joined(separator: " ")
    }

    var body: some View {
        Button(action: onTap) {
            if dynamicTypeSize.isAccessibilitySize {
                HStack(spacing: 10) {
                    VStack(alignment: .leading, spacing: 2) {
                        Text(TunerStrings.tuningName(tuning))
                            .font(.subheadline.weight(.semibold))
                            .foregroundStyle(colors.onSurface)
                            .multilineTextAlignment(.leading)
                            .fixedSize(horizontal: false, vertical: true)
                        Text(notesText)
                            .font(.caption2.monospaced())
                            .foregroundStyle(colors.muted)
                            .multilineTextAlignment(.leading)
                            .fixedSize(horizontal: false, vertical: true)
                            .environment(\.layoutDirection, .leftToRight)
                    }
                    Image(systemName: "chevron.down")
                        .font(.caption2.weight(.semibold))
                        .foregroundStyle(colors.muted)
                }
                .padding(.horizontal, 16)
                .padding(.vertical, 10)
                .frame(minHeight: 44)
                .plainGlassSurface(cornerRadius: 22, interactive: true, fallbackFill: colors.surface)
                .contentShape(RoundedRectangle(cornerRadius: 22, style: .continuous))
            } else {
                HStack(spacing: 8) {
                    Text(TunerStrings.tuningName(tuning))
                        .font(.subheadline.weight(.semibold))
                        .foregroundStyle(colors.onSurface)
                        .lineLimit(1)
                        .minimumScaleFactor(0.85)
                    Text(notesText)
                        .font(.caption2.monospaced())
                        .foregroundStyle(colors.muted)
                        .lineLimit(1)
                        .minimumScaleFactor(0.85)
                        .environment(\.layoutDirection, .leftToRight)
                    Image(systemName: "chevron.down")
                        .font(.caption2.weight(.semibold))
                        .foregroundStyle(colors.muted)
                }
                .padding(.horizontal, 14)
                .padding(.vertical, 10)
                .frame(minHeight: 44)
                .plainGlassPill(interactive: true, fallbackFill: colors.surface)
                .contentShape(Capsule())
            }
        }
        .buttonStyle(.plain)
        .accessibilityIdentifier("tuner.tuningChip")
    }
}

private struct ProblemBannerView: View {
    let text: String
    let actionTitle: String
    let onAction: () -> Void

    @Environment(\.tunerColors) private var colors

    var body: some View {
        HStack(spacing: 8) {
            Text(text)
                .font(.system(size: 13))
                .foregroundStyle(colors.onSurface)
                .frame(maxWidth: .infinity, alignment: .leading)
                .fixedSize(horizontal: false, vertical: true)
            Button(actionTitle, action: onAction)
                .font(.system(size: 13, weight: .semibold))
                .foregroundStyle(colors.tuned)
                .lineLimit(1)
                .frame(minHeight: 44)
                .contentShape(Rectangle())
                .layoutPriority(1)
                .accessibilityIdentifier("tuner.problemBannerAction")
        }
        .padding(.leading, 14)
        .padding(.trailing, 10)
        .padding(.vertical, 6)
        .plainGlassSurface(cornerRadius: 14, fallbackFill: colors.surface)
        .overlay(
            RoundedRectangle(cornerRadius: 14, style: .continuous)
                .strokeBorder(colors.isDark ? .clear : colors.track.opacity(0.45), lineWidth: 1)
        )
        .frame(maxWidth: 640)
        .padding(.top, 10)
    }
}

private struct DoneBannerView: View {
    let tuning: Tuning
    let a4: Int
    let onAgain: () -> Void

    @Environment(\.tunerColors) private var colors

    private var title: String {
        TunerStrings.doneTitle(stringsCount: tuning.strings)
    }

    private var subtitle: String {
        TunerStrings.doneSubtitle(tuning: tuning, a4: a4)
    }

    private var announcement: String {
        "\(title). \(subtitle)"
    }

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
                Text(title)
                    .font(.system(size: 16, weight: .bold))
                    .foregroundStyle(colors.onSurface)
                    .fixedSize(horizontal: false, vertical: true)
                Text(subtitle)
                    .font(.system(size: 12))
                    .foregroundStyle(colors.muted)
                    .fixedSize(horizontal: false, vertical: true)
            }
            Spacer(minLength: 4)
            Button(TunerStrings.localized("tune_again"), action: onAgain)
                .font(.system(size: 14, weight: .semibold))
                .foregroundStyle(colors.tuned)
                .frame(minHeight: 44)
                .contentShape(Rectangle())
                .layoutPriority(1)
                .accessibilityIdentifier("tuner.tuneAgainButton")
        }
        .padding(.leading, 16)
        .padding(.trailing, 12)
        .padding(.vertical, 10)
        .background(
            RoundedRectangle(cornerRadius: 22, style: .continuous)
                .fill(colors.surface)
                .overlay(
                    RoundedRectangle(cornerRadius: 22, style: .continuous)
                        .fill(colors.tuned.opacity(colors.isDark ? 0.14 : 0.10))
                )
        )
        .overlay(
            RoundedRectangle(cornerRadius: 22, style: .continuous)
                .strokeBorder(colors.tuned.opacity(0.55), lineWidth: 1.5)
        )
        .frame(maxWidth: 520)
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("tuner.doneBanner")
        .onAppear {
            postAccessibilityAnnouncement(announcement)
        }
        .onChange(of: announcement) { _, newValue in
            postAccessibilityAnnouncement(newValue)
        }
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
    let onNew: (Instrument) -> Void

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
        onNew: @escaping (Instrument) -> Void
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
                        .controlSize(.large)
                        .labelsHidden()
                        .accessibilityIdentifier("tunings.instrumentPicker")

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
                                                        .map { naming.letter(NoteName.of($0).pitchClass) }
                                                        .joined(separator: " ")
                                                )
                                                .font(.system(size: 11, design: .monospaced))
                                                .foregroundStyle(colors.muted)
                                                .environment(\.layoutDirection, .leftToRight)
                                            }
                                            .padding(.horizontal, 14)
                                            .padding(.vertical, 9)
                                            .frame(minHeight: 44)
                                            .background(RoundedRectangle(cornerRadius: 14, style: .continuous).fill(colors.surface2))
                                        }
                                        .buttonStyle(.plain)
                                        .accessibilityIdentifier("tunings.recent.\(t.id)")
                                    }
                                }
                            }
                        }

                        VStack(spacing: 4) {
                            ForEach(Tunings.presets(instrument), id: \.id) { t in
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

                        Button { onNew(instrument) } label: {
                            HStack(spacing: 10) {
                                Image(systemName: "plus")
                                Text(TunerStrings.localized("new_custom"))
                                    .fontWeight(.semibold)
                            }
                            .foregroundStyle(colors.tuned)
                            .frame(maxWidth: .infinity, minHeight: 44, alignment: .leading)
                            .padding(.horizontal, 12)
                            .contentShape(Rectangle())
                        }
                        .buttonStyle(.plain)
                        .accessibilityIdentifier("tunings.newCustom")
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
                        .accessibilityIdentifier("tunings.done")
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
                        Text(t.notes.map { naming.name($0) }.joined(separator: " "))
                            .font(.system(size: 11, design: .monospaced))
                            .foregroundStyle(colors.muted)
                            .environment(\.layoutDirection, .leftToRight)
                    }
                    Spacer()
                    Image(systemName: selected ? "checkmark.circle.fill" : "circle")
                        .foregroundStyle(selected ? colors.tuned : colors.muted)
                }
                .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .accessibilityIdentifier("tunings.row.\(t.id)")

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
