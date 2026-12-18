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
                    Text(L10n.string("measure_undo", default: "Undo"))
                        .font(.caption2.weight(.medium))
                }
                .frame(width: 68, height: 56)
                .foregroundStyle(hasPoints ? RulerTheme.onSurface : RulerTheme.muted.opacity(0.35))
                .rulerGlassSurface(cornerRadius: 18)
            }
            .disabled(!hasPoints)
            .accessibilityLabel(L10n.string("measure_undo", default: "Undo"))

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
            .accessibilityLabel(editing
                ? L10n.string("measure_move", default: "Move point")
                : L10n.string("measure_place_at_target", default: "Place point at target"))

            Button(action: onClear) {
                VStack(spacing: 2) {
                    Image(systemName: "trash")
                        .font(.system(size: 18, weight: .semibold))
                    Text(L10n.string("measure_clear", default: "Clear"))
                        .font(.caption2.weight(.medium))
                }
                .frame(width: 68, height: 56)
                .foregroundStyle(hasPoints ? RulerTheme.onSurface : RulerTheme.muted.opacity(0.35))
                .rulerGlassSurface(cornerRadius: 18)
            }
            .disabled(!hasPoints)
            .accessibilityLabel(L10n.string("measure_clear", default: "Clear"))
        }
        .padding(.bottom, 6)
    }
}
