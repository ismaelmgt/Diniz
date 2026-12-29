import PhotosUI
import SwiftUI
import UniformTypeIdentifiers
import DinizDomain

/// Formulaire d'envoi d'une œuvre : médias depuis la galerie (un carrousel jusqu'à `maxMedia`), salon (facultatif)
/// et texte de la publication (2 200 caractères, il tient lieu de titre).
/// Utilisé pour publier une œuvre, et pour envoyer sa participation à une battle ou un appel (un seul média).
public struct WorkSubmissionForm: View {
    public static let textLimit = 2200

    private let heading: String
    private let domains: [ArtDomain]
    private let actionTitle: String
    private let isSending: Bool
    private let message: String?
    private let maxMedia: Int
    private let onSubmit: (ArtDomain?, String, [MediaUpload], [CreditDraft]) -> Void
    /// Les crédits ne se saisissent qu'à la publication d'une œuvre (pas pour une participation).
    private let allowsCredits: Bool

    /// - Parameters:
    ///   - domains: salons proposés ; vide quand le salon est imposé (battle, appel).
    ///   - maxMedia: 10 pour une publication (carrousel), 1 pour une participation.
    public init(
        heading: String, domains: [ArtDomain], actionTitle: String, isSending: Bool, message: String?,
        maxMedia: Int = 1, onSubmit: @escaping (ArtDomain?, String, [MediaUpload]) -> Void
    ) {
        self.heading = heading
        self.domains = domains
        self.actionTitle = actionTitle
        self.isSending = isSending
        self.message = message
        self.maxMedia = maxMedia
        self.onSubmit = { domain, text, media, _ in onSubmit(domain, text, media) }
        allowsCredits = false
    }

    /// Publication d'une œuvre, avec ses crédits (@personne · rôle).
    public init(
        heading: String, domains: [ArtDomain], actionTitle: String, isSending: Bool, message: String?,
        maxMedia: Int, onPublish: @escaping (ArtDomain?, String, [MediaUpload], [CreditDraft]) -> Void
    ) {
        self.heading = heading
        self.domains = domains
        self.actionTitle = actionTitle
        self.isSending = isSending
        self.message = message
        self.maxMedia = maxMedia
        self.onSubmit = onPublish
        allowsCredits = true
    }

    /// Réponse dans l'écho : des médias, sans texte ; son art (facultatif) et mon aura sur l'œuvre à laquelle je
    /// réponds (−5 à +5), par le même geste à cinq crans.
    public var body: some View {
        CreationFlow(
            heading: heading, domains: domains, actionTitle: actionTitle, isSending: isSending, message: message,
            maxMedia: maxMedia, allowsCredits: allowsCredits, onSubmit: onSubmit
        )
    }
}
