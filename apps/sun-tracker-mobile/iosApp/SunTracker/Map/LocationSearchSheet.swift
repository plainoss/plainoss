import SunTrackerCore
import SwiftUI

private enum PlaceSearchState {
    case idle
    case results([Place])
    case noResults(String)
    case failed(String)
}

/// Full-height modal sheet to search addresses or coordinates, use device location, or pick favorites/recents.
struct LocationSearchSheetView: View {
    let store: SunStore
    let onRequestLocation: () -> Void
    let onDismiss: () -> Void

    @State private var query: String = ""
    @State private var searchState: PlaceSearchState = .idle
    @State private var loading = false
    @State private var searchTrigger = 0
    @State private var immediate = false
    @State private var waitingForLocationFrom: Place?
    @State private var sawLocating = false
    @Environment(\.colorScheme) private var colorScheme

    var body: some View {
        NavigationStack {
            List {
                useMyLocationRow

                if !store.canSearchAddresses {
                    noticeBanner(SunStrings.localized("place_search_unavailable"))
                }

                searchResultsContent
            }
            .listStyle(.insetGrouped)
            .searchable(
                text: $query,
                placement: .navigationBarDrawer(displayMode: .always),
                prompt: SunStrings.localized(store.canSearchAddresses ? "place_search_hint" : "place_search_hint_coordinates")
            )
            .onSubmit(of: .search) {
                immediate = true
                searchTrigger += 1
            }
            .navigationTitle(SunStrings.localized("sky_search"))
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button(SunStrings.localized("app_cancel")) {
                        onDismiss()
                    }
                }
                if loading {
                    ToolbarItem(placement: .primaryAction) {
                        ProgressView()
                    }
                }
            }
        }
        .tint(SunPaletteColors.primary(for: colorScheme))
        .task(id: "\(query)|\(searchTrigger)") {
            guard let text = SearchModel.searchable(query) else {
                searchState = .idle
                loading = false
                return
            }
            if !immediate {
                try? await Task.sleep(for: .milliseconds(SearchModel.debounceMillis))
                guard !Task.isCancelled else { return }
            }
            immediate = false
            loading = true
            do {
                let results = try await store.search(query: text)
                guard !Task.isCancelled else { return }
                searchState = results.isEmpty ? .noResults(text) : .results(results)
            } catch {
                if !Task.isCancelled {
                    searchState = .failed(text)
                }
            }
            loading = false
        }
        .onChange(of: store.locating) { _, newStatus in
            handleLocationArrival(status: newStatus)
        }
        .onChange(of: store.sun.place) { _, _ in
            handleLocationArrival(status: store.locating)
        }
    }

    private func handleLocationArrival(status: LocatingStatus) {
        guard let from = waitingForLocationFrom else { return }
        if status == .locating { sawLocating = true }
        let arrived = store.sun.placeSource == .device && status == .idle && (store.sun.place != from || sawLocating)
        if arrived {
            waitingForLocationFrom = nil
            onDismiss()
        }
    }

    private func choose(_ place: Place, source: PlaceSource) {
        store.selectPlace(place, source: source)
        onDismiss()
    }

    @ViewBuilder
    private var searchResultsContent: some View {
        switch searchState {
        case .idle:
            savedPlacesContent
        case .results(let places):
            Section(SunStrings.localized("place_results")) {
                ForEach(Array(places.enumerated()), id: \.element.id) { index, place in
                    PlaceRowView(
                        place: place,
                        date: store.sun.date,
                        systemIcon: "mappin",
                        isFavorite: store.favorites.contains { $0.key == place.key },
                        onSelect: { choose(place, source: .search) },
                        onToggleFavorite: { store.toggleFavorite(place) },
                        onRemove: nil,
                        rowIdentifier: "search_result_\(index)"
                    )
                }
            }
        case .noResults(let q):
            noticeBanner(noResultsText(for: q))
        case .failed:
            noticeBanner(SunStrings.localized("place_search_failed"), retryAction: {
                immediate = true
                searchTrigger += 1
            })
        }
    }

    @ViewBuilder
    private var savedPlacesContent: some View {
        if store.favorites.isEmpty && store.recents.isEmpty {
            noticeBanner(SunStrings.localized("place_saved_empty"))
        } else {
            if !store.favorites.isEmpty {
                Section(SunStrings.localized("place_favorites")) {
                    ForEach(store.favorites) { place in
                        PlaceRowView(
                            place: place,
                            date: store.sun.date,
                            systemIcon: "star.fill",
                            isFavorite: true,
                            onSelect: { choose(place, source: .saved) },
                            onToggleFavorite: { store.toggleFavorite(place) },
                            onRemove: nil
                        )
                    }
                }
            }
            if !store.recents.isEmpty {
                Section(SunStrings.localized("place_recent")) {
                    ForEach(store.recents) { place in
                        PlaceRowView(
                            place: place,
                            date: store.sun.date,
                            systemIcon: "clock.arrow.circlepath",
                            isFavorite: store.favorites.contains { $0.key == place.key },
                            onSelect: { choose(place, source: .saved) },
                            onToggleFavorite: { store.toggleFavorite(place) },
                            onRemove: { store.removeRecent(place) }
                        )
                    }
                }
            }
        }
    }

    private func noResultsText(for query: String) -> String {
        let key: String
        if SearchModel.isCoordinates(query) {
            key = "place_no_results_coordinates"
        } else if !store.canSearchAddresses {
            key = "place_no_results_no_search"
        } else {
            key = "place_no_results"
        }
        return SunStrings.formatted(key, query.trimmingCharacters(in: .whitespacesAndNewlines))
    }

    private var useMyLocationRow: some View {
        let busy = store.locating == .locating
        let permissionMissing = store.locating == .permissionMissing
        let titleKey: String.LocalizationValue = permissionMissing ? "ar_camera_open_settings" : "place_use_my_location"
        let iconName = permissionMissing ? "gear" : "location.fill"
        let subtitleKey: String.LocalizationValue = switch store.locating {
        case .locating: "place_locating"
        case .permissionMissing: "place_location_permission_missing"
        case .disabled: "place_location_disabled"
        case .unavailable: "place_location_unavailable"
        case .idle: "place_location_idle"
        }
        return Button {
            if permissionMissing {
                IosCamera.openAppSettings()
                return
            }
            waitingForLocationFrom = store.sun.place
            sawLocating = false
            onRequestLocation()
        } label: {
            HStack(spacing: 12) {
                Image(systemName: iconName)
                    .foregroundStyle(.tint)
                    .frame(width: 24)
                VStack(alignment: .leading, spacing: 2) {
                    Text(SunStrings.localized(titleKey))
                        .font(.body)
                        .foregroundStyle(.primary)
                    Text(SunStrings.localized(subtitleKey))
                        .font(.caption)
                        .foregroundStyle(.secondary)
                }
                Spacer()
                if busy {
                    ProgressView()
                } else if permissionMissing {
                    Image(systemName: "arrow.up.forward")
                        .font(.caption.weight(.semibold))
                        .foregroundStyle(.secondary)
                }
            }
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .disabled(busy)
    }

    private func noticeBanner(_ text: String, retryAction: (() -> Void)? = nil) -> some View {
        HStack(spacing: 10) {
            Text(text)
                .font(.subheadline)
                .foregroundStyle(.secondary)
            Spacer(minLength: 4)
            if let retryAction {
                Button(SunStrings.localized("place_try_again"), action: retryAction)
                    .font(.subheadline.weight(.semibold))
            }
        }
        .padding(.vertical, 6)
    }
}

private struct PlaceRowView: View {
    let place: Place
    let date: CalendarDate
    let systemIcon: String
    let isFavorite: Bool
    let onSelect: () -> Void
    let onToggleFavorite: () -> Void
    let onRemove: (() -> Void)?
    var rowIdentifier: String? = nil

    @State private var preview: SunPreview?

    var body: some View {
        HStack(spacing: 12) {
            Button(action: onSelect) {
                HStack(spacing: 12) {
                    Image(systemName: systemIcon)
                        .foregroundStyle(.secondary)
                        .frame(width: 22)
                    VStack(alignment: .leading, spacing: 2) {
                        Text(place.name)
                            .font(.body)
                            .foregroundStyle(.primary)
                            .lineLimit(1)
                        if !place.detail.isEmpty {
                            Text(place.detail)
                                .font(.caption)
                                .foregroundStyle(.secondary)
                                .lineLimit(1)
                        }
                        if let preview {
                            previewLabel(preview)
                        }
                    }
                    Spacer(minLength: 4)
                }
                .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .accessibilityLabel(SunStrings.formatted("place_show_sun_for", place.name))
            .accessibilityIdentifier(rowIdentifier ?? "place_row_\(place.name)")

            Button(action: onToggleFavorite) {
                Image(systemName: isFavorite ? "star.fill" : "star")
                    .foregroundStyle(isFavorite ? Color.accentColor : Color.secondary)
                    .frame(width: 44, height: 44)
                    .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .accessibilityLabel(SunStrings.formatted(isFavorite ? "place_remove_favorite" : "place_add_favorite", place.name))

            if let onRemove {
                Button(action: onRemove) {
                    Image(systemName: "xmark")
                        .font(.caption.weight(.semibold))
                        .foregroundStyle(.secondary)
                        .frame(width: 44, height: 44)
                        .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .accessibilityLabel(SunStrings.formatted("place_remove_recent", place.name))
            }
        }
        .task(id: "\(place.key)|\(place.zoneId)|\(date)") {
            let lat = place.point.latitude
            let lon = place.point.longitude
            let zone = place.zoneId
            let d = date
            let result = await Task.detached(priority: .utility) {
                let sunDay = SunCalendar.sunDay(date: d, latitude: lat, longitude: lon, zoneId: zone)
                return SearchModel.sunPreview(day: sunDay, zoneId: zone)
            }.value
            if !Task.isCancelled {
                preview = result
            }
        }
    }

    @ViewBuilder
    private func previewLabel(_ preview: SunPreview) -> some View {
        switch preview {
        case .upAllDay:
            Text(SunStrings.localized("place_sun_up_all_day"))
                .font(.caption2.weight(.medium))
                .foregroundStyle(.tint)
        case .downAllDay:
            Text(SunStrings.localized("place_sun_down_all_day"))
                .font(.caption2.weight(.medium))
                .foregroundStyle(.tint)
        case .times(let sr, let ss):
            Text(SunStrings.formatted("place_sun_times", sr, ss))
                .font(.caption2.weight(.medium).monospacedDigit())
                .foregroundStyle(.tint)
                .accessibilityLabel(SunStrings.formatted("place_sun_times_spoken", sr, ss))
        }
    }
}
