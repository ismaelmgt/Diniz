import Foundation
import DinizDomain
import DinizNetwork

public struct AccountRepositoryLive: AccountRepository {
    private let client: Client
    private let tokens: any TokenStore
    private let baseURL: URL

    public init(client: Client, tokens: any TokenStore, baseURL: URL) {
        self.client = client
        self.tokens = tokens
        self.baseURL = baseURL
    }

    public func currentAccount() async throws -> Account? {
        guard tokens.token() != nil else { return nil }
        return try await mapUnavailable {
            switch try await client.getMe() {
            case .ok(let response): return Account(try response.body.json, baseURL: baseURL)
            case .unauthorized:
                tokens.clear()  // jeton révoqué (mot de passe changé ailleurs, déconnexion) : on repart propre
                return nil
            default: throw DinizFailure.unavailable
            }
        }
    }

    public func signUp(handle: String, displayName: String, password: String, email: String, emailCode: String) async throws -> SignedUp {
        try await mapUnavailable {
            let body = Components.Schemas.AccountCreate(
                displayName: displayName, email: email, emailCode: emailCode, handle: handle, password: password
            )
            switch try await client.createAccount(body: .json(body)) {
            case .created(let response):
                let created = try response.body.json
                try tokens.save(created.accessToken)
                return SignedUp(account: Account(created.account, baseURL: baseURL), recoveryCodes: created.recoveryCodes ?? [])
            case .conflict(let response): throw DinizFailure.rejected(try response.body.json.message)
            case .forbidden(let response):
                // Un code e-mail faux ou expiré a son propre code d'erreur : l'app renvoie à l'étape du code.
                let error = try response.body.json
                throw error.code == "code_email_incorrect" ? DinizFailure.wrongEmailCode(error.message) : DinizFailure.rejected(error.message)
            case .tooManyRequests(let response): throw DinizFailure.rejected(try response.body.json.message)
            case .unprocessableContent:
                throw DinizFailure.rejected(
                    String(localized: "Identifiant : 3 à 30 caractères (a-z, 0-9, _ et .). Mot de passe : 10 caractères au moins.")
                )
            default: throw DinizFailure.unavailable
            }
        }
    }

    public func checkHandle(_ handle: String) async throws -> HandleCheck {
        try await mapUnavailable {
            switch try await client.checkHandle(path: .init(handle: handle)) {
            case .ok(let response):
                let check = try response.body.json
                return HandleCheck(
                    handle: check.handle, isValid: check.valid, isAvailable: check.available, displayName: check.displayName,
                    refusal: check.refusal ?? ""
                )
            default: throw DinizFailure.unavailable
            }
        }
    }

    public func logIn(handle: String, password: String) async throws -> Account {
        try await mapUnavailable {
            switch try await client.login(body: .json(.init(handle: handle, password: password))) {
            case .created(let response):
                let session = try response.body.json
                try tokens.save(session.accessToken)
                return Account(session.account, baseURL: baseURL)
            case .unauthorized(let response): throw DinizFailure.rejected(try response.body.json.message)
            case .tooManyRequests(let response): throw DinizFailure.rejected(try response.body.json.message)
            case .unprocessableContent: throw DinizFailure.rejected(String(localized: "Renseigne ton identifiant et ton mot de passe."))
            default: throw DinizFailure.unavailable
            }
        }
    }

    public func logOut() async {
        _ = try? await client.logout()  // même hors ligne, l'appareil oublie le jeton
        tokens.clear()
    }

    public func changePassword(current: String, new: String) async throws {
        try await mapUnavailable {
            let body = Components.Schemas.PasswordChangeIn(currentPassword: current, newPassword: new)
            switch try await client.changePassword(body: .json(body)) {
            case .noContent: return
            case .unauthorized: throw DinizFailure.notSignedIn
            case .forbidden(let response): throw DinizFailure.rejected(try response.body.json.message)
            case .unprocessableContent: throw DinizFailure.rejected(String(localized: "Le nouveau mot de passe doit faire 10 caractères au moins."))
            default: throw DinizFailure.unavailable
            }
        }
    }

    public func recover(handle: String, code: String, newPassword: String) async throws -> Account {
        try await mapUnavailable {
            let body = Components.Schemas.RecoverIn(code: code, handle: handle, newPassword: newPassword)
            switch try await client.recoverAccount(body: .json(body)) {
            case .created(let response):
                let session = try response.body.json
                try tokens.save(session.accessToken)
                return Account(session.account, baseURL: baseURL)
            case .unauthorized(let response): throw DinizFailure.rejected(try response.body.json.message)
            case .forbidden(let response): throw DinizFailure.rejected(try response.body.json.message)
            case .tooManyRequests(let response): throw DinizFailure.rejected(try response.body.json.message)
            case .unprocessableContent:
                throw DinizFailure.rejected(String(localized: "Vérifie le code de secours et le nouveau mot de passe (10 caractères au moins)."))
            default: throw DinizFailure.unavailable
            }
        }
    }

    public func sendSignupEmailCode(_ email: String) async throws {
        try await mapUnavailable {
            switch try await client.sendSignupEmailCode(body: .json(.init(email: email))) {
            case .noContent: return
            case .conflict(let response): throw DinizFailure.rejected(try response.body.json.message)
            case .forbidden(let response): throw DinizFailure.rejected(try response.body.json.message)
            case .tooManyRequests(let response): throw DinizFailure.rejected(try response.body.json.message)
            case .unprocessableContent: throw DinizFailure.rejected(String(localized: "Cette adresse e-mail n'a pas l'air valide."))
            default: throw DinizFailure.unavailable
            }
        }
    }

    public func sendEmailChangeCode(_ email: String) async throws {
        try await mapUnavailable {
            switch try await client.sendEmailChangeCode(body: .json(.init(email: email))) {
            case .noContent: return
            case .unauthorized: throw DinizFailure.notSignedIn
            case .conflict(let response): throw DinizFailure.rejected(try response.body.json.message)
            case .forbidden(let response): throw DinizFailure.rejected(try response.body.json.message)
            case .tooManyRequests(let response): throw DinizFailure.rejected(try response.body.json.message)
            case .unprocessableContent: throw DinizFailure.rejected(String(localized: "Cette adresse e-mail n'a pas l'air valide."))
            default: throw DinizFailure.unavailable
            }
        }
    }

    public func confirmEmail(code: String) async throws {
        try await mapUnavailable {
            switch try await client.confirmEmail(body: .json(.init(code: code))) {
            case .noContent: return
            case .unauthorized: throw DinizFailure.notSignedIn
            case .conflict(let response): throw DinizFailure.rejected(try response.body.json.message)
            case .forbidden(let response): throw DinizFailure.rejected(try response.body.json.message)
            default: throw DinizFailure.unavailable
            }
        }
    }

    public func sendRecoveryEmailCode(handle: String) async throws {
        try await mapUnavailable {
            switch try await client.sendRecoveryEmailCode(body: .json(.init(handle: handle))) {
            case .noContent: return
            case .forbidden(let response): throw DinizFailure.rejected(try response.body.json.message)
            case .tooManyRequests(let response): throw DinizFailure.rejected(try response.body.json.message)
            default: throw DinizFailure.unavailable
            }
        }
    }

    public func recoverByEmail(handle: String, code: String, newPassword: String) async throws -> Account {
        try await mapUnavailable {
            let body = Components.Schemas.EmailRecoverIn(code: code, handle: handle, newPassword: newPassword)
            switch try await client.recoverAccountByEmail(body: .json(body)) {
            case .created(let response):
                let session = try response.body.json
                try tokens.save(session.accessToken)
                return Account(session.account, baseURL: baseURL)
            case .unauthorized(let response): throw DinizFailure.rejected(try response.body.json.message)
            case .forbidden(let response): throw DinizFailure.rejected(try response.body.json.message)
            case .tooManyRequests(let response): throw DinizFailure.rejected(try response.body.json.message)
            case .unprocessableContent:
                throw DinizFailure.rejected(String(localized: "Vérifie le code reçu par e-mail et le nouveau mot de passe (10 caractères au moins)."))
            default: throw DinizFailure.unavailable
            }
        }
    }

    public func newRecoveryCodes() async throws -> [String] {
        try await mapUnavailable {
            switch try await client.newRecoveryCodes() {
            case .ok(let response): return try response.body.json.codes
            case .unauthorized: throw DinizFailure.notSignedIn
            default: throw DinizFailure.unavailable
            }
        }
    }

    public func sessions() async throws -> [DeviceSession] {
        try await mapUnavailable {
            switch try await client.listSessions() {
            case .ok(let response):
                return try response.body.json.map {
                    DeviceSession(id: $0.id, device: $0.device, createdAt: $0.createdAt, lastUsedAt: $0.lastUsedAt, isCurrent: $0.current)
                }
            case .unauthorized: throw DinizFailure.notSignedIn
            default: throw DinizFailure.unavailable
            }
        }
    }

    public func endSession(id: String) async throws {
        try await mapUnavailable {
            switch try await client.endSession(path: .init(sessionId: id)) {
            case .noContent: return
            case .unauthorized: throw DinizFailure.notSignedIn
            case .notFound(let response): throw DinizFailure.rejected(try response.body.json.message)
            default: throw DinizFailure.unavailable
            }
        }
    }

    public func setChallengePolicy(_ policy: ChallengePolicy) async throws {
        try await mapUnavailable {
            let value = Components.Schemas.ChallengePolicy(rawValue: policy.rawValue) ?? .everyone
            switch try await client.setChallengePolicy(body: .json(.init(policy: value))) {
            case .noContent: return
            case .unauthorized: throw DinizFailure.notSignedIn
            default: throw DinizFailure.unavailable
            }
        }
    }

    public func updateProfile(_ draft: ProfileDraft) async throws {
        try await mapUnavailable {
            // La nouvelle photo est d'abord envoyée comme n'importe quel média ; le serveur en tire un carré de 400 px.
            var photoID: String?
            if let photo = draft.photo { photoID = try await uploadMedia(photo, with: client) }
            let body = Components.Schemas.ProfileUpdateIn(
                avatarMediaId: photoID, bio: draft.bio, displayName: draft.displayName, links: draft.links,
                pronouns: draft.pronouns, removeAvatar: draft.removesPhoto
            )
            switch try await client.updateMyProfile(body: .json(body)) {
            case .ok: return
            case .unauthorized: throw DinizFailure.notSignedIn
            case .forbidden(let response): throw DinizFailure.rejected(try response.body.json.message)
            case .notFound(let response): throw DinizFailure.rejected(try response.body.json.message)
            case .unsupportedMediaType(let response): throw DinizFailure.rejected(try response.body.json.message)
            case .unprocessableContent:
                throw DinizFailure.rejected(String(localized: "Vérifie ton profil : un nom, 150 signes au plus, 3 liens au plus."))
            default: throw DinizFailure.unavailable
            }
        }
    }

    public func setPinned(_ workIDs: [String]) async throws {
        try await mapUnavailable {
            switch try await client.setMyPins(body: .json(.init(workIds: workIDs))) {
            case .ok: return
            case .unauthorized: throw DinizFailure.notSignedIn
            case .forbidden(let response): throw DinizFailure.rejected(try response.body.json.message)
            case .notFound(let response): throw DinizFailure.rejected(try response.body.json.message)
            case .unprocessableContent: throw DinizFailure.rejected(String(localized: "3 œuvres épinglées au plus."))
            default: throw DinizFailure.unavailable
            }
        }
    }

    public func setTabPins(_ tab: ProfilePinTab, workIDs: [String]) async throws {
        try await mapUnavailable {
            let path = Operations.SetMyTabPins.Input.Path(tab: .infinite)
            switch try await client.setMyTabPins(path: path, body: .json(.init(workIds: workIDs))) {
            case .ok: return
            case .unauthorized: throw DinizFailure.notSignedIn
            case .forbidden(let response): throw DinizFailure.rejected(try response.body.json.message)
            case .notFound(let response): throw DinizFailure.rejected(try response.body.json.message)
            case .unprocessableContent: throw DinizFailure.rejected(String(localized: "3 épingles au plus par onglet."))
            default: throw DinizFailure.unavailable
            }
        }
    }
}
