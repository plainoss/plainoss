import PlainTunerShared
import SwiftUI

struct HeadstockView: View {
    let tuning: Tuning
    let naming: NoteNaming
    let active: Int32?
    let done: [KotlinBoolean]
    let leftHanded: Bool
    let onSelect: (Int32) -> Void
    let onPlay: (Int32) -> Void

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
    let active: Int32?
    let done: [KotlinBoolean]
    let leftHanded: Bool
    let onSelect: (Int32) -> Void
    let onPlay: (Int32) -> Void

    @Environment(\.tunerColors) private var colors

    private let bassSide: [Int32] = [2, 1, 0]
    private let trebleSide: [Int32] = [3, 4, 5]
    private let rowYs: [CGFloat] = [28, 80, 132]
    private let boneNut = Color(red: 0xC9 / 255, green: 0xC2 / 255, blue: 0xB0 / 255)

    var body: some View {
        GeometryReader { geo in
            let w = geo.size.width
            let pegX = w * 0.2
            let bassLeft = !leftHanded
            let sideX: (Bool) -> CGFloat = { $0 ? pegX : w - pegX }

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
                    context.fill(bodyPath, with: .color(colors.isDark ? colors.surface : colors.surface2))
                    context.stroke(bodyPath, with: .color(colors.track), lineWidth: 1.5)

                    let nutL = mid - half * 0.7
                    let nutR = mid + half * 0.7
                    var nutPath = Path()
                    nutPath.move(to: CGPoint(x: nutL - 4, y: nutY))
                    nutPath.addLine(to: CGPoint(x: nutR + 4, y: nutY))
                    context.stroke(nutPath, with: .color(boneNut), style: StrokeStyle(lineWidth: 5, lineCap: .round))

                    func drawString(index: Int32, slot: Int, left: Bool) {
                        let postX = left ? mid - half * 0.75 : mid + half * 0.75
                        let y = rowYs[slot]
                        let order = leftHanded ? (5 - index) : index
                        let nx = nutL + (nutR - nutL) * CGFloat(order) / 5.0
                        let isDone = Int(index) < done.count && done[Int(index)].boolValue
                        let isActive = active == index
                        let stringColor = isDone ? colors.tuned : (isActive ? colors.onSurface : colors.track)

                        var strPath = Path()
                        strPath.move(to: CGPoint(x: postX, y: y))
                        strPath.addLine(to: CGPoint(x: nx, y: nutY))
                        context.stroke(strPath, with: .color(stringColor), lineWidth: isActive ? 1.8 : 1.2)

                        let postRect = CGRect(x: postX - 4, y: y - 4, width: 8, height: 8)
                        context.fill(Path(ellipseIn: postRect), with: .color(colors.track))

                        var shaft = Path()
                        shaft.move(to: CGPoint(x: postX, y: y))
                        shaft.addLine(to: CGPoint(x: sideX(left) + (left ? 18 : -18), y: y))
                        context.stroke(shaft, with: .color(colors.track), lineWidth: 3)
                    }

                    for (slot, idx) in bassSide.enumerated() {
                        drawString(index: idx, slot: slot, left: bassLeft)
                    }
                    for (slot, idx) in trebleSide.enumerated() {
                        drawString(index: idx, slot: slot, left: !bassLeft)
                    }
                }

                ForEach(Array(bassSide.enumerated()), id: \.offset) { slot, idx in
                    PegButton(
                        tuning: tuning,
                        naming: naming,
                        index: idx,
                        isActive: active == idx,
                        isDone: Int(idx) < done.count && done[Int(idx)].boolValue,
                        checkLeft: bassLeft,
                        onSelect: { onSelect(idx) },
                        onPlay: { onPlay(idx) }
                    )
                    .position(x: sideX(bassLeft), y: rowYs[slot])
                }

                ForEach(Array(trebleSide.enumerated()), id: \.offset) { slot, idx in
                    PegButton(
                        tuning: tuning,
                        naming: naming,
                        index: idx,
                        isActive: active == idx,
                        isDone: Int(idx) < done.count && done[Int(idx)].boolValue,
                        checkLeft: !bassLeft,
                        onSelect: { onSelect(idx) },
                        onPlay: { onPlay(idx) }
                    )
                    .position(x: sideX(!bassLeft), y: rowYs[slot])
                }
            }
        }
        .frame(maxWidth: 360)
        .frame(height: 184)
    }
}

private struct PegButton: View {
    let tuning: Tuning
    let naming: NoteNaming
    let index: Int32
    let isActive: Bool
    let isDone: Bool
    let checkLeft: Bool
    let onSelect: () -> Void
    let onPlay: () -> Void

    @Environment(\.tunerColors) private var colors

    var body: some View {
        let midi = tuning.notes[Int(index)].int32Value
        let number = tuning.stringNumber(index: index)
        let letter = naming.letter(pitchClass: NoteName.companion.of(midi: midi).pitchClass)
        let noteName = naming.name(midi: midi)
        let label = TunerStrings.stringA11y(number: number, noteName: noteName, done: isDone)

        ZStack {
            Circle()
                .fill(isDone ? colors.tuned.opacity(0.22) : colors.surface2)
                .background(Circle().fill(colors.surface2))
                .overlay(
                    Circle()
                        .strokeBorder(
                            isActive ? colors.onSurface : (colors.isDark ? .clear : colors.track.opacity(0.6)),
                            lineWidth: isActive ? 2.5 : 1
                        )
                )
            VStack(spacing: 0) {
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
    let active: Int32?
    let done: [KotlinBoolean]
    let leftHanded: Bool
    let onSelect: (Int32) -> Void
    let onPlay: (Int32) -> Void

    @Environment(\.tunerColors) private var colors

    var body: some View {
        let count = Int(tuning.strings)
        let order = leftHanded ? Array((0..<count).reversed()) : Array(0..<count)
        let pegWidth: CGFloat = count <= 5 ? 54 : 48

        ScrollView(.horizontal, showsIndicators: false) {
            HStack(spacing: 8) {
                ForEach(order, id: \.self) { i in
                    let idx = Int32(i)
                    let midi = tuning.notes[i].int32Value
                    let number = tuning.stringNumber(index: idx)
                    let letter = naming.letter(pitchClass: NoteName.companion.of(midi: midi).pitchClass)
                    let noteName = naming.name(midi: midi)
                    let isDone = i < done.count && done[i].boolValue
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
            .frame(maxWidth: .infinity)
        }
        .frame(maxWidth: 460)
    }
}
