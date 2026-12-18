import ActivityKit
import Foundation

/**
 * Coordinates the optional Lock Screen & Dynamic Island Live Activity during monitoring.
 * Gracefully no-ops if Live Activities are disabled by the user or unavailable on the target.
 */
@MainActor
final class LiveActivityManager {
    private var current: Activity<BabyMonitorActivityAttributes>?
    private var lastBabyName: String?
    private var lastState: BabyMonitorActivityAttributes.ContentState?

    func sync(active: Bool, babyName: String, roleLabel: String, statusText: String, isAlert: Bool) {
        guard ActivityAuthorizationInfo().areActivitiesEnabled else {
            endAll()
            return
        }
        guard active else {
            endAll()
            return
        }

        let state = BabyMonitorActivityAttributes.ContentState(
            roleLabel: roleLabel,
            statusText: statusText,
            isAlert: isAlert
        )

        if let current, lastBabyName == babyName {
            guard lastState != state else { return }
            lastState = state
            let content = ActivityContent(state: state, staleDate: Date().addingTimeInterval(3600))
            Task { await current.update(content) }
            return
        }

        endAll()
        let attrs = BabyMonitorActivityAttributes(babyName: babyName)
        let content = ActivityContent(state: state, staleDate: Date().addingTimeInterval(3600))
        do {
            current = try Activity.request(attributes: attrs, content: content, pushType: nil)
            lastBabyName = babyName
            lastState = state
        } catch {
            Log.app.info("Live Activity unavailable: \(error.localizedDescription)")
        }
    }

    func endAll() {
        lastBabyName = nil
        lastState = nil
        current = nil
        for activity in Activity<BabyMonitorActivityAttributes>.activities {
            Task { await activity.end(nil, dismissalPolicy: .immediate) }
        }
    }
}
