import DinizDomain

public struct BattlesState: Equatable, Sendable {
    /// Battle ouverte en détail (rechargée à chaque ouverture) : un duel de la version D, ou une battle d'avant.
    public var detail: Battle?
    public var detailLoadState: LoadState = .idle
    /// Participations affichées en plein écran, à partir de celle touchée.
    public var viewerEntryID: String?
    public var watched: [String: Double] = [:]
    public var isEntryFormPresented = false
    public var isSending = false
    public var message: String?

    // Version D : un thème, deux œuvres, le public choisit avec son aura.
    /// Le salon de l'onglet (le thème du jour est celui de ce salon).
    public var domain: ArtDomain = .musique
    public var home: DuelsHome?
    public var homeLoadState: LoadState = .idle
    public var season: DuelSeason?
    public var seasonLoadState: LoadState = .idle
    public var isSeasonPresented = false
    /// Le thème de demain : les propositions du salon, au vote à la fin d'un duel.
    public var themes: DuelThemes?
    public var isChallengePresented = false
    /// Ce qui attend une confirmation : lancer une recherche, défier quelqu'un, se désister.
    public var pending: DuelPending?
    /// Le studio, ouvert pour créer ma participation au duel en détail.
    public var isStudioPresented = false

    // L'arène : DINIZ monte les duels, le public juge.
    /// Les duels au vote, ceux que je n'ai pas encore jugés d'abord.
    public var arena: [Battle] = []
    public var arenaLoadState: LoadState = .idle
    /// Le salon de l'arène ; `nil` : tous les salons.
    public var arenaDomain: ArtDomain?
    /// Le flash : les duels jugés depuis l'ouverture de l'arène, et le petit bilan tous les dix.
    public var flash = Flash()
    /// Mon œuvre que DINIZ vient de mettre en duel : je la laisse, ou je la retire avant le vote.
    public var announced: Battle?

    public init() {}
}

/// Le flash : je juge, la tendance s'affiche, le duel suivant arrive tout seul, sans fin. Le compteur ⚡ dit combien
/// j'en ai jugé depuis l'ouverture de l'arène ; tous les dix, un petit bilan passe (combien dans le sens du public).
public struct Flash: Equatable, Sendable {
    public static let recapEvery = 10
    public var judged = 0
    /// Depuis le dernier bilan : duels où mon choix allait dans le sens du public à ce moment-là.
    public var withPublicInBlock = 0
    /// Les duels déjà comptés (la tendance d'un duel peut revenir deux fois).
    public var counted: Set<String> = []
    /// Le bilan à montrer : dans le sens du public sur les dix derniers ; `nil` : rien à montrer.
    public var recap: Int?

    public init() {}
}

/// Une action de duel qui ne part qu'après confirmation : on n'entre jamais dans un duel sans le vouloir.
public enum DuelPending: Equatable, Sendable {
    case play
    case challenge(handle: String, name: String, theme: String)
    case withdraw
}

public enum BattlesIntent: Sendable {
    case open(battleID: String)
    /// Relire le duel ouvert, sans rien effacer (le vote commence dès que les deux œuvres sont envoyées).
    case refreshDetail
    case closeDetail
    case respond(accept: Bool)
    case openEntryForm
    case dismissEntryForm
    case submitEntry(title: String, media: MediaUpload)
    case view(entryID: String)
    case closeViewer
    case shown(workID: String?)
    case progress(workID: String, ratio: Double)
    // Version D
    case loadHome
    case selectDomain(ArtDomain)
    case play
    /// Demander une confirmation avant de jouer, de défier, de se désister.
    case ask(DuelPending)
    case confirmPending
    case cancelPending
    /// Se désister du duel ouvert (recherche ou défi : sans confirmation, rien n'est perdu).
    case withdraw
    case openChallenge
    case closeChallenge
    /// Défier cette personne, sur le thème écrit (vide : celui du jour).
    case challenge(handle: String, theme: String)
    case rematch
    case openSeason
    case closeSeason
    case voteTheme(key: String)
    /// Proposer un thème pour demain.
    case proposeTheme(String)
    case openStudio
    case studioClosed
    /// Suivre (ou ne plus suivre) l'auteur d'une participation révélée.
    case toggleFollow(workID: String)
    /// Un autre duel au vote, que je n'ai pas encore soutenu si possible.
    case nextDuel
    // L'arène
    case loadArena
    case selectArenaDomain(ArtDomain?)
    /// Le bilan des dix derniers a été montré.
    case recapShown
    /// Mon œuvre annoncée : la laisser en battle, ou la retirer avant le vote.
    case keepAnnounced
    case withdrawAnnounced
}
