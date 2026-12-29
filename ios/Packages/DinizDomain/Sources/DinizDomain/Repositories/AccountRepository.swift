public protocol AccountRepository: Sendable {
    /// Compte connecté, ou `nil` si aucun jeton n'est enregistré.
    func currentAccount() async throws -> Account?
    /// Le compte, connecté sur cet appareil, et ses codes de secours (montrés une seule fois).
    /// `email` vide : sans adresse ; sinon `emailCode` est le code reçu dessus (`sendSignupEmailCode`).
    func signUp(handle: String, displayName: String, password: String, email: String, emailCode: String) async throws -> SignedUp
    /// Inscription : un code à 6 chiffres sur cette adresse (il vaut 15 minutes).
    func sendSignupEmailCode(_ email: String) async throws
    /// Ajouter ou changer mon adresse : un code sur la nouvelle, puis `confirmEmail`.
    func sendEmailChangeCode(_ email: String) async throws
    func confirmEmail(code: String) async throws
    /// Mot de passe oublié : un code sur l'adresse vérifiée du compte, puis `recoverByEmail`.
    func sendRecoveryEmailCode(handle: String) async throws
    func recoverByEmail(handle: String, code: String, newPassword: String) async throws -> Account
    func checkHandle(_ handle: String) async throws -> HandleCheck
    /// Connexion sur cet appareil avec l'identifiant et le mot de passe.
    func logIn(handle: String, password: String) async throws -> Account
    /// Déconnexion de cet appareil (le jeton est révoqué côté serveur et effacé du Trousseau).
    func logOut() async
    /// Nouveau mot de passe ; `current` vide si le compte n'en a pas encore. Les autres appareils sont déconnectés.
    func changePassword(current: String, new: String) async throws
    func setChallengePolicy(_ policy: ChallengePolicy) async throws
    /// Mot de passe oublié : un code de secours (une seule fois) et le nouveau mot de passe ; connecte cet appareil,
    /// déconnecte les autres.
    func recover(handle: String, code: String, newPassword: String) async throws -> Account
    /// De nouveaux codes de secours, montrés une seule fois ; les anciens ne valent plus.
    func newRecoveryCodes() async throws -> [String]
    /// Mes appareils connectés, le plus récemment utilisé d'abord.
    func sessions() async throws -> [DeviceSession]
    /// Déconnecter un de mes appareils.
    func endSession(id: String) async throws
    /// Photo, nom, présentation, pronoms et liens de mon profil.
    func updateProfile(_ draft: ProfileDraft) async throws
    /// Mes œuvres épinglées en tête de l'atelier, dans l'ordre (3 au plus).
    func setPinned(_ workIDs: [String]) async throws
    /// Les épingles de l'onglet Infinite du profil (mes fils).
    func setTabPins(_ tab: ProfilePinTab, workIDs: [String]) async throws
}
