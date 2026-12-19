import SwiftUI
import SpeedometerCore
import UIKit

struct StatsSheetView: View {
    private static let resetHaptic = UIImpactFeedbackGenerator(style: .medium)

    let store: SpeedStore
    var onHistory: (() -> Void)? = nil
    var onSettings: (() -> Void)? = nil
    @Environment(\.speedPalette) private var palette
    @Environment(\.dismiss) private var dismiss

    private var state: SpeedState { store.state }
    private var unit: SpeedUnit { state.settings.unit }

    private var tripBadge: (label: String, color: Color, dot: Bool) {
        switch state.trip.status {
        case .recording:
            if state.autoPaused {
                return (L10n.string("stats_badge_paused", default: "Paused"), palette.amber, false)
            }
            return (L10n.string("stats_badge_recording", default: "Rec"), palette.red, true)
        case .paused:
            return (L10n.string("stats_badge_paused", default: "Paused"), palette.amber, false)
        case .idle:
            if state.settings.autoTrip {
                return (L10n.string("stats_badge_auto", default: "Auto"), palette.teal, false)
            }
            return (L10n.string("stats_badge_off", default: "Off"), palette.muted, false)
        }
    }

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(spacing: 16) {
                    statusHeader

                    sparklineCard

                    LazyVGrid(columns: [GridItem(.flexible()), GridItem(.flexible())], spacing: 12) {
                        statTile(
                            title: L10n.string("stats_max", default: "Max"),
                            value: state.tripStats.maxMps > 0
                                ? "\(unit.display(state.tripStats.maxMps)) \(SpeedFormatting.unitSymbol(unit))"
                                : SpeedFormatting.blank,
                            hint: L10n.string("stats_max_hold", default: "Max · hold")
                        )
                        .onLongPressGesture {
                            Self.resetHaptic.impactOccurred()
                            store.resetMax()
                        }

                        statTile(
                            title: L10n.string("stats_average", default: "Average"),
                            value: state.tripStats.avgMps.map { "\(unit.display($0)) \(SpeedFormatting.unitSymbol(unit))" }
                                ?? SpeedFormatting.blank
                        )

                        statTile(
                            title: L10n.string("stats_distance", default: "Distance"),
                            value: SpeedFormatting.distance(state.tripStats.distanceM, unit: unit.distanceUnit)
                        )

                        statTile(
                            title: L10n.string("stats_moving_time", default: "Moving time"),
                            value: SpeedFormatting.duration(state.tripStats.movingMs)
                        )

                        statTile(
                            title: L10n.string("stats_altitude", default: "Altitude"),
                            value: state.altitudeM.map { SpeedFormatting.altitude($0, unit: unit.altitudeUnit) }
                                ?? SpeedFormatting.blank
                        )

                        statTile(
                            title: L10n.string("stats_heading", default: "Heading"),
                            value: state.headingDeg.map { SpeedFormatting.heading($0) }
                                ?? SpeedFormatting.blank,
                            valueColor: state.headingStale ? palette.dim : nil
                        )
                    }

                    statTile(
                        title: L10n.string("stats_odometer", default: "Odometer · never resets"),
                        value: SpeedFormatting.distance(state.odometerM, unit: unit.distanceUnit)
                    )

                    Toggle(isOn: Binding(
                        get: { store.prefs.speedOnly },
                        set: { store.prefs.speedOnly = $0 }
                    )) {
                        VStack(alignment: .leading, spacing: 2) {
                            Text(L10n.string("stats_speed_only", default: "Speed only"))
                                .font(.body.weight(.medium))
                                .foregroundStyle(palette.ink)
                            Text(L10n.string("stats_speed_only_summary", default: "Hide everything but the number"))
                                .font(.caption)
                                .foregroundStyle(palette.muted)
                        }
                    }
                    .tint(palette.amber)
                    .padding(14)
                    .background(palette.surface1, in: RoundedRectangle(cornerRadius: 16, style: .continuous))
                }
                .padding(16)
            }
            .background(palette.sheet)
            .navigationTitle(L10n.string("stats_title", default: "This trip"))
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                if onHistory != nil || onSettings != nil {
                    ToolbarItemGroup(placement: .topBarLeading) {
                        if let onHistory {
                            Button {
                                dismiss()
                                onHistory()
                            } label: {
                                Image(systemName: "clock.arrow.circlepath")
                                    .foregroundStyle(palette.ink)
                            }
                            .accessibilityLabel(L10n.string("stats_history", default: "History"))
                        }
                        if let onSettings {
                            Button {
                                dismiss()
                                onSettings()
                            } label: {
                                Image(systemName: "gearshape")
                                    .foregroundStyle(palette.ink)
                            }
                            .accessibilityLabel(L10n.string("stats_settings", default: "Settings"))
                        }
                    }
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button(L10n.string("action_done", default: "Done")) { dismiss() }
                        .foregroundStyle(palette.amber)
                }
            }
        }
        .preferredColorScheme(.dark)
    }

    private var statusHeader: some View {
        let badge = tripBadge
        return HStack(spacing: 8) {
            HStack(spacing: 6) {
                if badge.dot {
                    Circle()
                        .fill(badge.color)
                        .frame(width: 7, height: 7)
                }
                Text(badge.label.uppercased())
                    .font(.caption2.weight(.bold))
                    .tracking(0.6)
                    .foregroundStyle(badge.color)
            }
            .padding(.horizontal, 10)
            .padding(.vertical, 5)
            .background(badge.color.opacity(0.14), in: Capsule())

            if state.trip.status != .idle {
                Text(SpeedFormatting.duration(state.tripStats.elapsedMs))
                    .font(.subheadline.weight(.semibold).monospacedDigit())
                    .foregroundStyle(palette.muted)
            }

            Spacer()
        }
    }

    private var sparklineCard: some View {
        let points = state.recent.points
        let recentPeak = state.recent.peakMps
        let peak = max(recentPeak, state.settings.limitMps ?? 0.0, 10.0)
        return VStack(alignment: .leading, spacing: 8) {
            HStack(spacing: 8) {
                Text(L10n.string("stats_last_90s", default: "Last 90 seconds"))
                    .font(.caption.weight(.semibold))
                    .foregroundStyle(palette.muted)
                if let limit = state.settings.limitInUnit {
                    Text("·")
                        .font(.caption)
                        .foregroundStyle(palette.dim)
                    Text(L10n.format("stats_limit", default: "limit %@", "\(limit) \(SpeedFormatting.unitSymbol(unit))"))
                        .font(.caption.weight(.medium).monospacedDigit())
                        .foregroundStyle(palette.red.opacity(0.85))
                }
                Spacer()
                Text("\(unit.display(recentPeak)) \(SpeedFormatting.unitSymbol(unit))")
                    .font(.caption.weight(.semibold).monospacedDigit())
                    .foregroundStyle(palette.amber)
            }

            Canvas { context, size in
                guard points.count >= 2,
                      let first = points.first,
                      let last = points.last else { return }
                let span = max(Double(last.offsetMs - first.offsetMs), 1_000.0)
                var line = Path()
                var area = Path()
                for (idx, p) in points.enumerated() {
                    let x = CGFloat(Double(p.offsetMs - first.offsetMs) / span) * size.width
                    let y = size.height - CGFloat(min(1.0, p.maxMps / peak)) * (size.height - 8) - 4
                    if idx == 0 {
                        line.move(to: CGPoint(x: x, y: y))
                        area.move(to: CGPoint(x: x, y: size.height))
                        area.addLine(to: CGPoint(x: x, y: y))
                    } else {
                        line.addLine(to: CGPoint(x: x, y: y))
                        area.addLine(to: CGPoint(x: x, y: y))
                    }
                }
                area.addLine(to: CGPoint(x: size.width, y: size.height))
                area.closeSubpath()
                context.fill(area, with: .color(palette.amber.opacity(0.18)))
                context.stroke(line, with: .color(palette.amber), style: StrokeStyle(lineWidth: 2, lineCap: .round, lineJoin: .round))

                if let limit = state.settings.limitMps, limit > 0, limit <= peak {
                    let ly = size.height - CGFloat(limit / peak) * (size.height - 8) - 4
                    var lp = Path()
                    lp.move(to: CGPoint(x: 0, y: ly))
                    lp.addLine(to: CGPoint(x: size.width, y: ly))
                    context.stroke(lp, with: .color(palette.red.opacity(0.75)), style: StrokeStyle(lineWidth: 1, dash: [4, 4]))
                }
            }
            .frame(height: 84)
        }
        .padding(14)
        .background(palette.surface1, in: RoundedRectangle(cornerRadius: 16, style: .continuous))
    }

    private func statTile(title: String, value: String, hint: String? = nil, valueColor: Color? = nil) -> some View {
        VStack(alignment: .leading, spacing: 6) {
            Text(title.uppercased())
                .font(.caption2.weight(.semibold))
                .tracking(0.6)
                .foregroundStyle(palette.muted)
            Text(value)
                .font(.title3.weight(.semibold).monospacedDigit())
                .foregroundStyle(valueColor ?? palette.ink)
                .minimumScaleFactor(0.7)
                .lineLimit(1)
            if let hint {
                Text(hint)
                    .font(.caption2)
                    .foregroundStyle(palette.dim)
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .padding(14)
        .background(palette.surface1, in: RoundedRectangle(cornerRadius: 16, style: .continuous))
    }
}
