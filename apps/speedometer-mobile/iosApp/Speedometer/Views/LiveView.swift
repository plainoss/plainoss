import PlainOssUI
import SpeedometerCore
import SwiftUI

struct LiveView: View {
    let store: SpeedStore

    @Environment(\.speedPalette) private var palette
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var showStats = false
    @State private var showAlert = false
    @State private var showHud = false
    @State private var showHistory = false
    @State private var showSettings = false
    @State private var pulseEdge = false
    @State private var toastMessage: String?
    @State private var toastTask: Task<Void, Never>?

    private var state: SpeedState { store.state }

    private var isPermissionGated: Bool {
        store.locationAccess != .precise
    }

    private var isServicesOff: Bool {
        store.locationAccess == .precise && !store.servicesEnabled
    }

    private var statusLineText: String? {
        guard !isPermissionGated, !isServicesOff else { return nil }
        if state.lastFix == nil {
            return L10n.string("gps_finding", default: "Finding satellites…")
        }
        if state.displaySpeedMps == nil && state.dimmed {
            return L10n.string("gps_signal_lost", default: "GPS signal lost")
        }
        return nil
    }

    var body: some View {
        ZStack {
            palette.background.ignoresSafeArea()

            // Pulsing red edge when over the limit
            if !isPermissionGated && state.alert.over && !state.dimmed {
                RoundedRectangle(cornerRadius: 42, style: .continuous)
                    .strokeBorder(palette.red.opacity(pulseEdge ? 0.85 : 0.28), lineWidth: 5)
                    .ignoresSafeArea()
                    .allowsHitTesting(false)
                    .onAppear {
                        guard !reduceMotion else { return }
                        withAnimation(.easeInOut(duration: 0.7).repeatForever(autoreverses: true)) {
                            pulseEdge = true
                        }
                    }
                    .onDisappear { pulseEdge = false }
            }

            GeometryReader { geo in
                let isWideLandscape = geo.size.width > geo.size.height && geo.size.width >= 600
                if isPermissionGated {
                    LocationGateView(
                        access: store.locationAccess,
                        canAsk: store.canAskLocation,
                        unit: state.settings.unit,
                        landscape: isWideLandscape,
                        onRequestLocation: { store.requestLocationPermission() },
                        onOpenSettings: { store.openSystemSettings() }
                    )
                } else if isWideLandscape && !store.prefs.speedOnly {
                    landscapeLayout(width: geo.size.width)
                } else {
                    portraitLayout
                }
            }

            if let toastMessage {
                VStack {
                    Spacer()
                    Text(toastMessage)
                        .font(.subheadline)
                        .foregroundStyle(palette.ink)
                        .padding(.horizontal, 16)
                        .padding(.vertical, 10)
                        .background(palette.surface3, in: RoundedRectangle(cornerRadius: 20, style: .continuous))
                        .padding(.bottom, 120)
                }
                .allowsHitTesting(false)
                .transition(.opacity)
                .accessibilityAddTraits(.updatesFrequently)
            }
        }
        .sheet(isPresented: $showStats) {
            StatsSheetView(
                store: store,
                onHistory: {
                    showStats = false
                    Task { @MainActor in
                        try? await Task.sleep(for: .milliseconds(250))
                        showHistory = true
                    }
                },
                onSettings: {
                    showStats = false
                    Task { @MainActor in
                        try? await Task.sleep(for: .milliseconds(250))
                        showSettings = true
                    }
                }
            )
            .presentationDetents([.medium, .large])
        }
        .sheet(isPresented: $showAlert) {
            AlertSheetView(store: store)
                .presentationDetents([.medium])
        }
        .sheet(isPresented: $showHistory) {
            HistoryView(store: store)
        }
        .sheet(isPresented: $showSettings) {
            SettingsView(store: store)
        }
        .sheet(item: Binding(
            get: { store.activeSummary },
            set: { newValue in
                if newValue == nil && store.activeSummary != nil {
                    if store.prefs.saveHistory {
                        store.saveActiveSummary()
                    } else {
                        store.dismissActiveSummary()
                    }
                }
            }
        )) { summary in
            TripSummarySheetView(
                summary: summary,
                unit: state.settings.unit,
                showSaveActions: true,
                historyEnabled: store.prefs.saveHistory,
                onSave: { store.saveActiveSummary() },
                onDiscard: { store.dismissActiveSummary() }
            )
        }
        .fullScreenCover(isPresented: $showHud) {
            HudView(store: store) { showHud = false }
        }
        .onChange(of: store.prefs.speedOnly) { _, isOn in
            if isOn {
                showStats = false
                showToast(L10n.string("speed_only_hint", default: "Swipe up for stats and controls"))
            }
        }
        .onDisappear {
            toastTask?.cancel()
        }
        .preferredColorScheme(.dark)
    }

    private func showToast(_ message: String) {
        toastTask?.cancel()
        withAnimation(.easeInOut(duration: 0.2)) {
            toastMessage = message
        }
        toastTask = Task { @MainActor in
            try? await Task.sleep(for: .seconds(2.5))
            guard !Task.isCancelled else { return }
            withAnimation(.easeInOut(duration: 0.2)) {
                toastMessage = nil
            }
        }
    }

    private var portraitLayout: some View {
        VStack(spacing: 0) {
            if !store.prefs.speedOnly {
                topBar
                    .padding(.horizontal, 16)
                    .padding(.top, 8)
            }

            gaugePager

            if !store.prefs.speedOnly {
                if isServicesOff {
                    turnOnLocationLine
                        .padding(.bottom, 8)
                } else if let statusLineText {
                    statusLine(statusLineText)
                        .padding(.bottom, 8)
                }
            }

            if !store.prefs.speedOnly {
                bottomDock
                    .padding(.horizontal, 16)
                    .padding(.bottom, 14)
            } else {
                Button {
                    store.prefs.speedOnly = false
                } label: {
                    Image(systemName: "chevron.up.circle")
                        .font(.title2)
                        .foregroundStyle(palette.dim)
                        .frame(minWidth: 44, minHeight: 44)
                }
                .padding(.bottom, 10)
                .accessibilityLabel(L10n.string("speed_only_hint", default: "Swipe up for stats and controls"))
            }
        }
    }

    private func landscapeLayout(width: CGFloat) -> some View {
        let railWidth = min(max(240, width * 0.32), 320)
        return HStack(spacing: 0) {
            VStack(spacing: 0) {
                gaugePager

                if isServicesOff {
                    turnOnLocationLine
                        .padding(.bottom, 10)
                } else if let statusLineText {
                    statusLine(statusLineText)
                        .padding(.bottom, 10)
                }
            }
            .frame(maxWidth: .infinity, maxHeight: .infinity)

            Divider().overlay(palette.line)

            VStack(alignment: .leading, spacing: 14) {
                gpsPill
                    .frame(maxWidth: .infinity, alignment: .leading)

                HStack(spacing: 10) {
                    alertButton
                    hudButton
                    settingsButton
                }

                Spacer(minLength: 4)

                sideStats

                Spacer(minLength: 4)

                tripControl
                    .frame(maxWidth: .infinity, alignment: .leading)

                HStack(spacing: 10) {
                    Button { showStats = true } label: {
                        Label(L10n.string("stats_title", default: "This trip"), systemImage: "chart.xyaxis.line")
                            .font(.subheadline.weight(.semibold))
                            .foregroundStyle(palette.ink)
                            .frame(maxWidth: .infinity, minHeight: 44)
                            .plainGlassPill(interactive: true, fallbackFill: palette.surface1)
                    }
                    .buttonStyle(.plain)

                    Button { showHistory = true } label: {
                        Image(systemName: "clock.arrow.circlepath")
                            .font(.subheadline.weight(.semibold))
                            .foregroundStyle(palette.ink)
                            .frame(width: 44, height: 44)
                            .plainGlassPill(interactive: true, fallbackFill: palette.surface1)
                    }
                    .buttonStyle(.plain)
                    .accessibilityLabel(L10n.string("history_title", default: "History"))
                }
            }
            .padding(18)
            .frame(width: railWidth)
        }
    }

    private var sideStats: some View {
        let unit = state.settings.unit
        let stats = state.tripStats
        let speedSymbol = SpeedFormatting.unitSymbol(unit)
        return VStack(spacing: 8) {
            HStack(spacing: 8) {
                sideStatTile(
                    title: L10n.string("stats_max", default: "Max"),
                    value: stats.maxMps > 0 ? "\(unit.display(stats.maxMps))" : SpeedFormatting.blank,
                    unit: speedSymbol
                )
                sideStatTile(
                    title: L10n.string("stats_avg", default: "Avg"),
                    value: stats.avgMps.map { "\(unit.display($0))" } ?? SpeedFormatting.blank,
                    unit: speedSymbol
                )
            }
            HStack(spacing: 8) {
                sideStatTile(
                    title: L10n.string("stats_distance", default: "Distance"),
                    value: Units.distance(stats.distanceM, unit: unit.distanceUnit).text,
                    unit: SpeedFormatting.distanceSymbol(unit.distanceUnit)
                )
                sideStatTile(
                    title: L10n.string("stats_moving", default: "Moving"),
                    value: SpeedFormatting.duration(stats.movingMs),
                    unit: nil
                )
            }
        }
    }

    private func sideStatTile(title: String, value: String, unit: String?) -> some View {
        VStack(alignment: .leading, spacing: 4) {
            Text(title.uppercased())
                .font(.caption2.weight(.semibold))
                .tracking(0.5)
                .foregroundStyle(palette.muted)
                .lineLimit(1)
            HStack(alignment: .firstTextBaseline, spacing: 3) {
                Text(value)
                    .font(.headline.weight(.semibold).monospacedDigit())
                    .foregroundStyle(palette.ink)
                    .minimumScaleFactor(0.75)
                    .lineLimit(1)
                if let unit {
                    Text(unit)
                        .font(.caption2)
                        .foregroundStyle(palette.muted)
                        .lineLimit(1)
                }
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .padding(10)
        .background(palette.surface1, in: RoundedRectangle(cornerRadius: 12, style: .continuous))
    }

    private var turnOnLocationLine: some View {
        Button {
            store.openSystemSettings()
        } label: {
            Text(L10n.string("gps_turn_on", default: "Turn on location"))
                .font(.subheadline.weight(.medium))
                .foregroundStyle(palette.amber)
                .frame(minWidth: 44, minHeight: 44)
                .padding(.horizontal, 12)
        }
        .buttonStyle(.plain)
    }

    private var gaugePager: some View {
        TabView(selection: Binding(
            get: { store.prefs.gaugeStyle },
            set: { store.prefs.gaugeStyle = $0 }
        )) {
            NumeralGaugeView(
                state: state,
                onTapUnit: { store.cycleUnit() },
                onLongPressSpeed: { showAlert = true },
                onTapLimit: { showAlert = true }
            )
            .tag(GaugeStyle.numeral)

            DialGaugeView(
                state: state,
                onTapUnit: { store.cycleUnit() },
                onLongPressSpeed: { showAlert = true }
            )
            .tag(GaugeStyle.dial)

            TapeGaugeView(
                state: state,
                onTapUnit: { store.cycleUnit() },
                onLongPressSpeed: { showAlert = true }
            )
            .tag(GaugeStyle.tape)

            AmbientGaugeView(
                state: state,
                onTapUnit: { store.cycleUnit() },
                onLongPressSpeed: { showAlert = true }
            )
            .tag(GaugeStyle.ambient)
        }
        .tabViewStyle(.page(indexDisplayMode: store.prefs.speedOnly ? .never : .automatic))
        .indexViewStyle(.page(backgroundDisplayMode: .never))
        .simultaneousGesture(
            DragGesture(minimumDistance: 36)
                .onEnded { value in
                    let dy = value.translation.height
                    let dx = abs(value.translation.width)
                    if dy < -52 && abs(dy) > dx * 1.5 {
                        if store.prefs.speedOnly {
                            store.prefs.speedOnly = false
                        }
                        showStats = true
                    }
                }
        )
        .simultaneousGesture(
            TapGesture()
                .onEnded {
                    if store.prefs.speedOnly {
                        showToast(L10n.string("speed_only_hint", default: "Swipe up for stats and controls"))
                    }
                }
        )
    }

    private func statusLine(_ text: String) -> some View {
        HStack(spacing: 6) {
            Circle()
                .fill(palette.amber)
                .frame(width: 6, height: 6)
            Text(text)
                .font(.caption.weight(.medium))
                .foregroundStyle(palette.muted)
        }
        .accessibilityElement(children: .combine)
    }

    private var topBar: some View {
        HStack(spacing: 10) {
            gpsPill

            Spacer()

            alertButton
            hudButton
            settingsButton
        }
    }

    private var alertButton: some View {
        Button { showAlert = true } label: {
            HStack(spacing: 4) {
                Image(systemName: state.settings.limitMps != nil ? "bell.fill" : "bell")
                if let lim = state.settings.limitInUnit {
                    Text("\(lim)")
                        .monospacedDigit()
                }
            }
            .font(.subheadline.weight(.semibold))
            .foregroundStyle(state.alert.over && !state.dimmed ? palette.onRed : (state.settings.limitMps != nil ? palette.amber : palette.muted))
            .padding(.horizontal, 12)
            .frame(minWidth: 44, minHeight: 38)
            .background(
                state.alert.over && !state.dimmed ? palette.red : Color.clear,
                in: Capsule()
            )
            .plainGlassPill(interactive: true, fallbackFill: palette.surface1)
        }
        .buttonStyle(.plain)
        .accessibilityLabel(L10n.string("settings_alert", default: "Speed alert"))
    }

    private var hudButton: some View {
        Button { showHud = true } label: {
            Image(systemName: "rectangle.portrait.rotate")
                .font(.subheadline.weight(.semibold))
                .foregroundStyle(palette.ink)
                .frame(width: 40, height: 38)
                .plainGlassPill(interactive: true, fallbackFill: palette.surface1)
        }
        .buttonStyle(.plain)
        .accessibilityLabel(L10n.string("hud_title", default: "HUD"))
    }

    private var settingsButton: some View {
        Button { showSettings = true } label: {
            Image(systemName: "gearshape.fill")
                .font(.subheadline.weight(.semibold))
                .foregroundStyle(palette.ink)
                .frame(width: 40, height: 38)
                .plainGlassPill(interactive: true, fallbackFill: palette.surface1)
        }
        .buttonStyle(.plain)
        .accessibilityLabel(L10n.string("settings_title", default: "Settings"))
    }

    private var gpsPill: some View {
        let dotColor: Color
        let label: String
        if !store.servicesEnabled {
            dotColor = palette.amber
            label = L10n.string("gps_off", default: "Location off")
        } else {
            switch state.quality {
            case .searching:
                dotColor = palette.amber
                label = L10n.string("gps_searching", default: "Searching")
            case .weak:
                dotColor = palette.amber
                if let acc = state.accuracyM {
                    label = L10n.format("gps_weak", default: "Weak GPS ±%@ m", "\(Int(acc.rounded()))")
                } else {
                    label = L10n.string("gps_searching", default: "Searching")
                }
            case .good:
                dotColor = palette.green
                if let acc = state.accuracyM {
                    label = L10n.format("gps_good", default: "GPS ±%@ m", "\(Int(acc.rounded()))")
                } else {
                    label = L10n.string("gps_searching", default: "Searching")
                }
            }
        }
        return HStack(spacing: 6) {
            Circle()
                .fill(dotColor)
                .frame(width: 8, height: 8)
            Text(label)
                .font(.caption.weight(.semibold).monospacedDigit())
                .foregroundStyle(palette.ink)
        }
        .padding(.horizontal, 12)
        .frame(minHeight: 38)
        .plainGlassPill(fallbackFill: palette.surface1)
        .accessibilityElement(children: .combine)
    }

    private var bottomDock: some View {
        HStack(spacing: 12) {
            Button { showStats = true } label: {
                Label(L10n.string("stats_title", default: "This trip"), systemImage: "chart.xyaxis.line")
                    .font(.subheadline.weight(.semibold))
                    .foregroundStyle(palette.ink)
                    .frame(minHeight: 44)
                    .padding(.horizontal, 14)
                    .plainGlassPill(interactive: true, fallbackFill: palette.surface1)
            }
            .buttonStyle(.plain)

            Spacer()

            tripControl

            Button { showHistory = true } label: {
                Image(systemName: "clock.arrow.circlepath")
                    .font(.subheadline.weight(.semibold))
                    .foregroundStyle(palette.ink)
                    .frame(width: 44, height: 44)
                    .plainGlassPill(interactive: true, fallbackFill: palette.surface1)
            }
            .buttonStyle(.plain)
            .accessibilityLabel(L10n.string("history_title", default: "History"))
        }
    }

    @ViewBuilder
    private var tripControl: some View {
        switch state.trip.status {
        case .idle:
            Button { store.startTrip() } label: {
                Label(L10n.string("trip_start", default: "Start trip"), systemImage: "record.circle")
                    .font(.subheadline.weight(.semibold))
                    .foregroundStyle(palette.onAmber)
                    .padding(.horizontal, 16)
                    .frame(minHeight: 44)
                    .background(palette.amber, in: Capsule())
            }
            .buttonStyle(.plain)
        case .recording:
            HStack(spacing: 8) {
                Button { store.pauseTrip() } label: {
                    HStack(spacing: 6) {
                        Image(systemName: "pause.fill")
                        Text(SpeedFormatting.duration(state.tripStats.elapsedMs))
                            .monospacedDigit()
                    }
                    .font(.subheadline.weight(.semibold))
                    .foregroundStyle(palette.amber)
                    .padding(.horizontal, 14)
                    .frame(minHeight: 44)
                    .plainGlassPill(interactive: true, fallbackFill: palette.surface2)
                }
                .buttonStyle(.plain)

                Button { store.endTrip() } label: {
                    Image(systemName: "stop.fill")
                        .font(.subheadline.weight(.bold))
                        .foregroundStyle(palette.onRed)
                        .frame(width: 44, height: 44)
                        .background(palette.red, in: Circle())
                }
                .buttonStyle(.plain)
                .accessibilityLabel(L10n.format("trip_stop_description", default: "Stop trip, %@ recorded", SpeedFormatting.duration(state.tripStats.elapsedMs)))
            }
        case .paused:
            HStack(spacing: 8) {
                Button { store.resumeTrip() } label: {
                    HStack(spacing: 6) {
                        Image(systemName: "play.fill")
                        Text(SpeedFormatting.duration(state.tripStats.elapsedMs))
                            .monospacedDigit()
                    }
                    .font(.subheadline.weight(.semibold))
                    .foregroundStyle(palette.onAmber)
                    .padding(.horizontal, 14)
                    .frame(minHeight: 44)
                    .background(palette.amber, in: Capsule())
                }
                .buttonStyle(.plain)
                .accessibilityLabel(L10n.string("stats_badge_paused", default: "Paused"))

                Button { store.endTrip() } label: {
                    Image(systemName: "stop.fill")
                        .font(.subheadline.weight(.bold))
                        .foregroundStyle(palette.onRed)
                        .frame(width: 44, height: 44)
                        .background(palette.red, in: Circle())
                }
                .buttonStyle(.plain)
                .accessibilityLabel(L10n.format("trip_stop_description", default: "Stop trip, %@ recorded", SpeedFormatting.duration(state.tripStats.elapsedMs)))
            }
        }
    }
}

private struct LocationGateView: View {
    let access: LocationAccess
    let canAsk: Bool
    let unit: SpeedUnit
    let landscape: Bool
    let onRequestLocation: () -> Void
    let onOpenSettings: () -> Void

    @Environment(\.speedPalette) private var palette
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var wobble: Double = -1.0

    private var isFirstLaunch: Bool {
        access == .none && canAsk
    }

    private var isApproximate: Bool {
        access == .approximate
    }

    var body: some View {
        if landscape {
            HStack(spacing: 28) {
                speedPreview
                    .frame(maxWidth: .infinity, maxHeight: .infinity)
                ScrollView {
                    cardContent
                        .frame(maxWidth: .infinity)
                }
                .frame(maxWidth: .infinity)
            }
            .padding(.horizontal, 28)
            .padding(.vertical, 16)
        } else {
            VStack(spacing: 24) {
                speedPreview
                    .frame(maxWidth: .infinity, maxHeight: .infinity)
                cardContent
            }
            .padding(.horizontal, 28)
            .padding(.vertical, 24)
        }
    }

    private var speedPreview: some View {
        let limit: Int = {
            switch unit {
            case .kmh: return 80
            case .mph: return 50
            case .knots: return 40
            }
        }()
        let speed = Int((Double(limit) * (0.6 + 0.06 * wobble)).rounded())
        let limitMps = unit.toMps(Double(limit))
        let scale = GaugeScale.forSpeeds(unit: unit, recentMaxMps: 0.0, limitMps: limitMps)
        let fraction = scale.fraction(unit.toMps(Double(speed)))
        let limitFrac = scale.fraction(limitMps)

        return VStack(spacing: 16) {
            Spacer(minLength: 8)
            Text("\(speed)")
                .font(.system(size: 132, weight: .medium).monospacedDigit())
                .minimumScaleFactor(0.45)
                .lineLimit(1)
                .foregroundStyle(palette.ink)
            Text(SpeedFormatting.unitSymbol(unit).uppercased())
                .font(.title3.weight(.semibold))
                .tracking(1.2)
                .foregroundStyle(palette.amber)

            GeometryReader { barGeo in
                ZStack(alignment: .leading) {
                    Capsule()
                        .fill(palette.track)
                        .frame(height: 8)
                    Capsule()
                        .fill(palette.amber)
                        .frame(width: max(0, barGeo.size.width * fraction), height: 8)
                    RoundedRectangle(cornerRadius: 2)
                        .fill(palette.ink)
                        .frame(width: 3, height: 18)
                        .offset(x: max(0, min(barGeo.size.width - 3, barGeo.size.width * limitFrac - 1.5)))
                }
                .frame(height: 18)
            }
            .frame(maxWidth: 200, maxHeight: 18)
            .padding(.top, 8)
            Spacer(minLength: 8)
        }
        .accessibilityHidden(true)
        .onAppear {
            guard !reduceMotion else {
                wobble = 0.0
                return
            }
            withAnimation(.easeInOut(duration: 2.6).repeatForever(autoreverses: true)) {
                wobble = 1.0
            }
        }
    }

    @ViewBuilder
    private var cardContent: some View {
        VStack(spacing: 12) {
            if isFirstLaunch {
                Text(L10n.string("location_intro", default: "Your speed, from GPS.\nNothing leaves your phone."))
                    .font(.title3.weight(.semibold))
                    .foregroundStyle(palette.ink)
                    .multilineTextAlignment(.center)
                    .padding(.bottom, 8)

                Button(action: onRequestLocation) {
                    Text(L10n.string("location_allow", default: "Allow location"))
                        .font(.headline)
                        .foregroundStyle(palette.onAmber)
                        .frame(maxWidth: .infinity, minHeight: 52)
                        .background(palette.amber, in: Capsule())
                }
                .buttonStyle(.plain)

                Text(L10n.string("location_fine_print", default: "Free and open source · No ads · No account"))
                    .font(.caption)
                    .foregroundStyle(palette.muted)
                    .multilineTextAlignment(.center)
            } else {
                Text(
                    isApproximate
                        ? L10n.string("location_approximate_title", default: "Speed needs precise location")
                        : L10n.string("location_denied_title", default: "Speed needs your location")
                )
                .font(.title2.weight(.semibold))
                .foregroundStyle(palette.ink)
                .multilineTextAlignment(.center)
                .accessibilityAddTraits(.isHeader)

                Text(
                    isApproximate
                        ? L10n.string("location_approximate_text", default: "Approximate location is only accurate to a few kilometres, which is too coarse to measure speed. Choose “Precise Location” in Settings.")
                        : L10n.string("location_denied_text", default: "Speedometer reads speed from GPS, so without location it has nothing to show. Your position never leaves this phone.")
                )
                .font(.subheadline)
                .foregroundStyle(palette.muted)
                .multilineTextAlignment(.center)
                .padding(.bottom, 6)

                Button(action: onRequestLocation) {
                    Text(L10n.string("action_try_again", default: "Try again"))
                        .font(.headline)
                        .foregroundStyle(palette.onAmber)
                        .frame(maxWidth: .infinity, minHeight: 52)
                        .background(palette.amber, in: Capsule())
                }
                .buttonStyle(.plain)

                Button(action: onOpenSettings) {
                    Text(L10n.string("action_open_settings", default: "Open settings"))
                        .font(.headline)
                        .foregroundStyle(palette.ink)
                        .frame(maxWidth: .infinity, minHeight: 52)
                        .overlay(Capsule().strokeBorder(palette.line, lineWidth: 1.5))
                }
                .buttonStyle(.plain)
            }
        }
        .frame(maxWidth: 420)
    }
}
