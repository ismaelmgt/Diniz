import Foundation

/// Les mots de l'équipe pour ce que le serveur désigne par des codes.
enum Labels {
    static func reason(_ code: String) -> String {
        switch code {
        case "illegal": String(localized: "Contenu illégal")
        case "inappropriate": String(localized: "Contenu inapproprié")
        case "harassment": String(localized: "Harcèlement")
        case "rights": String(localized: "Droits d'auteur")
        case "spam": String(localized: "Spam")
        case "impersonation": String(localized: "Usurpation d'identité")
        case "product_placement": String(localized: "Publicité cachée")
        case "bug": String(localized: "Problème technique")
        default: String(localized: "Autre")
        }
    }

    static func action(_ code: String) -> String {
        switch code {
        case "warn": String(localized: "Avertir")
        case "mask": String(localized: "Masquer")
        case "remove": String(localized: "Retirer")
        case "suspend": String(localized: "Suspendre le compte")
        case "restore": String(localized: "Rendre")
        case "blur": String(localized: "Flouter")
        default: String(localized: "Classer sans suite")
        }
    }

    /// Le bouton qui envoie la décision et passe au dossier suivant.
    static func actionNext(_ code: String) -> String {
        switch code {
        case "warn": String(localized: "Avertir et suivant")
        case "mask": String(localized: "Masquer et suivant")
        case "remove": String(localized: "Retirer et suivant")
        case "suspend": String(localized: "Suspendre et suivant")
        case "restore": String(localized: "Rendre et suivant")
        case "blur": String(localized: "Flouter et suivant")
        default: String(localized: "Classer et suivant")
        }
    }

    /// La gravité d'un dossier, sur sa pastille.
    static func severity(_ level: Int) -> String {
        switch level {
        case 5...: String(localized: "ILLÉGAL")
        case 4: String(localized: "GRAVE")
        case 3: String(localized: "MOYEN")
        default: String(localized: "LÉGER")
        }
    }

    /// Ce qu'une décision passée a fait, au passé.
    static func done(_ code: String) -> String {
        switch code {
        case "warn": String(localized: "Averti")
        case "mask": String(localized: "Masquée")
        case "remove": String(localized: "Retirée")
        case "suspend": String(localized: "Compte suspendu")
        case "restore": String(localized: "Remise en ligne")
        case "blur": String(localized: "Floutée")
        default: String(localized: "Classée sans suite")
        }
    }

    /// Ce que l'examen automatique a fait (il ne retire pas : il refuse de mettre en ligne).
    static func doneByScreening(_ code: String) -> String {
        switch code {
        case "remove": String(localized: "Refusée")
        case "mask": String(localized: "Masquée")
        default: String(localized: "Floutée")
        }
    }

    static func kind(_ code: String) -> String {
        switch code {
        case "work": String(localized: "Œuvre")
        case "account": String(localized: "Compte")
        case "message": String(localized: "Message")
        default: String(localized: "Son")
        }
    }

    static func score(_ code: String) -> String {
        switch code {
        case "sexual": String(localized: "Sexuel")
        case "nudity": String(localized: "Nudité")
        case "gore": String(localized: "Sang")
        default: String(localized: "Choquant")
        }
    }

    static func service(_ code: String) -> String {
        switch code {
        case "sightengine": String(localized: "Sightengine · examen")
        case "openai": String(localized: "OpenAI · second lecteur des textes")
        case "registry": String(localized: "KHIS Rights · registre")
        case "disk": String(localized: "Disque du serveur")
        default: String(localized: "Œuvres en attente d'examen")
        }
    }

    static func meter(_ code: String) -> String {
        switch code {
        case "day": String(localized: "Aujourd'hui")
        case "month": String(localized: "Ce mois")
        default: String(localized: "Occupé")
        }
    }

    static func state(_ code: String) -> String {
        switch code {
        case "ok": String(localized: "Répond")
        case "warn": String(localized: "À surveiller")
        case "down": String(localized: "En panne")
        default: String(localized: "Pas branché")
        }
    }

    /// « il y a 9 h », « il y a 2 j » : depuis quand un dossier attend.
    static func age(_ date: Date, now: Date = .now) -> String {
        let minutes = max(0, Int(now.timeIntervalSince(date) / 60))
        if minutes < 60 { return String(localized: "\(max(minutes, 1)) min") }
        if minutes < 60 * 24 { return String(localized: "\(minutes / 60) h") }
        return String(localized: "\(minutes / (60 * 24)) j")
    }
}
