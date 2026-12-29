import SwiftUI
import DinizDomain

/// La page des réglages de la messagerie (« Qui peut m'écrire », accusés de lecture…), fournie une fois par l'app :
/// les Paramètres du Profil l'ouvrent sans dépendre de la messagerie.
public struct DinizMessagesSettings {
    private let make: () -> AnyView

    public init<Page: View>(@ViewBuilder _ make: @escaping () -> Page) {
        self.make = { AnyView(make()) }
    }

    public func page() -> AnyView { make() }
}

public extension EnvironmentValues {
    @Entry var dinizMessagesSettings: DinizMessagesSettings?
}

/// « Partager » une œuvre : la feuille « Envoyer à… » de la messagerie, fournie une fois par l'app. Le panneau d'une
/// œuvre l'ouvre sans dépendre de la messagerie.
public struct DinizWorkShare {
    private let make: (_ work: DinizSharedWork, _ onDone: @escaping () -> Void) -> AnyView

    public init<Sheet: View>(@ViewBuilder _ make: @escaping (_ work: DinizSharedWork, _ onDone: @escaping () -> Void) -> Sheet) {
        self.make = { AnyView(make($0, $1)) }
    }

    public func sheet(for work: DinizSharedWork, onDone: @escaping () -> Void) -> AnyView { make(work, onDone) }
}

/// L'œuvre qu'on envoie, telle que la feuille « Envoyer à… » la montre en tête : son image, son titre, son auteur.
public struct DinizSharedWork: Sendable {
    public let id: String
    public let title: String
    public let creatorHandle: String
    /// La vignette : l'image publiée (l'affiche d'une vidéo, la couverture d'une page) ; `image` la remplace quand
    /// l'œuvre vient d'être publiée depuis cet appareil. Sans l'une ni l'autre, pas de vignette.
    public let imageURL: URL?
    public let image: UIImage?
    /// Ce que « Autres apps » envoie hors de DINIZ ; sans lien, seule la messagerie est proposée.
    public let link: URL?

    public init(id: String, title: String, creatorHandle: String, imageURL: URL? = nil, image: UIImage? = nil, link: URL? = nil) {
        self.id = id
        self.title = title
        self.creatorHandle = creatorHandle
        self.imageURL = imageURL
        self.image = image
        self.link = link
    }
}

public extension EnvironmentValues {
    @Entry var dinizWorkShare: DinizWorkShare?
}

/// Appeler quelqu'un (appel audio à deux), fourni une fois par l'app quand l'iPhone sait le faire (iOS 26 et après) :
/// sans lui, aucun bouton d'appel n'apparaît.
public struct DinizVoiceCaller {
    private let place: @MainActor (Person) -> Void

    public init(_ place: @escaping @MainActor (Person) -> Void) {
        self.place = place
    }

    @MainActor
    public func call(_ person: Person) { place(person) }
}

public extension EnvironmentValues {
    @Entry var dinizVoiceCaller: DinizVoiceCaller?
}
