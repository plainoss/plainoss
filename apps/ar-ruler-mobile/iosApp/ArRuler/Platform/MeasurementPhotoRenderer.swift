import UIKit
import ArRulerCore

/// Renders the projected measurement overlay and summary footer onto a captured camera JPEG.
public enum MeasurementPhotoRenderer {
    public static func render(
        cameraJpeg: Data,
        frame: ArFrameSnapshot,
        record: MeasurementRecord,
        summary: String,
        segmentLabels: [Int: String]
    ) -> Data? {
        guard let baseImage = UIImage(data: cameraJpeg),
              frame.width > 0, frame.height > 0 else {
            return nil
        }

        let maxSide: CGFloat = 1600
        let scale = min(1.0, maxSide / CGFloat(max(frame.width, frame.height)))
        let targetSize = CGSize(
            width: max(1, (CGFloat(frame.width) * scale).rounded()),
            height: max(1, (CGFloat(frame.height) * scale).rounded())
        )
        let format = UIGraphicsImageRendererFormat()
        format.scale = 1.0

        let rendered = UIGraphicsImageRenderer(size: targetSize, format: format).image { ctx in
            let cg = ctx.cgContext
            baseImage.draw(in: CGRect(origin: .zero, size: targetSize))

            let sx = targetSize.width / CGFloat(frame.width)
            let sy = targetSize.height / CGFloat(frame.height)
            let proj = projectMeasurement(
                mode: record.mode,
                points: frame.clipPoints,
                width: frame.width,
                height: frame.height,
                areaClosed: frame.areaClosed
            )
            let lime = UIColor(red: 0xD3 / 255.0, green: 0xF8 / 255.0, blue: 0x8B / 255.0, alpha: 1.0)
            let ink = UIColor(red: 0x10 / 255.0, green: 0x15 / 255.0, blue: 0x12 / 255.0, alpha: 1.0)

            func pos(_ p: ViewportPoint) -> CGPoint {
                CGPoint(x: CGFloat(p.x) * sx, y: CGFloat(p.y) * sy)
            }

            // Fill polygon for area
            if record.mode == .area && proj.fillPolygon.count >= 3 {
                cg.saveGState()
                cg.setFillColor(lime.withAlphaComponent(frame.areaClosed ? 0.26 : 0.18).cgColor)
                let pts = proj.fillPolygon.map(pos)
                cg.move(to: pts[0])
                for p in pts.dropFirst() { cg.addLine(to: p) }
                cg.closePath()
                cg.fillPath()
                cg.restoreGState()
            }

            // Segments
            for seg in proj.segments {
                cg.saveGState()
                cg.setStrokeColor((seg.isPreview ? lime.withAlphaComponent(0.8) : lime).cgColor)
                cg.setLineWidth(seg.isPreview ? 2.5 : 4.0)
                cg.setLineCap(.round)
                if seg.isPreview {
                    cg.setLineDash(phase: 0, lengths: [10, 6])
                }
                cg.move(to: pos(seg.start))
                cg.addLine(to: pos(seg.end))
                cg.strokePath()
                cg.restoreGState()
            }

            // Numbered point markers
            let markerFont = UIFont.systemFont(ofSize: max(12, targetSize.width * 0.022), weight: .semibold)
            let shadow = NSShadow()
            shadow.shadowColor = UIColor.black
            shadow.shadowBlurRadius = 6
            shadow.shadowOffset = CGSize(width: 0, height: 1)

            for (idx, pt) in proj.points.enumerated() {
                guard let pt else { continue }
                let center = pos(pt)
                cg.setFillColor(ink.cgColor)
                cg.fillEllipse(in: CGRect(x: center.x - 10, y: center.y - 10, width: 20, height: 20))
                cg.setFillColor(lime.cgColor)
                cg.fillEllipse(in: CGRect(x: center.x - 6, y: center.y - 6, width: 12, height: 12))

                let label = "\(idx + 1)" as NSString
                let attrs: [NSAttributedString.Key: Any] = [
                    .font: markerFont,
                    .foregroundColor: UIColor.white,
                    .shadow: shadow,
                ]
                let size = label.size(withAttributes: attrs)
                label.draw(
                    at: CGPoint(x: center.x - size.width / 2, y: center.y - size.height - 12),
                    withAttributes: attrs
                )
            }

            // Segment length labels
            let segFont = UIFont.systemFont(ofSize: max(14, targetSize.width * 0.026), weight: .medium)
            let segAttrs: [NSAttributedString.Key: Any] = [
                .font: segFont,
                .foregroundColor: UIColor.white,
                .shadow: shadow,
            ]
            for seg in proj.segments {
                guard let text = segmentLabels[seg.startIndex] as NSString? else { continue }
                let a = pos(seg.start)
                let b = pos(seg.end)
                let mid = CGPoint(x: (a.x + b.x) / 2, y: (a.y + b.y) / 2)
                let size = text.size(withAttributes: segAttrs)
                let x = min(max(8, mid.x - size.width / 2), targetSize.width - size.width - 8)
                let y = min(max(12, mid.y - size.height - 10), targetSize.height - 120)
                text.draw(at: CGPoint(x: x, y: y), withAttributes: segAttrs)
            }

            // Summary footer bar
            let textSize = min(max(targetSize.width * 0.045, 18), 48)
            let footerHeight = textSize * 2.5
            cg.setFillColor(UIColor(red: 10/255, green: 20/255, blue: 15/255, alpha: 0.78).cgColor)
            cg.fill(CGRect(x: 0, y: targetSize.height - footerHeight, width: targetSize.width, height: footerHeight))

            let footerFont = UIFont.systemFont(ofSize: textSize, weight: .semibold)
            let footerAttrs: [NSAttributedString.Key: Any] = [
                .font: footerFont,
                .foregroundColor: UIColor.white,
            ]
            let footerText = summary as NSString
            let footerSize = footerText.size(withAttributes: footerAttrs)
            footerText.draw(
                at: CGPoint(x: textSize * 0.5, y: targetSize.height - footerHeight / 2 - footerSize.height / 2),
                withAttributes: footerAttrs
            )
        }
        return rendered.jpegData(compressionQuality: 0.92)
    }
}
