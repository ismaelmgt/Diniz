import SwiftUI
import DinizDomain

/// Mes enregistrements : l'état « enregistrée » de chaque œuvre, la collection générale et les collections.
/// Fourni une fois par l'app ; chaque page d'œuvre et l'onglet « Enregistrés » s'en servent.
@MainActor
@Observable
public final class DinizSaveCenter {
    public private(set) var savedIDs: Set<String> = []
    public private(set) var overview: SavedOverview?
    public private(set) var message: String?
    /// Don d'aura depuis les œuvres ouvertes dans une collection.
    public let gifts: AuraGiftSession
    private let repository: SaveRepository

    public init(repository: SaveRepository, gifts: AuraGiftSession) {
        self.repository = repository
        self.gifts = gifts
    }

    public func load() async {
        if let ids = try? await repository.savedIDs() { savedIDs = Set(ids) }
    }

    public func isSaved(_ workID: String) -> Bool { savedIDs.contains(workID) }

    /// Enregistre l'œuvre dans « Tous mes enregistrements ».
    public func save(_ workID: String) async {
        savedIDs.insert(workID)
        do { try await repository.save(workID: workID) } catch {
            savedIDs.remove(workID)
            fail(error)
        }
    }

    /// Retire l'œuvre de mes enregistrements et de toutes mes collections.
    public func unsave(_ workID: String) async {
        savedIDs.remove(workID)
        do { try await repository.unsave(workID: workID) } catch {
            savedIDs.insert(workID)
            fail(error)
        }
        await loadOverview()
    }

    public func state(_ workID: String) async -> SaveState? { try? await repository.state(workID: workID) }

    public func loadOverview() async {
        if let fresh = try? await repository.overview() { overview = fresh }
    }

    /// Range l'œuvre dans la collection, ou l'en retire.
    public func set(_ workID: String, in collection: SaveCollection, to isIn: Bool) async {
        do {
            if isIn {
                try await repository.add(workID: workID, to: collection.id)
                savedIDs.insert(workID)
            } else {
                try await repository.remove(workID: workID, from: collection.id)
            }
        } catch { fail(error) }
        await loadOverview()
    }

    public func createCollection(_ name: String) async -> SaveCollection? {
        let clean = name.trimmingCharacters(in: .whitespaces)
        guard !clean.isEmpty else { return nil }
        do {
            let created = try await repository.createCollection(name: String(clean.prefix(60)))
            await loadOverview()
            return created
        } catch {
            fail(error)
            return nil
        }
    }

    public func rename(_ collection: SaveCollection, to name: String) async {
        let clean = name.trimmingCharacters(in: .whitespaces)
        guard !clean.isEmpty else { return }
        do { _ = try await repository.renameCollection(id: collection.id, name: String(clean.prefix(60))) } catch { fail(error) }
        await loadOverview()
    }

    public func delete(_ collection: SaveCollection) async {
        do { try await repository.deleteCollection(id: collection.id) } catch { fail(error) }
        await loadOverview()
    }

    /// Œuvres d'une collection ; `nil` : « Tous mes enregistrements ».
    public func works(in collection: SaveCollection?) async -> [Work] {
        if let collection { return (try? await repository.collectionWorks(id: collection.id)) ?? [] }
        return (try? await repository.savedWorks()) ?? []
    }

    public func clearMessage() { message = nil }

    private func fail(_ error: Error) {
        if case DinizFailure.rejected(let reason) = error { message = reason } else {
            message = String(localized: "Ça n'a pas abouti. Réessaie dans un instant.")
        }
    }
}

public extension EnvironmentValues {
    @Entry var dinizSaves: DinizSaveCenter? = nil
}

/// Panneau « Enregistrer » : l'œuvre est dans « Tous mes enregistrements » ; on la range aussi dans des collections.
struct SavePanel: View {
    let center: DinizSaveCenter
    let work: Work
    @Environment(\.dismiss) private var dismiss
    @State private var inCollections: Set<String> = []
    @State private var isNaming = false

    var body: some View {
        VStack(alignment: .leading, spacing: DinizSpacing.lg) {
            HStack {
                Text("Ajouter à une collection")
                    .font(DinizFont.interface(18, weight: .semibold))
                    .foregroundStyle(DinizPalette.textPrimary)
                Spacer()
                Button("OK") { dismiss() }
                    .font(DinizFont.interface(DinizFontSize.bodyLarge, weight: .semibold))
                    .foregroundStyle(DinizPalette.textPrimary)
                    .buttonStyle(.plain)
            }
            VStack(spacing: 0) {
                ForEach(Array((center.overview?.collections ?? []).enumerated()), id: \.element.id) { index, collection in
                    Button { toggle(collection) } label: {
                        HStack(spacing: DinizSpacing.md) {
                            cover(collection.covers.first).frame(width: 40, height: 40).clipShape(RoundedRectangle(cornerRadius: 8))
                            VStack(alignment: .leading, spacing: 1) {
                                Text(collection.name)
                                    .font(DinizFont.interface(DinizFontSize.bodyLarge))
                                    .foregroundStyle(DinizPalette.textPrimary)
                                Text(count(collection.worksCount))
                                    .font(DinizFont.interface(DinizFontSize.caption))
                                    .foregroundStyle(DinizPalette.textMuted)
                            }
                            .multilineTextAlignment(.leading)
                            Spacer()
                            Image(systemName: inCollections.contains(collection.id) ? "checkmark.circle.fill" : "circle")
                                .font(.system(size: 22))
                                .foregroundStyle(inCollections.contains(collection.id) ? DinizPalette.textPrimary : DinizPalette.border)
                        }
                        .padding(.horizontal, DinizSpacing.md)
                        .frame(minHeight: 58)
                        .contentShape(Rectangle())
                        .overlay(alignment: .top) { if index > 0 { rowDivider } }
                    }
                    .buttonStyle(.plain)
                    .accessibilityAddTraits(inCollections.contains(collection.id) ? .isSelected : [])
                }
                Button { isNaming = true } label: {
                    HStack(spacing: DinizSpacing.md) {
                        Image(systemName: "plus")
                            .font(.system(size: 16, weight: .semibold))
                            .foregroundStyle(DinizPalette.textPrimary)
                            .frame(width: 40, height: 40)
                            .background(RoundedRectangle(cornerRadius: 8).fill(DinizPalette.surfaceRaised))
                        Text("Nouvelle collection")
                            .font(DinizFont.interface(DinizFontSize.bodyLarge))
                            .foregroundStyle(DinizPalette.textPrimary)
                        Spacer()
                    }
                    .padding(.horizontal, DinizSpacing.md)
                    .frame(minHeight: 58)
                    .contentShape(Rectangle())
                    .overlay(alignment: .top) { if !(center.overview?.collections ?? []).isEmpty { rowDivider } }
                }
                .buttonStyle(.plain)
            }
            .background(RoundedRectangle(cornerRadius: 14).fill(DinizPalette.surface))
            .overlay(RoundedRectangle(cornerRadius: 14).strokeBorder(DinizPalette.border, lineWidth: 1))
            .clipShape(RoundedRectangle(cornerRadius: 14))
            if let note = center.message {
                Text(note)
                    .font(DinizFont.interface(DinizFontSize.body))
                    .foregroundStyle(DinizPalette.auraText)
            }
            Text("Tes enregistrements sont privés : personne d'autre ne les voit, pas même l'auteur.")
                .font(DinizFont.interface(DinizFontSize.caption))
                .foregroundStyle(DinizPalette.textMuted)
                .fixedSize(horizontal: false, vertical: true)
        }
        .padding(.horizontal, DinizSpacing.xl)
        .padding(.top, DinizSpacing.xxl)
        .padding(.bottom, DinizSpacing.sm)
        .dinizFittedSheet()
        .sheet(isPresented: $isNaming) {
            Group {
                DinizNameSheet(
                    title: String(localized: "Nouvelle collection"), placeholder: String(localized: "Lumière de nuit…"),
                    action: String(localized: "Créer")
                ) { name in
                    Task {
                        if let created = await center.createCollection(name) {
                            await center.set(work.id, in: created, to: true)
                            inCollections.insert(created.id)
                        }
                    }
                }
            }
            .dinizLayer(.transient)
        }
        .task {
            center.clearMessage()
            await center.loadOverview()
            if let state = await center.state(work.id) { inCollections = state.collectionIDs }
        }
    }

    private var rowDivider: some View {
        Rectangle().fill(DinizPalette.border).frame(height: 1).padding(.leading, 68)
    }

    private func toggle(_ collection: SaveCollection) {
        let isIn = !inCollections.contains(collection.id)
        if isIn { inCollections.insert(collection.id) } else { inCollections.remove(collection.id) }
        Task { await center.set(work.id, in: collection, to: isIn) }
    }

    private func count(_ n: Int) -> String { n == 1 ? String(localized: "1 œuvre") : String(localized: "\(n) œuvres") }

    private func cover(_ url: URL?) -> some View {
        ZStack {
            DinizPalette.surfaceRaised
            if let url { SavedCover(url: url) }
        }
    }
}

/// Onglet « Enregistrés » de son profil (visible par soi seul) : la collection générale, puis les collections.
public struct DinizSavedTab: View {
    @Environment(\.dinizSaves) private var center
    @State private var opened: OpenedCollection?
    @State private var isNaming = false

    public init() {}

    struct OpenedCollection: Identifiable {
        let collection: SaveCollection?
        var id: String { collection?.id ?? "tous" }
    }

    public var body: some View {
        if let center {
            VStack(alignment: .leading, spacing: DinizSpacing.md) {
                LazyVGrid(columns: [GridItem(.flexible(), spacing: 14), GridItem(.flexible(), spacing: 14)], spacing: 14) {
                    card(title: String(localized: "Tous mes enregistrements"), count: center.overview?.total ?? 0, covers: center.overview?.covers ?? []) {
                        opened = OpenedCollection(collection: nil)
                    }
                    ForEach(center.overview?.collections ?? []) { collection in
                        card(title: collection.name, count: collection.worksCount, covers: collection.covers) {
                            opened = OpenedCollection(collection: collection)
                        }
                    }
                    Button { isNaming = true } label: {
                        VStack(alignment: .leading, spacing: 6) {
                            RoundedRectangle(cornerRadius: 12)
                                .strokeBorder(DinizPalette.border, style: StrokeStyle(lineWidth: 1, dash: [4, 3]))
                                .aspectRatio(1, contentMode: .fit)
                                .overlay { Image(systemName: "plus").font(.system(size: 22)).foregroundStyle(DinizPalette.textSecondary) }
                            Text("Nouvelle collection").font(DinizFont.interface(DinizFontSize.body, weight: .semibold))
                        }
                        .multilineTextAlignment(.leading)
                        .contentShape(Rectangle())
                    }
                    .buttonStyle(.plain)
                }
                Text("Visible par toi seul.").font(DinizFont.interface(DinizFontSize.caption)).foregroundStyle(DinizPalette.textMuted)
            }
            .foregroundStyle(DinizPalette.textPrimary)
            .task { await center.loadOverview() }
            .sheet(isPresented: $isNaming) {
                Group {
                    DinizNameSheet(
                        title: String(localized: "Nouvelle collection"), placeholder: String(localized: "Lumière de nuit…"),
                        action: String(localized: "Créer")
                    ) { name in
                        Task { _ = await center.createCollection(name) }
                    }
                }
                .dinizLayer(.transient)
            }
            .sheet(item: $opened) { item in
                Group {
                CollectionScreen(center: center, collection: item.collection)
                    .presentationDetents([.large])
                }
                .dinizLayer(.transient)
            }
        }
    }

    private func card(title: String, count: Int, covers: [URL], action: @escaping () -> Void) -> some View {
        Button(action: action) {
            VStack(alignment: .leading, spacing: 4) {
                CoverMosaic(covers: covers).aspectRatio(1, contentMode: .fit).clipShape(RoundedRectangle(cornerRadius: 12))
                Text(title).font(DinizFont.interface(DinizFontSize.body, weight: .semibold)).lineLimit(1)
                Text(count == 1 ? String(localized: "1 œuvre") : String(localized: "\(count) œuvres")).font(DinizFont.interface(DinizFontSize.caption))
                    .foregroundStyle(DinizPalette.textSecondary)
            }
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
    }
}

/// Vignette d'une œuvre enregistrée : la photo, ou la première image de la vidéo avec le signe lecture.
private struct SavedCover: View {
    let url: URL

    var body: some View {
        Group {
            if ["mp4", "mov", "m4v"].contains(url.pathExtension.lowercased()) {
                VideoThumbnail(url: url)
            } else {
                DinizCachedImage(url: url, fills: true)
            }
        }
        // Elle remplit sa case en débordant : seule la case reçoit le toucher.
        .allowsHitTesting(false)
    }
}

/// Quatre vignettes en mosaïque (ou des cases vides).
private struct CoverMosaic: View {
    let covers: [URL]

    var body: some View {
        Grid(horizontalSpacing: 2, verticalSpacing: 2) {
            GridRow { tile(0); tile(1) }
            GridRow { tile(2); tile(3) }
        }
        .background(DinizPalette.surface)
    }

    private func tile(_ index: Int) -> some View {
        Color.clear
            .overlay {
                ZStack {
                    DinizPalette.surfaceRaised
                    if covers.indices.contains(index) { SavedCover(url: covers[index]) }
                }
            }
            .clipped()
    }
}

/// Une collection ouverte, en grille ; « ··· » pour la renommer ou la supprimer.
private struct CollectionScreen: View {
    let center: DinizSaveCenter
    let collection: SaveCollection?
    @Environment(\.dismiss) private var dismiss
    @State private var works: [Work] = []
    @State private var loaded = false
    @State private var viewing: String?
    @State private var isRenaming = false
    @State private var isConfirmingDelete = false

    /// La collection telle que le centre la connaît : son nom suit un renommage ; à défaut, celle qu'on a ouverte.
    private var current: SaveCollection? {
        guard let collection else { return nil }
        return center.overview?.collections.first { $0.id == collection.id } ?? collection
    }

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: DinizSpacing.md) {
                    VStack(alignment: .leading, spacing: 4) {
                        Text(current?.name ?? String(localized: "Tous mes enregistrements"))
                            .font(DinizFont.interface(DinizFontSize.title, weight: .bold))
                        Text((works.count == 1 ? String(localized: "1 œuvre") : String(localized: "\(works.count) œuvres")) + " · " + String(localized: "privée"))
                            .font(DinizFont.interface(DinizFontSize.body)).foregroundStyle(DinizPalette.textSecondary)
                    }
                    .padding(.horizontal, DinizSpacing.xl)
                    if loaded && works.isEmpty {
                        Text(collection == nil ? String(localized: "Enregistre une œuvre avec le signet de sa page : elle arrive ici.") : String(localized: "Range ici des œuvres depuis le signet de leur page."))
                            .font(DinizFont.interface(DinizFontSize.body)).foregroundStyle(DinizPalette.textSecondary)
                            .padding(.horizontal, DinizSpacing.xl)
                    }
                    LazyVGrid(columns: Array(repeating: GridItem(.flexible(), spacing: 3), count: 3), spacing: 3) {
                        ForEach(works) { work in
                            Button { viewing = work.id } label: {
                                Color.clear.aspectRatio(3 / 4, contentMode: .fit)
                                    .overlay {
                                        ZStack {
                                            DinizPalette.surfaceRaised
                                            SavedCover(url: (work.gallery.first ?? work.media).thumbnailURL)
                                        }
                                    }
                                    .clipped()
                                    .contentShape(Rectangle())
                            }
                            .buttonStyle(.plain)
                            .accessibilityLabel(work.title)
                        }
                    }
                }
                .foregroundStyle(DinizPalette.textPrimary)
                .padding(.vertical, DinizSpacing.md)
            }
            .background(DinizPalette.background)
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { DinizCloseButton { dismiss() } }
                    .dinizPlain()
                if let collection {
                    ToolbarItem(placement: .topBarTrailing) {
                        Menu {
                            Button("Renommer", systemImage: "pencil") { isRenaming = true }
                            Button("Supprimer la collection", systemImage: "trash", role: .destructive) { isConfirmingDelete = true }
                        } label: {
                            Image(systemName: "ellipsis").frame(width: 44, height: 44).contentShape(Rectangle()).accessibilityLabel("Plus")
                        }
                    }
                    .dinizPlain()
                }
            }
            .sheet(isPresented: $isRenaming) {
                Group {
                    DinizNameSheet(
                        title: String(localized: "Renommer la collection"), placeholder: String(localized: "Nom"),
                        initial: current?.name ?? "", action: String(localized: "Renommer")
                    ) { name in
                        if let collection { Task { await center.rename(collection, to: name) } }
                    }
                }
                .dinizLayer(.transient)
            }
            .sheet(isPresented: $isConfirmingDelete) {
                Group {
                    DinizConfirmSheet(
                        title: String(localized: "Supprimer cette collection ?"),
                        lines: [("bookmark", String(localized: "Ses œuvres restent dans « Tous mes enregistrements »."))],
                        action: String(localized: "Supprimer"), isDestructive: true
                    ) {
                        if let collection { Task { await center.delete(collection); dismiss() } }
                    }
                }
                .dinizLayer(.transient)
            }
            .fullScreenCover(isPresented: Binding(get: { viewing != nil }, set: { if !$0 { viewing = nil } })) {
                Group {
                    WorkViewer(
                        works: works, startID: viewing, session: center.gifts, watched: { _ in 0 },
                        why: String(localized: "Œuvre de tes enregistrements, visibles par toi seul."),
                        onProgress: { _, _ in }, onClose: { viewing = nil }
                    )
                }
                .dinizLayer(.reading)
            }
        }
        .tint(DinizPalette.textPrimary)
        .task {
            works = await center.works(in: collection)
            loaded = true
        }
    }
}
