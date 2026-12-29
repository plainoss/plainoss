import SwiftUI
import ArRulerCore
import PlainOssUI

public struct MetricCardView: View {
    public let snapshot: MeasurementSnapshot
    public let preview: MeasurementSnapshot
    public let unit: DistanceUnit
    public let angleUnit: AngleUnit
    public let hasPreview: Bool
    public let tracking: Bool
    public let editing: Bool
    public let notice: String?
    public let selectedPoint: Int?
    public let isPractice: Bool
    public let expanded: Bool
    public let guidance: String?
    public let detailsMaxHeight: CGFloat
    public let onToggleExpanded: () -> Void
    public let onModeChange: (MeasurementMode) -> Void
    public let onCopy: () -> Void
    public let onSave: () -> Void
    public let onCloseArea: () -> Void
    public let onSelectPoint: (Int) -> Void
    public let onCancelMove: () -> Void

    @ScaledMetric(relativeTo: .title2) private var valueFontSize: CGFloat = 26

    public init(
        snapshot: MeasurementSnapshot,
        preview: MeasurementSnapshot,
        unit: DistanceUnit,
        angleUnit: AngleUnit,
        hasPreview: Bool,
        tracking: Bool,
        editing: Bool,
        notice: String?,
        selectedPoint: Int?,
        isPractice: Bool,
        expanded: Bool,
        guidance: String?,
        detailsMaxHeight: CGFloat = 260,
        onToggleExpanded: @escaping () -> Void,
        onModeChange: @escaping (MeasurementMode) -> Void,
        onCopy: @escaping () -> Void,
        onSave: @escaping () -> Void,
        onCloseArea: @escaping () -> Void,
        onSelectPoint: @escaping (Int) -> Void,
        onCancelMove: @escaping () -> Void
    ) {
        self.snapshot = snapshot
        self.preview = preview
        self.unit = unit
        self.angleUnit = angleUnit
        self.hasPreview = hasPreview
        self.tracking = tracking
        self.editing = editing
        self.notice = notice
        self.selectedPoint = selectedPoint
        self.isPractice = isPractice
        self.expanded = expanded
        self.guidance = guidance
        self.detailsMaxHeight = detailsMaxHeight
        self.onToggleExpanded = onToggleExpanded
        self.onModeChange = onModeChange
        self.onCopy = onCopy
        self.onSave = onSave
        self.onCloseArea = onCloseArea
        self.onSelectPoint = onSelectPoint
        self.onCancelMove = onCancelMove
    }

    private var drawingArea: Bool { snapshot.mode == .area && !snapshot.areaClosed }
    private var drawingDistance: Bool { snapshot.mode == .distance && snapshot.points.count % 2 == 1 }
    private var showPreview: Bool { hasPreview && (!snapshot.isReady || editing || drawingArea || drawingDistance) }

    private var headingText: String {
        let modeLabel = RulerViewModel.modeLocalizedName(snapshot.mode)
        let base: String
        if showPreview {
            base = L10n.format("measure_header_preview", default: "%@ · preview", modeLabel)
        } else if snapshot.mode == .area && snapshot.areaClosed {
            base = L10n.string("measure_header_area_closed", default: "Area · closed")
        } else if drawingArea {
            base = L10n.string("measure_header_area_drawing", default: "Area · drawing")
        } else if snapshot.mode == .path {
            base = L10n.string("measure_header_path_total", default: "Path · total")
        } else {
            base = modeLabel
        }
        return expanded
            ? L10n.format("measure_header_expanded", default: "%@ · Hide details ▴", base)
            : L10n.format("measure_header_collapsed", default: "%@ · Details ▾", base)
    }

    private var valueText: String {
        if snapshot.mode == .distance && showPreview {
            return formatDistance(preview.value, unit: unit)
        }
        if snapshot.mode == .distance && snapshot.segments.count > 1 {
            let count = snapshot.segments.count
            return L10n.plural("measure_distance_count", count: count, default: "\(count) distances", "\(count)")
        }
        return (showPreview ? preview : snapshot).formatted(unit: unit, angleUnit: angleUnit)
    }

    private var hintText: String? {
        if let notice { return notice }
        if editing {
            if isPractice, let sel = selectedPoint {
                return L10n.format("dev_practice_move", default: "Tap to move point %@", "\(sel + 1)")
            }
            return L10n.string("measure_hint_move", default: "Aim at the new position and tap Move.")
        }
        if drawingArea {
            return snapshot.canCloseArea
                ? L10n.string("measure_hint_close_area", default: "Tap point 1 or Close area to preview total")
                : L10n.string("measure_hint_area_min", default: "Place at least 3 points to close an area")
        }
        return guidance
    }

    public var body: some View {
        VStack(alignment: .leading, spacing: 6) {
            HStack(spacing: 12) {
                Button(action: onToggleExpanded) {
                    VStack(alignment: .leading, spacing: 2) {
                        Text(headingText)
                            .font(.caption)
                            .foregroundStyle(RulerTheme.muted)
                            .lineLimit(2)
                            .minimumScaleFactor(0.85)
                            .fixedSize(horizontal: false, vertical: true)
                            .accessibilityIdentifier("metric.heading")
                        ScrollView(.horizontal, showsIndicators: false) {
                            Text(valueText)
                                .font(.system(size: min(valueFontSize, 42), weight: .medium, design: .rounded).monospacedDigit())
                                .foregroundStyle(tracking ? RulerTheme.lime : RulerTheme.muted)
                                .lineLimit(1)
                                .minimumScaleFactor(0.75)
                                .accessibilityIdentifier("metric.value")
                        }
                    }
                    .frame(maxWidth: .infinity, minHeight: 50, alignment: .leading)
                    .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .accessibilityLabel("\(headingText), \(valueText)")
                .accessibilityHint(expanded
                    ? L10n.string("measure_details_collapse", default: "Collapse measurement details")
                    : L10n.string("measure_details_expand", default: "Expand measurement details"))
                .accessibilityIdentifier("metric.detailsToggle")

                let actionEnabled = (drawingArea ? snapshot.canCloseArea : snapshot.canSave) && tracking && !editing
                Button(action: drawingArea ? onCloseArea : onSave) {
                    Text(drawingArea
                        ? L10n.string("measure_close_area", default: "Close area")
                        : L10n.string("measure_save", default: "Save"))
                        .font(.subheadline.weight(.semibold))
                        .padding(.horizontal, 16)
                        .padding(.vertical, 10)
                        .foregroundStyle(actionEnabled ? RulerTheme.ink : RulerTheme.muted.opacity(0.5))
                        .background(
                            actionEnabled ? RulerTheme.lime : RulerTheme.surfaceContainer,
                            in: Capsule()
                        )
                }
                .disabled(!actionEnabled)
                .frame(minHeight: 44)
                .accessibilityIdentifier("metric.primaryAction")
            }

            if hintText != nil || editing {
                HStack(spacing: 8) {
                    if let hintText {
                        Text(hintText)
                            .font(.caption)
                            .foregroundStyle(RulerTheme.muted)
                            .frame(maxWidth: .infinity, alignment: .leading)
                            .accessibilityIdentifier("metric.hint")
                    }
                    if editing {
                        Button(L10n.string("common_cancel", default: "Cancel"), action: onCancelMove)
                            .font(.caption.weight(.semibold))
                            .foregroundStyle(RulerTheme.lime)
                            .plainMinTouchTarget(44)
                            .accessibilityIdentifier("metric.cancelMove")
                    }
                }
            }

            ModeSelectorView(mode: snapshot.mode, onSelect: onModeChange)
                .padding(.top, 2)

            if expanded {
                Divider().overlay(RulerTheme.muted.opacity(0.2)).padding(.vertical, 2)
                ScrollView {
                    VStack(alignment: .leading, spacing: 8) {
                        HStack {
                            let ptCount = snapshot.points.count
                            Text(L10n.plural("measure_point_count", count: ptCount, default: "\(ptCount) points", "\(ptCount)"))
                                .font(.caption)
                                .foregroundStyle(RulerTheme.muted)
                            Spacer()
                            let copyEnabled = snapshot.canSave && !editing
                            Button(action: onCopy) {
                                Label(L10n.string("common_copy", default: "Copy"), systemImage: "doc.on.doc")
                                    .font(.caption.weight(.semibold))
                            }
                            .foregroundStyle(copyEnabled ? RulerTheme.lime : RulerTheme.muted.opacity(0.35))
                            .plainMinTouchTarget(44)
                            .disabled(!copyEnabled)
                            .accessibilityLabel(L10n.string("measure_copy_description", default: "Copy measurement"))
                            .accessibilityIdentifier("metric.copyButton")
                        }

                        if snapshot.mode == .area && snapshot.areaClosed {
                            Text(L10n.string("measure_area_closed_detail", default: "Area closed · tap + to start another"))
                                .font(.caption)
                                .foregroundStyle(RulerTheme.muted)
                        } else if hasPreview && snapshot.isReady && !editing {
                            Text(L10n.format("measure_with_next_point", default: "With next point: %@", preview.formatted(unit: unit, angleUnit: angleUnit)))
                                .font(.caption)
                                .foregroundStyle(RulerTheme.muted)
                        }

                        if snapshot.mode == .area && snapshot.points.count >= 3 {
                            Text(L10n.format(
                                snapshot.areaClosed ? "measure_perimeter" : "measure_perimeter_placed",
                                default: "Perimeter: %@",
                                formatDistance(snapshot.perimeter, unit: unit)
                            ))
                            .font(.caption)
                            .foregroundStyle(RulerTheme.muted)
                        } else if snapshot.mode == .path && snapshot.points.count >= 2 {
                            let segCount = snapshot.points.count - 1
                            Text(L10n.plural("measure_segment_count", count: segCount, default: "\(segCount) segments", "\(segCount)"))
                                .font(.caption)
                                .foregroundStyle(RulerTheme.muted)
                        } else if snapshot.mode == .angle {
                            Text(L10n.string("measure_angle_vertex_hint", default: "The second point is the vertex."))
                                .font(.caption)
                                .foregroundStyle(RulerTheme.muted)
                        }

                        ForEach(Array(snapshot.segments.enumerated()), id: \.offset) { _, seg in
                            Text(L10n.format(
                                "measure_segment_row",
                                default: "%@–%@: %@",
                                "\(seg.startIndex + 1)",
                                "\(seg.endIndex + 1)",
                                formatDistance(seg.length, unit: unit)
                            ))
                            .font(.caption.monospacedDigit())
                            .foregroundStyle(RulerTheme.muted)
                        }

                        if !snapshot.points.isEmpty {
                            HStack(spacing: 8) {
                                Text(L10n.string("measure_move_point_label", default: "Move point"))
                                    .font(.caption)
                                    .foregroundStyle(RulerTheme.muted)
                                ScrollView(.horizontal, showsIndicators: false) {
                                    HStack(spacing: 6) {
                                        ForEach(snapshot.points.indices, id: \.self) { index in
                                            let isSelected = selectedPoint == index
                                            Button {
                                                onSelectPoint(index)
                                            } label: {
                                                Text("\(index + 1)")
                                                    .font(.caption.weight(.semibold))
                                                    .frame(minWidth: 36, minHeight: 36)
                                                    .foregroundStyle(isSelected ? RulerTheme.ink : RulerTheme.onSurface)
                                                    .background(
                                                        isSelected ? RulerTheme.lime : RulerTheme.surfaceContainer,
                                                        in: RoundedRectangle(cornerRadius: 8)
                                                    )
                                                    .plainMinTouchTarget(44)
                                            }
                                            .accessibilityLabel(L10n.format("measure_move_point_description", default: "Move point %@", "\(index + 1)"))
                                            .accessibilityIdentifier("metric.movePoint.\(index)")
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                .frame(maxHeight: detailsMaxHeight)
            }
        }
        .padding(.horizontal, 14)
        .padding(.vertical, 10)
        .rulerGlassSurface(cornerRadius: 24)
    }
}

public struct ModeSelectorView: View {
    public let mode: MeasurementMode
    public let onSelect: (MeasurementMode) -> Void

    public init(mode: MeasurementMode, onSelect: @escaping (MeasurementMode) -> Void) {
        self.mode = mode
        self.onSelect = onSelect
    }

    @ViewBuilder
    private func modeButton(_ candidate: MeasurementMode, fixedLabel: Bool) -> some View {
        let selected = candidate == mode
        Button {
            onSelect(candidate)
        } label: {
            Text(RulerViewModel.modeLocalizedName(candidate))
                .font(.caption.weight(.semibold))
                .lineLimit(1)
                .minimumScaleFactor(0.8)
                .modifier(FixedHorizontalTextModifier(enabled: fixedLabel))
                .padding(.horizontal, 6)
                .frame(maxWidth: .infinity, minHeight: 44)
                .foregroundStyle(selected ? RulerTheme.lime : RulerTheme.muted)
                .background(
                    selected ? RulerTheme.lime.opacity(0.2) : Color.clear,
                    in: Capsule()
                )
                .contentShape(Capsule())
        }
        .buttonStyle(.plain)
        .accessibilityAddTraits(selected ? .isSelected : [])
        .accessibilityIdentifier("metric.mode.\(candidate.rawValue)")
    }

    public var body: some View {
        ViewThatFits(in: .horizontal) {
            HStack(spacing: 4) {
                ForEach(MeasurementMode.allCases) { candidate in
                    modeButton(candidate, fixedLabel: true)
                }
            }

            VStack(spacing: 4) {
                HStack(spacing: 4) {
                    modeButton(.distance, fixedLabel: false)
                    modeButton(.path, fixedLabel: false)
                }
                HStack(spacing: 4) {
                    modeButton(.area, fixedLabel: false)
                    modeButton(.angle, fixedLabel: false)
                }
            }
        }
        .padding(4)
        .background(RulerTheme.surfaceContainer.opacity(0.6), in: RoundedRectangle(cornerRadius: 22, style: .continuous))
    }
}

private struct FixedHorizontalTextModifier: ViewModifier {
    let enabled: Bool
    func body(content: Content) -> some View {
        if enabled {
            content.fixedSize(horizontal: true, vertical: false)
        } else {
            content
        }
    }
}
