import SwiftUI
import TunerCore

struct HeadstockView: View {
    let tuning: Tuning
    let naming: NoteNaming
    let active: Int?
    let done: [Bool]
    let leftHanded: Bool
    let onSelect: (Int) -> Void
    let onPlay: (Int) -> Void
    var expanded: Bool = false
    var horizontalCompact: Bool = false
    var a4: Int = Int(Pitches.defaultA4)

    var body: some View {
        if tuning.strings == 6 && !horizontalCompact {
            ThreePlusThreeHeadstock(
                tuning: tuning,
                naming: naming,
                active: active,
                done: done,
                leftHanded: leftHanded,
                expanded: expanded,
                a4: a4,
                onSelect: onSelect,
                onPlay: onPlay
            )
        } else {
            PegRowHeadstock(
                tuning: tuning,
                naming: naming,
                active: active,
                done: done,
                leftHanded: leftHanded,
                expanded: expanded,
                horizontalCompact: horizontalCompact,
                a4: a4,
                onSelect: onSelect,
                onPlay: onPlay
            )
        }
    }
}

private struct ThreePlusThreeHeadstock: View {
    let tuning: Tuning
    let naming: NoteNaming
    let active: Int?
    let done: [Bool]
    let leftHanded: Bool
    let expanded: Bool
    let a4: Int
    let onSelect: (Int) -> Void
    let onPlay: (Int) -> Void

    @Environment(\.tunerColors) private var colors

    private let bassSide: [Int] = [2, 1, 0]
    private let trebleSide: [Int] = [3, 4, 5]
    private let boneNut = Color(red: 0xC9 / 255, green: 0xC2 / 255, blue: 0xB0 / 255)

    var body: some View {
        GeometryReader { geo in
            let w = geo.size.width
            let h = geo.size.height
            let hsH = expanded ? min(h, max(340, w * 1.24)) : h
            let yOffset = expanded ? max(0, (h - hsH) / 2) : 0
            let cardW = min(w * 0.30, 128)
            let cardH = min(hsH * 0.21, 88)
            let pegX = expanded ? max(cardW / 2 + 4, w * 0.16) : w * 0.20
            let rowYs: [CGFloat] = expanded
                ? [yOffset + hsH * 0.22, yOffset + hsH * 0.47, yOffset + hsH * 0.72]
                : [28, 80, 132]
            let bassLeft = !leftHanded
            let sideX: (Bool) -> CGFloat = { $0 ? pegX : w - pegX }
            let palette = colors

            ZStack(alignment: .topLeading) {
                Canvas { context, size in
                    let mid = size.width / 2
                    let half = expanded ? min(size.width * 0.145, hsH * 0.175) : size.width * 0.13
                    let nutY = expanded ? (yOffset + hsH * 0.84) : (size.height - 8)
                    let bottomY = expanded ? min(size.height - 4, yOffset + hsH * 0.96) : nutY

                    if expanded {
                        let topY = yOffset + hsH * 0.04
                        let shoulderY = yOffset + hsH * 0.15
                        let lowerY = yOffset + hsH * 0.74

                        var neckPath = Path()
                        neckPath.move(to: CGPoint(x: mid - half * 0.70, y: nutY))
                        neckPath.addLine(to: CGPoint(x: mid - half * 0.68, y: bottomY))
                        neckPath.addLine(to: CGPoint(x: mid + half * 0.68, y: bottomY))
                        neckPath.addLine(to: CGPoint(x: mid + half * 0.70, y: nutY))
                        neckPath.closeSubpath()
                        context.fill(neckPath, with: .color(palette.background.opacity(palette.isDark ? 0.85 : 0.75)))
                        context.stroke(neckPath, with: .color(palette.track.opacity(0.6)), lineWidth: 1.2)

                        let neckSpan = bottomY - nutY
                        for fretRatio in [0.38, 0.74] {
                            let fy = nutY + neckSpan * fretRatio
                            var fret = Path()
                            fret.move(to: CGPoint(x: mid - half * 0.68, y: fy))
                            fret.addLine(to: CGPoint(x: mid + half * 0.68, y: fy))
                            context.stroke(fret, with: .color(palette.track.opacity(0.55)), lineWidth: 1.4)
                        }

                        var bodyPath = Path()
                        bodyPath.move(to: CGPoint(x: mid - half * 0.70, y: nutY))
                        bodyPath.addLine(to: CGPoint(x: mid - half * 0.96, y: lowerY))
                        bodyPath.addQuadCurve(
                            to: CGPoint(x: mid - half * 1.14, y: shoulderY),
                            control: CGPoint(x: mid - half * 1.16, y: (lowerY + shoulderY) / 2)
                        )
                        bodyPath.addQuadCurve(
                            to: CGPoint(x: mid - half * 0.36, y: topY),
                            control: CGPoint(x: mid - half * 1.05, y: topY)
                        )
                        bodyPath.addQuadCurve(
                            to: CGPoint(x: mid + half * 0.36, y: topY),
                            control: CGPoint(x: mid, y: topY + 6)
                        )
                        bodyPath.addQuadCurve(
                            to: CGPoint(x: mid + half * 1.14, y: shoulderY),
                            control: CGPoint(x: mid + half * 1.05, y: topY)
                        )
                        bodyPath.addQuadCurve(
                            to: CGPoint(x: mid + half * 0.96, y: lowerY),
                            control: CGPoint(x: mid + half * 1.16, y: (lowerY + shoulderY) / 2)
                        )
                        bodyPath.addLine(to: CGPoint(x: mid + half * 0.70, y: nutY))
                        bodyPath.closeSubpath()

                        let headstockFill = Gradient(colors: [
                            palette.surface2,
                            palette.isDark ? palette.background.opacity(0.92) : palette.surface2.opacity(0.85),
                        ])
                        context.fill(
                            bodyPath,
                            with: .linearGradient(
                                headstockFill,
                                startPoint: CGPoint(x: mid, y: topY),
                                endPoint: CGPoint(x: mid, y: nutY)
                            )
                        )
                        context.stroke(bodyPath, with: .color(palette.track.opacity(0.85)), lineWidth: 1.6)
                    } else {
                        var bodyPath = Path()
                        bodyPath.move(to: CGPoint(x: mid - half * 0.85, y: nutY))
                        bodyPath.addLine(to: CGPoint(x: mid - half * 1.05, y: 44))
                        bodyPath.addQuadCurve(
                            to: CGPoint(x: mid, y: 2),
                            control: CGPoint(x: mid - half * 1.1, y: 4)
                        )
                        bodyPath.addQuadCurve(
                            to: CGPoint(x: mid + half * 1.05, y: 44),
                            control: CGPoint(x: mid + half * 1.1, y: 4)
                        )
                        bodyPath.addLine(to: CGPoint(x: mid + half * 0.85, y: nutY))
                        bodyPath.closeSubpath()
                        context.fill(bodyPath, with: .color(palette.isDark ? palette.surface : palette.surface2))
                        context.stroke(bodyPath, with: .color(palette.track), lineWidth: 1.5)
                    }

                    let nutL = mid - half * (expanded ? 0.64 : 0.7)
                    let nutR = mid + half * (expanded ? 0.64 : 0.7)
                    var nutPath = Path()
                    nutPath.move(to: CGPoint(x: nutL - 4, y: nutY))
                    nutPath.addLine(to: CGPoint(x: nutR + 4, y: nutY))
                    context.stroke(nutPath, with: .color(boneNut), style: StrokeStyle(lineWidth: expanded ? 5.5 : 5, lineCap: .round))

                    func drawString(index: Int, slot: Int, left: Bool) {
                        let postX = left ? mid - half * (expanded ? 0.62 : 0.75) : mid + half * (expanded ? 0.62 : 0.75)
                        let y = rowYs[slot]
                        let order = leftHanded ? (5 - index) : index
                        let nx = nutL + (nutR - nutL) * CGFloat(order) / 5.0
                        let isDone = index < done.count && done[index]
                        let isActive = active == index
                        let stringColor = isDone ? palette.tuned : (isActive ? palette.onSurface : palette.track)

                        var strPath = Path()
                        strPath.move(to: CGPoint(x: postX, y: y))
                        strPath.addLine(to: CGPoint(x: nx, y: nutY))
                        if expanded {
                            strPath.addLine(to: CGPoint(x: nx, y: bottomY))
                        }
                        context.stroke(strPath, with: .color(stringColor), lineWidth: isActive ? 2.0 : 1.1)

                        let pegEdgeX = expanded ? (left ? sideX(true) + cardW / 2 - 2 : sideX(false) - cardW / 2 + 2) : sideX(left)
                        let edgeX = expanded ? (left ? postX - 6 : postX + 6) : (left ? postX - 8 : postX + 8)
                        var link = Path()
                        link.move(to: CGPoint(x: pegEdgeX, y: y))
                        link.addLine(to: CGPoint(x: edgeX, y: y))
                        context.stroke(
                            link,
                            with: .color(isActive ? palette.onSurface : palette.track),
                            lineWidth: isActive ? 2.2 : 1.6
                        )

                        if expanded {
                            let postRing = CGRect(x: postX - 6.5, y: y - 6.5, width: 13, height: 13)
                            context.fill(Path(ellipseIn: postRing), with: .color(palette.surface))
                            context.stroke(
                                Path(ellipseIn: postRing),
                                with: .color(isDone ? palette.tuned : (isActive ? palette.onSurface : palette.track)),
                                lineWidth: 1.6
                            )
                            let eye = CGRect(x: postX - 2.8, y: y - 2.8, width: 5.6, height: 5.6)
                            context.fill(Path(ellipseIn: eye), with: .color(isDone ? palette.tuned : palette.muted))
                        }
                    }

                    for (slot, index) in bassSide.enumerated() {
                        drawString(index: index, slot: slot, left: bassLeft)
                    }
                    for (slot, index) in trebleSide.enumerated() {
                        drawString(index: index, slot: slot, left: !bassLeft)
                    }
                }

                ForEach(0..<3, id: \.self) { slot in
                    let bIdx = bassSide[slot]
                    pegView(index: bIdx, checkLeft: bassLeft, cardSize: CGSize(width: cardW, height: cardH))
                        .position(x: sideX(bassLeft), y: rowYs[slot])

                    let tIdx = trebleSide[slot]
                    pegView(index: tIdx, checkLeft: !bassLeft, cardSize: CGSize(width: cardW, height: cardH))
                        .position(x: sideX(!bassLeft), y: rowYs[slot])
                }
            }
        }
        .frame(maxWidth: expanded ? .infinity : 420)
        .frame(minHeight: expanded ? 220 : 176, maxHeight: expanded ? .infinity : 176)
    }

    @ViewBuilder
    private func pegView(index: Int, checkLeft: Bool, cardSize: CGSize) -> some View {
        let midi = tuning.notes[index]
        let number = tuning.stringNumber(index)
        let letter = naming.letter(NoteName.of(midi).pitchClass)
        let noteName = naming.name(midi)
        let hzText = TunerDisplayMath.hzText(Pitches.hz(midi, a4: Double(a4)))
        let isDone = index < done.count && done[index]
        let isActive = active == index
        let label = TunerStrings.stringA11y(number: number, noteName: noteName, done: isDone)

        if expanded {
            RackPegCard(
                index: index,
                noteName: noteName,
                hzText: hzText,
                number: number,
                isDone: isDone,
                isActive: isActive,
                label: label,
                onSelect: { onSelect(index) },
                onPlay: { onPlay(index) }
            )
            .frame(width: cardSize.width, height: cardSize.height)
        } else {
            PegButton(
                letter: letter,
                number: number,
                isDone: isDone,
                isActive: isActive,
                checkLeft: checkLeft,
                label: label,
                onSelect: { onSelect(index) },
                onPlay: { onPlay(index) }
            )
            .accessibilityIdentifier("headstock.peg.\(index)")
        }
    }
}

private struct RackPegCard: View {
    let index: Int
    let noteName: String
    let hzText: String
    let number: Int
    let isDone: Bool
    let isActive: Bool
    let label: String
    let onSelect: () -> Void
    let onPlay: () -> Void

    @Environment(\.tunerColors) private var colors

    var body: some View {
        ZStack {
            RoundedRectangle(cornerRadius: 16, style: .continuous)
                .fill(colors.surface2)
                .overlay(
                    RoundedRectangle(cornerRadius: 16, style: .continuous)
                        .fill(isDone ? colors.tuned.opacity(0.20) : .clear)
                )
                .overlay(
                    RoundedRectangle(cornerRadius: 16, style: .continuous)
                        .strokeBorder(
                            isActive ? colors.onSurface : (isDone ? colors.tuned : colors.track.opacity(0.65)),
                            lineWidth: isActive ? 2.5 : 1.5
                        )
                )
            VStack(spacing: 2) {
                Text(noteName)
                    .font(.system(size: 20, weight: .black))
                    .foregroundStyle(isDone ? colors.tuned : colors.onSurface)
                    .lineLimit(1)
                    .minimumScaleFactor(0.75)
                Text(hzText)
                    .font(.system(size: 11, design: .monospaced))
                    .foregroundStyle(colors.muted)
                    .lineLimit(1)
            }
            .padding(.horizontal, 6)
        }
        .overlay(alignment: .topLeading) {
            HStack(spacing: 4) {
                Text("\(number)")
                    .font(.system(size: 10, weight: .bold, design: .monospaced))
                    .foregroundStyle(isActive ? colors.onSurface : colors.muted)
                    .padding(.horizontal, 6)
                    .padding(.vertical, 2)
                    .background(Capsule(style: .continuous).fill(colors.surface.opacity(0.75)))
                if isDone {
                    Image(systemName: "checkmark")
                        .font(.system(size: 11, weight: .bold))
                        .foregroundStyle(colors.tuned)
                }
            }
            .padding(6)
        }
        .frame(minWidth: 44, minHeight: 44)
        .contentShape(RoundedRectangle(cornerRadius: 16, style: .continuous))
        .onTapGesture(perform: onSelect)
        .onLongPressGesture(perform: onPlay)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(label)
        .accessibilityAddTraits(isActive ? [.isButton, .isSelected] : [.isButton])
        .accessibilityAction(named: TunerStrings.localized("play_tone"), onPlay)
        .accessibilityIdentifier("headstock.peg.\(index)")
        .overlay(alignment: .topTrailing) {
            Button(action: onPlay) {
                Image(systemName: "speaker.wave.2")
                    .font(.system(size: 11, weight: .semibold))
                    .foregroundStyle(colors.onSurface)
                    .frame(width: 26, height: 26)
                    .background(Circle().fill(colors.surface))
                    .overlay(Circle().strokeBorder(colors.track.opacity(0.4), lineWidth: 1))
                    .frame(width: 44, height: 44)
                    .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .accessibilityLabel("\(TunerStrings.localized("play_tone")): \(noteName)")
            .accessibilityIdentifier("headstock.peg.play.\(index)")
        }
    }
}

private struct RackStringRowCard: View {
    let index: Int
    let noteName: String
    let hzText: String
    let number: Int
    let isDone: Bool
    let isActive: Bool
    let label: String
    let onSelect: () -> Void
    let onPlay: () -> Void

    @Environment(\.tunerColors) private var colors

    var body: some View {
        HStack(spacing: 12) {
            ZStack {
                Circle()
                    .fill(isDone ? colors.tuned.opacity(0.22) : colors.surface)
                    .overlay(
                        Circle().strokeBorder(isDone ? colors.tuned : colors.track.opacity(0.5), lineWidth: 1.2)
                    )
                Text("\(number)")
                    .font(.system(size: 14, weight: .bold, design: .monospaced))
                    .foregroundStyle(isDone ? colors.tuned : colors.onSurface)
            }
            .frame(width: 36, height: 36)

            VStack(alignment: .leading, spacing: 2) {
                Text(noteName)
                    .font(.system(size: 22, weight: .black))
                    .foregroundStyle(isDone ? colors.tuned : colors.onSurface)
                    .lineLimit(1)
                Text(hzText)
                    .font(.system(size: 12, design: .monospaced))
                    .foregroundStyle(colors.muted)
                    .lineLimit(1)
            }

            Spacer(minLength: 8)

            if isDone {
                Image(systemName: "checkmark.circle.fill")
                    .font(.system(size: 18))
                    .foregroundStyle(colors.tuned)
            }

            Button(action: onPlay) {
                Image(systemName: "speaker.wave.2")
                    .font(.system(size: 14, weight: .semibold))
                    .foregroundStyle(colors.onSurface)
                    .frame(width: 44, height: 44)
                    .background(Circle().fill(colors.surface))
                    .overlay(Circle().strokeBorder(colors.track.opacity(0.4), lineWidth: 1))
            }
            .buttonStyle(.plain)
            .accessibilityLabel("\(TunerStrings.localized("play_tone")): \(noteName)")
            .accessibilityIdentifier("headstock.peg.play.\(index)")
        }
        .padding(.horizontal, 14)
        .frame(maxWidth: .infinity, minHeight: 56, maxHeight: 132)
        .background(
            RoundedRectangle(cornerRadius: 16, style: .continuous)
                .fill(colors.surface2)
                .overlay(
                    RoundedRectangle(cornerRadius: 16, style: .continuous)
                        .fill(isDone ? colors.tuned.opacity(0.18) : .clear)
                )
        )
        .overlay(
            RoundedRectangle(cornerRadius: 16, style: .continuous)
                .strokeBorder(
                    isActive ? colors.onSurface : (isDone ? colors.tuned : colors.track.opacity(0.55)),
                    lineWidth: isActive ? 2.5 : 1.2
                )
        )
        .contentShape(RoundedRectangle(cornerRadius: 16, style: .continuous))
        .onTapGesture(perform: onSelect)
        .accessibilityElement(children: .contain)
        .accessibilityLabel(label)
        .accessibilityAddTraits(isActive ? [.isButton, .isSelected] : [.isButton])
    }
}

private struct PegButton: View {
    let letter: String
    let number: Int
    let isDone: Bool
    let isActive: Bool
    let checkLeft: Bool
    let label: String
    let onSelect: () -> Void
    let onPlay: () -> Void

    @Environment(\.tunerColors) private var colors

    var body: some View {
        ZStack {
            Circle()
                .fill(colors.surface)
                .overlay(Circle().fill(isDone ? colors.tuned.opacity(0.22) : .clear))
                .overlay(
                    Circle().strokeBorder(
                        isActive ? colors.onSurface : (isDone ? colors.tuned : (colors.isDark ? colors.track : colors.track.opacity(0.6))),
                        lineWidth: isActive ? 2.5 : 1.5
                    )
                )
            VStack(spacing: -2) {
                Text(letter)
                    .font(.system(size: 16, weight: .black))
                    .foregroundStyle(isDone ? colors.tuned : colors.onSurface)
                Text("\(number)")
                    .font(.system(size: 9))
                    .foregroundStyle(colors.muted)
            }
        }
        .frame(width: 48, height: 48)
        .overlay(alignment: checkLeft ? .leading : .trailing) {
            if isDone {
                Image(systemName: "checkmark")
                    .font(.system(size: 12, weight: .bold))
                    .foregroundStyle(colors.tuned)
                    .offset(x: checkLeft ? -22 : 22)
            }
        }
        .contentShape(Circle())
        .onTapGesture(perform: onSelect)
        .onLongPressGesture(perform: onPlay)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(label)
        .accessibilityAddTraits(isActive ? [.isButton, .isSelected] : [.isButton])
        .accessibilityAction(named: TunerStrings.localized("play_tone"), onPlay)
    }
}

private struct PegRowHeadstock: View {
    let tuning: Tuning
    let naming: NoteNaming
    let active: Int?
    let done: [Bool]
    let leftHanded: Bool
    let expanded: Bool
    let horizontalCompact: Bool
    let a4: Int
    let onSelect: (Int) -> Void
    let onPlay: (Int) -> Void

    @Environment(\.tunerColors) private var colors

    var body: some View {
        let count = tuning.strings
        let order = leftHanded ? Array((0..<count).reversed()) : Array(0..<count)
        let pegWidth: CGFloat = count <= 5 ? 54 : 48

        if expanded && !horizontalCompact {
            VStack(spacing: 10) {
                ForEach(order, id: \.self) { idx in
                    let midi = tuning.notes[idx]
                    let number = tuning.stringNumber(idx)
                    let noteName = naming.name(midi)
                    let hzText = TunerDisplayMath.hzText(Pitches.hz(midi, a4: Double(a4)))
                    let isDone = idx < done.count && done[idx]
                    let isActive = active == idx

                    RackStringRowCard(
                        index: idx,
                        noteName: noteName,
                        hzText: hzText,
                        number: number,
                        isDone: isDone,
                        isActive: isActive,
                        label: TunerStrings.stringA11y(number: number, noteName: noteName, done: isDone),
                        onSelect: { onSelect(idx) },
                        onPlay: { onPlay(idx) }
                    )
                }
            }
            .frame(maxWidth: .infinity, maxHeight: .infinity)
        } else if expanded && horizontalCompact {
            if count > 6 {
                GeometryReader { geo in
                    ScrollView(.horizontal, showsIndicators: false) {
                        HStack(spacing: 8) {
                            ForEach(order, id: \.self) { idx in
                                let midi = tuning.notes[idx]
                                let number = tuning.stringNumber(idx)
                                let noteName = naming.name(midi)
                                let hzText = TunerDisplayMath.hzText(Pitches.hz(midi, a4: Double(a4)))
                                let isDone = idx < done.count && done[idx]
                                let isActive = active == idx

                                RackPegCard(
                                    index: idx,
                                    noteName: noteName,
                                    hzText: hzText,
                                    number: number,
                                    isDone: isDone,
                                    isActive: isActive,
                                    label: TunerStrings.stringA11y(number: number, noteName: noteName, done: isDone),
                                    onSelect: { onSelect(idx) },
                                    onPlay: { onPlay(idx) }
                                )
                                .frame(width: 96, height: min(124, max(88, geo.size.height)))
                            }
                        }
                        .frame(minWidth: geo.size.width, minHeight: geo.size.height)
                    }
                    .scrollBounceBehavior(.basedOnSize, axes: .horizontal)
                }
                .frame(maxWidth: .infinity, maxHeight: .infinity)
            } else {
                HStack(spacing: 8) {
                    ForEach(order, id: \.self) { idx in
                        let midi = tuning.notes[idx]
                        let number = tuning.stringNumber(idx)
                        let noteName = naming.name(midi)
                        let hzText = TunerDisplayMath.hzText(Pitches.hz(midi, a4: Double(a4)))
                        let isDone = idx < done.count && done[idx]
                        let isActive = active == idx

                        RackPegCard(
                            index: idx,
                            noteName: noteName,
                            hzText: hzText,
                            number: number,
                            isDone: isDone,
                            isActive: isActive,
                            label: TunerStrings.stringA11y(number: number, noteName: noteName, done: isDone),
                            onSelect: { onSelect(idx) },
                            onPlay: { onPlay(idx) }
                        )
                        .frame(maxWidth: .infinity, minHeight: 88, maxHeight: 124)
                    }
                }
                .frame(maxWidth: .infinity, maxHeight: .infinity)
            }
        } else {
            GeometryReader { geo in
                ScrollView(.horizontal, showsIndicators: false) {
                    HStack(spacing: 8) {
                        ForEach(order, id: \.self) { idx in
                            let midi = tuning.notes[idx]
                            let number = tuning.stringNumber(idx)
                            let letter = naming.letter(NoteName.of(midi).pitchClass)
                            let noteName = naming.name(midi)
                            let isDone = idx < done.count && done[idx]
                            let isActive = active == idx

                            VStack(spacing: 2) {
                                Text(letter)
                                    .font(.system(size: 16, weight: .black))
                                    .foregroundStyle(isDone ? colors.tuned : colors.onSurface)
                                Text("\(number)")
                                    .font(.system(size: 10))
                                    .foregroundStyle(colors.muted)
                            }
                            .frame(width: pegWidth, height: 56)
                            .background(
                                RoundedRectangle(cornerRadius: 14, style: .continuous)
                                    .fill(colors.surface)
                                    .overlay(
                                        RoundedRectangle(cornerRadius: 14, style: .continuous)
                                            .fill(isDone ? colors.tuned.opacity(0.2) : .clear)
                                    )
                            )
                            .overlay(
                                RoundedRectangle(cornerRadius: 14, style: .continuous)
                                    .strokeBorder(
                                        isActive ? colors.onSurface : (colors.isDark ? .clear : colors.track.opacity(0.6)),
                                        lineWidth: isActive ? 2 : 1
                                    )
                            )
                            .overlay(alignment: .topTrailing) {
                                if isDone {
                                    Image(systemName: "checkmark")
                                        .font(.system(size: 10, weight: .bold))
                                        .foregroundStyle(colors.tuned)
                                        .padding(5)
                                }
                            }
                            .contentShape(RoundedRectangle(cornerRadius: 14, style: .continuous))
                            .onTapGesture { onSelect(idx) }
                            .onLongPressGesture { onPlay(idx) }
                            .accessibilityElement(children: .ignore)
                            .accessibilityLabel(TunerStrings.stringA11y(number: number, noteName: noteName, done: isDone))
                            .accessibilityAddTraits(isActive ? [.isButton, .isSelected] : [.isButton])
                            .accessibilityAction(named: TunerStrings.localized("play_tone")) { onPlay(idx) }
                            .accessibilityIdentifier("headstock.peg.\(idx)")
                        }
                    }
                    .frame(minWidth: geo.size.width)
                }
                .scrollBounceBehavior(.basedOnSize, axes: .horizontal)
            }
            .frame(maxWidth: 460)
            .frame(height: 58)
        }
    }
}
