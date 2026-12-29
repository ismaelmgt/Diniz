import Foundation

/// Configuration de l'app. Adresse du serveur, par ordre de priorité :
/// variable d'environnement DINIZ_API_URL (schéma Xcode), clé DinizAPIURL de l'Info.plist
/// (réglage DINIZ_API_URL du build Debug, pour un iPhone sur le réseau local), sinon le serveur local.
enum AppConfiguration {
    static var apiBaseURL: URL {
        if let value = ProcessInfo.processInfo.environment["DINIZ_API_URL"], let url = URL(string: value) {
            return url
        }
        if let value = Bundle.main.object(forInfoDictionaryKey: "DinizAPIURL") as? String,
           !value.isEmpty, !value.hasPrefix("$("), let url = URL(string: value) {
            return url
        }
        return URL(string: "http://localhost:8000")!
    }
}
