import ActivityKit
import SwiftUI
import WidgetKit

@main
struct BabyMonitorLiveActivityBundle: WidgetBundle {
    var body: some Widget {
        BabyMonitorLiveActivityWidget()
    }
}

struct BabyMonitorLiveActivityWidget: Widget {
    var body: some WidgetConfiguration {
        ActivityConfiguration(for: BabyMonitorActivityAttributes.self) { context in
            HStack(spacing: 12) {
                Image(systemName: context.state.isAlert ? "bell.badge.fill" : "moon.stars.fill")
                    .font(.title2)
                    .foregroundStyle(context.state.isAlert ? Color(red: 1.0, green: 0.48, blue: 0.32) : Color(red: 0.96, green: 0.73, blue: 0.41))
                VStack(alignment: .leading, spacing: 2) {
                    Text(context.attributes.babyName)
                        .font(.headline)
                        .foregroundStyle(.white)
                    Text(context.state.statusText)
                        .font(.subheadline)
                        .foregroundStyle(.white.opacity(0.78))
                }
                Spacer()
                Text(context.state.roleLabel)
                    .font(.caption.weight(.semibold))
                    .foregroundStyle(.white.opacity(0.65))
            }
            .padding(16)
            .activityBackgroundTint(Color(red: 0.08, green: 0.08, blue: 0.18))
            .activitySystemActionForegroundColor(.white)
        } dynamicIsland: { context in
            DynamicIsland {
                DynamicIslandExpandedRegion(.leading) {
                    Image(systemName: context.state.isAlert ? "bell.badge.fill" : "moon.fill")
                        .foregroundStyle(context.state.isAlert ? Color.red : Color.orange)
                }
                DynamicIslandExpandedRegion(.center) {
                    Text(context.attributes.babyName).font(.headline)
                }
                DynamicIslandExpandedRegion(.bottom) {
                    Text(context.state.statusText).font(.subheadline)
                }
            } compactLeading: {
                Image(systemName: context.state.isAlert ? "bell.badge.fill" : "moon.fill")
                    .foregroundStyle(context.state.isAlert ? Color.red : Color.orange)
            } compactTrailing: {
                Text(context.attributes.babyName)
                    .font(.caption2)
                    .lineLimit(1)
            } minimal: {
                Image(systemName: "moon.fill")
            }
        }
    }
}
