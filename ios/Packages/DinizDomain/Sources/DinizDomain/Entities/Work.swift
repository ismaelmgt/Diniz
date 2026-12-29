import Foundation

/// Une personne créditée sur une œuvre (« au son », « à l'image »…).
public struct WorkCredit: Equatable, Sendable, Identifiable {
    public let handle: String
    public let displayName: String
    public let role: String
    public var id: String { handle + role }

    public init(handle: String, displayName: String, role: String) {
        self.handle = handle
        self.displayName = displayName
        self.role = role
    }
}

/// Une œuvre telle qu'affichée dans les fils.
public struct Work: Identifiable, Equatable, Sendable {
    public let id: String
    /// Salon du Créatif ; `nil` : publication libre.
    public let domain: ArtDomain?
    /// Texte de la publication (2 200 caractères au plus) : il tient lieu de titre.
    public let title: String
    public let creatorHandle: String
    public let creatorName: String
    /// Photo de profil de l'auteur ; `nil` : ses initiales.
    public var creatorAvatarURL: URL?
    /// Dans un fil : pourquoi elle est là (exploration, nouveau créateur, tu suis…), dit par le serveur ; `nil` ailleurs.
    public var feedWhy: String?
    /// Fragments de la Genèse de l'œuvre (« voir la naissance ») ; 0 : aucune.
    public var genesisFragments = 0
    /// Œuvre sensible mais permise, montrée floutée derrière un avertissement (« nudite », « violence », « sensible ») ;
    /// `nil` : aucun.
    public var warning: String?
    /// Un remix : l'œuvre d'origine et son artiste (« Remix de @artiste », un crédit qui ne se retire pas) ; `nil` sinon.
    public var remixOf: RemixOrigin?
    /// Les autres peuvent la remixer (toujours avec le nom de son artiste dessus).
    public var remixOpen = false
    /// Pour toi : quelqu'un que je suis l'a relayée, ou lui a donné de l'aura ; `nil` sinon (et hors de Pour toi).
    public var sharedBy: WorkSharedBy?
    public let media: WorkMedia
    /// Tous les médias du carrousel, le premier compris (un seul pour une œuvre simple).
    public let gallery: [WorkMedia]
    public let credits: [WorkCredit]
    /// « instagram » pour une œuvre importée, vide sinon ; date d'origine « AAAA-MM-JJ » si connue.
    public let importedFrom: String
    public let originalDate: String
    public let publishedAt: Date?
    /// Son joué en boucle sur la publication (photos, carrousel) ; `nil` : aucun.
    public let soundURL: URL?
    /// Description de l'image pour les lecteurs d'écran ; vide si non renseignée.
    public let altText: String
    /// Morceau publié seul : l'habillage que l'app dessine (tourne-disque…) ; `media` est sa photo, `soundURL` son son.
    public let habillage: Habillage?
    /// La forme « Un texte » : la page, que l'app dessine en vrai texte ; `media` n'en est que la couverture.
    public let page: TextPage?
    /// Toutes ses pages, dans l'ordre (un texte en plusieurs pages se lit comme un carrousel) ; vide : pas un texte.
    public let pages: [TextPage]
    /// Elle fait partie d'un fil de l'infini (continuée par son auteur, ou suite) : le signe ∞ ouvre ce fil.
    public let continued: Bool
    /// Les morceaux de la bibliothèque libre qu'elle utilise, en crédits prêts à afficher.
    public let musicCredits: [String]
    /// Le cachet du son à quelqu'un qu'elle porte (le sien, ou repris ; le premier s'il y en a plusieurs) ; `nil` : aucun.
    public let soundStamp: SoundStamp?
    /// Tous les sons qu'elle porte, dans l'ordre où ils sont posés : chacun garde le nom de son auteur.
    public let soundStamps: [SoundStamp]
    /// Bandeau de battle quand l'œuvre y participe.
    public let battle: BattleTag?
    /// Palier du créateur dans le salon de l'œuvre (0 si anonyme ou inconnu).
    public let creatorPalier: Int
    /// Le lecteur connecté suit ce créateur.
    public var isFollowing: Bool
    /// Demande d'abonnement en attente (profil privé), le temps de la session.
    public var isRequested = false
    public var aura: WorkAura

    public init(
        id: String, domain: ArtDomain?, title: String, creatorHandle: String, creatorName: String, media: WorkMedia,
        aura: WorkAura, battle: BattleTag? = nil, creatorPalier: Int = 0, isFollowing: Bool = false,
        gallery: [WorkMedia]? = nil, credits: [WorkCredit] = [], importedFrom: String = "", originalDate: String = "",
        publishedAt: Date? = nil, soundURL: URL? = nil, altText: String = "", habillage: Habillage? = nil, page: TextPage? = nil, pages: [TextPage] = [],
        continued: Bool = false, musicCredits: [String] = [], soundStamp: SoundStamp? = nil, soundStamps: [SoundStamp] = []
    ) {
        self.musicCredits = musicCredits
        self.soundStamp = soundStamp ?? soundStamps.first
        self.soundStamps = soundStamps.isEmpty ? (soundStamp.map { [$0] } ?? []) : soundStamps
        self.altText = altText
        self.habillage = habillage
        self.page = page ?? pages.first
        self.pages = pages.isEmpty ? (page.map { [$0] } ?? []) : pages
        self.continued = continued
        self.id = id
        self.domain = domain
        self.title = title
        self.creatorHandle = creatorHandle
        self.creatorName = creatorName
        self.media = media
        self.gallery = gallery ?? [media]
        self.credits = credits
        self.importedFrom = importedFrom
        self.originalDate = originalDate
        self.publishedAt = publishedAt
        self.soundURL = soundURL
        self.battle = battle
        self.creatorPalier = creatorPalier
        self.isFollowing = isFollowing
        self.aura = aura
    }
}

/// Aura d'une œuvre : + et − affichés séparément, jamais un solde net.
public struct WorkAura: Equatable, Sendable {
    public let plus: Int
    public let minus: Int
    public let contested: Bool
    /// Hausse de l'aura positive sur 24 h, en % ; `nil` sans point de comparaison.
    public let todayPercent: Double?

    public init(plus: Int, minus: Int, contested: Bool, todayPercent: Double? = nil) {
        self.plus = plus
        self.minus = minus
        self.contested = contested
        self.todayPercent = todayPercent
    }
}

/// L'œuvre d'origine d'un remix, telle que son crédit l'affiche : « Remix de @artiste · titre ».
public struct RemixOrigin: Equatable, Hashable, Sendable {
    public let contentID: String
    /// L'artiste d'origine ; vide si son compte n'est plus là.
    public let handle: String
    public let name: String
    public let title: String

    public init(contentID: String, handle: String, name: String, title: String) {
        self.contentID = contentID
        self.handle = handle
        self.name = name
        self.title = title
    }
}

/// Un remix sous l'œuvre d'origine (« Remixée par ») : son titre, sa vignette, son auteur.
public struct RemixLine: Identifiable, Equatable, Sendable {
    public let id: String
    public let title: String
    public let thumbnailURL: URL?
    public let handle: String
    public let name: String
    public let createdAt: Date

    public init(id: String, title: String, thumbnailURL: URL?, handle: String, name: String, createdAt: Date) {
        self.id = id
        self.title = title
        self.thumbnailURL = thumbnailURL
        self.handle = handle
        self.name = name
        self.createdAt = createdAt
    }
}

/// Pour toi : pourquoi une personne que je suis me montre cette œuvre (« relayé par », « a donné de l'aura »).
public struct WorkSharedBy: Equatable, Sendable {
    public enum Kind: Equatable, Sendable { case relay, aura }

    public let kind: Kind
    public let person: Person

    public init(kind: Kind, person: Person) {
        self.kind = kind
        self.person = person
    }
}
