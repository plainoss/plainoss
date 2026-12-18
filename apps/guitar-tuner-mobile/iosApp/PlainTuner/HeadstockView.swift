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

    var body: some View {
        if tuning.strings == 6 {
            ThreePlusThreeHeadstock(
                tuning: tuning,
                naming: naming,
                active: active,
                done: done,
                leftHanded: leftHanded,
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
    let onSelect: (Int) -> Void
    let onPlay: (Int) -> Void

    @Environment(\.tunerColors) private var colors

    private let bassSide: [Int] = [2, 1, 0]
    private let trebleSide: [Int] = [3, 4, 5]
    private let rowYs: [CGFloat] = [28, 80, 132]
    private let boneNut = Color(red: 0xC9 / 255, green: 0xC2 / 255, blue: 0xB0 / 255)

    var body: some View {
        GeometryReader { geo in
            let w = geo.size.width
            let pegX = w * 0.2
            let bassLeft = !leftHanded
            let sideX: (Bool) -> CGFloat = { $0 ? pegX : w - pegX }
            let palette = colors

            ZStack(alignment: .topLeading) {
                Canvas { context, size in
                    let nutY = size.height - 8
                    let half = size.width * 0.13
                    let mid = size.width / 2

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

                    let nutL = mid - half * 0.7
                    let nutR = mid + half * 0.7
                    var nutPath = Path()
                    nutPath.move(to: CGPoint(x: nutL - 4, y: nutY))
                    nutPath.addLine(to: CGPoint(x: nutR + 4, y: nutY))
                    context.stroke(nutPath, with: .color(boneNut), style: StrokeStyle(lineWidth: 5, lineCap: .round))

                    func drawString(index: Int, slot: Int, left: Bool) {
                        let postX = left ? mid - half * 0.75 : mid + half * 0.75
                        let y = rowYs[slot]
                        let order = leftHanded ? (5 - index) : index
                        let nx = nutL + (nutR - nutL) * CGFloat(order) / 5.0
                        let isDone = index < done.count && done[index]
                        let isActive = active == index
                        let stringColor = isDone ? palette.tuned : (isActive ? palette.onSurface : palette.track)

                        var strPath = Path()
                        strPath.move(to: CGPoint(x: postX, y: y))
                        strPath.addLine(to: CGPoint(x: nx, y: nutY))
                        context.stroke(strPath, with: .color(stringColor), lineWidth: isActive ? 1.8 : 1.0)

                        let pegOuterX = sideX(left)
                        let edgeX = left ? postX - 8 : postX + 8
                        var link = Path()
                        link.move(to: CGPoint(x: pegOuterX, y: y))
                        link.addLine(to: CGPoint(x: edgeX, y: y))
                        context.stroke(
                            link,
                            with: .color(isActive ? palette.onSurface : palette.track),
                            lineWidth: isActive ? 2 : 1.5
                        )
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
                    pegView(index: bIdx, checkLeft: bassLeft)
                        .position(x: sideX(bassLeft), y: rowYs[slot])

                    let tIdx = trebleSide[slot]
                    pegView(index: tIdx, checkLeft: !bassLeft)
                        .position(x: sideX(!bassLeft), y: rowYs[slot])
                }
            }
        }
        .frame(maxWidth: 420)
        .frame(height: 176)
    }

    @ViewBuilder
    private func pegView(index: Int, checkLeft: Bool) -> some View {
        let midi = tuning.notes[index]
        let number = tuning.stringNumber(index)
        let letter = naming.letter(NoteName.of(midi).pitchClass)
        let noteName = naming.name(midi)
        let isDone = index < done.count && done[index]
        let isActive = active == index
        let label = TunerStrings.stringA11y(number: number, noteName: noteName, done: isDone)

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
    }
}

private struct PegRowHeadstock: View {
    let tuning: Tuning
    let naming: NoteNaming
    let active: Int?
    let done: [Bool]
    let leftHanded: Bool
    let onSelect: (Int) -> Void
    let onPlay: (Int) -> Void

    @Environment(\.tunerColors) private var colors

    var body: some View {
        let count = tuning.strings
        let order = leftHanded ? Array((0..<count).reversed()) : Array(0..<count)
        let pegWidth: CGFloat = count <= 5 ? 54 : 48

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
