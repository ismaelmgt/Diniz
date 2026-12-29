import Foundation

/// La langue de l'interface de DINIZ.
///
/// Par défaut, celle du téléphone si l'app la parle, sinon le français (la langue de développement de l'app, où iOS se
/// replie de lui-même). Une langue choisie dans Paramètres → Langue (la liste, la coche sur la langue en cours) passe
/// avant. iOS ne fixe la langue d'une app qu'à son ouverture : un choix vaut à partir de la prochaine ouverture.
///
/// La traduction du contenu des gens (« Voir la traduction », à venir) ne suit pas l'interface : elle vise la langue
/// choisie ici si le traducteur la connaît, sinon celle du téléphone, même quand l'interface n'existe pas dans
/// celle-ci (un téléphone en swahili : l'interface en français, les publications traduites en swahili).
public enum DinizLanguage {
    /// La clé d'iOS pour la langue propre à une app (la même que la page DINIZ des Réglages de l'iPhone).
    private static let key = "AppleLanguages"

    /// Les langues de l'interface, en codes iOS (« fr », « pt-BR », « zh-Hans »).
    public static var available: [String] {
        Bundle.main.localizations.filter { $0.lowercased() != "base" }  // « Base » : pas une langue
    }

    /// La langue de l'interface en ce moment.
    public static var current: String {
        Bundle.main.preferredLocalizations.first ?? "fr"
    }

    /// La langue choisie dans DINIZ, ou nil : DINIZ suit le téléphone.
    public static var chosen: String? {
        guard let id = Bundle.main.bundleIdentifier,
              let list = UserDefaults.standard.persistentDomain(forName: id)?[key] as? [String]
        else { return nil }
        return list.first
    }

    /// Choisit la langue de DINIZ ; elle s'applique à la prochaine ouverture.
    public static func choose(_ code: String) {
        UserDefaults.standard.set([code], forKey: key)
    }

    /// Le nom d'une langue, écrit dans cette langue (« Français », « Deutsch », « 日本語 »).
    public static func name(of code: String) -> String {
        let name = Locale(identifier: code).localizedString(forIdentifier: code) ?? code
        return name.prefix(1).localizedUppercase + name.dropFirst()
    }
}
