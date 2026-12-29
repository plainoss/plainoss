import PlainOssUI
import QuartzCore
import SunTrackerCore
import SwiftUI

/// The Sky tab: dynamic altitude-driven sky canvas with interactive sun arc,
/// hero time/phase readout, scrollable dark details sheet + Year Sun Graph + Sun Events,
/// and docked TimeRibbon & DateBar. Adapts cleanly to portrait phones and landscape / iPad split layouts.
struct SkyView: View {
    let store: SunStore
    let onOpenSearch: () -> Void
    let onRequestLocation: () -> Void
    var onStatusBarDarkBehind: ((Bool) -> Void)? = nil
    var scrollToChartsOnAppear: Bool = false

    @Environment(\.plainReduceMotion) private var reduceMotion
    @Environment(\.windowWidthClass) private var widthClass
    @Environment(\.dynamicTypeSize) private var dynamicTypeSize

    @State private var laterPolarEvent: HorizonEvent?
    @State private var glideDriver = SkyGlideDriver()
    @State private var cardUnderStatusBar = false
    @State private var skyScrolled = false
    @State private var isLandscape = false
    @State private var dockHeight: CGFloat = 126
    @State private var summaryPeekHeight: CGFloat = 56

    var body: some View {
        let state = store.sun
        let sun = state.sun
        let skyDay = store.cachedSkyDay(for: state)
        let palette = SkyPalette.forAltitude(sun.altitude)
        let ink = palette.isDark ? SunPaletteColors.nightInk : SunPaletteColors.dayInk
        let nextEvent = SkyDay.nextHorizonEvent(
            events: skyDay.horizonEvents + (laterPolarEvent.map { [$0] } ?? []),
            fromMillis: state.epochMillis
        )
        let statusBarDarkBehind = palette.isDark || (!isLandscape && cardUnderStatusBar)

        GeometryReader { geo in
            // Require >= 560pt width so narrow iPad multitasking windows stay in single-column layout.
            let landscape = geo.size.width > geo.size.height && geo.size.width >= 560
            Group {
                if landscape {
                    landscapeLayout(
                        geo: geo,
                        state: state,
                        sun: sun,
                        skyDay: skyDay,
                        palette: palette,
                        ink: ink,
                        nextEvent: nextEvent
                    )
                } else {
                    portraitLayout(
                        geo: geo,
                        state: state,
                        sun: sun,
                        skyDay: skyDay,
                        palette: palette,
                        ink: ink,
                        nextEvent: nextEvent
                    )
                }
            }
            .onAppear {
                isLandscape = landscape
                onStatusBarDarkBehind?(palette.isDark || (!landscape && cardUnderStatusBar))
            }
            .onChange(of: landscape) { _, newValue in
                isLandscape = newValue
            }
        }
        .onChange(of: statusBarDarkBehind) { _, newValue in
            onStatusBarDarkBehind?(newValue)
        }
        .task(id: "\(state.place.key)|\(state.date)") {
            let todayNextEmpty = skyDay.next.horizonEvents().isEmpty
            if !todayNextEmpty {
                laterPolarEvent = nil
                return
            }
            let place = state.place
            let startFrom = state.date.addingDays(2)
            let found = await Task.detached(priority: .utility) {
                SkyDay.firstHorizonEvent(from: startFrom, place: place)
            }.value
            if !Task.isCancelled {
                laterPolarEvent = found
            }
        }
        .onDisappear {
            glideDriver.cancel()
        }
    }

    private func portraitLayout(
        geo: GeometryProxy,
        state: SunState,
        sun: SunPosition,
        skyDay: SkyDay,
        palette: SkyColors,
        ink: Color,
        nextEvent: HorizonEvent?
    ) -> some View {
        let dockEstimate = max(110, dockHeight)
        let summaryPeek = max(48, summaryPeekHeight + 8)
        let topSafe = geo.safeAreaInsets.top
        let ipadBarExtra: CGFloat = (widthClass != .compact && topSafe >= 80) ? 46 : 0
        let skyPageHeight = max(360, geo.size.height + topSafe - dockEstimate - summaryPeek)
        let minArcSpace = max(170, (skyPageHeight + 28) * 0.25)

        return ZStack(alignment: .bottom) {
            SunPaletteColors.ink.ignoresSafeArea()

            ScrollViewReader { scrollProxy in
            ScrollView(.vertical, showsIndicators: false) {
                VStack(spacing: 0) {
                    VStack(alignment: .leading, spacing: 8) {
                        skyTopBar(place: state.place, palette: palette, ink: ink, topPadding: topSafe + 8 + ipadBarExtra)
                        if store.locating == .locating {
                            locatingHint(ink: ink)
                        }
                        if store.isFallbackPlace {
                            fallbackPlaceCard(place: state.place, palette: palette, ink: ink)
                        }
                        skyHero(state: state, sun: sun, ink: ink)
                        Spacer(minLength: minArcSpace)
                    }
                    .frame(minHeight: skyPageHeight + 28, alignment: .top)
                    .background(alignment: .top) {
                        SkyCanvasView(
                            place: state.place,
                            sun: sun,
                            skyDay: skyDay,
                            palette: palette,
                            arcTopRatio: 0.44,
                            horizonRatio: 0.80,
                            bandHeight: max(48, skyPageHeight * 0.19),
                            scrimBottom: 240,
                            horizonLabels: store.cachedHorizonLabels(for: state),
                            onArcTap: { target in glideTo(target) }
                        )
                    }

                    skyDetailsCard(state: state, skyDay: skyDay, nextEvent: nextEvent)
                        .offset(y: -28)
                        .onGeometryChange(for: Bool.self) { proxy in
                            proxy.frame(in: .global).minY <= topSafe
                        } action: { under in
                            cardUnderStatusBar = under
                        }
                        .padding(.bottom, max(0, dockEstimate - 20))
                }
                .onGeometryChange(for: Bool.self) { proxy in
                    proxy.frame(in: .scrollView).minY < -1
                } action: { scrolled in
                    skyScrolled = scrolled
                }
            }
            .ignoresSafeArea(edges: .top)
            .onAppear {
                if scrollToChartsOnAppear {
                    Task { @MainActor in
                        try? await Task.sleep(for: .milliseconds(350))
                        scrollProxy.scrollTo("sky_charts", anchor: .top)
                    }
                }
            }
            }

            skyControlDock(state: state)
                .onGeometryChange(for: CGFloat.self) { $0.size.height } action: { h in
                    if abs(dockHeight - h) > 0.5 { dockHeight = h }
                }
        }
        .overlay(alignment: .top) {
            if skyScrolled {
                Color.clear
                    .frame(height: 0)
                    .background(
                        (cardUnderStatusBar ? SunPaletteColors.ink : Color(argb: palette.zenith))
                            .ignoresSafeArea(edges: .top)
                    )
                    .allowsHitTesting(false)
            }
        }
    }

    private func landscapeLayout(
        geo: GeometryProxy,
        state: SunState,
        sun: SunPosition,
        skyDay: SkyDay,
        palette: SkyColors,
        ink: Color,
        nextEvent: HorizonEvent?
    ) -> some View {
        let skyShare: CGFloat = widthClass == .expanded ? 0.56 : 0.54
        let leftWidth = geo.size.width * skyShare
        let rightWidth = geo.size.width - leftWidth

        return HStack(spacing: 0) {
            ZStack(alignment: .topLeading) {
                SkyCanvasView(
                    place: state.place,
                    sun: sun,
                    skyDay: skyDay,
                    palette: palette,
                    arcTopRatio: 0.24,
                    horizonRatio: 0.78,
                    bandHeight: max(56, geo.size.height * 0.22),
                    scrimBottom: 140,
                    horizonLabels: store.cachedHorizonLabels(for: state),
                    onArcTap: { target in glideTo(target) }
                )
                .ignoresSafeArea(edges: [.top, .leading])

                VStack(alignment: .leading, spacing: 8) {
                    let ipadBarExtra: CGFloat = (widthClass != .compact && geo.safeAreaInsets.top >= 80) ? 46 : 0
                    skyTopBar(place: state.place, palette: palette, ink: ink, topPadding: 8 + ipadBarExtra)
                    if store.locating == .locating {
                        locatingHint(ink: ink)
                    }
                }
            }
            .frame(width: leftWidth)

            ZStack(alignment: .bottom) {
                SunPaletteColors.ink.ignoresSafeArea()

                ScrollView(.vertical, showsIndicators: false) {
                    VStack(alignment: .leading, spacing: 12) {
                        if store.isFallbackPlace {
                            fallbackPlaceCard(
                                place: state.place,
                                palette: SkyColors(zenith: 0xFF0B0F1E, horizon: 0xFF0B0F1E, glow: 0xFF0B0F1E, starAlpha: 1, isDark: true),
                                ink: SunPaletteColors.panelContent,
                                onDarkPanel: true
                            )
                                .padding(.top, 8)
                        }
                        skyHero(state: state, sun: sun, ink: SunPaletteColors.panelContent)
                            .padding(.top, store.isFallbackPlace ? 0 : 8)
                        skyDetailsCard(state: state, skyDay: skyDay, nextEvent: nextEvent)
                            .padding(.bottom, 132)
                    }
                }

                skyControlDock(state: state)
            }
            .frame(width: rightWidth)
        }
    }

    private func skyTopBar(place: Place, palette: SkyColors, ink: Color, topPadding: CGFloat) -> some View {
        let fallbackFill = palette.isDark ? SunPaletteColors.ink.opacity(0.6) : Color.white.opacity(0.75)
        let tint = palette.isDark ? SunPaletteColors.ink.opacity(0.28) : Color.white.opacity(0.32)
        return HStack(spacing: 8) {
            LocationChipView(
                place: place,
                onTap: onOpenSearch,
                tint: tint,
                contentColor: ink,
                fallbackFill: fallbackFill
            )
            Button {
                store.toggleFavorite(place)
            } label: {
                Image(systemName: store.isFavorite ? "star.fill" : "star")
                    .font(.body.weight(.semibold))
                    .foregroundStyle(store.isFavorite ? PhaseColors.sun : ink)
                    .padding(10)
                    .frame(minWidth: 44, minHeight: 44)
                    .contentShape(Circle())
                    .plainGlassPill(interactive: true, tint: tint, fallbackFill: fallbackFill)
            }
            .buttonStyle(.plain)
            .accessibilityIdentifier("sky_favorite")
            .accessibilityLabel(
                SunStrings.formatted(store.isFavorite ? "sky_favorite_remove" : "sky_favorite_add", place.name)
            )
        }
        .padding(.horizontal, 16)
        .padding(.top, topPadding)
        .environment(\.colorScheme, palette.isDark ? .dark : .light)
    }

    private func locatingHint(ink: Color) -> some View {
        HStack(spacing: 8) {
            ProgressView()
                .tint(ink)
                .controlSize(.small)
            Text(SunStrings.localized("sky_locating"))
                .font(.caption.weight(.semibold))
                .foregroundStyle(ink)
        }
        .padding(.horizontal, 24)
    }

    private func fallbackPlaceCard(place: Place, palette: SkyColors, ink: Color, onDarkPanel: Bool = false) -> some View {
        let fallbackFill = onDarkPanel
            ? SunPaletteColors.inkSurface
            : (palette.isDark ? SunPaletteColors.ink.opacity(0.78) : Color.white.opacity(0.84))
        let tint = onDarkPanel
            ? SunPaletteColors.inkHigh
            : (palette.isDark ? SunPaletteColors.ink.opacity(0.62) : Color.white.opacity(0.45))
        let isA11y = dynamicTypeSize.isAccessibilitySize
        return VStack(alignment: .leading, spacing: isA11y ? 4 : 6) {
            Text(SunStrings.localized("sky_fallback_title"))
                .font(isA11y ? .callout.weight(.semibold) : .headline)
                .foregroundStyle(ink)
                .fixedSize(horizontal: false, vertical: true)
                .accessibilityAddTraits(.isHeader)
            Text(SunStrings.formatted("sky_fallback_body", place.name))
                .font(isA11y ? .footnote : .subheadline)
                .foregroundStyle(ink.opacity(0.82))
                .fixedSize(horizontal: false, vertical: true)
            FlowHStack(spacing: 8, rowSpacing: 8) {
                Button {
                    onRequestLocation()
                } label: {
                    Label(SunStrings.localized("sky_use_my_location"), systemImage: "location.fill")
                        .font(.subheadline.weight(.semibold))
                        .lineLimit(1)
                        .minimumScaleFactor(isA11y ? 0.72 : 0.9)
                        .padding(.horizontal, 14)
                        .padding(.vertical, 9)
                        .foregroundStyle(SunPaletteColors.darkInkOnAmber)
                        .background(PhaseColors.sun, in: Capsule(style: .continuous))
                }
                .buttonStyle(.plain)
                .disabled(store.locating == .locating)
                .accessibilityIdentifier("sky_use_location")

                Button(action: onOpenSearch) {
                    Label(SunStrings.localized("sky_search"), systemImage: "magnifyingglass")
                        .font(.subheadline.weight(.medium))
                        .lineLimit(1)
                        .minimumScaleFactor(isA11y ? 0.72 : 0.9)
                        .padding(.horizontal, 14)
                        .padding(.vertical, 9)
                        .foregroundStyle(ink)
                        .overlay(Capsule(style: .continuous).strokeBorder(ink.opacity(0.35), lineWidth: 1))
                }
                .buttonStyle(.plain)
                .accessibilityIdentifier("sky_search")
            }
            .padding(.top, isA11y ? 2 : 4)
        }
        .padding(isA11y ? 12 : 16)
        .frame(maxWidth: .infinity, alignment: .leading)
        .plainGlassSurface(cornerRadius: 22, tint: tint, fallbackFill: fallbackFill)
        .environment(\.colorScheme, palette.isDark ? .dark : .light)
        .padding(.horizontal, 16)
    }

    private func skyHero(state: SunState, sun: SunPosition, ink: Color) -> some View {
        let labels = SunStrings.formatLabels
        let altText = "\(SunStrings.localized("ar_hud_altitude")) \(SunFormat.degrees(sun.altitude))"
        let azText = "\(SunStrings.localized("ar_hud_azimuth")) \(SunFormat.degrees(sun.azimuth, decimals: 0)) \(SunFormat.compass(sun.azimuth, labels: labels))"

        return VStack(alignment: .leading, spacing: 2) {
            Text(state.timeText())
                .font(.system(size: 76, weight: .light, design: .default).monospacedDigit())
                .tracking(-1.5)
                .foregroundStyle(ink)
                .lineLimit(1)
                .minimumScaleFactor(0.65)
                .accessibilityIdentifier("sky_time")
            Text(SunStrings.phase(state.phase))
                .font(.title3.weight(.medium))
                .foregroundStyle(ink)
                .accessibilityIdentifier("sky_phase")
            FlowHStack(spacing: 12, rowSpacing: 4) {
                Text(altText)
                Text(azText)
                if let shadow = state.shadow {
                    Text(SunStrings.formatted("sky_shadow", SunFormat.length(shadow.length, unit: state.unit)))
                }
            }
            .font(.subheadline.monospacedDigit())
            .foregroundStyle(ink.opacity(0.84))
            .padding(.top, 2)
        }
        .padding(.horizontal, 24)
        .accessibilityElement(children: .combine)
    }

    private func skyDetailsCard(state: SunState, skyDay: SkyDay, nextEvent: HorizonEvent?) -> some View {
        let today = skyDay.today
        let zone = state.zoneId
        let noneStr = SunStrings.localized("sky_peek_none")
        let noneToday = SunStrings.localized("sky_detail_none_today")
        let labels = SunStrings.formatLabels

        let polar = SunStrings.polarMessage(today)

        return VStack(alignment: .leading, spacing: 12) {
            // Summary peek
            VStack(alignment: .leading, spacing: 4) {
                if let polar {
                    Text(polar)
                        .font(.subheadline.weight(.semibold))
                        .foregroundStyle(SunPaletteColors.panelContent)
                } else {
                    FlowHStack(spacing: 16, rowSpacing: 6) {
                        peekItem(
                            label: SunStrings.localized("event_sunrise"),
                            value: today.sunrise.map { SunCalendar.formatTime(epochMillis: $0, zoneId: zone) } ?? noneStr
                        )
                        peekItem(
                            label: SunStrings.localized("event_sunset"),
                            value: today.sunset.map { SunCalendar.formatTime(epochMillis: $0, zoneId: zone) } ?? noneStr
                        )
                        peekItem(
                            label: SunStrings.localized("sky_peek_day"),
                            value: SunStrings.dayLengthText(today)
                        )
                    }
                }
                if let nextEvent {
                    Text(SunStrings.formatted("sky_next_event", SunStrings.countdownText(event: nextEvent, fromMillis: state.epochMillis, zoneId: zone)))
                        .font(.caption.monospacedDigit())
                        .foregroundStyle(SunPaletteColors.panelContent.opacity(0.75))
                }
            }
            .padding(.top, 14)
            .padding(.horizontal, 16)
            .onGeometryChange(for: CGFloat.self) { $0.size.height } action: { h in
                if abs(summaryPeekHeight - h) > 0.5 { summaryPeekHeight = h }
            }

            Divider()
                .overlay(SunPaletteColors.panelContent.opacity(0.12))
                .padding(.horizontal, 16)

            // Detail rows
            VStack(spacing: 10) {
                detailRow(
                    label: SunStrings.localized("sky_detail_day_length"),
                    value: polar == nil
                        ? SunStrings.formatted("sky_detail_day_length_change", SunFormat.signedDelta(skyDay.dayLengthChangeMillis, labels: labels))
                        : SunStrings.dayLengthText(today),
                    note: polar == nil
                        ? nil
                        : SunStrings.formatted("sky_detail_day_length_change", SunFormat.signedDelta(skyDay.dayLengthChangeMillis, labels: labels))
                )
                detailRow(
                    label: SunStrings.localized("event_solar_noon"),
                    value: SunCalendar.formatTime(epochMillis: today.solarNoonMillis, zoneId: zone),
                    note: SunStrings.formatted("sky_detail_noon_altitude", SunFormat.degrees(today.noonAltitude))
                )
                detailRow(
                    label: SunStrings.phase(.goldenHour),
                    value: SkyDay.phaseWindows(spans: skyDay.spans, phase: .goldenHour, zoneId: zone) ?? noneToday
                )
                detailRow(
                    label: SunStrings.phase(.blueHour),
                    value: SkyDay.phaseWindows(spans: skyDay.spans, phase: .blueHour, zoneId: zone) ?? noneToday
                )
            }
            .padding(.horizontal, 16)

            SkyChartsView(
                state: state,
                dayModel: store.cachedDayModel(for: state),
                onSelectDate: { store.selectDate($0) },
                onScrub: { store.scrubTo($0) }
            )
            .id("sky_charts")
            .padding(.horizontal, 12)
            .padding(.bottom, 16)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(
            SunPaletteColors.ink.opacity(0.96),
            in: UnevenRoundedRectangle(
                topLeadingRadius: 28,
                bottomLeadingRadius: 0,
                bottomTrailingRadius: 0,
                topTrailingRadius: 28,
                style: .continuous
            )
        )
    }

    private func peekItem(label: String, value: String) -> some View {
        HStack(alignment: .firstTextBaseline, spacing: 6) {
            Text(label)
                .font(.caption)
                .foregroundStyle(SunPaletteColors.panelContent.opacity(0.7))
            Text(value)
                .font(.headline.monospacedDigit())
                .foregroundStyle(SunPaletteColors.panelContent)
        }
        .accessibilityElement(children: .combine)
    }

    private func detailRow(label: String, value: String, note: String? = nil) -> some View {
        HStack(alignment: .top, spacing: 12) {
            Text(label)
                .font(.subheadline)
                .foregroundStyle(SunPaletteColors.panelContent.opacity(0.7))
                .frame(maxWidth: .infinity, alignment: .leading)
            VStack(alignment: .trailing, spacing: 2) {
                Text(value)
                    .font(.body.monospacedDigit())
                    .foregroundStyle(SunPaletteColors.panelContent)
                    .multilineTextAlignment(.trailing)
                if let note {
                    Text(note)
                        .font(.caption.monospacedDigit())
                        .foregroundStyle(SunPaletteColors.panelContent.opacity(0.65))
                }
            }
        }
        .accessibilityElement(children: .combine)
    }

    private func skyControlDock(state: SunState) -> some View {
        VStack(spacing: 0) {
            Divider().overlay(.white.opacity(0.08))
            VStack(spacing: 0) {
                TimeRibbonView(
                    state: state,
                    onScrub: { store.scrubTo($0) },
                    contentColor: SunPaletteColors.panelContent,
                    snapTargets: store.cachedSnapTargets(for: state)
                )
                    .padding(.top, 4)
                DateBarView(
                    date: state.date,
                    showNow: !state.followNow,
                    onSelectDate: { store.selectDate($0) },
                    onNow: { store.backToNow() },
                    contentColor: SunPaletteColors.panelContent,
                    place: state.place,
                    selectedMinute: state.minuteOfDay
                )
                .padding(.bottom, 4)
            }
            .padding(.horizontal, 12)
        }
        .background(SunPaletteColors.ink)
    }

    private func glideTo(_ targetMillis: Int64) {
        glideDriver.cancel()
        if reduceMotion {
            store.scrubTo(targetMillis)
            return
        }
        glideDriver.start(from: store.sun.epochMillis, to: targetMillis) { at in
            store.scrubTo(at)
        }
    }
}

@MainActor
private final class SkyGlideLinkProxy: NSObject {
    weak var owner: SkyGlideDriver?
    @objc func tick(_ link: CADisplayLink) {
        owner?.step(link)
    }
}

/// 60–120 Hz CADisplayLink glide animator for tapping the sun arc on SkyCanvasView.
@MainActor
private final class SkyGlideDriver {
    private static let duration: CFTimeInterval = 0.45
    private var displayLink: CADisplayLink?
    private let proxy = SkyGlideLinkProxy()
    private var startTime: CFTimeInterval = 0
    private var fromMillis: Int64 = 0
    private var toMillis: Int64 = 0
    private var onUpdate: ((Int64) -> Void)?

    init() {
        proxy.owner = self
    }

    func start(from: Int64, to: Int64, onUpdate: @escaping (Int64) -> Void) {
        cancel()
        if from == to {
            onUpdate(to)
            return
        }
        self.fromMillis = from
        self.toMillis = to
        self.onUpdate = onUpdate
        self.startTime = CACurrentMediaTime()
        let link = CADisplayLink(target: proxy, selector: #selector(SkyGlideLinkProxy.tick(_:)))
        link.preferredFrameRateRange = CAFrameRateRange(minimum: 60, maximum: 120, preferred: 120)
        link.add(to: .main, forMode: .common)
        self.displayLink = link
    }

    func step(_ link: CADisplayLink) {
        let elapsed = link.timestamp - startTime
        let t = min(max(elapsed / Self.duration, 0.0), 1.0)
        let eased = t < 0.5 ? 2 * t * t : 1 - pow(-2 * t + 2, 2) / 2
        let at = fromMillis + Int64((Double(toMillis - fromMillis) * eased).rounded())
        if t >= 1.0 {
            let finish = onUpdate
            let target = toMillis
            cancel()
            finish?(target)
        } else {
            onUpdate?(at)
        }
    }

    func cancel() {
        displayLink?.invalidate()
        displayLink = nil
        onUpdate = nil
    }
}
