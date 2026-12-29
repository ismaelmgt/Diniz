/// Vérification d'un identifiant : format, disponibilité, nom affiché du compte existant.
public struct HandleCheck: Equatable, Sendable {
    public let handle: String
    public let isValid: Bool
    public let isAvailable: Bool
    /// Vide si l'identifiant est libre ou invalide.
    public let displayName: String
    /// Pourquoi ce nom n'est pas permis (charte, nom réservé à l'équipe) ; vide sinon.
    public let refusal: String

    public init(handle: String, isValid: Bool, isAvailable: Bool, displayName: String, refusal: String = "") {
        self.handle = handle
        self.isValid = isValid
        self.isAvailable = isAvailable
        self.displayName = displayName
        self.refusal = refusal
    }
}
