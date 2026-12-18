import MapKit
import PlainOssUI
import SunTrackerShared
import SwiftUI

struct LocationSearchSheet: View {
    let ui: SunUiState
    let controller: SunController
    let placeService: PlaceService
    let onRequestLocation: () -> Void
    let onOpenSettings: () -> Void

    @Environment(\.dismiss) private var dismiss
    @Environment(\.plainReduceMotion) private var reduceMotion
    @State private var query = ""
    @State private var searchState: SearchState = SearchStateIdle.shared
    @State private var isLoading = false
    @State private var searchTask: Task<Void, Never>?
    @State private var completer = PlaceSearchCompleter()
    @State private var waitingForDeviceFix = false
    @State private var placeBeforeLocate: Place?
    @State private var pendingRemoval: Place?
    @State private var undoTask: Task<Void, Never>?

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
                        VStack(alignment: .leading, spacing: 10) {
                            Text(SunStrings.noResultsText(query: empty.query, kind: empty.kind))
                                .font(.subheadline)
                                .foregroundStyle(.secondary)
                            Button(SunStrings.localized("place_clear_search")) {
                                query = ""
                                searchState = SearchStateIdle.shared
                            }
                            .buttonStyle(.bordered)
                            .controlSize(.small)
                            .frame(minHeight: 44)
                        }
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
            .safeAreaInset(edge: .bottom) {
                if let removed = pendingRemoval {
                    HStack(spacing: 12) {
                        Text(SunStrings.formatted("place_removed_recent", removed.name))
                            .font(.subheadline)
                            .lineLimit(1)
                        Spacer(minLength: 8)
                        Button(SunStrings.localized("place_undo")) {
                            undoTask?.cancel()
                            undoTask = nil
                            if reduceMotion {
                                pendingRemoval = nil
                            } else {
                                withAnimation(.easeInOut(duration: 0.2)) {
                                    pendingRemoval = nil
                                }
                            }
                        }
                        .font(.subheadline.weight(.semibold))
                        .foregroundStyle(SunThemeColors.amberDeep)
                        .frame(minHeight: 44)
                    }
                    .padding(.horizontal, 16)
                    .padding(.vertical, 6)
                    .plainGlassSurface(cornerRadius: 18, interactive: true)
                    .padding(.horizontal, 16)
                    .padding(.bottom, 8)
                    .transition(reduceMotion ? .identity : .move(edge: .bottom).combined(with: .opacity))
                }
            }
            .onDisappear {
                commitPendingRemoval()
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
        let visibleRecents = ui.recents.filter { $0.key != pendingRemoval?.key }
        if ui.favorites.isEmpty && visibleRecents.isEmpty {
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
            if !visibleRecents.isEmpty {
                Section(SunStrings.localized("place_recent")) {
                    ForEach(visibleRecents, id: \.key) { place in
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
                                scheduleRecentRemoval(place)
                            } label: {
                                Label(SunStrings.formatted("place_remove_recent", place.name), systemImage: "trash")
                            }
                        }
                    }
                }
            }
        }
    }

    private func scheduleRecentRemoval(_ place: Place) {
        undoTask?.cancel()
        if let previous = pendingRemoval, previous.key != place.key {
            controller.dispatch(action: SunUiActionRemoveRecent(place: previous))
        }
        if reduceMotion {
            pendingRemoval = place
        } else {
            withAnimation(.easeInOut(duration: 0.2)) {
                pendingRemoval = place
            }
        }
        undoTask = Task { @MainActor in
            try? await Task.sleep(for: .seconds(6))
            guard !Task.isCancelled else { return }
            commitPendingRemoval()
        }
    }

    private func commitPendingRemoval() {
        undoTask?.cancel()
        undoTask = nil
        if let target = pendingRemoval {
            pendingRemoval = nil
            controller.dispatch(action: SunUiActionRemoveRecent(place: target))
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
                    .frame(width: 44, height: 44)
                    .contentShape(Rectangle())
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
