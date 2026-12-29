import Foundation

/// Ce qu'on signale : une œuvre, un compte, ou un problème de l'app.
public enum ReportKind: String, Sendable, Hashable {
    case work, account, problem

    /// Motifs proposés selon ce qu'on signale.
    public var reasons: [ReportReason] {
        switch self {
        case .work: [.inappropriate, .rights, .productPlacement, .harassment, .spam, .other]
        case .account: [.impersonation, .productPlacement, .harassment, .inappropriate, .spam, .other]
        case .problem: [.bug, .other]
        }
    }
}

public enum ReportReason: String, Sendable, Hashable, CaseIterable {
    case inappropriate, harassment, rights, spam, impersonation, productPlacement = "product_placement", bug, other

    public var label: String {
        switch self {
        case .inappropriate: String(localized: "Contenu choquant ou illégal")
        case .harassment: String(localized: "Harcèlement ou haine")
        case .rights: String(localized: "Œuvre volée (droits d'auteur)")
        case .spam: String(localized: "Spam ou arnaque")
        case .impersonation: String(localized: "Usurpation d'identité")
        case .productPlacement: String(localized: "Placement de produit ou contenu sponsorisé")
        case .bug: String(localized: "Quelque chose ne marche pas")
        case .other: String(localized: "Autre")
        }
    }
}

/// Un signalement envoyé, tel que son auteur le retrouve dans « Mes signalements ».
public struct Report: Sendable, Hashable, Identifiable {
    public let id: String
    public let kind: ReportKind
    public let targetLabel: String
    public let reason: ReportReason
    public let isReviewed: Bool
    public let createdAt: Date

    public init(id: String, kind: ReportKind, targetLabel: String, reason: ReportReason, isReviewed: Bool, createdAt: Date) {
        self.id = id
        self.kind = kind
        self.targetLabel = targetLabel
        self.reason = reason
        self.isReviewed = isReviewed
        self.createdAt = createdAt
    }
}
