import DinizDomain

public struct ProfileState: Equatable, Sendable {
    public var account: Account?
    public var auras: [DomainAura] = []
    public var loadState: LoadState = .idle
    public var isPublishFormPresented = false
    public var openDomains: [ArtDomain] = []
    public var isSending = false
    public var message: String?
    public var isSettingsPresented = false
    public var isActivityPresented = false
    /// Comptes bloqués (Paramètres → Bloqués).
    public var blocked: [BlockedAccount] = []
    /// Artistes masqués de mes fils (Paramètres → Artistes masqués).
    public var muted: [MutedAccount] = []
    /// Demandes d'abonnement reçues (profil privé), affichées en bandeau sur le Profil.
    public var followRequests: [FollowRequest] = []
    public var isRequestsPresented = false
    /// Les artistes que je suis (mon profil, visible par moi seul) ; la liste s'ouvre depuis l'indicateur.
    public var following: [FollowedAccount] = []
    public var isFollowingPresented = false
    /// Mes abonnés (visibles par moi seul) ; la liste s'ouvre depuis leur nombre, à côté de mon identifiant.
    public var followers: [Follower] = []
    public var isFollowersPresented = false
    public var privacyMessage: String?
    /// Œuvre dont j'ouvre les statistiques depuis mon atelier.
    public var statsWorkID: String?
    public var isPasswordFormPresented = false
    public var passwordMessage: String?

    public init() {}
}

public enum ProfileIntent: Sendable {
    case load
    case logOut
    case openSettings
    case openActivity
    case loadBlocked
    case unblock(handle: String)
    case loadMuted
    case unmute(handle: String)
    case setChallengePolicy(ChallengePolicy)
    case dismissActivity
    case openWorkStats(String)
    case dismissWorkStats
    case setPrivate(Bool)
    case openRequests
    case dismissRequests
    case openFollowing
    case dismissFollowing
    /// Se désabonner depuis la liste, ou se raviser.
    case toggleFollowing(handle: String)
    case openFollowers
    case dismissFollowers
    /// Retirer un abonné (il n'en est pas prévenu).
    case removeFollower(handle: String)
    case answerRequest(handle: String, accept: Bool)
    case dismissSettings
    case openPasswordForm
    case dismissPasswordForm
    case changePassword(current: String, new: String)
    /// Le « + » du profil : publier une œuvre.
    case openPublishForm
    case dismissPublishForm
    case publish(domain: ArtDomain?, title: String, media: [MediaUpload], credits: [CreditDraft])
}
