import DinizDomain
import SwiftUI

/// Programmer (C14) : le jour en cartes, l'heure à la roue, et la phrase qui dit quand elle partira (entre 5 minutes et
/// 30 jours). On peut la modifier ou l'annuler jusque-là, depuis Reprendre.
struct StudioScheduleSheet: View {
    @Binding var date: Date
    @Environment(\.dismiss) private var dismiss
    @State private var day = Calendar.current.startOfDay(for: .now)

    private var days: [Date] {
        (0..<30).compactMap { Calendar.current.date(byAdding: .day, value: $0, to: Calendar.current.startOfDay(for: .now)) }
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            StudioBar(leading: "‹", title: String(localized: "Programmer"), trailing: "OK", trailingEnabled: date > .now.addingTimeInterval(300), onLeading: { dismiss() }) {
                dismiss()
            }
            StudioSteps(current: .share)
            StudioLabel(text: String(localized: "Le jour")).padding(.horizontal, DinizSpacing.lg).padding(.bottom, 10)
            ScrollView(.horizontal, showsIndicators: false) {
                HStack(spacing: 8) {
                    ForEach(days, id: \.self) { value in
                        let isOn = Calendar.current.isDate(value, inSameDayAs: day)
                        VStack(spacing: 4) {
                            Text(value.formatted(.dateTime.weekday(.abbreviated))).font(DinizFont.interface(DinizFontSize.label + 1))
                            Text(value.formatted(.dateTime.day())).font(DinizFont.interface(18, weight: .semibold))
                        }
                        .foregroundStyle(isOn ? Color(dinizHex: 0x0A0A0B) : .white)
                        .frame(width: 46, height: 62)
                        .background(RoundedRectangle(cornerRadius: 12).fill(isOn ? .white : .clear))
                        .overlay(RoundedRectangle(cornerRadius: 12).stroke(.white.opacity(isOn ? 0 : 0.15), lineWidth: 1))
                        .onTapGesture { pick(value) }
                        .accessibilityElement(children: .combine)
                        .accessibilityAddTraits(isOn ? [.isButton, .isSelected] : .isButton)
                    }
                }
                .padding(.horizontal, DinizSpacing.lg)
            }
            StudioLabel(text: String(localized: "L'heure")).padding(.horizontal, DinizSpacing.lg).padding(.top, 26)
            DatePicker("Heure", selection: $date, in: Date.now.addingTimeInterval(300)..., displayedComponents: .hourAndMinute)
                .datePickerStyle(.wheel)
                .labelsHidden()
                .frame(maxWidth: .infinity, maxHeight: 190)
            HStack(alignment: .top, spacing: 12) {
                Image(systemName: "clock").font(.system(size: 18))
                Text("Elle partira \(Self.inlineDate(date)). Tu peux la modifier ou l'annuler jusque-là, depuis Reprendre.")
                    .font(DinizFont.interface(DinizFontSize.body))
                    .fixedSize(horizontal: false, vertical: true)
            }
            .padding(16)
            .background(RoundedRectangle(cornerRadius: 14).fill(Color(dinizHex: 0x161618)))
            .padding(.horizontal, DinizSpacing.lg)
            .padding(.top, 10)
            Text("De 5 minutes à 30 jours. Les médias continuent de s'envoyer en attendant.")
                .font(DinizFont.interface(DinizFontSize.caption))
                .foregroundStyle(.white.opacity(0.55))
                .padding(.horizontal, DinizSpacing.lg)
                .padding(.top, 8)
            Spacer(minLength: 0)
        }
        .foregroundStyle(.white)
        .background(Color(dinizHex: 0x0A0A0B).ignoresSafeArea())
        .onAppear { day = Calendar.current.startOfDay(for: date) }
    }

    private func pick(_ value: Date) {
        day = value
        let time = Calendar.current.dateComponents([.hour, .minute], from: date)
        date = Calendar.current.date(bySettingHour: time.hour ?? 18, minute: time.minute ?? 0, second: 0, of: value) ?? date
    }

    /// « Mardi 3 décembre à 14:00 » : seule la première lettre prend la majuscule, la suite garde la casse de la langue.
    static func longDate(_ date: Date) -> String {
        let text = inlineDate(date)
        return text.prefix(1).localizedCapitalized + text.dropFirst()
    }

    /// La date au fil d'une phrase, telle que la langue l'écrit (« mardi 3 décembre à 14:00 », « Dienstag, 3. Dezember »).
    static func inlineDate(_ date: Date) -> String {
        date.formatted(.dateTime.weekday(.wide).day().month(.wide).hour().minute())
    }
}
