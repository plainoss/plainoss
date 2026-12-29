import SwiftUI
import ArRulerCore

public struct CaptureRowView: View {
    public let snapshot: MeasurementSnapshot
    public let canPlace: Bool
    public let isPractice: Bool
    public let editing: Bool
    public let onAdd: () -> Void
    public let onUndo: () -> Void
    public let onClear: () -> Void

    public init(
        snapshot: MeasurementSnapshot,
        canPlace: Bool,
        isPractice: Bool,
        editing: Bool,
        onAdd: @escaping () -> Void,
        onUndo: @escaping () -> Void,
        onClear: @escaping () -> Void
    ) {
        self.snapshot = snapshot
        self.canPlace = canPlace
        self.isPractice = isPractice
        self.editing = editing
        self.onAdd = onAdd
        self.onUndo = onUndo
        self.onClear = onClear
    }

    private var hasPoints: Bool { !snapshot.points.isEmpty }

    public var body: some View {
        HStack(spacing: 16) {
            Button(action: onUndo) {
                VStack(spacing: 2) {
                    Image(systemName: "arrow.uturn.backward")
                        .font(.system(size: 18, weight: .semibold))
                    Text(
                        snapshot.mode == .area && snapshot.areaClosed
                            ? L10n.string("measure_reopen", default: "Reopen")
                            : L10n.string("measure_undo", default: "Undo")
                    )
                        .font(.caption2.weight(.medium))
                        .lineLimit(1)
                        .minimumScaleFactor(0.75)
                }
                .padding(.horizontal, 6)
                .frame(minWidth: 68, minHeight: 56)
                .foregroundStyle(hasPoints ? RulerTheme.onSurface : RulerTheme.muted.opacity(0.35))
                .rulerGlassSurface(cornerRadius: 18)
            }
            .disabled(!hasPoints)
            .accessibilityLabel(
                snapshot.mode == .area && snapshot.areaClosed
                    ? L10n.string("measure_reopen_area", default: "Reopen area")
                    : L10n.string("measure_undo_description", default: "Undo last point")
            )
            .accessibilityIdentifier("capture.undoButton")

            Button(action: onAdd) {
                HStack(spacing: 8) {
                    Image(systemName: editing ? "mappin.and.ellipse" : "plus")
                        .font(.system(size: 24, weight: .bold))
                    if editing {
                        Text(L10n.string("measure_move", default: "Move"))
                            .font(.headline.weight(.semibold))
                    }
                }
                .frame(maxWidth: .infinity, minHeight: 62)
                .foregroundStyle(canPlace ? RulerTheme.ink : RulerTheme.muted.opacity(0.5))
                .background(
                    canPlace ? RulerTheme.lime : RulerTheme.surfaceContainer,
                    in: Capsule()
                )
            }
            .disabled(!canPlace)
            .accessibilityIdentifier("capture.addButton")
            .accessibilityLabel({
                if editing {
                    return L10n.string("measure_move_to_target", default: "Move selected point to target")
                }
                if snapshot.mode == .area && snapshot.areaClosed {
                    return L10n.string("measure_new_area_at_target", default: "Start a new area at target")
                }
                if isPractice {
                    return L10n.string("dev_practice_place_at_target", default: "Place practice point at target")
                }
                return L10n.string("measure_place_at_target", default: "Place point at target")
            }())

            Button(action: onClear) {
                VStack(spacing: 2) {
                    Image(systemName: "trash")
                        .font(.system(size: 18, weight: .semibold))
                    Text(L10n.string("measure_clear", default: "Clear"))
                        .font(.caption2.weight(.medium))
                        .lineLimit(1)
                        .minimumScaleFactor(0.75)
                }
                .padding(.horizontal, 6)
                .frame(minWidth: 68, minHeight: 56)
                .foregroundStyle(hasPoints ? RulerTheme.onSurface : RulerTheme.muted.opacity(0.35))
                .rulerGlassSurface(cornerRadius: 18)
            }
            .disabled(!hasPoints)
            .accessibilityLabel(L10n.string("measure_clear_description", default: "Clear measurement"))
            .accessibilityIdentifier("capture.clearButton")
        }
        .padding(.bottom, 6)
    }
}
