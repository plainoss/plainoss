import SunTrackerCore
import SwiftUI

/// Pole shadow controls and readouts: side-elevation diagram, unit toggle, numeric input, log slider, presets.
struct ShadowPanelView: View {
    let sun: SunState
    let onPoleHeight: (Double) -> Void
    let onUnit: (LengthUnit) -> Void

    @State private var heightText: String = ""
    @FocusState private var fieldFocused: Bool
    @Environment(\.colorScheme) private var colorScheme

    var body: some View {
        let input = PoleHeight.parse(heightText, unit: sun.unit)
        let isInvalid: Bool = {
            if case .valid = input { return false }
            return true
        }()

        VStack(alignment: .leading, spacing: 12) {
            HStack {
                Text(SunStrings.localized("map_shadow_title"))
                    .font(.headline)
                Spacer()
                Picker(SunStrings.localized("map_shadow_title"), selection: Binding(
                    get: { sun.unit },
                    set: { onUnit($0) }
                )) {
                    ForEach(LengthUnit.allCases, id: \.self) { unit in
                        Text(unit.symbol)
                            .accessibilityLabel(SunStrings.unitSpokenName(unit))
                            .tag(unit)
                    }
                }
                .pickerStyle(.segmented)
                .frame(width: 112)
                .accessibilityIdentifier("unit_toggle")
            }

            // Side-elevation diagram + shadow readout
            HStack(spacing: 16) {
                ElevationDiagramView(altitude: sun.sun.altitude)
                    .frame(width: 112, height: 80)
                    .padding(4)
                    .background(SunPaletteColors.highContainer(for: colorScheme), in: RoundedRectangle(cornerRadius: 12, style: .continuous))

                VStack(alignment: .leading, spacing: 3) {
                    if let shadow = sun.shadow {
                        let labels = SunStrings.formatLabels
                        Text(SunFormat.length(shadow.length, unit: sun.unit))
                            .font(.title3.weight(.semibold).monospacedDigit())
                            .accessibilityIdentifier("map_shadow_length")
                        Text(SunStrings.formatted("map_shadow_toward", SunFormat.degrees(shadow.azimuth, decimals: 0), SunFormat.compass(shadow.azimuth, labels: labels)))
                            .font(.subheadline.monospacedDigit())
                            .foregroundStyle(.secondary)
                        let ratio = shadow.length / sun.poleHeightMeters
                        Text(SunStrings.formatted("map_shadow_ratio", SunFormat.fixed(ratio, decimals: 2)))
                            .font(.caption.monospacedDigit())
                            .foregroundStyle(.secondary)
                    } else {
                        Text(SunStrings.localized("map_no_shadow"))
                            .font(.title3.weight(.semibold))
                        Text(SunStrings.localized("map_sun_below_horizon"))
                            .font(.subheadline)
                            .foregroundStyle(.secondary)
                    }
                }
                Spacer(minLength: 0)
            }

            // Pole height text field + slider + presets
            VStack(alignment: .leading, spacing: 6) {
                HStack(spacing: 8) {
                    Image(systemName: "ruler")
                        .foregroundStyle(.secondary)
                    Text(SunStrings.localized("map_pole_height"))
                        .font(.subheadline.weight(.medium))
                    Spacer()
                    HStack(spacing: 4) {
                        TextField("", text: $heightText)
                            .keyboardType(.decimalPad)
                            .multilineTextAlignment(.trailing)
                            .font(.body.monospacedDigit())
                            .focused($fieldFocused)
                            .submitLabel(.done)
                            .onChange(of: heightText) { _, newValue in
                                if case .valid(let meters) = PoleHeight.parse(newValue, unit: sun.unit) {
                                    onPoleHeight(meters)
                                }
                            }
                            .onChange(of: fieldFocused) { _, focused in
                                if !focused, isInvalid {
                                    heightText = PoleHeight.format(sun.poleHeightMeters, unit: sun.unit)
                                }
                            }
                            .accessibilityLabel(SunStrings.localized(sun.unit == .meters ? "map_pole_height_in_metres" : "map_pole_height_in_feet"))
                            .accessibilityIdentifier("pole_height_field")
                        Text(sun.unit.symbol)
                            .font(.subheadline)
                            .foregroundStyle(.secondary)
                    }
                    .padding(.horizontal, 10)
                    .padding(.vertical, 6)
                    .frame(width: 112)
                    .background(
                        RoundedRectangle(cornerRadius: 10, style: .continuous)
                            .strokeBorder(isInvalid ? Color.red : Color.secondary.opacity(0.35), lineWidth: 1.2)
                    )
                }

                if let errText = errorMessage(for: input, unit: sun.unit) {
                    Text(errText)
                        .font(.caption)
                        .foregroundStyle(.red)
                        .frame(maxWidth: .infinity, alignment: .trailing)
                }

                Slider(
                    value: Binding(
                        get: { PoleHeight.toSlider(sun.poleHeightMeters) },
                        set: { onPoleHeight(PoleHeight.fromSlider($0, unit: sun.unit)) }
                    ),
                    in: 0.0...1.0
                )
                .tint(SunPaletteColors.primary(for: colorScheme))
                .accessibilityLabel(SunStrings.localized("map_pole_height"))
                .accessibilityValue(
                    SunStrings.formatted(
                        sun.unit == .meters ? "map_height_metres" : "map_height_feet",
                        PoleHeight.format(sun.poleHeightMeters, unit: sun.unit)
                    )
                )

                ScrollView(.horizontal, showsIndicators: false) {
                    HStack(spacing: 8) {
                        ForEach(PoleHeight.presets(unit: sun.unit)) { preset in
                            let selected = PoleHeight.isSame(preset.meters, sun.poleHeightMeters)
                            let title = preset.person
                                ? SunStrings.formatted("map_pole_preset_person", preset.label)
                                : preset.label
                            Button {
                                onPoleHeight(preset.meters)
                            } label: {
                                Text(title)
                                    .font(.caption.weight(selected ? .semibold : .medium))
                                    .padding(.horizontal, 12)
                                    .padding(.vertical, 7)
                                    .foregroundStyle(selected ? (colorScheme == .dark ? SunPaletteColors.darkInkOnAmber : .white) : .primary)
                                    .background(
                                        selected ? SunPaletteColors.primary(for: colorScheme) : SunPaletteColors.highContainer(for: colorScheme),
                                        in: Capsule(style: .continuous)
                                    )
                            }
                            .buttonStyle(.plain)
                        }
                    }
                }
            }
        }
        .onAppear {
            heightText = PoleHeight.format(sun.poleHeightMeters, unit: sun.unit)
        }
        .onChange(of: sun.poleHeightMeters) { _, newMeters in
            syncHeightText(meters: newMeters, unit: sun.unit)
        }
        .onChange(of: sun.unit) { _, newUnit in
            syncHeightText(meters: sun.poleHeightMeters, unit: newUnit)
        }
        .toolbar {
            ToolbarItemGroup(placement: .keyboard) {
                Spacer()
                Button(SunStrings.localized("date_done")) {
                    fieldFocused = false
                }
            }
        }
    }

    private func syncHeightText(meters: Double, unit: LengthUnit) {
        if case .valid(let current) = PoleHeight.parse(heightText, unit: unit),
           PoleHeight.isSame(current, meters) {
            return
        }
        heightText = PoleHeight.format(meters, unit: unit)
    }

    private func errorMessage(for input: HeightInput, unit: LengthUnit) -> String? {
        switch input {
        case .valid: return nil
        case .empty: return SunStrings.localized("map_pole_height_empty")
        case .notANumber: return SunStrings.localized("map_pole_height_not_a_number")
        case .outOfRange: return SunStrings.formatted("map_pole_height_out_of_range", PoleHeight.rangeText(unit: unit))
        }
    }
}

struct ElevationDiagramView: View {
    let altitude: Double
    @Environment(\.colorScheme) private var colorScheme

    var body: some View {
        let ink: Color = colorScheme == .dark ? Color(hex: 0xE8EBF5) : Color(hex: 0x151A2B)
        let shadowColor: Color = colorScheme == .dark ? Color(hex: 0xB6BEFF) : Color(hex: 0x4A57A6)

        Canvas { context, size in
            guard size.width > 1, size.height > 1 else { return }
            let layout = MapGeometry.sideElevation(altitude: altitude, width: Double(size.width), height: Double(size.height))
            let groundY = CGFloat(layout?.groundY ?? Double(size.height * 0.92))
            let poleX = CGFloat(layout?.poleBase.x ?? Double(size.width * 0.34))

            var ground = Path()
            ground.move(to: CGPoint(x: 0, y: groundY))
            ground.addLine(to: CGPoint(x: size.width, y: groundY))
            context.stroke(ground, with: .color(ink.opacity(0.35)), lineWidth: 1)

            guard let layout else {
                var pole = Path()
                pole.move(to: CGPoint(x: poleX, y: groundY))
                pole.addLine(to: CGPoint(x: poleX, y: groundY - size.height * 0.55))
                context.stroke(pole, with: .color(ink), style: StrokeStyle(lineWidth: 3, lineCap: .round))
                return
            }

            let basePt = CGPoint(x: layout.poleBase.x, y: layout.poleBase.y)
            let topPt = CGPoint(x: layout.poleTop.x, y: layout.poleTop.y)
            let shadowEnd = CGPoint(x: layout.shadowTipX, y: Double(groundY))
            let rayEnd = CGPoint(x: layout.rayEnd.x, y: layout.rayEnd.y)
            let sunPt = CGPoint(x: layout.sun.x, y: layout.sun.y)

            var shPath = Path()
            shPath.move(to: basePt)
            shPath.addLine(to: shadowEnd)
            if layout.clipped {
                context.stroke(
                    shPath,
                    with: .linearGradient(Gradient(colors: [shadowColor, shadowColor.opacity(0)]), startPoint: basePt, endPoint: shadowEnd),
                    style: StrokeStyle(lineWidth: 4, lineCap: .round)
                )
            } else {
                context.stroke(shPath, with: .color(shadowColor), style: StrokeStyle(lineWidth: 4, lineCap: .round))
            }

            var ray = Path()
            ray.move(to: sunPt)
            ray.addLine(to: rayEnd)
            context.stroke(ray, with: .color(PhaseColors.sun), style: StrokeStyle(lineWidth: 1.5, dash: [4, 3]))

            var pole = Path()
            pole.move(to: basePt)
            pole.addLine(to: topPt)
            context.stroke(pole, with: .color(ink), style: StrokeStyle(lineWidth: 3, lineCap: .round))

            context.fill(Path(ellipseIn: CGRect(x: sunPt.x - 6, y: sunPt.y - 6, width: 12, height: 12)), with: .color(PhaseColors.sun))
        }
        .accessibilityHidden(true)
    }
}
