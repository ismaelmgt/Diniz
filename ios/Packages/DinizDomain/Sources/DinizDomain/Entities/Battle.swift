import Foundation

public enum BattleStatus: String, Sendable {
    case pending, active, closed, cancelled
}

/// Place de l'utilisateur dans une battle.
public enum BattleRole: String, Sendable {
    case none, invited, participant
}

public enum BattleScope: String, CaseIterable, Identifiable, Sendable {
    case active, invitations, results, mine
    public var id: String { rawValue }
}

/// Bandeau de battle affiché sur une œuvre du fil.
public struct BattleTag: Equatable, Sendable {
    public let battleID: String
    public let theme: String
    public let entriesCount: Int
    public let endsAt: Date

    public init(battleID: String, theme: String, entriesCount: Int, endsAt: Date) {
        self.battleID = battleID
        self.theme = theme
        self.entriesCount = entriesCount
        self.endsAt = endsAt
    }
}

/// Participation : anonyme tant que la battle n'est pas clôturée.
public struct BattleEntry: Identifiable, Equatable, Sendable {
    public var work: Work
    public let position: Int
    public let revealed: Bool
    public let authorName: String
    public let sharePercent: Double
    public let rank: Int
    public let stake: Double
    /// Aura reçue pendant le vote, affichée à la fin (0 avant).
    public let points: Int
    /// Ma propre participation : je la reconnais, les autres non.
    public let mine: Bool
    /// La tendance : pendant le vote, sa part de l'aura jusqu'ici, montrée seulement une fois mon aura donnée (0 sinon).
    public let livePercent: Double
    public var id: String { work.id }

    public init(
        work: Work, position: Int, revealed: Bool, authorName: String, sharePercent: Double, rank: Int, stake: Double,
        points: Int = 0, mine: Bool = false, livePercent: Double = 0
    ) {
        self.livePercent = livePercent
        self.work = work
        self.position = position
        self.revealed = revealed
        self.authorName = authorName
        self.sharePercent = sharePercent
        self.rank = rank
        self.stake = stake
        self.points = points
        self.mine = mine
    }
}

/// Où en est un duel de la version D : un thème, deux œuvres, le public choisit avec son aura.
public enum DuelPhase: String, Sendable {
    /// « Jouer » : on cherche un adversaire de mon niveau.
    case waiting
    /// Un défi attend la réponse de l'autre.
    case invited
    /// 24 h pour créer, sous scellé.
    case creating
    /// L'arène : DINIZ a monté le duel ; l'heure où chaque artiste peut retirer son œuvre, avant le vote.
    case announced
    /// 24 h de vote, sans nom.
    case voting
    case closed
    case cancelled
}

/// Ce que je peux lancer après la fin d'un duel.
public enum DuelRematch: String, Sendable {
    case revenge
    case belle
}

/// Une personne dans un duel (adversaire, classement).
public struct BattlePerson: Equatable, Sendable {
    public let name: String
    public let handle: String
    public let avatarURL: URL?

    public init(name: String, handle: String, avatarURL: URL?) {
        self.name = name
        self.handle = handle
        self.avatarURL = avatarURL
    }
}

public struct Battle: Identifiable, Equatable, Sendable {
    public let id: String
    public let domain: ArtDomain
    public let theme: String
    public let status: BattleStatus
    public let endsAt: Date
    public let challengerName: String
    public let participantsCount: Int
    public let entriesCount: Int
    public let myRole: BattleRole
    public let myEntrySent: Bool
    public var entries: [BattleEntry]
    // Version D (vides pour une battle d'avant) :
    /// play, challenge, revenge, belle, final ; vide : une battle d'avant la version D.
    public let kind: String
    public let phase: DuelPhase?
    public let voteStartsAt: Date?
    /// 1, 2 (la revanche), 3 (la belle).
    public let round: Int
    /// Le score de la série pour un participant : [moi, l'adversaire] ; vide sinon.
    public let score: [Int]
    public let opponent: BattlePerson?
    public let rematch: DuelRematch?
    /// Spectateur : j'avais soutenu l'œuvre gagnante (+1 flair).
    public let myFlair: Bool
    /// Le duel à la une du jour.
    public let featured: Bool
    /// Duel annulé par un désistement : l'identifiant de qui s'est retiré ; vide sinon.
    public let withdrawnBy: String

    /// Un duel de la version D (sinon, une battle d'avant, de 2 à 10 créateurs).
    public var isDuel: Bool { !kind.isEmpty }
    /// Un duel de l'arène : DINIZ l'a monté entre deux œuvres déjà publiées, personne n'a choisi son adversaire.
    public var isArena: Bool { kind == "arena" }

    public init(
        id: String, domain: ArtDomain, theme: String, status: BattleStatus, endsAt: Date, challengerName: String,
        participantsCount: Int, entriesCount: Int, myRole: BattleRole, myEntrySent: Bool, entries: [BattleEntry],
        kind: String = "", phase: DuelPhase? = nil, voteStartsAt: Date? = nil, round: Int = 0, score: [Int] = [],
        opponent: BattlePerson? = nil, rematch: DuelRematch? = nil, myFlair: Bool = false, featured: Bool = false,
        withdrawnBy: String = ""
    ) {
        self.id = id
        self.domain = domain
        self.theme = theme
        self.status = status
        self.endsAt = endsAt
        self.challengerName = challengerName
        self.participantsCount = participantsCount
        self.entriesCount = entriesCount
        self.myRole = myRole
        self.myEntrySent = myEntrySent
        self.entries = entries
        self.kind = kind
        self.phase = phase
        self.voteStartsAt = voteStartsAt
        self.round = round
        self.score = score
        self.opponent = opponent
        self.rematch = rematch
        self.myFlair = myFlair
        self.featured = featured
        self.withdrawnBy = withdrawnBy
    }
}

/// Le thème du jour d'un salon : proposé la veille par ses membres ; sans proposition, le jour est à thème libre.
public struct DuelTheme: Equatable, Sendable {
    public let domain: ArtDomain
    /// Le thème ; un jour à thème libre, « Thème libre » (traduit par le serveur).
    public let theme: String
    /// Vrai un jour à thème libre : personne n'avait proposé de thème.
    public let isFree: Bool
    /// Quand il change (minuit UTC).
    public let endsAt: Date

    public init(domain: ArtDomain, theme: String, isFree: Bool = false, endsAt: Date) {
        self.domain = domain
        self.theme = theme
        self.isFree = isFree
        self.endsAt = endsAt
    }
}

/// Le thème du jour et les thèmes proposés pour demain par le salon, les plus soutenus d'abord ; `keys` sont ce qu'on
/// envoie pour voter.
public struct DuelThemes: Equatable, Sendable {
    public let today: DuelTheme
    public let candidates: [String]
    public let keys: [String]
    public let myVote: String
    /// Le thème que j'ai proposé pour demain ; vide : aucun (je peux encore en proposer un).
    public let myProposal: String

    public init(today: DuelTheme, candidates: [String], keys: [String], myVote: String, myProposal: String = "") {
        self.today = today
        self.candidates = candidates
        self.keys = keys
        self.myVote = myVote
        self.myProposal = myProposal
    }
}

/// Une ligne du classement de la saison.
public struct SeasonRow: Equatable, Sendable, Identifiable {
    public let rank: Int
    public let person: BattlePerson
    public let wins: Int
    public let losses: Int
    public var id: String { person.handle }

    public init(rank: Int, person: BattlePerson, wins: Int, losses: Int) {
        self.rank = rank
        self.person = person
        self.wins = wins
        self.losses = losses
    }
}

/// La saison d'un salon : son classement, ma place, mon flair, la finale de la saison passée.
public struct DuelSeason: Equatable, Sendable {
    public let domain: ArtDomain
    public let name: String
    public let endsAt: Date
    public let finalists: Int
    public let ranking: [SeasonRow]
    public let me: SeasonRow?
    public let flair: Int
    public let final: [Battle]

    public init(
        domain: ArtDomain, name: String, endsAt: Date, finalists: Int, ranking: [SeasonRow], me: SeasonRow?, flair: Int,
        final: [Battle]
    ) {
        self.domain = domain
        self.name = name
        self.endsAt = endsAt
        self.finalists = finalists
        self.ranking = ranking
        self.me = me
        self.flair = flair
        self.final = final
    }
}

/// L'onglet Battles : le thème du jour, le duel à la une, mes duels, ma place.
public struct DuelsHome: Equatable, Sendable {
    public let theme: DuelTheme
    public let featured: Battle?
    public let mine: [Battle]
    /// Duels au vote que je n'ai pas encore soutenus.
    public let toVote: Int
    public let season: SeasonRow?
    public let seasonName: String

    public init(theme: DuelTheme, featured: Battle?, mine: [Battle], toVote: Int, season: SeasonRow?, seasonName: String) {
        self.theme = theme
        self.featured = featured
        self.mine = mine
        self.toVote = toVote
        self.season = season
        self.seasonName = seasonName
    }
}

/// « Tes jugements » : les duels où j'ai donné de l'aura pendant le vote.
public struct DuelJudgments: Equatable, Sendable {
    /// Duels clos où j'avais soutenu l'œuvre gagnante.
    public let right: Int
    /// Mes « vu juste » d'affilée, en partant du plus récent.
    public let streak: Int
    /// Duels clos jugés (ces 30 derniers jours).
    public let total: Int
    public let results: [Battle]
    public let ongoing: [Battle]

    public init(right: Int, streak: Int, total: Int, results: [Battle], ongoing: [Battle]) {
        self.right = right
        self.streak = streak
        self.total = total
        self.results = results
        self.ongoing = ongoing
    }
}
