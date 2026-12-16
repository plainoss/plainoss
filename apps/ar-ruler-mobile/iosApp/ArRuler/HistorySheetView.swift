import ArRulerShared
import PlainOssUI
import SwiftUI
import UIKit

struct HistorySheetView: View {
    let records: [MeasurementRecord]
    let limit: Int?
    var confirmingClear: Bool = false
    var photoShareError: Bool = false
    let onRename: (String, String) -> Void
    let onCopy: (String) -> Void
    let onShareText: (String) -> Void
    let onSharePhoto: (MeasurementRecord) -> Void
    let onDelete: (String) -> Void
    let onClear: () -> Void
    var onConfirmClear: () -> Void = {}
    var onDismissClear: () -> Void = {}
    var onDismissPhotoShareError: () -> Void = {}
    let loadPhotoData: (String) -> Data?
    let onDismiss: () -> Void

    @State private var editingRecordId: String?
    @State private var renameText = ""
    @State private var viewingRecord: MeasurementRecord?
    @Environment(\.windowWidthClass) private var windowWidthClass

    private var subtitle: String {
        if let limit {
            return RulerStrings.formatted("history_subtitle", "\(records.count)", "\(limit)")
        }
        return RulerStrings.formatted("history_subtitle_no_limit", "\(records.count)")
    }

    private func recordText(_ record: MeasurementRecord) -> String {
        RulerStrings.formatted(
            "share_record_text",
            RulerStrings.modeLabel(record.mode),
            record.formatted,
            record.label
        )
    }

    private var allText: String {
        records.map(recordText).joined(separator: "\n")
    }

    var body: some View {
        NavigationStack {
            Group {
                if records.isEmpty {
                    VStack(spacing: 12) {
                        RulerMarkView()
                            .frame(width: 48, height: 48)
                        Text(RulerStrings.localized("history_empty_title"))
                            .font(.title2.weight(.semibold))
                            .foregroundStyle(RulerColors.onSurface)
                        Text(RulerStrings.localized("history_empty_body"))
                            .font(.body)
                            .foregroundStyle(RulerColors.muted)
                            .multilineTextAlignment(.center)
                    }
                    .frame(maxWidth: .infinity, maxHeight: .infinity)
                    .padding(32)
                } else {
                    ScrollView {
                        VStack(spacing: 12) {
                            if photoShareError {
                                VStack(alignment: .leading, spacing: 6) {
                                    Text(RulerStrings.localized("share_photo_error_title"))
                                        .font(.subheadline.weight(.semibold))
                                        .foregroundStyle(RulerColors.onSurface)
                                    Text(RulerStrings.localized("share_photo_error_body"))
                                        .font(.caption)
                                        .foregroundStyle(RulerColors.muted)
                                    Button(RulerStrings.localized("common_ok"), action: onDismissPhotoShareError)
                                        .font(.subheadline.weight(.semibold))
                                        .foregroundStyle(RulerColors.lime)
                                }
                                .frame(maxWidth: .infinity, alignment: .leading)
                                .padding(14)
                                .background(RulerColors.panel, in: RoundedRectangle(cornerRadius: 16, style: .continuous))
                            }

                            if confirmingClear {
                                VStack(alignment: .leading, spacing: 8) {
                                    Text(RulerStrings.localized("history_clear_title"))
                                        .font(.subheadline.weight(.semibold))
                                        .foregroundStyle(RulerColors.onSurface)
                                    Text(RulerStrings.pluralStringArg("history_clear_body", count: records.count))
                                        .font(.caption)
                                        .monospacedDigit()
                                        .foregroundStyle(RulerColors.muted)
                                    WrappingFlowLayout(spacing: 16) {
                                        Button(RulerStrings.localized("history_clear"), role: .destructive, action: onConfirmClear)
                                            .font(.subheadline.weight(.semibold))
                                        Button(RulerStrings.localized("common_cancel"), action: onDismissClear)
                                            .font(.subheadline.weight(.medium))
                                            .foregroundStyle(RulerColors.lime)
                                    }
                                }
                                .frame(maxWidth: .infinity, alignment: .leading)
                                .padding(14)
                                .background(RulerColors.panel, in: RoundedRectangle(cornerRadius: 16, style: .continuous))
                            } else {
                                WrappingFlowLayout(spacing: 16) {
                                    Button(RulerStrings.localized("history_share_all")) {
                                        onShareText(allText)
                                    }
                                    Button(RulerStrings.localized("history_copy_all")) {
                                        onCopy(allText)
                                    }
                                    Button(RulerStrings.localized("history_clear"), role: .destructive) {
                                        onClear()
                                    }
                                }
                                .frame(maxWidth: .infinity, alignment: .leading)
                                .font(.subheadline.weight(.medium))
                                .padding(.bottom, 4)
                            }

                            LazyVStack(spacing: 12) {
                                ForEach(records, id: \.id) { record in
                                    HistoryRecordCard(
                                        record: record,
                                        recordText: recordText(record),
                                        isEditing: editingRecordId == record.id,
                                        renameText: $renameText,
                                        loadPhotoData: loadPhotoData,
                                        onOpenPhoto: { viewingRecord = record },
                                        onStartRename: {
                                            renameText = record.label
                                            editingRecordId = record.id
                                        },
                                        onSaveRename: {
                                            let trimmed = renameText.trimmingCharacters(in: .whitespacesAndNewlines)
                                            if !trimmed.isEmpty {
                                                onRename(record.id, trimmed)
                                            }
                                            editingRecordId = nil
                                        },
                                        onCancelRename: { editingRecordId = nil },
                                        onSharePhoto: { onSharePhoto(record) },
                                        onCopy: { onCopy(record.formatted) },
                                        onShareText: { onShareText(recordText(record)) },
                                        onDelete: { onDelete(record.id) }
                                    )
                                }
                            }
                        }
                        .padding(.horizontal, 20)
                        .padding(.bottom, 24)
                        .frame(maxWidth: windowWidthClass == .compact ? .infinity : 640)
                        .frame(maxWidth: .infinity)
                    }
                }
            }
            .background(RulerColors.ink.ignoresSafeArea())
            .navigationTitle(RulerStrings.localized("history_title"))
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .principal) {
                    VStack(spacing: 2) {
                        Text(RulerStrings.localized("history_title"))
                            .font(.headline)
                            .foregroundStyle(RulerColors.onSurface)
                        Text(subtitle)
                            .font(.caption)
                            .monospacedDigit()
                            .foregroundStyle(RulerColors.muted)
                    }
                }
                ToolbarItem(placement: .cancellationAction) {
                    Button {
                        onDismiss()
                    } label: {
                        Image(systemName: "xmark")
                    }
                    .accessibilityLabel(RulerStrings.localized("common_close"))
                }
            }
            .navigationDestination(item: $viewingRecord) { record in
                HistoryPhotoViewer(
                    record: record,
                    loadPhotoData: loadPhotoData,
                    onShare: { onSharePhoto(record) },
                    onDismiss: { viewingRecord = nil }
                )
            }
        }
        .preferredColorScheme(.dark)
        .environment(\.colorScheme, .dark)
        .tint(RulerColors.lime)
    }
}

extension MeasurementRecord: @retroactive Identifiable {}

private struct HistoryRecordCard: View {
    let record: MeasurementRecord
    let recordText: String
    let isEditing: Bool
    @Binding var renameText: String
    let loadPhotoData: (String) -> Data?
    let onOpenPhoto: () -> Void
    let onStartRename: () -> Void
    let onSaveRename: () -> Void
    let onCancelRename: () -> Void
    let onSharePhoto: () -> Void
    let onCopy: () -> Void
    let onShareText: () -> Void
    let onDelete: () -> Void

    private static let dateFormatter: DateFormatter = {
        let f = DateFormatter()
        f.dateStyle = .medium
        f.timeStyle = .short
        return f
    }()

    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            if record.hasPhoto {
                Button(action: onOpenPhoto) {
                    PhotoThumbnailView(record: record, maxSize: 480, maxHeight: 220, loadPhotoData: loadPhotoData)
                        .clipShape(RoundedRectangle(cornerRadius: 14, style: .continuous))
                }
                .buttonStyle(.plain)
                .accessibilityLabel(RulerStrings.localized("history_open_photo"))
            } else {
                Text(RulerStrings.localized("history_no_photo"))
                    .font(.caption)
                    .foregroundStyle(RulerColors.muted)
                    .padding(.vertical, 6)
            }

            if isEditing {
                VStack(alignment: .leading, spacing: 8) {
                    TextField(RulerStrings.localized("history_rename_label"), text: $renameText)
                        .textFieldStyle(.roundedBorder)
                        .onChange(of: renameText) { _, newValue in
                            if newValue.count > 80 {
                                renameText = String(newValue.prefix(80))
                            }
                        }
                    WrappingFlowLayout(spacing: 12) {
                        Button(RulerStrings.localized("history_rename_save"), action: onSaveRename)
                            .font(.subheadline.weight(.semibold))
                            .disabled(renameText.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
                        Button(RulerStrings.localized("common_cancel"), action: onCancelRename)
                            .font(.subheadline)
                            .foregroundStyle(RulerColors.muted)
                    }
                }
            } else {
                HStack(alignment: .firstTextBaseline) {
                    Text(record.label)
                        .font(.headline)
                        .foregroundStyle(RulerColors.onSurface)
                        .lineLimit(2)
                    Spacer(minLength: 8)
                    Text(Self.dateFormatter.string(from: Date(timeIntervalSince1970: Double(record.timestamp) / 1000.0)))
                        .font(.caption2)
                        .monospacedDigit()
                        .foregroundStyle(RulerColors.muted)
                }
            }

            Text(record.formatted)
                .font(.title.weight(.semibold))
                .monospacedDigit()
                .foregroundStyle(RulerColors.lime)

            WrappingFlowLayout(spacing: 16) {
                Button(RulerStrings.localized("history_rename"), action: onStartRename)
                if record.hasPhoto {
                    Button(RulerStrings.localized("share_photo"), action: onSharePhoto)
                }
            }
            .font(.subheadline.weight(.medium))

            HStack {
                Text(
                    RulerStrings.historyRecordSummary(mode: record.mode, pointCount: record.points.count)
                )
                .font(.caption)
                .monospacedDigit()
                .foregroundStyle(RulerColors.muted)
                Spacer()
                Button(RulerStrings.localized("common_copy"), action: onCopy)
                    .font(.subheadline)
                Button(RulerStrings.localized("share_text"), action: onShareText)
                    .font(.subheadline)
                Button(role: .destructive, action: onDelete) {
                    Image(systemName: "trash")
                        .font(.subheadline)
                        .frame(minWidth: 32, minHeight: 32)
                }
                .accessibilityLabel(RulerStrings.formatted("history_delete_description", record.formatted))
            }
        }
        .padding(16)
        // Elevated card surface (Panel) over darker sheet background (Ink).
        .background(RulerColors.panel, in: RoundedRectangle(cornerRadius: 20, style: .continuous))
    }
}

struct PhotoThumbnailView: View {
    let record: MeasurementRecord
    let maxSize: Int
    let maxHeight: CGFloat
    let loadPhotoData: (String) -> Data?

    @State private var image: UIImage?
    @State private var loaded = false

    var body: some View {
        let isThumbnail = maxHeight.isFinite
        ZStack {
            if let image {
                Image(uiImage: image)
                    .resizable()
                    .scaledToFit()
                    .frame(maxWidth: .infinity, maxHeight: maxHeight)
                    .accessibilityLabel(RulerStrings.formatted("history_photo_description", record.label, record.formatted))
            } else if !loaded {
                ProgressView()
            } else {
                Text(RulerStrings.localized("history_photo_unavailable"))
                    .font(.caption)
                    .foregroundStyle(RulerColors.muted)
                    .padding(12)
            }
        }
        // Reserve explicit bounds before async thumbnail decode so CLS stays 0.
        .frame(maxWidth: .infinity)
        .frame(height: isThumbnail ? min(180, maxHeight) : nil)
        .frame(maxHeight: isThumbnail ? maxHeight : .infinity)
        .background(isThumbnail ? RulerColors.ink.opacity(0.45) : .clear)
        .task(id: "\(record.id)-\(maxSize)") {
            let id = record.id
            let targetSize = maxSize
            let result = await Task.detached(priority: .userInitiated) { () -> UIImage? in
                guard let data = loadPhotoData(id) else { return nil }
                return PhotoThumbnailLoader.loadThumbnail(data: data, maxSize: targetSize)
            }.value
            image = result
            loaded = true
        }
    }
}

struct HistoryPhotoViewer: View {
    let record: MeasurementRecord
    let loadPhotoData: (String) -> Data?
    let onShare: () -> Void
    let onDismiss: () -> Void

    var body: some View {
        VStack(spacing: 16) {
            PhotoThumbnailView(record: record, maxSize: 1600, maxHeight: .infinity, loadPhotoData: loadPhotoData)
                .frame(maxWidth: .infinity, maxHeight: .infinity)
                .padding(.horizontal, 12)
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .background(RulerColors.ink.ignoresSafeArea())
        .navigationBarTitleDisplayMode(.inline)
        .toolbar {
            ToolbarItem(placement: .principal) {
                VStack(spacing: 2) {
                    Text(record.label)
                        .font(.headline)
                        .foregroundStyle(RulerColors.onSurface)
                    Text(
                        RulerStrings.formatted(
                            "history_photo_subtitle",
                            RulerStrings.modeLabel(record.mode),
                            record.formatted
                        )
                    )
                    .font(.caption)
                    .monospacedDigit()
                    .foregroundStyle(RulerColors.lime)
                }
            }
            ToolbarItem(placement: .topBarTrailing) {
                Button(action: onShare) {
                    Label(RulerStrings.localized("share_photo"), systemImage: "square.and.arrow.up")
                }
            }
        }
    }
}
