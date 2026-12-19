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

    private var state: SpeedState { store.state }

    private var showLocationCard: Bool {
        store.locationAccess != .precise || !store.servicesEnabled
    }

    private var statusLineText: String? {
        guard !showLocationCard else { return nil }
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
            if state.alert.over && !state.dimmed {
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
                if isWideLandscape && !store.prefs.speedOnly {
                    landscapeLayout(width: geo.size.width)
                } else {
                    portraitLayout
                }
            }
        }
        .sheet(isPresented: $showStats) {
            StatsSheetView(store: store)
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
            set: { if $0 == nil { store.dismissActiveSummary() } }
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
        .preferredColorScheme(.dark)
    }

    private var portraitLayout: some View {
        VStack(spacing: 0) {
            if !store.prefs.speedOnly {
                topBar
                    .padding(.horizontal, 16)
                    .padding(.top, 8)
            }

            if showLocationCard {
                locationCard
                    .frame(maxWidth: 520)
                    .padding(.horizontal, 20)
                    .padding(.top, 12)
            }

            gaugePager

            if let statusLineText, !store.prefs.speedOnly {
                statusLine(statusLineText)
                    .padding(.bottom, 8)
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
        let railWidth = min(max(240, width * 0.30), 300)
        return HStack(spacing: 0) {
            VStack(spacing: 0) {
                if showLocationCard {
                    locationCard
                        .padding(.horizontal, 20)
                        .padding(.top, 12)
                }

                gaugePager

                if let statusLineText {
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

                Spacer()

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

    private var locationCard: some View {
        let isServicesOff = store.locationAccess == .precise && !store.servicesEnabled
        let isApprox = store.locationAccess == .approximate
        let title: String
        let body: String
        let actionLabel: String
        let action: () -> Void

        if isServicesOff {
            title = L10n.string("gps_off", default: "Location off")
            body = L10n.string("gps_turn_on", default: "Turn on location")
            actionLabel = L10n.string("action_open_settings", default: "Open settings")
            action = { store.openSystemSettings() }
        } else if isApprox {
            title = L10n.string("location_approximate_title", default: "Speed needs precise location")
            body = L10n.string("location_approximate_text", default: "Approximate location is only accurate to a few kilometres, which is too coarse to measure speed. Choose “Precise Location” in Settings.")
            actionLabel = L10n.string("action_open_settings", default: "Open settings")
            action = { store.openSystemSettings() }
        } else {
            title = L10n.string("location_denied_title", default: "Speed needs your location")
            body = L10n.string("location_denied_text", default: "Speedometer reads speed from GPS, so without location it has nothing to show. Your position never leaves this phone.")
            let canAsk = store.canAskLocation
            actionLabel = canAsk
                ? L10n.string("location_allow", default: "Allow location")
                : L10n.string("action_open_settings", default: "Open settings")
            action = {
                if canAsk {
                    store.requestLocationPermission()
                } else {
                    store.openSystemSettings()
                }
            }
        }

        return VStack(alignment: .leading, spacing: 8) {
            Text(title)
                .font(.headline)
                .foregroundStyle(palette.ink)

            Text(body)
                .font(.footnote)
                .foregroundStyle(palette.muted)

            Button(action: action) {
                Text(actionLabel)
                    .font(.subheadline.weight(.semibold))
                    .foregroundStyle(palette.onAmber)
                    .padding(.horizontal, 16)
                    .frame(minHeight: 40)
                    .background(palette.amber, in: Capsule())
            }
            .buttonStyle(.plain)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .padding(14)
        .background(palette.surface1, in: RoundedRectangle(cornerRadius: 18, style: .continuous))
        .overlay(RoundedRectangle(cornerRadius: 18, style: .continuous).strokeBorder(palette.amber.opacity(0.4), lineWidth: 1))
    }
}
