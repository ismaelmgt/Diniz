public struct LoadCurrentAccount: Sendable {
    private let repository: any AccountRepository
    public init(repository: any AccountRepository) { self.repository = repository }
    public func callAsFunction() async throws -> Account? { try await repository.currentAccount() }
}

public struct SignUp: Sendable {
    private let repository: any AccountRepository
    public init(repository: any AccountRepository) { self.repository = repository }
    public func callAsFunction(
        handle: String, displayName: String, password: String, email: String = "", emailCode: String = ""
    ) async throws -> SignedUp {
        try await repository.signUp(handle: handle, displayName: displayName, password: password, email: email, emailCode: emailCode)
    }
}

/// L'adresse e-mail du compte : la vérifier à l'inscription, l'ajouter ou la changer, retrouver son compte avec elle.
public struct ManageEmail: Sendable {
    private let repository: any AccountRepository
    public init(repository: any AccountRepository) { self.repository = repository }
    public func sendSignupCode(_ email: String) async throws { try await repository.sendSignupEmailCode(email) }
    public func sendChangeCode(_ email: String) async throws { try await repository.sendEmailChangeCode(email) }
    public func confirm(code: String) async throws { try await repository.confirmEmail(code: code) }
    public func sendRecoveryCode(handle: String) async throws { try await repository.sendRecoveryEmailCode(handle: handle) }
    public func recover(handle: String, code: String, newPassword: String) async throws -> Account {
        try await repository.recoverByEmail(handle: handle, code: code, newPassword: newPassword)
    }
}

/// Mot de passe oublié : se reconnecter avec un code de secours et un nouveau mot de passe.
public struct RecoverAccount: Sendable {
    private let repository: any AccountRepository
    public init(repository: any AccountRepository) { self.repository = repository }
    public func callAsFunction(handle: String, code: String, newPassword: String) async throws -> Account {
        try await repository.recover(handle: handle, code: code, newPassword: newPassword)
    }
}

/// Sécurité du compte : les appareils connectés, les codes de secours.
public struct ManageSecurity: Sendable {
    private let repository: any AccountRepository
    public init(repository: any AccountRepository) { self.repository = repository }
    public func sessions() async throws -> [DeviceSession] { try await repository.sessions() }
    public func endSession(id: String) async throws { try await repository.endSession(id: id) }
    public func newRecoveryCodes() async throws -> [String] { try await repository.newRecoveryCodes() }
}

public struct LogIn: Sendable {
    private let repository: any AccountRepository
    public init(repository: any AccountRepository) { self.repository = repository }
    public func callAsFunction(handle: String, password: String) async throws -> Account {
        try await repository.logIn(handle: handle, password: password)
    }
}

public struct LogOut: Sendable {
    private let repository: any AccountRepository
    /// Ce qui doit partir pendant que le compte est encore connecté (les jetons push de ce téléphone).
    private let beforeLogOut: @Sendable () async -> Void
    public init(repository: any AccountRepository, beforeLogOut: @escaping @Sendable () async -> Void = {}) {
        self.repository = repository
        self.beforeLogOut = beforeLogOut
    }
    public func callAsFunction() async {
        await beforeLogOut()
        await repository.logOut()
    }
}

public struct ChangePassword: Sendable {
    private let repository: any AccountRepository
    public init(repository: any AccountRepository) { self.repository = repository }
    public func callAsFunction(current: String, new: String) async throws {
        try await repository.changePassword(current: current, new: new)
    }
}

public struct PublishWork: Sendable {
    private let repository: any WorkRepository
    public init(repository: any WorkRepository) { self.repository = repository }
    public func callAsFunction(domain: ArtDomain?, title: String, media: [MediaUpload], credits: [CreditDraft] = []) async throws {
        try await repository.publish(domain: domain, title: title, media: media, credits: credits)
    }
}

public struct CheckHandle: Sendable {
    private let repository: any AccountRepository
    public init(repository: any AccountRepository) { self.repository = repository }
    public func callAsFunction(_ handle: String) async throws -> HandleCheck { try await repository.checkHandle(handle) }
}

/// Personnaliser mon profil : photo, nom, présentation, pronoms, liens ; épingler des œuvres.
public struct ManageMyProfile: Sendable {
    private let repository: any AccountRepository
    public init(repository: any AccountRepository) { self.repository = repository }
    public func update(_ draft: ProfileDraft) async throws { try await repository.updateProfile(draft) }
    public func pin(_ workIDs: [String]) async throws { try await repository.setPinned(workIDs) }
    public func pin(_ workIDs: [String], in tab: ProfilePinTab) async throws { try await repository.setTabPins(tab, workIDs: workIDs) }
}

public struct SetChallengePolicy: Sendable {
    private let repository: any AccountRepository
    public init(repository: any AccountRepository) { self.repository = repository }
    public func callAsFunction(_ policy: ChallengePolicy) async throws { try await repository.setChallengePolicy(policy) }
}

/// Gestion d'une œuvre : la modifier ou la supprimer (créateur), voir ses donateurs, retirer son don.
public struct ManageWork: Sendable {
    private let repository: any WorkRepository
    public init(repository: any WorkRepository) { self.repository = repository }
    public func update(workID: String, text: String, altText: String? = nil, credits: [CreditDraft]) async throws -> [WorkCredit] {
        try await repository.update(workID: workID, text: text, altText: altText, credits: credits)
    }
    public func delete(workID: String) async throws { try await repository.delete(workID: workID) }
    public func setSalon(workID: String, domain: ArtDomain?) async throws {
        try await repository.setSalon(workID: workID, domain: domain)
    }
    public func donors(workID: String) async throws -> WorkDonors { try await repository.donors(workID: workID) }
    public func remixes(workID: String) async throws -> [RemixLine] { try await repository.remixes(workID: workID) }
    public func setRemixOpen(workID: String, open: Bool) async throws {
        try await repository.setRemixOpen(workID: workID, open: open)
    }
}
