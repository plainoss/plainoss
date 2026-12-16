import PlainOssUI
import SunTrackerShared
import SwiftUI

struct SkyTabView: View {
    let ui: SunUiState
    let controller: SunController
    let onOpenSearch: () -> Void
    let onRequestLocation: () -> Void

    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @Environment(\.horizontalSizeClass) private var sizeClass
    @State private var glideTask: Task<Void, Never>?
    @State private var laterEvent: HorizonEvent?
    @State private var summaryHeight: CGFloat = 116
    @State private var dockHeight: CGFloat = 132

    var body: some View {
        let state = ui.sun
        let sun = state.sun
        let skyDay = SkyDay.companion.compute(place: state.place, date: state.date)
        let palette = SkyPalette.shared.forAltitude(altitude: sun.altitude)
        let inkColor = palette.isDark ? SunThemeColors.nightInk : SunThemeColors.dayInk
        let nextEvent = SkyDaysKt.nextHorizonEvent(
            events: skyDay.horizonEvents + (laterEvent.map { [$0] } ?? []),
            fromMillis: state.epochMillis
        )

        GeometryReader { geo in
            let isWide = geo.size.width > geo.size.height && (sizeClass == .regular || geo.size.width >= 660)
            let isLandscape = geo.size.width > geo.size.height

            Group {
                if isLandscape {
                    landscapeLayout(
                        geo: geo,
                        isWide: isWide,
                        state: state,
                        sun: sun,
                        skyDay: skyDay,
                        palette: palette,
                        inkColor: inkColor,
                        nextEvent: nextEvent
                    )
                } else {
                    portraitLayout(
                        geo: geo,
                        state: state,
                        sun: sun,
                        skyDay: skyDay,
                        palette: palette,
                        inkColor: inkColor,
                        nextEvent: nextEvent
                    )
                }
            }
        }
        .task(id: "\(state.place.key)-\(state.date)") {
            let nextEvents = skyDay.next.horizonEvents()
            if !nextEvents.isEmpty {
                laterEvent = nil
                return
            }
            let place = state.place
            let start = shiftDays(state.date, by: 2)
            let found = await Task.detached(priority: .utility) {
                SkyDaysKt.firstHorizonEventFrom(from: start, place: place, maxDays: 200)
            }.value
            if !Task.isCancelled {
                laterEvent = found
            }
        }
    }

    @ViewBuilder
    private func portraitLayout(
        geo: GeometryProxy,
        state: SunState,
        sun: SunPosition,
        skyDay: SkyDay,
        palette: SkyColors,
        inkColor: Color,
        nextEvent: HorizonEvent?
    ) -> some View {
        // ScrollView extends into the top safe area via `.ignoresSafeArea(edges: .top)`,
        // so include `geo.safeAreaInsets.top` to stop the details peek cleanly above the dock.
        let pageHeight = max(320, geo.size.height + geo.safeAreaInsets.top - dockHeight - summaryHeight)

        ZStack(alignment: .bottom) {
            ScrollView {
                VStack(spacing: 0) {
                    ZStack(alignment: .top) {
                        SkySceneView(
                            place: state.place,
                            sun: sun,
                            skyDay: skyDay,
                            palette: palette,
                            reduceMotion: reduceMotion,
                            topSafeInset: geo.safeAreaInsets.top,
                            hasHeroBelow: true,
                            onArcTap: { target in glideTo(from: state.epochMillis, target: target) }
                        )
                        .frame(height: pageHeight + 28)

                        VStack(alignment: .leading, spacing: 10) {
                            topBar(state: state, inkColor: inkColor, isDarkSky: palette.isDark)
                            if ui.locating == .locating {
                                locatingHint(inkColor: inkColor)
                            }
                            if ui.isFallbackPlace {
                                fallbackCard(place: state.place, inkColor: inkColor, isDarkSky: palette.isDark)
                            }
                            SkyHeroView(state: state, inkColor: inkColor)
                        }
                        .padding(.top, geo.safeAreaInsets.top + 6)
                        .padding(.horizontal, 16)
                    }

                    SkyDetailsCardView(
                        state: state,
                        skyDay: skyDay,
                        nextEvent: nextEvent,
                        onScrub: { controller.dispatch(action: SunUiActionScrubTo(epochMillis: $0)) },
                        onSelectDate: { controller.dispatch(action: SunUiActionSelectDate(date: $0)) },
                        onSummaryHeight: { summaryHeight = $0 }
                    )
                    .offset(y: -28)
                    .padding(.bottom, max(0, dockHeight - 20))
                }
            }
            .scrollIndicators(.hidden)
            .ignoresSafeArea(edges: .top)

            SkyControlDock(
                state: state,
                bottomInset: geo.safeAreaInsets.bottom,
                onScrub: { controller.dispatch(action: SunUiActionScrubTo(epochMillis: $0)) },
                onSelectDate: { controller.dispatch(action: SunUiActionSelectDate(date: $0)) },
                onNow: { controller.dispatch(action: SunUiActionBackToNow()) }
            )
            .background(
                GeometryReader { dockGeo in
                    Color.clear
                        .onAppear { dockHeight = dockGeo.size.height }
                        .onChange(of: dockGeo.size.height) { _, h in dockHeight = h }
                }
            )
        }
        .background(SunThemeColors.ink)
    }

    @ViewBuilder
    private func landscapeLayout(
        geo: GeometryProxy,
        isWide: Bool,
        state: SunState,
        sun: SunPosition,
        skyDay: SkyDay,
        palette: SkyColors,
        inkColor: Color,
        nextEvent: HorizonEvent?
    ) -> some View {
        let skyShare: CGFloat = isWide ? 0.56 : 0.54
        let skyWidth = geo.size.width * skyShare
        let panelWidth = geo.size.width - skyWidth

        ZStack(alignment: .trailing) {
            SkySceneView(
                place: state.place,
                sun: sun,
                skyDay: skyDay,
                palette: palette,
                reduceMotion: reduceMotion,
                topSafeInset: geo.safeAreaInsets.top,
                hasHeroBelow: false,
                skyWidthOverride: skyWidth,
                onArcTap: { target in glideTo(from: state.epochMillis, target: target) }
            )
            .ignoresSafeArea()

            VStack(alignment: .leading, spacing: 8) {
                topBar(state: state, inkColor: inkColor, isDarkSky: palette.isDark)
                if ui.locating == .locating {
                    locatingHint(inkColor: inkColor)
                }
                Spacer()
            }
            .frame(width: skyWidth)
            .padding(.top, geo.safeAreaInsets.top + 6)
            .padding(.leading, max(16, geo.safeAreaInsets.leading + 8))
            .padding(.trailing, 12)
            .frame(maxWidth: .infinity, alignment: .leading)

            VStack(spacing: 0) {
                ScrollView {
                    VStack(alignment: .leading, spacing: 12) {
                        if ui.isFallbackPlace {
                            fallbackCard(place: state.place, inkColor: inkColor, isDarkSky: palette.isDark)
                                .padding(.horizontal, 12)
                        } else {
                            SkyHeroView(state: state, inkColor: inkColor)
                                .padding(.horizontal, 12)
                        }

                        SkyDetailsCardView(
                            state: state,
                            skyDay: skyDay,
                            nextEvent: nextEvent,
                            onScrub: { controller.dispatch(action: SunUiActionScrubTo(epochMillis: $0)) },
                            onSelectDate: { controller.dispatch(action: SunUiActionSelectDate(date: $0)) },
                            onSummaryHeight: { _ in }
                        )
                    }
                    .padding(.top, geo.safeAreaInsets.top + 8)
                }
                .scrollIndicators(.hidden)

                SkyControlDock(
                    state: state,
                    bottomInset: geo.safeAreaInsets.bottom,
                    onScrub: { controller.dispatch(action: SunUiActionScrubTo(epochMillis: $0)) },
                    onSelectDate: { controller.dispatch(action: SunUiActionSelectDate(date: $0)) },
                    onNow: { controller.dispatch(action: SunUiActionBackToNow()) }
                )
            }
            .frame(width: panelWidth)
            .padding(.trailing, geo.safeAreaInsets.trailing)
        }
        .background(SunThemeColors.ink)
    }

    private func topBar(state: SunState, inkColor: Color, isDarkSky: Bool) -> some View {
        HStack(spacing: 10) {
            LocationChipView(
                place: state.place,
                foreground: inkColor,
                tint: isDarkSky ? SunThemeColors.ink.opacity(0.3) : .white.opacity(0.45),
                onTap: onOpenSearch
            )
            Spacer()
            Button {
                controller.dispatch(action: SunUiActionToggleFavorite(place: state.place))
            } label: {
                Image(systemName: ui.isFavorite ? "star.fill" : "star")
                    .font(.system(size: 17, weight: .semibold))
                    .foregroundStyle(ui.isFavorite ? PhasePalette.sun : inkColor)
                    .frame(width: 42, height: 42)
                    .plainGlassPill(interactive: true, tint: isDarkSky ? SunThemeColors.ink.opacity(0.3) : .white.opacity(0.45))
            }
            .buttonStyle(.plain)
            .accessibilityLabel(
                SunStrings.formatted(ui.isFavorite ? "sky_favorite_remove" : "sky_favorite_add", state.place.name)
            )
        }
    }

    private func locatingHint(inkColor: Color) -> some View {
        HStack(spacing: 8) {
            ProgressView()
                .tint(inkColor)
                .controlSize(.small)
            Text(SunStrings.localized("sky_locating"))
                .font(.caption.weight(.semibold))
                .foregroundStyle(inkColor)
        }
        .padding(.horizontal, 8)
    }

    private func fallbackCard(place: Place, inkColor: Color, isDarkSky: Bool) -> some View {
        VStack(alignment: .leading, spacing: 8) {
            Text(SunStrings.localized("sky_fallback_title"))
                .font(.headline)
                .foregroundStyle(inkColor)
                .accessibilityAddTraits(.isHeader)

            Text(SunStrings.formatted("sky_fallback_body", place.name))
                .font(.subheadline)
                .foregroundStyle(inkColor.opacity(0.84))

            HStack(spacing: 10) {
                Button(action: onRequestLocation) {
                    Label(SunStrings.localized("sky_use_my_location"), systemImage: "location.fill")
                        .font(.subheadline.weight(.semibold))
                        .foregroundStyle(SunThemeColors.amberTextOnSun)
                        .padding(.horizontal, 14)
                        .padding(.vertical, 9)
                        .background(Capsule(style: .continuous).fill(PhasePalette.sun))
                }
                .buttonStyle(.plain)
                .disabled(ui.locating == .locating)

                Button(action: onOpenSearch) {
                    Label(SunStrings.localized("sky_search"), systemImage: "magnifyingglass")
                        .font(.subheadline.weight(.semibold))
                        .foregroundStyle(inkColor)
                        .padding(.horizontal, 14)
                        .padding(.vertical, 9)
                        .overlay(Capsule(style: .continuous).strokeBorder(inkColor.opacity(0.35), lineWidth: 1))
                }
                .buttonStyle(.plain)
            }
            .padding(.top, 4)
        }
        .padding(16)
        .plainGlassSurface(
            cornerRadius: 24,
            interactive: false,
            tint: isDarkSky ? SunThemeColors.ink.opacity(0.35) : .white.opacity(0.5),
            fallbackFill: isDarkSky ? SunThemeColors.inkContainer : .white.opacity(0.9)
        )
    }

    private func glideTo(from start: Int64, target: Int64) {
        glideTask?.cancel()
        if reduceMotion {
            controller.dispatch(action: SunUiActionScrubTo(epochMillis: target))
            return
        }
        glideTask = Task { @MainActor in
            let steps = 32
            let durationNs: UInt64 = 600_000_000 / UInt64(steps)
            for step in 1...steps {
                if Task.isCancelled { return }
                let t = Double(step) / Double(steps)
                let eased = 1 - pow(1 - t, 3)
                let millis = start + Int64((Double(target - start) * eased).rounded())
                controller.dispatch(action: SunUiActionScrubTo(epochMillis: millis))
                try? await Task.sleep(nanoseconds: durationNs)
            }
            controller.dispatch(action: SunUiActionScrubTo(epochMillis: target))
        }
    }

    private func shiftDays(_ date: LocalDate, by days: Int) -> LocalDate {
        let cal = Calendar(identifier: .gregorian)
        var comps = DateComponents()
        comps.year = Int(date.year)
        comps.month = Int(date.monthNumber)
        comps.day = Int(date.dayOfMonth) + days
        let d = cal.date(from: comps) ?? Date()
        let out = cal.dateComponents([.year, .month, .day], from: d)
        return LocalDate(year: Int32(out.year!), month: Int32(out.month!), day: Int32(out.day!))
    }
}

private struct SkyHeroView: View {
    let state: SunState
    let inkColor: Color

    var body: some View {
        let sun = state.sun
        let altText = sun.altitude >= 0
            ? SunStrings.formatted("sky_altitude_above", Format.shared.degrees(value: sun.altitude, decimals: 1))
            : SunStrings.formatted("sky_altitude_below", Format.shared.degrees(value: -sun.altitude, decimals: 1))

        VStack(alignment: .leading, spacing: 2) {
            Text(state.timeText())
                .font(.system(size: 74, weight: .light).monospacedDigit())
                .minimumScaleFactor(0.75)
                .lineLimit(1)
                .foregroundStyle(inkColor)

            Text(SunStrings.phaseName(state.phase))
                .font(.title2.weight(.medium))
                .foregroundStyle(inkColor)

            HStack(spacing: 12) {
                Text(altText)
                Text("\(Format.shared.degrees(value: sun.azimuth, decimals: 0)) \(Format.shared.compass(azimuth: sun.azimuth))")
                if let shadow = state.shadow {
                    Text(SunStrings.formatted("sky_shadow", Format.shared.length(meters: shadow.length, unit: state.unit)))
                }
            }
            .font(.subheadline.monospacedDigit())
            .foregroundStyle(inkColor.opacity(0.84))
            .padding(.top, 2)
        }
        .accessibilityElement(children: .combine)
    }
}

private struct SkySceneView: View {
    let place: Place
    let sun: SunPosition
    let skyDay: SkyDay
    let palette: SkyColors
    let reduceMotion: Bool
    let topSafeInset: CGFloat
    let hasHeroBelow: Bool
    var skyWidthOverride: CGFloat? = nil
    let onArcTap: (Int64) -> Void

    var body: some View {
        let zenithColor = Color(argb: palette.zenith)
        let horizonColor = Color(argb: palette.horizon)
        let glowColor = Color(argb: palette.glow)
        let starAlpha = palette.starAlpha

        let horizonEvents = skyDay.today.horizonEvents()
        let eventLabels = horizonEvents.map { e -> (Double, String) in
            let az = SolarCalculator.shared.position(epochMillis: e.epochMillis, latitude: place.point.latitude, longitude: place.point.longitude).azimuth
            let text = SunCalendar.shared.formatTime(epochMillis: e.epochMillis, zoneId: place.zoneId)
            return (az, text)
        }
        let cardinals: [(Double, String)] = [
            (0.0, Format.shared.labels.north),
            (90.0, Format.shared.labels.east),
            (180.0, Format.shared.labels.south),
            (270.0, Format.shared.labels.west),
        ]

        TimelineView(.animation(minimumInterval: 1.0 / 15.0, paused: reduceMotion || starAlpha <= 0.01)) { timeline in
            let twinklePhase: Float? = (!reduceMotion && starAlpha > 0.01)
                ? Float((timeline.date.timeIntervalSince1970 / 9.0).truncatingRemainder(dividingBy: 1.0) * 2.0 * .pi)
                : nil

            GeometryReader { geo in
                let sceneWidth = Float(skyWidthOverride ?? geo.size.width)
                let arcTop = Float(topSafeInset + (hasHeroBelow ? 220 : 88))
                let band = Float(min(max((geo.size.height - CGFloat(arcTop)) * 0.22, 44), 88))
                let horizonY = Float(geo.size.height) - band - 24
                let frame = SkyFrame.companion.forTrack(
                    track: skyDay.track,
                    latitude: place.point.latitude,
                    width: sceneWidth,
                    top: min(arcTop, horizonY - 36),
                    horizon: horizonY
                )
                let segments = SkyGeometryKt.arcSegments(track: skyDay.track, frame: frame)

                Canvas { context, size in
                    let h = CGFloat(horizonY)
                    // Sky gradient
                    context.fill(
                        Path(CGRect(x: 0, y: 0, width: size.width, height: h)),
                        with: .linearGradient(
                            Gradient(colors: [zenithColor, horizonColor]),
                            startPoint: .zero,
                            endPoint: CGPoint(x: 0, y: h)
                        )
                    )

                    // Stars
                    if starAlpha > 0.01 {
                        for star in Stars.shared.field {
                            let sparkle: Double
                            if let twinklePhase {
                                sparkle = 0.7 + 0.3 * sin(Double(star.phase + twinklePhase * Float(star.speed)))
                            } else {
                                sparkle = 0.85
                            }
                            let fade = 1.0 - Double(star.y) * 0.6
                            let a = min(max(starAlpha * sparkle * fade, 0.0), 1.0)
                            let r = CGFloat(star.radiusDp)
                            let cx = CGFloat(star.x) * size.width
                            let cy = CGFloat(star.y) * h
                            context.fill(
                                Path(ellipseIn: CGRect(x: cx - r, y: cy - r, width: r * 2, height: r * 2)),
                                with: .color(.white.opacity(a))
                            )
                        }
                    }

                    // Sun glow
                    let sunX = CGFloat(frame.x(azimuth: sun.azimuth))
                    let sunY = CGFloat(frame.y(altitude: sun.altitude))
                    let glowStrength = sun.altitude >= 0 ? 1.0 : min(max(1.0 - sun.altitude / -18.0, 0.0), 1.0)
                    if glowStrength > 0 {
                        let glowCenter = CGPoint(
                            x: min(max(sunX, 0), size.width),
                            y: sun.altitude >= 0 ? sunY : h
                        )
                        let outerRadius = max(size.width, size.height) * 0.55
                        context.fill(
                            Path(ellipseIn: CGRect(x: glowCenter.x - outerRadius, y: glowCenter.y - outerRadius, width: outerRadius * 2, height: outerRadius * 2)),
                            with: .radialGradient(
                                Gradient(colors: [glowColor.opacity(0.55 * glowStrength), .clear]),
                                center: glowCenter,
                                startRadius: 0,
                                endRadius: outerRadius
                            )
                        )
                        let innerRadius: CGFloat = 72
                        context.fill(
                            Path(ellipseIn: CGRect(x: glowCenter.x - innerRadius, y: glowCenter.y - innerRadius, width: innerRadius * 2, height: innerRadius * 2)),
                            with: .radialGradient(
                                Gradient(colors: [glowColor.opacity(0.7 * glowStrength), .clear]),
                                center: glowCenter,
                                startRadius: 0,
                                endRadius: innerRadius
                            )
                        )
                    }

                    // Scrim behind top hero text
                    let scrimTone = palette.isDark ? Color.black.opacity(0.28) : Color.white.opacity(0.32)
                    let scrimBottom = CGFloat(arcTop)
                    context.fill(
                        Path(CGRect(x: 0, y: 0, width: size.width, height: scrimBottom)),
                        with: .linearGradient(
                            Gradient(stops: [
                                .init(color: scrimTone, location: 0),
                                .init(color: scrimTone.opacity(0.5), location: 0.7),
                                .init(color: .clear, location: 1),
                            ]),
                            startPoint: .zero,
                            endPoint: CGPoint(x: 0, y: scrimBottom)
                        )
                    )

                    // Above-horizon solar arc
                    for seg in segments where seg.aboveHorizon {
                        if let first = seg.points.first {
                            var p = Path()
                            p.move(to: CGPoint(x: CGFloat(first.x), y: CGFloat(first.y)))
                            for pt in seg.points.dropFirst() {
                                p.addLine(to: CGPoint(x: CGFloat(pt.x), y: CGFloat(pt.y)))
                            }
                            context.stroke(p, with: .color(.white.opacity(0.7)), style: StrokeStyle(lineWidth: 2.5, lineCap: .round, lineJoin: .round))
                        }
                    }

                    // Sun disc when visible
                    if sun.altitude > -1.5 && frame.isInField(azimuth: sun.azimuth) {
                        let warmth = min(max(sun.altitude / 12.0, 0.0), 1.0)
                        let sunLow = Color(red: 1.0, green: 0x8A / 255.0, blue: 0x3D / 255.0)
                        let sunCore = Color(red: 1.0, green: 0xF6 / 255.0, blue: 0xDA / 255.0)
                        let r: CGFloat = 13
                        let rect = CGRect(x: sunX - r, y: sunY - r, width: r * 2, height: r * 2)
                        context.fill(Path(ellipseIn: rect), with: .color(Color.lerp(sunLow, PhasePalette.sun, t: warmth)))
                        let coreR = r * 0.55
                        context.fill(
                            Path(ellipseIn: CGRect(x: sunX - coreR, y: sunY - coreR, width: coreR * 2, height: coreR * 2)),
                            with: .color(sunCore.opacity(0.85))
                        )
                        context.stroke(Path(ellipseIn: rect), with: .color(.white.opacity(0.6)), lineWidth: 1.5)
                    }

                    // Layered landscape hills + warm night windows
                    let hillInk = Color(red: 0x04 / 255.0, green: 0x06 / 255.0, blue: 0x0D / 255.0)
                    let windowWarm = Color(red: 1.0, green: 0xC6 / 255.0, blue: 0x6E / 255.0)
                    let nightness = min(max((starAlpha - 0.2) / 0.6, 0.0), 1.0)
                    let step: CGFloat = 6

                    for (idx, layer) in LandscapeMath.shared.layers.enumerated() {
                        let base = h + CGFloat(band * layer.baseFraction)
                        let amp = CGFloat(layer.amplitudeDp)
                        func ridgeY(_ x: CGFloat) -> CGFloat {
                            base - amp * CGFloat(LandscapeMath.shared.ridge(x: Float(x / max(size.width, 1)), seed: layer.seed))
                        }
                        var hill = Path()
                        hill.move(to: CGPoint(x: 0, y: size.height))
                        var x: CGFloat = 0
                        while x < size.width + step {
                            hill.addLine(to: CGPoint(x: x, y: ridgeY(x)))
                            x += step
                        }
                        hill.addLine(to: CGPoint(x: size.width, y: size.height))
                        hill.closeSubpath()
                        context.fill(hill, with: .color(Color.lerp(horizonColor, hillInk, t: Double(layer.darkness))))

                        if nightness > 0 {
                            for w in LandscapeMath.shared.windows where Int(w.layer) == idx {
                                let wx = CGFloat(w.x) * size.width
                                let wy = ridgeY(wx) + CGFloat(w.depthDp)
                                context.fill(
                                    Path(ellipseIn: CGRect(x: wx - 4, y: wy - 4, width: 8, height: 8)),
                                    with: .color(windowWarm.opacity(0.18 * nightness))
                                )
                                context.fill(
                                    Path(CGRect(x: wx - 0.8, y: wy - 1.1, width: 1.6, height: 2.2)),
                                    with: .color(windowWarm.opacity(0.9 * nightness))
                                )
                            }
                        }
                    }

                    // Dashed below-horizon arc inside the landscape band
                    do {
                        var ctx = context
                        ctx.clip(to: Path(CGRect(x: 0, y: 0, width: size.width, height: h + CGFloat(band))))
                        for seg in segments where !seg.aboveHorizon {
                            if let first = seg.points.first {
                                var p = Path()
                                p.move(to: CGPoint(x: CGFloat(first.x), y: CGFloat(first.y)))
                                for pt in seg.points.dropFirst() {
                                    p.addLine(to: CGPoint(x: CGFloat(pt.x), y: CGFloat(pt.y)))
                                }
                                ctx.stroke(p, with: .color(.white.opacity(0.28)), style: StrokeStyle(lineWidth: 1.5, lineCap: .round, dash: [3, 6]))
                            }
                        }
                        if sun.altitude <= -1.5 && frame.isInField(azimuth: sun.azimuth) && sunY < h + CGFloat(band) {
                            let r: CGFloat = 6
                            ctx.stroke(
                                Path(ellipseIn: CGRect(x: sunX - r, y: sunY - r, width: r * 2, height: r * 2)),
                                with: .color(.white.opacity(0.55)),
                                lineWidth: 1.5
                            )
                        }
                    }

                    // Horizon event ticks & labels
                    for (az, text) in eventLabels where frame.isInField(azimuth: az) {
                        let ex = CGFloat(frame.x(azimuth: az))
                        var tick = Path()
                        tick.move(to: CGPoint(x: ex, y: h - 5))
                        tick.addLine(to: CGPoint(x: ex, y: h + 3))
                        context.stroke(tick, with: .color(.white.opacity(0.7)), style: StrokeStyle(lineWidth: 1.5, lineCap: .round))

                        let clampedX = min(max(ex, 24), size.width - 24)
                        context.draw(
                            Text(text).font(.caption2.weight(.medium).monospacedDigit()).foregroundColor(.white),
                            at: CGPoint(x: clampedX, y: h + 14),
                            anchor: .center
                        )
                    }

                    // Cardinals above the horizon
                    for (az, letter) in cardinals where frame.isInField(azimuth: az) {
                        let cx = min(max(CGFloat(frame.x(azimuth: az)), 16), size.width - 16)
                        context.draw(
                            Text(letter).font(.caption2.weight(.semibold)).foregroundColor(.white.opacity(0.8)),
                            at: CGPoint(x: cx, y: h - 14),
                            anchor: .center
                        )
                    }
                }
                .contentShape(Rectangle())
                .onTapGesture { loc in
                    if let tappedMillis = SkyGeometryKt.nearestArcTime(
                        segments: segments,
                        x: Float(loc.x),
                        y: Float(loc.y),
                        maxDistance: 40,
                        visibleBottom: Float(horizonY + band)
                    )?.int64Value {
                        onArcTap(tappedMillis)
                    }
                }
            }
        }
        .accessibilityLabel(SunStrings.skyDescription(altitude: sun.altitude, azimuth: sun.azimuth, phase: SunPhase.companion.of(altitude: sun.altitude)))
        .accessibilityAction(named: SunStrings.localized("sky_action_show_solar_noon")) {
            onArcTap(skyDay.today.solarNoonMillis)
        }
    }
}

private struct SkyDetailsCardView: View {
    let state: SunState
    let skyDay: SkyDay
    let nextEvent: HorizonEvent?
    let onScrub: (Int64) -> Void
    let onSelectDate: (LocalDate) -> Void
    let onSummaryHeight: (CGFloat) -> Void

    var body: some View {
        let today = skyDay.today
        let zone = state.zoneId
        let model = DayModel(place: state.place, date: state.date)
        let none = SunStrings.localized("sky_peek_none")
        let noneToday = SunStrings.localized("sky_detail_none_today")

        VStack(alignment: .leading, spacing: 14) {
            VStack(alignment: .leading, spacing: 6) {
                Capsule()
                    .fill(SunThemeColors.panelContent.opacity(0.35))
                    .frame(width: 36, height: 4)
                    .frame(maxWidth: .infinity)
                    .padding(.top, 4)

                if let polar = SunStrings.polarMessage(day: today) {
                    Text(polar)
                        .font(.subheadline.weight(.semibold))
                        .foregroundStyle(SunThemeColors.panelContent)
                } else {
                    HStack(spacing: 16) {
                        peekTime(
                            label: SunStrings.localized("event_sunrise"),
                            time: today.sunrise.map { SunCalendar.shared.formatTime(epochMillis: $0.int64Value, zoneId: zone) } ?? none
                        )
                        peekTime(
                            label: SunStrings.localized("event_sunset"),
                            time: today.sunset.map { SunCalendar.shared.formatTime(epochMillis: $0.int64Value, zoneId: zone) } ?? none
                        )
                        peekTime(
                            label: SunStrings.localized("sky_peek_day"),
                            time: SunStrings.dayLengthText(day: today)
                        )
                    }
                }

                if let nextEvent {
                    Text(
                        SunStrings.formatted(
                            "sky_next_event",
                            SunStrings.countdownText(event: nextEvent, fromMillis: state.epochMillis, zoneId: zone)
                        )
                    )
                    .font(.caption.monospacedDigit())
                    .foregroundStyle(SunThemeColors.panelContent.opacity(0.75))
                }
            }
            .background(
                GeometryReader { g in
                    // Include card top padding (12pt), VStack spacing (14pt), and Divider (1pt) so Day length stays cleanly below the dock.
                    Color.clear
                        .onAppear { onSummaryHeight(g.size.height + 27) }
                        .onChange(of: g.size.height) { _, h in onSummaryHeight(h + 27) }
                }
            )

            Divider().overlay(.white.opacity(0.12))

            VStack(spacing: 10) {
                detailRow(
                    label: SunStrings.localized("sky_detail_day_length"),
                    value: SunStrings.dayLengthText(day: today),
                    note: SunStrings.formatted(
                        "sky_detail_day_length_change",
                        Format.shared.signedDelta(millis: skyDay.dayLengthChangeMillis)
                    )
                )
                detailRow(
                    label: SunStrings.localized("event_solar_noon"),
                    value: SunCalendar.shared.formatTime(epochMillis: today.solarNoonMillis, zoneId: zone),
                    note: SunStrings.formatted(
                        "sky_detail_noon_altitude",
                        Format.shared.degrees(value: today.noonAltitude, decimals: 1)
                    )
                )
                detailRow(
                    label: SunStrings.phaseName(.goldenHour),
                    value: SkyDaysKt.phaseWindows(spans: skyDay.spans, phase: .goldenHour, zoneId: zone) ?? noneToday
                )
                detailRow(
                    label: SunStrings.phaseName(.blueHour),
                    value: SkyDaysKt.phaseWindows(spans: skyDay.spans, phase: .blueHour, zoneId: zone) ?? noneToday
                )
            }

            YearCardView(sun: state, onSelectDate: onSelectDate)

            Text(SunStrings.localized("sky_sun_events_title"))
                .font(.headline)
                .foregroundStyle(.white)
                .accessibilityAddTraits(.isHeader)

            EventListView(model: model, sun: state, onScrub: onScrub)

            AboutFooterView()
        }
        .padding(.horizontal, 16)
        .padding(.vertical, 12)
        .background(
            UnevenRoundedRectangle(topLeadingRadius: 28, topTrailingRadius: 28, style: .continuous)
                .fill(SunThemeColors.ink.opacity(0.96))
        )
    }

    private func peekTime(label: String, time: String) -> some View {
        HStack(alignment: .firstTextBaseline, spacing: 5) {
            Text(label)
                .font(.caption.weight(.medium))
                .foregroundStyle(SunThemeColors.panelContent.opacity(0.7))
            Text(time)
                .font(.subheadline.weight(.semibold).monospacedDigit())
                .foregroundStyle(SunThemeColors.panelContent)
        }
        .accessibilityElement(children: .combine)
    }

    private func detailRow(label: String, value: String, note: String? = nil) -> some View {
        HStack(alignment: .top) {
            Text(label)
                .font(.subheadline)
                .foregroundStyle(SunThemeColors.panelContent.opacity(0.72))
                .frame(maxWidth: .infinity, alignment: .leading)
            VStack(alignment: .trailing, spacing: 2) {
                Text(value)
                    .font(.body.monospacedDigit())
                    .foregroundStyle(SunThemeColors.panelContent)
                if let note {
                    Text(note)
                        .font(.caption.monospacedDigit())
                        .foregroundStyle(SunThemeColors.panelContent.opacity(0.65))
                }
            }
        }
        .accessibilityElement(children: .combine)
    }
}

private struct SkyControlDock: View {
    let state: SunState
    let bottomInset: CGFloat
    let onScrub: (Int64) -> Void
    let onSelectDate: (LocalDate) -> Void
    let onNow: () -> Void

    var body: some View {
        let local = SunCalendar.shared.localDateTime(epochMillis: state.epochMillis, zoneId: state.zoneId)
        let minute = Float(local.hour) * 60 + Float(local.minute)
        VStack(spacing: 4) {
            TimeRibbonView(state: state, contentColor: SunThemeColors.panelContent, onScrub: onScrub)
            DateBarView(
                date: state.date,
                showNow: !state.followNow,
                contentColor: SunThemeColors.panelContent,
                place: state.place,
                selectedMinute: minute,
                onSelectDate: onSelectDate,
                onNow: onNow
            )
        }
        .padding(.horizontal, 12)
        .padding(.top, 6)
        .padding(.bottom, max(8, bottomInset > 0 ? 6 : 8))
        .background(SunThemeColors.ink)
    }
}
