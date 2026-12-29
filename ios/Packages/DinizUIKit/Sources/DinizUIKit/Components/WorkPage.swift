import SwiftUI
import DinizDomain

/// Une œuvre en plein écran : le média occupe tout ; par-dessus, la colonne d'actions (l'Aura, Relayer, Partager,
/// Enregistrer, et « ••• » qui ouvre le panneau de tout ce qu'on peut faire de l'œuvre),
/// le créateur, le titre, l'aura + et − avec la tendance du jour, et la progression des vidéos.
/// Le fond prend la couleur dominante de l'œuvre (« la couleur vient des œuvres »).
public struct WorkPage: View {
    private let work: Work
    private let isActive: Bool
    private let onProgress: (Double) -> Void
    private let mine: MyWorkAura?
    private let why: String?
    private let onGive: (Int) -> Void
    private let onFull: (MyWorkAura) -> Void
    private let onCreator: (() -> Void)?
    private let follow: FollowAction?
    /// Dans l'infini : le panneau ne propose pas « Voir le fil dans Infinite », on y est déjà.
    private let isInInfinite: Bool
    /// Toucher l'œuvre fait autre chose que la pause (le vote d'un duel : revenir aux deux œuvres) ; la pause et le son
    /// passent alors sur la barre de lecture.
    private let tap: WorkPageTap?
    /// À l'écran mais en attente (cachée derrière une autre) : elle s'arrête là où elle en est, et reprend de là.
    private let isHeld: Bool
    /// Dans l'écho, une réponse : son sens envers sa mère, en petit écusson à côté du nom de son auteur.

    /// Position de lecture de la vidéo affichée (0 à 1) : elle revient à 0 à chaque tour de la boucle.
    @State private var position = 0.0
    /// Le doigt sur la barre de lecture : l'instant montré (0 à 1) ; et la durée de la vidéo, pour l'afficher.
    @State private var scrub: Double?
    @State private var videoDuration = 0.0
    @State private var isWhyPresented = false
    @State private var isInfoPresented = false
    @State private var isTextExpanded = false
    /// « Voir la naissance » : la Genèse de l'œuvre, en plein écran.
    @State private var isWatchingGenesis = false
    @Environment(\.dinizGenesis) private var genesis
    /// La description de l'image, ouverte depuis la pastille ALT (Paramètres › Décrire les images).
    @State private var isAltShown = false
    @AppStorage(DinizPreferences.showDescriptionsKey) private var showsDescriptions = false
    @State private var page = 0
    /// Une œuvre sensible : floutée derrière son avertissement tant qu'on n'a pas choisi de la voir.
    @State private var isRevealed = false
    @State private var isPaused = false
    @State private var isFast = false
    /// Commandes du centre (le son, et la pause d'une vidéo) : montrées au toucher, effacées après deux secondes.
    @State private var controlsVisible = false
    @State private var hideControls: Task<Void, Never>?
    /// Le son coupé s'applique à toutes les vidéos, et reste coupé d'une session à l'autre.
    @AppStorage("diniz.video.muted") private var isMuted = false
    @AppStorage(DinizPreferences.autoplayKey) private var autoplay = DinizAutoplay.always
    @Environment(\.workInfo) private var workInfo
    /// Le glissé qui ferme la page : tant qu'il dure, les touchers de la page ne font rien.
    @Environment(\.dinizPageDragGuard) private var dragGuard
    @Environment(\.dinizSaves) private var saves
    @Environment(\.dinizRelays) private var relays
    @Environment(\.dinizWorkShare) private var workShare
    @Environment(\.dinizMyHandle) private var myHandle
    @State private var isSharing = false
    @Environment(\.dinizEcho) private var echo
    @Environment(\.dinizOpenProfile) private var openProfile
    @State private var isSavePanelPresented = false
    @State private var isReplying = false
    @State private var isBarePresented = false
    @State private var isContinuing = false
    /// Ce que le panneau a demandé d'ouvrir une fois refermé (ranger dans une collection, le fil, l'œuvre seule).
    @State private var followUp: PanelFollowUp?
    /// La page du son ouverte depuis le cachet.
    @State private var soundPage: SoundPageRef?
    /// Marge du bas de l'écran (barre d'accueil) quand la page est en plein écran, sans barre d'onglets.
    @Environment(\.dinizPageBottomInset) private var bottomInset
    /// Hauteur de la barre d'onglets posée sur la page (fil Général, qui passe dessous).
    @Environment(\.dinizPageBarInset) private var barInset
    /// Hauteur sous la barre de lecture d'une vidéo, quand elle diffère de celle du texte (l'infini : le texte monte
    /// au-dessus du portefeuille, la barre reste tout en bas, comme dans le fil).
    @Environment(\.dinizPageProgressInset) private var progressInset

    /// - Parameters:
    ///   - why: pourquoi l'œuvre est proposée (exigence DSA) ; `nil` masque le bouton.
    ///   - onCreator: ouvre le profil du créateur ; `nil` quand l'œuvre est anonyme ou que le profil n'est pas accessible.
    /// - Parameter follow: bouton « Suivre » du fil ; `nil` ailleurs (atelier, battle, salon : l'abonnement est au profil).
    /// - Parameter isInInfinite: la page est dans l'infini, où le portefeuille mène d'une œuvre à l'autre : tout y
    ///   est comme dans le fil, sauf le signe ∞.
    /// - Parameter tap: ce que fait un toucher sur l'œuvre, à la place de la pause.
    /// - Parameter isHeld: en attente : la lecture s'arrête sans revenir au début.
    public init(
        work: Work, isActive: Bool, mine: MyWorkAura?, why: String? = nil,
        onProgress: @escaping (Double) -> Void, onGive: @escaping (Int) -> Void,
        onFull: @escaping (MyWorkAura) -> Void = { _ in }, onCreator: (() -> Void)? = nil,
        follow: FollowAction? = nil, isInInfinite: Bool = false, tap: WorkPageTap? = nil, isHeld: Bool = false
    ) {
        self.tap = tap
        self.isHeld = isHeld
        self.work = work
        self.isActive = isActive
        self.onProgress = onProgress
        self.mine = mine
        self.why = why
        self.onGive = onGive
        self.onFull = onFull
        self.onCreator = onCreator
        self.follow = follow
        self.isInInfinite = isInInfinite
    }

    public var body: some View {
        // La page d'une œuvre garde sa disposition dans toutes les langues : la colonne d'aura à droite, sous le pouce.
        workPage.dinizFixedLayout()
    }

    /// La pastille ALT d'une image décrite : la toucher affiche la description, la retoucher la referme.
    private var altBadge: some View {
        VStack(alignment: .trailing, spacing: DinizSpacing.sm) {
            Text(verbatim: "ALT")
                .font(DinizFont.interface(DinizFontSize.label, weight: .bold))
                .dinizTracking(1)
                .foregroundStyle(.white)
                .padding(.horizontal, 8)
                .padding(.vertical, 4)
                .background(Capsule().fill(.black.opacity(isAltShown ? 0.8 : 0.55)))
                .frame(minWidth: 44, minHeight: 44)
                .contentShape(Rectangle())
                .onTapGesture { withAnimation(.easeOut(duration: 0.2)) { isAltShown.toggle() } }
                .accessibilityLabel(String(localized: "Description de l'image"))
                .accessibilityAddTraits(.isButton)
            if isAltShown {
                Text(work.altText)
                    .font(DinizFont.interface(DinizFontSize.body))
                    .foregroundStyle(.white)
                    .fixedSize(horizontal: false, vertical: true)
                    .padding(DinizSpacing.md)
                    .frame(maxWidth: 300, alignment: .leading)
                    .background(RoundedRectangle(cornerRadius: DinizRadius.md).fill(.black.opacity(0.8)))
                    .onTapGesture { withAnimation(.easeOut(duration: 0.2)) { isAltShown = false } }
                    .transition(.opacity)
            }
        }
        .padding(.top, 104)
        .padding(.trailing, 12)
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topTrailing)
    }

    @ViewBuilder
    private var workPage: some View {
        ZStack(alignment: .bottomLeading) {
            // Une page de texte occupe tout l'écran, sur son papier ; une image se détache sur sa couleur dominante.
            if let paper = (work.pages.indices.contains(page) ? work.pages[page] : work.page)?.paper { Color(dinizHex: paper) } else { Color(dinizHexString: current.dominantColorHex) ?? Color.black }
            // Son posé sur la publication : il joue en boucle tant qu'elle est à l'écran.
            if let sound = work.soundURL {
                if work.habillage != nil {
                    // Un morceau : la barre de lecture le suit, et l'on y va où l'on veut (le début, une minute…).
                    PublicationSoundPlayer(
                        url: sound, isActive: plays, isMuted: isMuted, isPaused: halted, rate: isFast ? 2 : 1,
                        scrub: plays ? scrub : nil,
                        onPosition: { new in
                            guard scrub == nil else { return }
                            if new >= position {
                                withAnimation(.linear(duration: 0.25)) { position = new }
                            } else {
                                var jump = Transaction()
                                jump.disablesAnimations = true
                                withTransaction(jump) { position = new }
                            }
                        },
                        onDuration: { videoDuration = $0 }
                    )
                } else {
                    PublicationSoundPlayer(url: sound, isActive: plays && !isHeld, isMuted: isMuted)
                }
            }
            if work.pages.count > 1 {
                // Un texte en plusieurs pages : il se lit comme un carrousel, page après page. Chaque page a la taille
                // exacte de l'œuvre, pour que son texte commence au même endroit qu'une page seule.
                GeometryReader { geo in
                ScrollView(.horizontal, showsIndicators: false) {
                    HStack(spacing: 0) {
                        ForEach(work.pages.indices, id: \.self) { index in
                            textPage(work.pages[index])
                                .frame(width: geo.size.width, height: geo.size.height)
                                // Comme les photos d'un carrousel : chaque page répond elle-même au toucher.
                                .contentShape(Rectangle())
                                .onTapGesture(perform: tapped { tap?.perform() })
                                .id(index)
                        }
                    }
                    .scrollTargetLayout()
                }
                .scrollTargetBehavior(.paging)
                .scrollPosition(id: pageBinding)
                .scrollBounceBehavior(.basedOnSize)
                }
                .blur(radius: isVeiled ? 48 : 0)
            } else if let page = work.page {
                textPage(page).blur(radius: isVeiled ? 48 : 0)
            } else if let habillage = work.habillage {
                // Un morceau seul : l'app dessine son habillage ; le disque tourne pendant l'écoute.
                RadialGradient(colors: [.white.opacity(0.08), .clear], center: UnitPoint(x: 0.5, y: 0.35), startRadius: 0, endRadius: 420)
                    .allowsHitTesting(false)
                // À gauche de la colonne d'actions, comme sur la planche : jamais dessous.
                HabillageView(habillage: habillage, coverURL: work.media.shownURL, title: work.title, isPlaying: plays && !halted)
                    .padding(.leading, 18)
                    .padding(.trailing, 96)
                    .padding(.bottom, 170)
                    .frame(maxWidth: .infinity, maxHeight: .infinity)
                    .blur(radius: isVeiled ? 48 : 0)
            } else {
                // Le média remplit la page sans jamais l'agrandir : sa taille vient du cadre, pas de l'image.
                Color.clear
                    .overlay { gallery }
                    .blur(radius: isVeiled ? 48 : 0)
                    .clipped()
            }
            if let tap, work.gallery.count <= 1, work.pages.count <= 1 {
                // Toucher n'importe où sur l'œuvre (hors commandes) : l'action demandée. Un carrousel garde son glissé,
                // ses photos répondent elles-mêmes au toucher.
                Color.clear
                    .contentShape(Rectangle())
                    .onTapGesture(perform: tapped(tap.perform))
            }
            // Voiles haut et bas : la lisibilité des onglets et des informations, quelle que soit l'œuvre. Sur une page de
            // texte, plus courts : ils ne couvrent pas ce qui est écrit.
            LinearGradient(
                stops: work.page == nil ? [
                    .init(color: .black.opacity(0.45), location: 0),
                    .init(color: .clear, location: 0.18),
                    .init(color: .clear, location: 0.5),
                    .init(color: .black.opacity(0.75), location: 1),
                ] : [
                    // Sur un papier clair, les onglets blancs ont besoin d'un voile un peu plus franc.
                    .init(color: .black.opacity(work.page?.isLightPaper == true ? 0.42 : 0.3), location: 0),
                    .init(color: .clear, location: 0.13),
                    .init(color: .clear, location: 0.74),
                    .init(color: .black.opacity(0.7), location: 1),
                ],
                startPoint: .top,
                endPoint: .bottom
            )
            .allowsHitTesting(false)
            // Une vidéo, ou un morceau : les mêmes commandes (toucher : pause et muet ; appui long à gauche : ×2).
            if isVeiled {
                veil
            } else if current.kind == .video || (work.habillage != nil && work.soundURL != nil) {
                videoControls
            } else if work.soundURL != nil, controlsVisible {
                // Photo avec un son : le haut-parleur au centre, le temps de couper ou remettre le son.
                centerControls(isVideo: false)
                    .frame(maxWidth: .infinity, maxHeight: .infinity)
            }
            if showsDescriptions, work.page == nil, !work.altText.isEmpty, !isVeiled {
                altBadge
            }
            if isTextExpanded {
                // Un voile léger derrière le texte déroulé ; toucher l'œuvre le replie.
                LinearGradient(
                    stops: [
                        .init(color: .clear, location: 0.25),
                        .init(color: .black.opacity(0.55), location: 0.55),
                        .init(color: .black.opacity(0.8), location: 1),
                    ],
                    startPoint: .top,
                    endPoint: .bottom
                )
                    .contentShape(Rectangle())
                    .onTapGesture(perform: tapped { isTextExpanded = false })
            }
            // Nom, texte et aura : calés tout en bas, juste au-dessus des onglets.
            VStack(alignment: .leading, spacing: DinizSpacing.sm) {
                information
            }
            .padding(.leading, DinizSpacing.xl)
            .padding(.trailing, 76)
            .padding(.bottom, DinizSpacing.lg + bottomInset + barInset + transportLift)
            // Colonne d'actions : à sa place habituelle, à droite.
            actions
                .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .bottomTrailing)
                .padding(.trailing, DinizSpacing.xl)
                .padding(.bottom, 100 + bottomInset + barInset + transportLift)
            if marksCount > 1 { carouselMarks }
            // Progression de la vidéo ou du morceau : d'un bord à l'autre de l'écran, tout en bas (au-dessus des onglets
            // dans le fil).
            if current.kind == .video || (work.habillage != nil && work.soundURL != nil) {
                // Au-dessus de la barre d'accueil quand l'œuvre est en plein écran (visionneuse).
                Group {
                        if tap != nil { transport(withBar: true) } else { progressBar }
                    }
                    .padding(.bottom, (progressInset ?? barInset) + bottomInset)
                    .frame(maxHeight: .infinity, alignment: .bottom)
                } else if tap != nil, work.soundURL != nil {
                    // Une photo avec un son : le son se coupe en bas, le toucher étant pris.
                    transport(withBar: false)
                        .padding(.bottom, (progressInset ?? barInset) + bottomInset)
                        .frame(maxHeight: .infinity, alignment: .bottom)
                }
            }
            .clipped()
            .animation(.easeOut(duration: 0.2), value: isTextExpanded)
            .onAppear {
                if work.media.kind == .image { onProgress(1) }
            }
            .sheet(isPresented: $isInfoPresented, onDismiss: runFollowUp) {
                Group {
                if let workInfo { workInfo.make(work, panelContext) }
            }
            .dinizLayer(.transient)
        }
        .sheet(isPresented: $isWhyPresented) {
            Group {
                DinizConfirmSheet(
                    title: String(localized: "Pourquoi cette œuvre ?"), lines: [("sparkles", why ?? "")],
                    action: String(localized: "Compris"), showsCancel: false
                )
            }
            .dinizLayer(.transient)
        }
    }

    private var information: some View {
        VStack(alignment: .leading, spacing: DinizSpacing.sm) {
            if let tag = work.battle {
                BattleBanner(tag: tag)
            }
            // Pour toi : quelqu'un que je suis l'a relayée, ou lui a donné de l'aura.
            if let shared = work.sharedBy {
                SharedByLine(shared: shared, onOpen: tapped { openProfile(shared.person.handle) })
            }
            creator
            // Le texte de la publication, dans la typo des titres, à leur place : replié sur 2 lignes,
            // il se déroule sur place (vers le haut) et défile s'il est long.
            if work.title.isEmpty {
                EmptyView()
            } else if isTextExpanded {
                // Le texte entier s'il tient en 6 lignes environ ; sinon il défile sur place, sans monter plus haut.
                ViewThatFits(in: .vertical) {
                    fullText
                    ScrollView { fullText }
                }
                .frame(maxHeight: 170)
                // Toucher le texte déplié le referme, comme il l'a ouvert.
                .contentShape(Rectangle())
                .onTapGesture(perform: tapped { withAnimation(.snappy(duration: 0.2)) { isTextExpanded = false } })
                .accessibilityAddTraits(.isButton)
                .accessibilityHint("Replie le texte")
                Button("moins", action: tapped { withAnimation(.snappy(duration: 0.2)) { isTextExpanded = false } })
                    .font(DinizFont.interface(DinizFontSize.body, weight: .semibold))
                    .opacity(0.8)
                    .buttonStyle(.plain)
            } else {
                Button(action: tapped { withAnimation(.snappy(duration: 0.2)) { isTextExpanded = true } }) {
                    VStack(alignment: .leading, spacing: 2) {
                        Text(work.title)
                            .font(DinizFont.oeuvre(DinizFontSize.workTitle))
                            .shadow(color: .black.opacity(0.6), radius: 3)
                            .lineLimit(2)
                            .multilineTextAlignment(DinizLanguage.readingAlignment(of: work.title))
                        if isLong {
                            Text("plus")
                                .font(DinizFont.interface(DinizFontSize.body, weight: .semibold))
                                .opacity(0.8)
                        }
                    }
                }
                .buttonStyle(.plain)
                // Un texte court n'a rien à déplier. Pas de `.disabled` : iOS l'afficherait à moitié transparent.
                .allowsHitTesting(isLong)
                .accessibilityRemoveTraits(isLong ? [] : .isButton)
                .accessibilityHint(isLong ? "Affiche tout le texte" : "")
            }
            // Un remix : l'œuvre d'origine et son artiste, toujours crédités.
            if let origin = work.remixOf {
                RemixCreditPill(origin: origin, onOpen: tapped { openProfile(origin.handle) })
            }
            // Sa naissance, quand l'œuvre a des stories : celles publiées pendant qu'elle se créait.
            if work.genesisFragments > 0, genesis != nil {
                Button(action: tapped { isWatchingGenesis = true }) {
                    Label {
                        Text(birthLine).lineLimit(1)
                    } icon: {
                        Image(systemName: "circle.dashed")
                    }
                    .font(DinizFont.interface(DinizFontSize.caption))
                    .opacity(0.9)
                }
                .buttonStyle(.plain)
                .fullScreenCover(isPresented: $isWatchingGenesis) {
                    if let genesis {
                        GenesisViewer(
                            center: genesis,
                            source: .work(
                                id: work.id,
                                creator: Person(handle: work.creatorHandle, displayName: work.creatorName, avatarURL: work.creatorAvatarURL)
                            ),
                            onClose: { isWatchingGenesis = false }
                        )
                        .dinizLayer(.reading)
                    }
                }
            }
            // La musique de la bibliothèque libre : son crédit, toujours affiché (titre, auteur, licence).
            if !work.musicCredits.isEmpty {
                Label {
                    Text(work.musicCredits.joined(separator: " · ")).lineLimit(1)
                } icon: {
                    Image(systemName: "music.note")
                }
                .font(DinizFont.interface(DinizFontSize.caption, weight: .medium))
                .foregroundStyle(.white.opacity(0.9))
                .shadow(color: .black.opacity(0.6), radius: 3)
                .accessibilityLabel("Musique : \(work.musicCredits.joined(separator: ", "))")
            }
            // Le cachet du son à quelqu'un : le toucher ouvre la page du son (l'écouter, l'utiliser). Plusieurs sons :
            // le premier, « + N », et le toucher les montre tous.
            if let stamp = work.soundStamp {
                let others = work.soundStamps.count - 1
                Button(action: tapped { soundPage = SoundPageRef(id: stamp.id, stamps: work.soundStamps) }) {
                    Label {
                        HStack(spacing: 6) {
                            Text(stamp.label).lineLimit(1)
                            if others > 0 { Text("+ \(others)").foregroundStyle(.white.opacity(0.75)) }
                        }
                    } icon: {
                        // La petite pochette du son d'origine.
                        if let cover = stamp.coverURL {
                            AsyncImage(url: cover) { phase in
                                if let image = phase.image { image.resizable().scaledToFill() } else { Color.white.opacity(0.2) }
                            }
                            .frame(width: 18, height: 18)
                            .clipShape(RoundedRectangle(cornerRadius: 3))
                        } else {
                            Image(systemName: "music.note")
                        }
                    }
                    .font(DinizFont.interface(DinizFontSize.caption, weight: .semibold))
                    .foregroundStyle(.white)
                    .padding(.horizontal, 10)
                    .frame(height: 28)
                    .background(Capsule().fill(.black.opacity(0.35)))
                    .frame(minHeight: 44)
                    .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .accessibilityLabel(others > 0 ? "Sons : \(work.soundStamps.map(\.label).joined(separator: ", "))" : "Son : \(stamp.label)")
                .accessibilityHint(others > 0 ? String(localized: "Montre les sons de cette œuvre") : String(localized: "Ouvre la page du son"))
            }
            aura
        }
        .foregroundStyle(.white)
    }

    @ViewBuilder
    private var creator: some View {
        HStack(spacing: DinizSpacing.md) {
            identity
            if let follow {
                FollowButton(isFollowing: follow.isFollowing, isRequested: follow.isRequested, action: tapped(follow.onToggle))
            }
        }
    }

    @ViewBuilder
    private var identity: some View {
        let row = HStack(spacing: DinizSpacing.md) {
            DinizAvatar(url: work.creatorAvatarURL, name: work.creatorName, size: 36, onMedia: true)
            Text(work.creatorName)
                .font(DinizFont.interface(DinizFontSize.bodyLarge, weight: .semibold))
                .lineLimit(1)
        }
        if let onCreator {
            Button(action: tapped(onCreator)) { row }
                .buttonStyle(.plain)
                .accessibilityHint("Ouvre le profil")
        } else {
            row
        }
    }

    private var aura: some View {
        HStack(alignment: .firstTextBaseline, spacing: DinizSpacing.md) {
            Text("+ \(work.aura.plus)")
                .font(DinizFont.interface(DinizFontSize.title, weight: .bold))
            Text("− \(work.aura.minus)")
                .font(DinizFont.interface(DinizFontSize.bodyLarge))
                .opacity(0.85)
            if let today = work.aura.todayPercent, today != 0 {
                Text("\(today > 0 ? "▲" : "▼") \(abs(today).formatted(.number.precision(.fractionLength(0)))) % aujourd'hui")
                    .font(DinizFont.interface(DinizFontSize.body, weight: .medium))
                    .foregroundStyle(DinizPalette.auraTextOnMedia)
            }
            if work.aura.contested {
                Text("CONTESTÉ")
                    .font(DinizFont.interface(DinizFontSize.label, weight: .medium))
                    .dinizTracking(1)
                    .padding(.horizontal, DinizSpacing.sm)
                    .padding(.vertical, 3)
                    .overlay(Rectangle().strokeBorder(.white.opacity(0.8), lineWidth: 1))
            }
        }
        .accessibilityElement(children: .combine)
    }

    private var actions: some View {
        VStack(spacing: DinizSpacing.md) {
            AuraGestureButton(mine: mine, onCommit: onGive, onFull: onFull)
            regularActions
        }
        .sheet(isPresented: $isSharing) {
            Group {
                workShare?.sheet(for: DinizSharedWork(
                    id: work.id, title: work.page?.heading ?? work.title, creatorHandle: work.creatorHandle,
                    imageURL: work.media.kind == .video ? work.media.posterURL : work.media.url, link: work.media.url
                )) { isSharing = false }
                    .presentationDetents([.medium, .large])
            }
            .dinizLayer(.transient)
        }
        .sheet(isPresented: $isSavePanelPresented) {
            Group {
                if let saves { SavePanel(center: saves, work: work) }
            }
            .dinizLayer(.transient)
        }
        .fullScreenCover(isPresented: $isReplying) {
            Group { EchoViewer(startID: work.id)
            }
            .dinizLayer(.work)
        }
        .sheet(item: $soundPage) { ref in
            Group {
            Group {
                    if ref.stamps.count > 1 { SoundStampsScreen(stamps: ref.stamps) } else { SoundScreen(soundID: ref.id) }
                }
                .presentationDetents([.large])
                .presentationDragIndicator(.visible)
            }
            .dinizLayer(.transient)
        }
        .fullScreenCover(isPresented: $isBarePresented) {
            Group { WorkBareViewer(work: work) { isBarePresented = false }
            }
            .dinizLayer(.reading)
        }
        .fullScreenCover(isPresented: $isContinuing) {
            Group {
                if let echo { EchoReplyFlow(center: echo, work: work) }
            }
            .dinizLayer(.work)
        }
    }

    /// Ce que la page confie au panneau « ••• ».
    private var panelContext: WorkPanelContext {
        WorkPanelContext(
            why: why,
            follow: follow,
            // L'infini : seulement une œuvre qui a déjà un fil, hors de l'infini, jamais une participation de battle.
            openThread: echo != nil && !isInInfinite && work.battle == nil && work.continued ? { followUp = .thread } : nil,
            // Continuer : une nouvelle suite de l'œuvre (seul l'artiste continue ; jamais une participation de battle).
            continueWork: echo != nil && work.battle == nil ? { followUp = .continueWork } : nil,
            showBare: { followUp = .bare },
            openProfile: { followUp = .profile($0) }
        )
    }

    private func runFollowUp() {
        switch followUp {
        case .thread: isReplying = true
        case .bare: isBarePresented = true
        case .continueWork: isContinuing = true
        case .profile(let handle): openProfile(handle)
        case nil: break
        }
        followUp = nil
    }

    /// Mon œuvre : ni relais ni enregistrement (elle va déjà à mes abonnés, elle est sur mon profil).
    private var isMine: Bool { !myHandle.isEmpty && work.creatorHandle == myHandle }

    /// Sous l'Aura : Relayer (l'œuvre d'un autre), Partager, Enregistrer, puis « ••• » qui ouvre le panneau.
    private var regularActions: some View {
        VStack(spacing: DinizSpacing.md) {
            if let relays, !isMine, !work.creatorHandle.isEmpty, work.battle == nil {
                let relayed = relays.isRelayed(work.id)
                Button(action: tapped { Task { await relays.toggle(work.id) } }) {
                    ActionCircle(systemImage: "arrow.2.squarepath", isOn: relayed)
                }
                .buttonStyle(.plain)
                .accessibilityLabel(relayed ? "Ne plus relayer" : "Relayer à mes abonnés")
                .sensoryFeedback(.selection, trigger: relayed)
            }
            shareButton
            if let saves, !isMine {
                let saved = saves.isSaved(work.id)
                Button(action: tapped {
                    if saved {
                        Task { await saves.unsave(work.id) }
                    } else {
                        // Enregistrée : le panneau propose de la ranger dans une collection.
                        Task { await saves.save(work.id) }
                        isSavePanelPresented = true
                    }
                }) {
                    ActionCircle(systemImage: saved ? "bookmark.fill" : "bookmark", isOn: saved)
                }
                .buttonStyle(.plain)
                .accessibilityLabel(saved ? "Retirer des enregistrements" : "Enregistrer")
            }
            moreButton
        }
    }

    /// Partager : la feuille « Envoyer à… » de la messagerie (le lien vers d'autres apps, s'il n'y en a pas).
    @ViewBuilder
    private var shareButton: some View {
        if workShare != nil {
            Button(action: tapped { isSharing = true }) { ActionCircle(systemImage: "paperplane") }
                .buttonStyle(.plain)
                .accessibilityLabel("Partager")
        } else {
            ShareLink(item: work.media.url, message: Text("\(work.creatorName) sur Diniz")) {
                ActionCircle(systemImage: "paperplane")
            }
            .accessibilityLabel("Partager")
        }
    }

    @ViewBuilder
    private var moreButton: some View {
        if workInfo != nil {
            Button(action: tapped { isInfoPresented = true }) { ActionCircle(systemImage: "ellipsis") }
                .buttonStyle(.plain)
                .accessibilityLabel("Plus d'actions")
        } else if why != nil {
            Button(action: tapped { isWhyPresented = true }) { ActionCircle(systemImage: "ellipsis") }
                .buttonStyle(.plain)
                .accessibilityLabel("Pourquoi cette œuvre")
        }
    }

    /// La hauteur de la bande où l'on touche la barre de lecture (au-dessus de son trait).
    static let progressStrip: CGFloat = 26

    /// La barre de lecture : on la touche ou on la fait glisser pour aller à un instant (la vidéo s'arrête sous le
    /// doigt et reprend au lâcher) ; elle s'épaissit et montre le temps pendant le geste.
    private var progressBar: some View {
        GeometryReader { geometry in
            let shown = min(max(scrub ?? position, 0), 1)
            let thick: CGFloat = scrub == nil ? 2 : 5
            ZStack(alignment: .bottomLeading) {
                Rectangle().fill(.white.opacity(0.25)).frame(height: thick)
                Rectangle().fill(.white).frame(width: geometry.size.width * shown, height: thick)
                if scrub != nil {
                    Circle().fill(.white).frame(width: 14, height: 14)
                        .offset(x: geometry.size.width * shown - 7, y: 4.5)
                }
            }
            .frame(maxHeight: .infinity, alignment: .bottom)
            .contentShape(Rectangle())
            .gesture(
                DragGesture(minimumDistance: 0)
                    .onChanged { value in
                        if scrub == nil { showControls() }
                        scrub = min(max(value.location.x / max(geometry.size.width, 1), 0), 1)
                    }
                    .onEnded { _ in
                        if let scrub { position = scrub }
                        scrub = nil
                    }
            )
            .overlay(alignment: .topLeading) {
                if scrub != nil, videoDuration > 0 {
                    Text("\(clock(shown * videoDuration)) / \(clock(videoDuration))")
                        .font(DinizFont.interface(DinizFontSize.body, weight: .semibold))
                        .monospacedDigit()
                        .foregroundStyle(.white)
                        .shadow(color: .black.opacity(0.6), radius: 3)
                        .frame(width: geometry.size.width)
                        .offset(y: -34)
                }
            }
        }
        .frame(height: Self.progressStrip)
        .accessibilityElement()
        .accessibilityLabel(work.habillage != nil ? "Lecture du morceau" : "Lecture de la vidéo")
        .accessibilityValue(videoDuration > 0 ? "\(clock(position * videoDuration)) sur \(clock(videoDuration))" : "\(Int(position * 100)) %")
        .accessibilityAdjustableAction { direction in
            let step = videoDuration > 0 ? 5 / videoDuration : 0.1
            restart(at: min(max(position + (direction == .increment ? step : -step), 0), 1))
        }
    }

    private func clock(_ seconds: Double) -> String {
        let value = Int(max(seconds, 0).rounded(.down))
        return "\(value / 60):" + String(format: "%02d", value % 60)
    }

    /// Aller à un instant (0 : revenir au début) puis reprendre.
    private func restart(at fraction: Double = 0) {
        scrub = fraction
        position = fraction
        Task { @MainActor in
            try? await Task.sleep(for: .milliseconds(120))
            scrub = nil
        }
    }

    private var fullText: some View {
        Text(work.title)
            .font(DinizFont.oeuvre(DinizFontSize.workTitle))
            .shadow(color: .black.opacity(0.6), radius: 3)
            .frame(maxWidth: .infinity, alignment: .leading)
            .fixedSize(horizontal: false, vertical: true)
            .dinizParagraph(work.title)
            // Pas de sélection du texte : elle fait attendre chaque toucher (le temps d'écarter un double toucher).
            // Copier reste possible par un appui long.
            .contextMenu {
                Button("Copier le texte", systemImage: "doc.on.doc") { UIPasteboard.general.string = work.title }
            }
    }

    /// Largeur de la bande, tout à gauche, où un appui maintenu lit la vidéo en ×2.
    private static let fastStripWidth: CGFloat = 56

    /// Un toucher met en pause ou relance, et montre au centre la petite pause avec le son juste au-dessus ;
    /// pendant la lecture, ils s'effacent presque aussitôt. Maintenir le doigt tout à gauche lit en ×2.
    private var videoControls: some View {
        ZStack {
            ZStack(alignment: .leading) {
                Color.clear
                    .contentShape(Rectangle())
                    .onTapGesture(perform: tapped(touch))
                // Bande étroite tout à gauche : l'appui maintenu y lit en ×2 ; ailleurs, il ne change rien.
                Color.clear
                    .contentShape(Rectangle())
                    .frame(width: Self.fastStripWidth)
                    .onTapGesture(perform: tapped(touch))
                    .onLongPressGesture(minimumDuration: 0.25, maximumDistance: 40) {
                        isFast = true
                    } onPressingChanged: { pressing in
                        if !pressing { isFast = false }
                    }
            }
            .padding(.top, 96)
            .padding(.bottom, 220 + barInset)
            // Le toucher pris ailleurs (vote d'un duel) : la pause et le son ne sont qu'en bas, jamais en double au centre.
            if tap == nil, controlsVisible || isPaused { centerControls(isVideo: true) }
            if isFast {
                VStack {
                    Label("2×", systemImage: "forward.fill")
                        .font(DinizFont.interface(DinizFontSize.body, weight: .semibold))
                        .foregroundStyle(.white)
                        .padding(.horizontal, DinizSpacing.md)
                        .padding(.vertical, DinizSpacing.xs)
                        .background(Capsule().fill(.black.opacity(0.45)))
                        .padding(.top, 104)
                    Spacer()
                }
                .allowsHitTesting(false)
            }
        }
        .onChange(of: isActive, initial: true) { _, active in
            // Lecture automatique selon le réglage (toujours, Wi‑Fi, jamais) : sinon la vidéo attend un toucher.
            isPaused = active ? !autoplay.allowsNow : false
            if !active {
                isFast = false
                hideControls?.cancel()
                controlsVisible = false
            }
        }
        .accessibilityElement()
        .accessibilityLabel(work.habillage != nil ? (isPaused ? String(localized: "Morceau en pause") : String(localized: "Morceau")) : (isPaused ? String(localized: "Vidéo en pause") : String(localized: "Vidéo")))
        .accessibilityAddTraits(.isButton)
        .accessibilityAction { togglePause() }
        .accessibilityAction(named: isMuted ? "Remettre le son" : "Couper le son") { isMuted.toggle() }
        .accessibilityAction(named: "Revenir au début") { restart() }
        .accessibilityActions {
            if let tap { Button(tap.label, action: tap.perform) }
        }
    }

    /// Au centre : le son, et pour une vidéo la petite pause (ou la lecture) juste en dessous.
    private func centerControls(isVideo: Bool) -> some View {
        VStack(spacing: DinizSpacing.md) {
            Button(action: tapped {
                isMuted.toggle()
                showControls()
            }) {
                Image(systemName: isMuted ? "speaker.slash.fill" : "speaker.wave.2.fill")
                    .font(.system(size: 17, weight: .semibold))
                    .foregroundStyle(.white)
                    .frame(width: 44, height: 44)
                    .background(Circle().fill(.black.opacity(0.45)))
            }
            .buttonStyle(.plain)
            .accessibilityLabel(isMuted ? "Remettre le son" : "Couper le son")
            if isVideo {
                Button(action: tapped(togglePause)) {
                    Image(systemName: isPaused ? "play.fill" : "pause.fill")
                        .font(.system(size: 24, weight: .semibold))
                        .foregroundStyle(.white)
                        .frame(width: 64, height: 64)
                        .background(Circle().fill(.black.opacity(0.45)))
                }
                .buttonStyle(.plain)
                .accessibilityLabel(isPaused ? "Lire" : "Mettre en pause")
            }
        }
        .transition(.opacity)
    }

    private func togglePause() {
        isPaused.toggle()
        showControls()
    }

    /// Une action de toucher, ignorée si le toucher était le glissé qui ferme la page.
    private func tapped(_ action: @escaping () -> Void) -> () -> Void {
        dragGuard?.guarded(action) ?? action
    }

    /// Un toucher sur l'œuvre : la pause, ou l'action demandée à sa place.
    private func touch() {
        if let tap { tap.perform() } else { togglePause() }
    }

    /// Arrêtée : mise en pause, ou en attente derrière une autre œuvre.
    private var halted: Bool { isPaused || isHeld }

    /// Le texte et la colonne d'actions montent au-dessus des commandes du bas, quand elles sont là.
    private var transportLift: CGFloat {
        guard tap != nil else { return 0 }
        return current.kind == .video || work.soundURL != nil ? 30 : 0
    }

    /// Le toucher étant pris (le vote d'un duel) : la pause à gauche de la barre de lecture, le son à droite.
    private func transport(withBar: Bool) -> some View {
        HStack(alignment: .bottom, spacing: DinizSpacing.xs) {
            if withBar {
                transportButton(isPaused ? "play.fill" : "pause.fill", label: isPaused ? "Lire" : "Mettre en pause") {
                    togglePause()
                }
                // Le trait de la barre passe à mi-hauteur des boutons.
                progressBar.padding(.bottom, 21)
            } else {
                Spacer(minLength: 0)
            }
            transportButton(isMuted ? "speaker.slash.fill" : "speaker.wave.2.fill", label: isMuted ? "Remettre le son" : "Couper le son") {
                isMuted.toggle()
            }
        }
        .padding(.horizontal, DinizSpacing.sm)
    }

    private func transportButton(_ systemImage: String, label: LocalizedStringKey, action: @escaping () -> Void) -> some View {
        Button(action: tapped(action)) {
            Image(systemName: systemImage)
                .font(.system(size: 15, weight: .semibold))
                .foregroundStyle(.white)
                .contentTransition(.symbolEffect(.replace))
                .frame(width: 34, height: 34)
                .background(Circle().fill(.black.opacity(0.45)))
                .frame(width: 44, height: 44)
                .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityLabel(label)
    }

    /// Montre les commandes du centre ; elles s'effacent vite pendant la lecture, et restent tant que la vidéo est en pause.
    private func showControls() {
        controlsVisible = true
        hideControls?.cancel()
        hideControls = Task {
            try? await Task.sleep(for: .milliseconds(800))
            guard !Task.isCancelled else { return }
            withAnimation(.easeOut(duration: 0.2)) { controlsVisible = false }
        }
    }

    /// Page du carrousel, pour `scrollPosition` (qui attend une valeur optionnelle).
    private var pageBinding: Binding<Int?> {
        Binding(get: { page }, set: { if let value = $0 { page = value } })
    }

    /// Média affiché (celui du carrousel en cours).
    private var current: WorkMedia { work.gallery.indices.contains(page) ? work.gallery[page] : work.media }

    private var isLong: Bool { work.title.count > 70 || work.title.contains("\n") }

    /// Un média, ou un carrousel qui défile vers la droite (le fil, lui, défile vers le haut).
    /// Floutée derrière son avertissement : rien ne joue tant qu'on n'a pas choisi de la voir.
    private var isVeiled: Bool { work.warning != nil && !isRevealed }
    private var plays: Bool { isActive && !isVeiled }

    /// Une œuvre sensible (permise, mais floutée) : l'avertissement, et « Voir l'œuvre » pour la montrer.
    private var veil: some View {
        VStack(spacing: DinizSpacing.sm) {
            Image(systemName: "eye.slash")
                .font(.system(size: 26, weight: .regular))
                .accessibilityHidden(true)
            Text("Contenu sensible")
                .font(DinizFont.interface(DinizFontSize.bodyLarge, weight: .semibold))
            Text(Self.warningLine(work.warning))
                .font(DinizFont.interface(DinizFontSize.body))
                .foregroundStyle(.white.opacity(0.8))
            Button(action: tapped {
                withAnimation(.easeOut(duration: 0.2)) { isRevealed = true }
            }) {
                Text("Voir l'œuvre")
                    .font(DinizFont.interface(DinizFontSize.body, weight: .semibold))
                    .underline()
                    .frame(minHeight: 44)
                    .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
        }
        .foregroundStyle(.white)
        .multilineTextAlignment(.center)
        .padding(.horizontal, DinizSpacing.xl)
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .padding(.bottom, 120)
    }

    static func warningLine(_ warning: String?) -> String {
        switch warning {
        case "nudite": String(localized: "Cette œuvre montre de la nudité.")
        case "violence": String(localized: "Cette œuvre montre des images violentes.")
        default: String(localized: "Cette œuvre peut heurter.")
        }
    }

    @ViewBuilder
    private var gallery: some View {
        if work.gallery.count > 1 {
            // Défilement par pages natif : les médias du carrousel (10 au plus) restent montés,
            // un glissé rapide ne reconstruit rien et ne se dispute pas avec le défilement vertical du fil.
            ScrollView(.horizontal, showsIndicators: false) {
                HStack(spacing: 0) {
                    ForEach(work.gallery.indices, id: \.self) { index in
                        mediaView(work.gallery[index], active: plays && page == index)
                            .containerRelativeFrame([.horizontal, .vertical])
                            .clipped()
                            .id(index)
                    }
                }
                .scrollTargetLayout()
            }
            .scrollTargetBehavior(.paging)
            .scrollPosition(id: pageBinding)
            .scrollBounceBehavior(.basedOnSize)
            // Les photos suivantes sont prêtes avant qu'on glisse vers elles.
            .task(id: isActive) {
                // En économie, rien d'avance : une photo se charge quand on y arrive.
                guard isActive, DinizMediaQuality.current != .economy else { return }
                DinizImageStore.shared.prefetch(work.gallery.filter { $0.kind == .image }.map(\.shownURL))
            }
        } else {
            mediaView(work.media, active: plays)
        }
    }

    /// « 5 stories · voir la naissance » : sous l'œuvre, les stories publiées pendant qu'elle se créait.
    private var birthLine: String {
        let stories = work.genesisFragments == 1 ? String(localized: "1 story")
            : String(localized: "\(work.genesisFragments) stories")
        return "\(stories) · \(String(localized: "voir la naissance"))"
    }

    @ViewBuilder
    private func mediaView(_ item: WorkMedia, active: Bool) -> some View {
        switch item.kind {
        case .image:
            // Verticale (4:5, 3:4, 9:16) : plein cadre. Carrée ou paysage : entière, sur sa couleur dominante.
            DinizCachedImage(url: item.shownURL, fills: item.fillsScreen)
                .overlay {
                    // Les textes qui n'apparaissent qu'un temps : dessinés pendant qu'on regarde la photo.
                    if !item.texts.isEmpty, item.width > 0, item.height > 0 {
                        TimedTextsOverlay(
                            texts: item.texts, aspect: Double(item.width) / Double(item.height), fills: item.fillsScreen,
                            isActive: active
                        )
                    }
                }
                .contentShape(Rectangle())
                // Photo avec un son : un toucher montre le haut-parleur au centre (ou fait l'action demandée).
                .onTapGesture(perform: tapped {
                    if let tap { tap.perform() } else if work.soundURL != nil { showControls() }
                })
                .accessibilityLabel(work.altText.isEmpty ? String(localized: "Photo de \(work.creatorName)") : work.altText)
                .accessibilityActions {
                    if work.soundURL != nil {
                        Button(isMuted ? "Remettre le son" : "Couper le son") { isMuted.toggle() }
                    }
                }
        case .video:
            LoopingVideoView(
                url: item.shownURL, fills: item.fillsIfKnown, isActive: active, isPaused: halted, isMuted: isMuted || work.soundURL != nil, rate: isFast ? 2 : 1,
                scrub: active ? scrub : nil,
                onPosition: { new in
                    guard scrub == nil else { return }
                    // La barre avance en continu entre deux relevés ; au retour à 0, elle y saute sans glisser à l'envers.
                    if new >= position {
                        withAnimation(.linear(duration: 0.25)) { position = new }
                    } else {
                        var jump = Transaction()
                        jump.disablesAnimations = true
                        withTransaction(jump) { position = new }
                    }
                },
                onDuration: { videoDuration = $0 },
                onProgress: onProgress
            )
        }
    }

    /// Repères du carrousel : des points en bas, sans compteur (l'utilisateur, 2026-11-24).
    private var carouselMarks: some View {
        ZStack {
            VStack {
                Spacer()
                HStack(spacing: 5) {
                    ForEach(0..<marksCount, id: \.self) { index in
                        Circle().fill(.white.opacity(index == page ? 1 : 0.45)).frame(width: 6, height: 6)
                    }
                }
                .padding(.bottom, 10 + barInset + bottomInset)
            }
        }
        // Centrés en bas de l'œuvre, quelle que soit la place de ce qui les entoure.
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .bottom)
        .allowsHitTesting(false)
        .accessibilityElement()
        .accessibilityLabel(work.pages.count > 1 ? "Page \(page + 1) sur \(marksCount)" : "Photo \(page + 1) sur \(marksCount)")
    }

    /// Les points du carrousel : ses photos, ou les pages d'un texte.
    private var marksCount: Int { work.pages.count > 1 ? work.pages.count : work.gallery.count }

    /// Une page de texte, en plein écran sur son papier, en vrai texte (lisible, cherchable, traduisible). Le nom de
    /// l'auteur est déjà en bas : la page ne le répète pas.
    private func textPage(_ page: TextPage) -> some View {
        StudioPagePreview(page: page, signature: "", compact: false)
            .padding(.top, 96)
            .padding(.trailing, 56)
            .padding(.bottom, 170)
            .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .top)
    }


}

/// Ce que fait un toucher sur une œuvre en plein écran, à la place de la pause (et son nom pour VoiceOver).
public struct WorkPageTap {
    public let label: String
    public let perform: () -> Void

    public init(label: String, perform: @escaping () -> Void) {
        self.label = label
        self.perform = perform
    }
}

/// Bouton rond secondaire de la colonne d'actions : contour fin, icône blanche.
private struct ActionCircle: View {
    let systemImage: String
    /// Allumé (relayée, enregistrée) : le rond se remplit de blanc.
    var isOn = false

    var body: some View {
        Image(systemName: systemImage)
            .font(.system(size: 16, weight: isOn ? .semibold : .regular))
            .foregroundStyle(isOn ? Color.black : .white)
            .frame(width: 44, height: 44)
            .background(Circle().fill(isOn ? Color.white : .black.opacity(0.12)))
            .overlay(Circle().strokeBorder(.white.opacity(isOn ? 0 : 0.25), lineWidth: 1))
            .animation(.easeOut(duration: 0.15), value: isOn)
    }
}

/// Pour toi, au-dessus de l'artiste : « Sami a relayé » ou « Sami a donné de l'aura ». Un toucher ouvre son profil.
private struct SharedByLine: View {
    let shared: WorkSharedBy
    let onOpen: () -> Void

    var body: some View {
        Button(action: onOpen) {
            HStack(spacing: 6) {
                Image(systemName: shared.kind == .relay ? "arrow.2.squarepath" : "sparkle")
                    .font(.system(size: 12, weight: .semibold))
                Text(shared.kind == .relay
                     ? String(localized: "\(shared.person.displayName) a relayé")
                     : String(localized: "\(shared.person.displayName) a donné de l'aura"))
                    .lineLimit(1)
            }
            .font(DinizFont.interface(DinizFontSize.caption, weight: .semibold))
            .foregroundStyle(.white.opacity(0.92))
            .shadow(color: .black.opacity(0.6), radius: 3)
            .frame(minHeight: 28)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityHint("Ouvre son profil")
    }
}

/// Bouton « Suivre » / « Suivi » posé sur une œuvre (fil).
/// Ce que le panneau demande d'ouvrir une fois refermé.
private enum PanelFollowUp {
    case thread, bare, continueWork
    case profile(String)
}

public struct FollowAction {
    public let isFollowing: Bool
    public let isRequested: Bool
    public let onToggle: () -> Void

    public init(isFollowing: Bool, isRequested: Bool = false, onToggle: @escaping () -> Void) {
        self.isFollowing = isFollowing
        self.isRequested = isRequested
        self.onToggle = onToggle
    }
}

extension Color {
    /// Couleur depuis « #RRGGBB » (couleur dominante d'une œuvre), `nil` si vide ou invalide.
    public init?(dinizHexString hex: String) {
        let digits = hex.hasPrefix("#") ? String(hex.dropFirst()) : hex
        guard digits.count == 6, let value = UInt32(digits, radix: 16) else { return nil }
        self.init(dinizHex: value)
    }
}

private struct DinizPageBottomInsetKey: EnvironmentKey {
    static let defaultValue: CGFloat = 0
}

private struct DinizPageBarInsetKey: EnvironmentKey {
    static let defaultValue: CGFloat = 0
}

private struct DinizPageProgressInsetKey: EnvironmentKey {
    static let defaultValue: CGFloat? = nil
}

extension EnvironmentValues {
    /// Marge du bas à respecter par une page d'œuvre affichée en plein écran (visionneuse).
    public var dinizPageBottomInset: CGFloat {
        get { self[DinizPageBottomInsetKey.self] }
        set { self[DinizPageBottomInsetKey.self] = newValue }
    }

    /// Hauteur de la barre d'onglets posée sur la page (fil Général, qui passe dessous) : le texte, la barre de lecture
    /// et les points du carrousel restent au-dessus.
    public var dinizPageBarInset: CGFloat {
        get { self[DinizPageBarInsetKey.self] }
        set { self[DinizPageBarInsetKey.self] = newValue }
    }

    /// Hauteur sous la barre de lecture d'une vidéo ; `nil` : la même que `dinizPageBarInset`.
    public var dinizPageProgressInset: CGFloat? {
        get { self[DinizPageProgressInsetKey.self] }
        set { self[DinizPageProgressInsetKey.self] = newValue }
    }
}
