import DinizDomain
import PhotosUI
import SwiftUI
import UniformTypeIdentifiers

/// Créer une publication : choisir (la galerie, les brouillons), retoucher, publier ou programmer.
///
/// Les originaux partent dès qu'on les choisit ; les retouches sont des réglages ; le brouillon est gardé sur le
/// serveur au fil de l'eau ; publier ferme l'écran tout de suite (la barre en haut de l'app suit la suite).
/// Continuer une de mes œuvres dans l'infini : laquelle, et comment la nommer à l'écran.
public struct StudioReply: Equatable, Sendable {
    public let parentID: String
    /// Le titre de l'œuvre continuée, sans guillemets ; vide si elle n'en a pas (ou s'il n'est pas connu).
    public let subject: String

    public init(parentID: String, subject: String) {
        self.parentID = parentID
        self.subject = subject
    }
}

public struct PublicationStudio: View {
    let domains: [ArtDomain]
    let onClose: () -> Void
    @State private var session: StudioSession
    @State private var step: Step
    @State private var form: StudioForm = .image

    /// Les écrans du parcours (planches C1 à C20) : l'accueil par la forme, puis Choisir · Façonner · Raconter ·
    /// Diffuser, et l'aperçu avant de publier. Le retour suit toujours le même chemin.
    enum Step { case create, choose, page, retouch, montage, morceau, sons, habillage, tell, share, preview }

    /// - Parameter sound: « Utiliser ce son » : la publication commence avec ce son sur sa piste.
    public init(
        center: DinizPublicationCenter, domains: [ArtDomain], draft: PublicationDraft? = nil, reply: StudioReply? = nil,
        sound: DinizSound? = nil, onClose: @escaping () -> Void
    ) {
        // Les salons ouverts ; s'ils ne sont pas encore chargés, tous (le serveur reste juge).
        self.domains = domains.isEmpty ? ArtDomain.allCases : domains
        self.onClose = onClose
        var start = draft ?? PublicationDraft()
        if let reply, draft == nil { start.replyTo = reply.parentID }
        let session = StudioSession(center: center, draft: start)
        session.reply = reply
        if let sound {
            session.startSoundMix(with: sound)
            session.isUsingSound = true
        }
        _session = State(initialValue: session)
        // Une participation de duel commence directement par sa forme, celle de son salon (C17) : un son en Musique, un
        // film en Cinéma ou en Danse, une page en Écriture, une image ailleurs.
        if start.battleID.isEmpty {
            _step = State(initialValue: .create)
        } else {
            let form = StudioForm.of(start.salon)
            _form = State(initialValue: form)
            switch form {
            case .texte:
                session.draft.page = session.draft.page ?? TextPage()
                _step = State(initialValue: .page)
            case .son:
                session.draft.habillage = session.draft.habillage ?? .platine
                _step = State(initialValue: .morceau)
            case .image, .film:
                _step = State(initialValue: .choose)
            }
        }
    }

    private var isDuel: Bool { !session.draft.battleID.isEmpty }

    public var body: some View {
        ZStack {
            Color(dinizHex: 0x0A0A0B).ignoresSafeArea()
            // iPad : le studio sur une scène au format portrait, en grand, centrée (en portrait, toute la largeur).
            Group {
            switch step {
            case .create:
                StudioCreateView(session: session, onClose: leave, onForm: choose, onOpenDraft: open, onOpenDuel: openDuel)
            case .choose:
                StudioChooseView(session: session, form: form, onBack: { step = isDuel ? .choose : .create }, onClose: leave, onNext: shape)
            case .page:
                StudioPageView(session: session, onBack: { if isDuel { leave() } else { step = .create } }, onNext: { step = .tell })
            case .morceau:
                StudioMorceauView(session: session, onBack: { if isDuel { leave() } else { step = .create } }, onNext: { step = .sons })
            case .retouch:
                StudioRetouchView(session: session, onBack: { step = .choose }, onNext: { step = .tell })
            case .montage:
                StudioMontageView(session: session, onBack: { step = .choose }, onNext: { step = .tell })
            case .sons:
                StudioSongView(session: session, onBack: { step = .morceau }, onNext: { step = .habillage })
            case .habillage:
                StudioHabillageView(session: session, onBack: { step = session.hasSoundMix ? .sons : .morceau }, onNext: { step = .tell })
            case .tell:
                StudioTellView(session: session, onBack: { step = shapeStep }, onNext: { step = isDuel ? .preview : .share }, onDone: leave)
            case .share:
                StudioShareView(session: session, domains: domains, onBack: { step = .tell }, onNext: { step = .preview })
            case .preview:
                StudioPreviewView(session: session, domains: domains, onBack: { step = isDuel ? .tell : .share }, onDone: leave)
            }
            }
            // Le montage et les pistes son gardent toute la largeur : la frise y montre plus de temps, les outils respirent.
            .modifier(StudioStage(isWide: step == .montage || step == .sons))
        }
        // Ce que le studio a à dire (un média refusé ou à ajouter à nouveau, un son illisible, une publication déjà
        // partie…) : une bulle en haut, le temps de la lire ; un toucher la ferme.
        .overlay(alignment: .top) {
            if let note = session.message {
                Text(note)
                    .font(DinizFont.interface(DinizFontSize.body))
                    .foregroundStyle(.white)
                    .fixedSize(horizontal: false, vertical: true)
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .padding(.horizontal, 14)
                    .padding(.vertical, 10)
                    .background(RoundedRectangle(cornerRadius: 14).fill(Color(dinizHex: 0x1A1A1D).opacity(0.96)))
                    .shadow(color: .black.opacity(0.3), radius: 12, y: 4)
                    .padding(.horizontal, 12)
                    .padding(.top, 52)
                    .contentShape(Rectangle())
                    .onTapGesture { session.message = nil }
                    .task(id: note) {
                        try? await Task.sleep(for: .seconds(5))
                        if session.message == note { session.message = nil }
                    }
                    .transition(.opacity)
            }
        }
        .animation(.easeOut(duration: 0.2), value: session.message)
        .preferredColorScheme(.dark)
        .animation(.easeOut(duration: 0.2), value: step)
        // Rien encore de choisi ni d'écrit : après un quart d'heure dehors, le studio se referme comme une page qu'on
        // lit. Dès qu'il contient quelque chose, il reste ouvert (le brouillon est gardé de toute façon).
        .onDinizResume(atLeast: .reading) { if session.isBlank { leave() } }
        .task {
            await session.center.loadFilters()
            await session.center.refreshDrafts()
            if session.draft.version > 0 {
                await session.reopen()
                // Un remix s'ouvre au montage : l'original y est déjà, sur la piste des prises.
                if session.draft.remixOf != nil, session.draft.page == nil, !session.isMontage {
                    form = .film
                    session.startMontage()
                }
                step = shapeStep
            }
        }
    }

    /// Le studio se ferme : ce qui attendait d'être enregistré part une dernière fois, puis plus rien ne se relance.
    private func leave() {
        session.close()
        onClose()
    }

    /// L'écran « Façonner » de la forme en cours.
    private var shapeStep: Step {
        if session.draft.page != nil { return .page }
        if session.isTrack { return session.hasSoundMix ? .habillage : .morceau }
        return session.isMontage ? .montage : .retouch
    }

    /// Une forme choisie à l'accueil : son écran « Choisir » (ou directement « Façonner » pour un texte).
    private func choose(_ chosen: StudioForm) {
        form = chosen
        switch chosen {
        case .texte:
            if session.draft.page == nil { session.draft.page = TextPage() }
            session.scheduleSave()
            step = .page
        case .son:
            session.draft.habillage = session.draft.habillage ?? .platine
            session.scheduleSave()
            step = .morceau
        case .image, .film:
            session.draft.page = nil
            if session.isTrack {
                session.draft.habillage = nil
                if !session.isUsingSound { session.removeSound() }
            }
            step = .choose
        }
    }

    /// « Suivant » au choix : une série de photos se retouche ; un film se monte (les prises dans l'ordre).
    private func shape() {
        if form == .film {
            if !session.isMontage { session.startMontage() }
            step = .montage
        } else {
            if session.isMontage { session.stopMontage() }
            step = .retouch
        }
    }

    /// Rouvrir un brouillon ou une programmée : on retrouve ses médias et ses retouches.
    private func open(_ draft: PublicationDraft) {
        session.close()
        let reopened = StudioSession(center: session.center, draft: draft)
        reopened.reply = draft.replyTo.isEmpty ? nil : StudioReply(parentID: draft.replyTo, subject: "")
        session = reopened
        Task {
            await reopened.reopen()
            form = draft.page != nil ? .texte : draft.habillage != nil ? .son : reopened.isMontage ? .film : .image
            step = shapeStep
        }
    }

    /// « Ça t'attend » : un duel qui attend mon œuvre ; on part de la forme de son salon.
    private func openDuel(_ duel: Battle) {
        session.close()
        let next = StudioSession(center: session.center, draft: PublicationDraft(salon: duel.domain, battleID: duel.id))
        session = next
        let shape = StudioForm.of(duel.domain)
        form = shape
        switch shape {
        case .texte:
            next.draft.page = TextPage()
            step = .page
        case .son:
            next.draft.habillage = .platine
            step = .morceau
        case .image, .film:
            step = .choose
        }
    }
}

// MARK: - 1 · Choisir

/// Choisir (C3, C4, C17) : la pellicule n'arrive qu'après la forme, filtrée pour elle. Pellicule · Appareil · Fichiers ;
/// la bande numérotée garde l'ordre de la série (ou des prises), l'anneau dit où en est l'envoi de chaque original.
struct StudioChooseView: View {
    @State private var reorder = StudioReorder()
    @Bindable var session: StudioSession
    let form: StudioForm
    let onBack: () -> Void
    let onClose: () -> Void
    let onNext: () -> Void
    @State private var picks: [PhotosPickerItem] = []
    @State private var loading: Task<Void, Never>?
    @State private var source: Source = .roll
    @State private var videosOnly = true
    @State private var isCapturing = false
    @State private var isImporting = false

    enum Source: CaseIterable { case roll, camera, files }

    private var isDuel: Bool { !session.draft.battleID.isEmpty }

    private var title: String {
        if isDuel { return String(localized: "Ma participation") }
        return form == .film ? String(localized: "Un film") : String(localized: "Une image")
    }

    private var filter: PHPickerFilter {
        if form == .image { return .images }
        return videosOnly ? .videos : .any(of: [.images, .videos])
    }

    var body: some View {
        VStack(spacing: 0) {
            StudioBar(
                leading: isDuel ? String(localized: "Fermer") : "‹", title: title, trailing: String(localized: "Suivant"),
                trailingEnabled: !session.items.isEmpty && !session.isLoading, onLeading: isDuel ? onClose : onBack, onTrailing: onNext
            )
            StudioSteps(current: .choose, isDuel: isDuel)
            if isDuel {
                StudioBanner(kicker: String(localized: "DUEL"), title: String(localized: "Ta participation"),
                             detail: String(localized: "Anonyme jusqu'à la fin du vote")) {
                    Image(systemName: "flag.2.crossed").font(.system(size: 16))
                }
            }
            StudioWords(options: Source.allCases, selection: Binding(get: { source }, set: { picked in
                switch picked {
                case .camera: isCapturing = true
                case .files: isImporting = true
                case .roll: source = .roll
                }
            }), label: label(of:), size: DinizFontSize.bodyLarge, spacing: 22)
            .fixedSize(horizontal: false, vertical: true)
            .padding(.horizontal, DinizSpacing.lg)
            pager.padding(.top, 10).layoutPriority(1)
            HStack(spacing: 8) {
                strip
                Spacer(minLength: 0)
                if !session.items.isEmpty {
                    Text(stripNote)
                        .font(DinizFont.interface(DinizFontSize.label + 0.5))
                        .foregroundStyle(.white.opacity(0.55))
                        .multilineTextAlignment(.trailing)
                        .padding(.trailing, DinizSpacing.lg)
                }
            }
            .frame(height: 64)
            HStack {
                if form == .film {
                    StudioWords(options: [true, false], selection: $videosOnly, label: { $0 ? String(localized: "Vidéos") : String(localized: "Tout") },
                                size: DinizFontSize.body, spacing: 16, underlineRow: false)
                        .fixedSize()
                    Spacer()
                    Text("une photo dure 3 s").font(DinizFont.interface(DinizFontSize.caption)).foregroundStyle(.white.opacity(0.55))
                } else {
                    Text("Récents").font(DinizFont.interface(DinizFontSize.body))
                    Spacer()
                    Text("jusqu'à 10").font(DinizFont.interface(DinizFontSize.caption)).foregroundStyle(.white.opacity(0.55))
                }
            }
            .padding(.horizontal, DinizSpacing.lg)
            .padding(.bottom, 6)
            PhotosPicker(
                selection: $picks, maxSelectionCount: max(StudioSession.maxMedia - session.captured.count, 1),
                selectionBehavior: .continuousAndOrdered, matching: filter
            ) { EmptyView() }
                .photosPickerStyle(.inline)
                // La pellicule posée dans la page garde son premier filtre : « Vidéos » ou « Tout », on la refait.
                .id(videosOnly)
                .photosPickerDisabledCapabilities([.selectionActions])
                .photosPickerAccessoryVisibility(.hidden, edges: .all)
                // Petit iPhone : l'image choisie rétrécit, la pellicule garde de quoi montrer deux rangées.
                .frame(minHeight: 220)
                .ignoresSafeArea(edges: .bottom)
        }
        .foregroundStyle(.white)
        .onAppear {
            // Revenir au choix : les médias déjà choisis le restent.
            if picks.isEmpty, !session.pickOrder.isEmpty { picks = session.pickOrder.map { PhotosPickerItem(itemIdentifier: $0) } }
        }
        .onChange(of: picks) { _, new in
            // Seul le dernier chargement compte quand on touche plusieurs médias à la suite.
            loading?.cancel()
            loading = Task { await session.load(new) }
        }
        .fullScreenCover(isPresented: $isCapturing) {
            Group {
                // Un film ne prend que des vidéos ; une image, que des photos.
                CameraCapture(kind: form == .film ? .video : .photo) { capture in Task { await session.add(capture) } }.ignoresSafeArea()
            }
            .dinizLayer(.work)
        }
        .fileImporter(isPresented: $isImporting, allowedContentTypes: form == .film ? [.movie, .image] : [.image], allowsMultipleSelection: true) { result in
            guard case .success(let urls) = result else { return }
            Task { for url in urls { await importFile(url) } }
        }
    }

    private func label(of source: Source) -> String {
        switch source {
        case .roll: String(localized: "Pellicule")
        case .camera: String(localized: "Appareil")
        case .files: String(localized: "Fichiers")
        }
    }

    private var stripNote: String {
        let count = session.items.count
        if form == .film {
            let total = session.items.reduce(0.0) { $0 + ($1.isVideo ? $1.duration : 3) }
            return String(localized: "\(count) prises · \(studioClock(total))") + "\n" + String(localized: "montées dans l'ordre")
        }
        return (count > 1 ? String(localized: "Une série de \(count)") : String(localized: "Une image")) + "\n" + String(localized: "glisse pour l'ordre")
    }

    /// Un fichier pris dans Fichiers : une photo, ou une vidéo copiée dans le dossier temporaire de l'app.
    private func importFile(_ url: URL) async {
        let scoped = url.startAccessingSecurityScopedResource()
        defer { if scoped { url.stopAccessingSecurityScopedResource() } }
        if let type = UTType(filenameExtension: url.pathExtension), type.conforms(to: .movie) {
            let copy = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString + "." + url.pathExtension)
            guard (try? FileManager.default.copyItem(at: url, to: copy)) != nil else { return }
            await session.add(.video(copy))
        } else if let data = try? Data(contentsOf: url), let image = UIImage(data: data) {
            await session.add(.photo(image))
        }
    }

    /// Tous les médias choisis, l'un après l'autre (on fait défiler) : le compteur dit lequel.
    private var pager: some View {
        ZStack {
            Color.white.opacity(0.06)
            if session.items.isEmpty {
                if session.isLoading {
                    ProgressView().tint(.white)
                } else {
                    Text("Choisis jusqu'à 10 photos ou vidéos")
                        .font(DinizFont.interface(DinizFontSize.body))
                        .foregroundStyle(.white.opacity(0.6))
                        .multilineTextAlignment(.center)
                        .padding(.horizontal, DinizSpacing.lg)
                }
            } else {
                TabView(selection: $session.selectedIndex) {
                    ForEach(Array(session.items.enumerated()), id: \.element.id) { index, item in
                        ZStack {
                            if let image = item.preview { Image(uiImage: image).resizable().scaledToFit() }
                            if item.isVideo { Image(systemName: "play.fill").font(.system(size: 30)).foregroundStyle(.white.opacity(0.85)) }
                        }
                        .tag(index)
                    }
                }
                .tabViewStyle(.page(indexDisplayMode: .never))
                .overlay(alignment: .topTrailing) {
                    if session.items.count > 1 {
                        Text("\(session.selectedIndex + 1) / \(session.items.count)")
                            .font(DinizFont.interface(DinizFontSize.label, weight: .semibold))
                            .foregroundStyle(.white)
                            .padding(.horizontal, 9).padding(.vertical, 3)
                            .background(Capsule().fill(.black.opacity(0.55)))
                            .padding(12)
                    }
                }
                .overlay(alignment: .bottom) {
                    if session.items.count > 1 {
                        HStack(spacing: 5) {
                            ForEach(session.items.indices, id: \.self) { k in
                                Circle().fill(.white.opacity(k == session.selectedIndex ? 1 : 0.45)).frame(width: 6, height: 6)
                            }
                        }
                        .padding(.bottom, 10)
                    }
                }
            }
        }
        .frame(minHeight: 150, maxHeight: 290)
    }

    /// La bande numérotée : l'ordre du carrousel, l'envoi de chaque original ; l'appareil.
    private var strip: some View {
        HStack(spacing: 8) {
            ScrollView(.horizontal, showsIndicators: false) {
                HStack(spacing: 8) {
                    ForEach(Array(session.items.enumerated()), id: \.element.id) { index, item in
                        // Un original refusé ou arrivé abîmé : il ne repartira pas, la vignette le désigne (assombrie,
                        // marquée) et son toucher dit pourquoi ; « Publier » attend qu'il soit remplacé.
                        let failure = session.uploadFailure(item.uploadID)
                        ZStack(alignment: .topLeading) {
                            Group {
                                if let image = item.preview { Image(uiImage: image).resizable().scaledToFill() } else { Color.white.opacity(0.1) }
                            }
                            .frame(width: 54, height: 54)
                            .overlay { if failure != nil { Color.black.opacity(0.5) } }
                            .clipShape(RoundedRectangle(cornerRadius: 9))
                            .overlay(RoundedRectangle(cornerRadius: 9).stroke(.white, lineWidth: index == session.selectedIndex ? 2 : 0))
                            Text("\(index + 1)")
                                .font(DinizFont.interface(10, weight: .bold))
                                .foregroundStyle(.black)
                                .frame(width: 17, height: 17)
                                .background(Circle().fill(.white))
                                .padding(4)
                        }
                        .overlay(alignment: .bottomTrailing) {
                            StudioRing(
                                progress: item.uploadID.isEmpty ? 0 : (session.center.uploads.progress(item.uploadID) ?? 1),
                                isFailed: failure != nil
                            )
                            .padding(3)
                        }
                        .onTapGesture {
                            session.selectedIndex = index
                            if let failure { session.message = String(localized: "Le média \(index + 1) n'a pas pu être envoyé : \(failure)") }
                        }
                        // Un appui long, puis glisser : le média change de place dans le carrousel.
                        .studioReorderable(index: index, ids: session.items.map(\.id), step: 62, state: $reorder, onMove: session.moveItem)
                        .accessibilityLabel(failure.map { String(localized: "Média \(index + 1), non envoyé : \($0)") } ?? String(localized: "Média \(index + 1)"))
                    }
                }
                .padding(.leading, DinizSpacing.lg)
            }
        }
        .frame(height: 58)
    }

}

/// La vignette d'un brouillon : son premier original, sinon un aplat.
struct DraftThumb: View {
    let draft: PublicationDraft
    var body: some View {
        ZStack {
            Color.white.opacity(0.1)
            if let first = draft.media.first, let url = first.url {
                if first.kind == "video" {
                    // Un film : son image de couverture (sinon la première), lue dans la vidéo.
                    MontageFrameView(
                        frames: .shared, url: url, time: first.edit.coverTime > 0 ? first.edit.coverTime : first.edit.trimStart,
                        poster: nil, fills: true, size: .thumb
                    )
                } else {
                    DinizCachedImage(url: url, fills: true)
                }
            } else if let page = draft.pages.first ?? draft.page {
                // Un texte : son papier, et « Aa » à l'encre de la page.
                Color(dinizHex: page.paper)
                Text(verbatim: "Aa")
                    .font(DinizFont.oeuvre(15))
                    .foregroundStyle(page.isLightPaper ? Color(dinizHex: 0x16140F) : Color(dinizHex: 0xF2EEE6))
            } else if draft.habillage != nil {
                Image(systemName: "music.note").foregroundStyle(.white.opacity(0.7))
            }
        }
    }
}

/// Quand : la date d'une programmée (avec son horloge), sinon la dernière modification.
struct DraftWhen: View {
    let draft: PublicationDraft
    var body: some View {
        HStack(spacing: 3) {
            if draft.state == .programme, draft.scheduledAt != nil { Image(systemName: "clock").font(.system(size: 9)) }
            Text(text)
        }
        .font(DinizFont.interface(DinizFontSize.label))
        .foregroundStyle(draft.state == .echec ? Color(dinizHex: 0xFF8A8A) : .white.opacity(0.55))
    }

    private var text: String {
        switch draft.state {
        case .programme: return draft.scheduledAt.map { $0.formatted(.dateTime.weekday(.abbreviated).day().hour().minute()) } ?? String(localized: "Programmée")
        case .echec: return String(localized: "Échec")
        case .enPublication: return String(localized: "En publication")
        default: return draft.updatedAt.formatted(.relative(presentation: .named))
        }
    }
}

/// iPad : le studio sur une scène au format portrait, centrée ; le montage et les pistes son prennent toute la largeur.
private struct StudioStage: ViewModifier {
    let isWide: Bool

    func body(content: Content) -> some View {
        if isWide {
            content
        } else {
            content.dinizTabletStage(background: Color(dinizHex: 0x0A0A0B))
        }
    }
}
