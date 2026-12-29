import Foundation
import Observation
import DinizDomain

/// Écran d'accueil : création de compte ou connexion.
public enum AuthMode: Sendable {
    case signUp, logIn
}

/// Étapes du parcours d'accueil : une question par écran.
public enum OnboardingStep: Equatable, Sendable {
    case welcome
    case signUpHandle, signUpName, signUpEmail, signUpPassword
    /// Le code à 6 chiffres envoyé sur l'adresse.
    case signUpEmailCode(email: String)
    case logInHandle
    /// Le compte est reconnu : on salue la personne par son nom.
    case logInPassword(displayName: String)
    /// Mot de passe oublié : un code de secours et un nouveau mot de passe.
    case recover(displayName: String)
    /// Mot de passe oublié, par e-mail : le code reçu sur l'adresse du compte et un nouveau mot de passe.
    case recoverByEmail(displayName: String)
    /// Le compte vient d'être créé : ses codes de secours, montrés une seule fois, avant d'entrer.
    case recoveryCodes([String])
}

/// État de l'identifiant saisi à l'inscription, vérifié pendant la frappe.
public enum HandleStatus: Equatable, Sendable {
    case idle, checking, available, taken, invalid, unreachable
    /// Un nom que la charte refuse, ou réservé à l'équipe : la raison, telle que le serveur la donne.
    case refused(String)
}

/// Session de l'app : sans compte connecté, seul le parcours d'accueil est accessible.
@MainActor
@Observable
public final class SessionViewModel {
    public enum Status: Equatable, Sendable {
        /// Vérification du jeton enregistré, au lancement.
        case checking
        case signedOut
        case signedIn(Account)
    }

    public private(set) var status: Status = .checking
    public private(set) var step: OnboardingStep = .welcome
    public private(set) var handleStatus: HandleStatus = .idle
    public private(set) var isSending = false
    public private(set) var message: String?
    /// Au lancement, le serveur ne répond pas : l'écran de chargement le dit, et l'app réessaie seule.
    public private(set) var isUnreachable = false
    public var handle = "" {
        didSet { if step == .signUpHandle, handle != oldValue { scheduleHandleCheck() } }
    }
    /// Le nom affiché : 60 signes au plus, comptés comme le serveur (points de code), sinon la création du compte
    /// échouait à la fin sur un message d'identifiant. Coupé entre deux caractères, jamais au milieu d'un emoji.
    public var displayName = "" {
        didSet {
            let kept = Self.limitedDisplayName(displayName)
            if kept != displayName { displayName = kept }
        }
    }
    public var email = ""
    /// Le code reçu par e-mail à l'inscription, vérifié par le serveur à la création du compte.
    private var emailCode = ""
    /// La session vient d'être refusée par le serveur (401) : la déconnexion qui suit le dit sur l'accueil.
    private var endedByServer = false

    /// Longueur maximale du nom affiché (`display_name`, 60 côté serveur).
    nonisolated static let displayNameLimit = 60

    /// Le nom affiché coupé à 60 points de code, comme le compte le serveur, entre deux caractères (jamais au milieu
    /// d'un emoji). Le même à l'inscription et dans « Modifier le profil ».
    nonisolated static func limitedDisplayName(_ name: String) -> String {
        guard name.unicodeScalars.count > displayNameLimit else { return name }
        var kept = ""
        var count = 0
        for character in name {
            count += character.unicodeScalars.count
            guard count <= displayNameLimit else { break }
            kept.append(character)
        }
        return kept
    }

    private let loadCurrentAccount: LoadCurrentAccount
    private let signUp: SignUp
    private let logIn: LogIn
    private let checkHandle: CheckHandle
    private let recoverAccount: RecoverAccount?
    private let manageEmail: ManageEmail?
    private var checking: Task<Void, Never>?
    /// Le compte tout juste créé, le temps de montrer ses codes de secours.
    private var created: Account?

    public init(
        loadCurrentAccount: LoadCurrentAccount, signUp: SignUp, logIn: LogIn, checkHandle: CheckHandle,
        recoverAccount: RecoverAccount? = nil, manageEmail: ManageEmail? = nil
    ) {
        self.manageEmail = manageEmail
        self.loadCurrentAccount = loadCurrentAccount
        self.signUp = signUp
        self.logIn = logIn
        self.checkHandle = checkHandle
        self.recoverAccount = recoverAccount
    }

    /// Le parcours propose « Mot de passe oublié ? » (l'app sait se reconnecter avec un code de secours).
    public var canRecover: Bool { recoverAccount != nil }
    /// Mot de passe oublié : l'app sait aussi envoyer un code par e-mail.
    public var canRecoverByEmail: Bool { manageEmail != nil }

    /// Identifiant normalisé (minuscules, sans « @ » ni espaces autour).
    public var normalizedHandle: String {
        handle.trimmingCharacters(in: .whitespaces).lowercased().replacingOccurrences(of: "@", with: "")
    }

    /// Le compte enregistré sur ce téléphone, vérifié auprès du serveur. Serveur injoignable (premier lancement lent,
    /// réseau coupé) : on reste sur l'écran de chargement et on réessaie, de plus en plus espacé (2, 4, 8, puis toutes
    /// les 15 s) ; jamais d'entrée sans compte vérifié, et jamais l'écran de connexion à quelqu'un qui est connecté.
    public func load() async {
        var wait: Double = 2
        let load = loadCurrentAccount
        while !Task.isCancelled {
            do {
                // 10 s par essai au plus : une adresse qui ne répond pas ne fait pas attendre la minute du système.
                let account = try await withThrowingTaskGroup(of: Account?.self) { group in
                    group.addTask { try await load() }
                    group.addTask {
                        try await Task.sleep(for: .seconds(10))
                        throw URLError(.timedOut)
                    }
                    defer { group.cancelAll() }
                    return try await group.next() ?? nil
                }
                status = account.map(Status.signedIn) ?? .signedOut
                isUnreachable = false
                return
            } catch {
                isUnreachable = true
                try? await Task.sleep(for: .seconds(wait))
                wait = min(wait * 2, 15)
            }
        }
    }

    public func start(_ mode: AuthMode) {
        message = nil
        step = mode == .signUp ? .signUpHandle : .logInHandle
        if mode == .signUp, !handle.isEmpty { scheduleHandleCheck() }
    }

    public func back() {
        message = nil
        switch step {
        case .welcome: break
        case .signUpHandle, .logInHandle: step = .welcome
        case .signUpName: step = .signUpHandle
        case .signUpEmail: step = .signUpName
        case .signUpEmailCode: step = .signUpEmail
        // Le code n'est vérifié qu'à la création du compte : un code refusé se corrige à l'étape du code, sans en
        // redemander un (il reste valable jusqu'à son expiration).
        case .signUpPassword:
            step = manageEmail == nil ? .signUpName : .signUpEmailCode(email: email.trimmingCharacters(in: .whitespaces))
        case .logInPassword: step = .logInHandle
        case .recover(let name), .recoverByEmail(let name): step = .logInPassword(displayName: name)
        case .recoveryCodes: break  // le compte existe déjà : on ne revient pas en arrière
        }
    }

    /// « Mot de passe oublié ? » depuis l'écran du mot de passe.
    public func forgotPassword() {
        guard case .logInPassword(let name) = step, canRecover else { return }
        message = nil
        step = .recover(displayName: name)
    }

    /// Les codes de secours sont gardés : on entre dans l'app.
    public func codesKept() {
        guard let created else { return }
        RecoveryCodesNotice.clear(for: created.id)
        self.created = nil
        status = .signedIn(created)
        step = .welcome
        displayName = ""
    }

    /// Se reconnecter avec un code de secours et un nouveau mot de passe.
    public func recover(code: String, newPassword: String) async {
        guard let recoverAccount, !isSending else { return }
        isSending = true
        defer { isSending = false }
        do {
            let account = try await recoverAccount(handle: normalizedHandle, code: code, newPassword: newPassword)
            message = nil
            status = .signedIn(account)
            step = .welcome
        } catch DinizFailure.rejected(let reason) {
            message = reason
        } catch {
            message = String(localized: "Le serveur est injoignable. Réessaie dans un instant.")
        }
    }

    public func continueFromHandle() async {
        message = nil
        if step == .signUpHandle {
            guard handleStatus == .available else { return }
            step = .signUpName
            return
        }
        // Le bouton est éteint sur un champ vide ; la touche Entrée du clavier, elle, arrive jusqu'ici.
        guard !isSending, !normalizedHandle.isEmpty else { return }
        isSending = true
        defer { isSending = false }
        do {
            let check = try await checkHandle(normalizedHandle)
            if check.isValid, !check.isAvailable {
                step = .logInPassword(displayName: check.displayName)
            } else {
                message = String(localized: "Aucun compte avec cet identifiant.")
            }
        } catch {
            message = String(localized: "Le serveur est injoignable. Réessaie dans un instant.")
        }
    }

    public func continueFromName() {
        guard !displayName.trimmingCharacters(in: .whitespaces).isEmpty else { return }
        step = manageEmail == nil ? .signUpPassword : .signUpEmail
    }

    /// L'adresse e-mail : un code à 6 chiffres part dessus.
    public func sendEmailCode() async {
        let address = email.trimmingCharacters(in: .whitespaces)
        guard let manageEmail, !isSending, address.contains("@"), address.contains(".") else { return }
        isSending = true
        defer { isSending = false }
        do {
            try await manageEmail.sendSignupCode(address)
            message = nil
            step = .signUpEmailCode(email: address)
        } catch DinizFailure.rejected(let reason) {
            message = reason
        } catch {
            message = String(localized: "Le serveur est injoignable. Réessaie dans un instant.")
        }
    }

    /// Le code reçu : le serveur le vérifie à la création du compte (après le mot de passe).
    public func continueFromEmailCode(_ code: String) {
        emailCode = Self.codeDigits(code)
        guard emailCode.count == 6 else { return }
        message = nil
        step = .signUpPassword
    }

    /// Mot de passe oublié : recevoir un code sur l'adresse du compte.
    public func recoverByEmail() async {
        guard let manageEmail, case .recover(let name) = step, !isSending else { return }
        isSending = true
        defer { isSending = false }
        do {
            try await manageEmail.sendRecoveryCode(handle: normalizedHandle)
            message = nil
            step = .recoverByEmail(displayName: name)
        } catch DinizFailure.rejected(let reason) {
            message = reason
        } catch {
            message = String(localized: "Le serveur est injoignable. Réessaie dans un instant.")
        }
    }

    /// Se reconnecter avec le code reçu par e-mail et un nouveau mot de passe.
    public func recoverWithEmailCode(_ code: String, newPassword: String) async {
        guard let manageEmail, !isSending else { return }
        isSending = true
        defer { isSending = false }
        do {
            let account = try await manageEmail.recover(handle: normalizedHandle, code: Self.codeDigits(code), newPassword: newPassword)
            message = nil
            status = .signedIn(account)
            step = .welcome
        } catch DinizFailure.rejected(let reason) {
            message = reason
        } catch {
            message = String(localized: "Le serveur est injoignable. Réessaie dans un instant.")
        }
    }

    public func submit(password: String) async {
        guard !isSending, !password.isEmpty else { return }
        isSending = true
        defer { isSending = false }
        do {
            if case .logInPassword = step {
                let account = try await logIn(handle: normalizedHandle, password: password)
                message = nil
                status = .signedIn(account)
                step = .welcome
                displayName = ""
            } else {
                let address = email.trimmingCharacters(in: .whitespaces)
                let signedUp = try await signUp(
                    handle: normalizedHandle, displayName: displayName, password: password,
                    email: manageEmail == nil ? "" : address, emailCode: manageEmail == nil ? "" : emailCode
                )
                message = nil
                // Les codes de secours d'abord, une seule fois ; on entre en les ayant gardés.
                if signedUp.recoveryCodes.isEmpty {
                    status = .signedIn(signedUp.account)
                    step = .welcome
                    displayName = ""
                } else {
                    // Gardé sur ce téléphone jusqu'à « C'est noté » : si iOS ferme l'app avant, Sécurité le rappelle.
                    RecoveryCodesNotice.set(for: signedUp.account.id)
                    created = signedUp.account
                    step = .recoveryCodes(signedUp.recoveryCodes)
                }
            }
        } catch DinizFailure.wrongEmailCode(let reason) {
            // Le code e-mail est faux ou a expiré : retour à son étape, avec le message (« Renvoyer un code » y est).
            message = reason
            step = .signUpEmailCode(email: email.trimmingCharacters(in: .whitespaces))
        } catch DinizFailure.rejected(let reason) {
            message = reason
        } catch {
            message = String(localized: "Le serveur est injoignable. Réessaie dans un instant.")
        }
    }

    /// Les chiffres d'un code tapé, en chiffres ASCII : un clavier ou un collé en chiffres arabes-indiens (« ١٢٣ »)
    /// donne « 123 », que le serveur reconnaît. Le reste (espaces, tirets, lettres) est écarté.
    public nonisolated static func codeDigits(_ code: String) -> String {
        String(code.compactMap { character -> Character? in
            guard character.unicodeScalars.count == 1,
                  character.unicodeScalars.first?.properties.numericType == .decimal,
                  let digit = character.wholeNumberValue
            else { return nil }
            return Character(String(digit))
        })
    }

    /// Le serveur ne reconnaît plus la session : appelé juste avant la déconnexion qu'elle déclenche, pour que
    /// l'accueil explique pourquoi on y revient. La déconnexion volontaire ne passe pas par ici et reste muette.
    public func sessionEndedByServer() {
        endedByServer = true
    }

    /// Appelé par le Profil après la déconnexion : retour à l'accueil.
    public func signedOut() {
        message = endedByServer ? String(localized: "Ta session a pris fin. Reconnecte-toi.") : nil
        endedByServer = false
        handle = ""
        displayName = ""
        email = ""
        emailCode = ""
        step = .welcome
        status = .signedOut
    }

    /// Vérifie l'identifiant après une courte pause de frappe (pas une requête par lettre).
    private func scheduleHandleCheck() {
        checking?.cancel()
        let candidate = normalizedHandle
        guard !candidate.isEmpty else {
            handleStatus = .idle
            return
        }
        handleStatus = .checking
        checking = Task { [weak self] in
            try? await Task.sleep(for: .milliseconds(350))
            guard !Task.isCancelled, let self else { return }
            do {
                let check = try await self.checkHandle(candidate)
                guard !Task.isCancelled, candidate == self.normalizedHandle else { return }
                if !check.refusal.isEmpty {
                    self.handleStatus = .refused(check.refusal)
                } else {
                    self.handleStatus = !check.isValid ? .invalid : (check.isAvailable ? .available : .taken)
                }
            } catch {
                self.handleStatus = .unreachable
            }
        }
    }
}
