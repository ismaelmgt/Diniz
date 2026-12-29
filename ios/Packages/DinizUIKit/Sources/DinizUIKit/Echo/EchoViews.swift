import SwiftUI
import DinizDomain

/// Vignette d'une œuvre de l'écho : la photo, ou la première image de la vidéo, rognée à son cadre.
/// Elle ne reçoit aucun toucher : l'image qui remplit le cadre déborde, et capterait sinon les appuis destinés aux
/// cartes voisines ; c'est la carte qui la contient qui se touche, dans son cadre exact.
struct EchoThumb: View {
    let media: WorkMedia

    var body: some View {
        (Color(dinizHexString: media.dominantColorHex) ?? Color.white.opacity(0.08))
            .overlay {
                if media.kind == .video {
                    VideoThumbnail(url: media.thumbnailURL)
                } else {
                    DinizCachedImage(url: media.thumbnailURL, fills: true)
                }
            }
            .clipped()
            .allowsHitTesting(false)
    }
}

/// Une suite dans le portefeuille : son œuvre, son art et le nom de l'artiste. Rien d'autre.
struct EchoCardView: View {
    let card: EchoCard
    var width: CGFloat = EchoWallet.cardWidth
    /// `nil` : la proportion d'une carte entière ; dans le portefeuille, la carte dépasse sous le bord.
    var height: CGFloat?
    var showsName = true

    private var cardHeight: CGFloat { height ?? width * EchoWallet.cardRatio }
    /// Le bas de la carte qui reste visible (au-dessus de la coupe du portefeuille).
    private var hidden: CGFloat { height == nil ? 0 : max(0, cardHeight - EchoWallet.visible) }

    var body: some View {
        EchoThumb(media: card.media)
            .frame(width: width, height: cardHeight)
            .overlay(alignment: .bottom) {
                if showsName {
                    LinearGradient(colors: [.clear, .black.opacity(0.6)], startPoint: .top, endPoint: .bottom)
                        .frame(height: cardHeight * 0.55)
                }
            }
            .overlay(alignment: .bottomLeading) {
                if showsName {
                    Text(card.creatorName)
                        .font(DinizFont.interface(DinizFontSize.label, weight: .semibold))
                        .foregroundStyle(.white)
                        .lineLimit(1)
                        .padding(8)
                        .padding(.bottom, hidden)
                }
            }
            .overlay(alignment: .topTrailing) {
                if let domain = card.domain {
                    Image(systemName: domain.symbolName)
                        .font(.system(size: 11, weight: .semibold))
                        .foregroundStyle(.white)
                        .shadow(color: .black.opacity(0.4), radius: 2)
                        .padding(8)
                }
            }
            .clipShape(RoundedRectangle(cornerRadius: 12))
            .overlay(RoundedRectangle(cornerRadius: 12).strokeBorder(.white.opacity(0.18), lineWidth: 1))
            .contentShape(RoundedRectangle(cornerRadius: 12))
            .shadow(color: .black.opacity(0.35), radius: 10, y: 6)
            .accessibilityElement(children: .ignore)
            .accessibilityLabel(card.domain.map { String(localized: "Suite, \($0.label), de \(card.creatorName)") } ?? String(localized: "Suite, de \(card.creatorName)"))
    }
}

/// Le portefeuille d'une œuvre, comme un livre ouvert en bas de l'écran : à gauche, l'œuvre qu'elle continue, inclinée
/// comme une page déjà tournée (la toucher, c'est revenir à elle) ; « Continuer » pour son auteur seulement ; à droite,
/// ses suites, inclinées dans l'autre sens comme les pages à venir, qui se chevauchent. Les cartes sortent du bas de
/// l'écran, coupées par la barre de lecture, et défilent de côté.
public struct EchoWallet: View {
    static let cardWidth: CGFloat = 84
    static let cardRatio: CGFloat = 116 / 86
    /// Ce que les cartes montrent au-dessus du bord : le reste est coupé.
    static let visible: CGFloat = 92
    /// Hauteur occupée en bas de la page.
    public static let height: CGFloat = visible + 18

    private let echo: EchoWork
    private let onMother: () -> Void
    private let onAnswer: () -> Void
    private let onReply: (EchoCard) -> Void
    private let canContinue: Bool
    /// Le glissé qui ferme la page : tant qu'il dure, les cartes ne s'ouvrent pas.
    @Environment(\.dinizPageDragGuard) private var dragGuard
    /// Le fil est plein : la carte « Fil complet » touchée montre pourquoi, quelques secondes.
    @State private var showsBlock = false

    private func tapped(_ action: @escaping () -> Void) -> () -> Void {
        dragGuard?.guarded(action) ?? action
    }

    /// - Parameter canContinue: l'œuvre est à moi : « Continuer » ouvre une nouvelle suite.
    public init(
        echo: EchoWork, canContinue: Bool,
        onMother: @escaping () -> Void, onAnswer: @escaping () -> Void, onReply: @escaping (EchoCard) -> Void
    ) {
        self.echo = echo
        self.canContinue = canContinue
        self.onMother = onMother
        self.onAnswer = onAnswer
        self.onReply = onReply
    }

    private static var cardHeight: CGFloat { cardWidth * cardRatio }

    public var body: some View {
        ScrollView(.horizontal, showsIndicators: false) {
            HStack(alignment: .top, spacing: 0) {
                if let mother = echo.mother {
                    Button(action: tapped(onMother)) { motherCard(mother) }
                        .buttonStyle(.plain)
                        // La page déjà tournée : son bord gauche s'éloigne. Une carte inclinée reste dans son cadre
                        // (elle rétrécit vers son bord fixe) : on touche bien celle qu'on voit.
                        .rotation3DEffect(.degrees(-30), axis: (x: 0, y: 1, z: 0), anchor: .trailing, perspective: 0.55)
                        .padding(.trailing, 14)
                }
                if canContinue {
                    Button(action: tapped(echo.continueBlock.isEmpty ? onAnswer : revealBlock)) { answerCard }
                        .buttonStyle(.plain)
                        .padding(.trailing, echo.replies.isEmpty ? 0 : 12)
                }
                ForEach(Array(echo.replies.enumerated()), id: \.element.id) { index, card in
                    Button(action: tapped { onReply(card) }) { EchoCardView(card: card, width: Self.cardWidth, height: Self.cardHeight) }
                        .buttonStyle(.plain)
                        // Les pages à venir : leur bord droit s'éloigne, la plus récente devant ; chacune reste dans
                        // son cadre, pour que le toucher ouvre celle qu'on voit.
                        .rotation3DEffect(.degrees(24), axis: (x: 0, y: 1, z: 0), anchor: .leading, perspective: 0.55)
                        .padding(.leading, index == 0 ? 0 : -46)
                        .zIndex(Double(echo.replies.count - index))
                }
            }
            .padding(.horizontal, DinizSpacing.xl)
            .padding(.top, 14)
        }
        .scrollClipDisabled()
        .frame(height: Self.height, alignment: .top)
        // Coupées par le bas seulement : l'inclinaison peut dépasser en haut et sur les côtés.
        .mask(alignment: .bottom) { Rectangle().frame(height: Self.height + 60) }
        // « Fil complet » touché : la raison, au-dessus des cartes, le temps de la lire.
        .overlay(alignment: .top) {
            if showsBlock {
                Text(echo.continueBlock)
                    .font(DinizFont.interface(DinizFontSize.caption))
                    .foregroundStyle(.white)
                    .multilineTextAlignment(.center)
                    .padding(.horizontal, DinizSpacing.md)
                    .padding(.vertical, DinizSpacing.sm)
                    .background(RoundedRectangle(cornerRadius: 12).fill(.black.opacity(0.75)))
                    .padding(.horizontal, DinizSpacing.xl)
                    .offset(y: -44)
                    .transition(.opacity)
                    .allowsHitTesting(false)
            }
        }
    }

    /// L'œuvre qu'elle continue, à gauche : un voile plus sombre et un chevron disent qu'elle ramène en arrière.
    private func motherCard(_ card: EchoCard) -> some View {
        EchoThumb(media: card.media)
            .frame(width: Self.cardWidth, height: Self.cardHeight)
            .overlay {
                LinearGradient(colors: [.black.opacity(0.45), .black.opacity(0.1)], startPoint: .leading, endPoint: .trailing)
            }
            .overlay(alignment: .topLeading) {
                Image(systemName: "chevron.left")
                    .font(.system(size: 11, weight: .bold))
                    .foregroundStyle(.white)
                    .frame(width: 22, height: 22)
                    .background(Circle().fill(.black.opacity(0.6)))
                    .padding(6)
            }
            .clipShape(RoundedRectangle(cornerRadius: 12))
            .overlay(RoundedRectangle(cornerRadius: 12).strokeBorder(.white.opacity(0.7), lineWidth: 1))
            .shadow(color: .black.opacity(0.35), radius: 8, y: 4)
            .contentShape(RoundedRectangle(cornerRadius: 12))
            .accessibilityElement(children: .ignore)
            .accessibilityLabel("Revenir à l'œuvre que celle-ci continue")
    }

    private func revealBlock() {
        withAnimation(.easeOut(duration: 0.2)) { showsBlock = true }
        Task {
            try? await Task.sleep(for: .seconds(4))
            withAnimation(.easeOut(duration: 0.2)) { showsBlock = false }
        }
    }

    /// « Continuer » ; « Fil complet » quand le plafond du fil est atteint (le toucher dit pourquoi).
    private var answerCard: some View {
        let isFull = !echo.continueBlock.isEmpty
        return VStack(spacing: 6) {
            Image(systemName: "infinity").font(.system(size: 20, weight: .regular))
            Text(isFull ? String(localized: "Fil complet") : String(localized: "Continuer"))
                .font(DinizFont.interface(DinizFontSize.label, weight: .semibold))
        }
        .padding(.bottom, Self.cardHeight - Self.visible)
        .foregroundStyle(.white.opacity(isFull ? 0.55 : 1))
        .frame(width: Self.cardWidth, height: Self.cardHeight)
        .background(RoundedRectangle(cornerRadius: 12).fill(.black.opacity(0.3)))
        .overlay(RoundedRectangle(cornerRadius: 12).strokeBorder(.white.opacity(0.6), style: StrokeStyle(lineWidth: 1.5, dash: [5, 4])))
        .contentShape(RoundedRectangle(cornerRadius: 12))
        .accessibilityElement(children: .combine)
        .accessibilityLabel(isFull ? echo.continueBlock : String(localized: "Continuer cette œuvre"))
    }
}

/// Sous une de mes œuvres qui a déjà son Infinite, juste sous l'aura : « ∞ 2 suites › », qui mène au fil.
public struct EchoThreadLine: View {
    /// La hauteur de la ligne : la page remonte son texte d'autant.
    public static let height: CGFloat = 24

    private let workID: String
    private let onOpen: () -> Void
    @Environment(\.dinizEcho) private var echo
    @Environment(\.dinizPageDragGuard) private var dragGuard
    /// Le nombre de suites du fil, toutes variantes comprises ; `nil` s'il n'a pas pu être lu.
    @State private var suites: Int?
    @State private var isCounted = false

    public init(workID: String, onOpen: @escaping () -> Void) {
        self.workID = workID
        self.onOpen = onOpen
    }

    public var body: some View {
        HStack(spacing: 0) {
            Button(action: dragGuard?.guarded(onOpen) ?? onOpen) {
                HStack(spacing: 6) {
                    Image(systemName: "infinity").font(.system(size: 15, weight: .semibold))
                    Text(label)
                        .font(DinizFont.interface(DinizFontSize.body, weight: .medium))
                        .lineLimit(1)
                        .opacity(isCounted ? 1 : 0)
                    Image(systemName: "chevron.right")
                        .font(.system(size: 11, weight: .semibold))
                        .opacity(0.7)
                }
                .foregroundStyle(.white)
                .frame(height: Self.height)
                // Une ligne fine, mais un toucher à la taille d'un doigt.
                .padding(.vertical, 10)
                .contentShape(Rectangle())
                .padding(.vertical, -10)
            }
            .buttonStyle(.plain)
            .accessibilityLabel("Voir l'Infinite de cette œuvre")
            .accessibilityValue(isCounted ? label : "")
            Spacer(minLength: 0)
        }
        .padding(.horizontal, DinizSpacing.xl)
        .dinizFixedLayout()
        .animation(.easeOut(duration: 0.2), value: isCounted)
        .task(id: workID) { await count() }
        // Une suite de plus dans le fil (ici ou plus loin dans l'Infinite) : le nombre se relit.
        .onReceive(NotificationCenter.default.publisher(for: .dinizEchoReplyPublished)) { _ in
            Task { await count() }
        }
    }

    private var label: String {
        guard let suites, suites > 0 else { return String(localized: "Infinite") }
        return echoSuites(suites)
    }

    private func count() async {
        guard let echo else { return }
        if let thread = try? await echo.thread(of: workID) {
            suites = thread.nodes.filter { !$0.parentID.isEmpty }.count
        }
        isCounted = true
    }
}

/// La section Échos d'un profil : ses fils de l'infini, une pile par œuvre de départ, comme dans la galerie.
public struct EchoProfileSection: View {
    private let handle: String
    private let isMine: Bool
    /// Les fils épinglés en tête (leur œuvre de départ), et l'épinglage par appui long (sur mon profil seulement).
    private let pinned: [String]
    private let onPin: ((String) -> Void)?
    @Environment(\.dinizEcho) private var center
    @State private var piles: [EchoGalleryItem] = []
    @State private var isLoaded = false
    @State private var opened: OpenedEcho?

    private struct OpenedEcho: Identifiable {
        let id: String
    }

    public init(handle: String, isMine: Bool, pinned: [String] = [], onPin: ((String) -> Void)? = nil) {
        self.handle = handle
        self.isMine = isMine
        self.pinned = pinned
        self.onPin = onPin
    }

    private var ordered: [EchoGalleryItem] {
        let first = pinned.compactMap { id in piles.first { $0.id == id } }
        return first + piles.filter { !pinned.contains($0.id) }
    }

    public var body: some View {
        VStack(alignment: .leading, spacing: DinizSpacing.md) {
            if isLoaded, piles.isEmpty {
                Text(isMine ? "Tes fils arriveront ici : ouvre une de tes œuvres et touche Continuer." : "Aucun fil pour l'instant.")
                    .font(DinizFont.interface(DinizFontSize.body))
                    .foregroundStyle(DinizPalette.textSecondary)
                    .padding(.top, DinizSpacing.md)
            }
            // Les cartes d'une rangée se calent en haut, quelle que soit la longueur de leur légende.
            LazyVGrid(columns: Array(repeating: GridItem(.flexible(), spacing: DinizSpacing.lg, alignment: .top), count: 2), alignment: .leading, spacing: DinizSpacing.xl) {
                ForEach(ordered) { pile in
                    Button { opened = OpenedEcho(id: pile.id) } label: { EchoGalleryPileView(item: pile) }
                        .buttonStyle(.plain)
                        .contextMenu {
                            if let onPin {
                                let isPinned = pinned.contains(pile.id)
                                Button(isPinned ? String(localized: "Désépingler") : String(localized: "Épingler en haut"), systemImage: isPinned ? "pin.slash" : "pin") {
                                    onPin(pile.id)
                                }
                            }
                        }
                        .overlay(alignment: .topLeading) { if pinned.contains(pile.id) { DinizPinMark() } }
                }
            }
        }
        .task(id: handle) { await load() }
        .onReceive(NotificationCenter.default.publisher(for: .dinizEchoChanged)) { _ in Task { await load() } }
        .fullScreenCover(item: $opened) { item in
            Group {
                EchoViewer(startID: item.id)
            }
            .dinizLayer(.reading)
        }
    }

    private func load() async {
        piles = await center?.echoes(of: handle) ?? []
        isLoaded = true
    }
}

/// Une pile de la galerie de l'écho : l'œuvre mère dessus (avec son art), ses réponses qui dépassent derrière ;
/// dessous, son titre, son auteur et le nombre d'échos, le chemin des arts et l'aura de la mère.
public struct EchoGalleryPileView: View {
    private let item: EchoGalleryItem
    private static let ratio: CGFloat = 172 / 150

    public init(item: EchoGalleryItem) {
        self.item = item
    }

    public var body: some View {
        VStack(alignment: .leading, spacing: 3) {
            GeometryReader { box in
                ZStack {
                    ForEach(Array(item.under.prefix(3).enumerated().reversed()), id: \.offset) { index, media in
                        EchoThumb(media: media)
                            .frame(width: box.size.width, height: box.size.height)
                            .clipShape(RoundedRectangle(cornerRadius: 14))
                            .shadow(color: .black.opacity(0.14), radius: 5, y: 3)
                            .rotationEffect(.degrees(Double(index + 1) * 2.2), anchor: .bottomLeading)
                            .offset(x: CGFloat(index + 1) * 4, y: -CGFloat(index + 1) * 5)
                    }
                    EchoThumb(media: item.card.media)
                        .frame(width: box.size.width, height: box.size.height)
                        .clipShape(RoundedRectangle(cornerRadius: 14))
                        .overlay(alignment: .topLeading) {
                            if let domain = item.card.domain {
                                Label(domain.label, systemImage: domain.symbolName)
                                    .font(DinizFont.interface(DinizFontSize.label, weight: .semibold))
                                    .foregroundStyle(.white)
                                    .padding(.horizontal, 8)
                                    .padding(.vertical, 4)
                                    .background(Capsule().fill(.black.opacity(0.45)))
                                    .padding(8)
                            }
                        }
                        .shadow(color: .black.opacity(0.16), radius: 8, y: 5)
                }
            }
            .aspectRatio(1 / Self.ratio, contentMode: .fit)
            .padding(.top, item.under.isEmpty ? 0 : 16)
            .padding(.trailing, item.under.isEmpty ? 0 : 12)
            .padding(.bottom, 6)
            Text(item.title.isEmpty ? item.card.creatorName : item.title)
                .font(DinizFont.oeuvre(DinizFontSize.bodyLarge + 2))
                .foregroundStyle(DinizPalette.textPrimary)
                .lineLimit(1)
            Text(caption)
                .font(DinizFont.interface(DinizFontSize.caption))
                .foregroundStyle(DinizPalette.textSecondary)
                .lineLimit(2)
                .fixedSize(horizontal: false, vertical: true)
            HStack(spacing: 4) {
                ForEach(Array(item.arts.enumerated()), id: \.offset) { index, art in
                    if index > 0 {
                        Text("›").font(DinizFont.interface(DinizFontSize.label)).foregroundStyle(DinizPalette.textMuted)
                    }
                    Image(systemName: art?.symbolName ?? "circle.dashed")
                        .font(.system(size: 11, weight: .medium))
                        .foregroundStyle(DinizPalette.textSecondary)
                }
                Spacer(minLength: 4)
                HStack(spacing: 3) {
                    AuraSparkleShape().fill(DinizPalette.auraText).frame(width: 10, height: 10)
                    Text("\(item.aura.plus)")
                        .font(DinizFont.interface(DinizFontSize.caption, weight: .medium))
                        .foregroundStyle(DinizPalette.textPrimary)
                        .monospacedDigit()
                }
            }
            .accessibilityHidden(true)
        }
        .contentShape(Rectangle())
        .accessibilityElement(children: .combine)
        .accessibilityHint("Ouvre le fil dans Infinite")
    }

    private var caption: String { echoPileCaption(item) }
}

/// « 1 suite », « 4 suites » : le nombre de suites d'une pile, insécable.
func echoSuites(_ count: Int) -> String {
    count == 1 ? String(localized: "1\u{00A0}suite") : String(localized: "\(count)\u{00A0}suites")
}

/// « Ana · 3 suites · 2 chemins · il y a 2 h » : l'auteur, la taille du fil, ses variantes et sa dernière suite.
func echoPileCaption(_ item: EchoGalleryItem) -> String {
    var parts = [item.card.creatorName, echoSuites(item.echoes)]
    if item.paths > 1 { parts.append(String(localized: "\(item.paths)\u{00A0}chemins")) }
    if let lastAt = item.lastAt {
        // Espaces insécables : « il y a 1 min » ne se coupe jamais en fin de ligne.
        let since = lastAt.formatted(.relative(presentation: .named, unitsStyle: .abbreviated))
        parts.append(since.replacingOccurrences(of: " ", with: "\u{00A0}"))
    }
    return parts.joined(separator: " · ")
}

/// Une pile de l'accueil d'Infinite, en grille de trois : l'œuvre de départ debout, ses deux dernières suites ouvertes
/// en éventail derrière elle ; dessous, son titre (ou son artiste, sans titre) et la taille du fil.
public struct EchoFanPileView: View {
    private let item: EchoGalleryItem
    /// Les cartes prennent cette part de la largeur, à la proportion des cartes du portefeuille.
    private static let cardShare: CGFloat = 0.64
    /// L'inclinaison des suites, de la plus récente à la suivante ; elles pivotent sur le bas, comme une main de cartes.
    private static let angles: [Double] = [9, -9]

    public init(item: EchoGalleryItem) {
        self.item = item
    }

    public var body: some View {
        VStack(alignment: .leading, spacing: 2) {
            GeometryReader { box in
                let width = box.size.width * Self.cardShare
                let height = width * EchoWallet.cardRatio
                ZStack(alignment: .bottom) {
                    ForEach(Array(item.under.prefix(Self.angles.count).enumerated().reversed()), id: \.offset) { index, media in
                        card(media, width: width, height: height)
                            .rotationEffect(.degrees(Self.angles[index]), anchor: .bottom)
                    }
                    card(item.card.media, width: width, height: height)
                }
                .frame(width: box.size.width, height: box.size.height, alignment: .bottom)
            }
            // La place des cartes, plus une marge au-dessus pour l'éventail.
            .aspectRatio(1 / (Self.cardShare * EchoWallet.cardRatio + 0.08), contentMode: .fit)
            .padding(.bottom, DinizSpacing.sm)
            if item.title.isEmpty {
                Text(item.card.creatorName)
                    .font(DinizFont.interface(DinizFontSize.body, weight: .semibold))
                    .foregroundStyle(DinizPalette.textPrimary)
                    .lineLimit(1)
            } else {
                Text(item.title)
                    .font(DinizFont.oeuvre(DinizFontSize.bodyLarge + 1))
                    .foregroundStyle(DinizPalette.textPrimary)
                    .lineLimit(1)
            }
            // Le nombre de suites reste entier ; c'est le nom qui cède (« Ismaël Mainga… · 6 Fortsetzungen »).
            HStack(spacing: 0) {
                if !item.title.isEmpty {
                    Text(verbatim: "\(item.card.creatorName) · ").lineLimit(1)
                }
                Text(suites).lineLimit(1).fixedSize().layoutPriority(1)
            }
            .font(DinizFont.interface(DinizFontSize.caption))
            .foregroundStyle(DinizPalette.textSecondary)
        }
        .contentShape(Rectangle())
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(accessibilityText)
        .accessibilityHint("Ouvre le fil dans Infinite")
        .accessibilityAddTraits(.isButton)
    }

    private var suites: String { echoSuites(item.echoes) }

    private var accessibilityText: String {
        var parts = [item.title, item.card.creatorName, suites].filter { !$0.isEmpty }
        if item.paths > 1 { parts.append(String(localized: "\(item.paths)\u{00A0}chemins")) }
        return parts.joined(separator: ", ")
    }

    private func card(_ media: WorkMedia, width: CGFloat, height: CGFloat) -> some View {
        EchoThumb(media: media)
            .frame(width: width, height: height)
            .clipShape(RoundedRectangle(cornerRadius: 10))
            .shadow(color: .black.opacity(0.14), radius: 4, y: 2)
    }
}
