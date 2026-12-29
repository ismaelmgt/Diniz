import SwiftUI
import DinizDomain

/// Œuvres en plein écran, comme dans le fil, à partir de celle touchée. Le bouton Aura ouvre le don (ou le vote).
public struct WorkViewer: View {
    private let works: [Work]
    private let onProgress: (String, Double) -> Void
    private let session: AuraGiftSession
    private let onClose: () -> Void
    private let onShow: (String?) -> Void
    private let watched: (String) -> Double
    private let why: String?
    /// Mon profil : sur mes œuvres sans fil, la carte « Continuer » en bas lance un fil dans Infinite.
    private let continuesMine: Bool
    /// Toucher le nom d'un artiste ouvre son profil ; `nil` : le nom ne réagit pas (on est déjà sur son profil).
    private let onCreator: ((String) -> Void)?
    /// Le bouton « Suivre » d'une œuvre ; `nil` : pas de bouton (jamais sur les miennes).
    private let follow: ((Work) -> FollowAction?)?
    @Environment(\.dinizEcho) private var echo
    @Environment(\.dinizOpenProfile) private var openProfile
    /// L'œuvre touchée : la visionneuse s'ouvre sur elle.
    private let startID: String?
    @State private var current: String?
    /// L'œuvre que je continue (l'atelier s'ouvre).
    @State private var continuing: Work?
    /// Un Infinite ouvert : celui d'une de mes œuvres, ou la suite que je viens de publier.
    @State private var thread: OpenedThread?

    private struct OpenedThread: Identifiable {
        let id: String
    }

    public init(
        works: [Work], startID: String?, session: AuraGiftSession,
        watched: @escaping (String) -> Double,
        why: String? = nil,
        continuesMine: Bool = false,
        onProgress: @escaping (String, Double) -> Void, onClose: @escaping () -> Void,
        onShow: @escaping (String?) -> Void = { _ in },
        onCreator: ((String) -> Void)? = nil,
        follow: ((Work) -> FollowAction?)? = nil
    ) {
        self.continuesMine = continuesMine
        self.onCreator = onCreator
        self.follow = follow
        self.works = works
        self.onProgress = onProgress
        self.session = session
        self.watched = watched
        self.why = why
        self.onClose = onClose
        self.onShow = onShow
        self.startID = startID
        _current = State(initialValue: startID)
    }

    public var body: some View {
        // La page occupe tout l'écran ; ses informations restent au-dessus de la barre d'accueil.
        GeometryReader { screen in
            content(bottom: max(screen.safeAreaInsets.bottom, DinizSpacing.lg), insets: screen.safeAreaInsets)
                .environment(\.dinizPageBottomInset, max(screen.safeAreaInsets.bottom, DinizSpacing.lg))
        }
        // iPad : l'œuvre sur une scène au format portrait, centrée sur le noir.
        .dinizTabletStage()
        // Un profil ouvert d'ici (qui a donné de l'aura, l'artiste d'une suite) : la visionneuse se referme d'abord, sinon
        // la page du compte s'ouvrirait dessous, cachée.
        .environment(\.dinizOpenProfile, DinizProfileOpener { handle, face in
            onClose()
            openProfile(handle, face: face)
        })
    }

    private func content(bottom: CGFloat, insets: EdgeInsets) -> some View {
        ZStack(alignment: .topTrailing) {
            ScrollViewReader { proxy in
            ScrollView(.vertical, showsIndicators: false) {
                LazyVStack(spacing: 0) {
                    ForEach(works) { work in
                        WorkPage(
                            work: work,
                            isActive: current == work.id,
                            mine: session.given(on: work.id),
                            why: why,
                            onProgress: { onProgress(work.id, $0) },
                            onGive: { session.stage(work: work, points: $0, watchedRatio: watched(work.id)) },
                            onFull: { session.remindFull($0) },
                            onCreator: creatorAction(work),
                            follow: isMine(work) ? nil : follow?(work)
                        )
                        // Mon œuvre, ouverte depuis mon profil : le texte monte au-dessus de la carte « Continuer » (sans
                        // fil) ou de la ligne de son Infinite ; la barre de lecture reste tout en bas, la carte et la ligne
                        // remontent au-dessus de sa bande de toucher.
                        .environment(\.dinizPageBarInset, barInset(work))
                        .environment(\.dinizPageProgressInset, barInset(work) > 0 ? 0 : nil)
                        .overlay(alignment: .bottom) {
                            if canContinue(work) {
                                EchoWallet(
                                    echo: EchoWork(work: work, mother: nil, replies: [], isSaved: false), canContinue: true,
                                    onMother: {}, onAnswer: { continuing = work }, onReply: { _ in }
                                )
                                .padding(.bottom, bottom + WorkPage.progressStrip + 3)
                            } else if hasThread(work) {
                                // Déjà continuée : sous l'aura, la ligne qui mène à son Infinite.
                                EchoThreadLine(workID: work.id) { thread = OpenedThread(id: work.id) }
                                    .padding(.bottom, bottom + WorkPage.progressStrip)
                            }
                        }
                        .containerRelativeFrame([.horizontal, .vertical])
                        .id(work.id)
                    }
                }
                .scrollTargetLayout()
            }
            .scrollTargetBehavior(.paging)
            .scrollPosition(id: $current)
            .ignoresSafeArea()
            // S'ouvrir sur l'œuvre touchée : la position du défilement n'est pas toujours appliquée à l'apparition (la
            // visionneuse montrerait la première œuvre de la liste), on l'y amène donc explicitement.
            .onAppear {
                guard let startID else { return }
                proxy.scrollTo(startID, anchor: .top)
                current = startID
            }
            }
            AuraUndoBanner(session: session)
                .frame(maxWidth: .infinity)
                .padding(.top, 64)
                // La page va d'un bord à l'autre ; la bannière, elle, reste à côté de la caméra de l'iPhone Duo fermé.
                .padding(.leading, insets.leading)
                .padding(.trailing, insets.trailing)
        }
        .background(Color.black)
        // La page occupe tout l'écran (sous la barre d'état et l'indicateur) avant d'être arrondie au glissé.
        .ignoresSafeArea()
        .shrinkToClose(canStart: { startsBack($0.x) }, onClose: onClose)
        .onChange(of: works.isEmpty, initial: true) { _, empty in if empty { onClose() } }
        .onAppear { onShow(current) }
        // Mon don sur l'œuvre affichée (les cinq crans), rechargé aussi après l'avoir repris depuis sa fiche.
        .task(id: current) { if let current { await session.refresh(workID: current) } }
        .onReceive(NotificationCenter.default.publisher(for: .dinizWorkChanged)) { note in
            if let id = note.object as? String { Task { await session.refresh(workID: id) } }
        }
        .onChange(of: current) { _, id in onShow(id) }
        .onDisappear { onShow(nil) }
        .fullScreenCover(item: $continuing) { work in
            Group {
            if let echo { EchoReplyFlow(center: echo, work: work) }
            }
            .dinizLayer(.work)
        }
        .fullScreenCover(item: $thread) { opened in
            Group {
            EchoViewer(startID: opened.id)
            }
            .dinizLayer(.reading)
        }
        // Ma suite vient d'être publiée : son Infinite s'ouvre, sur elle.
        .onReceive(NotificationCenter.default.publisher(for: .dinizEchoReplyPublished)) { note in
            guard continuesMine, let parent = note.object as? String, works.contains(where: { $0.id == parent }),
                  let content = note.userInfo?["content"] as? String, !content.isEmpty, continuing == nil else { return }
            thread = OpenedThread(id: content)
        }
    }

    /// La place laissée sous le texte de l'œuvre : la carte « Continuer », ou la ligne de son Infinite (le texte s'arrête
    /// alors juste au-dessus d'elle, à l'écart habituel entre ses lignes).
    private func barInset(_ work: Work) -> CGFloat {
        if canContinue(work) { return EchoWallet.height + WorkPage.progressStrip }
        if hasThread(work) { return WorkPage.progressStrip + EchoThreadLine.height + DinizSpacing.sm - DinizSpacing.lg }
        return 0
    }

    /// Ouvrir le profil de l'artiste : pas sur une participation encore anonyme (sans identifiant).
    private func creatorAction(_ work: Work) -> (() -> Void)? {
        guard let onCreator, !work.creatorHandle.isEmpty else { return nil }
        return { onCreator(work.creatorHandle) }
    }

    /// Une de mes œuvres (ou anonyme) : pas de bouton « Suivre ».
    private func isMine(_ work: Work) -> Bool {
        work.creatorHandle.isEmpty || work.creatorHandle == echo?.myHandle
    }

    /// Mon œuvre, ouverte depuis mon profil, qui a déjà son Infinite.
    private func hasThread(_ work: Work) -> Bool {
        guard continuesMine, let echo, let me = echo.myHandle else { return false }
        return work.creatorHandle == me && work.continued && work.battle == nil
    }

    /// Continuer cette œuvre : la mienne, ouverte depuis mon profil, sans fil encore, hors battle.
    private func canContinue(_ work: Work) -> Bool {
        guard continuesMine, let echo, let me = echo.myHandle else { return false }
        return work.creatorHandle == me && !work.continued && work.battle == nil
    }

    /// Le glissé ferme depuis n'importe où si l'œuvre n'a qu'un média ; avec un carrousel, depuis le bord gauche.
    private func startsBack(_ x: CGFloat) -> Bool {
        guard let work = works.first(where: { $0.id == current }) else { return true }
        return work.gallery.count <= 1 || x < 40
    }
}
