import SwiftUI
import DinizDomain

/// Une chaîne de l'écho qu'on parcourt : toucher une réponse du portefeuille y entre (elle arrive par la droite),
/// toucher la mère y revient (elle revient par la gauche), et ainsi de suite à chaque niveau.
@MainActor
@Observable
public final class EchoChainModel: Identifiable {
    public let id: String
    public private(set) var path: [EchoWork]
    /// Dernier mouvement : vers une réponse (`true`) ou vers la mère (`false`), pour le sens de la transition.
    public private(set) var forward = true
    public private(set) var isLoading = false
    private let center: DinizEchoCenter

    public init(start: EchoWork, center: DinizEchoCenter) {
        id = start.id
        path = [start]
        self.center = center
    }

    public var current: EchoWork { path[path.count - 1] }

    /// Il y a une œuvre avant celle-ci (celle d'où l'on vient, ou celle qu'elle continue).
    public var canGoBack: Bool { path.count > 1 || current.mother != nil }

    /// Un glissé vers la droite parti de `x` ferme-t-il le fil ? Seulement depuis son œuvre de départ (plus loin, le bord
    /// gauche remonte d'abord à la mère) ; et quand l'œuvre a plusieurs images, depuis le bord gauche (sinon il les feuillette).
    public func closes(fromX x: CGFloat) -> Bool {
        !canGoBack && (current.work.gallery.count <= 1 || x < 40)
    }

    public func open(_ card: EchoCard) async {
        guard !isLoading else { return }
        isLoading = true
        defer { isLoading = false }
        guard let echo = try? await center.work(card.id) else { return }
        forward = true
        withAnimation(.snappy(duration: 0.32)) { path.append(echo) }
    }

    /// Revenir à la mère : celle d'où l'on vient, ou celle de l'œuvre ouverte directement (profil, enregistrés).
    public func back() async {
        if path.count > 1 {
            forward = false
            withAnimation(.snappy(duration: 0.32)) { _ = path.removeLast() }
            await refreshCurrent()
            return
        }
        guard let mother = current.mother, !isLoading else { return }
        isLoading = true
        defer { isLoading = false }
        guard let echo = try? await center.work(mother.id) else { return }
        forward = false
        withAnimation(.snappy(duration: 0.32)) { path = [echo] }
    }

    /// Aller droit à une œuvre du fil (depuis le plan ou le fil d'Ariane). Une œuvre déjà parcourue y ramène ;
    /// une autre ouvre le fil à cet endroit, et la toucher en arrière remonte à l'œuvre qu'elle continue.
    public func jump(to id: String) async {
        guard id != current.id, !isLoading else { return }
        isLoading = true
        defer { isLoading = false }
        guard let echo = try? await center.work(id) else { return }
        forward = !current.path.contains { $0.id == id }
        withAnimation(.snappy(duration: 0.32)) {
            if let index = path.firstIndex(where: { $0.id == id }) {
                path = Array(path.prefix(through: index))
                path[index] = echo
            } else {
                path = [echo]
            }
        }
    }

    /// Recharge l'œuvre affichée : une réponse vient d'y arriver, ou son aura a changé.
    public func refreshCurrent() async {
        guard let echo = try? await center.work(current.id) else { return }
        path[path.count - 1] = echo
    }
}

/// Ce qui relance l'attente du défilement automatique dans un fil.
private struct EchoAutoKey: Equatable {
    let work: String
    let on: Bool
    let paused: Bool
}

/// Une chaîne de l'infini à l'écran : l'œuvre en grand, comme dans le fil (texte, aura, enregistrer, envoyer, fiche
/// « i »), et en bas son portefeuille. Glisser depuis le bord gauche revient à la mère.
public struct EchoChainView: View {
    private let model: EchoChainModel
    private let isActive: Bool
    private let barInset: CGFloat
    private let topInset: CGFloat
    @Environment(\.dinizEcho) private var center
    @Environment(\.dinizOpenProfile) private var openProfile
    @State private var isAnswering = false
    @State private var showsMap = false
    @State private var height: CGFloat = 0
    /// Au bout du fil (défilement automatique) : le fil suivant, si l'écran qui l'accueille en a un.
    private let onChainEnd: (() -> Void)?
    @AppStorage(DinizPreferences.infiniteAutoKey) private var autoOn = false
    @AppStorage(DinizPreferences.infinitePathKey) private var autoPath = InfiniteAutoPath.depth
    @AppStorage(DinizPreferences.infiniteForkKey) private var autoFork = InfiniteAutoFork.artist
    @AppStorage(DinizPreferences.infiniteLengthKey) private var autoLength = 10
    @AppStorage(DinizPreferences.autoScrollPhotoKey) private var photoSeconds = 8
    /// Ce que le défilement automatique a déjà montré (jamais rejoué) et les chemins qui restent (« Tous les chemins »).
    @State private var seen: Set<String> = []
    @State private var pending: [EchoCard] = []
    @State private var autoPaused = false
    @State private var advancedFrom: String?

    /// - Parameters:
    ///   - barInset: hauteur de ce qui couvre le bas de l'écran (barre d'onglets ou barre d'accueil).
    ///   - topInset: hauteur de la zone sûre du haut : le fil d'Ariane se pose juste dessous.
    public init(model: EchoChainModel, isActive: Bool, barInset: CGFloat, topInset: CGFloat = 0, onChainEnd: (() -> Void)? = nil) {
        self.model = model
        self.isActive = isActive
        self.barInset = barInset
        self.topInset = topInset
        self.onChainEnd = onChainEnd
    }

    /// L'œuvre suivante du défilement automatique : en surface, le fil suivant ; en profondeur, la suite choisie aux
    /// embranchements, jusqu'à la longueur réglée. Une œuvre déjà vue n'est jamais rejouée.
    private func advance() async {
        let current = model.current
        seen.insert(current.id)
        guard autoPath == .depth, autoLength == 0 || seen.count < autoLength else {
            onChainEnd?()
            return
        }
        // Les suites, de la plus ancienne (la première créée) à la plus récente.
        let suites = current.replies.reversed().filter { !seen.contains($0.id) }
        switch autoFork {
        case .artist:
            if let next = suites.first { await model.open(next) } else { onChainEnd?() }
        case .recent:
            if let next = suites.last { await model.open(next) } else { onChainEnd?() }
        case .all:
            // En profondeur d'abord ; au bout d'une branche, on saute à la suivante sans rejouer le tronc.
            pending.append(contentsOf: suites.reversed())
            while let next = pending.popLast() {
                guard !seen.contains(next.id) else { continue }
                if current.replies.contains(where: { $0.id == next.id }) { await model.open(next) } else { await model.jump(to: next.id) }
                return
            }
            onChainEnd?()
        }
    }

    public var body: some View {
        if let center {
            let echo = model.current
            ZStack(alignment: .bottom) {
                WorkPage(
                    work: center.shown(echo.work),
                    isActive: isActive,
                    mine: center.gifts.given(on: echo.id),
                    onProgress: { ratio in
                        // Une vidéo arrivée au bout : la suite, une seule fois.
                        if autoOn, isActive, !autoPaused, ratio >= 0.985, advancedFrom != echo.id {
                            advancedFrom = echo.id
                            Task { await advance() }
                        }
                    },
                    onGive: { center.gifts.stage(work: echo.work, points: $0, watchedRatio: 1) },
                    onFull: { center.gifts.remindFull($0) },
                    onCreator: echo.work.creatorHandle.isEmpty ? nil : { openProfile(echo.work.creatorHandle) },
                    isInInfinite: true
                )
                // La barre de lecture reste tout en bas, comme dans le fil ; le portefeuille remonte juste au-dessus de sa
                // bande de toucher (dessous, il prenait le doigt).
                .environment(\.dinizPageBarInset, barInset + EchoWallet.height + WorkPage.progressStrip)
                .environment(\.dinizPageProgressInset, barInset)
                .id(echo.id)
                .transition(.asymmetric(
                    insertion: .move(edge: model.forward ? .trailing : .leading),
                    removal: .move(edge: model.forward ? .leading : .trailing)
                ))
                EchoWallet(
                    echo: echo,
                    // « Continuer » : seulement pour l'artiste, sur ses propres œuvres.
                    canContinue: center.myHandle != nil && center.myHandle == echo.work.creatorHandle,
                    onMother: { Task { await model.back() } },
                    onAnswer: { isAnswering = true },
                    onReply: { card in Task { await model.open(card) } }
                )
                .padding(.bottom, barInset + WorkPage.progressStrip + 3)
            }
            .overlay(alignment: .top) {
                if !echo.path.isEmpty {
                    EchoMapPill { showsMap = true }
                        .padding(.top, topInset)
                }
            }
            .clipped()
            .onGeometryChange(for: CGFloat.self) { $0.size.height } action: { height = $0 }
            // Comme partout sur iPhone : glisser depuis le bord gauche revient en arrière (ici, à la mère) ; jamais depuis
            // la barre de lecture, tout en bas.
            .simultaneousGesture(
                DragGesture(minimumDistance: 24)
                    .onEnded { drag in
                        let onBar = drag.startLocation.y > height - barInset - WorkPage.progressStrip - 12
                        if !onBar, drag.startLocation.x < 28, drag.translation.width > 80, abs(drag.translation.height) < 80 {
                            Task { await model.back() }
                        }
                    }
            )
            .task(id: echo.id) { await center.gifts.refresh(workID: echo.id) }
            // Défilement automatique : une photo (ou un texte) reste le temps choisi, puis la suite ; une vidéo, jusqu'au
            // bout. Toucher l'écran met en pause jusqu'à l'œuvre suivante.
            .task(id: EchoAutoKey(work: echo.id, on: autoOn && isActive, paused: autoPaused)) {
                guard autoOn, isActive, !autoPaused, echo.work.media.kind != .video else { return }
                try? await Task.sleep(for: .seconds(Double(photoSeconds) * Double(min(echo.work.gallery.count, 3))))
                if !Task.isCancelled { await advance() }
            }
            .onChange(of: echo.id) { autoPaused = false }
            .onChange(of: model.id) {
                seen = []
                pending = []
            }
            .simultaneousGesture(TapGesture().onEnded { if autoOn { autoPaused.toggle() } })
            // Un don accepté ou une réponse publiée : l'œuvre affichée se recharge (sens des réponses, portefeuille).
            .onReceive(NotificationCenter.default.publisher(for: .dinizEchoChanged)) { _ in Task { await model.refreshCurrent() } }
            .fullScreenCover(isPresented: $isAnswering) {
                Group {
                    EchoReplyFlow(center: center, work: echo.work) { _ in Task { await model.refreshCurrent() } }
                }
                .dinizLayer(.work)
            }
            .sheet(isPresented: $showsMap) {
                Group {
                    EchoThreadMap(workID: echo.id, currentID: echo.id) { id in Task { await model.jump(to: id) } }
                        .environment(\.dinizEcho, center)
                        .presentationDetents([.medium, .large])
                        .presentationDragIndicator(.visible)
                }
                .dinizLayer(.transient)
            }
        }
    }
}

/// La pastille du plan, en haut d'une œuvre de l'infini : elle ouvre l'arborescence du fil (on y touche une œuvre pour y
/// aller).
struct EchoMapPill: View {
    let onMap: () -> Void

    var body: some View {
        Button(action: onMap) {
            Image(systemName: "point.3.connected.trianglepath.dotted")
                .font(.system(size: 14, weight: .semibold))
                .foregroundStyle(.white)
                .frame(width: 38, height: 38)
                .background(Circle().fill(.black.opacity(0.42)))
                .overlay(Circle().strokeBorder(.white.opacity(0.12), lineWidth: 1))
                .contentShape(Circle())
        }
        .buttonStyle(.plain)
        .accessibilityLabel("Plan du fil")
        .padding(.leading, 56)
        .padding(.top, 3)
        .frame(maxWidth: .infinity, alignment: .leading)
    }
}

/// Une œuvre de l'écho ouverte en plein écran (depuis un profil ou les échos enregistrés), dans sa chaîne.
public struct EchoViewer: View {
    private let startID: String
    @Environment(\.dinizEcho) private var center
    @Environment(\.dismiss) private var dismiss
    @Environment(\.dinizOpenProfile) private var openProfile
    @State private var model: EchoChainModel?
    @State private var failed = false

    public init(startID: String) {
        self.startID = startID
    }

    public var body: some View {
        ZStack(alignment: .top) {
            Color.black.ignoresSafeArea()
            if let model {
                // Le lecteur mesure les marges (barre d'état, barre d'accueil) ; l'œuvre, elle, occupe tout l'écran.
                GeometryReader { screen in
                    EchoChainView(model: model, isActive: true, barInset: screen.safeAreaInsets.bottom, topInset: screen.safeAreaInsets.top)
                        .ignoresSafeArea(edges: [.top, .bottom])
                }
                // iPad : l'œuvre sur une scène au format portrait, centrée sur le noir.
                .dinizTabletStage()
            } else if failed {
                DinizLoadFailure(String(localized: "Impossible d'ouvrir cette œuvre")) { Task { await load() } }
            } else {
                ProgressView().tint(.white).frame(maxWidth: .infinity, maxHeight: .infinity)
            }
            if let center { AuraUndoBanner(session: center.gifts).padding(.top, 64) }
        }
        .overlay(alignment: .topLeading) {
            // Revenir au profil d'un coup, même dix suites plus loin (le glissé, lui, remonte d'une œuvre à la fois).
            Button { dismiss() } label: {
                Image(systemName: "chevron.left")
                    .font(.system(size: 15, weight: .semibold))
                    .foregroundStyle(.white)
                    .frame(width: 38, height: 38)
                    .background(Circle().fill(.black.opacity(0.42)))
                    .frame(width: 44, height: 44)
                    .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .padding(.leading, 8)
            .accessibilityLabel("Revenir")
        }
        .preferredColorScheme(.dark)
        // Comme une œuvre ouverte depuis un profil : un glissé vers la droite la ferme. Dans un fil, le même glissé
        // remonte d'abord à l'œuvre d'avant ; au départ du fil (ou sans fil), il ferme.
        .shrinkToClose(canStart: { point in model?.closes(fromX: point.x) ?? true }) { dismiss() }
        // Un profil ouvert d'ici (l'artiste, qui a donné de l'aura) : l'œuvre se referme d'abord, sinon la page du compte
        // s'ouvrirait dessous, cachée (une collab, une mention, une œuvre partagée en message…).
        .environment(\.dinizOpenProfile, DinizProfileOpener { handle, face in
            dismiss()
            openProfile(handle, face: face)
        })
        .task { await load() }
    }

    private func load() async {
        guard let center else { return }
        failed = false
        if let echo = try? await center.work(startID) {
            model = EchoChainModel(start: echo, center: center)
        } else {
            failed = true
        }
    }
}
