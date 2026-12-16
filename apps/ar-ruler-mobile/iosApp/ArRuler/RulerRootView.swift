import ArRulerShared
import PlainOssUI
import SwiftUI

struct RulerRootView: View {
    let state: RulerUiState
    let cameraView: UIView?
    let toastMessage: String?
    let loadPhotoData: (String) -> Data?
    let onAction: (RulerUiAction) -> Void

    @State private var viewportSize: CGSize = .zero
    @State private var cameraTop: CGFloat = 0
    @State private var cameraBottom: CGFloat = .greatestFiniteMagnitude
    @Environment(\.displayScale) private var displayScale
    @Environment(\.plainReduceMotion) private var reduceMotion
    @Environment(\.windowWidthClass) private var windowWidthClass

    var body: some View {
        let frame = state.frame
        let snapshot = state.snapshot
        let canMeasure = state.canMeasure
        let target = state.target
        let selectedPoint = state.selectedPoint?.intValue
        let preview = state.preview
        let hasPreview = state.hasPreview

        let scaleY: Double = viewportSize.height > 0 ? Double(frame.height) / Double(viewportSize.height) : 1.0
        let viewingArea = ViewportRect(
            left: 0.0,
            top: Double(cameraTop) * scaleY,
            right: Double(frame.width),
            bottom: min(Double(cameraBottom) * scaleY, Double(frame.height))
        )
        let minLinePx = Double(6.0 * displayScale)
        let overlayProjection = state.overlayProjection(minimumLengthPixels: minLinePx)
        let cameraProjection = state.cameraProjection(viewingArea: viewingArea, minimumLengthPixels: minLinePx)
        let noticeText = state.deriveNotice(overlayProjection: overlayProjection, cameraProjection: cameraProjection)
            .map(RulerStrings.resolve)
        let guidanceText = state.guidance.map(RulerStrings.resolve)

        let segmentTexts: [Int: String] = Dictionary(
            uniqueKeysWithValues: preview.segments.map { segment in
                let formattedLen = UnitsKt.formatDistance(meters: segment.length, unit: state.unit, decimals: 2)
                return (
                    Int(segment.startIndex),
                    RulerStrings.formatted("measure_segment_label", "\(segment.startIndex + 1)", "\(segment.endIndex + 1)", formattedLen)
                )
            }
        )

        let arAvailable = state.cameraGranted && state.cameraError == nil
        let reticleClearance: CGFloat = 26
        let reticleVisible = arAvailable && (viewportSize.height == 0 || cameraBottom > viewportSize.height / 2 + reticleClearance)

        ZStack {
            RulerColors.ink.ignoresSafeArea()

            if state.cameraGranted, let cameraView {
                ARKitCameraView(cameraView: cameraView)
                    .ignoresSafeArea()
            } else {
                // Dark ambient backdrop when camera isn't active or in snapshot previews
                LinearGradient(
                    colors: [Color(red: 0.14, green: 0.19, blue: 0.16), RulerColors.ink],
                    startPoint: .top,
                    endPoint: .bottom
                )
                .ignoresSafeArea()
            }

            MeasurementOverlayView(
                frame: frame,
                mode: state.mode,
                projection: overlayProjection,
                cameraProjection: cameraProjection,
                viewingArea: viewingArea,
                segmentTexts: segmentTexts,
                areaClosed: snapshot.areaClosed,
                canCloseArea: snapshot.canCloseArea && selectedPoint == nil,
                onSelect: { index in
                    if index == 0 && snapshot.canCloseArea && selectedPoint == nil {
                        onAction(RulerUiActionCloseArea())
                    } else {
                        onAction(RulerUiActionSelectPoint(index: Int32(index)))
                    }
                },
                onPlace: { x, y in
                    if canMeasure {
                        onAction(RulerUiActionTapPoint(x: x, y: y))
                    }
                }
            )
            .ignoresSafeArea()

            // Top and bottom legibility scrim
            LinearGradient(
                stops: [
                    .init(color: RulerColors.ink.opacity(0.8), location: 0.0),
                    .init(color: .clear, location: 0.23),
                    .init(color: .clear, location: 0.55),
                    .init(color: RulerColors.ink.opacity(0.8), location: 1.0),
                ],
                startPoint: .top,
                endPoint: .bottom
            )
            .ignoresSafeArea()
            .allowsHitTesting(false)

            if reticleVisible {
                ReticleView(ready: canMeasure && target != nil)
            }

            GeometryReader { geo in
                let isLandscape = geo.size.width > geo.size.height

                VStack(spacing: 0) {
                    topHeader
                        .padding(.horizontal, 20)
                        .padding(.top, 8)

                    statusBar
                        .padding(.horizontal, 20)
                        .padding(.vertical, 6)
                        .background(
                            GeometryReader { barGeo in
                                Color.clear.onAppear {
                                    cameraTop = barGeo.frame(in: .named("rulerRoot")).maxY
                                }
                                .onChange(of: barGeo.frame(in: .named("rulerRoot")).maxY) { _, newVal in
                                    cameraTop = newVal
                                }
                            }
                        )

                    Spacer(minLength: 8)

                    if !arAvailable {
                        permissionOrErrorCard
                            .padding(.horizontal, 24)
                        Spacer(minLength: 8)
                    } else {
                        bottomHud(
                            isLandscape: isLandscape,
                            availableHeight: geo.size.height,
                            snapshot: snapshot,
                            preview: preview,
                            hasPreview: hasPreview,
                            canMeasure: canMeasure,
                            selectedPoint: selectedPoint,
                            noticeText: noticeText,
                            guidanceText: guidanceText
                        )
                        .background(
                            GeometryReader { hudGeo in
                                Color.clear.onAppear {
                                    cameraBottom = hudGeo.frame(in: .named("rulerRoot")).minY
                                }
                                .onChange(of: hudGeo.frame(in: .named("rulerRoot")).minY) { _, newVal in
                                    cameraBottom = newVal
                                }
                            }
                        )
                        .padding(.bottom, 8)
                    }
                }
                .onAppear {
                    viewportSize = geo.size
                    if !arAvailable { cameraBottom = .greatestFiniteMagnitude }
                }
                .onChange(of: geo.size) { _, newSize in viewportSize = newSize }
                .onChange(of: arAvailable) { _, available in
                    if !available { cameraBottom = .greatestFiniteMagnitude }
                }
            }
            .coordinateSpace(name: "rulerRoot")

            if state.activeSheet == nil {
                ToastBannerOverlay(
                    toastMessage: toastMessage,
                    pendingDelete: state.pendingDelete,
                    topPadding: 110,
                    onUndoDelete: { onAction(RulerUiActionUndoDeleteRecord()) }
                )
            }
        }
        .observeReduceMotion()
        .adaptiveWindowWidthClass()
        .environment(\.colorScheme, .dark)
        .tint(RulerColors.lime)
        .sheet(
            isPresented: Binding(
                get: { state.activeSheet != nil },
                set: { if !$0 { onAction(RulerUiActionOpenSheet(sheet: nil)) } }
            )
        ) {
            ZStack {
                switch state.activeSheet {
                case .history:
                    HistorySheetView(
                        records: state.history,
                        limit: state.needsHistoryLimitChoice ? nil : Int(state.historyLimit),
                        confirmingClear: state.showClearHistoryConfirm,
                        photoShareError: state.photoShareError,
                        onRename: { id, name in onAction(RulerUiActionRenameRecord(id: id, name: name)) },
                        onCopy: { onAction(RulerUiActionCopyText(text: $0)) },
                        onShareText: { onAction(RulerUiActionShareText(text: $0)) },
                        onSharePhoto: { onAction(RulerUiActionSharePhoto(record: $0)) },
                        onDelete: { onAction(RulerUiActionDeleteRecord(id: $0)) },
                        onClear: { onAction(RulerUiActionRequestClearHistory()) },
                        onConfirmClear: { onAction(RulerUiActionConfirmClearHistory()) },
                        onDismissClear: { onAction(RulerUiActionDismissClearHistory()) },
                        onDismissPhotoShareError: { onAction(RulerUiActionDismissPhotoShareError()) },
                        loadPhotoData: loadPhotoData,
                        onDismiss: { onAction(RulerUiActionOpenSheet(sheet: nil)) }
                    )
                case .units:
                    UnitsSheetView(
                        selectedUnit: state.unit,
                        onSelect: { onAction(RulerUiActionSelectUnit(unit: $0)) },
                        onDismiss: { onAction(RulerUiActionOpenSheet(sheet: nil)) }
                    )
                case .settings:
                    SettingsSheetView(
                        state: state,
                        onAction: onAction,
                        onDismiss: { onAction(RulerUiActionOpenSheet(sheet: nil)) }
                    )
                case .none:
                    EmptyView()
                }

                ToastBannerOverlay(
                    toastMessage: toastMessage,
                    pendingDelete: state.pendingDelete,
                    topPadding: 16,
                    onUndoDelete: { onAction(RulerUiActionUndoDeleteRecord()) }
                )
            }
            .observeReduceMotion()
            .adaptiveWindowWidthClass()
        }
    }

    private var topHeader: some View {
        HStack(spacing: 10) {
            RulerMarkView()
                .frame(width: 30, height: 30)
            VStack(alignment: .leading, spacing: 1) {
                Text("CFBundleDisplayName", tableName: "InfoPlist")
                    .font(.title3.weight(.semibold))
                    .foregroundStyle(.white)
                Text("PLAINOSS")
                    .font(.system(size: 10, weight: .regular))
                    .tracking(2)
                    .foregroundStyle(RulerColors.muted)
            }
            Spacer()
            Button {
                onAction(RulerUiActionOpenSheet(sheet: .history))
            } label: {
                Image(systemName: "clock.arrow.circlepath")
                    .font(.body.weight(.semibold))
                    .foregroundStyle(.white)
                    .frame(width: 44, height: 44)
            }
            .plainGlassPill(interactive: true, fallbackFill: RulerColors.panel)
            .accessibilityLabel(RulerStrings.localized("main_history_description"))

            Button {
                onAction(RulerUiActionOpenSheet(sheet: .settings))
            } label: {
                Image(systemName: "gearshape")
                    .font(.body.weight(.semibold))
                    .foregroundStyle(.white)
                    .frame(width: 44, height: 44)
            }
            .plainGlassPill(interactive: true, fallbackFill: RulerColors.panel)
            .accessibilityLabel(RulerStrings.localized("main_settings_description"))
        }
    }

    private var statusBar: some View {
        let canMeasure = state.canMeasure
        let hasTarget = state.target != nil
        let statusText: String = {
            if !state.cameraGranted {
                return RulerStrings.localized("main_status_camera_needed")
            } else if state.cameraError != nil {
                return RulerStrings.localized("main_status_camera_unavailable")
            } else if !state.snapshot.points.isEmpty && !canMeasure {
                return RulerStrings.localized("main_status_tracking_paused")
            } else if canMeasure && hasTarget {
                return RulerStrings.localized("main_status_surface_found")
            } else {
                return RulerStrings.localized("main_status_finding_surface")
            }
        }()

        return HStack {
            HStack(spacing: 8) {
                Circle()
                    .fill((canMeasure && hasTarget) ? RulerColors.lime : RulerColors.muted)
                    .frame(width: 6, height: 6)
                Text(statusText)
                    .font(.caption)
                    .foregroundStyle(RulerColors.muted)
            }
            .padding(.horizontal, 12)
            .padding(.vertical, 8)
            .plainGlassPill(fallbackFill: RulerColors.panel)

            Spacer()

            Button {
                onAction(RulerUiActionOpenSheet(sheet: .units))
            } label: {
                Text("\(state.unit.symbol)  ▾")
                    .font(.subheadline.weight(.semibold))
                    .foregroundStyle(RulerColors.lime)
                    .padding(.horizontal, 12)
                    .padding(.vertical, 8)
            }
            .plainGlassPill(interactive: true, fallbackFill: RulerColors.panel)
        }
    }

    private var permissionOrErrorCard: some View {
        let titleKey: String.LocalizationValue = state.cameraGranted ? "camera_unavailable_title" : "camera_permission_title"
        let bodyText = state.cameraError.map(RulerStrings.resolve) ?? RulerStrings.localized("camera_permission_body")
        let primaryKey: String.LocalizationValue = {
            if state.cameraUnauthorized { return "camera_open_settings" }
            if state.cameraGranted { return "camera_retry" }
            return "camera_allow"
        }()

        return VStack(spacing: 14) {
            Image(systemName: "camera.viewfinder")
                .font(.system(size: 34, weight: .regular))
                .foregroundStyle(RulerColors.lime)

            Text(RulerStrings.localized(titleKey))
                .font(.title3.weight(.semibold))
                .foregroundStyle(RulerColors.onSurface)
                .multilineTextAlignment(.center)

            Text(bodyText)
                .font(.subheadline)
                .foregroundStyle(RulerColors.muted)
                .multilineTextAlignment(.center)

            Button {
                if state.cameraUnauthorized {
                    onAction(RulerUiActionOpenAppSettings())
                } else if state.cameraGranted {
                    onAction(RulerUiActionRetryCamera())
                } else {
                    onAction(RulerUiActionRequestCameraPermission())
                }
            } label: {
                Text(RulerStrings.localized(primaryKey))
                    .font(.subheadline.weight(.semibold))
                    .foregroundStyle(RulerColors.ink)
                    .padding(.horizontal, 20)
                    .padding(.vertical, 10)
                    .background(RulerColors.lime, in: Capsule())
            }

            if !state.cameraGranted && state.permissionAsked && !state.cameraUnauthorized {
                Button(RulerStrings.localized("camera_open_settings")) {
                    onAction(RulerUiActionOpenAppSettings())
                }
                .font(.subheadline)
                .foregroundStyle(RulerColors.lime)
            }
        }
        .padding(24)
        .frame(maxWidth: 420)
        .plainGlassSurface(cornerRadius: 24, fallbackFill: RulerColors.panel)
    }

    @ViewBuilder
    private func bottomHud(
        isLandscape: Bool,
        availableHeight: CGFloat,
        snapshot: MeasurementSnapshot,
        preview: MeasurementSnapshot,
        hasPreview: Bool,
        canMeasure: Bool,
        selectedPoint: Int?,
        noticeText: String?,
        guidanceText: String?
    ) -> some View {
        let detailsMaxHeight = min(300, max(96, availableHeight - (isLandscape ? 240 : 320)))
        let metricCard = MetricCardView(
            snapshot: snapshot,
            preview: preview,
            unit: state.unit,
            angleUnit: state.angleUnit,
            hasPreview: hasPreview,
            tracking: canMeasure,
            editing: selectedPoint != nil,
            saving: state.saving,
            notice: noticeText,
            selectedPoint: selectedPoint,
            expanded: state.detailsExpanded,
            guidance: guidanceText,
            detailsMaxHeight: detailsMaxHeight,
            onToggleExpanded: {
                if reduceMotion {
                    onAction(RulerUiActionToggleDetails())
                } else {
                    withAnimation(.easeOut(duration: 0.2)) {
                        onAction(RulerUiActionToggleDetails())
                    }
                }
            },
            onSave: { onAction(RulerUiActionRequestSave()) },
            onCloseArea: { onAction(RulerUiActionCloseArea()) },
            onCopy: {
                onAction(RulerUiActionCopyText(text: snapshot.formatted(unit: state.unit, angleUnit: state.angleUnit)))
            },
            onCancelMove: { onAction(RulerUiActionCancelPointMove()) },
            onSelectPoint: { onAction(RulerUiActionSelectPoint(index: Int32($0))) },
            onModeChange: { onAction(RulerUiActionSelectMode(mode: $0)) }
        )

        let captureRow = CaptureRowView(
            snapshot: snapshot,
            canAdd: state.canAdd,
            editing: selectedPoint != nil,
            onAdd: { onAction(RulerUiActionAddPoint()) },
            onUndo: { onAction(RulerUiActionUndo()) },
            onClear: { onAction(RulerUiActionClear()) }
        )

        if isLandscape && windowWidthClass != .compact {
            HStack(alignment: .center, spacing: 12) {
                metricCard
                    .frame(maxWidth: .infinity)
                captureRow
                    .frame(maxWidth: 310)
            }
            .padding(.horizontal, 20)
        } else {
            VStack(spacing: 8) {
                metricCard
                captureRow
            }
            .frame(maxWidth: windowWidthClass == .compact ? 600 : 640)
            .padding(.horizontal, 20)
            .frame(maxWidth: .infinity)
        }
    }
}

private struct ToastBannerOverlay: View {
    let toastMessage: String?
    let pendingDelete: MeasurementRecord?
    let topPadding: CGFloat
    let onUndoDelete: () -> Void

    var body: some View {
        VStack(spacing: 8) {
            if let toastMessage {
                Text(toastMessage)
                    .font(.subheadline.weight(.medium))
                    .foregroundStyle(RulerColors.onSurface)
                    .padding(.horizontal, 16)
                    .padding(.vertical, 10)
                    .plainGlassPill(fallbackFill: RulerColors.panel)
                    .padding(.top, topPadding)
                    .allowsHitTesting(false)
            }
            Spacer()
            if let pendingDelete {
                HStack(spacing: 14) {
                    Text(RulerStrings.formatted("history_deleted_message", pendingDelete.formatted))
                        .font(.subheadline.weight(.medium))
                        .foregroundStyle(RulerColors.onSurface)
                        .lineLimit(1)
                    Button(RulerStrings.localized("measure_undo"), action: onUndoDelete)
                        .font(.subheadline.weight(.semibold))
                        .foregroundStyle(RulerColors.lime)
                }
                .padding(.horizontal, 18)
                .padding(.vertical, 12)
                .plainGlassPill(interactive: true, fallbackFill: RulerColors.panel)
                .padding(.bottom, 20)
            }
        }
    }
}

private struct MetricCardView: View {
    let snapshot: MeasurementSnapshot
    let preview: MeasurementSnapshot
    let unit: DistanceUnit
    let angleUnit: AngleUnit
    let hasPreview: Bool
    let tracking: Bool
    let editing: Bool
    let saving: Bool
    let notice: String?
    let selectedPoint: Int?
    let expanded: Bool
    let guidance: String?
    let detailsMaxHeight: CGFloat
    let onToggleExpanded: () -> Void
    let onSave: () -> Void
    let onCloseArea: () -> Void
    let onCopy: () -> Void
    let onCancelMove: () -> Void
    let onSelectPoint: (Int) -> Void
    let onModeChange: (MeasurementMode) -> Void

    var body: some View {
        let drawingArea = snapshot.mode == .area && !snapshot.areaClosed
        let drawingDistance = snapshot.mode == .distance && snapshot.points.count % 2 == 1
        let showPreview = hasPreview && (!snapshot.isReady || editing || drawingArea || drawingDistance)
        let modeLabel = RulerStrings.modeLabel(snapshot.mode)

        let heading: String = {
            if showPreview { return RulerStrings.formatted("measure_header_preview", modeLabel) }
            if snapshot.mode == .area && snapshot.areaClosed { return RulerStrings.localized("measure_header_area_closed") }
            if drawingArea { return RulerStrings.localized("measure_header_area_drawing") }
            if snapshot.mode == .path { return RulerStrings.localized("measure_header_path_total") }
            return modeLabel
        }()

        let valueText: String = {
            if snapshot.mode == .distance && showPreview {
                return UnitsKt.formatDistance(meters: preview.value, unit: unit, decimals: 2)
            }
            if snapshot.mode == .distance && snapshot.segments.count > 1 {
                return RulerStrings.pluralStringArg("measure_distance_count", count: snapshot.segments.count)
            }
            return (showPreview ? preview : snapshot).formatted(unit: unit, angleUnit: angleUnit)
        }()

        let hintText: String? = {
            if let notice { return notice }
            if editing { return RulerStrings.localized("measure_hint_move") }
            if drawingArea {
                return RulerStrings.localized(snapshot.canCloseArea ? "measure_hint_close_area" : "measure_hint_area_min")
            }
            return guidance
        }()

        let actionEnabled = !saving && (drawingArea ? snapshot.canCloseArea : snapshot.canSave) && tracking && !editing

        VStack(alignment: .leading, spacing: 6) {
            HStack(alignment: .center, spacing: 10) {
                Button(action: onToggleExpanded) {
                    VStack(alignment: .leading, spacing: 2) {
                        Text(
                            RulerStrings.formatted(
                                expanded ? "measure_header_expanded" : "measure_header_collapsed",
                                heading
                            )
                        )
                        .font(.caption)
                        .foregroundStyle(RulerColors.muted)

                        ScrollView(.horizontal, showsIndicators: false) {
                            Text(valueText)
                                .font(.system(size: 26, weight: .medium))
                                .monospacedDigit()
                                .foregroundStyle(tracking ? RulerColors.lime : RulerColors.muted)
                                .lineLimit(1)
                        }
                    }
                    .frame(maxWidth: .infinity, minHeight: 52, alignment: .leading)
                }
                .buttonStyle(.plain)
                .accessibilityHint(
                    RulerStrings.localized(expanded ? "measure_details_collapse" : "measure_details_expand")
                )

                Button(action: drawingArea ? onCloseArea : onSave) {
                    HStack(spacing: 6) {
                        if saving {
                            ProgressView()
                                .controlSize(.small)
                                .tint(RulerColors.lime)
                            Text(RulerStrings.localized("measure_saving"))
                        } else {
                            Text(RulerStrings.localized(drawingArea ? "measure_close_area" : "measure_save"))
                        }
                    }
                    .font(.subheadline.weight(.semibold))
                    .foregroundStyle(actionEnabled || saving ? RulerColors.lime : RulerColors.muted)
                    .padding(.horizontal, 16)
                    .padding(.vertical, 10)
                    .background(
                        Capsule().fill(actionEnabled ? RulerColors.surfaceContainer : RulerColors.surfaceContainer.opacity(0.45))
                    )
                }
                .disabled(!actionEnabled)
            }

            if hintText != nil || editing {
                HStack(spacing: 8) {
                    if let hintText {
                        Text(hintText)
                            .font(.caption)
                            .foregroundStyle(RulerColors.muted)
                            .frame(maxWidth: .infinity, alignment: .leading)
                    }
                    if editing {
                        Button(RulerStrings.localized("common_cancel"), action: onCancelMove)
                            .font(.caption.weight(.semibold))
                            .foregroundStyle(RulerColors.lime)
                    }
                }
            }

            ModeSelectorView(mode: snapshot.mode, onSelect: onModeChange)

            if expanded {
                let detailsContent = VStack(alignment: .leading, spacing: 6) {
                    Divider().overlay(RulerColors.muted.opacity(0.2))

                    HStack {
                        Text(RulerStrings.pluralStringArg("measure_point_count", count: snapshot.points.count))
                            .font(.caption)
                            .monospacedDigit()
                            .foregroundStyle(RulerColors.muted)
                        Spacer()
                        Button(action: onCopy) {
                            Label(RulerStrings.localized("common_copy"), systemImage: "doc.on.doc")
                                .font(.caption.weight(.semibold))
                                .foregroundStyle((!snapshot.canSave || editing) ? RulerColors.muted : RulerColors.lime)
                        }
                        .disabled(!snapshot.canSave || editing)
                        .accessibilityLabel(RulerStrings.localized("measure_copy_description"))
                    }

                    if snapshot.mode == .area && snapshot.areaClosed {
                        Text(RulerStrings.localized("measure_area_closed_detail"))
                            .font(.caption)
                            .foregroundStyle(RulerColors.muted)
                    } else if hasPreview && snapshot.isReady && !editing {
                        Text(RulerStrings.formatted("measure_with_next_point", preview.formatted(unit: unit, angleUnit: angleUnit)))
                            .font(.caption)
                            .monospacedDigit()
                            .foregroundStyle(RulerColors.muted)
                    }

                    if snapshot.mode == .area && snapshot.points.count >= 3 {
                        Text(
                            RulerStrings.formatted(
                                snapshot.areaClosed ? "measure_perimeter" : "measure_perimeter_placed",
                                UnitsKt.formatDistance(meters: snapshot.perimeter, unit: unit, decimals: 2)
                            )
                        )
                        .font(.caption)
                        .monospacedDigit()
                        .foregroundStyle(RulerColors.muted)
                    } else if snapshot.mode == .path && snapshot.points.count >= 2 {
                        Text(RulerStrings.pluralStringArg("measure_segment_count", count: snapshot.points.count - 1))
                            .font(.caption)
                            .monospacedDigit()
                            .foregroundStyle(RulerColors.muted)
                    } else if snapshot.mode == .angle {
                        Text(RulerStrings.localized("measure_angle_vertex_hint"))
                            .font(.caption)
                            .foregroundStyle(RulerColors.muted)
                    }

                    ForEach(snapshot.segments, id: \.startIndex) { segment in
                        Text(
                            RulerStrings.formatted(
                                "measure_segment_row",
                                "\(segment.startIndex + 1)",
                                "\(segment.endIndex + 1)",
                                UnitsKt.formatDistance(meters: segment.length, unit: unit, decimals: 2)
                            )
                        )
                        .font(.caption)
                        .monospacedDigit()
                        .foregroundStyle(RulerColors.muted)
                    }

                    if !snapshot.points.isEmpty {
                        WrappingFlowLayout(spacing: 6) {
                            Text(RulerStrings.localized("measure_move_point_label"))
                                .font(.caption)
                                .foregroundStyle(RulerColors.muted)
                            ForEach(snapshot.points.indices, id: \.self) { index in
                                let isSelected = selectedPoint == index
                                Button {
                                    onSelectPoint(index)
                                } label: {
                                    Text("\(index + 1)")
                                        .font(.caption.weight(.semibold))
                                        .monospacedDigit()
                                        .foregroundStyle(isSelected ? RulerColors.ink : RulerColors.onSurface)
                                        .padding(.horizontal, 12)
                                        .padding(.vertical, 6)
                                        .background(
                                            Capsule().fill(isSelected ? RulerColors.lime : RulerColors.surfaceContainer)
                                        )
                                }
                                .accessibilityLabel(RulerStrings.formatted("measure_move_point_description", "\(index + 1)"))
                            }
                        }
                    }
                }
                ViewThatFits(in: .vertical) {
                    detailsContent
                    ScrollView {
                        detailsContent
                    }
                    .frame(maxHeight: detailsMaxHeight)
                }
            }
        }
        .padding(.horizontal, 14)
        .padding(.vertical, 10)
        // High-opacity AR HUD surface avoids optical refraction ghosting behind card edges.
        .background(
            RoundedRectangle(cornerRadius: 24, style: .continuous)
                .fill(RulerColors.panel.opacity(0.94))
                .overlay(
                    RoundedRectangle(cornerRadius: 24, style: .continuous)
                        .strokeBorder(RulerColors.outline.opacity(0.45), lineWidth: 1)
                )
        )
    }
}

private struct ModeSelectorView: View {
    let mode: MeasurementMode
    let onSelect: (MeasurementMode) -> Void
    @Environment(\.dynamicTypeSize) private var dynamicTypeSize

    var body: some View {
        let wrapRows = dynamicTypeSize.isAccessibilitySize
        let columns = Array(
            repeating: GridItem(.flexible(), spacing: 4),
            count: wrapRows ? 2 : 4
        )
        LazyVGrid(columns: columns, spacing: 4) {
            ForEach(MeasurementMode.allCases, id: \.self) { candidate in
                let selected = candidate == mode
                Button {
                    onSelect(candidate)
                } label: {
                    Text(RulerStrings.modeLabel(candidate))
                        .font(.caption.weight(.semibold))
                        .foregroundStyle(selected ? RulerColors.lime : RulerColors.muted)
                        .lineLimit(wrapRows ? 2 : 1)
                        .minimumScaleFactor(0.8)
                        .frame(maxWidth: .infinity, minHeight: 40)
                        .background(
                            Capsule().fill(selected ? RulerColors.lime.opacity(0.22) : .clear)
                        )
                }
                .buttonStyle(.plain)
            }
        }
        .padding(4)
        .background(
            RoundedRectangle(cornerRadius: 22, style: .continuous)
                .fill(RulerColors.surfaceContainer)
        )
    }
}

struct WrappingFlowLayout: Layout {
    var spacing: CGFloat = 8

    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize {
        let maxWidth = proposal.width ?? .infinity
        var rowWidth: CGFloat = 0
        var rowHeight: CGFloat = 0
        var totalHeight: CGFloat = 0
        var usedWidth: CGFloat = 0

        for subview in subviews {
            let size = subview.sizeThatFits(.unspecified)
            if rowWidth > 0 && rowWidth + spacing + size.width > maxWidth {
                totalHeight += rowHeight + spacing
                usedWidth = max(usedWidth, rowWidth)
                rowWidth = size.width
                rowHeight = size.height
            } else {
                rowWidth = rowWidth == 0 ? size.width : rowWidth + spacing + size.width
                rowHeight = max(rowHeight, size.height)
            }
        }
        usedWidth = max(usedWidth, rowWidth)
        totalHeight += rowHeight
        return CGSize(width: proposal.width ?? usedWidth, height: totalHeight)
    }

    func placeSubviews(in bounds: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) {
        var x = bounds.minX
        var y = bounds.minY
        var rowHeight: CGFloat = 0

        for subview in subviews {
            let size = subview.sizeThatFits(.unspecified)
            if x > bounds.minX && x + size.width > bounds.maxX {
                x = bounds.minX
                y += rowHeight + spacing
                rowHeight = 0
            }
            subview.place(at: CGPoint(x: x, y: y), anchor: .topLeading, proposal: ProposedViewSize(size))
            x += size.width + spacing
            rowHeight = max(rowHeight, size.height)
        }
    }
}

private struct CaptureRowView: View {
    let snapshot: MeasurementSnapshot
    let canAdd: Bool
    let editing: Bool
    let onAdd: () -> Void
    let onUndo: () -> Void
    let onClear: () -> Void

    var body: some View {
        let hasPoints = !snapshot.points.isEmpty
        let undoLabel: String.LocalizationValue = (snapshot.mode == .area && snapshot.areaClosed)
            ? "measure_reopen_area" : "measure_undo_description"
        let addLabel: String.LocalizationValue = {
            if editing { return "measure_move_to_target" }
            if snapshot.mode == .area && snapshot.areaClosed { return "measure_new_area_at_target" }
            return "measure_place_at_target"
        }()

        HStack {
            Spacer()
            VStack(spacing: 4) {
                Button(action: onUndo) {
                    Image(systemName: "arrow.uturn.backward")
                        .font(.body.weight(.semibold))
                        .foregroundStyle(hasPoints ? RulerColors.onSurface : RulerColors.muted.opacity(0.4))
                        .frame(width: 48, height: 48)
                }
                .disabled(!hasPoints)
                .plainGlassPill(interactive: hasPoints, fallbackFill: RulerColors.panel)
                .accessibilityLabel(RulerStrings.localized(undoLabel))

                Text(RulerStrings.localized("measure_undo"))
                    .font(.caption2)
                    .foregroundStyle(RulerColors.muted)
            }

            Spacer()

            Button(action: onAdd) {
                ZStack {
                    Circle()
                        .stroke(canAdd ? RulerColors.lime : RulerColors.muted.opacity(0.4), lineWidth: 2)
                        .frame(width: 64, height: 64)
                    Circle()
                        .fill(canAdd ? RulerColors.lime : RulerColors.surfaceContainer)
                        .frame(width: 54, height: 54)
                    if editing {
                        Text(RulerStrings.localized("measure_move"))
                            .font(.subheadline.weight(.semibold))
                            .foregroundStyle(canAdd ? RulerColors.ink : RulerColors.muted)
                    } else {
                        Image(systemName: "plus")
                            .font(.title2.weight(.semibold))
                            .foregroundStyle(canAdd ? RulerColors.ink : RulerColors.muted)
                    }
                }
            }
            .disabled(!canAdd)
            .accessibilityLabel(RulerStrings.localized(addLabel))

            Spacer()

            VStack(spacing: 4) {
                Button(action: onClear) {
                    Image(systemName: "xmark")
                        .font(.body.weight(.semibold))
                        .foregroundStyle(hasPoints ? RulerColors.onSurface : RulerColors.muted.opacity(0.4))
                        .frame(width: 48, height: 48)
                }
                .disabled(!hasPoints)
                .plainGlassPill(interactive: hasPoints, fallbackFill: RulerColors.panel)
                .accessibilityLabel(RulerStrings.localized("measure_clear_description"))

                Text(RulerStrings.localized("measure_clear"))
                    .font(.caption2)
                    .foregroundStyle(RulerColors.muted)
            }
            Spacer()
        }
        .padding(.vertical, 8)
    }
}
