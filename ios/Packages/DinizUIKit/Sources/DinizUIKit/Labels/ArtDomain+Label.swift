import DinizDomain

extension ArtDomain {
    /// Libellé affiché dans les puces de domaine.
    public var label: String {
        switch self {
        case .cinema: String(localized: "Cinéma")
        case .musique: String(localized: "Musique")
        case .photo: String(localized: "Photo")
        case .danse: String(localized: "Danse")
        case .theatre: String(localized: "Théâtre")
        case .ecriture: String(localized: "Écriture")
        case .peinture: String(localized: "Peinture")
        case .illustration: String(localized: "Illustration")
        case .streetart: String(localized: "Street art")
        case .numerique: String(localized: "Art numérique")
        case .mode: String(localized: "Mode")
        case .artisanat: String(localized: "Artisanat")
        case .architecture: String(localized: "Architecture")
        case .societe: String(localized: "Société")
        }
    }

    /// Le signe du salon, quand il n'a pas encore d'image.
    public var symbolName: String {
        switch self {
        case .cinema: "film"
        case .musique: "music.note"
        case .photo: "camera"
        case .danse: "figure.dance"
        case .theatre: "theatermasks"
        case .ecriture: "pencil.line"
        case .peinture: "paintbrush.pointed"
        case .illustration: "pencil.and.scribble"
        case .streetart: "scribble.variable"
        case .numerique: "cube.transparent"
        case .mode: "tshirt"
        case .artisanat: "hammer"
        case .architecture: "building.columns"
        case .societe: "megaphone"
        }
    }
}

extension FeedMode {
    public var label: String {
        switch self {
        case .pourToi: String(localized: "Pour toi")
        case .abonnements: String(localized: "Abonnements")
        case .recent: String(localized: "Récent")
        }
    }
}

extension Optional where Wrapped == ArtDomain {
    /// Domaine d'une œuvre, ou « Libre » pour une publication sans domaine.
    public var salonLabel: String { self?.label ?? String(localized: "Libre") }
}
