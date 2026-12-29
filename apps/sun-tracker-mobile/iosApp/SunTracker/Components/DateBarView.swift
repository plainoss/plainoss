import PlainOssUI
import SunTrackerCore
import SwiftUI

/// Previous day, date button (toggling YearStrip), next day, and animated Now chip.
struct DateBarView: View {
    let date: CalendarDate
    let showNow: Bool
    let onSelectDate: (CalendarDate) -> Void
    let onNow: () -> Void
    var contentColor: Color = .primary
    var place: Place? = nil
    var selectedMinute: Double = 720.0

    @State private var stripOpen = false
    @State private var stripYear: Int = 2026
    @State private var scrubbing = false
    @State private var pickingDate = false
    @State private var pickerDate = Date()

    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.plainReduceMotion) private var reduceMotion

    var body: some View {
        VStack(spacing: 4) {
            if let place, stripOpen {
                VStack(spacing: 4) {
                    yearStripHeader
                    ZStack(alignment: .top) {
                        YearStripView(
                            place: place,
                            year: stripYear,
                            selected: date,
                            selectedMinute: selectedMinute,
                            onSelect: onSelectDate,
                            onScrubbingChange: { scrubbing = $0 },
                            contentColor: contentColor
                        )
                        if scrubbing {
                            ScrubBubbleView(date: date, place: place)
                                .padding(.top, 6)
                                .allowsHitTesting(false)
                        }
                    }
                }
                .padding(.horizontal, 4)
                .transition(reduceMotion ? .opacity : .move(edge: .bottom).combined(with: .opacity))
            }

            HStack(spacing: 0) {
                HStack(spacing: 0) {
                    Button {
                        onSelectDate(date.addingDays(-1))
                    } label: {
                        Image(systemName: "chevron.left")
                            .font(.body.weight(.semibold))
                            .frame(width: 44, height: 44)
                            .contentShape(Rectangle())
                    }
                    .foregroundStyle(contentColor)
                    .accessibilityLabel(SunStrings.localized("date_previous_day"))

                    Button {
                        if place != nil {
                            withAnimation(reduceMotion ? nil : .easeInOut(duration: 0.22)) {
                                stripOpen.toggle()
                            }
                        } else {
                            openExactPicker()
                        }
                    } label: {
                        HStack(spacing: 6) {
                            Image(systemName: "calendar")
                                .font(.subheadline)
                            Text(SunDateFormat.shortLabel(date))
                                .font(.subheadline.weight(.semibold))
                                .lineLimit(1)
                                .minimumScaleFactor(0.75)
                        }
                        .padding(.horizontal, 10)
                        .frame(minHeight: 44)
                        .contentShape(Rectangle())
                    }
                    .foregroundStyle(contentColor)
                    .accessibilityLabel(dateButtonAccessibilityLabel)
                    .accessibilityIdentifier("date_button")

                    Button {
                        onSelectDate(date.addingDays(1))
                    } label: {
                        Image(systemName: "chevron.right")
                            .font(.body.weight(.semibold))
                            .frame(width: 44, height: 44)
                            .contentShape(Rectangle())
                    }
                    .foregroundStyle(contentColor)
                    .accessibilityLabel(SunStrings.localized("date_next_day"))
                }
                .environment(\.layoutDirection, .leftToRight)

                Spacer(minLength: 8)

                if showNow {
                    Button(action: onNow) {
                        HStack(spacing: 6) {
                            Image(systemName: "clock.arrow.circlepath")
                                .font(.caption.weight(.semibold))
                            Text(SunStrings.localized("date_now"))
                                .font(.subheadline.weight(.semibold))
                        }
                        .padding(.horizontal, 14)
                        .padding(.vertical, 8)
                        .foregroundStyle(colorScheme == .dark ? SunPaletteColors.darkInkOnAmber : .white)
                        .background(SunPaletteColors.primary(for: colorScheme), in: Capsule(style: .continuous))
                    }
                    .accessibilityLabel(SunStrings.localized("date_back_to_now"))
                    .accessibilityIdentifier("now_chip")
                    .transition(reduceMotion ? .opacity : .scale(scale: 0.85).combined(with: .opacity))
                }
            }
            .animation(reduceMotion ? nil : .easeInOut(duration: 0.18), value: showNow)
        }
        .onAppear { stripYear = date.year }
        .onChange(of: date.year) { _, newYear in
            if !scrubbing { stripYear = newYear }
        }
        .sheet(isPresented: $pickingDate) {
            NavigationStack {
                VStack {
                    DatePicker(
                        SunStrings.localized("date_exact"),
                        selection: $pickerDate,
                        displayedComponents: [.date]
                    )
                    .datePickerStyle(.graphical)
                    .padding()
                    Spacer()
                }
                .navigationTitle(SunStrings.localized("date_exact"))
                .navigationBarTitleDisplayMode(.inline)
                .toolbar {
                    ToolbarItem(placement: .cancellationAction) {
                        Button(SunStrings.localized("app_cancel")) {
                            pickingDate = false
                        }
                    }
                    ToolbarItem(placement: .confirmationAction) {
                        Button(SunStrings.localized("date_show_day")) {
                            var cal = Calendar(identifier: .gregorian)
                            cal.timeZone = TimeZone(secondsFromGMT: 0)!
                            let comps = cal.dateComponents([.year, .month, .day], from: pickerDate)
                            if let y = comps.year, let m = comps.month, let d = comps.day {
                                onSelectDate(CalendarDate(year: y, month: m, day: d))
                            }
                            pickingDate = false
                        }
                    }
                }
            }
            .presentationDetents([.medium, .large])
        }
    }

    private var dateButtonAccessibilityLabel: String {
        let key: String
        if place == nil {
            key = "date_button_choose"
        } else if stripOpen {
            key = "date_button_hide_year"
        } else {
            key = "date_button_show_year"
        }
        return SunStrings.formatted(key, SunDateFormat.longLabel(date))
    }

    private func openExactPicker() {
        pickerDate = date.toUtcNoonDate()
        pickingDate = true
    }

    private var yearStripHeader: some View {
        HStack {
            HStack(spacing: 4) {
                Button {
                    stripYear -= 1
                    onSelectDate(date.addingYears(-1))
                } label: {
                    Image(systemName: "chevron.left")
                        .frame(width: 36, height: 36)
                        .contentShape(Rectangle())
                }
                .accessibilityLabel(SunStrings.localized("date_previous_year"))

                Text(String(stripYear))
                    .font(.subheadline.weight(.semibold).monospacedDigit())

                Button {
                    stripYear += 1
                    onSelectDate(date.addingYears(1))
                } label: {
                    Image(systemName: "chevron.right")
                        .frame(width: 36, height: 36)
                        .contentShape(Rectangle())
                }
                .accessibilityLabel(SunStrings.localized("date_next_year"))
            }
            .foregroundStyle(contentColor)
            .environment(\.layoutDirection, .leftToRight)

            Spacer()

            Button(SunStrings.localized("date_exact")) {
                openExactPicker()
            }
            .font(.subheadline.weight(.medium))
            .foregroundStyle(contentColor)
            .padding(.horizontal, 6)

            Button(SunStrings.localized("date_done")) {
                withAnimation(reduceMotion ? nil : .easeInOut(duration: 0.2)) {
                    stripOpen = false
                }
            }
            .font(.subheadline.weight(.semibold))
            .foregroundStyle(contentColor)
            .padding(.horizontal, 6)
            .accessibilityIdentifier("year_strip_done")
        }
    }
}

private struct ScrubBubbleView: View {
    let date: CalendarDate
    let place: Place

    var body: some View {
        let day = SunCalendar.sunDay(date: date, latitude: place.point.latitude, longitude: place.point.longitude, zoneId: place.zoneId)
        let labels = SunStrings.formatLabels
        let parts: [String] = [
            day.sunrise.map { "↑ \(SunCalendar.formatTime(epochMillis: $0, zoneId: place.zoneId))" },
            day.sunset.map { "↓ \(SunCalendar.formatTime(epochMillis: $0, zoneId: place.zoneId))" },
            (day.dayLengthMillis > 0 && day.dayLengthMillis < 86_400_000) ? SunFormat.duration(day.dayLengthMillis, labels: labels) : nil,
        ].compactMap { $0 }

        VStack(spacing: 2) {
            Text(SunDateFormat.shortLabelWithYear(date))
                .font(.caption.weight(.semibold))
            if !parts.isEmpty {
                Text(parts.joined(separator: "  "))
                    .font(.caption2.monospacedDigit())
            }
        }
        .foregroundStyle(SunPaletteColors.ink)
        .padding(.horizontal, 12)
        .padding(.vertical, 6)
        .background(.white, in: RoundedRectangle(cornerRadius: 12, style: .continuous))
        .shadow(color: .black.opacity(0.25), radius: 6, y: 2)
    }
}
