import MapKit
import SunTrackerShared
import SwiftUI

struct LocationSearchSheet: View {
    let ui: SunUiState
    let controller: SunController
    let placeService: PlaceService
    let onRequestLocation: () -> Void
    let onOpenSettings: () -> Void

    @Environment(\.dismiss) private var dismiss
    @State private var query = ""
    @State private var searchState: SearchState = SearchStateIdle.shared
    @State private var isLoading = false
    @State private var searchTask: Task<Void, Never>?
    @State private var completer = PlaceSearchCompleter()
    @State private var waitingForDeviceFix = false
    @State private var placeBeforeLocate: Place?

    var body: some View {
        NavigationStack {
            List {
                Section {
                    useMyLocationRow
                }

                switch onEnum(of: searchState) {
                case .idle:
                    if !completer.completions.isEmpty && SearchModel.shared.searchable(text: query) != nil {
                        suggestionsSection
                    } else {
                        savedPlacesSections
                    }
                case .results(let res):
                    Section(SunStrings.localized("place_results")) {
                        ForEach(res.places, id: \.key) { place in
                            PlaceRowView(
                                place: place,
                                date: ui.sun.date,
                                iconName: "mappin.and.ellipse",
                                isFavorite: ui.favorites.contains(where: { $0.key == place.key }),
                                onSelect: { selectPlace(place, source: .search) },
                                onToggleFavorite: { controller.dispatch(action: SunUiActionToggleFavorite(place: place)) }
                            )
                        }
                    }
                case .noResults(let empty):
                    if !completer.completions.isEmpty {
                        suggestionsSection
                    }
                    Section {
                        Text(SunStrings.noResultsText(query: empty.query, kind: empty.kind))
                            .font(.subheadline)
                            .foregroundStyle(.secondary)
                    }
                case .failed(let failed):
                    Section {
                        HStack(spacing: 12) {
                            Text(SunStrings.localized("place_search_failed"))
                                .font(.subheadline)
                                .foregroundStyle(.secondary)
                            Spacer()
                            Button(SunStrings.localized("place_try_again")) {
                                runImmediateSearch(for: failed.query)
                            }
                            .buttonStyle(.borderedProminent)
                            .controlSize(.small)
                        }
                    }
                }
            }
            .listStyle(.insetGrouped)
            .navigationTitle(SunStrings.localized("sky_search"))
            .navigationBarTitleDisplayMode(.inline)
            .searchable(
                text: $query,
                placement: .navigationBarDrawer(displayMode: .always),
                prompt: SunStrings.localized(ui.canSearchAddresses ? "place_search_hint" : "place_search_hint_coordinates")
            )
            .onSubmit(of: .search) {
                runImmediateSearch(for: query)
            }
            .onChange(of: query) { _, newValue in
                completer.update(query: newValue)
                scheduleDebouncedSearch(for: newValue)
            }
            .onChange(of: ui.locating) { _, newStatus in
                if waitingForDeviceFix && newStatus == .idle && ui.sun.placeSource == .device && ui.sun.place != placeBeforeLocate {
                    waitingForDeviceFix = false
                    dismiss()
                }
            }
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button(SunStrings.localized("app_cancel")) {
                        dismiss()
                    }
                }
            }
        }
    }

    @ViewBuilder
    private var useMyLocationRow: some View {
        let busy = ui.locating == .locating
        let denied = ui.locating == .permissionMissing || ui.locating == .disabled || placeService.isLocationDenied

        VStack(alignment: .leading, spacing: 8) {
            Button {
                placeBeforeLocate = ui.sun.place
                waitingForDeviceFix = true
                onRequestLocation()
            } label: {
                HStack(spacing: 12) {
                    Image(systemName: "location.fill")
                        .foregroundStyle(Color.accentColor)
                    VStack(alignment: .leading, spacing: 2) {
                        Text(SunStrings.localized("place_use_my_location"))
                            .foregroundStyle(.primary)
                        Text(locationSubtitle)
                            .font(.caption)
                            .foregroundStyle(.secondary)
                    }
                    Spacer()
                    if busy {
                        ProgressView()
                    }
                }
            }
            .disabled(busy)

            if denied {
                Button(SunStrings.localized("ar_camera_open_settings"), action: onOpenSettings)
                    .font(.subheadline.weight(.semibold))
                    .buttonStyle(.bordered)
                    .controlSize(.small)
                    .padding(.leading, 32)
            }
        }
    }

    private var locationSubtitle: String {
        switch ui.locating {
        case .locating: return SunStrings.localized("place_locating")
        case .permissionMissing: return SunStrings.localized("place_location_permission_missing")
        case .disabled: return SunStrings.localized("place_location_disabled")
        case .unavailable: return SunStrings.localized("place_location_unavailable")
        case .idle:
            return placeService.isLocationDenied
                ? SunStrings.localized("place_location_permission_missing")
                : SunStrings.localized("place_location_idle")
        }
    }

    @ViewBuilder
    private var suggestionsSection: some View {
        Section(SunStrings.localized("place_results")) {
            ForEach(Array(completer.completions.enumerated()), id: \.offset) { _, completion in
                Button {
                    resolve(completion)
                } label: {
                    HStack(spacing: 12) {
                        Image(systemName: "magnifyingglass")
                            .foregroundStyle(.secondary)
                        VStack(alignment: .leading, spacing: 2) {
                            Text(completion.title)
                                .foregroundStyle(.primary)
                            if !completion.subtitle.isEmpty {
                                Text(completion.subtitle)
                                    .font(.caption)
                                    .foregroundStyle(.secondary)
                            }
                        }
                    }
                }
            }
        }
    }

    @ViewBuilder
    private var savedPlacesSections: some View {
        if ui.favorites.isEmpty && ui.recents.isEmpty {
            Section {
                Text(SunStrings.localized("place_saved_empty"))
                    .font(.subheadline)
                    .foregroundStyle(.secondary)
            }
        } else {
            if !ui.favorites.isEmpty {
                Section(SunStrings.localized("place_favorites")) {
                    ForEach(ui.favorites, id: \.key) { place in
                        PlaceRowView(
                            place: place,
                            date: ui.sun.date,
                            iconName: "star.fill",
                            isFavorite: true,
                            onSelect: { selectPlace(place, source: .saved) },
                            onToggleFavorite: { controller.dispatch(action: SunUiActionToggleFavorite(place: place)) }
                        )
                    }
                }
            }
            if !ui.recents.isEmpty {
                Section(SunStrings.localized("place_recent")) {
                    ForEach(ui.recents, id: \.key) { place in
                        PlaceRowView(
                            place: place,
                            date: ui.sun.date,
                            iconName: "clock.arrow.circlepath",
                            isFavorite: ui.favorites.contains(where: { $0.key == place.key }),
                            onSelect: { selectPlace(place, source: .saved) },
                            onToggleFavorite: { controller.dispatch(action: SunUiActionToggleFavorite(place: place)) }
                        )
                        .swipeActions(edge: .trailing) {
                            Button(role: .destructive) {
                                controller.dispatch(action: SunUiActionRemoveRecent(place: place))
                            } label: {
                                Label(SunStrings.formatted("place_remove_recent", place.name), systemImage: "trash")
                            }
                        }
                    }
                }
            }
        }
    }

    private func selectPlace(_ place: Place, source: PlaceSource) {
        controller.dispatch(action: SunUiActionSelectPlace(place: place, source: source))
        dismiss()
    }

    private func scheduleDebouncedSearch(for text: String) {
        searchTask?.cancel()
        guard let trimmed = SearchModel.shared.searchable(text: text) else {
            searchState = SearchStateIdle.shared
            isLoading = false
            return
        }
        searchTask = Task {
            try? await Task.sleep(nanoseconds: UInt64(SearchModel.shared.DEBOUNCE_MILLIS) * 1_000_000)
            guard !Task.isCancelled else { return }
            await executeSearch(trimmed)
        }
    }

    private func runImmediateSearch(for text: String) {
        searchTask?.cancel()
        guard let trimmed = SearchModel.shared.searchable(text: text) else {
            searchState = SearchStateIdle.shared
            return
        }
        searchTask = Task {
            await executeSearch(trimmed)
        }
    }

    @MainActor
    private func executeSearch(_ text: String) async {
        isLoading = true
        defer { isLoading = false }
        do {
            let next = try await controller.performSearch(query: text)
            if !Task.isCancelled {
                searchState = next
            }
        } catch is CancellationError {
            // Cancelled by newer query
        } catch {
            if !Task.isCancelled {
                searchState = SearchStateFailed(query: text)
            }
        }
    }

    private func resolve(_ completion: MKLocalSearchCompletion) {
        searchTask?.cancel()
        searchTask = Task { @MainActor in
            isLoading = true
            defer { isLoading = false }
            do {
                let places = try await placeService.resolveCompletion(completion)
                if places.count == 1, let single = places.first {
                    selectPlace(single, source: .search)
                } else if places.isEmpty {
                    searchState = SearchStateNoResults(
                        query: completion.title,
                        kind: SearchModel.shared.noResultsKind(query: completion.title, canSearchAddresses: true)
                    )
                } else {
                    searchState = SearchStateResults(places: places)
                }
            } catch is CancellationError {
                // ignore
            } catch {
                searchState = SearchStateFailed(query: completion.title)
            }
        }
    }
}

struct PlaceRowView: View {
    let place: Place
    let date: LocalDate
    let iconName: String
    let isFavorite: Bool
    let onSelect: () -> Void
    let onToggleFavorite: () -> Void

    @State private var preview: SunPreview?

    var body: some View {
        HStack(spacing: 12) {
            Button(action: onSelect) {
                HStack(spacing: 12) {
                    Image(systemName: iconName)
                        .foregroundStyle(iconName == "star.fill" ? PhasePalette.sun : .secondary)
                        .frame(width: 22)

                    VStack(alignment: .leading, spacing: 3) {
                        Text(place.name)
                            .font(.body)
                            .foregroundStyle(.primary)
                            .lineLimit(1)
                        Text(place.detail)
                            .font(.caption)
                            .foregroundStyle(.secondary)
                            .lineLimit(1)
                        if let preview {
                            previewLabel(preview)
                                .font(.caption.weight(.medium).monospacedDigit())
                                .foregroundStyle(Color.accentColor)
                        }
                    }
                    Spacer(minLength: 8)
                }
                .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .accessibilityLabel(SunStrings.formatted("place_show_sun_for", place.name))

            Button(action: onToggleFavorite) {
                Image(systemName: isFavorite ? "star.fill" : "star")
                    .foregroundStyle(isFavorite ? PhasePalette.sun : .secondary)
                    .frame(width: 32, height: 32)
            }
            .buttonStyle(.plain)
            .accessibilityLabel(SunStrings.formatted(isFavorite ? "place_remove_favorite" : "place_add_favorite", place.name))
        }
        .task(id: "\(place.key)-\(place.zoneId)-\(date)") {
            let lat = place.point.latitude
            let lon = place.point.longitude
            let zone = place.zoneId
            let d = date
            let result = await Task.detached(priority: .utility) {
                let sunDay = SunCalendar.shared.sunDay(date: d, latitude: lat, longitude: lon, zoneId: zone)
                return SearchModel.shared.sunPreview(day: sunDay, zoneId: zone)
            }.value
            if !Task.isCancelled {
                preview = result
            }
        }
    }

    @ViewBuilder
    private func previewLabel(_ preview: SunPreview) -> some View {
        switch onEnum(of: preview) {
        case .upAllDay:
            Text(SunStrings.localized("place_sun_up_all_day"))
        case .downAllDay:
            Text(SunStrings.localized("place_sun_down_all_day"))
        case .times(let t):
            Text(SunStrings.formatted("place_sun_times", t.sunrise, t.sunset))
                .accessibilityLabel(SunStrings.formatted("place_sun_times_spoken", t.sunrise, t.sunset))
        }
    }
}
