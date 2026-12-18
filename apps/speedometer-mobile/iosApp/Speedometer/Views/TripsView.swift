import SwiftUI
import SpeedometerCore

struct TripSummarySheetView: View {
    let summary: TripSummary
    let unit: SpeedUnit
    let showSaveActions: Bool
    let onSave: () -> Void
    let onDiscard: () -> Void

    @Environment(\.speedPalette) private var palette
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(spacing: 16) {
                    Text(SpeedFormatting.shortDateTime(summary.startEpochMs))
                        .font(.subheadline)
                        .foregroundStyle(palette.muted)
                        .frame(maxWidth: .infinity, alignment: .leading)

                    TripSpeedChart(summary: summary, unit: unit)
                        .frame(height: 190)
                        .padding(14)
                        .background(palette.surface1, in: RoundedRectangle(cornerRadius: 18, style: .continuous))

                    LazyVGrid(columns: [GridItem(.flexible()), GridItem(.flexible())], spacing: 12) {
                        tile(L10n.string("stats_distance", default: "Distance"),
                             SpeedFormatting.distance(summary.distanceM, unit: unit.distanceUnit))
                        tile(L10n.string("summary_duration", default: "Duration"),
                             SpeedFormatting.duration(summary.durationMs))
                        tile(L10n.string("stats_moving_time", default: "Moving time"),
                             SpeedFormatting.duration(summary.movingMs))
                        tile(L10n.string("stats_average", default: "Average"),
                             summary.avgMps.map { "\(unit.display($0)) \(SpeedFormatting.unitSymbol(unit))" } ?? SpeedFormatting.blank)
                        tile(L10n.string("stats_max", default: "Max"),
                             "\(unit.display(summary.maxMps)) \(SpeedFormatting.unitSymbol(unit))")
                        if summary.overLimitMs > 0 {
                            tile(L10n.string("chart_legend_over", default: "Over the limit"),
                                 SpeedFormatting.duration(summary.overLimitMs),
                                 valueColor: palette.red)
                        }
                    }

                    if showSaveActions {
                        HStack(spacing: 12) {
                            Button(role: .destructive, action: onDiscard) {
                                Text(L10n.string("summary_discard", default: "Discard"))
                                    .font(.headline)
                                    .frame(maxWidth: .infinity, minHeight: 50)
                                    .background(palette.surface2, in: RoundedRectangle(cornerRadius: 14, style: .continuous))
                            }
                            .foregroundStyle(summary.isTrivial ? palette.amber : palette.red)

                            Button(action: onSave) {
                                Text(L10n.string("summary_save", default: "Save"))
                                    .font(.headline)
                                    .frame(maxWidth: .infinity, minHeight: 50)
                                    .background(palette.amber, in: RoundedRectangle(cornerRadius: 14, style: .continuous))
                            }
                            .foregroundStyle(palette.onAmber)
                        }
                        .padding(.top, 8)
                    }
                }
                .padding(16)
            }
            .background(palette.sheet)
            .navigationTitle(L10n.string("summary_title", default: "Trip"))
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                if !showSaveActions {
                    ToolbarItem(placement: .confirmationAction) {
                        Button(L10n.string("action_done", default: "Done")) { dismiss() }
                            .foregroundStyle(palette.amber)
                    }
                }
            }
        }
        .preferredColorScheme(.dark)
    }

    private func tile(_ title: String, _ value: String, valueColor: Color? = nil) -> some View {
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
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .padding(14)
        .background(palette.surface1, in: RoundedRectangle(cornerRadius: 16, style: .continuous))
    }
}

struct TripSpeedChart: View {
    let summary: TripSummary
    let unit: SpeedUnit
    @Environment(\.speedPalette) private var palette

    var body: some View {
        let points = summary.series
        let span = max(Double(summary.spanMs), 1_000.0)
        let peakMps = max(summary.maxMps, summary.limitMps ?? 0.0, 10.0) * 1.1

        Canvas { context, size in
            // Over-limit shading
            for seg in summary.overLimit {
                let x1 = CGFloat(Double(seg.startOffsetMs) / span) * size.width
                let x2 = CGFloat(Double(seg.endOffsetMs) / span) * size.width
                let rect = CGRect(x: x1, y: 0, width: max(2, x2 - x1), height: size.height)
                context.fill(Path(rect), with: .color(palette.red.opacity(0.16)))
            }

            // Limit dashed line
            if let limit = summary.limitMps, limit > 0 {
                let ly = size.height - CGFloat(limit / peakMps) * (size.height - 20) - 10
                var lp = Path()
                lp.move(to: CGPoint(x: 0, y: ly))
                lp.addLine(to: CGPoint(x: size.width, y: ly))
                context.stroke(lp, with: .color(palette.red.opacity(0.7)), style: StrokeStyle(lineWidth: 1, dash: [5, 5]))
            }

            guard points.count >= 2 else { return }
            var line = Path()
            var area = Path()
            for (idx, p) in points.enumerated() {
                let x = CGFloat(Double(p.offsetMs) / span) * size.width
                let y = size.height - CGFloat(min(1.0, p.maxMps / peakMps)) * (size.height - 20) - 10
                if idx == 0 {
                    line.move(to: CGPoint(x: x, y: y))
                    area.move(to: CGPoint(x: x, y: size.height))
                    area.addLine(to: CGPoint(x: x, y: y))
                } else {
                    line.addLine(to: CGPoint(x: x, y: y))
                    area.addLine(to: CGPoint(x: x, y: y))
                }
            }
            if let last = points.last {
                let lx = CGFloat(Double(last.offsetMs) / span) * size.width
                area.addLine(to: CGPoint(x: lx, y: size.height))
            }
            area.closeSubpath()
            context.fill(area, with: .color(palette.amber.opacity(0.18)))
            context.stroke(line, with: .color(palette.amber), style: StrokeStyle(lineWidth: 2, lineCap: .round, lineJoin: .round))

            // Peak dot
            if let maxAt = summary.maxAtOffsetMs {
                let mx = CGFloat(Double(maxAt) / span) * size.width
                let my = size.height - CGFloat(min(1.0, summary.maxMps / peakMps)) * (size.height - 20) - 10
                let dot = Path(ellipseIn: CGRect(x: mx - 4, y: my - 4, width: 8, height: 8))
                context.fill(dot, with: .color(palette.ink))
            }
        }
    }
}

struct HistoryView: View {
    let store: SpeedStore
    @Environment(\.speedPalette) private var palette
    @Environment(\.dismiss) private var dismiss
    @State private var selectedTrip: StoredTrip?
    @State private var confirmClear = false

    private var unit: SpeedUnit { store.state.settings.unit }

    var body: some View {
        NavigationStack {
            Group {
                if store.trips.isEmpty {
                    ContentUnavailableView(
                        L10n.string("history_empty_title", default: "No trips yet"),
                        systemImage: "road.lanes",
                        description: Text(L10n.string("history_empty_body", default: "Finished trips are saved here without GPS coordinates."))
                    )
                } else {
                    List {
                        ForEach(store.trips) { item in
                            Button {
                                selectedTrip = item
                            } label: {
                                HStack {
                                    VStack(alignment: .leading, spacing: 4) {
                                        Text(SpeedFormatting.shortDateTime(item.summary.startEpochMs))
                                            .font(.headline)
                                            .foregroundStyle(palette.ink)
                                        Text("\(SpeedFormatting.duration(item.summary.durationMs)) · \(L10n.format("history_max_label", default: "Max %@", "\(unit.display(item.summary.maxMps)) \(SpeedFormatting.unitSymbol(unit))"))")
                                            .font(.caption.monospacedDigit())
                                            .foregroundStyle(palette.muted)
                                    }
                                    Spacer()
                                    Text(SpeedFormatting.distance(item.summary.distanceM, unit: unit.distanceUnit))
                                        .font(.title3.weight(.semibold).monospacedDigit())
                                        .foregroundStyle(palette.amber)
                                }
                                .padding(.vertical, 4)
                            }
                            .listRowBackground(palette.surface1)
                        }
                        .onDelete { offsets in
                            for idx in offsets {
                                store.deleteTrip(id: store.trips[idx].id)
                            }
                        }
                    }
                    .scrollContentBackground(.hidden)
                }
            }
            .background(palette.background)
            .navigationTitle(L10n.string("history_title", default: "Trips"))
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    if !store.trips.isEmpty {
                        Button(L10n.string("history_delete_all", default: "Delete all"), role: .destructive) {
                            confirmClear = true
                        }
                        .foregroundStyle(palette.red)
                    }
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button(L10n.string("action_done", default: "Done")) { dismiss() }
                        .foregroundStyle(palette.amber)
                }
            }
            .confirmationDialog(
                L10n.string("history_delete_all", default: "Delete all"),
                isPresented: $confirmClear,
                titleVisibility: .visible
            ) {
                Button(L10n.string("history_delete_all", default: "Delete all"), role: .destructive) {
                    store.deleteAllTrips()
                }
            }
            .sheet(item: $selectedTrip) { item in
                TripSummarySheetView(
                    summary: item.summary,
                    unit: unit,
                    showSaveActions: false,
                    onSave: {},
                    onDiscard: {}
                )
            }
        }
        .preferredColorScheme(.dark)
    }
}
