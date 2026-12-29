import SwiftUI
import DinizDomain

/// Continuer une de mes œuvres dans l'infini : le même parcours que créer (brouillon gardé sur le serveur, envoi en
/// fond, retouches en réglages), sans texte ; son art au choix. Seul l'auteur continue son œuvre.
public struct EchoReplyFlow: View {
    private let center: DinizEchoCenter
    private let work: Work
    @Environment(\.dismiss) private var dismiss
    @Environment(\.publicationCenter) private var publications
    @State private var isReady = false

    public init(center: DinizEchoCenter, work: Work, onReplied: @escaping (EchoWork) -> Void = { _ in }) {
        self.center = center
        self.work = work
    }

    public var body: some View {
        Group {
            if isReady, let publications {
                PublicationStudio(
                    center: publications, domains: center.domains, reply: StudioReply(parentID: work.id, subject: subject)
                ) { dismiss() }
            } else {
                Color.black.ignoresSafeArea().overlay { ProgressView().tint(.white) }
            }
        }
        .task {
            if center.domains.isEmpty { await center.load() }
            isReady = true
        }
    }

    /// La première ligne du titre ; vide sans texte (le studio dit alors « ton œuvre »).
    private var subject: String {
        work.title.split(separator: "\n").first.map { String($0.prefix(60)) } ?? ""
    }
}
