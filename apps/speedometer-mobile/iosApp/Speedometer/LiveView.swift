import PlainOssUI
import SpeedometerShared
import SwiftUI
import UIKit

enum LiveSheetKind: Identifiable {
    case stats
    case alert

    var id: Int {
        switch self {
        case .stats: return 0
        case .alert: return 1
        }
    }
}

struct LiveView: View {
    let ui: SpeedUiState
    let canRequestTemporaryFullAccuracy: Bool
    let onAction: (SpeedUiAction) -> Void
    let onHud: () -> Void
    let onHistory: () -> Void
    let onSettings: () -> Void
    let onRequestLocation: () -> Void
    let onRequestTemporaryFullAccuracy: () -> Void
    let onOpenAppSettings: () -> Void
    let onOpenLocationSettings: () -> Void

    @Environment(\.speedColors) private var colors
    @Environment(\.locale) private var locale
    @Environment(\.layoutDirection) private var layoutDirection
    @Environment(\.plainReduceMotion) private var reduceMotion
    @Environment(\.windowWidthClass) private var widthClass

    @State private var sheet: LiveSheetKind?
    @State private var toastText: String?
    @State private var toastTask: Task<Void, Never>?
    @State private var selectedStyle: SharedGaugeStyle = .numeral

    var body: some View {
        let gated = ui.location == .ask || ui.location == .denied || ui.location == .approximate
        let model = {
            let base = GaugeModel.companion.from(state: ui.speed)
            if ui.location == .off {
                return base.doCopy(
                    speed: base.speed,
                    speedMps: base.speedMps,
                    unit: base.unit,
                    limit: base.limit,
                    limitMps: base.limitMps,
                    over: base.over,
                    overBy: base.overBy,
                    dimmed: base.dimmed,
                    scale: base.scale,
                    acquiring: false,
                    headingDeg: base.headingDeg,
                    headingStale: base.headingStale,
                    altitudeM: base.altitudeM,
                    accelMps2: base.accelMps2
                )
            }
            return base
        }()

        ZStack {
            colors.background.ignoresSafeArea()

            if gated {
                LocationGateLayoutView(
                    gate: ui.location,
                    unit: ui.speed.settings.unit,
                    canRequestTemporaryFullAccuracy: canRequestTemporaryFullAccuracy,
                    onRequestLocation: onRequestLocation,
                    onRequestTemporaryFullAccuracy: onRequestTemporaryFullAccuracy,
                    onOpenAppSettings: onOpenAppSettings
                )
            } else {
                GeometryReader { geo in
                    let landscape = geo.size.width > geo.size.height
                    if landscape {
                        landscapeLayout(model: model)
                    } else {
                        portraitLayout(model: model)
                    }
                }

                if model.over && !model.dimmed {
                    OverLimitEdgeView()
                        .ignoresSafeArea()
                        .allowsHitTesting(false)
                }
            }

            if let toastText {
                VStack {
                    Spacer()
                    Text(toastText)
                        .font(.subheadline)
                        .foregroundStyle(colors.ink)
                        .padding(.horizontal, 16)
                        .padding(.vertical, 10)
                        .plainGlassPill(fallbackFill: colors.surface3)
                        .padding(.bottom, 130)
                        .transition(.opacity)
                }
            }
        }
        .onAppear {
            selectedStyle = ui.app.gaugeStyle
        }
        .onChange(of: ui.app.gaugeStyle) { _, newStyle in
            if selectedStyle != newStyle {
                selectedStyle = newStyle
            }
        }
        .sheet(item: $sheet) { item in
            switch item {
            case .stats:
                StatsSheetView(
                    state: ui.speed,
                    speedOnly: ui.app.speedOnly,
                    onResetMax: { onAction(SpeedUiActionResetMax()) },
                    onRestoreMax: { maxMps, maxAtOffsetMs in
                        onAction(SpeedUiActionRestoreMax(maxMps: maxMps, maxAtOffsetMs: maxAtOffsetMs))
                    },
                    onSpeedOnly: { on in
                        onAction(SpeedUiActionSetSpeedOnly(on: on))
                        if on {
                            sheet = nil
                            showToast(SpeedStrings.localized("speed_only_hint"))
                        }
                    },
                    onHistory: {
                        sheet = nil
                        onHistory()
                    },
                    onSettings: {
                        sheet = nil
                        onSettings()
                    },
                    onDismiss: { sheet = nil }
                )
                .presentationDetents([.medium, .large])
                .presentationDragIndicator(.visible)
                .preferredColorScheme(.dark)

            case .alert:
                AlertSheetView(
                    settings: ui.speed.settings,
                    onSetLimit: { onAction(SpeedUiActionSetLimitInUnit(value: $0.map { KotlinInt(int: Int32($0)) })) },
                    onStepLimit: { onAction(SpeedUiActionStepLimit(steps: Int32($0))) },
                    onSetVibrate: { onAction(SpeedUiActionSetAlertVibrate(on: $0)) },
                    onSetChime: { onAction(SpeedUiActionSetAlertChime(on: $0)) },
                    onDismiss: { sheet = nil }
                )
                .presentationDetents([.medium, .large])
                .presentationDragIndicator(.visible)
                .preferredColorScheme(.dark)
            }
        }
    }

    @ViewBuilder
    private func portraitLayout(model: GaugeModel) -> some View {
        let speedOnly = ui.app.speedOnly
        VStack(spacing: 4) {
            if !speedOnly {
                LiveTopBarView(
                    state: ui.speed,
                    gate: ui.location,
                    onCycleUnit: { onAction(SpeedUiActionCycleUnit()) }
                )
            }

            gaugePager(model: model)
                .frame(maxWidth: .infinity, maxHeight: .infinity)

            if !speedOnly {
                statusLine
                pageDots
                if ui.app.gaugeStyle.usesLimitBar {
                    Button {
                        sheet = .alert
                    } label: {
                        LimitBarView(model: model)
                            .padding(.horizontal, 28)
                            .padding(.vertical, 6)
                    }
                    .buttonStyle(.plain)
                }
                LiveActionDockView(
                    state: ui.speed,
                    onHud: onHud,
                    onToggleTrip: handleTripToggle,
                    onResumeTrip: { onAction(SpeedUiActionResumeTrip()) },
                    onEndTrip: { onAction(SpeedUiActionEndTrip()) }
                )
                .padding(.horizontal, 14)
                .padding(.top, 4)

                statsHandle
            } else {
                speedOnlyControlsBar
            }
        }
        .padding(.bottom, 4)
    }

    @ViewBuilder
    private func landscapeLayout(model: GaugeModel) -> some View {
        let speedOnly = ui.app.speedOnly
        VStack(spacing: 4) {
            if !speedOnly {
                LiveTopBarView(
                    state: ui.speed,
                    gate: ui.location,
                    onCycleUnit: { onAction(SpeedUiActionCycleUnit()) }
                )
            }

            HStack(spacing: 12) {
                VStack(spacing: 4) {
                    gaugePager(model: model)
                        .frame(maxWidth: .infinity, maxHeight: .infinity)
                    if !speedOnly {
                        pageDots
                        if ui.app.gaugeStyle.usesLimitBar {
                            Button {
                                sheet = .alert
                            } label: {
                                LimitBarView(model: model)
                                    .padding(.horizontal, 24)
                                    .padding(.bottom, 4)
                            }
                            .buttonStyle(.plain)
                        }
                    }
                }
                .frame(maxWidth: .infinity, maxHeight: .infinity)

                if !speedOnly {
                    VStack(spacing: 10) {
                        statusLine
                        SideStatsGrid(state: ui.speed)
                        LiveActionDockView(
                            state: ui.speed,
                            onHud: onHud,
                            onToggleTrip: handleTripToggle,
                            onResumeTrip: { onAction(SpeedUiActionResumeTrip()) },
                            onEndTrip: { onAction(SpeedUiActionEndTrip()) }
                        )
                        statsHandle
                    }
                    .frame(maxWidth: widthClass == .expanded ? 460 : 420)
                    .padding(.trailing, 14)
                }
            }

            if speedOnly {
                speedOnlyControlsBar
            }
        }
    }

    private var speedOnlyControlsBar: some View {
        HStack(spacing: 10) {
            Button {
                sheet = .stats
            } label: {
                Text(SpeedStrings.localized("stats_handle"))
                    .font(SpeedTypography.label(size: 13, weight: .semibold))
                    .foregroundStyle(colors.ink)
                    .padding(.horizontal, 18)
                    .frame(minHeight: 44)
                    .plainGlassPill(interactive: true, fallbackFill: colors.surface1.opacity(0.88))
            }
            .buttonStyle(.plain)

            Button {
                onAction(SpeedUiActionSetSpeedOnly(on: false))
            } label: {
                Text(SpeedStrings.localized("speed_only_exit"))
                    .font(SpeedTypography.label(size: 13, weight: .semibold))
                    .foregroundStyle(colors.amber)
                    .padding(.horizontal, 18)
                    .frame(minHeight: 44)
                    .plainGlassPill(interactive: true, fallbackFill: colors.surface1.opacity(0.88))
            }
            .buttonStyle(.plain)
        }
        .padding(.bottom, 8)
    }

    private func gaugePager(model: GaugeModel) -> some View {
        TabView(selection: $selectedStyle) {
            ForEach(SharedGaugeStyle.allCases, id: \.self) { style in
                GaugeContainerView(style: style, model: model)
                    .padding(.horizontal, 12)
                    .tag(style)
            }
        }
        .tabViewStyle(.page(indexDisplayMode: .never))
        .onChange(of: selectedStyle) { _, newStyle in
            if newStyle != ui.app.gaugeStyle {
                onAction(SpeedUiActionSetGaugeStyle(style: newStyle))
            }
        }
        .contentShape(Rectangle())
        .onTapGesture {
            if ui.app.speedOnly {
                sheet = .stats
            }
        }
        .onLongPressGesture {
            sheet = .alert
        }
        .simultaneousGesture(
            DragGesture(minimumDistance: 36)
                .onEnded { value in
                    if value.translation.height < -44 && abs(value.translation.height) > abs(value.translation.width) {
                        sheet = .stats
                    }
                }
        )
        .accessibilityElement(children: .contain)
        .accessibilityAction(named: SpeedStrings.localized("gauge_set_alert")) {
            sheet = .alert
        }
        .accessibilityAction(named: SpeedStrings.localized("gauge_show_stats")) {
            sheet = .stats
        }
    }

    @ViewBuilder
    private var statusLine: some View {
        let formatter = SpeedFormatHelper(locale: locale, isRtl: layoutDirection == .rightToLeft)
        Group {
            if ui.location == .off {
                Button(action: onOpenLocationSettings) {
                    Text(SpeedStrings.localized("gps_turn_on"))
                        .font(.subheadline.weight(.medium))
                        .foregroundStyle(colors.amber)
                }
                .buttonStyle(.plain)
            } else if ui.speed.lastFix == nil {
                let text: String = {
                    if let used = ui.speed.satsUsed?.intValue,
                       let visible = ui.speed.satsVisible?.intValue,
                       visible > 0 {
                        return SpeedStrings.formatted("gps_finding_sats", formatter.int(used), formatter.int(visible))
                    }
                    return SpeedStrings.localized("gps_finding")
                }()
                Text(text)
                    .font(.footnote)
                    .foregroundStyle(colors.muted)
            } else if ui.speed.dimmed {
                Text(SpeedStrings.localized("gps_signal_lost"))
                    .font(.footnote)
                    .foregroundStyle(colors.amber)
            }
        }
        .frame(minHeight: 22)
    }

    private var pageDots: some View {
        HStack(spacing: 4) {
            ForEach(SharedGaugeStyle.allCases, id: \.self) { style in
                let selected = style == ui.app.gaugeStyle
                Button {
                    onAction(SpeedUiActionSetGaugeStyle(style: style))
                } label: {
                    Capsule()
                        .fill(selected ? colors.amber : colors.dim)
                        .frame(width: selected ? 18 : 6, height: 6)
                        .frame(width: 44, height: 44)
                        .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .accessibilityLabel(SpeedStrings.formatted("gauge_dot_description", SpeedStrings.gaugeLabel(style)))
            }
        }
    }

    private var statsHandle: some View {
        Button {
            sheet = .stats
        } label: {
            VStack(spacing: 2) {
                Image(systemName: "chevron.up")
                    .font(.caption.weight(.semibold))
                    .foregroundStyle(colors.muted)
                Text(SpeedStrings.localized("stats_handle"))
                    .font(.caption)
                    .foregroundStyle(colors.muted)
            }
            .frame(maxWidth: .infinity, minHeight: 46)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityLabel(SpeedStrings.localized("gauge_show_stats"))
    }

    private func handleTripToggle() {
        if ui.speed.trip.status == .idle {
            showToast(SpeedStrings.localized("trip_started"))
        }
        onAction(SpeedUiActionToggleTrip())
    }

    private func showToast(_ text: String) {
        toastText = text
        toastTask?.cancel()
        toastTask = Task { @MainActor in
            try? await Task.sleep(for: .seconds(2.5))
            guard !Task.isCancelled else { return }
            toastText = nil
        }
    }
}

struct LiveTopBarView: View {
    let state: SpeedState
    let gate: LocationGate
    let onCycleUnit: () -> Void

    @Environment(\.speedColors) private var colors
    @Environment(\.locale) private var locale
    @Environment(\.layoutDirection) private var layoutDirection
    @State private var flashGreen = false
    @State private var wasSearching = true

    var body: some View {
        let formatter = SpeedFormatHelper(locale: locale, isRtl: layoutDirection == .rightToLeft)
        let (gpsLabel, toneColor, isSearching) = gpsPillInfo(formatter: formatter)
        let showVibrateIcon = UIDevice.current.userInterfaceIdiom != .pad

        HStack(spacing: 8) {
            HStack(spacing: 7) {
                Circle()
                    .fill(flashGreen ? Color(red: 0x06 / 255, green: 0x13 / 255, blue: 0x0D / 255) : toneColor)
                    .frame(width: 7, height: 7)
                Text(gpsLabel)
                    .font(.footnote.weight(.medium))
                    .foregroundStyle(flashGreen ? Color(red: 0x06 / 255, green: 0x13 / 255, blue: 0x0D / 255) : (gate == .off ? colors.amber : colors.muted))
                    .lineLimit(1)
            }
            .padding(.horizontal, 12)
            .frame(minHeight: 34)
            .plainGlassPill(
                tint: flashGreen ? colors.green : nil,
                fallbackFill: flashGreen ? colors.green : colors.surface1
            )
            .onChange(of: isSearching) { _, nowSearching in
                if wasSearching && !nowSearching && gate != .off {
                    flashGreen = true
                    Task { @MainActor in
                        try? await Task.sleep(for: .seconds(1.2))
                        flashGreen = false
                    }
                }
                wasSearching = nowSearching
            }

            Spacer(minLength: 4)

            if state.settings.limitMps != nil {
                HStack(spacing: 6) {
                    if showVibrateIcon {
                        Image(systemName: "iphone.radiowaves.left.and.right")
                            .font(.subheadline)
                            .foregroundStyle(state.settings.alertVibrate ? colors.ink : colors.dim)
                            .opacity(state.settings.alertVibrate ? 1.0 : 0.78)
                    }
                    Image(systemName: "bell.fill")
                        .font(.subheadline)
                        .foregroundStyle(state.settings.alertChime ? colors.ink : colors.dim)
                        .opacity(state.settings.alertChime ? 1.0 : 0.78)
                }
            }

            Button(action: onCycleUnit) {
                let symbol = formatter.speedSymbol(state.settings.unit)
                HStack(spacing: 6) {
                    Text(symbol)
                        .font(SpeedTypography.label(size: 14, weight: .semibold))
                        .foregroundStyle(colors.ink)
                    Image(systemName: "arrow.left.arrow.right")
                        .font(.caption.weight(.semibold))
                        .foregroundStyle(colors.muted)
                }
                .padding(.horizontal, 12)
                .frame(minHeight: 34)
                .plainGlassPill(interactive: true, fallbackFill: colors.surface1)
                .frame(minHeight: 44)
                .accessibilityLabel(SpeedStrings.formatted("unit_chip_description", symbol))
            }
            .buttonStyle(.plain)
        }
        .padding(.horizontal, 14)
        .padding(.top, 4)
    }

    private func gpsPillInfo(formatter: SpeedFormatHelper) -> (String, Color, Bool) {
        if gate == .off {
            return (SpeedStrings.localized("gps_off"), colors.amber, false)
        }
        let acc = state.accuracyM.map { formatter.int(max(1, Int($0.doubleValue.rounded()))) } ?? ""
        switch state.quality {
        case .good:
            return (SpeedStrings.formatted("gps_good", acc), colors.green, false)
        case .weak:
            return (SpeedStrings.formatted("gps_weak", acc), colors.amber, false)
        case .searching:
            if let used = state.satsUsed?.intValue, let vis = state.satsVisible?.intValue, vis > 0 {
                return (SpeedStrings.formatted("gps_searching_sats", formatter.int(used), formatter.int(vis)), colors.amber, true)
            }
            return (SpeedStrings.localized("gps_searching"), colors.amber, true)
        }
    }
}

struct LiveActionDockView: View {
    let state: SpeedState
    let onHud: () -> Void
    let onToggleTrip: () -> Void
    let onResumeTrip: () -> Void
    let onEndTrip: () -> Void

    @Environment(\.speedColors) private var colors
    @Environment(\.locale) private var locale
    @Environment(\.layoutDirection) private var layoutDirection

    var body: some View {
        let formatter = SpeedFormatHelper(locale: locale, isRtl: layoutDirection == .rightToLeft)
        let status = state.trip.status
        let distance = formatter.distance(state.tripStats.distanceM, unit: state.settings.unit.distanceUnit)

        HStack(spacing: 8) {
            Button(action: onHud) {
                VStack(spacing: 2) {
                    Image(systemName: "rectangle.portrait.and.arrow.right")
                        .font(.callout.weight(.semibold))
                        .foregroundStyle(colors.amber)
                    Text(SpeedStrings.localized("hud_title"))
                        .font(SpeedTypography.label(size: 12, weight: .semibold))
                        .foregroundStyle(colors.ink)
                }
                .frame(width: 68, height: 58)
                .plainGlassSurface(cornerRadius: 20, interactive: true, fallbackFill: colors.surface1)
            }
            .buttonStyle(.plain)
            .accessibilityLabel(SpeedStrings.localized("hud_description"))

            if status == .paused {
                Button(action: onResumeTrip) {
                    HStack(spacing: 8) {
                        Circle()
                            .fill(colors.amber)
                            .frame(width: 10, height: 10)
                        VStack(alignment: .leading, spacing: 2) {
                            Text(SpeedStrings.localized("trip_resume"))
                                .font(SpeedTypography.label(size: 15, weight: .semibold))
                                .foregroundStyle(colors.ink)
                                .lineLimit(1)
                            Text(SpeedStrings.formatted("trip_paused_distance", distance))
                                .font(.caption)
                                .foregroundStyle(colors.muted)
                                .lineLimit(1)
                        }
                        Spacer(minLength: 0)
                    }
                    .padding(.horizontal, 12)
                    .frame(maxWidth: .infinity, minHeight: 58)
                    .plainGlassSurface(cornerRadius: 20, interactive: true, fallbackFill: colors.surface1)
                    .overlay(
                        RoundedRectangle(cornerRadius: 20, style: .continuous)
                            .strokeBorder(colors.amber.opacity(0.45), lineWidth: 1)
                    )
                }
                .buttonStyle(.plain)
                .accessibilityLabel(SpeedStrings.formatted("trip_resume_description", distance))

                Button(action: onEndTrip) {
                    Text(SpeedStrings.localized("trip_end"))
                        .font(SpeedTypography.label(size: 15, weight: .semibold))
                        .foregroundStyle(colors.ink)
                        .padding(.horizontal, 16)
                        .frame(minWidth: 74, minHeight: 58)
                        .plainGlassSurface(cornerRadius: 20, interactive: true, fallbackFill: colors.surface1)
                }
                .buttonStyle(.plain)
                .accessibilityLabel(SpeedStrings.formatted("trip_stop_description", distance))
            } else {
                let recording = status == .recording
                let paused = state.autoPaused || (recording && state.dimmed)
                Button(action: onToggleTrip) {
                    HStack(spacing: 10) {
                        RecordDotView(recording: recording, live: recording && !paused)
                        VStack(alignment: .leading, spacing: 2) {
                            HStack(spacing: 6) {
                                Text(SpeedStrings.localized(recording ? "trip_title" : "trip_start"))
                                    .font(SpeedTypography.label(size: 16, weight: .semibold))
                                    .foregroundStyle(colors.ink)
                                    .lineLimit(1)
                                if state.settings.autoTrip {
                                    Text(SpeedStrings.localized("trip_auto_badge").uppercased(with: locale))
                                        .font(SpeedTypography.label(size: 10, weight: .bold))
                                        .foregroundStyle(recording ? colors.onAmber : colors.muted)
                                        .padding(.horizontal, 6)
                                        .padding(.vertical, 2)
                                        .background(recording ? colors.amber : colors.surface3, in: Capsule())
                                }
                            }
                            Text(
                                !recording
                                ? SpeedStrings.localized(state.settings.autoTrip ? "trip_starts_when_moving" : "trip_tap_to_record")
                                : (paused ? SpeedStrings.formatted("trip_paused_distance", distance) : distance)
                            )
                            .font(.caption)
                            .foregroundStyle(colors.muted)
                            .lineLimit(1)
                        }
                        Spacer(minLength: 0)
                    }
                    .padding(.horizontal, 14)
                    .frame(maxWidth: .infinity, minHeight: 58)
                    .plainGlassSurface(cornerRadius: 20, interactive: true, fallbackFill: colors.surface1)
                }
                .buttonStyle(.plain)
                .accessibilityLabel(
                    recording
                    ? SpeedStrings.formatted("trip_stop_description", distance)
                    : SpeedStrings.localized("trip_start_description")
                )
            }
        }
    }
}

private struct RecordDotView: View {
    let recording: Bool
    let live: Bool
    @Environment(\.speedColors) private var colors
    @Environment(\.plainReduceMotion) private var reduceMotion
    @State private var blink = false

    var body: some View {
        Circle()
            .fill(recording ? colors.amber : .clear)
            .overlay(
                Circle()
                    .strokeBorder(recording ? colors.amber : colors.muted, lineWidth: 2)
            )
            .frame(width: 10, height: 10)
            .opacity(live && !reduceMotion ? (blink ? 0.28 : 1.0) : 1.0)
            .onAppear {
                guard live && !reduceMotion else { return }
                withAnimation(.easeInOut(duration: 0.8).repeatForever(autoreverses: true)) {
                    blink = true
                }
            }
    }
}

struct SideStatsGrid: View {
    let state: SpeedState
    @Environment(\.locale) private var locale
    @Environment(\.layoutDirection) private var layoutDirection

    var body: some View {
        let formatter = SpeedFormatHelper(locale: locale, isRtl: layoutDirection == .rightToLeft)
        let unit = state.settings.unit
        let stats = state.tripStats
        let sym = formatter.speedSymbol(unit)
        let maxVal = formatter.int(Int(unit.display(mps: stats.maxMps)))
        let avgVal = stats.avgMps.map { formatter.int(Int(unit.display(mps: $0.doubleValue))) } ?? SpeedFormat.companion.BLANK
        let distVal = formatter.distanceNumber(stats.distanceM, unit: unit.distanceUnit)
        let distSym = formatter.distanceSymbol(unit.distanceUnit)
        let movingVal = formatter.duration(stats.movingMs)

        Grid(horizontalSpacing: 8, verticalSpacing: 8) {
            GridRow {
                StatTileView(label: SpeedStrings.localized("stats_max"), value: maxVal, unit: sym)
                StatTileView(label: SpeedStrings.localized("stats_avg"), value: avgVal, unit: sym)
            }
            GridRow {
                StatTileView(label: SpeedStrings.localized("stats_distance"), value: distVal, unit: distSym)
                StatTileView(label: SpeedStrings.localized("stats_moving"), value: movingVal, unit: nil)
            }
        }
    }
}

struct StatTileView: View {
    let label: String
    let value: String
    let unit: String?
    var dimmed: Bool = false

    @Environment(\.speedColors) private var colors
    @Environment(\.layoutDirection) private var layoutDirection

    var body: some View {
        let hasLatinUnit = unit?.unicodeScalars.contains(where: { ($0.value >= 65 && $0.value <= 90) || ($0.value >= 97 && $0.value <= 122) }) ?? false
        let rtlLatinIsolation = layoutDirection == .rightToLeft && hasLatinUnit
        VStack(alignment: .leading, spacing: 3) {
            Text(label)
                .font(.caption)
                .foregroundStyle(colors.muted)
                .fixedSize(horizontal: false, vertical: true)
            HStack(alignment: .firstTextBaseline, spacing: 4) {
                Text(value)
                    .font(SpeedTypography.numeral(size: 24, weight: .bold))
                    .foregroundStyle(dimmed ? colors.muted : colors.ink)
                if let unit {
                    Text(unit)
                        .font(.caption.weight(.medium))
                        .foregroundStyle(colors.muted)
                }
            }
            .environment(\.layoutDirection, rtlLatinIsolation ? .leftToRight : layoutDirection)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .padding(.horizontal, 12)
        .padding(.vertical, 10)
        .background(colors.surface1, in: RoundedRectangle(cornerRadius: 16, style: .continuous))
    }
}

struct OverLimitEdgeView: View {
    @Environment(\.speedColors) private var colors
    @Environment(\.plainReduceMotion) private var reduceMotion
    @State private var pulse = false

    var body: some View {
        let opacity = reduceMotion ? 0.30 : (pulse ? 0.42 : 0.18)
        GeometryReader { geo in
            let d: CGFloat = 40
            ZStack {
                HStack {
                    LinearGradient(colors: [colors.red.opacity(opacity), .clear], startPoint: .leading, endPoint: .trailing)
                        .frame(width: d)
                    Spacer()
                    LinearGradient(colors: [.clear, colors.red.opacity(opacity)], startPoint: .leading, endPoint: .trailing)
                        .frame(width: d)
                }
                VStack {
                    LinearGradient(colors: [colors.red.opacity(opacity), .clear], startPoint: .top, endPoint: .bottom)
                        .frame(height: d)
                    Spacer()
                    LinearGradient(colors: [.clear, colors.red.opacity(opacity)], startPoint: .top, endPoint: .bottom)
                        .frame(height: d)
                }
            }
            .frame(width: geo.size.width, height: geo.size.height)
        }
        .onAppear {
            guard !reduceMotion else { return }
            withAnimation(.easeInOut(duration: 0.8).repeatForever(autoreverses: true)) {
                pulse = true
            }
        }
    }
}

struct StatsSheetView: View {
    let state: SpeedState
    let speedOnly: Bool
    let onResetMax: () -> Void
    var onRestoreMax: ((Double, KotlinLong?) -> Void)? = nil
    let onSpeedOnly: (Bool) -> Void
    let onHistory: () -> Void
    let onSettings: () -> Void
    let onDismiss: () -> Void

    @Environment(\.speedColors) private var colors
    @Environment(\.locale) private var locale
    @Environment(\.layoutDirection) private var layoutDirection
    @State private var pendingUndo: (maxMps: Double, maxAtOffsetMs: KotlinLong?)?
    @State private var undoTask: Task<Void, Never>?

    var body: some View {
        let formatter = SpeedFormatHelper(locale: locale, isRtl: layoutDirection == .rightToLeft)
        let unit = state.settings.unit
        let sym = formatter.speedSymbol(unit)
        let stats = state.tripStats

        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: 10) {
                    HStack {
                        Text(SpeedStrings.localized("stats_title"))
                            .font(.title2.weight(.bold))
                            .foregroundStyle(colors.ink)
                        let badgeKey: String.LocalizationValue = {
                            switch state.trip.status {
                            case .recording: return state.settings.autoTrip ? "stats_badge_auto" : "stats_badge_recording"
                            case .paused: return "stats_badge_paused"
                            case .idle: return "stats_badge_off"
                            }
                        }()
                        Text(SpeedStrings.localized(badgeKey))
                            .font(SpeedTypography.label(size: 11, weight: .bold))
                            .foregroundStyle(state.trip.status == .idle ? colors.muted : colors.onAmber)
                            .padding(.horizontal, 8)
                            .padding(.vertical, 3)
                            .background(state.trip.status == .idle ? colors.surface3 : colors.amber, in: Capsule())
                        Spacer()
                    }

                    if let pending = pendingUndo {
                        HStack {
                            Text(SpeedStrings.localized("stats_max_reset_done"))
                                .font(.subheadline)
                                .foregroundStyle(colors.ink)
                            Spacer()
                            Button(SpeedStrings.localized("action_undo")) {
                                undoTask?.cancel()
                                onRestoreMax?(pending.maxMps, pending.maxAtOffsetMs)
                                pendingUndo = nil
                            }
                            .font(SpeedTypography.label(size: 14, weight: .semibold))
                            .foregroundStyle(colors.amber)
                            .frame(minHeight: 44)
                        }
                        .padding(.horizontal, 14)
                        .padding(.vertical, 4)
                        .background(colors.surface2, in: RoundedRectangle(cornerRadius: 14, style: .continuous))
                    }

                    HStack {
                        Text(SpeedStrings.localized("stats_last_90s"))
                            .font(.caption)
                            .foregroundStyle(colors.muted)
                        Spacer()
                        if let limit = state.settings.limitInUnit?.intValue {
                            Text(SpeedStrings.formatted("stats_limit", formatter.speed(limit, unit: unit)))
                                .font(.caption.monospacedDigit())
                                .foregroundStyle(colors.muted)
                        }
                    }

                    SparklineView(state: state)
                        .frame(height: 68)

                    Grid(horizontalSpacing: 8, verticalSpacing: 8) {
                        GridRow {
                            StatTileView(
                                label: "\(SpeedStrings.localized("stats_max")) · \(SpeedStrings.localized("stats_reset_max"))",
                                value: formatter.int(Int(unit.display(mps: stats.maxMps))),
                                unit: sym
                            )
                            .contentShape(Rectangle())
                            .onTapGesture {
                                triggerMaxReset(stats: stats)
                            }
                            .onLongPressGesture {
                                triggerMaxReset(stats: stats)
                            }
                            .accessibilityAddTraits(.isButton)
                            .accessibilityAction(named: SpeedStrings.localized("stats_reset_max")) {
                                triggerMaxReset(stats: stats)
                            }

                            StatTileView(
                                label: SpeedStrings.localized("stats_average"),
                                value: stats.avgMps.map { formatter.int(Int(unit.display(mps: $0.doubleValue))) } ?? SpeedFormat.companion.BLANK,
                                unit: sym
                            )
                        }
                        GridRow {
                            StatTileView(
                                label: SpeedStrings.localized("stats_distance"),
                                value: formatter.distanceNumber(stats.distanceM, unit: unit.distanceUnit),
                                unit: formatter.distanceSymbol(unit.distanceUnit)
                            )
                            StatTileView(
                                label: SpeedStrings.localized("stats_moving_time"),
                                value: formatter.duration(stats.movingMs),
                                unit: nil
                            )
                        }
                        GridRow {
                            let alt = state.altitudeM?.doubleValue
                            StatTileView(
                                label: SpeedStrings.localized("stats_altitude"),
                                value: alt.map { formatter.decimal(Double(Units.shared.altitude(meters: $0, unit: unit.altitudeUnit)), places: 0) } ?? SpeedFormat.companion.BLANK,
                                unit: alt != nil ? formatter.lengthSymbol(unit.altitudeUnit) : nil
                            )
                            StatTileView(
                                label: SpeedStrings.localized("stats_heading"),
                                value: state.headingDeg.map { formatter.heading($0.doubleValue) } ?? SpeedFormat.companion.BLANK,
                                unit: nil,
                                dimmed: state.headingStale
                            )
                        }
                    }

                    StatTileView(
                        label: SpeedStrings.localized("stats_odometer"),
                        value: formatter.distanceNumber(state.odometerM, unit: unit.distanceUnit),
                        unit: formatter.distanceSymbol(unit.distanceUnit)
                    )

                    Toggle(isOn: Binding(get: { speedOnly }, set: onSpeedOnly)) {
                        VStack(alignment: .leading, spacing: 2) {
                            Text(SpeedStrings.localized("stats_speed_only"))
                                .font(.body.weight(.medium))
                                .foregroundStyle(colors.ink)
                            Text(SpeedStrings.localized("stats_speed_only_summary"))
                                .font(.caption)
                                .foregroundStyle(colors.muted)
                        }
                    }
                    .toggleStyle(CrispSwitchToggleStyle())
                    .padding(14)
                    .background(colors.surface1, in: RoundedRectangle(cornerRadius: 16, style: .continuous))
                }
                .padding(18)
            }
            .onDisappear {
                undoTask?.cancel()
            }
            .background(colors.sheet.ignoresSafeArea())
            .toolbar {
                ToolbarItem(placement: .topBarLeading) {
                    Button(SpeedStrings.localized("action_done"), action: onDismiss)
                        .foregroundStyle(colors.amber)
                }
                ToolbarItemGroup(placement: .topBarTrailing) {
                    Button(action: onHistory) {
                        Label(SpeedStrings.localized("stats_history"), systemImage: "clock.arrow.circlepath")
                    }
                    Button(action: onSettings) {
                        Label(SpeedStrings.localized("stats_settings"), systemImage: "gearshape")
                    }
                }
            }
        }
    }

    private func triggerMaxReset(stats: TripStats) {
        let gen = UIImpactFeedbackGenerator(style: .medium)
        gen.impactOccurred()
        if stats.maxMps > 0 {
            pendingUndo = (stats.maxMps, stats.maxAtOffsetMs)
            undoTask?.cancel()
            undoTask = Task { @MainActor in
                try? await Task.sleep(for: .seconds(6.0))
                guard !Task.isCancelled else { return }
                pendingUndo = nil
            }
        }
        onResetMax()
    }
}

struct SparklineView: View {
    let state: SpeedState
    @Environment(\.speedColors) private var colors

    var body: some View {
        let unit = state.settings.unit
        let limit = state.settings.limitMps?.doubleValue
        let series = state.recent
        let points = series.points

        Canvas { ctx, size in
            let pad: CGFloat = 4
            let h = max(1, size.height - 2 * pad)
            let window = Double(SpeedSeries.companion.RECENT_WINDOW_MS)
            let start = Double(state.nowMs - SpeedSeries.companion.RECENT_WINDOW_MS)
            let top = max((limit ?? 0.0) * 1.3, series.peakMps + unit.toMps(value: 5.0), unit.toMps(value: 10.0))

            func y(_ mps: Double) -> CGFloat {
                pad + h * CGFloat(1.0 - min(1.0, max(0.0, mps / top)))
            }
            func x(_ offsetMs: Int64) -> CGFloat {
                size.width * CGFloat(min(1.0, max(0.0, (Double(offsetMs) + Double(series.bucketMs) / 2.0 - start) / window)))
            }

            if let limit {
                let limY = y(limit)
                var dash = Path()
                dash.move(to: CGPoint(x: 0, y: limY))
                dash.addLine(to: CGPoint(x: size.width, y: limY))
                ctx.stroke(dash, with: .color(colors.muted), style: StrokeStyle(lineWidth: 1, dash: [3, 4]))
            }

            guard points.count >= 2 else { return }

            var line = Path()
            for (idx, p) in points.enumerated() {
                let pt = CGPoint(x: x(p.offsetMs), y: y(p.meanMps))
                if idx == 0 { line.move(to: pt) } else { line.addLine(to: pt) }
            }
            var fill = line
            fill.addLine(to: CGPoint(x: x(points.last!.offsetMs), y: size.height))
            fill.addLine(to: CGPoint(x: x(points.first!.offsetMs), y: size.height))
            fill.closeSubpath()

            ctx.fill(fill, with: .linearGradient(
                Gradient(colors: [colors.amber.opacity(0.28), colors.amber.opacity(0.0)]),
                startPoint: .zero,
                endPoint: CGPoint(x: 0, y: size.height)
            ))
            ctx.stroke(line, with: .color(colors.amber), style: StrokeStyle(lineWidth: 2, lineCap: .round, lineJoin: .round))

            if let limit {
                let limY = y(limit)
                var clippedCtx = ctx
                clippedCtx.clip(to: Path(CGRect(x: 0, y: 0, width: size.width, height: limY)))
                clippedCtx.stroke(line, with: .color(colors.red), style: StrokeStyle(lineWidth: 2.4, lineCap: .round, lineJoin: .round))
            }
        }
        .background(colors.surface1, in: RoundedRectangle(cornerRadius: 14, style: .continuous))
    }
}

struct AlertSheetView: View {
    let settings: SpeedSettings
    let onSetLimit: (Int?) -> Void
    let onStepLimit: (Int) -> Void
    let onSetVibrate: (Bool) -> Void
    let onSetChime: (Bool) -> Void
    let onDismiss: () -> Void

    @Environment(\.speedColors) private var colors
    @Environment(\.locale) private var locale
    @Environment(\.layoutDirection) private var layoutDirection

    var body: some View {
        let formatter = SpeedFormatHelper(locale: locale, isRtl: layoutDirection == .rightToLeft)
        let unit = settings.unit
        let limit = settings.limitInUnit?.intValue
        let on = limit != nil
        let supportsVibrate = UIDevice.current.userInterfaceIdiom != .pad

        ScrollView {
            VStack(spacing: 12) {
                Toggle(isOn: Binding(get: { on }, set: { if $0 { onStepLimit(0) } else { onSetLimit(nil) } })) {
                    Text(SpeedStrings.localized("alert_title"))
                        .font(.title2.weight(.bold))
                        .foregroundStyle(colors.ink)
                }
                .toggleStyle(CrispSwitchToggleStyle())

                HStack(alignment: .firstTextBaseline, spacing: 6) {
                    Text(limit.map { formatter.int($0) } ?? SpeedStrings.localized("alert_off"))
                        .font(SpeedTypography.numeral(size: 62, weight: .bold))
                        .foregroundStyle(on ? colors.ink : colors.muted)
                    if on {
                        Text(formatter.speedSymbol(unit))
                            .font(SpeedTypography.label(size: 15, weight: .semibold))
                            .foregroundStyle(colors.muted)
                    }
                }

                HStack(spacing: 8) {
                    Button {
                        onStepLimit(-1)
                    } label: {
                        Image(systemName: "minus")
                            .font(.headline)
                            .foregroundStyle(on ? colors.ink : colors.dim)
                            .frame(width: 44, height: 44)
                            .background(colors.surface2, in: Circle())
                    }
                    .disabled(!on)

                    RulerDialView(
                        value: limit ?? Int(unit.defaultLimit),
                        minValue: Int(unit.limitRange.first),
                        maxValue: Int(unit.limitRange.last),
                        enabled: on,
                        onChange: { onSetLimit($0) }
                    )
                    .frame(height: 74)

                    Button {
                        onStepLimit(1)
                    } label: {
                        Image(systemName: "plus")
                            .font(.headline)
                            .foregroundStyle(on ? colors.ink : colors.dim)
                            .frame(width: 44, height: 44)
                            .background(colors.surface2, in: Circle())
                    }
                    .disabled(!on)
                }

                Text(SpeedStrings.localized("alert_hint"))
                    .font(.caption)
                    .foregroundStyle(colors.muted)
                    .multilineTextAlignment(.center)

                if supportsVibrate {
                    Toggle(isOn: Binding(get: { settings.alertVibrate }, set: onSetVibrate)) {
                        VStack(alignment: .leading, spacing: 2) {
                            Text(SpeedStrings.localized("alert_vibrate"))
                                .foregroundStyle(colors.ink)
                            Text(SpeedStrings.localized("alert_vibrate_summary"))
                                .font(.caption)
                                .foregroundStyle(colors.muted)
                        }
                    }
                    .toggleStyle(CrispSwitchToggleStyle())
                    .padding(12)
                    .background(colors.surface1, in: RoundedRectangle(cornerRadius: 16, style: .continuous))
                }

                Toggle(isOn: Binding(get: { settings.alertChime }, set: onSetChime)) {
                    VStack(alignment: .leading, spacing: 2) {
                        Text(SpeedStrings.localized("alert_chime"))
                            .foregroundStyle(colors.ink)
                        Text(SpeedStrings.localized("alert_chime_summary"))
                            .font(.caption)
                            .foregroundStyle(colors.muted)
                    }
                }
                .toggleStyle(CrispSwitchToggleStyle())
                .padding(12)
                .background(colors.surface1, in: RoundedRectangle(cornerRadius: 16, style: .continuous))
            }
            .padding(18)
        }
        .background(colors.sheet.ignoresSafeArea())
    }
}

struct RulerDialView: View {
    let value: Int
    let minValue: Int
    let maxValue: Int
    let enabled: Bool
    let onChange: (Int) -> Void

    @Environment(\.speedColors) private var colors
    @Environment(\.locale) private var locale
    @Environment(\.layoutDirection) private var layoutDirection

    @State private var position: Double = 0
    @State private var dragStartPosition: Double?
    @State private var lastEmitted: Int = 0

    var body: some View {
        let formatter = SpeedFormatHelper(locale: locale)
        let rtl = layoutDirection == .rightToLeft
        let pxPerUnit: CGFloat = 7

        Canvas { ctx, size in
            let centre = size.width / 2
            let baseline = size.height - 22
            let halfUnits = Double(centre / pxPerUnit) + 1
            let from = max(0, Int(floor(position - halfUnits)))
            let to = Int(ceil(position + halfUnits))

            for v in from...to {
                let dx = CGFloat(Double(v) - position) * pxPerUnit
                let x = rtl ? centre - dx : centre + dx
                let height: CGFloat = v % 10 == 0 ? 28 : (v % 5 == 0 ? 20 : 12)
                let tickColor = v % 10 == 0 ? Color(red: 0x9A / 255, green: 0xA4 / 255, blue: 0xA8 / 255)
                    : (v % 5 == 0 ? Color(red: 0x6C / 255, green: 0x76 / 255, blue: 0x7C / 255)
                    : Color(red: 0x4A / 255, green: 0x52 / 255, blue: 0x58 / 255))
                var p = Path()
                p.move(to: CGPoint(x: x, y: baseline - height))
                p.addLine(to: CGPoint(x: x, y: baseline))
                ctx.stroke(p, with: .color(tickColor), lineWidth: 1.5)

                if v % 10 == 0 {
                    let resolved = ctx.resolve(
                        Text(formatter.int(v))
                            .font(SpeedTypography.numeral(size: 12, weight: .medium))
                            .foregroundStyle(colors.muted)
                    )
                    ctx.draw(resolved, at: CGPoint(x: x, y: size.height - 10), anchor: .center)
                }
            }

            // Center amber line + pointer
            var centerBar = Path()
            centerBar.addRoundedRect(in: CGRect(x: centre - 1.5, y: 8, width: 3, height: baseline - 4), cornerSize: CGSize(width: 1.5, height: 1.5))
            ctx.fill(centerBar, with: .color(colors.amber))

            var tri = Path()
            tri.move(to: CGPoint(x: centre - 6, y: 6))
            tri.addLine(to: CGPoint(x: centre + 6, y: 6))
            tri.addLine(to: CGPoint(x: centre, y: 13))
            tri.closeSubpath()
            ctx.fill(tri, with: .color(colors.amber))
        }
        .background(colors.surface1, in: RoundedRectangle(cornerRadius: 14, style: .continuous))
        .opacity(enabled ? 1.0 : 0.35)
        .gesture(
            DragGesture(minimumDistance: 2)
                .onChanged { gesture in
                    guard enabled else { return }
                    if dragStartPosition == nil {
                        dragStartPosition = position
                    }
                    let deltaUnits = Double(gesture.translation.width / pxPerUnit) * (rtl ? 1 : -1)
                    let clamped = min(Double(maxValue), max(Double(minValue), (dragStartPosition ?? Double(value)) + deltaUnits))
                    position = clamped
                    emit(Int(clamped.rounded()))
                }
                .onEnded { _ in
                    guard enabled else { return }
                    dragStartPosition = nil
                    let five = Int((position / 5.0).rounded()) * 5
                    let settled = abs(position - Double(five)) <= 1.2 ? five : Int(position.rounded())
                    let clamped = min(maxValue, max(minValue, settled))
                    position = Double(clamped)
                    emit(clamped)
                }
        )
        .onAppear {
            position = Double(value)
            lastEmitted = value
        }
        .onChange(of: value) { _, newValue in
            lastEmitted = newValue
            if dragStartPosition == nil {
                position = Double(newValue)
            }
        }
    }

    private func emit(_ v: Int) {
        let clamped = min(maxValue, max(minValue, v))
        guard clamped != lastEmitted else { return }
        lastEmitted = clamped
        if clamped % 5 == 0 {
            let gen = UISelectionFeedbackGenerator()
            gen.selectionChanged()
        }
        onChange(clamped)
    }
}
