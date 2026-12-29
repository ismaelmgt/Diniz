import AVFoundation
import DinizDomain
import PhotosUI
import SwiftUI

// MARK: - 6 · Un morceau seul : l'habillage

/// Un morceau seul, d'abord : son son et sa jaquette (facultative), ensemble ; rien ne s'ouvre tout seul.
struct StudioMorceauView: View {
    @Bindable var session: StudioSession
    let onBack: () -> Void
    let onNext: () -> Void
    @State private var picks: [PhotosPickerItem] = []
    @State private var isPickingSound = false
    @State private var isPreparing = false
    @State private var mix = StudioMixPlayer()

    var body: some View {
        VStack(alignment: .leading, spacing: 14) {
            StudioBar(leading: "‹", title: String(localized: "Un morceau"), trailing: String(localized: "Suivant"), trailingEnabled: session.hasSoundMix, onLeading: {
                mix.stop()
                onBack()
            }) {
                mix.stop()
                onNext()
            }
            StudioSteps(current: .choose, isDuel: !session.draft.battleID.isEmpty)
            block(title: String(localized: "Le son")) {
                if session.hasSoundMix {
                    HStack(spacing: 12) {
                        Button { mix.toggle(session, loops: false) } label: {
                            Image(systemName: mix.isPlaying ? "pause.fill" : "play.fill")
                                .font(.system(size: 14, weight: .semibold))
                                .frame(width: 40, height: 40)
                                .background(Circle().fill(.white.opacity(0.14)))
                        }
                        .buttonStyle(.plain)
                        .accessibilityLabel(mix.isPlaying ? String(localized: "Arrêter l'écoute") : String(localized: "Écouter le morceau"))
                        VStack(alignment: .leading, spacing: 2) {
                            Text(session.mixLabel)
                                .font(DinizFont.interface(DinizFontSize.bodyLarge, weight: .semibold))
                                .lineLimit(1)
                                .truncationMode(.middle)
                            Text(studioClock(session.mixLength))
                                .font(DinizFont.interface(DinizFontSize.caption))
                                .foregroundStyle(.white.opacity(0.6))
                        }
                        Spacer(minLength: 8)
                        StudioAction(title: String(localized: "Changer")) { isPickingSound = true }
                    }
                } else if isPreparing {
                    HStack(spacing: 10) {
                        ProgressView().tint(.white)
                        Text("Préparation du son…").font(DinizFont.interface(DinizFontSize.body)).foregroundStyle(.white.opacity(0.7))
                    }
                    .frame(minHeight: 44)
                } else {
                    StudioAction(title: String(localized: "Choisir un fichier"), systemImage: "music.note", isPrimary: true) { isPickingSound = true }
                }
            }
            block(title: String(localized: "La jaquette · facultative")) {
                HStack(spacing: 14) {
                    Group {
                        if let image = session.items.first?.preview {
                            Color.clear.overlay { Image(uiImage: image).resizable().scaledToFill() }.clipped()
                        } else {
                            Color.white.opacity(0.08).overlay { Image(systemName: "photo").foregroundStyle(.white.opacity(0.4)) }
                        }
                    }
                    .frame(width: 84, height: 84)
                    .clipShape(RoundedRectangle(cornerRadius: 8))
                    VStack(alignment: .leading, spacing: 6) {
                        PhotosPicker(selection: $picks, maxSelectionCount: 1, matching: .images) {
                            Text(session.items.isEmpty ? "Choisir une photo" : "Changer de photo")
                                .font(DinizFont.interface(DinizFontSize.body, weight: .semibold))
                                .foregroundStyle(.white)
                                .frame(minHeight: 36)
                        }
                        if let item = session.items.first {
                            StudioAction(title: String(localized: "Retirer")) {
                                picks = []
                                session.remove(item)
                            }
                        } else {
                            Text("Sans photo : le titre du morceau")
                                .font(DinizFont.interface(DinizFontSize.caption))
                                .foregroundStyle(.white.opacity(0.55))
                        }
                    }
                    Spacer(minLength: 0)
                }
            }
            Spacer(minLength: 0)
        }
        .foregroundStyle(.white)
        .onAppear {
            // Un morceau a une seule photo : les autres choisies avant (un carrousel) ne la suivent pas.
            while session.items.count > 1, let last = session.items.last { session.remove(last) }
        }
        .onChange(of: picks) { _, new in
            guard !new.isEmpty else { return }
            Task { await session.load(new) }
        }
        .fileImporter(isPresented: $isPickingSound, allowedContentTypes: [.audio]) { result in
            guard case .success(let url) = result else { return }
            mix.stop()
            isPreparing = true
            Task {
                await session.startSoundMix(with: url)
                isPreparing = false
            }
        }
        .onDisappear { mix.stop() }
    }

    private func block<Content: View>(title: String, @ViewBuilder content: () -> Content) -> some View {
        VStack(alignment: .leading, spacing: 10) {
            StudioLabel(text: title)
            content()
        }
        .padding(14)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(RoundedRectangle(cornerRadius: 14).fill(.white.opacity(0.07)))
        .padding(.horizontal, DinizSpacing.lg)
    }
}

/// L'habillage d'un morceau : l'aperçu en haut, dans son cadre ; les choix et l'explication dessous, jamais sur la
/// photo. Toucher l'aperçu fait écouter.
struct StudioHabillageView: View {
    @Bindable var session: StudioSession
    let onBack: () -> Void
    let onNext: () -> Void
    @State private var player: AVAudioPlayer?
    @State private var isPlaying = false
    /// Un morceau monté sur des pistes Son : on les entend mêlées.
    @State private var mix = StudioMixPlayer()

    private var isHearing: Bool { isPlaying || mix.isPlaying }

    private var canGoOn: Bool { session.hasSoundMix ? !session.sounds.isEmpty : session.sound?.uploadID.isEmpty == false }

    var body: some View {
        VStack(spacing: 18) {
            StudioBar(leading: "‹", title: String(localized: "Façonner"), trailing: String(localized: "Suivant"), trailingEnabled: canGoOn, onLeading: {
                stop()
                onBack()
            }) {
                stop()
                onNext()
            }
            StudioSteps(current: .shape, isDuel: !session.draft.battleID.isEmpty)
            HabillageView(habillage: session.draft.habillage ?? .platine, cover: session.items.first?.preview, coverURL: nil, title: session.draft.text, isPlaying: isHearing)
                .padding(.horizontal, 30)
                .frame(maxWidth: .infinity)
                .frame(height: 260)
                .clipped()
                .contentShape(Rectangle())
                .onTapGesture(perform: toggle)
                .accessibilityHint(isHearing ? String(localized: "Touche pour arrêter l'écoute") : String(localized: "Touche pour écouter"))
            VStack(alignment: .leading, spacing: 12) {
                HStack(alignment: .top) {
                    ForEach(Habillage.allCases) { style in
                        let isOn = (session.draft.habillage ?? .platine) == style
                        VStack(spacing: 6) {
                            HabillageView(habillage: style, cover: session.items.first?.preview, coverURL: nil, title: session.draft.text, isPlaying: false)
                                .frame(width: 74, height: 58)
                                .clipped()
                                .padding(3)
                                .overlay(RoundedRectangle(cornerRadius: 10).stroke(.white, lineWidth: isOn ? 2 : 0))
                            Text(style.label)
                                .font(DinizFont.interface(11.5, weight: isOn ? .semibold : .regular))
                                .foregroundStyle(.white.opacity(isOn ? 1 : 0.6))
                        }
                        .frame(maxWidth: .infinity)
                        .contentShape(Rectangle())
                        .onTapGesture {
                            session.draft.habillage = style
                            session.scheduleSave()
                        }
                        .accessibilityElement(children: .ignore)
                        .accessibilityLabel(style.label)
                        .accessibilityAddTraits(isOn ? [.isButton, .isSelected] : .isButton)
                    }
                }
                Text(Self.explanation(session.draft.habillage ?? .platine))
                    .font(DinizFont.interface(DinizFontSize.caption))
                    .foregroundStyle(.white.opacity(0.55))
                    .fixedSize(horizontal: false, vertical: true)
            }
            .padding(.horizontal, DinizSpacing.lg)
            Spacer(minLength: 0)
        }
        .foregroundStyle(.white)
        .onDisappear(perform: stop)
    }

    /// Ce que fait l'habillage choisi, et ce qu'il montre sans photo.
    static func explanation(_ habillage: Habillage) -> String {
        switch habillage {
        case .platine:
            String(localized: "Le disque tourne pendant l'écoute et s'arrête en pause. Ta photo est l'étiquette, au centre du vinyle : elle tourne avec lui. Sans photo, l'étiquette porte le titre du morceau.")
        case .magneto:
            String(localized: "Les bobines tournent pendant l'écoute. Ta photo est au centre des bobines ; sans photo, le titre du morceau.")
        case .pochette:
            String(localized: "Ta photo devient la pochette ; le disque en sort et tourne pendant l'écoute. Sans photo, la pochette porte le titre du morceau.")
        case .onde:
            String(localized: "Des barres suivent la musique, sur ta photo assombrie ; sans photo, sur un fond sombre.")
        }
    }

    private func toggle() {
        if isHearing { return stop() }
        if session.hasSoundMix { return mix.play(session, loops: false) }
        guard let url = session.sound?.localURL, let audio = try? AVAudioPlayer(contentsOf: url) else { return }
        try? AVAudioSession.sharedInstance().setCategory(.playback)
        audio.play()
        player = audio
        isPlaying = true
    }

    private func stop() {
        player?.stop()
        player = nil
        isPlaying = false
        mix.stop()
    }
}

// MARK: - 5 · Brouillons et programmées

/// Mes brouillons, mes programmées et mes publications en échec : on les reprend, on les reprogramme, on les annule.
public struct StudioDraftsScreen: View {
    let center: DinizPublicationCenter
    let onOpen: (PublicationDraft) -> Void
    @Environment(\.dismiss) private var dismiss

    public init(center: DinizPublicationCenter, onOpen: @escaping (PublicationDraft) -> Void) {
        self.center = center
        self.onOpen = onOpen
    }

    public var body: some View {
        VStack(spacing: 0) {
            StudioBar(leading: "‹", title: String(localized: "Reprendre"), onLeading: { dismiss() })
            if center.drafts.isEmpty {
                Spacer()
                Text("Aucun brouillon. Ce que tu commences se garde ici, même sur un autre appareil.")
                    .font(DinizFont.interface(DinizFontSize.body))
                    .foregroundStyle(.white.opacity(0.6))
                    .multilineTextAlignment(.center)
                    .padding(DinizSpacing.xl)
                Spacer()
            } else {
                ScrollView {
                    VStack(alignment: .leading, spacing: 18) {
                        section(String(localized: "Programmées"), center.drafts.filter { $0.state == .programme })
                        section(String(localized: "Brouillons"), center.drafts.filter { $0.state == .brouillon })
                        section(String(localized: "À réessayer"), center.drafts.filter { $0.state == .echec })
                        section(String(localized: "En publication"), center.drafts.filter { $0.state == .enPublication })
                        Text("Tout est gardé sur le serveur, sur tous tes appareils. Un brouillon s'efface 30 jours après sa dernière modification.")
                            .font(DinizFont.interface(DinizFontSize.caption))
                            .foregroundStyle(.white.opacity(0.55))
                            .fixedSize(horizontal: false, vertical: true)
                            .padding(.horizontal, DinizSpacing.lg)
                    }
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .padding(.vertical, DinizSpacing.md)
                }
            }
        }
        .foregroundStyle(.white)
        .background(Color(dinizHex: 0x0A0A0B).ignoresSafeArea())
        .task { await center.refreshDrafts() }
    }

    @ViewBuilder
    private func section(_ title: String, _ drafts: [PublicationDraft]) -> some View {
        if !drafts.isEmpty {
            VStack(alignment: .leading, spacing: 0) {
                StudioLabel(text: title).padding(.horizontal, DinizSpacing.lg).padding(.bottom, 6)
                ForEach(drafts) { draft in row(draft) }
            }
        }
    }

    private func row(_ draft: PublicationDraft) -> some View {
        HStack(alignment: .top, spacing: 12) {
            DraftThumb(draft: draft).frame(width: 48, height: 60).clipShape(RoundedRectangle(cornerRadius: 8))
            VStack(alignment: .leading, spacing: 4) {
                Text(draft.displayTitle)
                    .font(DinizFont.interface(DinizFontSize.bodyLarge - 0.5, weight: .semibold))
                    .lineLimit(1)
                DraftWhen(draft: draft)
                if let refusal = center.refusals[draft.id] {
                    // « Réessayer » ou « Publier tout de suite » refusé : la raison du serveur, à la place de l'ancienne.
                    Text(refusal).font(DinizFont.interface(DinizFontSize.caption)).foregroundStyle(DinizPalette.auraTextOnMedia)
                        .fixedSize(horizontal: false, vertical: true)
                } else if draft.state == .echec, !draft.failure.isEmpty {
                    Text(draft.failure).font(DinizFont.interface(DinizFontSize.caption)).foregroundStyle(.white.opacity(0.6))
                }
                HStack(spacing: 18) {
                    switch draft.state {
                    case .programme:
                        StudioAction(title: String(localized: "Modifier"), isPrimary: true) { onOpen(draft) }
                        StudioAction(title: String(localized: "Publier tout de suite")) {
                            Task { await center.publishNow(draft) }
                        }
                        StudioAction(title: String(localized: "Annuler")) { Task { await center.unschedule(draft.id) } }
                    case .echec:
                        StudioAction(title: String(localized: "Réessayer"), isPrimary: true) { Task { await center.retry(draft.id) } }
                        StudioAction(title: String(localized: "Ouvrir")) { onOpen(draft) }
                    case .brouillon:
                        StudioAction(title: String(localized: "Reprendre"), isPrimary: true) { onOpen(draft) }
                    default:
                        EmptyView()
                    }
                    if draft.state == .brouillon {
                        StudioAction(title: String(localized: "Supprimer")) { Task { await center.delete(draft.id) } }
                    }
                }
            }
            Spacer(minLength: 0)
        }
        .padding(.horizontal, DinizSpacing.lg)
        .padding(.vertical, 10)
        .overlay(alignment: .top) { Rectangle().fill(.white.opacity(0.08)).frame(height: 1) }
    }
}

// MARK: - 4 · La barre de publication, puis « En ligne » (C16)

/// En haut de l'app, d'un onglet à l'autre : « Publication en cours · 62 % », puis « En ligne · Voir › », ou
/// « Échec · Réessayer ». « Voir › » ouvre la feuille « Ton œuvre est en ligne. ».
public struct PublicationBanner: View {
    @Environment(\.publicationCenter) private var center
    @State private var online: TrackedPublication?

    public init() {}

    public var body: some View {
        Group {
            if let center, let entry = center.tracked.first {
                HStack(spacing: 10) {
                    Group {
                        if let thumbnail = entry.thumbnail { Image(uiImage: thumbnail).resizable().scaledToFill() } else { Color.white.opacity(0.15) }
                    }
                    .frame(width: 28, height: 34)
                    .clipShape(RoundedRectangle(cornerRadius: 5))
                    Group {
                        if entry.state == .publie, entry.title.isEmpty {
                            Text("En ligne").fontWeight(.semibold)
                        } else if entry.state == .publie {
                            Text("\(Text("En ligne").fontWeight(.semibold)) · \(entry.title)")
                        } else if entry.state == .echec, let refusal = center.refusals[entry.id] {
                            // « Réessayer » refusé : la raison du serveur plutôt qu'un « Échec » muet.
                            Text(refusal).fontWeight(.semibold)
                        } else {
                            Text(headline(entry)).fontWeight(.semibold)
                        }
                    }
                    .font(DinizFont.interface(DinizFontSize.body))
                    .lineLimit(1)
                    Spacer(minLength: 0)
                    switch entry.state {
                    case .echec:
                        StudioAction(title: String(localized: "Réessayer"), isPrimary: true) { Task { await center.retry(entry.id) } }
                    case .publie:
                        Text("Voir ›").font(DinizFont.interface(DinizFontSize.body, weight: .semibold))
                    default:
                        StudioRing(progress: entry.progress, size: 18)
                    }
                }
                .foregroundStyle(.white)
                .padding(.horizontal, 14)
                .padding(.vertical, 10)
                .background(RoundedRectangle(cornerRadius: 14).fill(Color(dinizHex: 0x1A1A1D).opacity(0.96)))
                .overlay(alignment: .bottom) {
                    if entry.state == .enPublication {
                        GeometryReader { geo in
                            Capsule().fill(.white).frame(width: geo.size.width * entry.progress, height: 2)
                        }
                        .frame(height: 2)
                        .padding(.horizontal, 14)
                    }
                }
                .shadow(color: .black.opacity(0.3), radius: 12, y: 4)
                .padding(.horizontal, 12)
                .contentShape(Rectangle())
                .onTapGesture {
                    if entry.state == .publie {
                        online = entry
                        center.dismissTracked(entry.id)
                    } else if entry.state != .enPublication {
                        center.dismissTracked(entry.id)
                    }
                }
                .transition(.move(edge: .top).combined(with: .opacity))
                .animation(.easeOut(duration: 0.25), value: entry.state)
                .accessibilityElement(children: .combine)
                .accessibilityAddTraits(entry.state == .publie ? .isButton : [])
            }
        }
        .sheet(item: $online) { entry in
            Group {
                OnlineSheet(entry: entry) { online = nil }
                    .presentationDetents([.height(360)])
                    .preferredColorScheme(.dark)
            }
            .dinizLayer(.transient)
        }
    }

    private func headline(_ entry: TrackedPublication) -> String {
        switch entry.state {
        case .echec: String(localized: "Échec")
        default: String(localized: "Publication en cours · \(Int((entry.progress * 100).rounded())) %")
        }
    }
}

/// « Ton œuvre est en ligne. » (C16) : où elle paraît, sa protection, qui a été prévenu de son crédit ; puis Voir et
/// Continuer dans l'Infinite.
struct OnlineSheet: View {
    let entry: TrackedPublication
    let onClose: () -> Void
    @Environment(\.publicationCenter) private var center
    @State private var protection: ProtectedWork?
    @State private var isViewing = false
    @State private var isContinuing = false
    @State private var isSharing = false
    @Environment(\.dinizWorkShare) private var workShare

    var body: some View {
        VStack(alignment: .leading, spacing: 14) {
            Text("Ton œuvre est en ligne.")
                .font(DinizFont.oeuvre(30))
                .padding(.top, 22)
            VStack(alignment: .leading, spacing: 10) {
                line("eye", whereText)
                if let protectionText { line(protectionIcon, protectionText) }
                if !entry.credits.isEmpty {
                    line("person.2", String(localized: "Demande de crédit envoyée à \(entry.credits.map { "@\($0)" }.formatted(.list(type: .and)))"))
                }
            }
            .font(DinizFont.interface(DinizFontSize.body))
            .foregroundStyle(.white.opacity(0.7))
            Spacer(minLength: 0)
            HStack(spacing: 24) {
                Text("Voir")
                    .font(DinizFont.interface(DinizFontSize.bodyLarge, weight: .semibold))
                    .padding(.bottom, 2)
                    .overlay(alignment: .bottom) { Rectangle().fill(.white).frame(height: 1.5) }
                    .onTapGesture { isViewing = true }
                    .accessibilityAddTraits(.isButton)
                if workShare != nil {
                    Text("Partager")
                        .font(DinizFont.interface(DinizFontSize.bodyLarge))
                        .foregroundStyle(.white.opacity(0.7))
                        .onTapGesture { isSharing = true }
                        .accessibilityAddTraits(.isButton)
                }
                if entry.replyTo.isEmpty {
                    Text("Continuer dans l'Infinite")
                        .font(DinizFont.interface(DinizFontSize.bodyLarge))
                        .foregroundStyle(.white.opacity(0.7))
                        .onTapGesture { isContinuing = true }
                        .accessibilityAddTraits(.isButton)
                }
            }
            .padding(.bottom, 24)
        }
        .foregroundStyle(.white)
        .padding(.horizontal, 20)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(Color(dinizHex: 0x0A0A0B).ignoresSafeArea())
        .task {
            // Sans registre KHIS Rights sur le serveur, rien n'est protégé : on n'en dit rien.
            guard let center, !entry.contentID.isEmpty, (try? await center.repository.protection())?.isAvailable == true else { return }
            protection = try? await center.repository.protection(contentID: entry.contentID)
        }
        .fullScreenCover(isPresented: $isViewing) {
            Group { EchoViewer(startID: entry.contentID) }.dinizLayer(.reading)
        }
        .sheet(isPresented: $isSharing) {
            Group {
                workShare?.sheet(for: DinizSharedWork(id: entry.contentID, title: entry.title, creatorHandle: "", image: entry.thumbnail)) { isSharing = false }
                    .presentationDetents([.medium, .large])
            }
            .dinizLayer(.transient)
        }
        .fullScreenCover(isPresented: $isContinuing) {
            Group {
                if let center {
                    PublicationStudio(center: center, domains: [], reply: StudioReply(parentID: entry.contentID, subject: entry.title)) {
                        isContinuing = false
                        onClose()
                    }
                }
            }
            .dinizLayer(.work)
        }
    }

    private func line(_ icon: String, _ text: String) -> some View {
        HStack(spacing: 10) {
            Image(systemName: icon).frame(width: 20)
            Text(text).fixedSize(horizontal: false, vertical: true)
        }
    }

    private var whereText: String {
        if !entry.replyTo.isEmpty { return String(localized: "Dans ton fil Infinite") }
        if let salon = entry.salon { return String(localized: "Dans le Général et ton profil · \(salon.label)") }
        return String(localized: "Dans le Général et ton profil")
    }

    private var protectionIcon: String {
        protection?.state == .off ? "shield.slash" : "checkmark.shield"
    }

    /// Rien tant qu'on ne sait pas.
    private var protectionText: String? {
        switch protection?.state {
        case .registered:
            let date = protection?.registeredAt?.formatted(date: .abbreviated, time: .shortened) ?? ""
            return String(localized: "Protégée · empreinte du \(date)")
        case .pending: return String(localized: "Protection en cours : elle part au registre dès qu'il répond")
        case .off: return String(localized: "Pas protégée (Paramètres › Protection des œuvres)")
        case nil: return nil
        }
    }
}
