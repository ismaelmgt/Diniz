import SwiftUI
import DinizDomain

/// Le lecteur des stories, en plein écran : les stories d'un artiste (depuis la rangée de Messages), ou toute la
/// naissance d'une œuvre publiée (depuis l'œuvre). Toucher à droite avance, à gauche revient ; glisser vers le bas, la
/// gauche ou la droite ferme. Une photo reste six secondes, une vidéo le temps de sa lecture. Des stories simples : ni
/// commentaires, ni étincelles.
public struct GenesisViewer: View {
    public enum Source: Sendable {
        /// Les fragments des dernières 24 h de cet artiste.
        case creator(Person)
        /// Toute la Genèse de cette œuvre publiée.
        case work(id: String, creator: Person)
    }

    let center: GenesisCenter
    let source: Source
    /// Fermer : celui qui présente le lecteur remet son état à zéro (comme pour une œuvre en plein écran).
    let onClose: () -> Void
    @State private var fragments: [GenesisFragment] = []
    /// Sous une œuvre publiée : sa naissance entière et son antériorité.
    @State private var birth: WorkGenesis?
    @State private var position = 0
    @State private var progress: Double = 0
    @State private var isLoaded = false
    @State private var isPaused = false
    /// Le morceau de la story à l'écran, joué tant qu'elle y est.
    @State private var music = StoryMusic()
    /// Le « ••• » : supprimer sa propre story ; signaler ou bloquer l'auteur d'une story des autres.
    @State private var isMenuPresented = false
    /// Ce que le « ••• » ouvre une fois refermé (signaler, confirmer le blocage).
    @State private var pendingPanel: SafetyPanel?
    @State private var safetyPanel: SafetyPanel?
    @Environment(\.dinizOpenProfile) private var openProfile
    @Environment(\.dinizAccountSafety) private var safety

    private enum SafetyPanel: String, Identifiable {
        case report, block
        var id: String { rawValue }
    }

    private static let photoSeconds = 6.0

    public init(center: GenesisCenter, source: Source, onClose: @escaping () -> Void) {
        self.center = center
        self.source = source
        self.onClose = onClose
    }

    private var creator: Person {
        switch source {
        case .creator(let person), .work(_, let person): person
        }
    }

    private var isWork: Bool {
        if case .work = source { return true }
        return false
    }

    private var current: GenesisFragment? { fragments.indices.contains(position) ? fragments[position] : nil }

    public var body: some View {
        // iPad : l'écran se pose sur une scène au format portrait, centrée sur le noir (rien ne change sur iPhone).
        screen.dinizTabletStage()
    }

    private var screen: some View {
        ZStack {
            if let fragment = current {
                tapZones
                overlay(fragment)
            } else if isLoaded {
                Text("Plus rien à voir ici pour l'instant.")
                    .font(DinizFont.interface(DinizFontSize.bodyLarge))
                    .foregroundStyle(.white.opacity(0.8))
            } else {
                ProgressView().tint(.white)
            }
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        // La photo ou la vidéo en fond, à la taille de l'écran : rognée pour le remplir, elle ne pousse jamais les
        // textes et les boutons hors de l'écran.
        .background {
            ZStack {
                Color.black
                if let fragment = current {
                    Color.clear.overlay { media(fragment) }.clipped()
                    LinearGradient(
                        stops: [.init(color: .black.opacity(0.7), location: 0), .init(color: .clear, location: 0.26),
                                .init(color: .clear, location: 0.58), .init(color: .black.opacity(0.82), location: 1)],
                        startPoint: .top, endPoint: .bottom
                    )
                }
            }
            .ignoresSafeArea()
            .allowsHitTesting(false)
        }
        .foregroundStyle(.white)
        // Pas de croix : on ferme d'un glissé vers le bas, la gauche ou la droite (jamais vers le haut).
        .shrinkToClose(directions: [.down, .left, .right], onClose: onClose)
        .statusBarHidden()
        .task { await load() }
        // La story à l'écran, pas sa place : à l'ouverture la liste est encore vide, et la première photo restait figée.
        .task(id: "\(current?.id ?? "")|\(isPaused)") { await advanceAfterPhoto() }
        .onChange(of: position) { _, _ in
            markSeen()
            prefetch()
        }
        // Le morceau suit la story à l'écran ; la pause (doigt posé) le suspend.
        .onChange(of: current?.id) { _, _ in music.play(current?.sound?.url, from: current?.sound?.start ?? 0) }
        .onChange(of: isPaused) { _, paused in if paused { music.pause() } else { music.resume() } }
        .onDisappear { music.stop() }
        // Le menu ouvert met la story en pause.
        .onChange(of: isMenuPresented) { _, open in if open { isPaused = true } }
        .onChange(of: safetyPanel) { _, panel in if panel != nil { isPaused = true } }
        .sheet(isPresented: $isMenuPresented, onDismiss: {
            if let next = pendingPanel {
                pendingPanel = nil
                safetyPanel = next
            } else if current != nil {
                isPaused = false
            }
        }) {
            DinizChoiceSheet(title: String(localized: "Cette story"), choices: menuChoices)
        }
        .sheet(item: $safetyPanel, onDismiss: { if current != nil { isPaused = false } }) { panel in
            switch panel {
            case .report:
                if let safety {
                    safety.reportSheet(handle: creator.handle, name: creator.displayName)
                        .dinizLayer(.reading)
                }
            case .block:
                DinizConfirmSheet(
                    title: String(localized: "Bloquer \(creator.displayName) ?"),
                    lines: [("hand.raised", String(localized: "Vous ne vous verrez plus : ni œuvres, ni aura, ni défis. Vos abonnements sont retirés. Tu pourras débloquer dans Paramètres."))],
                    action: String(localized: "Bloquer"), isDestructive: true, onConfirm: { Task { await blockCreator() } }
                )
                .dinizLayer(.transient)
            }
        }
    }

    // MARK: - Affichage

    @ViewBuilder
    private func media(_ fragment: GenesisFragment) -> some View {
        if fragment.media.kind == .video {
            LoopingVideoView(url: fragment.media.shownURL, fills: fragment.media.fillsIfKnown, isActive: true, isPaused: isPaused, isMuted: fragment.sound != nil, onProgress: { value in
                progress = value
                if value >= 0.995 { next() }
            })
            // Un lecteur neuf par story : il ne change pas de vidéo en place, la suivante resterait figée.
            .id(fragment.id)
        } else {
            // Même règle pour une photo : sans cela, la première restait à l'écran sous le texte des suivantes.
            DinizCachedImage(url: fragment.media.shownURL, fills: true)
                .id(fragment.id)
        }
    }

    private var tapZones: some View {
        HStack(spacing: 0) {
            Color.clear.contentShape(Rectangle()).onTapGesture { previous() }
                .accessibilityLabel("Story précédente").accessibilityAddTraits(.isButton)
            Color.clear.contentShape(Rectangle()).onTapGesture { next() }
                .accessibilityLabel("Story suivante").accessibilityAddTraits(.isButton)
        }
        // Le doigt posé met en pause, le doigt levé reprend, toujours : un appui long ne prévient pas quand un toucher
        // court se relâche, et la story suivante restait figée.
        .simultaneousGesture(
            DragGesture(minimumDistance: 0)
                .onChanged { _ in if !isPaused { isPaused = true } }
                .onEnded { _ in isPaused = false }
        )
    }

    private func overlay(_ fragment: GenesisFragment) -> some View {
        VStack(alignment: .leading, spacing: 0) {
            segments
            header(fragment).padding(.top, DinizSpacing.md)
            // Le jour de la naissance et le sceau : seulement pour une story qui raconte une œuvre.
            if !fragment.genesisTitle.isEmpty {
                Text("JOUR \(fragment.day) · \(fragment.index) / \(fragment.total)")
                    .font(DinizFont.interface(DinizFontSize.label, weight: .semibold))
                    .tracking(1.2)
                    .padding(.horizontal, 10).padding(.vertical, 5)
                    .background(Capsule().fill(.black.opacity(0.45)))
                    .padding(.top, DinizSpacing.md)
            }
            Spacer(minLength: 0)
            if !fragment.note.isEmpty {
                Text(fragment.note)
                    .font(DinizFont.oeuvre(28))
                    .fixedSize(horizontal: false, vertical: true)
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .shadow(color: .black.opacity(0.6), radius: 6)
                    .rotationEffect(.degrees(-2))
                    .padding(.bottom, DinizSpacing.xl)
                    .accessibilityLabel(fragment.note)
            }
            // Le crédit du morceau, toujours affiché (licences libres).
            if let sound = fragment.sound {
                Label(sound.credit, systemImage: "music.note")
                    .font(DinizFont.interface(DinizFontSize.caption, weight: .medium))
                    .lineLimit(1)
                    .shadow(color: .black.opacity(0.6), radius: 3)
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .padding(.bottom, DinizSpacing.sm)
            }
            if !fragment.genesisTitle.isEmpty { seal(fragment) }
        }
        .padding(.horizontal, DinizSpacing.lg)
        .padding(.top, DinizSpacing.sm)
        .padding(.bottom, DinizSpacing.lg)
    }

    private var segments: some View {
        HStack(spacing: 4) {
            ForEach(Array(fragments.enumerated()), id: \.element.id) { index, _ in
                GeometryReader { bar in
                    Capsule().fill(.white.opacity(0.35))
                        .overlay(alignment: .leading) {
                            Capsule().fill(.white)
                                .frame(width: bar.size.width * (index < position ? 1 : index == position ? progress : 0))
                        }
                }
                .frame(height: 3)
            }
        }
        .accessibilityHidden(true)
    }

    /// Sa photo et son nom : un toucher ferme la story et ouvre son profil.
    private func header(_ fragment: GenesisFragment) -> some View {
        HStack(spacing: DinizSpacing.md) {
            Button {
                let handle = creator.handle
                onClose()
                openProfile(handle)
            } label: {
                HStack(spacing: DinizSpacing.md) {
                    DinizAvatar(url: creator.avatarURL, name: creator.displayName, size: 34, onMedia: true)
                    VStack(alignment: .leading, spacing: 1) {
                        Text(creator.displayName).font(DinizFont.interface(DinizFontSize.bodyLarge - 1, weight: .semibold))
                        // Une story simple ne raconte aucune œuvre : seulement quand.
                        (Text(fragment.genesisTitle).font(DinizFont.oeuvre(DinizFontSize.bodyLarge))
                            + Text(fragment.genesisTitle.isEmpty ? "" : " · ")
                            + Text(fragment.createdAt.formatted(.relative(presentation: .named))))
                            .font(DinizFont.interface(DinizFontSize.caption))
                            .foregroundStyle(.white.opacity(0.8))
                            .lineLimit(1)
                    }
                }
                .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .accessibilityHint("Ouvre son profil")
            Spacer(minLength: 0)
            if isMine || (safety != nil && !creator.handle.isEmpty && creator.handle != myHandle) {
                Button { isMenuPresented = true } label: {
                    Image(systemName: "ellipsis")
                        .font(.system(size: 18, weight: .semibold))
                        .frame(width: 44, height: 44)
                        .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .accessibilityLabel("Options de la story")
            }
        }
    }

    /// Ses propres stories simples (celles qui racontent une œuvre publiée restent avec elle).
    private var isMine: Bool { !isWork && !myHandle.isEmpty && creator.handle == myHandle }

    /// Sa propre story : la supprimer. Celle des autres : signaler ou bloquer son auteur.
    private var menuChoices: [DinizChoice] {
        if isMine {
            return [
                DinizChoice(id: "delete", icon: "trash", title: String(localized: "Supprimer cette story"),
                            detail: String(localized: "Elle disparaît tout de suite, pour tout le monde.")) {
                    Task { await deleteCurrent() }
                },
            ]
        }
        let name = creator.displayName
        return [
            DinizChoice(id: "report", icon: "flag", title: String(localized: "Signaler \(name)")) { pendingPanel = .report },
            DinizChoice(id: "block", icon: "hand.raised", title: String(localized: "Bloquer \(name)")) { pendingPanel = .block },
        ]
    }

    /// Bloquer l'auteur : ses stories disparaissent, le lecteur se ferme.
    private func blockCreator() async {
        guard let safety, await safety.block(creator.handle) else {
            isPaused = false
            return
        }
        onClose()
    }

    /// Supprimer la story à l'écran : elle disparaît tout de suite ; la dernière supprimée ferme le lecteur.
    private func deleteCurrent() async {
        guard let fragment = current, await center.deleteFragment(fragment) else {
            isPaused = false
            return
        }
        fragments.removeAll { $0.id == fragment.id }
        progress = 0
        if fragments.isEmpty {
            onClose()
            return
        }
        position = min(position, fragments.count - 1)
        isPaused = false
    }

    private func seal(_ fragment: GenesisFragment) -> some View {
        VStack(spacing: 4) {
            Label {
                if let sealed = fragment.sealedAt {
                    Text("Daté et scellé sur KHIS Rights · \(sealed.formatted(date: .abbreviated, time: .shortened))")
                } else {
                    Text("Daté · \(fragment.createdAt.formatted(date: .abbreviated, time: .shortened))")
                }
            } icon: {
                Image(systemName: "checkmark.shield")
            }
            .font(DinizFont.interface(DinizFontSize.caption))
            .foregroundStyle(.white.opacity(0.75))
            if isWork, let first = birth?.firstSealedAt {
                Text("Antériorité prouvée depuis le \(first.formatted(date: .long, time: .shortened))")
                    .font(DinizFont.interface(DinizFontSize.label))
                    .foregroundStyle(.white.opacity(0.6))
            }
        }
        .frame(maxWidth: .infinity)
    }

    // MARK: - Lecture

    @Environment(\.dinizMyHandle) private var myHandle

    private func load() async {
        switch source {
        case .creator(let person):
            fragments = await center.fragments(of: person.handle)
            position = fragments.firstIndex { !$0.seen } ?? 0
        case .work(let id, _):
            birth = await center.workGenesis(id)
            fragments = birth?.fragments ?? []
            position = 0
        }
        isLoaded = true
        markSeen()
        prefetch()
    }

    /// Les deux photos suivantes, prêtes avant qu'on y arrive.
    private func prefetch() {
        // En économie, une seule d'avance.
        let ahead = DinizMediaQuality.current == .economy ? 1 : 2
        let next = fragments.dropFirst(position + 1).prefix(ahead).filter { $0.media.kind != .video }
        DinizImageStore.shared.prefetch(next.map(\.media.shownURL))
    }

    private func advanceAfterPhoto() async {
        guard let fragment = current, fragment.media.kind != .video, !isPaused else { return }
        let start = Date.now.addingTimeInterval(-progress * Self.photoSeconds)
        while !Task.isCancelled {
            let elapsed = Date.now.timeIntervalSince(start)
            progress = min(1, elapsed / Self.photoSeconds)
            if progress >= 1 {
                next()
                return
            }
            try? await Task.sleep(for: .milliseconds(50))
        }
    }

    private func next() {
        progress = 0
        if position + 1 < fragments.count { position += 1 } else { onClose() }
    }

    private func previous() {
        progress = 0
        if position > 0 { position -= 1 }
    }

    private func markSeen() {
        guard let fragment = current, !isWork, creator.handle != myHandle else { return }
        center.markSeen(fragment)
        fragments[position].seen = true
    }

}

public extension EnvironmentValues {
    /// L'identifiant du compte connecté (sa propre story ne se marque pas « vue »).
    @Entry var dinizMyHandle: String = ""
}
