import SwiftUI
import ArRulerCore

public struct RulerView: View {
    @Bindable public var viewModel: RulerViewModel
    @Environment(\.scenePhase) private var scenePhase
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

    private var statusText: String {
        if viewModel.isPractice {
            return L10n.string("dev_practice_canvas", default: "Practice canvas")
        }
        if !viewModel.cameraGranted {
            return L10n.string("main_status_camera_needed", default: "Camera access needed")
        }
        if viewModel.cameraErrorKey != nil {
            return L10n.string("main_status_camera_unavailable", default: "Camera unavailable")
        }
        if !viewModel.snapshot.points.isEmpty && !viewModel.canMeasure {
            return L10n.string("main_status_tracking_paused", default: "Tracking paused")
        }
        if viewModel.canMeasure && viewModel.target != nil {
            return L10n.string("main_status_surface_found", default: "Surface found")
        }
        return L10n.string("main_status_finding_surface", default: "Finding a surface")
    }

    private var guidanceText: String? {
        if viewModel.isPractice {
            return viewModel.snapshot.points.isEmpty
                ? L10n.string("dev_practice_place", default: "Tap the canvas to place points.")
                : nil
        }
        if !viewModel.snapshot.canSave || viewModel.mode == .distance {
            return viewModel.instructionText()
        }
        return nil
    }

    private var segmentTexts: [Int: String] {
        var dict: [Int: String] = [:]
        for seg in viewModel.preview.segments {
            dict[seg.startIndex] = L10n.format(
                "measure_segment_label",
                default: "%@–%@ · %@",
                "\(seg.startIndex + 1)",
                "\(seg.endIndex + 1)",
                formatDistance(seg.length, unit: viewModel.unit)
            )
        }
        return dict
    }

    public var body: some View {
        GeometryReader { geo in
            let isLandscape = geo.size.width > geo.size.height
            let frame = viewModel.frame
            let viewingArea = Self.viewingArea(
                frameWidth: frame.width,
                frameHeight: frame.height,
                viewportHeight: geo.size.height,
                cameraTop: cameraTop,
                cameraBottom: cameraBottom
            )
            let overlayProj = projectMeasurement(
                mode: viewModel.mode,
                points: frame.mode == viewModel.mode ? frame.clipPoints : [],
                width: frame.width,
                height: frame.height,
                target: frame.mode == viewModel.mode ? frame.targetClipPoint : nil,
                preview: viewModel.hasPreview,
                selectedPointIndex: viewModel.selectedPoint,
                minimumLengthPixels: 12.0,
                areaClosed: viewModel.snapshot.areaClosed
            )
            let cameraProj = projectMeasurement(
                mode: viewModel.mode,
                points: frame.mode == viewModel.mode ? frame.clipPoints : [],
                width: frame.width,
                height: frame.height,
                target: frame.mode == viewModel.mode ? frame.targetClipPoint : nil,
                preview: viewModel.hasPreview,
                selectedPointIndex: viewModel.selectedPoint,
                viewingArea: viewingArea,
                minimumLengthPixels: 12.0,
                areaClosed: viewModel.snapshot.areaClosed
            )
            let measurementNotice: String? = {
                if viewModel.isPractice || viewModel.snapshot.points.isEmpty { return nil }
                if !viewModel.canMeasure {
                    return viewModel.snapshot.isReady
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
                    return viewModel.preview.value == 0.0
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
                        onCloseArea: viewModel.closeArea,
                        onSelect: viewModel.selectPoint,
                        onTap: viewModel.tapPracticePoint
                    )
                    .ignoresSafeArea()
                } else if viewModel.cameraGranted && viewModel.cameraErrorKey == nil {
                    MeasurementOverlayView(
                        frame: frame,
                        mode: viewModel.mode,
                        overlayProjection: overlayProj,
                        cameraProjection: cameraProj,
                        viewingArea: viewingArea,
                        segmentTexts: segmentTexts,
                        areaClosed: viewModel.snapshot.areaClosed,
                        canCloseArea: viewModel.snapshot.canCloseArea && viewModel.selectedPoint == nil,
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

                if !viewModel.isPractice && viewModel.cameraGranted && viewModel.cameraErrorKey == nil {
                    ReticleView(ready: viewModel.canMeasure && viewModel.target != nil)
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
                    }
                    .padding(.horizontal, 20)
                    .padding(.top, 6)

                    // Status chip & unit picker
                    HStack {
                        HStack(spacing: 8) {
                            Circle()
                                .fill((viewModel.isPractice || (viewModel.canMeasure && viewModel.target != nil)) ? RulerTheme.lime : RulerTheme.muted)
                                .frame(width: 7, height: 7)
                            Text(statusText)
                                .font(.caption.weight(.medium))
                                .foregroundStyle(RulerTheme.muted)
                        }
                        .padding(.horizontal, 12)
                        .padding(.vertical, 8)
                        .rulerGlassCapsule()

                        Spacer()

                        Button {
                            viewModel.activeSheet = .units
                        } label: {
                            Text("\(viewModel.unit.symbol)  ▾")
                                .font(.subheadline.weight(.semibold))
                                .foregroundStyle(RulerTheme.lime)
                                .padding(.horizontal, 12)
                                .padding(.vertical, 8)
                                .rulerGlassCapsule()
                        }
                    }
                    .padding(.horizontal, 20)
                    .onGeometryChange(for: CGFloat.self) { proxy in
                        proxy.frame(in: .named("rulerRoot")).maxY
                    } action: { newValue in
                        cameraTop = newValue
                    }

                    // Camera permission or unavailable fallback card
                    if !viewModel.isPractice && (!viewModel.cameraGranted || viewModel.cameraErrorKey != nil) {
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
                    }

                    // Bottom controls: side-by-side in landscape, stacked in portrait
                    Group {
                        if isLandscape {
                            HStack(alignment: .bottom, spacing: 14) {
                                metricCard(notice: measurementNotice)
                                    .frame(maxWidth: .infinity)
                                captureRow
                                    .frame(maxWidth: 310)
                            }
                            .padding(.horizontal, 20)
                        } else {
                            VStack(spacing: 10) {
                                metricCard(notice: measurementNotice)
                                captureRow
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
                .padding(.bottom, 6)

                // Toast banner
                if let toast = viewModel.toastMessage {
                    VStack {
                        Text(toast)
                            .font(.subheadline.weight(.medium))
                            .foregroundStyle(RulerTheme.onSurface)
                            .padding(.horizontal, 16)
                            .padding(.vertical, 10)
                            .rulerGlassCapsule(tint: RulerTheme.surfaceContainer.opacity(0.95))
                            .padding(.top, 118)
                        Spacer()
                    }
                    .transition(.opacity.combined(with: .move(edge: .top)))
                    .allowsHitTesting(false)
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
                UnitsSheetView(selectedUnit: $viewModel.unit)
                    .presentationDetents([.medium, .large])
            case .settings:
                SettingsSheetView(viewModel: viewModel)
                    .presentationDetents([.large])
            }
        }
        .alert(
            L10n.string("share_photo_error_title", default: "Could not share photo"),
            isPresented: $viewModel.photoShareError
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

            if !viewModel.cameraGranted && viewModel.permissionAttempted {
                Button(L10n.string("camera_open_settings", default: "Open app settings")) {
                    viewModel.openAppSettings()
                }
                .font(.subheadline.weight(.medium))
                .foregroundStyle(RulerTheme.lime)
            }

            if viewModel.developerTools {
                Button(L10n.string("dev_practice_canvas_title", default: "Practice canvas")) {
                    viewModel.setPractice(true)
                }
                .font(.subheadline.weight(.medium))
                .foregroundStyle(RulerTheme.lime)
            }
        }
        .padding(24)
        .frame(maxWidth: 420)
        .rulerGlassSurface(cornerRadius: 24, tint: RulerTheme.panel.opacity(0.95))
    }

    private func metricCard(notice: String?) -> some View {
        MetricCardView(
            snapshot: viewModel.snapshot,
            preview: viewModel.preview,
            unit: viewModel.unit,
            angleUnit: viewModel.angleUnit,
            hasPreview: viewModel.hasPreview,
            tracking: viewModel.canMeasure,
            editing: viewModel.selectedPoint != nil,
            notice: notice,
            selectedPoint: viewModel.selectedPoint,
            isPractice: viewModel.isPractice,
            expanded: viewModel.detailsExpanded,
            guidance: guidanceText,
            onToggleExpanded: { withAnimation(.spring(duration: 0.28)) { viewModel.detailsExpanded.toggle() } },
            onModeChange: { viewModel.mode = $0 },
            onCopy: { viewModel.copyText(viewModel.snapshot.formatted(unit: viewModel.unit, angleUnit: viewModel.angleUnit)) },
            onSave: viewModel.saveCurrent,
            onCloseArea: viewModel.closeArea,
            onSelectPoint: viewModel.selectPoint,
            onCancelMove: viewModel.cancelMove
        )
    }

    private var captureRow: some View {
        CaptureRowView(
            snapshot: viewModel.snapshot,
            canPlace: viewModel.canMeasure && viewModel.target != nil,
            isPractice: viewModel.isPractice,
            editing: viewModel.selectedPoint != nil,
            onAdd: viewModel.addPoint,
            onUndo: viewModel.undo,
            onClear: viewModel.clear
        )
    }
}
