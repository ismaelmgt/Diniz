import Foundation

/// Une ligne d'activité. Jamais de relance pour faire revenir, ni d'alerte sur les abonnés gagnés.
public struct ActivityItem: Identifiable, Equatable, Sendable {
    public enum Kind: String, Sendable {
        case auraReceived = "aura_received"
        case auraNegative = "aura_negative"
        case challenge
        case duelStarted = "duel_started"
        /// L'adversaire s'est désisté (rang 1 : je gagne par forfait).
        case duelWithdrawn = "duel_withdrawn"
        case battleResult = "battle_result"
        case followRequest = "follow_request"
        /// Un compte privé a accepté ma demande d'abonnement (acteur : ce compte).
        case followAccepted = "follow_accepted"
        case newWork = "new_work"
        /// Une connexion à mon compte depuis un appareil (titre : son nom) ; `ref` « recovery » : par un code de secours.
        case newLogin = "new_login"
        /// Modération (`ref` : la décision, à lire en entier) : une décision sur ce que j'ai publié ou sur mon compte,
        /// la suite donnée à mon signalement, l'issue de mon recours.
        case moderationDecision = "moderation_decision"
        case reportOutcome = "report_outcome"
        case appealOutcome = "appeal_outcome"
    }

    public let id: String
    public let kind: Kind
    /// Compte le plus récent à l'origine ; vide s'il n'y en a pas.
    public let actorName: String
    /// Identifiant de ce compte, pour ouvrir sa page ; vide s'il n'y en a pas.
    public let actorHandle: String
    /// Photo du compte à l'origine ; `nil` : les initiales.
    public let actorAvatarURL: URL?
    public let othersCount: Int
    public let title: String
    public let points: Double
    public let rank: Int
    public let createdAt: Date
    public let isUnread: Bool
    /// Ce que la ligne désigne (battle, appel…) ; pour une connexion, « recovery » si elle vient d'un code de secours.
    public let ref: String

    public init(
        id: String, kind: Kind, actorName: String, othersCount: Int, title: String, points: Double, rank: Int,
        createdAt: Date, isUnread: Bool, actorAvatarURL: URL? = nil, actorHandle: String = "", ref: String = ""
    ) {
        self.id = id
        self.kind = kind
        self.actorName = actorName
        self.actorHandle = actorHandle
        self.actorAvatarURL = actorAvatarURL
        self.othersCount = othersCount
        self.title = title
        self.points = points
        self.rank = rank
        self.createdAt = createdAt
        self.isUnread = isUnread
        self.ref = ref
    }
}

/// Types de notifications activés.
public struct NotificationSettings: Equatable, Sendable {
    public var auraReceived: Bool
    public var auraNegative: Bool
    public var challenge: Bool
    public var results: Bool
    public var newCall: Bool
    public var followRequest: Bool
    public var newWork: Bool
    /// Le résumé de la semaine par mail, le dimanche (adresse vérifiée).
    public var weeklyMail: Bool

    public init(
        auraReceived: Bool, auraNegative: Bool, challenge: Bool, results: Bool, newCall: Bool,
        followRequest: Bool, newWork: Bool, weeklyMail: Bool = false
    ) {
        self.weeklyMail = weeklyMail
        self.auraReceived = auraReceived
        self.auraNegative = auraNegative
        self.challenge = challenge
        self.results = results
        self.newCall = newCall
        self.followRequest = followRequest
        self.newWork = newWork
    }
}
