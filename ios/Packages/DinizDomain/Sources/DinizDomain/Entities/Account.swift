import Foundation

/// Qui peut me défier en battle. « Proches » : mes abonnés.
public enum ChallengePolicy: String, CaseIterable, Sendable {
    case everyone, close, nobody

    public var label: String {
        switch self {
        case .everyone: String(localized: "Tout le monde")
        case .close: String(localized: "Mes proches")
        case .nobody: String(localized: "Personne")
        }
    }
}

/// Compte de l'utilisateur connecté.
public struct Account: Equatable, Sendable {
    public let id: String
    public let handle: String
    public let displayName: String
    public let verified: Bool
    /// Faux pour un compte créé avant les mots de passe : il faut en définir un pour pouvoir se reconnecter.
    public let hasPassword: Bool
    /// Profil privé : la vitrine est réservée aux abonnés acceptés.
    public var isPrivate: Bool
    public var challengePolicy: ChallengePolicy
    /// Photo de profil ; `nil` : les initiales.
    public var avatarURL: URL?
    /// Présentation, 150 signes au plus.
    public var bio: String
    /// Pronoms, facultatifs.
    public var pronouns: String
    /// Liens (https), 3 au plus.
    public var links: [String]
    /// Œuvres épinglées en tête de l'atelier, dans l'ordre (3 au plus).
    public var pinned: [String]
    /// En tête de l'onglet Infinite : mes fils épinglés (leur œuvre de départ).
    public var pinnedThreads: [String] = []
    /// Codes de secours encore utilisables (mot de passe oublié) ; 0 : à créer.
    public var recoveryCodesLeft: Int
    /// Mon adresse e-mail vérifiée (moi seul la vois) ; vide : aucune.
    public var email: String = ""

    public init(
        id: String, handle: String, displayName: String, verified: Bool, hasPassword: Bool = true, isPrivate: Bool = false,
        challengePolicy: ChallengePolicy = .everyone, avatarURL: URL? = nil, bio: String = "", pronouns: String = "",
        links: [String] = [], pinned: [String] = [], recoveryCodesLeft: Int = 0
    ) {
        self.id = id
        self.handle = handle
        self.displayName = displayName
        self.verified = verified
        self.hasPassword = hasPassword
        self.isPrivate = isPrivate
        self.challengePolicy = challengePolicy
        self.avatarURL = avatarURL
        self.bio = bio
        self.pronouns = pronouns
        self.links = links
        self.pinned = pinned
        self.recoveryCodesLeft = recoveryCodesLeft
    }
}

/// Un compte tout juste créé, et ses codes de secours : montrés une seule fois, à garder.
public struct SignedUp: Equatable, Sendable {
    public let account: Account
    public let recoveryCodes: [String]

    public init(account: Account, recoveryCodes: [String]) {
        self.account = account
        self.recoveryCodes = recoveryCodes
    }
}

/// Un appareil connecté à mon compte.
public struct DeviceSession: Identifiable, Equatable, Sendable {
    public let id: String
    /// Le nom envoyé par l'app (« iPhone, iOS 27 ») ; vide pour une ancienne connexion.
    public let device: String
    public let createdAt: Date
    public let lastUsedAt: Date
    /// L'appareil qui regarde la liste.
    public let isCurrent: Bool

    public init(id: String, device: String, createdAt: Date, lastUsedAt: Date, isCurrent: Bool) {
        self.id = id
        self.device = device
        self.createdAt = createdAt
        self.lastUsedAt = lastUsedAt
        self.isCurrent = isCurrent
    }
}

/// Ce que je personnalise sur mon profil ; l'identifiant, lui, ne change pas.
public struct ProfileDraft: Sendable {
    public var displayName: String
    public var bio: String
    public var pronouns: String
    public var links: [String]
    /// Nouvelle photo ; `nil` : inchangée.
    public var photo: MediaUpload?
    /// Retirer la photo : les initiales reviennent.
    public var removesPhoto: Bool

    public static let bioLimit = 150
    public static let linksLimit = 3

    public init(
        displayName: String, bio: String, pronouns: String, links: [String], photo: MediaUpload? = nil, removesPhoto: Bool = false
    ) {
        self.displayName = displayName
        self.bio = bio
        self.pronouns = pronouns
        self.links = links
        self.photo = photo
        self.removesPhoto = removesPhoto
    }

    public init(_ account: Account) {
        self.init(displayName: account.displayName, bio: account.bio, pronouns: account.pronouns, links: account.links)
    }
}

/// L'onglet du profil qui a ses épingles, en plus de l'atelier : l'Infinite.
public enum ProfilePinTab: String, Sendable {
    case infinite
}
