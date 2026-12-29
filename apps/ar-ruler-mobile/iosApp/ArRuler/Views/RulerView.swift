import SwiftUI
import ArRulerCore
import PlainOssUI

public struct RulerView: View {
    @Bindable public var viewModel: RulerViewModel
    @Environment(\.scenePhase) private var scenePhase
    @Environment(\.horizontalSizeClass) private var horizontalSizeClass
    @State private var cameraTop: CGFloat = 0
    @State private var cameraBottom: CGFloat = 0

    public init(viewModel: RulerViewModel) {
        self.viewModel = viewModel
    }

    /// Computes the unobscured camera viewing rectangle in pixel coordinates matching `frame.width × frame.height`.
    public static func viewingArea(frameWidth: Int, frameHeight: Int) -> ViewportRect {
        let w = Double(max(1, frameWidth))
        let h = Double(max(1, frameHeight))
        return ViewportRect(
            left: 0,
            top: h * 0.16,
            right: w,
            bottom: h * 0.72
        )
    }

    /// Computes the unobscured camera viewing rectangle from measured top/bottom chrome bounds.
    /// Falls back to `viewingArea(frameWidth:frameHeight:)` before layout is measured.
    public static func viewingArea(
        frameWidth: Int,
        frameHeight: Int,
        viewportHeight: CGFloat,
        cameraTop: CGFloat,
        cameraBottom: CGFloat
    ) -> ViewportRect {
        guard viewportHeight > 0, cameraBottom > cameraTop else {
            return viewingArea(frameWidth: frameWidth, frameHeight: frameHeight)
        }
        let w = Double(max(1, frameWidth))
        let h = Double(max(1, frameHeight))
        let scaleY = h / Double(viewportHeight)
        let top = min(max(0, Double(cameraTop) * scaleY), h)
        let bottom = min(max(top, Double(cameraBottom) * scaleY), h)
        guard bottom > top else {
            return viewingArea(frameWidth: frameWidth, frameHeight: frameHeight)
        }
        return ViewportRect(left: 0, top: top, right: w, bottom: bottom)
    }

    private func statusText(isPractice: Bool, canMeasure: Bool, hasPoints: Bool, hasTarget: Bool) -> String {
        if isPractice {
            return L10n.string("dev_practice_canvas", default: "Practice canvas")
        }
        if !viewModel.cameraGranted {
            return L10n.string("main_status_camera_needed", default: "Camera access needed")
        }
        if viewModel.cameraErrorKey != nil {
            return L10n.string("main_status_camera_unavailable", default: "Camera unavailable")
        }
        if hasPoints && !canMeasure {
            return L10n.string("main_status_tracking_paused", default: "Tracking paused")
        }
        if canMeasure && hasTarget {
            return L10n.string("main_status_surface_found", default: "Surface found")
        }
        return L10n.string("main_status_finding_surface", default: "Finding a surface")
    }

    private func guidanceText(isPractice: Bool, snapshot: MeasurementSnapshot) -> String? {
        if isPractice {
            return snapshot.points.isEmpty
                ? L10n.string("dev_practice_place", default: "Tap the canvas to place points.")
                : nil
        }
        if !viewModel.cameraGranted {
            return L10n.string("ar_status_permission_needed", default: "Camera permission is needed to measure in AR.")
        }
        if let cameraErrorKey = viewModel.cameraErrorKey {
            return L10n.string(cameraErrorKey, default: "This device does not support ARKit world tracking.")
        }
        if !snapshot.canSave || viewModel.mode == .distance {
            return viewModel.instructionText()
        }
        return nil
    }

    private func segmentTexts(for preview: MeasurementSnapshot, unit: DistanceUnit) -> [Int: String] {
        let segs = preview.segments
        guard !segs.isEmpty else { return [:] }
        var dict: [Int: String] = Dictionary(minimumCapacity: segs.count)
        for seg in segs {
            dict[seg.startIndex] = L10n.format(
                "measure_segment_label",
                default: "%@–%@ · %@",
                "\(seg.startIndex + 1)",
                "\(seg.endIndex + 1)",
                formatDistance(seg.length, unit: unit)
            )
        }
        return dict
    }

    public var body: some View {
        GeometryReader { geo in
            let isLandscape = geo.size.width > geo.size.height
            let frame = viewModel.frame
            let mode = viewModel.mode
            let unit = viewModel.unit
            let isPractice = viewModel.isPractice
            let snapshot = viewModel.snapshot
            let selectedPoint = viewModel.selectedPoint
            let canMeasure = viewModel.canMeasure
            let target = viewModel.target
            let preview: MeasurementSnapshot = {
                if !isPractice, let sel = selectedPoint, let tgt = target, canMeasure {
                    return snapshot.movePoint(at: sel, to: tgt)
                }
                if !isPractice, !snapshot.isComplete, !snapshot.points.isEmpty, let tgt = target, canMeasure {
                    return snapshot.addPoint(tgt)
                }
                return snapshot
            }()
            let hasPreview = preview != snapshot
            let viewingArea = Self.viewingArea(
                frameWidth: frame.width,
                frameHeight: frame.height,
                viewportHeight: geo.size.height,
                cameraTop: cameraTop,
                cameraBottom: cameraBottom
            )
            let framePoints = frame.mode == mode ? frame.clipPoints : []
            let frameTarget = frame.mode == mode ? frame.targetClipPoint : nil
            let overlayProj = projectMeasurement(
                mode: mode,
                points: framePoints,
                width: frame.width,
                height: frame.height,
                target: frameTarget,
                preview: hasPreview,
                selectedPointIndex: selectedPoint,
                minimumLengthPixels: 12.0,
                areaClosed: snapshot.areaClosed
            )
            let cameraProj = projectMeasurement(
                mode: mode,
                points: framePoints,
                width: frame.width,
                height: frame.height,
                target: frameTarget,
                preview: hasPreview,
                selectedPointIndex: selectedPoint,
                viewingArea: viewingArea,
                minimumLengthPixels: 12.0,
                areaClosed: snapshot.areaClosed
            )
            let measurementNotice: String? = {
                if !isPractice && (frame.statusKey == "ar_place_max_points" || frame.statusKey == "ar_place_limit_reached") {
                    return viewModel.localizedFrameStatus()
                }
                if snapshot.points.count >= RulerViewModel.maxAnchors && selectedPoint == nil && mode != .area {
                    return L10n.format("ar_place_max_points", default: "This measurement has %@ points. Save it, then start a new one.", "\(RulerViewModel.maxAnchors)")
                }
                if isPractice || snapshot.points.isEmpty { return nil }
                if !canMeasure {
                    return snapshot.isReady
                        ? L10n.string("measure_notice_paused_ready", default: "Tracking paused — measurement ready.")
                        : L10n.string("measure_notice_paused_aim", default: "Tracking paused — aim at a surface.")
                }
                if overlayProj.isOutsideView {
                    return L10n.string("measure_notice_outside_view", default: "Measurement is outside view.")
                }
                if cameraProj.isOutsideView {
                    return L10n.string("measure_notice_behind_controls", default: "Measurement is behind controls.")
                }
                if overlayProj.isEdgeOn {
                    return preview.value == 0.0
                        ? L10n.string("measure_notice_overlap", default: "Points overlap.")
                        : L10n.string("measure_notice_edge_on", default: "Viewed edge-on.")
                }
                return nil
            }()

            ZStack {
                RulerTheme.ink.ignoresSafeArea()

                if viewModel.cameraGranted && !viewModel.isPractice {
                    ARCameraViewRepresentable(controller: viewModel.ar)
                        .ignoresSafeArea()
                        .accessibilityLabel(L10n.string("ar_camera_description", default: "Live AR camera"))
                }

                if viewModel.isPractice {
                    PracticeCanvasView(
                        snapshot: viewModel.practiceSnapshot,
                        unit: viewModel.unit,
                        snap: viewModel.snapToGridEnabled,
                        target: viewModel.practiceTarget,
                        fittingPoints: viewModel.practiceBounds,
                        selectedPoint: viewModel.practiceSelectedPoint,
                        topSafeInset: cameraTop + geo.safeAreaInsets.top,
                        bottomSafeInset: cameraBottom > cameraTop ? cameraBottom + geo.safeAreaInsets.top : 0,
                        onCloseArea: viewModel.closeArea,
                        onSelect: viewModel.selectPoint,
                        onTap: viewModel.tapPracticePoint
                    )
                    .ignoresSafeArea()
                    .accessibilityIdentifier("ruler.practiceCanvas")
                } else if viewModel.cameraGranted && viewModel.cameraErrorKey == nil {
                    MeasurementOverlayView(
                        frame: frame,
                        mode: mode,
                        overlayProjection: overlayProj,
                        cameraProjection: cameraProj,
                        viewingArea: viewingArea,
                        segmentTexts: segmentTexts(for: preview, unit: unit),
                        areaClosed: snapshot.areaClosed,
                        canCloseArea: snapshot.canCloseArea && selectedPoint == nil,
                        useSceneKitGeometry: viewModel.ar.isSupported,
                        onSelect: { idx in
                            if idx == 0 && viewModel.snapshot.canCloseArea && viewModel.selectedPoint == nil {
                                viewModel.closeArea()
                            } else {
                                viewModel.selectPoint(idx)
                            }
                        },
                        onPlace: { x, y in viewModel.placeAt(pixelX: x, pixelY: y) }
                    )
                    .ignoresSafeArea()
                }

                // Subtle top/bottom vignette for high-contrast chrome
                LinearGradient(
                    stops: [
                        .init(color: RulerTheme.ink.opacity(0.82), location: 0.0),
                        .init(color: .clear, location: 0.24),
                        .init(color: .clear, location: 0.56),
                        .init(color: RulerTheme.ink.opacity(0.82), location: 1.0),
                    ],
                    startPoint: .top,
                    endPoint: .bottom
                )
                .allowsHitTesting(false)
                .ignoresSafeArea()

                if !isPractice && viewModel.cameraGranted && viewModel.cameraErrorKey == nil {
                    ReticleView(ready: canMeasure && target != nil)
                }

                VStack(spacing: 8) {
                    // Header
                    HStack(spacing: 10) {
                        RulerMarkView(color: RulerTheme.lime, size: 30)
                        VStack(alignment: .leading, spacing: 1) {
                            Text(Bundle.main.localizedString(forKey: "CFBundleDisplayName", value: "AR Ruler", table: "InfoPlist"))
                                .font(.title3.weight(.semibold))
                                .foregroundStyle(.white)
                            Text(L10n.string("brand_name", default: "PLAINOSS"))
                                .font(.system(size: 10, weight: .medium))
                                .tracking(2.0)
                                .foregroundStyle(RulerTheme.muted)
                        }
                        Spacer()
                        Button {
                            viewModel.activeSheet = .history
                        } label: {
                            Image(systemName: "clock.arrow.circlepath")
                                .font(.system(size: 18, weight: .medium))
                                .frame(width: 44, height: 44)
                                .foregroundStyle(RulerTheme.onSurface)
                                .rulerGlassCapsule()
                        }
                        .accessibilityLabel(L10n.string("main_history_description", default: "Saved measurements"))
                        .accessibilityIdentifier("ruler.historyButton")

                        Button {
                            viewModel.activeSheet = .settings
                        } label: {
                            Image(systemName: "ellipsis.circle")
                                .font(.system(size: 18, weight: .medium))
                                .frame(width: 44, height: 44)
                                .foregroundStyle(RulerTheme.onSurface)
                                .rulerGlassCapsule()
                        }
                        .accessibilityLabel(L10n.string("main_settings_description", default: "Settings and help"))
                        .accessibilityIdentifier("ruler.settingsButton")
                    }
                    .padding(.horizontal, 20)
                    .padding(.top, 6)

                    // Status chip & unit picker
                    HStack {
                        HStack(spacing: 8) {
                            Circle()
                                .fill((isPractice || (canMeasure && target != nil)) ? RulerTheme.lime : RulerTheme.muted)
                                .frame(width: 7, height: 7)
                            Text(statusText(isPractice: isPractice, canMeasure: canMeasure, hasPoints: !snapshot.points.isEmpty, hasTarget: target != nil))
                                .font(.caption.weight(.medium))
                                .foregroundStyle(RulerTheme.muted)
                                .lineLimit(1)
                                .minimumScaleFactor(0.72)
                        }
                        .padding(.horizontal, 12)
                        .padding(.vertical, 8)
                        .rulerGlassCapsule()
                        .accessibilityElement(children: .combine)
                        .accessibilityIdentifier("ruler.statusChip")

                        Spacer(minLength: 8)

                        Button {
                            viewModel.activeSheet = .units
                        } label: {
                            let pillSymbol = viewModel.mode == .angle ? viewModel.angleUnit.symbol : viewModel.unit.symbol
                            Text("\(pillSymbol)  ▾")
                                .font(.subheadline.weight(.semibold))
                                .lineLimit(1)
                                .fixedSize()
                                .foregroundStyle(RulerTheme.lime)
                                .padding(.horizontal, 12)
                                .padding(.vertical, 8)
                                .rulerGlassCapsule()
                                .plainMinTouchTarget(44)
                        }
                        .layoutPriority(1)
                        .accessibilityIdentifier("ruler.unitButton")
                    }
                    .padding(.horizontal, 20)
                    .onGeometryChange(for: CGFloat.self) { proxy in
                        proxy.frame(in: .named("rulerRoot")).maxY
                    } action: { newValue in
                        cameraTop = newValue
                    }

                    // Camera permission or unavailable fallback card
                    let showCameraFallback = !viewModel.isPractice && (!viewModel.cameraGranted || viewModel.cameraErrorKey != nil)
                    if showCameraFallback {
                        GeometryReader { scrollGeo in
                            ScrollView(.vertical, showsIndicators: false) {
                                cameraFallbackCard
                                    .frame(maxWidth: .infinity)
                                    .padding(.horizontal, 24)
                                    .padding(.vertical, 8)
                                    .frame(minHeight: scrollGeo.size.height)
                            }
                        }
                    } else {
                        Spacer()

                        // Bottom controls: side-by-side in landscape, stacked in portrait
                        let detailsMaxHeight = max(140, min(geo.size.height * (isLandscape ? 0.42 : 0.36), 340))
                        Group {
                            if isLandscape {
                                HStack(alignment: .bottom, spacing: 14) {
                                    metricCard(
                                        snapshot: snapshot,
                                        preview: preview,
                                        unit: unit,
                                        hasPreview: hasPreview,
                                        tracking: canMeasure,
                                        selectedPoint: selectedPoint,
                                        isPractice: isPractice,
                                        notice: measurementNotice,
                                        detailsMaxHeight: detailsMaxHeight
                                    )
                                        .frame(maxWidth: .infinity)
                                    captureRow(
                                        snapshot: snapshot,
                                        canPlace: canMeasure && target != nil,
                                        isPractice: isPractice,
                                        editing: selectedPoint != nil
                                    )
                                        .frame(maxWidth: 310)
                                }
                                .padding(.horizontal, 20)
                            } else {
                                VStack(spacing: 10) {
                                    metricCard(
                                        snapshot: snapshot,
                                        preview: preview,
                                        unit: unit,
                                        hasPreview: hasPreview,
                                        tracking: canMeasure,
                                        selectedPoint: selectedPoint,
                                        isPractice: isPractice,
                                        notice: measurementNotice,
                                        detailsMaxHeight: detailsMaxHeight
                                    )
                                    captureRow(
                                        snapshot: snapshot,
                                        canPlace: canMeasure && target != nil,
                                        isPractice: isPractice,
                                        editing: selectedPoint != nil
                                    )
                                }
                                .frame(maxWidth: 600)
                                .padding(.horizontal, 20)
                            }
                        }
                        .onGeometryChange(for: CGFloat.self) { proxy in
                            proxy.frame(in: .named("rulerRoot")).minY
                        } action: { newValue in
                            cameraBottom = newValue
                        }
                    }
                }
                .padding(.bottom, 6)

                // Toast banner
                if let toast = viewModel.toastMessage {
                    let hasAction = viewModel.toastActionLabel != nil && viewModel.toastAction != nil
                    VStack {
                        HStack(spacing: 12) {
                            Text(toast)
                                .font(.subheadline.weight(.medium))
                                .foregroundStyle(RulerTheme.onSurface)
                                .accessibilityIdentifier("ruler.toast.message")
                            if let actionLabel = viewModel.toastActionLabel, viewModel.toastAction != nil {
                                Button(actionLabel) {
                                    viewModel.performToastAction()
                                }
                                .font(.subheadline.weight(.semibold))
                                .foregroundStyle(RulerTheme.lime)
                                .plainMinTouchTarget(44)
                                .accessibilityIdentifier("ruler.toast.action")
                            }
                        }
                        .padding(.horizontal, 16)
                        .padding(.vertical, hasAction ? 2 : 10)
                        .rulerGlassCapsule(tint: RulerTheme.surfaceContainer.opacity(0.95))
                        .padding(.top, max(118, cameraTop + 8))
                        Spacer()
                    }
                    .transition(.opacity.combined(with: .move(edge: .top)))
                    .allowsHitTesting(hasAction)
                }
                // Blocking save progress overlay
                if viewModel.saving {
                    ZStack {
                        Color.black.opacity(0.45)
                            .ignoresSafeArea()
                        HStack(spacing: 16) {
                            ProgressView()
                                .tint(RulerTheme.lime)
                            Text(L10n.string("measure_saving", default: "Saving…"))
                                .font(.body.weight(.medium))
                                .foregroundStyle(RulerTheme.onSurface)
                        }
                        .padding(24)
                        .background(RulerTheme.panel, in: RoundedRectangle(cornerRadius: 20))
                    }
                    .contentShape(Rectangle())
                    .accessibilityElement(children: .combine)
                    .accessibilityAddTraits(.isModal)
                    .accessibilityIdentifier("ruler.savingOverlay")
                }
            }
            .coordinateSpace(name: "rulerRoot")
        }
        .onAppear { viewModel.onAppear() }
        .onDisappear { viewModel.onDisappear() }
        .onChange(of: scenePhase) { _, phase in viewModel.onScenePhaseChange(phase) }
        .sheet(item: $viewModel.activeSheet) { sheet in
            switch sheet {
            case .history:
                HistorySheetView(viewModel: viewModel)
                    .presentationDetents([.large])
            case .units:
                UnitsSheetView(
                    selectedUnit: $viewModel.unit,
                    selectedAngleUnit: $viewModel.angleUnit,
                    mode: viewModel.mode
                )
                    .presentationDetents(horizontalSizeClass == .regular ? [.large] : [.medium, .large])
            case .settings:
                SettingsSheetView(viewModel: viewModel)
                    .presentationDetents([.large])
            }
        }
        .alert(
            L10n.string("share_photo_error_title", default: "Could not share photo"),
            isPresented: Binding(
                get: { viewModel.photoShareError && viewModel.activeSheet == nil },
                set: { viewModel.photoShareError = $0 }
            )
        ) {
            Button(L10n.string("common_ok", default: "OK"), role: .cancel) {}
        } message: {
            Text(L10n.string("share_photo_error_body", default: "The photo is unavailable or could not be prepared. You can still share the measurement as text."))
        }
    }

    private var cameraFallbackCard: some View {
        VStack(spacing: 14) {
            Image(systemName: viewModel.cameraGranted ? "camera.badge.ellipsis" : "camera.fill")
                .font(.system(size: 34, weight: .semibold))
                .foregroundStyle(RulerTheme.lime)

            Text(viewModel.cameraGranted
                ? L10n.string("camera_unavailable_title", default: "Camera AR is unavailable")
                : L10n.string("camera_permission_title", default: "Measure with your camera"))
                .font(.title3.weight(.semibold))
                .foregroundStyle(RulerTheme.onSurface)
                .multilineTextAlignment(.center)

            Text(viewModel.cameraErrorKey.map { L10n.string($0, default: "This device does not support ARKit world tracking.") }
                ?? L10n.string("camera_permission_body", default: "Allow camera access to place points on real surfaces. Your camera stays on this device."))
                .font(.subheadline)
                .foregroundStyle(RulerTheme.muted)
                .multilineTextAlignment(.center)

            Button {
                if viewModel.cameraGranted {
                    viewModel.startCamera(retry: true)
                } else {
                    viewModel.requestCameraPermission()
                }
            } label: {
                Text(viewModel.cameraGranted
                    ? L10n.string("camera_retry", default: "Retry")
                    : L10n.string("camera_allow", default: "Allow camera"))
                    .font(.subheadline.weight(.semibold))
                    .foregroundStyle(RulerTheme.ink)
                    .padding(.horizontal, 24)
                    .padding(.vertical, 12)
                    .background(RulerTheme.lime, in: Capsule())
            }
            .padding(.top, 4)
            .accessibilityIdentifier("ruler.cameraCard.actionButton")

            if !viewModel.cameraGranted && viewModel.permissionAttempted {
                Button(L10n.string("camera_open_settings", default: "Open app settings")) {
                    viewModel.openAppSettings()
                }
                .font(.subheadline.weight(.medium))
                .foregroundStyle(RulerTheme.lime)
                .frame(minHeight: 44)
                .accessibilityIdentifier("ruler.cameraCard.openSettingsButton")
            }

            if viewModel.developerTools {
                Button(L10n.string("dev_practice_canvas_title", default: "Practice canvas")) {
                    viewModel.setPractice(true)
                }
                .font(.subheadline.weight(.medium))
                .foregroundStyle(RulerTheme.lime)
                .frame(minHeight: 44)
                .accessibilityIdentifier("ruler.cameraCard.practiceButton")
            }
        }
        .padding(24)
        .frame(maxWidth: 420)
        .rulerGlassSurface(cornerRadius: 24, tint: RulerTheme.panel.opacity(0.95))
    }

    private func metricCard(
        snapshot: MeasurementSnapshot,
        preview: MeasurementSnapshot,
        unit: DistanceUnit,
        hasPreview: Bool,
        tracking: Bool,
        selectedPoint: Int?,
        isPractice: Bool,
        notice: String?,
        detailsMaxHeight: CGFloat
    ) -> some View {
        MetricCardView(
            snapshot: snapshot,
            preview: preview,
            unit: unit,
            angleUnit: viewModel.angleUnit,
            hasPreview: hasPreview,
            tracking: tracking,
            editing: selectedPoint != nil,
            notice: notice,
            selectedPoint: selectedPoint,
            isPractice: isPractice,
            expanded: viewModel.detailsExpanded,
            guidance: guidanceText(isPractice: isPractice, snapshot: snapshot),
            detailsMaxHeight: detailsMaxHeight,
            onToggleExpanded: { withAnimation(.spring(duration: 0.28)) { viewModel.detailsExpanded.toggle() } },
            onModeChange: { viewModel.mode = $0 },
            onCopy: { viewModel.copyText(viewModel.snapshot.formatted(unit: viewModel.unit, angleUnit: viewModel.angleUnit)) },
            onSave: viewModel.saveCurrent,
            onCloseArea: viewModel.closeArea,
            onSelectPoint: viewModel.selectPoint,
            onCancelMove: viewModel.cancelMove
        )
    }

    private func captureRow(
        snapshot: MeasurementSnapshot,
        canPlace: Bool,
        isPractice: Bool,
        editing: Bool
    ) -> some View {
        CaptureRowView(
            snapshot: snapshot,
            canPlace: canPlace,
            isPractice: isPractice,
            editing: editing,
            onAdd: viewModel.addPoint,
            onUndo: viewModel.undo,
            onClear: viewModel.clear
        )
    }
}
