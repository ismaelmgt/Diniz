/// Échec d'une action, avec ce que l'interface peut en dire.
public enum DinizFailure: Error, Equatable, Sendable {
    /// Il faut un compte pour cette action.
    case notSignedIn
    /// Le serveur refuse l'action et explique pourquoi (règle d'aura, identifiant déjà pris…).
    case rejected(String)
    /// Serveur injoignable ou réponse inattendue.
    case unavailable
    /// Inscription : le code reçu par e-mail est faux ou a expiré (403 `code_email_incorrect`), avec le message du
    /// serveur. L'app renvoie à l'étape du code.
    case wrongEmailCode(String)
}
