public protocol BattleRepository: Sendable {
    /// - Parameters:
    ///   - domain: limite aux battles d'un salon ; `nil` pour tous.
    ///   - limit: seulement les premières à finir (le Salon en montre trois) ; `nil` pour toutes.
    func battles(scope: BattleScope, domain: ArtDomain?, limit: Int?) async throws -> [Battle]
    /// Combien de battles de cette portée, sans les détailler.
    func battleCount(scope: BattleScope, domain: ArtDomain?) async throws -> Int
    func battle(id: String) async throws -> Battle
    func respond(battleID: String, accept: Bool) async throws -> Battle
    func submitEntry(battleID: String, title: String, media: MediaUpload) async throws -> Battle

    // Version D : un thème, deux œuvres, le public choisit avec son aura.
    func home(domain: ArtDomain) async throws -> DuelsHome
    /// « Jouer » : un adversaire de mon niveau sur le thème du jour, ou l'attente du premier qui convient.
    func play(domain: ArtDomain) async throws -> Battle
    /// « Défier » : cette personne, sur le thème écrit (vide : celui du jour) ; le duel commence quand elle accepte.
    func duel(domain: ArtDomain, handle: String, theme: String) async throws -> Battle
    /// La revanche, puis la belle à 1 partout.
    func rematch(battleID: String) async throws -> Battle
    /// Se désister tant que le vote n'a pas commencé (forfait si l'adversaire a déjà envoyé son œuvre).
    func withdraw(battleID: String) async throws -> Battle
    func season(domain: ArtDomain) async throws -> DuelSeason
    func themes(domain: ArtDomain) async throws -> DuelThemes
    func voteTheme(domain: ArtDomain, key: String) async throws -> DuelThemes
    /// Proposer un thème pour demain (un par personne et par jour).
    func proposeTheme(domain: ArtDomain, theme: String) async throws -> DuelThemes

    // L'arène : DINIZ monte les duels, le public juge.
    /// Les duels au vote d'un salon (`nil` : tous), ceux que je n'ai pas encore jugés d'abord.
    func arena(domain: ArtDomain?) async throws -> [Battle]
    /// Mes jugements : résultats, duels en cours, combien de fois j'ai vu juste.
    func judged() async throws -> DuelJudgments
}
