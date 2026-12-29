import SwiftUI

/// Un mois à choisir, sur une petite carte de l'année : douze mois en grille, les mois passés grisés,
/// et les flèches pour changer d'année. `selection` : « AAAA-MM ». Disponibilité de la fiche Pro, sortie d'un projet.
public struct DinizMonthCalendar: View {
    @Binding var selection: String
    @State private var year: Int
    private let today: DinizMonth
    private let years: Int

    /// - Parameter years: nombre d'années proposées, celle en cours comprise (2 : cette année et la suivante).
    public init(selection: Binding<String>, years: Int = 2) {
        _selection = selection
        let today = DinizMonth.current
        self.today = today
        self.years = max(1, years)
        let chosen = DinizMonth(selection.wrappedValue)?.year ?? today.year
        _year = State(initialValue: min(max(chosen, today.year), today.year + max(1, years) - 1))
    }

    public var body: some View {
        VStack(spacing: 6) {
            HStack {
                arrow("chevron.left", label: String(localized: "Année précédente"), enabled: year > today.year) { year -= 1 }
                Spacer()
                Text(verbatim: String(year))
                    .font(DinizFont.interface(DinizFontSize.body, weight: .semibold))
                    .foregroundStyle(DinizPalette.textPrimary)
                    .contentTransition(.numericText())
                Spacer()
                arrow("chevron.right", label: String(localized: "Année suivante"), enabled: year < today.year + years - 1) { year += 1 }
            }
            LazyVGrid(columns: Array(repeating: GridItem(.flexible(), spacing: 4), count: 4), spacing: 4) {
                ForEach(1...12, id: \.self) { month in cell(DinizMonth(year: year, month: month)) }
            }
        }
        .padding(.horizontal, DinizSpacing.sm)
        .padding(.bottom, DinizSpacing.sm)
        .background(RoundedRectangle(cornerRadius: 18).fill(DinizPalette.surface))
        .overlay(RoundedRectangle(cornerRadius: 18).strokeBorder(DinizPalette.border, lineWidth: 1))
        .animation(.snappy(duration: 0.2), value: year)
    }

    private func cell(_ month: DinizMonth) -> some View {
        let isSelected = month.value == selection
        let isPast = month <= today
        return Button { selection = month.value } label: {
            Text(month.shortName)
                .font(DinizFont.oeuvre(20))
                .foregroundStyle(isSelected ? DinizPalette.onPrimary : isPast ? DinizPalette.textMuted.opacity(0.55) : DinizPalette.textPrimary)
                .frame(maxWidth: .infinity)
                .frame(height: 44)
                .background(RoundedRectangle(cornerRadius: 12).fill(isSelected ? DinizPalette.textPrimary : Color.clear))
                .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .disabled(isPast)
        .accessibilityLabel(month.label(today: today))
        .accessibilityAddTraits(isSelected ? .isSelected : [])
    }

    private func arrow(_ symbol: String, label: String, enabled: Bool, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            Image(systemName: symbol)
                .font(.system(size: 14, weight: .semibold))
                .foregroundStyle(enabled ? DinizPalette.textPrimary : DinizPalette.textMuted.opacity(0.5))
                .frame(width: 44, height: 44)
                .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .disabled(!enabled)
        .accessibilityLabel(label)
    }
}

/// Un mois de l'année, comme le serveur l'écrit (« AAAA-MM ») et comme l'app le dit (« mars », « mars 2027 »).
public struct DinizMonth: Comparable, Sendable {
    public let year: Int
    public let month: Int

    /// Les noms des mois dans la langue de l'app (« mars », « March », « مارس »…), donnés par le système.
    private static var names: [String] { Calendar.current.standaloneMonthSymbols }
    private static var shortNames: [String] { Calendar.current.shortStandaloneMonthSymbols }

    public init(year: Int, month: Int) {
        self.year = year
        self.month = month
    }

    public init?(_ value: String) {
        let parts = value.split(separator: "-")
        guard parts.count == 2, let year = Int(parts[0]), let month = Int(parts[1]), (1...12).contains(month) else { return nil }
        self.init(year: year, month: month)
    }

    public static var current: DinizMonth {
        let now = Calendar(identifier: .gregorian).dateComponents([.year, .month], from: Date())
        return DinizMonth(year: now.year ?? 2026, month: now.month ?? 1)
    }

    /// Le mois suivant celui-ci.
    public var next: DinizMonth { month == 12 ? DinizMonth(year: year + 1, month: 1) : DinizMonth(year: year, month: month + 1) }

    public var value: String { String(format: "%04d-%02d", year, month) }
    public var shortName: String { Self.shortNames[month - 1] }

    /// « mars », ou « mars 2027 » quand ce n'est pas l'année en cours (ou toujours, avec `alwaysYear`).
    public func label(today: DinizMonth = .current, alwaysYear: Bool = false) -> String {
        Self.names[month - 1] + (year == today.year && !alwaysYear ? "" : " \(year)")
    }

    public static func < (lhs: DinizMonth, rhs: DinizMonth) -> Bool { (lhs.year, lhs.month) < (rhs.year, rhs.month) }
}
