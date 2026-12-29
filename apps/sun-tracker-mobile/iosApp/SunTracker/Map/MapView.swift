import PlainOssUI
import SunTrackerCore
import SwiftUI

/// Map tab: Apple Maps with sun/shadow overlay, floating glass controls, pin drag + confirm bar,
/// and collapsible bottom card with TimeRibbon, DateBar, and expandable ShadowPanel.
struct MapView: View {
    let store: SunStore
    let onOpenSearch: () -> Void
    let onRequestLocation: () -> Void
    var initialExpanded: Bool = false

    @State private var controller = MapKitController()
    @State private var expanded = false
    @State private var initializedExpanded = false
    @State private var moving = false
    @State private var pending: GeoPoint?
    @State private var resolving = false
    @State private var dragPoint: GeoPoint?
    @State private var activeDragOffset: Point2D?
    @GestureState private var isPinDragging = false
    @State private var cardHeight: CGFloat = 190
    @State private var viewSize: CGSize = .zero
    @State private var topSafeInset: CGFloat = 0
    @State private var bottomSafeInset: CGFloat = 0

    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.plainReduceMotion) private var reduceMotion
    @Environment(\.windowWidthClass) private var widthClass

    private static let fitShadowPt: Double = 110.0

    private func ipadBarExtra(for topInset: CGFloat) -> CGFloat {
        (widthClass != .compact && topInset >= 80) ? 46 : 0
    }

    private var effectiveTopPadding: CGFloat {
        topSafeInset + 72 + ipadBarExtra(for: topSafeInset)
    }

    var body: some View {
        let sun = store.sun
        let mapStyle = MapStyle.resolve(store.mapStyle)
        let day = store.cachedDayOverlay(for: sun)

        GeometryReader { geo in
            let fullWidth = geo.size.width + geo.safeAreaInsets.leading + geo.safeAreaInsets.trailing
            let fullHeight = geo.size.height + geo.safeAreaInsets.top + geo.safeAreaInsets.bottom
            let barExtra = ipadBarExtra(for: geo.safeAreaInsets.top)
            let topPadding = geo.safeAreaInsets.top + 72 + barExtra
            let bottomPadding = geo.safeAreaInsets.bottom + cardHeight
            let visibleRect = CGRect(
                x: 0,
                y: topPadding,
                width: fullWidth,
                height: max(120, fullHeight - topPadding - bottomPadding)
            )

            ZStack {
                ZStack {
                    MapKitMapView(
                        controller: controller,
                        mapStyle: mapStyle,
                        onLongPress: { point in
                            moving = false
                            pending = point
                        }
                    )
                    .accessibilityLabel(SunStrings.localized("map_description"))

                    SunOverlayView(
                        controller: controller,
                        sun: sun,
                        day: day,
                        mapStyle: mapStyle,
                        followCamera: moving,
                        pending: pending,
                        dragPoint: dragPoint,
                        showHandle: !moving && pending == nil,
                        visibleRect: visibleRect
                    )

                    // Pin grip drag target positioned directly over the pin & handle so the rest of the map pans freely
                    if !moving && pending == nil && !resolving {
                        pinDragHandleOverlay(pin: sun.place.point)
                    }
                }
                .ignoresSafeArea()
                .coordinateSpace(name: "mapOverlay")

                // Top bar + status pills
                topBar(sun: sun, ipadBarExtra: barExtra)

                // Floating map action buttons (bottom-trailing above card)
            VStack {
                Spacer()
                HStack {
                    Spacer()
                    mapButtons(mapStyle: mapStyle)
                        .padding(.trailing, 16)
                        .padding(.bottom, cardHeight + 14)
                }
            }

                // Bottom card or pin confirmation bar
                VStack {
                    Spacer()
                    if moving || pending != nil {
                        pinConfirmBar
                            .onGeometryChange(for: CGFloat.self) { $0.size.height } action: { cardHeight = $0 }
                    } else {
                        mapBottomCard(sun: sun)
                            .onGeometryChange(for: CGFloat.self) { $0.size.height } action: { cardHeight = $0 }
                    }
                }
            }
            .onAppear {
                if !initializedExpanded {
                    expanded = initialExpanded
                    initializedExpanded = true
                }
                viewSize = geo.size
                topSafeInset = geo.safeAreaInsets.top
                bottomSafeInset = geo.safeAreaInsets.bottom
            }
            .onChange(of: geo.size) { _, newSize in
                viewSize = newSize
                topSafeInset = geo.safeAreaInsets.top
                bottomSafeInset = geo.safeAreaInsets.bottom
            }
            .onChange(of: geo.safeAreaInsets.top) { _, newTop in
                topSafeInset = newTop
                controller.setPadding(top: newTop + 72 + ipadBarExtra(for: newTop), bottom: bottomSafeInset + cardHeight)
            }
            .onChange(of: geo.safeAreaInsets.bottom) { _, newBottom in
                bottomSafeInset = newBottom
                controller.setPadding(top: effectiveTopPadding, bottom: newBottom + cardHeight)
            }
        }
        .onChange(of: widthClass) { _, _ in
            controller.setPadding(top: effectiveTopPadding, bottom: bottomSafeInset + cardHeight)
        }
        .onChange(of: controller.isReady) { _, ready in
            if ready { recenter() }
        }
        .onChange(of: store.sun.place.key) { _, _ in
            recenter()
        }
        .onChange(of: cardHeight) { oldHeight, newHeight in
            controller.setPadding(top: effectiveTopPadding, bottom: bottomSafeInset + newHeight)
            if controller.isReady && abs(newHeight - oldHeight) > 20 {
                recenter()
            }
        }
        .onChange(of: isPinDragging) { _, dragging in
            if !dragging && !resolving {
                activeDragOffset = nil
                dragPoint = nil
            }
        }
    }

    private func topBar(sun: SunState, ipadBarExtra: CGFloat) -> some View {
        VStack(spacing: 8) {
            HStack(spacing: 8) {
                LocationChipView(
                    place: sun.place,
                    onTap: onOpenSearch,
                    contentColor: .primary,
                    fallbackFill: Color(.secondarySystemBackground).opacity(0.95)
                )
                Button {
                    pending = nil
                    moving.toggle()
                } label: {
                    Image(systemName: moving ? "mappin.slash" : "mappin.and.ellipse")
                        .font(.body.weight(.semibold))
                        .foregroundStyle(moving ? SunPaletteColors.darkInkOnAmber : .primary)
                        .padding(10)
                        .frame(minWidth: 44, minHeight: 44)
                        .contentShape(Circle())
                        .plainGlassPill(
                            interactive: true,
                            tint: moving ? SunPaletteColors.amber : nil,
                            fallbackFill: moving ? SunPaletteColors.amber : Color(.secondarySystemBackground).opacity(0.95)
                        )
                }
                .buttonStyle(.plain)
                .accessibilityLabel(SunStrings.localized(moving ? "map_stop_moving_pin" : "map_move_pin"))
            }
            .padding(.horizontal, 16)

            if controller.offline {
                HStack(spacing: 8) {
                    Text(SunStrings.localized("map_offline"))
                        .font(.caption.weight(.medium))
                    Button(SunStrings.localized("map_retry")) {
                        controller.retryStyle()
                    }
                    .font(.caption.weight(.semibold))
                }
                .padding(.horizontal, 14)
                .padding(.vertical, 8)
                .plainGlassPill(fallbackFill: Color(.secondarySystemBackground).opacity(0.95))
            }

            if sun.shadow == nil {
                Text(SunStrings.localized("map_sun_below_horizon"))
                    .font(.caption.weight(.medium))
                    .padding(.horizontal, 14)
                    .padding(.vertical, 8)
                    .plainGlassPill(fallbackFill: Color(.secondarySystemBackground).opacity(0.95))
            }

            Spacer()
        }
        .padding(.top, 8 + ipadBarExtra)
    }

    @ViewBuilder
    private func pinDragHandleOverlay(pin: GeoPoint) -> some View {
        let _ = controller.cameraVersion
        if let pinCG = controller.toScreen(dragPoint ?? pin) {
            let hitHeight = 64 + SunOverlayView.pinHandleOffset
            let hitCenter = CGPoint(x: pinCG.x, y: pinCG.y + SunOverlayView.pinHandleOffset / 2)
            Color.clear
                .frame(width: 64, height: hitHeight)
                .contentShape(Capsule())
                .position(hitCenter)
                .gesture(
                    DragGesture(minimumDistance: 2, coordinateSpace: .named("mapOverlay"))
                        .updating($isPinDragging) { _, state, _ in
                            state = true
                        }
                        .onChanged { value in
                            if activeDragOffset == nil {
                                let startTouch = Point2D(x: Double(value.startLocation.x), y: Double(value.startLocation.y))
                                let pinPt = Point2D(x: Double(pinCG.x), y: Double(pinCG.y))
                                activeDragOffset = MapGeometry.grabOffset(
                                    touch: startTouch,
                                    pin: pinPt,
                                    liftPt: Double(SunOverlayView.pinHandleOffset)
                                )
                            }
                            guard let offset = activeDragOffset else { return }
                            let targetCG = CGPoint(
                                x: value.location.x + CGFloat(offset.x),
                                y: value.location.y + CGFloat(offset.y)
                            )
                            if let geo = controller.fromScreen(targetCG) {
                                dragPoint = geo
                            }
                        }
                        .onEnded { _ in
                            let dropped = dragPoint
                            activeDragOffset = nil
                            if let dropped {
                                confirmPinMove(dropped)
                            }
                        }
                )
        }
    }

    private func mapButtons(mapStyle: MapStyle) -> some View {
        let rotated = abs(controller.bearing) > 0.5 && abs(controller.bearing - 360.0) > 0.5
        return VStack(spacing: 10) {
            if rotated {
                Button {
                    controller.resetNorth()
                } label: {
                    Image(systemName: "location.north.fill")
                        .font(.body.weight(.semibold))
                        .rotationEffect(.degrees(-controller.bearing))
                        .frame(width: 46, height: 46)
                        .plainGlassPill(interactive: true, fallbackFill: Color(.secondarySystemBackground).opacity(0.95))
                }
                .buttonStyle(.plain)
                .accessibilityLabel(SunStrings.localized("map_north_up"))
            }

            Menu {
                ForEach(MapStyle.allCases, id: \.self) { style in
                    Button {
                        store.setMapStyle(style)
                    } label: {
                        if style == mapStyle {
                            Label(SunStrings.mapStyleLabel(style), systemImage: "checkmark")
                        } else {
                            Text(SunStrings.mapStyleLabel(style))
                        }
                    }
                }
            } label: {
                Image(systemName: "square.3.layers.3d")
                    .font(.body.weight(.semibold))
                    .foregroundStyle(.primary)
                    .frame(width: 46, height: 46)
                    .plainGlassPill(interactive: true, fallbackFill: Color(.secondarySystemBackground).opacity(0.95))
            }
            .accessibilityLabel(SunStrings.formatted("map_style_button_description", SunStrings.mapStyleLabel(mapStyle)))
            .accessibilityIdentifier("map_style_button")

            Button {
                recenter()
            } label: {
                Image(systemName: "scope")
                    .font(.body.weight(.semibold))
                    .foregroundStyle(.primary)
                    .frame(width: 46, height: 46)
                    .plainGlassPill(interactive: true, fallbackFill: Color(.secondarySystemBackground).opacity(0.95))
            }
            .buttonStyle(.plain)
            .accessibilityLabel(SunStrings.localized("map_show_pin"))
            .accessibilityIdentifier("map_show_pin")

            Button(action: onRequestLocation) {
                Group {
                    if store.locating == .locating {
                        ProgressView()
                    } else {
                        Image(systemName: "location.fill")
                            .font(.body.weight(.semibold))
                    }
                }
                .foregroundStyle(.primary)
                .frame(width: 46, height: 46)
                .plainGlassPill(interactive: true, fallbackFill: Color(.secondarySystemBackground).opacity(0.95))
            }
            .buttonStyle(.plain)
            .accessibilityLabel(SunStrings.localized("map_use_my_location"))
            .accessibilityIdentifier("map_my_location")
        }
    }

    private var pinConfirmBar: some View {
        let _ = controller.cameraVersion
        let target = pending ?? (moving ? controller.cameraTarget() : nil)
        let labels = SunStrings.formatLabels

        return VStack(alignment: .leading, spacing: 6) {
            Text(SunStrings.localized(moving ? "map_pin_pan_hint" : "map_pin_confirm_question"))
                .font(.headline)
            Text(target.map { SunFormat.coordinates(latitude: $0.latitude, longitude: $0.longitude, labels: labels) } ?? "")
                .font(.subheadline.monospacedDigit())
                .foregroundStyle(.secondary)
            HStack {
                Spacer()
                Button {
                    cancelPinMove()
                } label: {
                    Text(SunStrings.localized("map_pin_cancel"))
                        .padding(.horizontal, 12)
                        .frame(minHeight: 44)
                        .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                Button {
                    if let target { confirmPinMove(target) }
                } label: {
                    HStack(spacing: 8) {
                        if resolving { ProgressView().controlSize(.small) }
                        Text(SunStrings.localized("map_pin_set_here"))
                            .font(.subheadline.weight(.semibold))
                    }
                    .padding(.horizontal, 16)
                    .padding(.vertical, 10)
                    .foregroundStyle(colorScheme == .dark ? SunPaletteColors.darkInkOnAmber : .white)
                    .background(SunPaletteColors.primary(for: colorScheme), in: Capsule(style: .continuous))
                }
                .buttonStyle(.plain)
                .disabled(target == nil || resolving)
            }
            .padding(.top, 4)
        }
        .padding(18)
        .frame(maxWidth: widthClass == .compact ? .infinity : 520)
        .plainGlassSurface(cornerRadius: 26, fallbackFill: Color(.secondarySystemBackground).opacity(0.96))
        .padding(.horizontal, 16)
        .padding(.bottom, 12)
    }

    private func mapBottomCard(sun: SunState) -> some View {
        let labels = SunStrings.formatLabels
        let pos = sun.sun
        let maxHeight = max(220, viewSize.height * 0.60)

        return ScrollView(.vertical, showsIndicators: false) {
            VStack(alignment: .leading, spacing: 6) {
                // Header
                HStack(alignment: .center) {
                    VStack(alignment: .leading, spacing: 2) {
                        HStack(spacing: 10) {
                            Text(sun.timeText())
                                .font(.title.weight(.semibold).monospacedDigit())
                                .accessibilityAddTraits(.isHeader)
                            HStack(spacing: 6) {
                                Circle()
                                    .fill(PhaseColors.of(sun.phase))
                                    .frame(width: 10, height: 10)
                                Text(SunStrings.phase(sun.phase))
                                    .font(.caption.weight(.medium))
                            }
                            .padding(.horizontal, 10)
                            .padding(.vertical, 4)
                            .background(SunPaletteColors.highContainer(for: colorScheme), in: Capsule(style: .continuous))
                        }

                        Text(SunStrings.formatted(
                            "map_sun_position",
                            SunFormat.degrees(pos.altitude),
                            SunFormat.degrees(pos.azimuth),
                            SunFormat.compass(pos.azimuth, labels: labels)
                        ))
                        .font(.caption.monospacedDigit())
                        .foregroundStyle(.secondary)

                        if !expanded {
                            if let shadow = sun.shadow {
                                Text(SunStrings.formatted(
                                    "map_shadow_short",
                                    SunFormat.length(shadow.length, unit: sun.unit),
                                    SunFormat.compass(shadow.azimuth, labels: labels)
                                ))
                                .font(.caption.monospacedDigit())
                                .foregroundStyle(.secondary)
                            } else {
                                Text(SunStrings.localized("map_sun_below_horizon"))
                                    .font(.caption)
                                    .foregroundStyle(.secondary)
                            }
                        }
                    }

                    Spacer()

                    Button {
                        withAnimation(reduceMotion ? nil : .easeInOut(duration: 0.22)) {
                            expanded.toggle()
                        }
                    } label: {
                        Image(systemName: "chevron.down")
                            .font(.body.weight(.semibold))
                            .rotationEffect(.degrees(expanded ? 0 : 180))
                            .frame(width: 44, height: 44)
                            .contentShape(Rectangle())
                    }
                    .foregroundStyle(.primary)
                    .accessibilityLabel(SunStrings.localized(expanded ? "map_hide_shadow_details" : "map_show_shadow_details"))
                    .accessibilityIdentifier("map_toggle_details")
                }

                TimeRibbonView(
                    state: sun,
                    onScrub: { store.scrubTo($0) },
                    contentColor: .primary,
                    snapTargets: store.cachedSnapTargets(for: sun)
                )
                DateBarView(
                    date: sun.date,
                    showNow: !sun.followNow,
                    onSelectDate: { store.selectDate($0) },
                    onNow: { store.backToNow() },
                    contentColor: .primary,
                    place: sun.place,
                    selectedMinute: sun.minuteOfDay
                )

                if expanded {
                    Divider().padding(.vertical, 4)
                    ShadowPanelView(
                        sun: sun,
                        onPoleHeight: { store.setPoleHeight($0) },
                        onUnit: { store.setUnit($0) }
                    )
                }
            }
            .padding(.horizontal, 16)
            .padding(.vertical, 10)
        }
        .frame(maxWidth: widthClass == .compact ? .infinity : 540, maxHeight: expanded ? maxHeight : nil)
        .fixedSize(horizontal: false, vertical: !expanded)
        .background(
            SunPaletteColors.cardSurface(for: colorScheme).opacity(0.95),
            in: UnevenRoundedRectangle(
                topLeadingRadius: 28,
                bottomLeadingRadius: widthClass == .compact ? 0 : 28,
                bottomTrailingRadius: widthClass == .compact ? 0 : 28,
                topTrailingRadius: 28,
                style: .continuous
            )
        )
        .shadow(color: .black.opacity(0.18), radius: 12, y: -2)
        .padding(.bottom, widthClass == .compact ? 0 : 12)
    }

    private func recenter() {
        let sun = store.sun
        let zoom = MapGeometry.zoomForLength(meters: DayOverlay.fitLength(sun), targetPt: Self.fitShadowPt, latitude: sun.latitude)
        controller.focus(point: sun.place.point, zoom: zoom, topPadding: effectiveTopPadding, bottomPadding: bottomSafeInset + cardHeight)
    }

    private func cancelPinMove() {
        pending = nil
        moving = false
        dragPoint = nil
    }

    private func confirmPinMove(_ point: GeoPoint) {
        resolving = true
        Task { @MainActor in
            let place = await store.placeAt(point: point)
            store.selectPlace(place, source: .map)
            cancelPinMove()
            resolving = false
        }
    }
}
