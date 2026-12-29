import Foundation

/// Une décision de modération qui me concerne, telle que je peux la lire : en entier si j'en suis l'auteur (la règle,
/// la motivation, le recours possible), seulement la suite donnée si je l'avais signalée. Jamais qui a modéré.
public struct ModerationNotice: Equatable, Sendable {
    public enum Action: String, Sendable {
        case warn, mask, remove, suspend, restore, blur, dismiss
    }

    public enum Target: String, Sendable {
        case work, account, sound, message
    }

    /// Mon recours : ma demande, puis l'issue motivée.
    public struct Appeal: Equatable, Sendable {
        public enum Outcome: String, Sendable { case upheld, overturned }

        public let statement: String
        public let createdAt: Date
        /// `nil` tant que le recours est en examen.
        public let outcome: Outcome?
        public let response: String

        public init(statement: String, createdAt: Date, outcome: Outcome?, response: String) {
            self.statement = statement
            self.createdAt = createdAt
            self.outcome = outcome
            self.response = response
        }
    }

    public let id: String
    /// Vrai : la décision touche ce que j'ai publié (ou mon compte) ; faux : je l'avais signalé.
    public let isAuthor: Bool
    public let target: Target
    public let targetLabel: String
    public let action: Action
    public let rule: String
    public let statement: String
    /// Durée d'une suspension, en jours.
    public let days: Int?
    /// Prise par l'examen automatique : une personne examine le recours.
    public let isAutomated: Bool
    public let createdAt: Date
    /// Date limite pour contester ; `nil` s'il n'y a rien à contester.
    public let appealUntil: Date?
    public let appeal: Appeal?

    public init(
        id: String, isAuthor: Bool, target: Target, targetLabel: String, action: Action, rule: String,
        statement: String, days: Int?, isAutomated: Bool, createdAt: Date, appealUntil: Date?, appeal: Appeal?
    ) {
        self.id = id
        self.isAuthor = isAuthor
        self.target = target
        self.targetLabel = targetLabel
        self.action = action
        self.rule = rule
        self.statement = statement
        self.days = days
        self.isAutomated = isAutomated
        self.createdAt = createdAt
        self.appealUntil = appealUntil
        self.appeal = appeal
    }

    /// On peut contester tant que le délai court et qu'aucun recours n'a été fait.
    public var canAppeal: Bool {
        guard isAuthor, appeal == nil, let appealUntil else { return false }
        return appealUntil > .now
    }
}
