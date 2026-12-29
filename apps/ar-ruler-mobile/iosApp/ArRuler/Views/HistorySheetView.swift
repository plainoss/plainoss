import SwiftUI
import ArRulerCore
import PlainOssUI

public struct HistorySheetView: View {
    @Bindable public var viewModel: RulerViewModel
    @State private var renamingRecord: MeasurementRecord?
    @State private var renameText = ""
    @State private var viewingPhotoRecord: MeasurementRecord?
    @Environment(\.dismiss) private var dismiss

    public init(viewModel: RulerViewModel) {
        self.viewModel = viewModel
    }

    private func recordShareText(_ record: MeasurementRecord) -> String {
        L10n.format(
            "share_record_text",
            default: "%@: %@ (%@)",
            RulerViewModel.modeLocalizedName(record.mode),
            record.formatted,
            record.label
        )
    }

    private var allShareText: String {
        viewModel.history.map(recordShareText).joined(separator: "\n")
    }

    private var historySubtitle: String {
        if viewModel.choosingInitialLimit {
            return L10n.format(
                "history_subtitle_no_limit",
                default: "Saved on this device · %@ · choose a limit in settings",
                "\(viewModel.history.count)"
            )
        }
        return L10n.format(
            "history_subtitle",
            default: "Saved on this device · %@ of %@",
            "\(viewModel.history.count)",
            "\(viewModel.historyLimit)"
        )
    }

    public var body: some View {
        NavigationStack {
            VStack(spacing: 0) {
                Text(historySubtitle)
                    .font(.caption)
                    .foregroundStyle(RulerTheme.muted)
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .padding(.horizontal, 20)
                    .padding(.top, 8)
                    .padding(.bottom, 4)
                    .accessibilityIdentifier("history.subtitle")

                Group {
                    if viewModel.history.isEmpty {
                        VStack(spacing: 14) {
                            RulerMarkView(color: RulerTheme.lime, size: 52)
                            Text(L10n.string("history_empty_title", default: "No saved measurements"))
                                .font(.title3.weight(.semibold))
                                .foregroundStyle(RulerTheme.onSurface)
                            Text(L10n.string("history_empty_body", default: "Save a measurement to see it here."))
                                .font(.subheadline)
                                .foregroundStyle(RulerTheme.muted)
                                .multilineTextAlignment(.center)
                        }
                        .padding(32)
                        .frame(maxWidth: .infinity, maxHeight: .infinity)
                    } else {
                        ViewThatFits(in: .horizontal) {
                            HStack {
                                Button(L10n.string("history_share_all", default: "Share all")) {
                                    MeasurementSharing.shareText(allShareText)
                                }
                                .foregroundStyle(RulerTheme.lime)
                                .frame(minHeight: 44)
                                .contentShape(Rectangle())
                                .accessibilityIdentifier("history.shareAll")
                                Spacer()
                                Button(L10n.string("history_copy_all", default: "Copy all")) {
                                    viewModel.copyText(allShareText)
                                }
                                .foregroundStyle(RulerTheme.lime)
                                .frame(minHeight: 44)
                                .contentShape(Rectangle())
                                .accessibilityIdentifier("history.copyAll")
                                Spacer()
                                Button(L10n.string("history_clear", default: "Clear history"), role: .destructive) {
                                    viewModel.showClearHistoryConfirm = true
                                }
                                .frame(minHeight: 44)
                                .contentShape(Rectangle())
                                .accessibilityIdentifier("history.clearButton")
                            }
                            FlowHStack(spacing: 16, rowSpacing: 4) {
                                Button(L10n.string("history_share_all", default: "Share all")) {
                                    MeasurementSharing.shareText(allShareText)
                                }
                                .foregroundStyle(RulerTheme.lime)
                                .frame(minHeight: 44)
                                .contentShape(Rectangle())
                                Button(L10n.string("history_copy_all", default: "Copy all")) {
                                    viewModel.copyText(allShareText)
                                }
                                .foregroundStyle(RulerTheme.lime)
                                .frame(minHeight: 44)
                                .contentShape(Rectangle())
                                Button(L10n.string("history_clear", default: "Clear history"), role: .destructive) {
                                    viewModel.showClearHistoryConfirm = true
                                }
                                .frame(minHeight: 44)
                                .contentShape(Rectangle())
                            }
                        }
                        .font(.subheadline.weight(.medium))
                        .buttonStyle(.borderless)
                        .padding(.horizontal, 20)
                        .padding(.vertical, 4)

                        List {
                            ForEach(viewModel.history) { record in
                                HistoryRowView(
                                    record: record,
                                    store: viewModel.store,
                                    onViewPhoto: { viewingPhotoRecord = record },
                                    onRename: {
                                        renamingRecord = record
                                        renameText = record.label
                                    },
                                    onCopy: { viewModel.copyText(record.formatted) },
                                    onShareText: { MeasurementSharing.shareText(recordShareText(record)) },
                                    onSharePhoto: { viewModel.sharePhoto(record) },
                                    onDelete: { viewModel.deleteRecord(id: record.id) }
                                )
                                .listRowBackground(RulerTheme.ink)
                                .listRowSeparatorTint(RulerTheme.outline.opacity(0.25))
                            }
                        }
                        .listStyle(.insetGrouped)
                        .scrollContentBackground(.hidden)
                    }
                }
            }
            .background(RulerTheme.panel.ignoresSafeArea())
            .navigationTitle(L10n.string("history_title", default: "Saved measurements"))
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .confirmationAction) {
                    Button(L10n.string("common_done", default: "Done")) { dismiss() }
                        .foregroundStyle(RulerTheme.lime)
                        .accessibilityIdentifier("history.doneButton")
                }
            }
            .onChange(of: renameText) { _, newValue in
                if newValue.count > 80 {
                    renameText = String(newValue.prefix(80))
                }
            }
            .alert(L10n.string("history_rename_title", default: "Rename measurement"), isPresented: Binding(
                get: { renamingRecord != nil },
                set: { if !$0 { renamingRecord = nil } }
            )) {
                TextField(L10n.string("history_rename_label", default: "Name"), text: $renameText)
                Button(L10n.string("history_rename_save", default: "Save")) {
                    if let record = renamingRecord {
                        viewModel.renameRecord(id: record.id, name: String(renameText.prefix(80)))
                    }
                    renamingRecord = nil
                }
                .disabled(renameText.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
                Button(L10n.string("common_cancel", default: "Cancel"), role: .cancel) {
                    renamingRecord = nil
                }
            }
            .confirmationDialog(
                L10n.string("history_clear_title", default: "Clear all history?"),
                isPresented: $viewModel.showClearHistoryConfirm,
                titleVisibility: .visible
            ) {
                Button(L10n.string("history_clear", default: "Clear"), role: .destructive) {
                    viewModel.clearHistory()
                }
                Button(L10n.string("common_cancel", default: "Cancel"), role: .cancel) {}
            } message: {
                Text(L10n.plural(
                    "history_clear_body",
                    count: viewModel.history.count,
                    default: "This removes all \(viewModel.history.count) saved measurements and their photos from this device.",
                    "\(viewModel.history.count)"
                ))
            }
            .sheet(item: $viewingPhotoRecord) { record in
                HistoryPhotoModalView(
                    record: record,
                    store: viewModel.store,
                    photoShareError: $viewModel.photoShareError
                ) {
                    viewModel.sharePhoto(record)
                }
            }
            .alert(
                L10n.string("share_photo_error_title", default: "Could not share photo"),
                isPresented: Binding(
                    get: { viewModel.photoShareError && viewingPhotoRecord == nil },
                    set: { viewModel.photoShareError = $0 }
                )
            ) {
                Button(L10n.string("common_ok", default: "OK"), role: .cancel) {}
            } message: {
                Text(L10n.string("share_photo_error_body", default: "The photo is unavailable or could not be prepared. You can still share the measurement as text."))
            }
        }
    }
}

private struct HistoryRowView: View {
    let record: MeasurementRecord
    let store: MeasurementStore
    let onViewPhoto: () -> Void
    let onRename: () -> Void
    let onCopy: () -> Void
    let onShareText: () -> Void
    let onSharePhoto: () -> Void
    let onDelete: () -> Void

    @State private var photoImage: UIImage?
    @State private var photoLoaded = false

    private static let dateFormatter: DateFormatter = {
        let f = DateFormatter()
        f.dateStyle = .short
        f.timeStyle = .short
        return f
    }()

    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            if record.hasPhoto {
                Group {
                    if let photoImage {
                        Button(action: onViewPhoto) {
                            Image(uiImage: photoImage)
                                .resizable()
                                .scaledToFit()
                                .frame(maxWidth: .infinity, maxHeight: 220)
                                .clipShape(RoundedRectangle(cornerRadius: 12))
                        }
                        .buttonStyle(.plain)
                        .accessibilityLabel(L10n.string("history_open_photo", default: "Open measurement photo"))
                        .accessibilityIdentifier("history.photo.\(record.id)")
                    } else if photoLoaded {
                        Text(L10n.string("history_photo_unavailable", default: "Photo unavailable"))
                            .font(.caption)
                            .foregroundStyle(RulerTheme.muted)
                            .frame(maxWidth: .infinity, minHeight: 56)
                            .background(RulerTheme.surfaceContainer, in: RoundedRectangle(cornerRadius: 12))
                    } else {
                        ProgressView()
                            .tint(RulerTheme.lime)
                            .frame(maxWidth: .infinity, minHeight: 120)
                            .background(RulerTheme.surfaceContainer, in: RoundedRectangle(cornerRadius: 12))
                    }
                }
                .task(id: record.id) {
                    let store = self.store
                    let recordId = record.id
                    let loaded = await Task.detached(priority: .utility) {
                        store.loadPhotoImage(id: recordId, maxSize: 600)
                    }.value
                    guard !Task.isCancelled else { return }
                    photoImage = loaded
                    photoLoaded = true
                }
            } else {
                Text(L10n.string("history_no_photo", default: "No photo saved"))
                    .font(.caption)
                    .foregroundStyle(RulerTheme.muted)
                    .frame(maxWidth: .infinity, minHeight: 44)
                    .background(RulerTheme.surfaceContainer.opacity(0.6), in: RoundedRectangle(cornerRadius: 12))
            }

            HStack(alignment: .firstTextBaseline) {
                Text(record.label)
                    .font(.headline)
                    .foregroundStyle(RulerTheme.onSurface)
                    .lineLimit(2)
                Spacer()
                Text(Self.dateFormatter.string(from: Date(timeIntervalSince1970: Double(record.timestamp) / 1000.0)))
                    .font(.caption2)
                    .foregroundStyle(RulerTheme.muted)
            }

            Text(record.formatted)
                .font(.title2.weight(.semibold).monospacedDigit())
                .foregroundStyle(RulerTheme.lime)

            Text(L10n.plural(
                "history_record_summary",
                count: record.points.count,
                default: "\(RulerViewModel.modeLocalizedName(record.mode)) · \(record.points.count) points",
                RulerViewModel.modeLocalizedName(record.mode),
                "\(record.points.count)"
            ))
            .font(.caption)
            .foregroundStyle(RulerTheme.muted)

            HStack(spacing: 16) {
                if record.hasPhoto {
                    Button(L10n.string("share_photo", default: "Share photo"), action: onSharePhoto)
                        .foregroundStyle(RulerTheme.lime)
                        .frame(minHeight: 44)
                        .contentShape(Rectangle())
                        .accessibilityIdentifier("history.share.\(record.id)")
                } else {
                    Button(L10n.string("share_text", default: "Share text"), action: onShareText)
                        .foregroundStyle(RulerTheme.lime)
                        .frame(minHeight: 44)
                        .contentShape(Rectangle())
                        .accessibilityIdentifier("history.share.\(record.id)")
                }
                Button(L10n.string("common_copy", default: "Copy"), action: onCopy)
                    .foregroundStyle(RulerTheme.lime)
                    .frame(minHeight: 44)
                    .contentShape(Rectangle())
                    .accessibilityIdentifier("history.copy.\(record.id)")
                Spacer()
                Menu {
                    Button(action: onRename) {
                        Label(L10n.string("history_rename", default: "Rename"), systemImage: "pencil")
                    }
                    if record.hasPhoto {
                        Button(action: onShareText) {
                            Label(L10n.string("share_text", default: "Share text"), systemImage: "doc.text")
                        }
                    }
                    Button(role: .destructive, action: onDelete) {
                        Label(
                            L10n.format("history_delete_description", default: "Delete %@", record.formatted),
                            systemImage: "trash"
                        )
                    }
                } label: {
                    Image(systemName: "ellipsis")
                        .font(.body.weight(.semibold))
                        .foregroundStyle(RulerTheme.muted)
                        .frame(width: 44, height: 44)
                        .contentShape(Rectangle())
                }
                .accessibilityLabel(L10n.string("common_more_actions", default: "More actions"))
                .accessibilityIdentifier("history.more.\(record.id)")
            }
            .font(.subheadline.weight(.medium))
            .buttonStyle(.borderless)
        }
        .padding(.vertical, 6)
    }
}

private struct HistoryPhotoModalView: View {
    let record: MeasurementRecord
    let store: MeasurementStore
    @Binding var photoShareError: Bool
    let onShare: () -> Void
    @Environment(\.dismiss) private var dismiss
    @State private var photoImage: UIImage?
    @State private var photoLoaded = false

    private var subtitle: String {
        L10n.format(
            "history_photo_subtitle",
            default: "%@ · %@",
            RulerViewModel.modeLocalizedName(record.mode),
            record.formatted
        )
    }

    var body: some View {
        NavigationStack {
            ZStack {
                RulerTheme.ink.ignoresSafeArea()
                VStack(spacing: 12) {
                    Text(subtitle)
                        .font(.subheadline)
                        .foregroundStyle(RulerTheme.lime)
                        .padding(.top, 8)

                    Spacer(minLength: 0)

                    if let photoImage {
                        Image(uiImage: photoImage)
                            .resizable()
                            .scaledToFit()
                            .padding(.horizontal)
                            .accessibilityLabel(L10n.format(
                                "history_photo_description",
                                default: "%@: %@",
                                record.label,
                                record.formatted
                            ))
                    } else if !record.hasPhoto {
                        Text(L10n.string("history_no_photo", default: "No photo saved"))
                            .font(.body)
                            .foregroundStyle(RulerTheme.muted)
                    } else if photoLoaded {
                        Text(L10n.string("history_photo_unavailable", default: "Photo unavailable"))
                            .font(.body)
                            .foregroundStyle(RulerTheme.muted)
                    } else {
                        ProgressView()
                            .tint(RulerTheme.lime)
                    }

                    Spacer(minLength: 0)
                }
            }
            .task(id: record.id) {
                guard record.hasPhoto else {
                    photoLoaded = true
                    return
                }
                let store = self.store
                let recordId = record.id
                let loaded = await Task.detached(priority: .userInitiated) {
                    store.loadPhotoImage(id: recordId, maxSize: 1600)
                }.value
                guard !Task.isCancelled else { return }
                photoImage = loaded
                photoLoaded = true
            }
            .navigationTitle(record.label)
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button(L10n.string("common_done", default: "Done")) { dismiss() }
                        .foregroundStyle(RulerTheme.lime)
                        .accessibilityLabel(L10n.string("history_close_photo", default: "Close photo"))
                        .accessibilityIdentifier("history.photoModal.done")
                }
                ToolbarItem(placement: .primaryAction) {
                    Button(L10n.string("share_photo", default: "Share"), action: onShare)
                        .foregroundStyle(RulerTheme.lime)
                        .accessibilityIdentifier("history.photoModal.share")
                }
            }
            .alert(
                L10n.string("share_photo_error_title", default: "Could not share photo"),
                isPresented: $photoShareError
            ) {
                Button(L10n.string("common_ok", default: "OK"), role: .cancel) {}
            } message: {
                Text(L10n.string("share_photo_error_body", default: "The photo is unavailable or could not be prepared. You can still share the measurement as text."))
            }
        }
    }
}
