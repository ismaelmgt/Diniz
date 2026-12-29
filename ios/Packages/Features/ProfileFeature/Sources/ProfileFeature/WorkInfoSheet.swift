import SwiftUI
import DinizDomain
import DinizUIKit

/// Panneau « ••• » d'une œuvre, à la hauteur de son contenu : tout ce qu'on peut en faire, au même endroit (relayer,
/// partager et enregistrer sont dans la colonne de l'œuvre). L'œuvre en tête ; trois tuiles (remixer, copier le lien,
/// la voir sans les boutons) ; puis des cartes de lignes : le fil dans Infinite, l'artiste (suivre), ce qu'on en sait (crédits, aura reçue, pourquoi), et ce qu'on écarte de ses fils (pas pour moi, masquer
/// l'artiste, signaler). Sur mes œuvres : mes chiffres, continuer, copier le lien ; où elle paraît, ses remix,
/// modifier, supprimer.
public struct WorkInfoSheet: View {
    @State private var viewModel: WorkInfoViewModel
    @Environment(\.dismiss) private var dismiss
    @State private var isDonorsPresented = false
    @State private var isEditing = false
    @State private var isConfirmingDelete = false
    @State private var isStatsPresented = false
    @State private var isReporting = false
    @State private var isPlacing = false
    @State private var isWhyPresented = false
    /// Le brouillon du remix que le studio ouvre, une fois préparé par le serveur.
    @State private var remixDraft: PublicationDraft?
    @Environment(\.publicationCenter) private var publicationCenter
    /// « Raconter sa naissance » : attacher une de mes Genèses à cette œuvre.
    @State private var isAttachingGenesis = false
    @Environment(\.dinizGenesis) private var genesis
    @State private var linkCopied = false
    private let context: WorkPanelContext
    private let stats: StatsViewModel?

    public init(viewModel: WorkInfoViewModel, context: WorkPanelContext, stats: StatsViewModel?) {
        _viewModel = State(initialValue: viewModel)
        self.context = context
        self.stats = stats
    }

    public var body: some View {
        VStack(alignment: .leading, spacing: DinizSpacing.lg) {
            // Chez les autres, l'œuvre en tête ; sur la mienne, les tuiles suffisent (Statistiques ouvre mes chiffres).
            if !viewModel.isMine { header }
            if !viewModel.isMine, let donors = viewModel.donors, donors.myPoints != 0 { myGift(donors) }
            if isConfirmingDelete {
                deleteConfirmation
            } else {
                tiles
                if viewModel.isMine { myCards } else { otherCards }
            }
            if let message = viewModel.message {
                Text(message)
                    .font(DinizFont.interface(DinizFontSize.body))
                    .foregroundStyle(DinizPalette.auraText)
            }
        }
        .padding(.horizontal, DinizSpacing.xl)
        .padding(.top, DinizSpacing.xxl)
        .padding(.bottom, DinizSpacing.sm)
        .animation(.easeOut(duration: 0.15), value: isConfirmingDelete)
        .dinizFittedSheet()
        .task { await viewModel.load() }
        .onDisappear { viewModel.panelClosed() }
        .onChange(of: viewModel.isDeleted) { _, deleted in if deleted { dismiss() } }
        // Pas pour moi, masquer l'artiste : c'est fait, le panneau se ferme et le fil se met à jour.
        .onChange(of: viewModel.isSetAside) { _, done in if done { dismiss() } }
        .sheet(isPresented: $isReporting) {
            Group {
                if let reporter = viewModel.reporter {
                    ReportSheet(
                        kind: .work, target: viewModel.work.id,
                        subject: String(localized: "Œuvre de \(viewModel.work.creatorName)"), reporter: reporter
                    )
                }
            }
            .dinizLayer(.reading)
        }
        .sheet(isPresented: $isDonorsPresented) {
            Group {
                // Toucher une personne : le panneau se referme et son profil s'ouvre.
                WorkDonorsSheet(donors: viewModel.donors, onOpen: context.openProfile.map { open in
                    { handle in
                        open(handle)
                        dismiss()
                    }
                })
                .presentationDetents([.medium, .large])
            }
            .dinizLayer(.transient)
        }
        .sheet(isPresented: $isEditing) {
            Group {
                WorkEditSheet(
                    text: viewModel.text, altText: viewModel.work.page == nil ? viewModel.altText : nil,
                    credits: viewModel.credits, message: viewModel.message
                ) { text, altText, credits in
                    Task { if await viewModel.save(text: text, altText: altText, credits: credits) { isEditing = false } }
                }
                .presentationDetents([.large])
            }
            .dinizLayer(.work)
        }
        .sheet(isPresented: $isStatsPresented) {
            Group {
                if let stats {
                    NavigationStack { WorkStatsPage(stats: stats, workID: viewModel.work.id) }.tint(DinizPalette.textPrimary)
                }
            }
            .dinizLayer(.transient)
        }
        .sheet(isPresented: $isPlacing) {
            Group {
                PlacementSheet(current: viewModel.salon, domains: placements) { domain in
                    isPlacing = false
                    if domain != viewModel.salon { Task { await viewModel.setSalon(domain) } }
                }
            }
            .dinizLayer(.transient)
        }
        .sheet(isPresented: $isAttachingGenesis) {
            if let genesis { GenesisAttachSheet(center: genesis, workID: viewModel.work.id) }
        }
        .task { if viewModel.isMine { await genesis?.loadMine() } }
        .fullScreenCover(item: $remixDraft) { draft in
            Group {
                if let publicationCenter {
                    PublicationStudio(center: publicationCenter, domains: viewModel.openDomains, draft: draft) {
                        remixDraft = nil
                        dismiss()
                    }
                }
            }
            .dinizLayer(.work)
        }
        .sheet(isPresented: $isWhyPresented) {
            Group {
                DinizConfirmSheet(
                    title: String(localized: "Pourquoi cette œuvre ?"), lines: [("sparkles", context.why ?? "")],
                    action: String(localized: "Compris"), showsCancel: false
                )
            }
            .dinizLayer(.transient)
        }
    }

    // MARK: - Tuiles

    /// Les gestes les plus courants, en tuiles : remixer, copier le lien, la voir sans les boutons ; sur mes œuvres,
    /// mes statistiques, continuer, copier le lien.
    @ViewBuilder
    private var tiles: some View {
        if viewModel.isMine { myTiles } else { otherTiles }
    }

    private var myTiles: some View {
        HStack(spacing: DinizSpacing.sm) {
            if stats != nil {
                PanelTile(icon: "chart.bar", title: String(localized: "Statistiques")) { isStatsPresented = true }
            }
            // Déjà continuée : son Infinite ; sinon, la continuer.
            if let openThread = context.openThread {
                PanelTile(icon: "infinity", title: String(localized: "Infinite")) { close(then: openThread) }
            } else if let continueWork = context.continueWork {
                PanelTile(icon: "infinity", title: String(localized: "Continuer")) { close(then: continueWork) }
            }
            copyLinkTile
            // Une Genèse en cours, et l'œuvre n'en a pas encore : raconter sa naissance.
            if let genesis, viewModel.work.genesisFragments == 0, genesis.openGeneses.contains(where: { $0.fragments > 0 }) {
                PanelTile(icon: "sparkles", title: String(localized: "Stories")) { isAttachingGenesis = true }
            }
        }
    }

    private var otherTiles: some View {
        HStack(spacing: DinizSpacing.sm) {
            if viewModel.canRemix, let publicationCenter {
                PanelTile(icon: "arrow.triangle.2.circlepath", title: String(localized: "Remixer")) {
                    Task { remixDraft = await viewModel.startRemix(with: publicationCenter) }
                }
            }
            copyLinkTile
            PanelTile(icon: "arrow.up.left.and.arrow.down.right", title: String(localized: "Voir sans les boutons")) {
                close(then: context.showBare)
            }
        }
    }

    private var copyLinkTile: some View {
        PanelTile(icon: linkCopied ? "checkmark" : "link", title: linkCopied ? String(localized: "Lien copié") : String(localized: "Copier le lien"), action: copyLink)
    }

    private func copyLink() {
        UIPasteboard.general.url = viewModel.work.media.url
        linkCopied = true
    }

    // MARK: - Cartes

    /// Chez les autres : l'œuvre, l'artiste, ce qu'on en sait, ce qu'on écarte.
    @ViewBuilder
    private var otherCards: some View {
        rowsCard(workRows)
        rowsCard(artistRows)
        InfoCard {
            if !viewModel.credits.isEmpty {
                InfoRow(icon: "person.2", title: creditsText, showsChevron: false, divided: false, action: nil)
            }
            auraRow(divided: !viewModel.credits.isEmpty)
            if context.why != nil {
                InfoRow(icon: "questionmark.circle", title: String(localized: "Pourquoi cette œuvre"), showsChevron: false, divided: true) {
                    isWhyPresented = true
                }
            }
        }
        rowsCard(asideRows)
    }

    /// Sur mes œuvres : ce qu'elle a reçu, où elle paraît, la modifier ; copier le lien, la voir seule (et son fil) ;
    /// supprimer à part.
    @ViewBuilder
    private var myCards: some View {
        InfoCard { myRows }
        remixCard
        rowsCard(workRows)
        rowsCard([
            PanelRow(id: "supprimer", icon: "trash", title: String(localized: "Supprimer"), tone: DinizPalette.textSecondary, showsChevron: false) {
                isConfirmingDelete = true
            },
        ])
    }

    private var workRows: [PanelRow] {
        var rows: [PanelRow] = []
        if !viewModel.isMine, let openThread = context.openThread {
            rows.append(PanelRow(id: "fil", icon: "infinity", title: String(localized: "Voir le fil dans Infinite")) { close(then: openThread) })
        }
        // Chez les autres, c'est une tuile.
        if viewModel.isMine {
            rows.append(PanelRow(id: "seule", icon: "arrow.up.left.and.arrow.down.right", title: String(localized: "Voir sans les boutons"), showsChevron: false) {
                close(then: context.showBare)
            })
        }
        return rows
    }

    private var artistRows: [PanelRow] {
        guard viewModel.hasArtist else { return [] }
        let name = viewModel.work.creatorName
        var rows: [PanelRow] = []
        if let follow = context.follow {
            let title = follow.isFollowing ? String(localized: "Ne plus suivre \(name)") : follow.isRequested ? String(localized: "Retirer ma demande") : String(localized: "Suivre \(name)")
            rows.append(PanelRow(
                id: "suivre", icon: follow.isFollowing ? "person.badge.minus" : "person.badge.plus", title: title, showsChevron: false,
                action: follow.onToggle
            ))
        }
        return rows
    }

    private var asideRows: [PanelRow] {
        var rows: [PanelRow] = []
        if viewModel.canHide {
            rows.append(PanelRow(id: "pas-pour-moi", icon: "eye.slash", title: String(localized: "Pas pour moi"), showsChevron: false) {
                Task { await viewModel.hide() }
            })
        }
        if viewModel.canMute {
            rows.append(PanelRow(id: "masquer", icon: "person.crop.circle.badge.xmark", title: String(localized: "Masquer cet artiste"), showsChevron: false) {
                Task { await viewModel.mute() }
            })
        }
        if viewModel.reporter != nil {
            rows.append(PanelRow(id: "signaler", icon: "flag", title: String(localized: "Signaler"), tone: DinizPalette.textSecondary, showsChevron: false) {
                isReporting = true
            })
        }
        return rows
    }

    /// Une carte de lignes, chaque ligne après la première avec son filet ; rien si elle est vide.
    @ViewBuilder
    private func rowsCard(_ rows: [PanelRow]) -> some View {
        if !rows.isEmpty {
            InfoCard {
                ForEach(Array(rows.enumerated()), id: \.element.id) { index, row in
                    InfoRow(icon: row.icon, title: row.title, value: row.value, tone: row.tone, showsChevron: row.showsChevron, divided: index > 0, action: row.action)
                }
            }
        }
    }

    /// Fermer le panneau, puis ouvrir ce que la page sait montrer (le fil, l'œuvre seule…).
    private func close(then action: () -> Void) {
        action()
        dismiss()
    }

    /// Mes œuvres : qui l'a remixée (un toucher ouvre son profil), et si les autres peuvent encore la remixer.
    @ViewBuilder
    private var remixCard: some View {
        if !viewModel.remixes.isEmpty {
            InfoCard {
                HStack(alignment: .firstTextBaseline) {
                    Text("Remixée par")
                        .font(DinizFont.interface(DinizFontSize.bodyLarge, weight: .semibold))
                        .foregroundStyle(DinizPalette.textPrimary)
                        .accessibilityAddTraits(.isHeader)
                    Spacer()
                    Text(verbatim: "\(viewModel.remixes.count)")
                        .font(DinizFont.interface(DinizFontSize.body))
                        .foregroundStyle(DinizPalette.textSecondary)
                }
                .padding(.horizontal, DinizSpacing.md)
                .padding(.top, DinizSpacing.md)
                .padding(.bottom, DinizSpacing.xs)
                ForEach(Array(viewModel.remixes.enumerated()), id: \.element.id) { index, remix in
                    RemixLineRow(remix: remix, divided: index > 0, onOpen: context.openProfile.map { open in
                        { close(then: { open(remix.handle) }) }
                    })
                }
            }
        }
        InfoCard {
            Toggle(isOn: Binding(get: { viewModel.remixOpen }, set: { open in Task { await viewModel.setRemixOpen(open) } })) {
                HStack(spacing: DinizSpacing.md) {
                    Image(systemName: "arrow.triangle.2.circlepath")
                        .font(.system(size: 16))
                        .foregroundStyle(DinizPalette.textPrimary)
                        .frame(width: 24)
                    VStack(alignment: .leading, spacing: 2) {
                        Text("Les autres peuvent la remixer")
                            .font(DinizFont.interface(DinizFontSize.bodyLarge))
                            .foregroundStyle(DinizPalette.textPrimary)
                        Text("Toujours avec ton nom dessus")
                            .font(DinizFont.interface(DinizFontSize.caption))
                            .foregroundStyle(DinizPalette.textSecondary)
                    }
                }
            }
            .tint(DinizPalette.textPrimary)
            .padding(.horizontal, DinizSpacing.md)
            .frame(minHeight: 58)
        }
    }

    // MARK: - En-tête

    private var header: some View {
        HStack(spacing: DinizSpacing.md) {
            thumbnail
                .frame(width: 46, height: 58)
                .clipShape(RoundedRectangle(cornerRadius: DinizRadius.sm))
            VStack(alignment: .leading, spacing: DinizSpacing.xs) {
                Text(viewModel.text)
                    .font(DinizFont.oeuvre(DinizFontSize.workTitle))
                    .foregroundStyle(DinizPalette.textPrimary)
                    .lineLimit(2)
                Text(about)
                    .font(DinizFont.interface(DinizFontSize.body))
                    .foregroundStyle(DinizPalette.textMuted)
                    .lineLimit(1)
            }
        }
        .accessibilityElement(children: .combine)
    }

    /// La première photo de l'œuvre, ou la première image de la vidéo.
    @ViewBuilder
    private var thumbnail: some View {
        let first = viewModel.work.gallery.first ?? viewModel.work.media
        ZStack {
            Color(dinizHexString: first.dominantColorHex) ?? DinizPalette.surfaceRaised
            if first.kind == .image {
                DinizCachedImage(url: first.url, fills: true)
            } else {
                VideoThumbnail(url: first.url)
            }
        }
    }

    private var about: String {
        var parts: [String] = []
        if !viewModel.isMine { parts.append(viewModel.work.creatorName) }
        if let date = viewModel.work.publishedAt { parts.append(date.formatted(.dateTime.day().month(.wide).year())) }
        parts.append(viewModel.salon.salonLabel)
        if let duration = viewModel.duration { parts.append(duration) }
        if viewModel.work.gallery.count > 1 { parts.append(String(localized: "\(viewModel.work.gallery.count) photos")) }
        return parts.joined(separator: " · ")
    }

    private var chevron: some View {
        Image(systemName: "chevron.right")
            .font(.system(size: 13, weight: .semibold))
            .foregroundStyle(DinizPalette.textMuted)
    }

    /// Mon don sur cette œuvre, sur 5 (F3) : je peux le reprendre à tout moment, puis redonner.
    private func myGift(_ donors: WorkDonors) -> some View {
        let given = Int(donors.myPoints.rounded())
        let cap = 5
        return VStack(alignment: .leading, spacing: DinizSpacing.sm) {
            HStack {
                VStack(alignment: .leading, spacing: 6) {
                    (Text("Ton aura ")
                        .foregroundStyle(DinizPalette.textPrimary)
                    + Text((given > 0 ? "+ " : "− ") + "\(abs(given))")
                        .fontWeight(.semibold)
                        .foregroundStyle(DinizPalette.auraText)
                    + Text(" sur \(cap)")
                        .foregroundStyle(DinizPalette.textSecondary))
                    HStack(spacing: 3) {
                        ForEach(0..<cap, id: \.self) { index in
                            // Comme les crans du bouton : vert en positif, rouge en négatif, rempli à l'envers.
                            let lit = given < 0 ? index >= cap - abs(given) : index < given
                            Capsule()
                                .fill(lit
                                    ? AnyShapeStyle(LinearGradient(colors: given < 0 ? DinizGradient.negative : DinizGradient.positive, startPoint: .leading, endPoint: .trailing))
                                    : AnyShapeStyle(DinizPalette.border))
                                .frame(width: 22, height: 4)
                        }
                    }
                    .accessibilityHidden(true)
                }
                Spacer()
            }
            .font(DinizFont.interface(DinizFontSize.bodyLarge))
            .padding(.horizontal, DinizSpacing.md)
            .padding(.vertical, DinizSpacing.xs)
            .background(RoundedRectangle(cornerRadius: 14).fill(DinizPalette.surface))
            .overlay(RoundedRectangle(cornerRadius: 14).strokeBorder(DinizPalette.border, lineWidth: 1))
            .accessibilityElement(children: .combine)
            footnote(String(localized: "Pour changer ton don, appuie longuement sur le bouton Aura et glisse. Jusqu'à \(cap) points par œuvre, en positif ou en négatif, jamais les deux."))
        }
    }

    private func footnote(_ text: String) -> some View {
        Text(text)
            .font(DinizFont.interface(DinizFontSize.caption))
            .foregroundStyle(DinizPalette.textMuted)
            .fixedSize(horizontal: false, vertical: true)
    }

    // MARK: - Lignes

    @ViewBuilder
    private var myRows: some View {
        auraRow(divided: false)
        if viewModel.salon != nil || !viewModel.openDomains.isEmpty {
            InfoRow(icon: "paintpalette", title: String(localized: "Domaine"), value: viewModel.salon?.label ?? String(localized: "Libre"), divided: true) {
                isPlacing = true
            }
        }
        InfoRow(icon: "pencil", title: viewModel.work.page == nil ? String(localized: "Modifier le texte, la description et les crédits") : String(localized: "Modifier le texte et les crédits"), divided: true) { isEditing = true }
    }

    /// Qui a donné (ou retiré) de l'aura : leurs visages et leur nombre ; un toucher ouvre la liste.
    private func auraRow(divided: Bool) -> some View {
        let gave = viewModel.donors?.gave ?? []
        let took = viewModel.donors?.took ?? []
        let isEmpty = gave.isEmpty && took.isEmpty
        return Button { isDonorsPresented = true } label: {
            HStack(spacing: DinizSpacing.md) {
                Image(systemName: "sparkle")
                    .font(.system(size: 16, weight: .semibold))
                    .foregroundStyle(DinizPalette.auraText)
                    .frame(width: 24)
                Text("Aura reçue")
                    .font(DinizFont.interface(DinizFontSize.bodyLarge))
                    .foregroundStyle(DinizPalette.textPrimary)
                Spacer()
                if isEmpty {
                    Text("Personne encore")
                        .font(DinizFont.interface(DinizFontSize.body))
                        .foregroundStyle(DinizPalette.textMuted)
                } else {
                    HStack(spacing: -8) { ForEach(gave.prefix(3)) { DonorAvatar(donor: $0) } }
                    Text("\(gave.count + took.count)")
                        .font(DinizFont.interface(DinizFontSize.body))
                        .foregroundStyle(DinizPalette.textMuted)
                    chevron
                }
            }
            .padding(.horizontal, DinizSpacing.md)
            .frame(minHeight: 50)
            .contentShape(Rectangle())
            .overlay(alignment: .top) { if divided { InfoDivider() } }
        }
        .buttonStyle(.plain)
        .disabled(isEmpty)
        .accessibilityLabel(isEmpty ? String(localized: "Personne n'a encore donné d'aura") : String(localized: "Aura reçue : \(gave.count) ont donné, \(took.count) ont retiré"))
    }

    /// « Sami au son et Lina à l'image ».
    private var creditsText: String {
        let parts = viewModel.credits.map { "\($0.displayName) \($0.role)" }
        guard parts.count > 1 else { return parts.first ?? "" }
        return parts.dropLast().joined(separator: ", ") + " et " + (parts.last ?? "")
    }

    /// Salons proposés : les salons ouverts, et celui de l'œuvre s'il n'en fait plus partie.
    private var placements: [ArtDomain] {
        var domains = viewModel.openDomains
        if let salon = viewModel.salon, !domains.contains(salon) { domains.append(salon) }
        return domains
    }

    /// Confirmation sur place, à la place des lignes : simple, et sans bulle par-dessus l'œuvre.
    private var deleteConfirmation: some View {
        VStack(alignment: .leading, spacing: DinizSpacing.md) {
            Text("Supprimer cette œuvre ?")
                .font(DinizFont.interface(DinizFontSize.bodyLarge, weight: .semibold))
                .foregroundStyle(DinizPalette.textPrimary)
            Text("Elle quitte ton atelier et le fil, avec son aura. C'est définitif.")
                .font(DinizFont.interface(DinizFontSize.body))
                .foregroundStyle(DinizPalette.textSecondary)
            HStack(spacing: DinizSpacing.sm) {
                Button { isConfirmingDelete = false } label: {
                    Text("Annuler")
                        .font(DinizFont.interface(DinizFontSize.bodyLarge, weight: .semibold))
                        .foregroundStyle(DinizPalette.textPrimary)
                        .frame(maxWidth: .infinity, minHeight: 46)
                        .overlay(Capsule().strokeBorder(DinizPalette.border, lineWidth: 1))
                }
                .buttonStyle(.plain)
                Button { Task { await viewModel.delete() } } label: {
                    Group {
                        if viewModel.isWorking { ProgressView().tint(DinizPalette.onPrimary) } else { Text("Supprimer") }
                    }
                    .font(DinizFont.interface(DinizFontSize.bodyLarge, weight: .semibold))
                    .foregroundStyle(DinizPalette.onPrimary)
                    .frame(maxWidth: .infinity, minHeight: 46)
                    .background(Capsule().fill(DinizPalette.textPrimary))
                }
                .buttonStyle(.plain)
                .disabled(viewModel.isWorking)
            }
        }
        .padding(DinizSpacing.md)
        .background(RoundedRectangle(cornerRadius: 14).fill(DinizPalette.surface))
        .overlay(RoundedRectangle(cornerRadius: 14).strokeBorder(DinizPalette.border, lineWidth: 1))
    }
}

/// Une ligne du panneau, décrite avant d'être posée dans sa carte.
private struct PanelRow {
    let id: String
    let icon: String
    let title: String
    var value: String?
    var tone: Color = DinizPalette.textPrimary
    var showsChevron = true
    let action: () -> Void
}

/// Un remix de mon œuvre : sa vignette, son titre, son auteur et quand ; un toucher ouvre le profil de son auteur.
private struct RemixLineRow: View {
    let remix: RemixLine
    let divided: Bool
    let onOpen: (() -> Void)?

    var body: some View {
        Button { onOpen?() } label: {
            HStack(spacing: DinizSpacing.md) {
                ZStack {
                    DinizPalette.surfaceRaised
                    if let url = remix.thumbnailURL { DinizCachedImage(url: url, fills: true) }
                }
                .frame(width: 36, height: 46)
                .clipShape(RoundedRectangle(cornerRadius: 6))
                VStack(alignment: .leading, spacing: 1) {
                    Text(remix.title.isEmpty ? String(localized: "Sans titre") : remix.title)
                        .font(DinizFont.oeuvre(16))
                        .foregroundStyle(DinizPalette.textPrimary)
                        .lineLimit(1)
                    Text(verbatim: "@\(remix.handle) · \(remix.createdAt.formatted(.relative(presentation: .named)))")
                        .font(DinizFont.interface(DinizFontSize.caption))
                        .foregroundStyle(DinizPalette.textSecondary)
                        .lineLimit(1)
                }
                Spacer(minLength: DinizSpacing.sm)
                if onOpen != nil {
                    Image(systemName: "chevron.right")
                        .font(.system(size: 13, weight: .semibold))
                        .foregroundStyle(DinizPalette.textMuted)
                }
            }
            .padding(.horizontal, DinizSpacing.md)
            .frame(minHeight: 58)
            .contentShape(Rectangle())
            .overlay(alignment: .top) { if divided { InfoDivider() } }
        }
        .buttonStyle(.plain)
        .disabled(onOpen == nil)
        .accessibilityElement(children: .combine)
    }
}

/// Tuile du haut du panneau : une icône et un mot, dans un carré clair.
private struct PanelTile: View {
    let icon: String
    let title: String
    let action: () -> Void

    var body: some View {
        Button(action: action) { PanelTileLabel(icon: icon, title: title) }
            .buttonStyle(.plain)
    }
}

private struct PanelTileLabel: View {
    let icon: String
    let title: String

    var body: some View {
        VStack(spacing: DinizSpacing.xs) {
            Image(systemName: icon)
                .font(.system(size: 19))
                .frame(height: 24)
            Text(title)
                .font(DinizFont.interface(DinizFontSize.caption, weight: .medium))
                .multilineTextAlignment(.center)
                .lineLimit(2)
                .minimumScaleFactor(0.85)
                .padding(.horizontal, DinizSpacing.xs)
        }
        .foregroundStyle(DinizPalette.textPrimary)
        .frame(maxWidth: .infinity, minHeight: 68)
        .background(RoundedRectangle(cornerRadius: 14).fill(DinizPalette.surface))
        .overlay(RoundedRectangle(cornerRadius: 14).strokeBorder(DinizPalette.border, lineWidth: 1))
        .contentShape(RoundedRectangle(cornerRadius: 14))
        .accessibilityElement(children: .combine)
    }
}

/// Carte de lignes ; chaque ligne après la première porte un filet en haut.
private struct InfoCard<Content: View>: View {
    @ViewBuilder let content: () -> Content

    var body: some View {
        VStack(spacing: 0) { content() }
        .background(RoundedRectangle(cornerRadius: 14).fill(DinizPalette.surface))
        .overlay(RoundedRectangle(cornerRadius: 14).strokeBorder(DinizPalette.border, lineWidth: 1))
        .clipShape(RoundedRectangle(cornerRadius: 14))
    }
}

/// Filet entre deux lignes, aligné sur le texte.
private struct InfoDivider: View {
    var body: some View {
        Rectangle().fill(DinizPalette.border).frame(height: 1).padding(.leading, 48)
    }
}

/// Une ligne de la fiche : icône, titre, valeur à droite, chevron quand elle ouvre quelque chose.
private struct InfoRow: View {
    let icon: String
    let title: String
    let value: String?
    let tone: Color
    let showsChevron: Bool
    let divided: Bool
    let action: (() -> Void)?

    init(
        icon: String, title: String, value: String? = nil, tone: Color = DinizPalette.textPrimary,
        showsChevron: Bool = true, divided: Bool, action: (() -> Void)?
    ) {
        self.icon = icon
        self.title = title
        self.value = value
        self.tone = tone
        self.showsChevron = showsChevron
        self.divided = divided
        self.action = action
    }

    var body: some View {
        if let action {
            Button(action: action) {
                InfoRowLabel(icon: icon, title: title, value: value, tone: tone, showsChevron: showsChevron, divided: divided)
            }
            .buttonStyle(.plain)
        } else {
            InfoRowLabel(icon: icon, title: title, value: value, tone: tone, showsChevron: false, divided: divided)
        }
    }
}

private struct InfoRowLabel: View {
    let icon: String
    let title: String
    let value: String?
    let tone: Color
    let showsChevron: Bool
    let divided: Bool

    var body: some View {
        HStack(spacing: DinizSpacing.md) {
            Image(systemName: icon)
                .font(.system(size: 16))
                .foregroundStyle(tone)
                .frame(width: 24)
            Text(title)
                .font(DinizFont.interface(DinizFontSize.bodyLarge))
                .foregroundStyle(tone)
                .lineLimit(2)
                .fixedSize(horizontal: false, vertical: true)
            Spacer(minLength: DinizSpacing.sm)
            if let value {
                Text(value)
                    .font(DinizFont.interface(DinizFontSize.body))
                    .foregroundStyle(DinizPalette.textMuted)
            }
            if showsChevron {
                Image(systemName: "chevron.right")
                    .font(.system(size: 13, weight: .semibold))
                    .foregroundStyle(DinizPalette.textMuted)
            }
        }
        .padding(.horizontal, DinizSpacing.md)
        .padding(.vertical, DinizSpacing.sm)
        .frame(minHeight: 50)
        .contentShape(Rectangle())
        .overlay(alignment: .top) { if divided { InfoDivider() } }
        .accessibilityElement(children: .combine)
    }
}

/// Le domaine de l'œuvre : publication libre ou un domaine, choisi d'un toucher.
private struct PlacementSheet: View {
    let current: ArtDomain?
    let domains: [ArtDomain]
    let onPick: (ArtDomain?) -> Void

    var body: some View {
        VStack(alignment: .leading, spacing: DinizSpacing.lg) {
            VStack(alignment: .leading, spacing: DinizSpacing.xs) {
                Text("Domaine")
                    .font(DinizFont.interface(18, weight: .semibold))
                    .foregroundStyle(DinizPalette.textPrimary)
                Text("Avec un domaine, son aura compte dans cet art et elle peut entrer en battle. Elle reste toujours sur ton profil.")
                    .font(DinizFont.interface(DinizFontSize.body))
                    .foregroundStyle(DinizPalette.textMuted)
                    .fixedSize(horizontal: false, vertical: true)
            }
            InfoCard {
                option(nil, title: String(localized: "Libre"), subtitle: String(localized: "Ton profil et le fil Général"), divided: false)
                ForEach(domains) { domain in
                    option(domain, title: domain.label, subtitle: nil, divided: true)
                }
            }
        }
        .padding(.horizontal, DinizSpacing.xl)
        .padding(.top, DinizSpacing.xxl)
        .padding(.bottom, DinizSpacing.sm)
        .dinizFittedSheet()
    }

    private func option(_ domain: ArtDomain?, title: String, subtitle: String?, divided: Bool) -> some View {
        let isOn = domain == current
        return Button { onPick(domain) } label: {
            HStack(spacing: DinizSpacing.md) {
                VStack(alignment: .leading, spacing: 1) {
                    Text(title)
                        .font(DinizFont.interface(DinizFontSize.bodyLarge))
                        .foregroundStyle(DinizPalette.textPrimary)
                    if let subtitle {
                        Text(subtitle)
                            .font(DinizFont.interface(DinizFontSize.caption))
                            .foregroundStyle(DinizPalette.textMuted)
                    }
                }
                .multilineTextAlignment(.leading)
                Spacer()
                Image(systemName: isOn ? "checkmark.circle.fill" : "circle")
                    .font(.system(size: 22))
                    .foregroundStyle(isOn ? DinizPalette.textPrimary : DinizPalette.border)
            }
            .padding(.horizontal, DinizSpacing.md)
            .frame(minHeight: 52)
            .contentShape(Rectangle())
            .overlay(alignment: .top) { if divided { InfoDivider() } }
        }
        .buttonStyle(.plain)
        .accessibilityAddTraits(isOn ? .isSelected : [])
    }
}

/// Dons publics d'une œuvre, en deux onglets. Toucher une personne ouvre son profil.
private struct WorkDonorsSheet: View {
    let donors: WorkDonors?
    /// Ouvre le profil d'une personne ; `nil` : les lignes ne réagissent pas.
    let onOpen: ((String) -> Void)?
    @State private var showsTook = false

    var body: some View {
        VStack(alignment: .leading, spacing: DinizSpacing.md) {
            Picker("Aura", selection: $showsTook) {
                Text("Ont donné · \(donors?.gave.count ?? 0)").tag(false)
                Text("Ont retiré · \(donors?.took.count ?? 0)").tag(true)
            }
            .pickerStyle(.segmented)
            ScrollView {
                VStack(spacing: 0) {
                    ForEach(showsTook ? donors?.took ?? [] : donors?.gave ?? []) { donor in
                        if let onOpen, !donor.handle.isEmpty {
                            Button { onOpen(donor.handle) } label: { row(donor) }
                                .buttonStyle(.plain)
                                .accessibilityHint("Ouvre le profil")
                        } else {
                            row(donor)
                        }
                    }
                }
                .frame(maxWidth: .infinity, alignment: .center)
            }
        }
        .padding(DinizSpacing.xl)
        .background(DinizPalette.background)
    }

    private func row(_ donor: WorkDonor) -> some View {
        HStack(spacing: DinizSpacing.md) {
            DonorAvatar(donor: donor)
            Text(donor.displayName)
                .font(DinizFont.interface(DinizFontSize.bodyLarge))
                .foregroundStyle(DinizPalette.textPrimary)
            Spacer()
            Text((donor.points > 0 ? "+" : "−") + WorkInfoViewModel.points(donor.points))
                .font(DinizFont.interface(DinizFontSize.bodyLarge, weight: .semibold))
                .foregroundStyle(donor.points > 0 ? DinizPalette.auraText : DinizPalette.textSecondary)
        }
        .padding(.vertical, DinizSpacing.sm)
        .contentShape(Rectangle())
        .accessibilityElement(children: .combine)
    }
}

/// Modifier le texte, la description de l'image (sauf pour une page de texte) et les crédits de mon œuvre.
private struct WorkEditSheet: View {
    @State private var text: String
    /// `nil` : l'œuvre n'a pas d'image à décrire (une page de texte).
    @State private var altText: String?
    @State private var credits: [CreditDraft]
    let message: String?
    let onSave: (String, String?, [CreditDraft]) -> Void

    init(
        text: String, altText: String?, credits: [WorkCredit], message: String?,
        onSave: @escaping (String, String?, [CreditDraft]) -> Void
    ) {
        _text = State(initialValue: text)
        _altText = State(initialValue: altText)
        _credits = State(initialValue: credits.map { CreditDraft(handle: $0.handle, role: $0.role) })
        self.message = message
        self.onSave = onSave
    }

    private var isValid: Bool {
        let trimmed = text.trimmingCharacters(in: .whitespacesAndNewlines)
        return !trimmed.isEmpty && text.count <= WorkSubmissionForm.textLimit
            && credits.allSatisfy { !$0.handle.isEmpty && !$0.role.isEmpty }
    }

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: DinizSpacing.md) {
                Text("Modifier")
                    .font(DinizFont.interface(DinizFontSize.workTitle, weight: .bold))
                    .foregroundStyle(DinizPalette.textPrimary)
                TextEditor(text: $text)
                    .font(DinizFont.interface(DinizFontSize.bodyLarge))
                    .scrollContentBackground(.hidden)
                    .frame(minHeight: 160)
                    .padding(DinizSpacing.sm)
                    .background(RoundedRectangle(cornerRadius: DinizRadius.md).fill(DinizPalette.surface))
                    .accessibilityLabel("Texte de la publication")
                Text("\(text.count) / \(WorkSubmissionForm.textLimit)")
                    .font(DinizFont.interface(DinizFontSize.caption))
                    .foregroundStyle(text.count > WorkSubmissionForm.textLimit ? DinizPalette.auraText : DinizPalette.textMuted)
                    .frame(maxWidth: .infinity, alignment: .trailing)
                if altText != nil {
                    Text("DESCRIPTION DE L'IMAGE")
                        .font(DinizFont.interface(DinizFontSize.label, weight: .medium))
                        .dinizTracking(2)
                        .foregroundStyle(DinizPalette.textMuted)
                    TextField(
                        "", text: Binding(get: { altText ?? "" }, set: { altText = String($0.prefix(1000)) }),
                        prompt: Text("Ce qu'on y voit, pour qui ne voit pas l'image"), axis: .vertical
                    )
                    .lineLimit(3...8)
                    .font(DinizFont.interface(DinizFontSize.bodyLarge))
                    .padding(DinizSpacing.md)
                    .background(RoundedRectangle(cornerRadius: DinizRadius.md).fill(DinizPalette.surface))
                    Text("Lue à voix haute à la place de l'image par le lecteur d'écran (VoiceOver, TalkBack).")
                        .font(DinizFont.interface(DinizFontSize.caption))
                        .foregroundStyle(DinizPalette.textMuted)
                        .fixedSize(horizontal: false, vertical: true)
                }
                Text("CRÉDITS")
                    .font(DinizFont.interface(DinizFontSize.label, weight: .medium))
                    .dinizTracking(2)
                    .foregroundStyle(DinizPalette.textMuted)
                ForEach(credits.indices, id: \.self) { index in
                    HStack(alignment: .top, spacing: DinizSpacing.sm) {
                        VStack(spacing: DinizSpacing.sm) {
                            DinizPersonField(handle: $credits[index].handle)
                            DinizTextField(String(localized: "au son, à l'image…"), text: $credits[index].role)
                        }
                        Button { credits.remove(at: index) } label: {
                            Image(systemName: "xmark.circle.fill").foregroundStyle(DinizPalette.textMuted)
                        }
                        .accessibilityLabel("Retirer ce crédit")
                    }
                }
                if credits.count < 10 {
                    Button { credits.append(CreditDraft(handle: "", role: "")) } label: {
                        Label("Ajouter une personne", systemImage: "plus")
                            .font(DinizFont.interface(DinizFontSize.body, weight: .semibold))
                            .foregroundStyle(DinizPalette.textPrimary)
                    }
                    .buttonStyle(.plain)
                }
                if let message {
                    Text(message).font(DinizFont.interface(DinizFontSize.body)).foregroundStyle(DinizPalette.auraText)
                }
                Button {
                    onSave(text.trimmingCharacters(in: .whitespacesAndNewlines), altText?.trimmingCharacters(in: .whitespacesAndNewlines), credits)
                } label: {
                    Text("Enregistrer")
                        .font(DinizFont.interface(DinizFontSize.bodyLarge, weight: .semibold))
                        .foregroundStyle(DinizPalette.onPrimary)
                        .frame(maxWidth: .infinity, minHeight: 52)
                        .background(Capsule().fill(DinizPalette.textPrimary))
                        .opacity(isValid ? 1 : 0.35)
                }
                .buttonStyle(.plain)
                .disabled(!isValid)
            }
            .padding(DinizSpacing.xl)
        }
        .background(DinizPalette.background)
    }
}

/// Photo d'un donateur, cerclée pour les pastilles qui se chevauchent.
private struct DonorAvatar: View {
    let donor: WorkDonor

    var body: some View {
        DinizAvatar(url: donor.avatarURL, name: donor.displayName, size: 28)
            .overlay(Circle().strokeBorder(DinizPalette.surface, lineWidth: 2))
    }
}
