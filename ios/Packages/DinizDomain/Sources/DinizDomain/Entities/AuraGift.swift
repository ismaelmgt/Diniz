import Foundation

/// Mon don sur une œuvre : au plus `cap` points, dans un seul sens (+ ou −), pour toujours.
/// Je peux le reprendre à tout moment, ce qui libère la place.
public struct MyWorkAura: Equatable, Sendable {
    /// Signé : positif, négatif, ou 0 si je n'ai rien donné.
    public let points: Int
    public let cap: Int
    /// Mon œuvre (même anonyme en battle) : je ne peux pas lui donner d'aura, le bouton est éteint.
    public let isOwn: Bool
    /// Mon vote dans un duel : 5 points se partagent entre les deux œuvres, rien ne se retire à aucune.
    public let isDuel: Bool

    public init(points: Int, cap: Int, isOwn: Bool = false, isDuel: Bool = false) {
        self.points = points
        self.cap = cap
        self.isOwn = isOwn
        self.isDuel = isDuel
    }

    /// Le plus bas que je peux régler : −`cap`, ou 0 dans un duel (un retrait fait ailleurs, déjà là, peut y rester).
    public var floor: Int { isDuel ? min(0, points) : -cap }

    /// Ce qu'il reste à donner sur cette œuvre.
    public var room: Int { max(0, cap - abs(points)) }
}

/// Résultat d'un don : nouvelle aura de l'œuvre et mon don sur elle.
public struct AuraGiftResult: Equatable, Sendable {
    public let aura: WorkAura
    public let mine: MyWorkAura

    public init(aura: WorkAura, mine: MyWorkAura) {
        self.aura = aura
        self.mine = mine
    }
}
