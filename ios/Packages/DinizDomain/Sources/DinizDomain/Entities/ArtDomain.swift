/// Domaine artistique : chaque domaine a son salon, son aura et son statut Créateur.
public enum ArtDomain: String, CaseIterable, Sendable, Identifiable {
    case cinema
    case musique
    case photo
    case danse
    case theatre
    case ecriture
    case peinture
    case illustration
    case streetart
    case numerique
    case mode
    case artisanat
    case architecture
    case societe

    public var id: String { rawValue }
}
