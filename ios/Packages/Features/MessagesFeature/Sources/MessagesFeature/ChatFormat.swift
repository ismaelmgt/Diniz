import Foundation

/// Les dates et durées de la messagerie, dans la langue de l'app.
enum ChatFormat {
    /// Dans la boîte : « 20:12 » aujourd'hui, « Hier », le jour de la semaine, puis « 12 nov. ».
    static func inboxDate(_ date: Date, now: Date = .now, calendar: Calendar = .current) -> String {
        if calendar.isDateInToday(date) { return date.formatted(date: .omitted, time: .shortened) }
        if calendar.isDateInYesterday(date) { return String(localized: "Hier") }
        if let days = calendar.dateComponents([.day], from: date, to: now).day, days < 7 {
            return date.formatted(.dateTime.weekday(.abbreviated))
        }
        if calendar.isDate(date, equalTo: now, toGranularity: .year) {
            return date.formatted(.dateTime.day().month(.abbreviated))
        }
        return date.formatted(.dateTime.day().month(.abbreviated).year())
    }

    /// Entre deux moments d'une conversation : « Aujourd'hui · 19:32 », « Hier · 08:10 », « 12 nov. · 18:00 ».
    static func separator(_ date: Date, calendar: Calendar = .current) -> String {
        let time = date.formatted(date: .omitted, time: .shortened)
        if calendar.isDateInToday(date) { return String(localized: "Aujourd'hui · \(time)") }
        if calendar.isDateInYesterday(date) { return String(localized: "Hier · \(time)") }
        let day = date.formatted(.dateTime.day().month(.abbreviated))
        return "\(day) · \(time)"
    }

    /// Un nouveau repère de temps quand plus d'une heure sépare deux messages.
    static func needsSeparator(before message: Date, previous: Date?) -> Bool {
        guard let previous else { return true }
        return message.timeIntervalSince(previous) > 3600
    }

    /// « 0:24 », « 2:05 ».
    static func duration(_ seconds: Double) -> String {
        let total = max(0, Int(seconds.rounded()))
        return String(format: "%d:%02d", total / 60, total % 60)
    }

    /// Ce qui reste pour supprimer sans trace : « encore 2 j 23 h », « encore 40 min ».
    static func remaining(until date: Date, now: Date = .now) -> String {
        let seconds = max(0, date.timeIntervalSince(now))
        let units: Set<Duration.UnitsFormatStyle.Unit> = seconds >= 86_400 ? [.days, .hours] : seconds >= 3600 ? [.hours] : [.minutes]
        let left = Duration.seconds(seconds).formatted(.units(allowed: units, width: .condensedAbbreviated, maximumUnitCount: 2))
        return String(localized: "encore \(left)")
    }
}
