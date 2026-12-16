import ArRulerShared
import CoreGraphics
import ImageIO
import UIKit

/// Renders the saved measurement photo directly from the captured `UIImage` using native
/// CoreGraphics / `UIGraphicsImageRenderer` (`scale = 1.0`), avoiding double JPEG encoding.
enum MeasurementPhotoRenderer {
    static func renderJpeg(
        image: UIImage,
        frame: ArFrame,
        record: MeasurementRecord,
        displayScale: CGFloat
    ) -> Data? {
        guard frame.width > 0, frame.height > 0 else { return nil }
        let frameWidth = CGFloat(frame.width)
        let frameHeight = CGFloat(frame.height)
        let scale = min(1.0, 1600.0 / max(frameWidth, frameHeight))
        let width = max(1, Int((frameWidth * scale).rounded()))
        let height = max(1, Int((frameHeight * scale).rounded()))
        let size = CGSize(width: width, height: height)
        let photoDensity = max(1.0, displayScale) * scale

        let segmentTexts: [Int: String] = Dictionary(
            uniqueKeysWithValues: MeasurementKt.measuredSegments(mode: record.mode, points: record.points).map { segment in
                let formattedLength = UnitsKt.formatDistance(meters: segment.length, unit: record.unit, decimals: 2)
                let text = RulerStrings.formatted(
                    "measure_segment_label",
                    "\(segment.startIndex + 1)",
                    "\(segment.endIndex + 1)",
                    formattedLength
                )
                return (Int(segment.startIndex), text)
            }
        )

        let summary: String = {
            if record.mode == .distance && record.points.count > 2 {
                return RulerStrings.pluralStringArg("measure_distance_count", count: record.points.count / 2)
            } else if record.mode == .path {
                return RulerStrings.formatted("measure_photo_path_total", record.formatted)
            } else {
                return RulerStrings.formatted("measure_photo_summary", RulerStrings.modeLabel(record.mode), record.formatted)
            }
        }()

        let projection = MeasurementProjectionKt.projectMeasurement(
            mode: record.mode,
            points: frame.clipPoints,
            width: frame.width,
            height: frame.height,
            target: nil,
            preview: false,
            selectedPointIndex: nil,
            viewingArea: ViewportRect(left: 0.0, top: 0.0, right: Double(frame.width), bottom: Double(frame.height)),
            minimumLengthPixels: 4.0,
            areaClosed: frame.areaClosed
        )

        let preferredLang = Bundle.main.preferredLocalizations.first ?? Locale.current.language.languageCode?.identifier ?? "en"
        let isRTL = Locale.characterDirection(forLanguage: preferredLang) == .rightToLeft

        let format = UIGraphicsImageRendererFormat()
        format.scale = 1.0
        format.opaque = true
        let renderer = UIGraphicsImageRenderer(size: size, format: format)

        let rendered = renderer.image { ctx in
            let cg = ctx.cgContext
            image.draw(in: CGRect(origin: .zero, size: size))

            drawMeasurementOverlay(
                cg: cg,
                size: size,
                frame: frame,
                mode: record.mode,
                projection: projection,
                segmentTexts: segmentTexts,
                areaClosed: frame.areaClosed,
                photoDensity: photoDensity
            )

            // Footer bar and text are sized in raw photo pixels (density = 1.0).
            let textSize = min(48.0, max(18.0, size.width * 0.045))
            let footerHeight = textSize * 2.5
            let footerRect = CGRect(x: 0, y: size.height - footerHeight, width: size.width, height: footerHeight)
            cg.setFillColor(RulerColors.uiFooter.cgColor)
            cg.fill(footerRect)

            let font = UIFont.systemFont(ofSize: textSize, weight: .regular)
            let paragraph = NSMutableParagraphStyle()
            paragraph.lineBreakMode = .byTruncatingTail
            paragraph.alignment = isRTL ? .right : .left
            let attributes: [NSAttributedString.Key: Any] = [
                .font: font,
                .foregroundColor: UIColor.white,
                .paragraphStyle: paragraph,
            ]
            let maxTextWidth = max(1.0, size.width - textSize)
            let attrStr = NSAttributedString(string: summary, attributes: attributes)
            let measured = attrStr.boundingRect(
                with: CGSize(width: maxTextWidth, height: footerHeight),
                options: [.usesLineFragmentOrigin, .usesFontLeading],
                context: nil
            )
            let drawWidth = min(maxTextWidth, ceil(measured.width))
            let textX = isRTL ? (size.width - textSize * 0.5 - drawWidth) : (textSize * 0.5)
            let baselineY = size.height - textSize * 0.8
            let topY = baselineY - font.ascender
            attrStr.draw(
                with: CGRect(x: textX, y: topY, width: maxTextWidth, height: ceil(measured.height)),
                options: [.usesLineFragmentOrigin, .usesFontLeading],
                context: nil
            )
        }

        return rendered.jpegData(compressionQuality: 0.88)
    }

    private static func drawMeasurementOverlay(
        cg: CGContext,
        size: CGSize,
        frame: ArFrame,
        mode: MeasurementMode,
        projection: MeasurementProjection,
        segmentTexts: [Int: String],
        areaClosed: Bool,
        photoDensity: CGFloat
    ) {
        guard frame.width > 0, frame.height > 0, frame.mode == mode else { return }
        let scaleX = size.width / CGFloat(frame.width)
        let scaleY = size.height / CGFloat(frame.height)
        func pos(_ pt: ViewportPoint) -> CGPoint {
            CGPoint(x: CGFloat(pt.x) * scaleX, y: CGFloat(pt.y) * scaleY)
        }

        let accent = (frame.tracking && frame.anchorsTracking) ? RulerColors.uiLime : RulerColors.uiMuted

        cg.saveGState()
        cg.clip(to: CGRect(origin: .zero, size: size))

        // Area fill polygon
        if mode == .area && projection.fillPolygon.count >= 3 {
            let poly = projection.fillPolygon.map(pos)
            cg.beginPath()
            cg.move(to: poly[0])
            for pt in poly.dropFirst() {
                cg.addLine(to: pt)
            }
            cg.closePath()
            cg.setFillColor(accent.withAlphaComponent(areaClosed ? 0.26 : 0.18).cgColor)
            cg.fillPath()
        }

        // Segments
        for segment in projection.segments {
            cg.saveGState()
            cg.setStrokeColor((segment.isPreview ? accent.withAlphaComponent(0.8) : accent).cgColor)
            cg.setLineWidth((segment.isPreview ? 2.0 : 3.0) * photoDensity)
            cg.setLineCap(.round)
            if segment.isPreview {
                cg.setLineDash(phase: 0, lengths: [8.0 * photoDensity, 5.0 * photoDensity])
            }
            cg.move(to: pos(segment.start))
            cg.addLine(to: pos(segment.end))
            cg.strokePath()
            cg.restoreGState()
        }

        // Point markers + point index labels (no angle arcs)
        for (index, maybePoint) in projection.points.enumerated() {
            guard let point = maybePoint as? ViewportPoint else { continue }
            let p = pos(point)
            let outerR = 8.0 * photoDensity
            let innerR = 5.0 * photoDensity
            cg.setFillColor(RulerColors.uiInk.cgColor)
            cg.fillEllipse(in: CGRect(x: p.x - outerR, y: p.y - outerR, width: outerR * 2, height: outerR * 2))
            cg.setFillColor(accent.cgColor)
            cg.fillEllipse(in: CGRect(x: p.x - innerR, y: p.y - innerR, width: innerR * 2, height: innerR * 2))

            drawCenteredLabel(
                "\(index + 1)",
                centerX: p.x,
                baselineY: p.y - 14.0 * photoDensity,
                fontSize: 12.0 * photoDensity,
                shadowRadius: 4.0 * photoDensity,
                maxWidth: size.width
            )
        }

        // Segment length labels
        let topMargin = 22.0 * photoDensity
        let bottomMargin = size.height - 8.0 * photoDensity
        if size.height >= 30.0 * photoDensity {
            for segment in projection.segments {
                guard let text = segmentTexts[Int(segment.startIndex)] else { continue }
                let a = pos(segment.start)
                let b = pos(segment.end)
                let mid = CGPoint(x: (a.x + b.x) / 2.0, y: (a.y + b.y) / 2.0)
                let clampedY = min(bottomMargin, max(topMargin, mid.y - 16.0 * photoDensity))
                drawCenteredLabel(
                    text,
                    centerX: mid.x,
                    baselineY: clampedY,
                    fontSize: 16.0 * photoDensity,
                    shadowRadius: 6.0 * photoDensity,
                    maxWidth: size.width
                )
            }
        }

        cg.restoreGState()
    }

    private static func drawCenteredLabel(
        _ text: String,
        centerX: CGFloat,
        baselineY: CGFloat,
        fontSize: CGFloat,
        shadowRadius: CGFloat,
        maxWidth: CGFloat
    ) {
        let shadow = NSShadow()
        shadow.shadowColor = UIColor.black
        shadow.shadowOffset = CGSize(width: 0, height: 1)
        shadow.shadowBlurRadius = shadowRadius

        let font = UIFont.systemFont(ofSize: fontSize, weight: .regular)
        let attributes: [NSAttributedString.Key: Any] = [
            .font: font,
            .foregroundColor: UIColor.white,
            .shadow: shadow,
        ]
        let attr = NSAttributedString(string: text, attributes: attributes)
        let measured = attr.size()
        let halfW = min(measured.width, maxWidth) / 2.0
        let clampedCenterX = min(maxWidth - halfW, max(halfW, centerX))
        let topLeft = CGPoint(x: clampedCenterX - measured.width / 2.0, y: baselineY - font.ascender)
        attr.draw(at: topLeft)
    }
}

/// Decodes saved measurement JPEG thumbnails efficiently using ImageIO (`CGImageSourceCreateThumbnailAtIndex`).
enum PhotoThumbnailLoader {
    static func loadThumbnail(data: Data, maxSize: Int) -> UIImage? {
        guard !data.isEmpty else { return nil }
        guard let source = CGImageSourceCreateWithData(data as CFData, nil) else { return nil }
        let targetMax = max(1, maxSize * 2)
        let options: [CFString: Any] = [
            kCGImageSourceCreateThumbnailFromImageAlways: true,
            kCGImageSourceCreateThumbnailWithTransform: true,
            kCGImageSourceThumbnailMaxPixelSize: targetMax,
            kCGImageSourceShouldCacheImmediately: true,
        ]
        guard let cgImage = CGImageSourceCreateThumbnailAtIndex(source, 0, options as CFDictionary) else {
            return UIImage(data: data)
        }
        return UIImage(cgImage: cgImage)
    }
}
