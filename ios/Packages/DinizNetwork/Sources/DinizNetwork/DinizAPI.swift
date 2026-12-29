import Foundation
import HTTPTypes
import OpenAPIRuntime
import OpenAPIURLSession

/// Point d'entrée réseau : construit le client généré pour une adresse de serveur.
public enum DinizAPI {
    /// - Parameter accessToken: fournit le jeton courant ; il est ajouté à chaque requête quand il existe.
    public static func client(baseURL: URL, accessToken: @escaping @Sendable () -> String?) -> Client {
        Client(
            serverURL: baseURL,
            configuration: Configuration(dateTranscoder: FlexibleISO8601DateTranscoder()),
            transport: URLSessionTransport(),
            middlewares: [AuthMiddleware(accessToken: accessToken)]
        )
    }
}

public extension Notification.Name {
    /// Le serveur ne reconnaît plus la session de ce téléphone (compte supprimé ailleurs, base remise à zéro, mot de
    /// passe changé, déconnexion depuis un autre appareil, inactivité) : l'app oublie le jeton et revient à l'accueil.
    static let dinizSessionEnded = Notification.Name("dinizSessionEnded")
}

/// Ajoute « Authorization: Bearer … » aux requêtes quand un jeton est enregistré, et la langue dans laquelle l'app est
/// affichée : le serveur répond dans la même (messages d'erreur, « Pourquoi » du fil, motifs des décisions).
/// Une requête faite avec un jeton et refusée en 401 annonce la fin de la session (`dinizSessionEnded`), sauf la
/// connexion, la récupération et la déconnexion, dont le 401 dit autre chose (identifiants faux, jeton déjà oublié).
struct AuthMiddleware: ClientMiddleware {
    let accessToken: @Sendable () -> String?
    private static let ownRefusals: Set<String> = ["login", "recoverAccount", "logout"]
    /// 2 : « … a accepté ta demande d'abonnement » (`follow_accepted`).
    private static let activityVersion = "2"

    func intercept(
        _ request: HTTPRequest,
        body: HTTPBody?,
        baseURL: URL,
        operationID: String,
        next: @Sendable (HTTPRequest, HTTPBody?, URL) async throws -> (HTTPResponse, HTTPBody?)
    ) async throws -> (HTTPResponse, HTTPBody?) {
        var request = request
        request.headerFields[.acceptLanguage] = Bundle.main.preferredLocalizations.first ?? "fr"
        // Le nom de l'appareil, pour la liste « Appareils connectés » et l'alerte d'une nouvelle connexion.
        if let device = HTTPField.Name("X-Diniz-Device") { request.headerFields[device] = DeviceName.current }
        // Les types d'activité que cette app sait lire : le serveur tait les plus récents à une app plus ancienne, dont
        // la liste fermée échouerait tout entière sur un type inconnu. À monter avec chaque nouveau type.
        if let activity = HTTPField.Name("X-Diniz-Activity") { request.headerFields[activity] = Self.activityVersion }
        let token = accessToken()
        if let token {
            request.headerFields[.authorization] = "Bearer \(token)"
        }
        let (response, responseBody) = try await next(request, body, baseURL)
        if response.status.code == 401, token != nil, !Self.ownRefusals.contains(operationID) {
            await MainActor.run { NotificationCenter.default.post(name: .dinizSessionEnded, object: nil) }
        }
        return (response, responseBody)
    }
}

/// Dates ISO 8601 avec ou sans fraction de seconde (le serveur envoie les microsecondes quand il en a).
struct FlexibleISO8601DateTranscoder: DateTranscoder {
    func encode(_ date: Date) throws -> String {
        Self.formatter(fractional: true).string(from: date)
    }

    func decode(_ string: String) throws -> Date {
        if let date = Self.formatter(fractional: true).date(from: string) ?? Self.formatter(fractional: false).date(from: string) {
            return date
        }
        throw DecodingError.dataCorrupted(.init(codingPath: [], debugDescription: String(localized: "Date ISO 8601 invalide : \(string)")))
    }

    private static func formatter(fractional: Bool) -> ISO8601DateFormatter {
        let formatter = ISO8601DateFormatter()
        formatter.formatOptions = fractional ? [.withInternetDateTime, .withFractionalSeconds] : [.withInternetDateTime]
        return formatter
    }
}

/// « iPhone, iOS 27.0 » : le genre d'appareil et sa version d'iOS (en ASCII, comme tout en-tête HTTP). Le nom donné
/// par la personne à son téléphone n'est pas lu (iOS le réserve).
enum DeviceName {
    static let current: String = {
        var info = utsname()
        uname(&info)
        let machine = withUnsafeBytes(of: &info.machine) { bytes in
            String(decoding: bytes.prefix { $0 != 0 }, as: UTF8.self)
        }
        let kind = machine.hasPrefix("iPad") ? "iPad" : machine.hasPrefix("iPhone") ? "iPhone" : "iPhone Simulator"
        let version = ProcessInfo.processInfo.operatingSystemVersion
        return "\(kind), iOS \(version.majorVersion).\(version.minorVersion)"
    }()
}
