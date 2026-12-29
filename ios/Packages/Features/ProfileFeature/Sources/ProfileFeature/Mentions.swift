import DinizDomain
import DinizUIKit
import Observation
import SwiftUI

/// Mes Mentions, que je suis seul à voir : les œuvres des autres qui reprennent mes sons ou me créditent. On peut en
/// retirer son nom (l'œuvre reste), fermer son son pour la suite, ou signaler un abus.
@MainActor
@Observable
final class MentionsModel {
    enum Filter: String, CaseIterable {
        case all = "Tout", remixes = "Remix", credits = "Crédits", sounds = "Morceaux"

        /// Le libellé affiché, dans la langue de l'app (la valeur brute reste l'identifiant).
        var label: String {
            switch self {
            case .all: String(localized: "Tout")
            case .remixes: String(localized: "Remix")
            case .credits: String(localized: "Crédits")
            case .sounds: String(localized: "Morceaux")
            }
        }
    }

    private(set) var items: [Mention] = []
    private(set) var unseen = 0
    private(set) var isLoading = false
    private(set) var message: String?
    var filter = Filter.all
    private let repository: PublicationRepository

    init(repository: PublicationRepository) {
        self.repository = repository
    }

    var shown: [Mention] {
        switch filter {
        case .all: items
        case .remixes: items.filter { $0.kind == .remix }
        case .credits: items.filter { $0.kind == .credit }
        case .sounds: items.filter { $0.kind == .sound }
        }
    }

    func load() async {
        isLoading = true
        defer { isLoading = false }
        if let found = try? await repository.mentions() {
            items = found.items
            unseen = found.unseen
        }
    }

    /// Ouvertes : le point s'efface (les nouvelles restent marquées le temps de la visite).
    func markSeen() async {
        guard unseen > 0 else { return }
        try? await repository.markMentionsSeen()
        unseen = 0
    }

    func detach(_ mention: Mention) async {
        await run { try await self.repository.detachMention(kind: mention.kind, contentID: mention.contentID) }
        items.removeAll { $0.id == mention.id }
    }

    /// Confirmer un crédit en attente : « à confirmer » disparaît.
    func confirmCredit(_ mention: Mention) async {
        guard mention.kind == .credit else { return }
        let id = mention.id.hasPrefix("credit:") ? String(mention.id.dropFirst("credit:".count)) : mention.id
        await run { try await self.repository.answerCredit(id: id, accept: true) }
        await load()
    }

    func closeSound(_ mention: Mention) async {
        await run { _ = try await self.repository.updateSound(id: mention.soundID, isOpen: false, name: "") }
        await load()
    }

    private func run(_ action: () async throws -> Void) async {
        do {
            try await action()
            message = nil
        } catch DinizFailure.rejected(let reason) {
            message = reason
        } catch {
            message = String(localized: "Ça n'a pas abouti. Réessaie dans un instant.")
        }
    }
}

/// L'onglet Mentions de mon profil : Tout · Sons · Crédits ; « ••• » sur chacune.
struct MentionsSection: View {
    let model: MentionsModel
    let reporter: Reporter?
    @State private var viewing: String?
    @State private var reporting: Mention?

    var body: some View {
        VStack(alignment: .leading, spacing: DinizSpacing.lg) {
            HStack(spacing: DinizSpacing.lg) {
                ForEach(MentionsModel.Filter.allCases, id: \.self) { filter in
                    let isOn = model.filter == filter
                    Text(filter.label)
                        .font(DinizFont.interface(DinizFontSize.body, weight: isOn ? .semibold : .regular))
                        .foregroundStyle(isOn ? DinizPalette.textPrimary : DinizPalette.textMuted)
                        .frame(minHeight: 36)
                        .contentShape(Rectangle())
                        .onTapGesture { model.filter = filter }
                        .accessibilityAddTraits(isOn ? [.isButton, .isSelected] : .isButton)
                }
            }
            if let message = model.message {
                Text(message).font(DinizFont.interface(DinizFontSize.caption)).foregroundStyle(DinizPalette.auraText)
            }
            if model.shown.isEmpty, !model.isLoading {
                Text(emptyText)
                    .font(DinizFont.interface(DinizFontSize.body))
                    .foregroundStyle(DinizPalette.textSecondary)
                    .padding(.top, DinizSpacing.md)
            }
            LazyVStack(spacing: 0) {
                ForEach(model.shown) { mention in row(mention) }
            }
        }
        .padding(.horizontal, DinizSpacing.xl)
        .task {
            await model.load()
            await model.markSeen()
        }
        .fullScreenCover(item: Binding(get: { viewing.map { Opened(id: $0) } }, set: { viewing = $0?.id })) { opened in
            Group {
            EchoViewer(startID: opened.id)
            }
            .dinizLayer(.reading)
        }
        .sheet(item: $reporting) { mention in
            Group {
            if let reporter {
                ReportSheet(kind: .work, target: mention.contentID, subject: String(localized: "cette œuvre"), reporter: reporter)
            }
            }
            .dinizLayer(.reading)
        }
    }

    private struct Opened: Identifiable { let id: String }

    private func row(_ mention: Mention) -> some View {
        HStack(spacing: 12) {
            // Toucher la mention ouvre l'œuvre ; « ••• » garde les autres choix.
            Button { viewing = mention.contentID } label: {
                HStack(spacing: 12) {
                    AsyncImage(url: mention.thumbnailURL) { phase in
                        if let image = phase.image { image.resizable().scaledToFill() } else { DinizPalette.surfaceRaised }
                    }
                    .frame(width: 40, height: 52)
                    .clipShape(RoundedRectangle(cornerRadius: 6))
                    VStack(alignment: .leading, spacing: 3) {
                        Text(sentence(mention))
                            .font(DinizFont.interface(DinizFontSize.body))
                            .foregroundStyle(DinizPalette.textPrimary)
                            .lineLimit(2)
                            .multilineTextAlignment(.leading)
                        Text(mention.createdAt.formatted(.relative(presentation: .named)))
                            .font(DinizFont.interface(DinizFontSize.caption))
                            .foregroundStyle(DinizPalette.textMuted)
                    }
                    Spacer(minLength: 4)
                    if mention.isNew { Circle().fill(DinizPalette.auraText).frame(width: 7, height: 7) }
                }
                .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .accessibilityHint(Text("Voir l'œuvre"))
            Menu {
                if mention.kind == .credit, mention.pending {
                    Button("Confirmer le crédit") { Task { await model.confirmCredit(mention) } }
                }
                Button("Voir l'œuvre") { viewing = mention.contentID }
                Button("Retirer mon nom") { Task { await model.detach(mention) } }
                if mention.kind == .sound, mention.soundOpen {
                    Button("Fermer ce son pour la suite") { Task { await model.closeSound(mention) } }
                }
                if reporter != nil {
                    Button("Signaler", role: .destructive) { reporting = mention }
                }
            } label: {
                Image(systemName: "ellipsis")
                    .font(.system(size: 15, weight: .semibold))
                    .foregroundStyle(DinizPalette.textSecondary)
                    .frame(width: 44, height: 44)
            }
            .accessibilityLabel("Que faire de cette mention")
        }
        .padding(.vertical, 6)
    }

    private var emptyText: String {
        switch model.filter {
        case .all: String(localized: "Aucune mention pour l'instant.")
        case .remixes: String(localized: "Aucun remix de tes œuvres pour l'instant.")
        case .credits: String(localized: "Aucune œuvre ne te crédite encore.")
        case .sounds: String(localized: "Personne n'a encore repris tes sons.")
        }
    }

    private func sentence(_ mention: Mention) -> String {
        switch mention.kind {
        case .remix: String(localized: "@\(mention.byHandle) remixe ton œuvre")
        case .sound: String(localized: "@\(mention.byHandle) utilise ton son « \(mention.detail) »")
        case .credit: String(localized: "@\(mention.byHandle) te crédite · \(mention.detail)") + (mention.pending ? String(localized: " · à confirmer") : "")
        }
    }
}
