import Foundation
import Observation
import DinizDomain

/// Paramètres → Sécurité : mes appareils connectés et mes codes de secours.
@MainActor
@Observable
public final class SecurityViewModel {
    public private(set) var sessions: [DeviceSession] = []
    public private(set) var loadState: LoadState = .idle
    /// Les codes tout juste créés, montrés une seule fois ; `nil` hors de ce moment.
    public private(set) var newCodes: [String]?
    /// Codes restants connus ici après en avoir créé (le compte, lui, se relit au prochain chargement).
    public private(set) var codesLeft: Int?
    public private(set) var isSending = false
    /// Ce qui n'a pas marché, dit dans sa section : l'adresse e-mail, les appareils, les codes de secours.
    public private(set) var emailMessage: String?
    public private(set) var devicesMessage: String?
    public private(set) var codesMessage: String?

    /// L'adresse e-mail : celle qu'un code attend de confirmer, et celle confirmée ici (le compte se relit plus tard).
    public private(set) var pendingEmail: String?
    public private(set) var confirmedEmail: String?

    private let manage: ManageSecurity
    private let email: ManageEmail?

    public init(manage: ManageSecurity, email: ManageEmail? = nil) {
        self.manage = manage
        self.email = email
    }

    public var canManageEmail: Bool { email != nil }

    /// Un code part sur la nouvelle adresse.
    public func sendEmailCode(to address: String) async {
        guard let email, !isSending else { return }
        isSending = true
        defer { isSending = false }
        do {
            try await email.sendChangeCode(address.trimmingCharacters(in: .whitespaces))
            pendingEmail = address.trimmingCharacters(in: .whitespaces).lowercased()
            emailMessage = nil
        } catch DinizFailure.rejected(let reason) {
            emailMessage = reason
        } catch {
            emailMessage = String(localized: "Le serveur est injoignable. Réessaie dans un instant.")
        }
    }

    /// Le code reçu : l'adresse devient celle du compte.
    public func confirmEmail(code: String) async -> Bool {
        guard let email, let pendingEmail, !isSending else { return false }
        isSending = true
        defer { isSending = false }
        do {
            // Les chiffres d'un clavier arabe ou persan (« ١٢٣ ») partent en 0-9, comme à l'inscription.
            try await email.confirm(code: SessionViewModel.codeDigits(code))
            confirmedEmail = pendingEmail
            self.pendingEmail = nil
            emailMessage = nil
            return true
        } catch DinizFailure.rejected(let reason) {
            emailMessage = reason
        } catch {
            emailMessage = String(localized: "Le serveur est injoignable. Réessaie dans un instant.")
        }
        return false
    }

    /// Recommencer avec une autre adresse.
    public func cancelEmailChange() {
        pendingEmail = nil
        emailMessage = nil
    }

    public func loadSessions() async {
        if sessions.isEmpty { loadState = .loading }
        do {
            sessions = try await manage.sessions()
            loadState = .loaded
        } catch {
            loadState = .failed
        }
    }

    /// Déconnecter un appareil : il quitte la liste tout de suite, revient si le serveur refuse.
    public func end(_ id: String) async {
        guard let index = sessions.firstIndex(where: { $0.id == id }) else { return }
        let removed = sessions.remove(at: index)
        do {
            try await manage.endSession(id: id)
            devicesMessage = nil
        } catch {
            sessions.insert(removed, at: min(index, sessions.count))
            devicesMessage = String(localized: "L'appareil n'a pas pu être déconnecté. Réessaie dans un instant.")
        }
    }

    /// De nouveaux codes de secours ; les anciens ne valent plus. `accountID` : le compte dont les codes de l'inscription
    /// n'avaient jamais été notés ; l'alerte s'en va avec les nouveaux.
    public func makeCodes(accountID: String? = nil) async {
        guard !isSending else { return }
        isSending = true
        defer { isSending = false }
        do {
            let codes = try await manage.newRecoveryCodes()
            if let accountID { RecoveryCodesNotice.clear(for: accountID) }
            newCodes = codes
            codesLeft = codes.count
            codesMessage = nil
        } catch {
            codesMessage = String(localized: "Les codes n'ont pas pu être créés. Réessaie dans un instant.")
        }
    }

    /// Les codes sont gardés : ils ne s'affichent plus.
    public func codesSeen() {
        newCodes = nil
    }
}

/// Les codes de secours montrés une seule fois à l'inscription, pas encore confirmés comme gardés (« C'est noté ») :
/// iOS a pu fermer l'app pendant qu'on allait les noter, et ils ne s'affichent plus. Un drapeau de ce téléphone, propre
/// au compte : posé à l'inscription, ôté par « C'est noté » ou de nouveaux codes ; tant qu'il est là, Sécurité alerte.
enum RecoveryCodesNotice {
    private static func key(_ accountID: String) -> String { "diniz.recoveryCodesNotNoted.\(accountID)" }

    static func isPending(for accountID: String) -> Bool {
        UserDefaults.standard.bool(forKey: key(accountID))
    }

    static func set(for accountID: String) {
        UserDefaults.standard.set(true, forKey: key(accountID))
    }

    static func clear(for accountID: String) {
        UserDefaults.standard.removeObject(forKey: key(accountID))
    }
}
