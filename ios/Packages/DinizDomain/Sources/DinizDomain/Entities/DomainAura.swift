/// Aura d'un créateur dans un domaine : chiffre, palier (1 à 6), pairs / public, tendance de la semaine.
public struct DomainAura: Identifiable, Equatable, Sendable {
    public let domain: ArtDomain
    public let score: Int
    public let palier: Int
    public let peers: String
    public let publicLevel: String
    /// `nil` tant qu'il n'y a pas une semaine d'historique.
    public let trendPercent: Double?

    public var id: String { domain.rawValue }

    public init(domain: ArtDomain, score: Int, palier: Int, peers: String, publicLevel: String, trendPercent: Double?) {
        self.domain = domain
        self.score = score
        self.palier = palier
        self.peers = peers
        self.publicLevel = publicLevel
        self.trendPercent = trendPercent
    }
}
