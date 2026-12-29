import AVFoundation
import DinizDomain
import PhotosUI
import SwiftUI
import UniformTypeIdentifiers

/// Le montage : une seule vidéo verticale (9:16), montée sur des pistes sous une tête de lecture blanche.
///
/// En bas, le portefeuille des médias choisis : on en fait glisser un sur une piste (les Prises se suivent ; Dessus,
/// Texte et Son ont autant de pistes qu'il en faut, toujours une vide de plus). Sur les pistes, au doigt : on fait
/// glisser la frise, on la pince pour zoomer, on tire les poignées d'un bloc choisi, on déplace une prise d'un appui
/// long ; les ciseaux coupent sous la tête de lecture, la piste reste. Sur l'aperçu, textes et éléments se manipulent
/// comme dans une story. Les outils fins s'ouvrent en mode. Annuler / Rétablir en haut. Le serveur assemble la vidéo
/// à la publication, à partir des mêmes réglages.
struct StudioMontageView: View {
    @Bindable var session: StudioSession
    let onBack: () -> Void
    let onNext: () -> Void
    /// Des pistes Son seules : la musique des photos, ou un morceau publié seul. Ni prise, ni élément, ni texte ; la
    /// durée se règle à la seconde près ; « OK » referme.
    var soundOnly = false
    /// Ce qu'on entend pendant la lecture.
    @State private var deck = StudioSoundDeck()

    @State private var playhead = 0.0
    @State private var scrubStart: Double?
    @State private var isPlaying = false
    @State private var pointsPerSecond: CGFloat = 36
    @State private var zoomStart: CGFloat?
    @State private var selection: Selection?
    @State private var textSelection: UUID?
    @State private var mode: Mode?
    /// Le montage est simple (demande du 24 nov.) : une seule piste de prises, et le son par-dessus, sur ses pistes.
    /// Les éléments « Dessus » ne se posent plus ; un ancien brouillon qui en a les montre encore, pour les retirer.
    private var showsLayers: Bool { !soundOnly && !session.layers.isEmpty }
    @State private var isFine = false
    @State private var snaps = true
    @State private var modeStart: StudioSession.MontageSnapshot?
    @State private var writing: Writing?
    @State private var palette = ["#FFFFFF", "#0A0A0B"]
    @State private var isPicking = false
    @State private var pick: PhotosPickerItem?
    @State private var isPickingLibrary = false
    private let frames = MontageFrames.shared
    @State private var layerFeedback = StudioDragFeedback()
    /// Une carte du portefeuille qu'on porte vers une piste, et où est le doigt.
    @State private var carried: UUID?
    @State private var carriedAt: CGPoint = .zero
    @State private var timelineFrame: CGRect = .zero
    @State private var askedCard: UUID?
    /// La carte touchée, pour la feuille « Ajouter ce média » (qui la garde le temps de se refermer).
    private struct AskedCard: Identifiable { let id: UUID }
    /// Pendant un geste sur un bloc : l'état d'avant, ce que dit la bulle, la prise soulevée et où elle est.
    @State private var gestureBase: StudioSession.MontageSnapshot?
    @State private var bubble: String?
    /// Un morceau glissé vers une autre piste : il suit le doigt à l'écran et ne change de piste qu'au lâcher (changer
    /// de rangée pendant le geste retirerait sa vue, et le geste serait coupé sans finir).
    @State private var laneShift: (id: UUID, rows: Int)?
    @State private var lifted: UUID?
    @State private var liftOffset: CGFloat = 0
    /// Le mixeur ouvert, et la piste écoutée seule (« Seule » n'est qu'un réglage d'écoute, jamais gardé).
    @State private var isMixing = false
    @State private var soloLane: Int?
    /// Le repère où un bord vient de s'aimanter : la vibration ne joue qu'une fois par repère.
    @State private var lastSnap: Double?
    private let snapFeedback = UIImpactFeedbackGenerator(style: .light)

    enum Selection: Equatable { case clip(UUID), layer(UUID), text(UUID), sound(UUID) }
    enum Mode: String {
        case trim = "Rogner", duration = "Durée", speed = "Vitesse", volume = "Volume et fondus", place = "Placer", style = "Style"
        case passage = "Passage", length = "Durée du son"

        /// Le libellé affiché, dans la langue de l'app (la valeur brute reste l'identifiant).
        var label: String {
            switch self {
            case .trim: String(localized: "Rogner")
            case .duration: String(localized: "Durée")
            case .speed: String(localized: "Vitesse")
            case .volume: String(localized: "Volume et fondus")
            case .place: String(localized: "Placer")
            case .style: String(localized: "Style")
            case .passage: String(localized: "Passage")
            case .length: String(localized: "Durée du son")
            }
        }
    }

    /// Un texte en cours d'écriture : `layerID` nul pour un nouveau.
    struct Writing: Identifiable {
        let id = UUID()
        let layerID: UUID?
        let layer: TextLayer
    }

    private let trackHeight: CGFloat = 26
    /// La piste des prises, la plus grande : on y lit les images du film.
    private let clipHeight: CGFloat = 46
    /// Une piste Son : assez haute pour lire son onde, ses fondus et sa ligne de volume.
    private let soundHeight: CGFloat = 38
    /// La couleur de chaque piste Son, la même dans le mixeur.
    static let laneColors: [UInt32] = [0x2E3A7A, 0x346E58, 0x7A3E62, 0x6E5A2E, 0x2E6670, 0x5B3E7A, 0x7A4A2E, 0x3E5A7A]
    private let laneGap: CGFloat = 5
    private let rulerHeight: CGFloat = 20
    private static let frameAspect = 9.0 / 16.0

    private var total: Double { soundOnly ? session.mixLength : session.montageDuration }
    /// Une piste vide de plus, seulement quand on porte une carte du portefeuille : on la dépose dessus.
    private var spare: Int { carried != nil ? 1 : 0 }
    /// Pendant un geste, les rangées restent celles du début du geste : un élément glissé sur un autre ne change pas de
    /// rangée sous le doigt (sa vue serait retirée et le geste coupé sans finir) ; elles se refont au lâcher.
    private var layerLanes: [[StudioLayer]] {
        Self.pack(session.layers, frozenOn: gestureBase?.layers, start: { $0.start }, end: { $0.end }) + Array(repeating: [], count: spare)
    }
    private var textLanes: [[TextLayer]] {
        let length = total
        return Self.pack(session.montageTexts, frozenOn: gestureBase?.texts, start: { $0.start }, end: { $0.end > 0 ? $0.end : length })
    }
    /// Les pistes Son, chacune à sa place (le mixeur les règle une à une) ; des pistes Son seules en montrent toujours une.
    private var soundLanes: [[StudioSoundPiece]] {
        guard let used = session.sounds.map(\.lane).max() else { return soundOnly ? [[]] : [] }
        // Pendant qu'on glisse un morceau vers le bas : une piste vide de plus où le poser.
        let top = laneShift == nil ? used : min(used + 1, Montage.soundLanes - 1)
        return (0...top).map { lane in session.sounds.filter { $0.lane == lane } }
    }

    /// Les textes du montage : un geste sur l'aperçu (hors mode) laisse sa trace dans « Annuler ».
    private var texts: Binding<[TextLayer]> {
        Binding(
            get: { session.montageTexts },
            set: { value in
                if mode == nil { session.checkpoint() }
                session.montageTexts = value
            }
        )
    }

    var body: some View {
        // Le temps va de gauche à droite dans toutes les langues : la table de montage ne se retourne pas.
        editor.dinizFixedLayout()
    }

    private var editor: some View {
        // iPad : la frise des pistes va d'un bord à l'autre (plus de temps à l'écran) ; les commandes restent dans une
        // colonne, à portée de main. iPhone : rien ne change.
        VStack(spacing: 8) {
            topBar.dinizTabletColumn(DinizTablet.pageWidth)
            StudioSteps(current: .shape, isDuel: !session.draft.battleID.isEmpty)
            if let origin = session.draft.remixOf {
                RemixMontageBanner(origin: origin).dinizTabletColumn(DinizTablet.pageWidth)
            }
            preview
            playRow.dinizTabletColumn(DinizTablet.pageWidth)
            if !soundOnly {
                Text("Maintiens une prise et glisse pour l'ordre")
                    .font(DinizFont.interface(DinizFontSize.caption))
                    .foregroundStyle(.white.opacity(0.55))
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .padding(.horizontal, DinizSpacing.lg)
                    .dinizTabletColumn(DinizTablet.pageWidth)
            }
            timeline
            Group {
                if let mode {
                    modePanel(mode)
                } else {
                    // On sait toujours ce qui est choisi : son nom et sa durée, et « OK » pour revenir aux outils de départ.
                    if selection != nil { selectionBar }
                    tools
                }
            }
            .dinizTabletColumn(DinizTablet.pageWidth)
        }
        .onDisappear { deck.stop() }
        .sheet(isPresented: $isMixing, onDismiss: { session.scheduleSave() }) {
            Group {
                StudioMixerSheet(session: session, solo: $soloLane)
                    .presentationDetents([.medium, .large])
                    .presentationBackground(Color(dinizHex: 0x141416))
                    .preferredColorScheme(.dark)
            }
            .dinizLayer(.work)
        }
        // Un son retiré, ajouté ou déplacé d'un outil : les trous se referment (pendant un geste, au lâcher).
        .onChange(of: session.sounds) { _, _ in
            if gestureBase == nil {
                closeGaps()
                fitMix()
            }
        }
        .padding(.bottom, DinizSpacing.sm)
        .coordinateSpace(name: "montage")
        .overlay(alignment: .topLeading) { carriedGhost }
        .foregroundStyle(.white)
        .photosPicker(isPresented: $isPicking, selection: $pick, matching: .any(of: [.images, .videos]))
        .onChange(of: pick) { _, new in
            guard let new else { return }
            pick = nil
            Task { _ = await session.addMedia(new) }
        }
        .sheet(isPresented: $isPickingLibrary) {
            Group {
                libraryPicker
            }
            .dinizLayer(.work)
        }
        .sheet(item: Binding(get: { askedCard.map(AskedCard.init) }, set: { askedCard = $0?.id })) { asked in
            Group {
            DinizChoiceSheet(title: String(localized: "Ajouter ce média"), choices: [
                DinizChoice(id: "clip", icon: "film", title: String(localized: "En prise, sous la tête de lecture")) {
                    place(asked.id, asLayer: false, at: playhead)
                },
                DinizChoice(id: "layer", icon: "square.on.square", title: String(localized: "Par-dessus, sous la tête de lecture")) {
                    place(asked.id, asLayer: true, at: playhead)
                },
            ])
            }
            .dinizLayer(.work)
        }
        .onChange(of: textSelection) { _, id in
            if let id { if mode == nil { selection = .text(id) } } else if case .text = selection, mode == nil { selection = nil }
        }
        .onChange(of: total) { _, new in playhead = min(playhead, new) }
        // À l'ouverture, dès que les prises sont chargées : un brouillon qui dépassait le film est remis dans ses bornes.
        .task(id: session.montageIsLoaded) { if session.montageIsLoaded { session.fitMontageToFilm() } }
        // Rogner, Durée, Vitesse changent les prises : ce qui est posé suit, en direct (règle 5).
        .onChange(of: session.clips) { _, _ in
            if let modeStart, let mode, [.trim, .duration, .speed].contains(mode) { session.settleMontage(from: modeStart) }
        }
        .onAppear { palette = StudioText.palette(for: session.clips.first.flatMap { session.item($0.itemID)?.preview }) }
        .task(id: isPlaying) { await play() }
        .studioTextEditor(item: $writing) { writing in
            StudioTextEditor(
                layer: writing.layer, palette: palette, backdrop: session.clips.first.flatMap { session.item($0.itemID)?.preview }
            ) { result in finishWriting(writing, result: result) }
        }
    }

    /// La bibliothèque des sons et médias, en feuille : une liste qui se lit dans la langue.
    private var libraryPicker: some View {
        StudioLibraryPicker(center: session.center, onPickSound: { card in
                let piece = session.addReusedSound(card, at: min(playhead, max(total - 0.5, 0)))
                select(.sound(piece.id))
            }, onFile: { url in
                let at = min(playhead, max(total - 0.5, 0))
                // Un long fichier met un instant à se préparer : on le dit.
                bubble = String(localized: "Préparation du son…")
                Task {
                    let piece = await session.addMontageSound(from: url, at: at)
                    if bubble == String(localized: "Préparation du son…") { bubble = nil }
                    if let piece { select(.sound(piece.id)) }
                }
            }) { track in
                let piece = session.addLibrarySound(track, at: min(playhead, max(total - 0.5, 0)))
                select(.sound(piece.id))
            }
            .preferredColorScheme(.dark)
    }

    // MARK: - En haut

    @ViewBuilder
    private var topBar: some View {
        if let mode {
            HStack {
                if mode == .place, isFine {
                    StudioBarWord(title: String(localized: "‹ Placer"), alignment: .leading) { isFine = false }
                } else {
                    StudioBarWord(title: String(localized: "Annuler"), alignment: .leading) { cancelMode() }
                }
                Spacer()
                Text(mode == .place && isFine ? String(localized: "Précis") : mode.label).font(DinizFont.interface(DinizFontSize.bodyLarge, weight: .semibold))
                Spacer()
                StudioBarWord(title: "OK", isBold: true, alignment: .trailing) { commitMode() }
            }
            .buttonStyle(.plain)
            .padding(.horizontal, DinizSpacing.lg)
            .frame(height: 44)
        } else {
            HStack(spacing: 2) {
                Button(action: onBack) { glyph("chevron.left", size: 18, weight: .semibold) }
                    .accessibilityLabel("Revenir aux médias")
                Button { session.undo() } label: { glyph("arrow.uturn.backward") }
                    .disabled(session.undoStack.isEmpty)
                    .opacity(session.undoStack.isEmpty ? 0.35 : 1)
                    .accessibilityLabel("Annuler")
                Button { session.redo() } label: { glyph("arrow.uturn.forward") }
                    .disabled(session.redoStack.isEmpty)
                    .opacity(session.redoStack.isEmpty ? 0.35 : 1)
                    .accessibilityLabel("Rétablir")
                Spacer()
                Text((soundOnly ? String(localized: "Pistes son") : String(localized: "Montage")) + " · " + studioClock(total)).font(DinizFont.interface(DinizFontSize.body, weight: .semibold))
                Spacer()
                if soundOnly {
                    StudioBarWord(title: "OK", isBold: true, isEnabled: !session.sounds.isEmpty, alignment: .trailing, action: onNext)
                } else {
                    StudioBarWord(title: String(localized: "Suivant"), isBold: true, isEnabled: !session.clips.isEmpty, alignment: .trailing, action: onNext)
                }
            }
            .buttonStyle(.plain)
            .padding(.horizontal, DinizSpacing.lg)
            .frame(height: 44)
        }
    }

    /// Une icône de la barre du haut, touchable sur 44 points.
    private func glyph(_ symbol: String, size: CGFloat = 16, weight: Font.Weight = .medium) -> some View {
        Image(systemName: symbol)
            .font(.system(size: size, weight: weight))
            .frame(width: 40, height: 44)
            .contentShape(Rectangle())
    }

    // MARK: - L'aperçu

    @ViewBuilder
    private var preview: some View {
        if soundOnly {
            // La photo sur laquelle la musique jouera (ou une note, pour un morceau sans photo).
            Group {
                if let image = (session.selected ?? session.items.first)?.preview {
                    Image(uiImage: image).resizable().scaledToFit().clipShape(RoundedRectangle(cornerRadius: 10))
                } else if let page = session.draft.pages.first {
                    // Un texte : sa première page, sur laquelle le son jouera.
                    StudioPagePreview(page: page, signature: "", compact: false)
                        .aspectRatio(4 / 5, contentMode: .fit)
                        .clipShape(RoundedRectangle(cornerRadius: 10))
                } else {
                    Image(systemName: "music.note").font(.system(size: 34, weight: .light)).foregroundStyle(.white.opacity(0.5))
                }
            }
            .frame(maxWidth: .infinity, minHeight: 120, maxHeight: .infinity)
            .padding(.horizontal, DinizSpacing.lg)
        } else {
            montagePreview
        }
    }

    private var montagePreview: some View {
        GeometryReader { geo in
            let box = displayedRect(aspect: Self.frameAspect, in: geo.size, fills: false)
            let frame = CGRect(origin: .zero, size: box.size)
            let canEdit = mode == nil || mode == .place
            ZStack {
                currentFrame
                ForEach(session.layers.filter { playhead >= $0.start && playhead < $0.end }) { layer in
                    layerView(layer, frame: frame, canEdit: canEdit)
                }
                StudioDragOverlay(feedback: layerFeedback, rect: frame, canvas: box.size)
                StudioTextCanvas(
                    texts: texts, contentAspect: Self.frameAspect, isEditing: canEdit, selection: $textSelection, time: playhead,
                    snaps: snaps, onChange: { session.scheduleSave() }, onEdit: { if mode == nil { startWriting(layerID: $0) } }
                )
            }
            .coordinateSpace(name: StudioCanvasSpace.name)
            .frame(width: box.width, height: box.height)
            .background(Color.white.opacity(0.06))
            .clipShape(RoundedRectangle(cornerRadius: 10))
            .position(x: box.midX, y: box.midY)
        }
        // L'aperçu prend toute la place que laissent les pistes et les outils.
        .frame(minHeight: 180, maxHeight: .infinity)
    }

    @ViewBuilder
    private var currentFrame: some View {
        if let (index, local) = session.clip(at: playhead), let item = session.item(session.clips[index].itemID) {
            let clip = session.clips[index]
            if item.isVideo, let url = item.videoURL {
                MontageFrameView(frames: frames, url: url, time: clip.edit.trimStart + local * clip.edit.speed, poster: item.preview)
            } else if let image = item.preview {
                Image(uiImage: image).resizable().scaledToFit()
            }
        }
    }

    /// Un élément posé par-dessus : on le glisse, le pince, le tourne ; choisi, son cadre le tourne, l'agrandit, le retire.
    @ViewBuilder
    private func layerView(_ layer: StudioLayer, frame: CGRect, canEdit: Bool) -> some View {
        let image = session.item(layer.itemID)?.preview
        let content = { (scale: Double) in
            Group {
                if let image { Image(uiImage: image).resizable().scaledToFit() } else { Color.white.opacity(0.2).aspectRatio(1, contentMode: .fit) }
            }
            .frame(width: frame.width * scale)
        }
        if canEdit {
            StudioManipulable(
                placement: StudioPlacement(x: layer.x, y: layer.y, scale: layer.width, rotation: layer.rotation),
                rect: frame, canvas: frame.size, isSelected: selection == .layer(layer.id), scaleRange: 0.05...1, snaps: snaps,
                feedback: $layerFeedback,
                onSelect: { select(.layer(layer.id)) },
                onTapSelected: {},
                onCommit: { placed in
                    if mode == nil { session.checkpoint() }
                    update(layer: layer.id) {
                        $0.x = placed.x
                        $0.y = placed.y
                        $0.width = placed.scale
                        $0.rotation = placed.rotation
                    }
                    session.scheduleSave()
                },
                onDelete: { remove { session.layers.removeAll { $0.id == layer.id } } },
                content: content
            )
            .accessibilityLabel("Élément posé par-dessus")
        } else {
            content(layer.width)
                .rotationEffect(.degrees(layer.rotation))
                .position(x: layer.x * frame.width, y: layer.y * frame.height)
                .allowsHitTesting(false)
        }
    }

    /// ▶/⏸, l'instant, la barre de lecture qu'on fait glisser pour revenir en arrière ou avancer, la durée.
    private var playRow: some View {
        HStack(spacing: 10) {
            Button { isPlaying.toggle() } label: {
                Image(systemName: isPlaying ? "pause.fill" : "play.fill").font(.system(size: 16)).frame(width: 36, height: 30)
            }
            .buttonStyle(.plain)
            .accessibilityLabel(isPlaying ? String(localized: "Pause") : (soundOnly ? String(localized: "Écouter les pistes") : String(localized: "Lire le montage")))
            Text(preciseClock(playhead)).font(DinizFont.interface(DinizFontSize.caption, weight: .semibold)).monospacedDigit()
            StudioScrubBar(value: playhead, total: total) { time in
                playhead = time
                // Les sons reprennent au nouvel endroit.
                deck.stop()
            }
            Text(studioClock(total)).font(DinizFont.interface(DinizFontSize.caption)).foregroundStyle(.white.opacity(0.5))
        }
        .padding(.horizontal, DinizSpacing.lg)
        .overlay {
            if let bubble {
                Text(bubble)
                    .font(DinizFont.interface(DinizFontSize.caption, weight: .semibold))
                    .monospacedDigit()
                    .foregroundStyle(Color(dinizHex: 0x0A0A0B))
                    .padding(.horizontal, 8)
                    .padding(.vertical, 3)
                    .background(Capsule().fill(.white))
            }
        }
    }

    private func play() async {
        guard isPlaying else {
            deck.stop()
            return
        }
        if playhead >= total - 0.05 { playhead = 0 }
        var last = Date()
        while isPlaying, !Task.isCancelled {
            try? await Task.sleep(for: .milliseconds(40))
            let now = Date()
            playhead = min(playhead + now.timeIntervalSince(last), total)
            last = now
            // Les pistes Son s'entendent pendant la lecture, avec le son des prises (comme à la sortie).
            if soundOnly {
                deck.sync(session.audibleSounds(at: playhead, solo: soloLane, clipsSpeak: false), files: session.soundFiles, at: playhead)
            } else {
                // Le son des prises et les pistes Son, passés au mixeur, comme au rendu.
                let heard = session.heardMontage(at: playhead, solo: soloLane)
                deck.sync(heard.pieces, files: heard.files, at: playhead, rates: heard.rates)
            }
            if playhead >= total { isPlaying = false }
        }
        deck.stop()
    }

    // MARK: - Les pistes

    private var timeline: some View {
        // Les textes n'ont pas de piste : chacun couvre sa prise et la suit ; on le touche sur l'image pour le changer.
        let dessus = showsLayers ? layerLanes : []
        let textes: [[TextLayer]] = []
        let sons = soundLanes
        let rows = dessus.count + textes.count + sons.count
        return GeometryReader { geo in
            // La tête de lecture reste au milieu ; c'est le film qui glisse dessous (planche M1).
            let centre = geo.size.width / 2
            ZStack(alignment: .topLeading) {
                VStack(alignment: .leading, spacing: laneGap) {
                    ruler
                    ForEach(dessus.indices, id: \.self) { i in lane { ForEach(dessus[i]) { layerBlock($0) } } }
                    ForEach(textes.indices, id: \.self) { i in lane { ForEach(textes[i]) { textBlock($0) } } }
                    if !soundOnly { lane(height: clipHeight) { clipBlocks } }
                    ForEach(sons.indices, id: \.self) { i in lane(height: soundHeight) { ForEach(sons[i]) { soundBlock($0) } } }
                }
                .offset(x: centre - playhead * pointsPerSecond)
                if carried != nil { dropHints(dessus: dessus.count, textes: textes.count) }
                if soundOnly, total > 0 {
                    // Où le son s'arrête : rien n'est entendu après (règle du son 6).
                    let x = centre + CGFloat(total - playhead) * pointsPerSecond
                    Rectangle()
                        .stroke(style: StrokeStyle(lineWidth: 1, dash: [3, 3]))
                        .foregroundStyle(.white.opacity(0.4))
                        .frame(width: 1, height: geo.size.height)
                        .offset(x: x)
                        .allowsHitTesting(false)
                    Text("fin \(studioClock(total))")
                        .font(DinizFont.interface(DinizFontSize.label - 1, weight: .semibold))
                        .fixedSize()
                        .offset(x: x + 4, y: 2)
                        .allowsHitTesting(false)
                }
                Rectangle().fill(.white).frame(width: 2, height: geo.size.height).offset(x: centre - 1).allowsHitTesting(false)
                Circle().fill(.white).frame(width: 9, height: 9).offset(x: centre - 4.5, y: -2).allowsHitTesting(false)
            }
            .frame(width: geo.size.width, height: geo.size.height, alignment: .topLeading)
            .contentShape(Rectangle())
            .onTapGesture { if mode == nil { selection = nil; textSelection = nil } }
            .gesture(
                DragGesture(minimumDistance: 4)
                    .onChanged { value in
                        // Une prise soulevée (appui long) se déplace : le film ne défile pas sous elle.
                        guard lifted == nil else { return }
                        if scrubStart == nil { scrubStart = playhead; isPlaying = false }
                        playhead = min(max((scrubStart ?? 0) - Double(value.translation.width / pointsPerSecond), 0), total)
                    }
                    .onEnded { _ in scrubStart = nil }
            )
            .simultaneousGesture(
                MagnifyGesture()
                    .onChanged { value in
                        if zoomStart == nil { zoomStart = pointsPerSecond }
                        pointsPerSecond = min(max((zoomStart ?? 36) * value.magnification, 8), 240)
                    }
                    .onEnded { _ in zoomStart = nil }
            )
            .clipped()
        }
        .frame(
            height: rulerHeight + laneGap + CGFloat(rows - sons.count) * (trackHeight + laneGap)
                + CGFloat(sons.count) * (soundHeight + laneGap) + (soundOnly ? 0 : clipHeight + laneGap)
        )
        .onGeometryChange(for: CGRect.self) { $0.frame(in: .named("montage")) } action: { timelineFrame = $0 }
        .accessibilityElement(children: .contain)
        .accessibilityLabel("Frise du montage, \(studioClock(playhead)) sur \(studioClock(total))")
        .accessibilityAdjustableAction { direction in
            playhead = min(max(playhead + (direction == .increment ? 1 : -1), 0), total)
        }
    }

    /// En portant une carte du portefeuille : où la déposer (par-dessus, ou dans les prises), à gauche des pistes.
    private func dropHints(dessus: Int, textes: Int) -> some View {
        VStack(alignment: .leading, spacing: laneGap) {
            Color.clear.frame(height: rulerHeight)
            ForEach(0..<dessus, id: \.self) { k in
                hint(k == dessus - 1 ? String(localized: "Dépose ici : par-dessus") : "", height: trackHeight)
            }
            ForEach(0..<textes, id: \.self) { _ in Color.clear.frame(height: trackHeight) }
            hint(String(localized: "Dépose ici : dans les prises"), height: clipHeight)
        }
        .padding(.leading, DinizSpacing.sm)
        .allowsHitTesting(false)
    }

    private func hint(_ text: String, height: CGFloat) -> some View {
        Text(text)
            .font(DinizFont.interface(DinizFontSize.label, weight: .semibold))
            .padding(.horizontal, 6)
            .padding(.vertical, 2)
            .background(Capsule().fill(Color(dinizHex: 0x0A0A0B).opacity(text.isEmpty ? 0 : 0.8)))
            .frame(height: height)
    }

    /// La règle : un trait à chaque pas (une seconde de près, plus large de loin), le temps écrit un pas sur deux.
    private var ruler: some View {
        let step = pointsPerSecond > 90 ? 0.5 : pointsPerSecond > 30 ? 1.0 : pointsPerSecond > 14 ? 2.0 : 5.0
        let marks = Int(total / step) + 1
        return ZStack(alignment: .bottomLeading) {
            ForEach(0..<max(marks, 1), id: \.self) { k in
                let time = Double(k) * step
                let labelled = k % 2 == 0
                Rectangle()
                    .fill(.white.opacity(labelled ? 0.45 : 0.25))
                    .frame(width: 1, height: labelled ? 6 : 3)
                    .offset(x: CGFloat(time) * pointsPerSecond)
                if labelled {
                    Text(studioClock(time))
                        .font(DinizFont.interface(DinizFontSize.label - 1))
                        .monospacedDigit()
                        .foregroundStyle(.white.opacity(0.45))
                        .fixedSize()
                        .frame(width: 40)
                        .offset(x: CGFloat(time) * pointsPerSecond - 20, y: -8)
                }
            }
        }
        .frame(width: max(CGFloat(total) * pointsPerSecond, 1), height: rulerHeight, alignment: .bottomLeading)
    }

    private func lane<Content: View>(height: CGFloat? = nil, @ViewBuilder _ content: () -> Content) -> some View {
        ZStack(alignment: .leading) { content() }
            .frame(width: max(CGFloat(total) * pointsPerSecond, 1), height: height ?? trackHeight, alignment: .leading)
    }

    private var clipBlocks: some View {
        ForEach(Array(session.clips.enumerated()), id: \.element.id) { index, clip in
            let start = session.start(ofClip: index)
            let length = session.duration(of: clip)
            let item = session.item(clip.itemID)
            let isVideo = item?.isVideo == true
            let isSelected = selection == .clip(clip.id)
            let isLifted = lifted == clip.id
            block(length: length, color: isVideo ? Color(dinizHex: 0x7A5B4F) : Color(dinizHex: 0x5F6B7A), isSelected: isSelected, height: clipHeight) {
                HStack(spacing: 3) {
                    Image(systemName: isVideo ? "video.fill" : "photo.fill").font(.system(size: 9))
                    Text(clip.edit.speed != 1 ? "\(studioClock(length)) · \(Self.speedLabel(clip.edit.speed))" : studioClock(length))
                }
                .padding(.horizontal, 5)
                .padding(.vertical, 2)
                .background(Capsule().fill(.black.opacity(0.55)))
                .frame(maxHeight: .infinity, alignment: .top)
                .padding(.top, 4)
            } background: {
                filmstrip(item, clip: clip, width: max(CGFloat(length) * pointsPerSecond, 6))
            }
            .overlay(alignment: .leading) {
                if isSelected, mode == nil { handle(height: clipHeight) { dt in resizeClip(clip.id, by: dt, leading: true) } }
            }
            .overlay(alignment: .trailing) {
                if isSelected, mode == nil { handle(height: clipHeight) { dt in resizeClip(clip.id, by: dt, leading: false) } }
            }
            .scaleEffect(isLifted ? 1.06 : 1)
            .shadow(color: .black.opacity(isLifted ? 0.6 : 0), radius: 6)
            .offset(x: CGFloat(start) * pointsPerSecond + (isLifted ? liftOffset : 0))
            .zIndex(isLifted ? 1 : 0)
            .onTapGesture { select(.clip(clip.id)) }
            // L'appui long déplace la prise ; un simple glissé sur elle fait défiler le film, comme ailleurs.
            .simultaneousGesture(mode == nil ? reorderGesture(clip.id) : nil)
            .accessibilityLabel(isVideo ? String(localized: "Prise \(index + 1), vidéo, \(studioClock(length))") : String(localized: "Prise \(index + 1), photo, \(studioClock(length))"))
            .accessibilityHint("Appui long puis glisser pour la déplacer")
        }
    }

    /// Une prise vidéo comme une pellicule, avec ses vraies images (celles du passage gardé) ; une photo, son image.
    @ViewBuilder
    private func filmstrip(_ item: StudioItem?, clip: StudioClip? = nil, width: CGFloat, height: CGFloat? = nil) -> some View {
        let h = height ?? (clip != nil ? clipHeight : trackHeight)
        if let item, let image = item.preview {
            if item.isVideo, let url = item.videoURL {
                let tile = max(h * 0.62, 18)
                let count = max(1, Int(width / tile) + 1)
                let start = clip?.edit.trimStart ?? item.edit.trimStart
                let speed = clip?.edit.speed ?? 1
                HStack(spacing: 0) {
                    ForEach(0..<count, id: \.self) { k in
                        MontageFrameView(
                            frames: frames, url: url, time: start + Double(CGFloat(k) * tile / pointsPerSecond) * speed, poster: image,
                            fills: true, size: .thumb
                        )
                        .frame(width: tile, height: h)
                        .clipped()
                    }
                }
                .frame(width: width, alignment: .leading)
                .clipped()
                .opacity(clip != nil ? 1 : 0.55)
            } else {
                Image(uiImage: image).resizable().scaledToFill().frame(width: width, height: h).clipped().opacity(clip != nil ? 1 : 0.55)
            }
        }
    }

    private func layerBlock(_ layer: StudioLayer) -> some View {
        let isSelected = selection == .layer(layer.id)
        return block(length: layer.end - layer.start, color: Color(dinizHex: 0x4F6B5B), isSelected: isSelected) {
            HStack(spacing: 3) {
                Image(systemName: session.item(layer.itemID)?.isVideo == true ? "video.fill" : "photo.fill").font(.system(size: 9))
                Text(studioClock(layer.end - layer.start))
            }
        } background: {
            filmstrip(session.item(layer.itemID), width: max(CGFloat(layer.end - layer.start) * pointsPerSecond, 6))
        }
        .overlay(alignment: .leading) { if isSelected, mode == nil { handle { dt in moveEdge(.layer(layer.id), by: dt, leading: true) } } }
        .overlay(alignment: .trailing) { if isSelected, mode == nil { handle { dt in moveEdge(.layer(layer.id), by: dt, leading: false) } } }
        .offset(x: CGFloat(layer.start) * pointsPerSecond)
        .onTapGesture { select(.layer(layer.id)) }
        .gesture(isSelected && mode == nil ? slideGesture(.layer(layer.id)) : nil)
        .accessibilityLabel("Élément par-dessus, de \(studioClock(layer.start)) à \(studioClock(layer.end))")
    }

    private func textBlock(_ text: TextLayer) -> some View {
        let end = text.end > 0 ? text.end : total
        let isSelected = selection == .text(text.id)
        return block(length: end - text.start, color: Color(dinizHex: 0x5B5F7A), isSelected: isSelected) {
            HStack(spacing: 3) {
                Image(systemName: "textformat").font(.system(size: 9, weight: .semibold))
                Text(text.text)
            }
        } background: {
            EmptyView()
        }
        .overlay(alignment: .leading) { if isSelected, mode == nil { handle { dt in moveEdge(.text(text.id), by: dt, leading: true) } } }
        .overlay(alignment: .trailing) { if isSelected, mode == nil { handle { dt in moveEdge(.text(text.id), by: dt, leading: false) } } }
        .offset(x: CGFloat(text.start) * pointsPerSecond)
        .onTapGesture { select(.text(text.id)) }
        .gesture(isSelected && mode == nil ? slideGesture(.text(text.id)) : nil)
        .accessibilityLabel("Texte « \(text.text) », de \(studioClock(text.start)) à \(studioClock(end))")
    }

    private func soundBlock(_ piece: StudioSoundPiece) -> some View {
        let isSelected = selection == .sound(piece.id)
        let shown = max(min(piece.length, total - piece.start), 0.1)
        let width = max(CGFloat(shown) * pointsPerSecond, 6)
        let settings = session.lane(piece.lane)
        let color = Color(dinizHex: Self.laneColors[piece.lane % Self.laneColors.count])
        return block(length: shown, color: color.opacity(settings.muted ? 0.35 : 0.9), isSelected: isSelected, height: soundHeight) {
            HStack(spacing: 3) {
                Image(systemName: piece.volume == 0 || settings.muted ? "speaker.slash" : "music.note").font(.system(size: 9, weight: .semibold))
                Text(session.soundName(piece))
            }
            .frame(maxHeight: .infinity, alignment: .top)
            .padding(.top, 3)
        } background: {
            waveform(piece, width: width)
                .overlay { fadeRamps(piece, width: width) }
        }
        .overlay { if isSelected, mode == nil { volumeLine(piece, width: width) } }
        .overlay(alignment: .leading) { if isSelected, mode == nil { handle(height: soundHeight) { dt in moveEdge(.sound(piece.id), by: dt, leading: true) } } }
        .overlay(alignment: .trailing) { if isSelected, mode == nil { handle(height: soundHeight) { dt in moveEdge(.sound(piece.id), by: dt, leading: false) } } }
        .offset(x: CGFloat(piece.start) * pointsPerSecond, y: laneShift?.id == piece.id ? CGFloat(laneShift?.rows ?? 0) * (soundHeight + laneGap) : 0)
        .zIndex(laneShift?.id == piece.id ? 1 : 0)
        .onTapGesture { select(.sound(piece.id)) }
        .gesture(isSelected && mode == nil ? slideGesture(.sound(piece.id)) : nil)
        .accessibilityLabel("Son « \(session.soundName(piece)) », de \(studioClock(piece.start)) à \(studioClock(piece.end))")
    }

    /// La vraie onde du fichier, sur le passage du morceau (règle du son 3) ; le temps de la lire, une ligne calme.
    private func waveform(_ piece: StudioSoundPiece, width: CGFloat) -> some View {
        let url = session.soundFiles[piece.fileID]?.playableURL
        let peaks = url.flatMap { StudioWaveforms.shared.peaks(for: $0) } ?? []
        let height = soundHeight
        let perPoint = StudioWaveforms.perSecond / Double(pointsPerSecond)
        let offset = piece.offset
        return Canvas { context, size in
            let step: CGFloat = 2.5
            var x: CGFloat = 0
            while x < size.width {
                let index = Int((offset * StudioWaveforms.perSecond) + Double(x) * perPoint)
                let level = peaks.isEmpty ? 0.12 : CGFloat(index < peaks.count ? peaks[index] : 0)
                let h = max(1.5, (size.height - 14) * level)
                context.fill(Path(CGRect(x: x, y: 12 + (size.height - 12 - h) / 2, width: 1.5, height: h)), with: .color(.white.opacity(0.55)))
                x += step
            }
        }
        .frame(width: width, height: height)
    }

    /// Les fondus, dessinés en rampes sombres aux deux bouts du morceau.
    private func fadeRamps(_ piece: StudioSoundPiece, width: CGFloat) -> some View {
        let fadeIn = CGFloat(piece.fadeIn) * pointsPerSecond
        let fadeOut = CGFloat(piece.fadeOut) * pointsPerSecond
        return Canvas { context, size in
            if fadeIn > 0 {
                var path = Path()
                path.move(to: .zero); path.addLine(to: CGPoint(x: fadeIn, y: 0)); path.addLine(to: CGPoint(x: 0, y: size.height)); path.closeSubpath()
                context.fill(path, with: .color(.black.opacity(0.45)))
            }
            if fadeOut > 0 {
                var path = Path()
                path.move(to: CGPoint(x: size.width, y: 0)); path.addLine(to: CGPoint(x: size.width - fadeOut, y: 0))
                path.addLine(to: CGPoint(x: size.width, y: size.height)); path.closeSubpath()
                context.fill(path, with: .color(.black.opacity(0.45)))
            }
        }
        .frame(width: width, height: soundHeight)
        .allowsHitTesting(false)
    }

    /// Le morceau choisi : sa ligne de volume (on la tire vers le haut ou le bas) et ses deux fondus (on tire leurs
    /// pastilles vers l'intérieur), au doigt, comme sur la planche S1b.
    private func volumeLine(_ piece: StudioSoundPiece, width: CGFloat) -> some View {
        let y = soundHeight * (1 - CGFloat(piece.volume) / 100)
        let fadeIn = CGFloat(piece.fadeIn) * pointsPerSecond
        let fadeOut = CGFloat(piece.fadeOut) * pointsPerSecond
        let yellow = Color(dinizHex: 0xFFD66B)
        return ZStack(alignment: .topLeading) {
            Rectangle().fill(yellow).frame(width: max(width - fadeIn - fadeOut, 2), height: 2).offset(x: fadeIn, y: y - 1)
            Capsule().fill(yellow)
                .frame(width: 44, height: 22)
                .overlay(Text("\(piece.volume) %").font(DinizFont.interface(DinizFontSize.label - 1, weight: .bold)).foregroundStyle(Color(dinizHex: 0x0A0A0B)))
                .offset(x: max(min(width / 2 - 22, width - 44), 0), y: y - 11)
                .gesture(
                    DragGesture(minimumDistance: 1, coordinateSpace: .named("montage"))
                        .onChanged { value in
                            if gestureBase == nil { session.checkpoint(); gestureBase = session.montageSnapshot }
                            guard let old = gestureBase?.sounds.first(where: { $0.id == piece.id }),
                                  let index = session.sounds.firstIndex(where: { $0.id == piece.id }) else { return }
                            let level = Double(old.volume) - Double(value.translation.height / soundHeight) * 100
                            session.sounds[index].volume = Int(min(max(level, 0), 100).rounded())
                            bubble = "\(session.sounds[index].volume) %"
                        }
                        .onEnded { _ in end() }
                )
                .accessibilityLabel(String(localized: "Volume du morceau, \(piece.volume) %"))
            fadeKnob(piece, x: fadeIn, leading: true)
            fadeKnob(piece, x: width - fadeOut, leading: false)
        }
        .frame(width: width, height: soundHeight, alignment: .topLeading)
    }

    private func fadeKnob(_ piece: StudioSoundPiece, x: CGFloat, leading: Bool) -> some View {
        Circle().fill(.white).frame(width: 12, height: 12)
            .frame(width: 32, height: 32)
            .contentShape(Rectangle())
            .offset(x: x - 16, y: -16)
            .gesture(
                DragGesture(minimumDistance: 1, coordinateSpace: .named("montage"))
                    .onChanged { value in
                        if gestureBase == nil { session.checkpoint(); gestureBase = session.montageSnapshot }
                        guard let old = gestureBase?.sounds.first(where: { $0.id == piece.id }) else { return }
                        let dt = Double(value.translation.width / pointsPerSecond)
                        let limit = min(old.length / 2, 10)
                        if leading {
                            session.chooseFade(piece.id, fadeIn: StudioSession.onFrame(min(max((old.chosenFadeIn ?? old.fadeIn) + dt, 0), limit)))
                        } else {
                            session.chooseFade(piece.id, fadeOut: StudioSession.onFrame(min(max((old.chosenFadeOut ?? old.fadeOut) - dt, 0), limit)))
                        }
                        if let now = session.sounds.first(where: { $0.id == piece.id }) {
                            bubble = leading ? String(localized: "Fondu d'entrée \(preciseClock(now.fadeIn))") : String(localized: "Fondu de sortie \(preciseClock(now.fadeOut))")
                        }
                    }
                    .onEnded { _ in end() }
            )
            .accessibilityLabel(leading ? String(localized: "Fondu d'entrée") : String(localized: "Fondu de sortie"))
    }

    private func block<Label: View, Background: View>(
        length: Double, color: Color, isSelected: Bool, height: CGFloat? = nil,
        @ViewBuilder label: () -> Label, @ViewBuilder background: () -> Background
    ) -> some View {
        label()
            .font(DinizFont.interface(DinizFontSize.label, weight: .medium))
            .lineLimit(1)
            .padding(.horizontal, 10)
            .frame(width: max(CGFloat(length) * pointsPerSecond - 2, 8), height: height ?? trackHeight, alignment: .leading)
            .background { ZStack(alignment: .leading) { color; background() } }
            .clipShape(RoundedRectangle(cornerRadius: 6))
            .overlay { if isSelected { RoundedRectangle(cornerRadius: 6).strokeBorder(.white, lineWidth: 2.5) } }
            .accessibilityAddTraits(isSelected ? [.isButton, .isSelected] : .isButton)
    }

    /// Une poignée blanche au bord d'un bloc choisi : la tirer allonge ou raccourcit (`dt` : secondes depuis le début
    /// du geste).
    /// Une poignée bouge avec le bord qu'on tire : le glissé se mesure dans le repère fixe de la frise (« montage »),
    /// sinon chaque pas déplacerait le repère de la mesure suivante et le bord avancerait par saccades.
    private func handle(height: CGFloat? = nil, _ onDrag: @escaping (Double) -> Void) -> some View {
        RoundedRectangle(cornerRadius: 2)
            .fill(.white)
            .frame(width: 10, height: height ?? trackHeight)
            .overlay(Capsule().fill(Color(dinizHex: 0x0A0A0B).opacity(0.5)).frame(width: 2, height: 10))
            .contentShape(Rectangle().inset(by: -10))
            .gesture(
                DragGesture(minimumDistance: 1, coordinateSpace: .named("montage"))
                    .onChanged { value in
                        if gestureBase == nil { session.checkpoint(); gestureBase = session.montageSnapshot }
                        onDrag(Double(value.translation.width / pointsPerSecond))
                    }
                    .onEnded { _ in end() }
            )
            .accessibilityHidden(true)
    }

    // MARK: - Les gestes au doigt

    private func begin(_ target: Selection) {
        if gestureBase == nil {
            if mode == nil { session.checkpoint() }
            gestureBase = session.montageSnapshot
        }
        if selection != target { select(target) }
    }

    /// Fin d'un geste : rien n'a changé, il ne laisse pas de trace dans « Annuler ».
    private func end() {
        if let shift = laneShift, let index = session.sounds.firstIndex(where: { $0.id == shift.id }) {
            session.sounds[index].lane = min(max(session.sounds[index].lane + shift.rows, 0), Montage.soundLanes - 1)
        }
        laneShift = nil
        session.fitMontageToFilm()
        // Une piste ne joue pas plus de deux morceaux à la fois : celui qu'on vient de bouger cède la place.
        if case .sound(let id) = selection { session.settleLanes(moved: id) }
        session.settleSoundFades()
        if mode == nil, let base = gestureBase {
            if base == session.montageSnapshot { session.revert(to: base) } else { session.scheduleSave() }
        }
        gestureBase = nil
        bubble = nil
        closeGaps()
        fitMix()
    }

    /// La fin du son le plus long (une minute au plus) : après, il n'y a plus rien.
    private var longest: Double {
        min(((session.sounds.map(\.end).max() ?? 1) * 10).rounded() / 10, session.mixMaxLength)
    }

    /// La musique s'arrête avec le son le plus long ; raccourcie exprès, elle ne le dépasse jamais.
    private func fitMix() {
        guard soundOnly, !session.sounds.isEmpty else { return }
        if !session.mixLengthPinned || session.mixLength > longest { session.mixLength = max(longest, 1) }
        if session.mixLength >= longest - 0.05 { session.mixLengthPinned = false }
        playhead = min(playhead, session.mixLength)
    }

    /// La musique des photos ne laisse aucun silence : chaque son reprend au plus tard là où finit ce qui joue avant
    /// lui (un son peut toujours passer par-dessus un autre).
    private func closeGaps() {
        guard soundOnly else { return }
        let order = session.sounds.indices.sorted { session.sounds[$0].start < session.sounds[$1].start }
        var cursor = 0.0
        for index in order {
            if session.sounds[index].start > cursor + 0.01 { session.sounds[index].start = cursor }
            cursor = max(cursor, session.sounds[index].end)
        }
    }

    /// Un instant se cale sur la tête de lecture, ou sur le début d'une prise, quand on en passe tout près.
    private func snapped(_ time: Double) -> Double {
        // À 3 images près, ou 8 points à l'écran quand on est loin (règle 7).
        let reach = max(Double(8 / pointsPerSecond), 3 / StudioSession.fps)
        // Les repères : la tête de lecture, le début et la fin du film, les bords des prises et des autres éléments
        // (jamais ceux de l'élément qu'on tire : il s'aimanterait à lui-même).
        var marks = [playhead, 0]
        var ownClip: Int?
        if case .clip(let id) = selection { ownClip = session.clips.firstIndex { $0.id == id } }
        if let ownClip {
            // On rogne une prise : la fin du film et tout ce qui la suit bougent avec elle. Seuls comptent la tête de
            // lecture et les débuts des prises d'avant (sinon le bord s'aimanterait à ce qu'il déplace, par sauts).
            marks += (0..<ownClip).map { session.start(ofClip: $0) }
        } else {
            marks.append(total)
            marks += session.clips.indices.map { session.start(ofClip: $0) }
            marks += session.layers.filter { selection != .layer($0.id) }.flatMap { [$0.start, $0.end] }
            marks += session.montageTexts.filter { selection != .text($0.id) }.flatMap { [$0.start, $0.end] }.filter { $0 > 0 }
            marks += session.sounds.filter { selection != .sound($0.id) }.flatMap { [$0.start, $0.end] }
        }
        guard snaps, let mark = marks.min(by: { abs($0 - time) < abs($1 - time) }), abs(mark - time) < reach else {
            lastSnap = nil
            return StudioSession.onFrame(time)
        }
        if lastSnap != mark {
            lastSnap = mark
            snapFeedback.impactOccurred(intensity: 0.6)
        }
        return StudioSession.onFrame(mark)
    }

    private func resizeClip(_ id: UUID, by dt: Double, leading: Bool) {
        guard let base = gestureBase?.clips.first(where: { $0.id == id }), let index = session.clips.firstIndex(where: { $0.id == id }),
              let item = session.item(base.itemID)
        else { return }
        var clip = base
        if item.isVideo {
            let end = base.edit.trimEnd > 0 ? base.edit.trimEnd : item.duration
            if leading {
                clip.edit.trimStart = min(max(base.edit.trimStart + dt * base.edit.speed, 0), max(end - 0.3, 0))
            } else {
                let start = session.start(ofClip: index)
                let length = snapped(start + (end - base.edit.trimStart) / base.edit.speed + dt) - start
                clip.edit.trimEnd = min(max(base.edit.trimStart + length * base.edit.speed, base.edit.trimStart + 0.3), item.duration)
            }
        } else {
            let start = session.start(ofClip: index)
            let length = leading ? base.photoDuration - dt : snapped(start + base.photoDuration + dt) - start
            clip.photoDuration = min(max((length * 10).rounded() / 10, 0.5), 30)
        }
        if item.isVideo {
            clip.edit.trimStart = StudioSession.onFrame(clip.edit.trimStart)
            if clip.edit.trimEnd > 0 { clip.edit.trimEnd = StudioSession.onFrame(clip.edit.trimEnd) }
        }
        session.clips[index] = clip
        if let base = gestureBase { session.settleMontage(from: base) }
        bubble = preciseClock(session.duration(of: clip))
    }

    /// Tirer le bord d'un élément, d'un texte ou d'un son : son début ou sa fin (un son garde son passage du fichier).
    private func moveEdge(_ target: Selection, by dt: Double, leading: Bool) {
        guard let base = gestureBase else { return }
        switch target {
        case .layer(let id):
            guard let old = base.layers.first(where: { $0.id == id }) else { return }
            update(layer: id) {
                if leading {
                    $0.start = min(max(snapped(old.start + dt), 0), old.end - 0.2)
                } else {
                    $0.end = max(min(snapped(old.end + dt), total), old.start + 0.2)
                }
            }
            if let now = session.layers.first(where: { $0.id == id }) { bubble = "\(preciseClock(now.start)) → \(preciseClock(now.end))" }
        case .text(let id):
            guard let old = base.texts.first(where: { $0.id == id }), let index = session.montageTexts.firstIndex(where: { $0.id == id }) else { return }
            let oldEnd = old.end > 0 ? old.end : total
            if leading {
                session.montageTexts[index].start = min(max(snapped(old.start + dt), 0), oldEnd - 0.2)
                session.montageTexts[index].end = oldEnd
            } else {
                session.montageTexts[index].end = max(min(snapped(oldEnd + dt), total), old.start + 0.2)
            }
            let now = session.montageTexts[index]
            bubble = "\(preciseClock(now.start)) → \(preciseClock(now.end > 0 ? now.end : total))"
        case .sound(let id):
            guard let old = base.sounds.first(where: { $0.id == id }), let index = session.sounds.firstIndex(where: { $0.id == id }) else { return }
            let file = session.soundFileDuration(old)
            // Les voisins de piste : on ne les couvre que d'un fondu croisé.
            let bounds = session.edgeBounds(old)
            if leading {
                // Le début avance ou recule dans le fichier : la fin reste en place.
                let start = min(max(snapped(old.start + dt), old.start - old.offset, 0, bounds.earliestStart), old.end - 0.2)
                session.sounds[index].start = start
                session.sounds[index].offset = old.offset + (start - old.start)
                session.sounds[index].length = old.end - start
            } else {
                // Des pistes Son seules : un son s'allonge jusqu'à une minute, la durée suit au lâcher.
                var end = max(min(snapped(old.end + dt), soundOnly ? session.mixMaxLength : total), old.start + 0.2)
                if file > 0 { end = min(end, old.start + file - old.offset) }
                end = max(min(end, bounds.latestEnd), old.start + 0.2)
                session.sounds[index].length = end - old.start
            }
            let now = session.sounds[index]
            bubble = "\(preciseClock(now.start)) → \(preciseClock(now.end))"
        case .clip:
            break
        }
    }

    /// Glisser un élément, un texte ou un son choisi : il se déplace dans le temps, sa durée ne change pas.
    private func slideGesture(_ target: Selection) -> some Gesture {
        DragGesture(minimumDistance: 3, coordinateSpace: .named("montage"))
            .onChanged { value in
                begin(target)
                guard let base = gestureBase else { return }
                let dt = Double(value.translation.width / pointsPerSecond)
                switch target {
                case .layer(let id):
                    guard let old = base.layers.first(where: { $0.id == id }) else { return }
                    let length = old.end - old.start
                    let start = min(max(snapped(old.start + dt), 0), max(total - length, 0))
                    update(layer: id) {
                        $0.start = start
                        $0.end = start + length
                    }
                    bubble = preciseClock(start)
                case .text(let id):
                    guard let old = base.texts.first(where: { $0.id == id }), let index = session.montageTexts.firstIndex(where: { $0.id == id }) else { return }
                    let length = (old.end > 0 ? old.end : total) - old.start
                    let start = min(max(snapped(old.start + dt), 0), max(total - length, 0))
                    session.montageTexts[index].start = start
                    session.montageTexts[index].end = start + length
                    bubble = preciseClock(start)
                case .sound(let id):
                    guard let old = base.sounds.first(where: { $0.id == id }), let index = session.sounds.firstIndex(where: { $0.id == id }) else { return }
                    let start = min(max(snapped(old.start + dt), 0), max(total - 0.2, 0))
                    session.sounds[index].start = start
                    // Vers le haut ou le bas : il passera sur une autre piste du mixeur, au lâcher.
                    let rows = Int((value.translation.height / (soundHeight + laneGap)).rounded())
                    let lane = min(max(old.lane + rows, 0), Montage.soundLanes - 1)
                    laneShift = lane == old.lane ? nil : (id, lane - old.lane)
                    bubble = lane == old.lane ? preciseClock(start) : String(localized: "Piste \(lane + 1)")
                case .clip:
                    break
                }
            }
            .onEnded { _ in end() }
    }

    /// Un appui long sur une prise, puis glisser : elle suit le doigt et change de place dans la piste.
    private func reorderGesture(_ id: UUID) -> some Gesture {
        LongPressGesture(minimumDuration: 0.3)
            .sequenced(before: DragGesture(minimumDistance: 0, coordinateSpace: .named("montage")))
            .onChanged { value in
                guard case .second(true, let drag) = value else { return }
                if lifted == nil {
                    isPlaying = false
                    lifted = id
                    select(.clip(id))
                }
                liftOffset = drag?.translation.width ?? 0
            }
            .onEnded { value in
                defer {
                    lifted = nil
                    liftOffset = 0
                }
                guard case .second(true, let drag?) = value, let from = session.clips.firstIndex(where: { $0.id == id }) else { return }
                let middle = session.start(ofClip: from) + session.duration(of: session.clips[from]) / 2
                    + Double(drag.translation.width / pointsPerSecond)
                var target = session.clips.count - 1
                for index in session.clips.indices where middle < session.start(ofClip: index) + session.duration(of: session.clips[index]) {
                    target = index
                    break
                }
                guard target != from else { return }
                session.checkpoint()
                let before = session.montageSnapshot
                let moved = session.clips.remove(at: from)
                session.clips.insert(moved, at: target)
                session.settleMontage(from: before)
                playhead = session.start(ofClip: target)
                session.scheduleSave()
            }
    }

    /// L'instant sous un point de l'écran (dans l'espace « montage »).
    private func timeAt(x: CGFloat) -> Double {
        let centre = timelineFrame.midX
        return min(max(playhead + Double((x - centre) / pointsPerSecond), 0), total)
    }

    // MARK: - Le portefeuille

    /// Les médias choisis, en cartes : les faire glisser sur une piste, ou toucher pour choisir où les mettre. Les
    /// cartes rétrécissent pour tenir toutes sur une ligne.
    private var wallet: some View {
        GeometryReader { geo in
            let count = CGFloat(session.items.count + 1)
            let width = min(40, (geo.size.width - 2 * DinizSpacing.lg - 6 * (count - 1)) / count)
            HStack(spacing: 6) {
                ForEach(session.items) { item in card(item, width: width) }
                Button { isPicking = true } label: {
                    RoundedRectangle(cornerRadius: 7)
                        .strokeBorder(.white.opacity(0.45), style: StrokeStyle(lineWidth: 1, dash: [3, 3]))
                        .frame(width: width, height: width * 1.25)
                        .overlay(Image(systemName: "plus").font(.system(size: 14, weight: .semibold)))
                }
                .buttonStyle(.plain)
                .disabled(session.items.count >= StudioSession.maxMedia)
                .opacity(session.items.count >= StudioSession.maxMedia ? 0.35 : 1)
                .accessibilityLabel("Ajouter des médias depuis la galerie")
                if session.items.count < 4 {
                    Text("Glisse un média sur une piste")
                        .font(DinizFont.interface(DinizFontSize.label))
                        .foregroundStyle(.white.opacity(0.5))
                        .padding(.leading, 4)
                }
                Spacer(minLength: 0)
            }
            .padding(.horizontal, DinizSpacing.lg)
            .frame(maxHeight: .infinity)
        }
        .frame(height: 60)
    }

    private func card(_ item: StudioItem, width: CGFloat) -> some View {
        let isUsed = session.clips.contains { $0.itemID == item.id } || session.layers.contains { $0.itemID == item.id }
        return ZStack(alignment: .bottomLeading) {
            Group {
                if let image = item.preview { Image(uiImage: image).resizable().scaledToFill() } else { Color.white.opacity(0.15) }
            }
            .frame(width: width, height: width * 1.25)
            .clipShape(RoundedRectangle(cornerRadius: 7))
            .overlay(RoundedRectangle(cornerRadius: 7).strokeBorder(.white.opacity(isUsed ? 0 : 0.6), lineWidth: 1))
            Image(systemName: item.isVideo ? "video.fill" : "photo.fill")
                .font(.system(size: 7))
                .padding(3)
                .background(Circle().fill(.black.opacity(0.55)))
                .padding(2)
        }
        .opacity(carried == item.id ? 0.3 : 1)
        .onTapGesture { askedCard = item.id }
        .gesture(
            DragGesture(minimumDistance: 6, coordinateSpace: .named("montage"))
                .onChanged { value in
                    carried = item.id
                    carriedAt = value.location
                }
                .onEnded { value in
                    drop(item.id, at: value.location)
                    carried = nil
                }
        )
        .accessibilityLabel(item.isVideo ? String(localized: "Vidéo du portefeuille, \(studioClock(item.duration))") : String(localized: "Photo du portefeuille"))
        .accessibilityHint(isUsed ? String(localized: "Déjà dans le montage. Touche pour l'ajouter encore") : String(localized: "Touche pour l'ajouter au montage"))
    }

    @ViewBuilder
    private var carriedGhost: some View {
        if let carried, let image = session.item(carried)?.preview {
            Image(uiImage: image)
                .resizable()
                .scaledToFill()
                .frame(width: 44, height: 55)
                .clipShape(RoundedRectangle(cornerRadius: 7))
                .overlay(RoundedRectangle(cornerRadius: 7).strokeBorder(.white, lineWidth: 1.5))
                .rotationEffect(.degrees(-6))
                .shadow(color: .black.opacity(0.5), radius: 8)
                .position(carriedAt)
                .allowsHitTesting(false)
        }
    }

    /// Lâcher une carte : sur la piste Prises, elle s'insère là ; sur une piste Dessus, elle s'y pose.
    private func drop(_ itemID: UUID, at point: CGPoint) {
        guard timelineFrame.contains(point) else { return }
        // Les pistes du haut (par-dessus, textes) font toutes la même hauteur ; la piste des prises, plus grande, suit.
        let y = point.y - timelineFrame.minY - rulerHeight - laneGap
        let time = timeAt(x: point.x)
        let dessus = layerLanes.count
        let above = CGFloat(dessus + textLanes.count) * (trackHeight + laneGap)
        if y >= 0, y < CGFloat(dessus) * (trackHeight + laneGap) {
            place(itemID, asLayer: true, at: time)
        } else if y >= above, y < above + clipHeight + laneGap {
            place(itemID, asLayer: false, at: time)
        }
    }

    private func place(_ itemID: UUID, asLayer: Bool, at time: Double) {
        guard let item = session.item(itemID) else { return }
        if asLayer ? session.layers.count >= StudioSession.maxLayers : session.clips.count >= StudioSession.maxClips {
            return bubbleFor(asLayer ? String(localized: "\(StudioSession.maxLayers) éléments par-dessus au plus") : String(localized: "\(StudioSession.maxClips) prises au plus"))
        }
        session.checkpoint()
        let before = session.montageSnapshot
        if asLayer, total > 0 {
            let start = min(time, max(total - 0.5, 0))
            let layer = StudioLayer(itemID: item.id, start: start, end: min(start + 3, max(total, start + 0.5)))
            session.layers.append(layer)
            select(.layer(layer.id))
        } else {
            var target = session.clips.count
            for index in session.clips.indices where time < session.start(ofClip: index) + session.duration(of: session.clips[index]) / 2 {
                target = index
                break
            }
            let clip = StudioClip(itemID: item.id, edit: item.edit)
            session.clips.insert(clip, at: target)
            session.settleMontage(from: before)
            playhead = session.start(ofClip: target)
            select(.clip(clip.id))
        }
        session.fitMontageToFilm()
        session.scheduleSave()
    }

    // MARK: - Les outils

    private struct Tool: Identifiable {
        let title: String
        let symbol: String
        let action: () -> Void
        var id: String { title }
    }

    private var scissors: Tool { Tool(title: String(localized: "Couper"), symbol: "scissors") { cut() } }

    @ViewBuilder
    private var tools: some View {
        switch selection {
        case .clip(let id):
            if let index = session.clips.firstIndex(where: { $0.id == id }) {
                let isVideo = session.item(session.clips[index].itemID)?.isVideo == true
                toolRow([
                    scissors,
                    Tool(title: String(localized: "Rogner"), symbol: "crop") { enter(.trim) },
                    isVideo ? Tool(title: String(localized: "Vitesse"), symbol: "gauge.with.dots.needle.50percent") { enter(.speed) } : Tool(title: String(localized: "Durée"), symbol: "timer") { enter(.duration) },
                    Tool(title: String(localized: "Volume"), symbol: "speaker.wave.2") { enter(.volume) },
                    Tool(title: String(localized: "Dupliquer"), symbol: "plus.square.on.square") { duplicate(clip: index) },
                    Tool(title: String(localized: "Retirer"), symbol: "trash") {
                        remove {
                            let before = session.montageSnapshot
                            session.clips.removeAll { $0.id == id }
                            session.settleMontage(from: before)
                        }
                    },
                ].filter { $0.title != String(localized: "Volume") || isVideo })
            }
        case .layer(let id):
            toolRow([
                scissors,
                Tool(title: String(localized: "Placer"), symbol: "arrow.up.and.down.and.arrow.left.and.right") { enter(.place) },
                Tool(title: String(localized: "Dupliquer"), symbol: "plus.square.on.square") { duplicate(layer: id) },
                Tool(title: String(localized: "Retirer"), symbol: "trash") { remove { session.layers.removeAll { $0.id == id } } },
            ])
        case .text(let id):
            toolRow([
                Tool(title: String(localized: "Écrire"), symbol: "character.cursor.ibeam") { startWriting(layerID: id) },
                scissors,
                Tool(title: String(localized: "Style"), symbol: "textformat") { enter(.style) },
                Tool(title: String(localized: "Placer"), symbol: "arrow.up.and.down.and.arrow.left.and.right") { enter(.place) },
                Tool(title: String(localized: "Dupliquer"), symbol: "plus.square.on.square") { duplicate(text: id) },
                Tool(title: String(localized: "Retirer"), symbol: "trash") { remove { session.montageTexts.removeAll { $0.id == id } } },
            ])
        case .sound(let id) where soundOnly:
            toolRow([
                scissors,
                Tool(title: String(localized: "Passage"), symbol: "waveform") { enter(.passage) },
                Tool(title: String(localized: "Volume"), symbol: "speaker.wave.2") { enter(.volume) },
                Tool(title: String(localized: "Ici"), symbol: "arrow.right.to.line") {
                    guard let index = session.sounds.firstIndex(where: { $0.id == id }) else { return }
                    session.checkpoint()
                    session.sounds[index].start = min(playhead, max(total - 0.2, 0))
                    session.scheduleSave()
                },
                Tool(title: String(localized: "Dupliquer"), symbol: "plus.square.on.square") { duplicate(sound: id) },
                Tool(title: String(localized: "Retirer"), symbol: "trash") { remove { session.sounds.removeAll { $0.id == id } } },
            ])
        case .sound(let id):
            toolRow([
                scissors,
                Tool(title: String(localized: "Volume"), symbol: "speaker.wave.2") { enter(.volume) },
                Tool(title: String(localized: "Ici"), symbol: "arrow.right.to.line") {
                    guard let index = session.sounds.firstIndex(where: { $0.id == id }) else { return }
                    session.checkpoint()
                    session.sounds[index].start = min(playhead, max(total - 0.2, 0))
                    session.scheduleSave()
                },
                Tool(title: String(localized: "Dupliquer"), symbol: "plus.square.on.square") { duplicate(sound: id) },
                Tool(title: String(localized: "Retirer"), symbol: "trash") { remove { session.sounds.removeAll { $0.id == id } } },
            ])
        case nil where soundOnly:
            toolRow([
                scissors,
                Tool(title: String(localized: "Son"), symbol: "plus") { isPickingLibrary = true },
                Tool(title: String(localized: "Mixeur"), symbol: "slider.vertical.3") { isMixing = true },
                Tool(title: String(localized: "Durée"), symbol: "timer") { enter(.length) },
            ])
        case nil:
            toolRow([
                scissors,
                Tool(title: String(localized: "Texte"), symbol: "textformat") { startWriting() },
                Tool(title: String(localized: "Son"), symbol: "music.note") { isPickingLibrary = true },
                Tool(title: String(localized: "Mixeur"), symbol: "slider.vertical.3") { isMixing = true },
            ].filter { $0.title != String(localized: "Mixeur") || !session.sounds.isEmpty || session.hasClipSound })
        }
    }

    /// Ce qui est choisi, en une ligne au-dessus de ses outils (planche M1b).
    private var selectionBar: some View {
        HStack(spacing: DinizSpacing.sm) {
            Text(selectionTitle)
                .font(DinizFont.interface(DinizFontSize.caption))
                .foregroundStyle(.white.opacity(0.6))
                .lineLimit(1)
            Spacer(minLength: 0)
            Label("OK", systemImage: "checkmark")
                .font(DinizFont.interface(DinizFontSize.body, weight: .semibold))
                .frame(minHeight: 32)
                .contentShape(Rectangle())
                .onTapGesture {
                    selection = nil
                    textSelection = nil
                }
                .accessibilityAddTraits(.isButton)
        }
        .padding(.horizontal, DinizSpacing.lg)
    }

    private var selectionTitle: String {
        switch selection {
        case .clip(let id):
            guard let index = session.clips.firstIndex(where: { $0.id == id }) else { return "" }
            return String(localized: "Prise \(index + 1) · \(preciseClock(session.duration(of: session.clips[index])))")
        case .layer(let id):
            guard let layer = session.layers.first(where: { $0.id == id }) else { return "" }
            return String(localized: "Par-dessus · \(preciseClock(layer.end - layer.start))")
        case .text(let id):
            guard let text = session.montageTexts.first(where: { $0.id == id }) else { return "" }
            return String(localized: "Texte « \(text.text) »")
        case .sound(let id):
            guard let piece = session.sounds.first(where: { $0.id == id }) else { return "" }
            return String(localized: "Son « \(session.soundName(piece)) » · \(preciseClock(piece.length))")
        case nil:
            return ""
        }
    }

    private func toolRow(_ tools: [Tool]) -> some View {
        HStack(spacing: 0) {
            ForEach(tools) { tool in
                Button(action: tool.action) {
                    VStack(spacing: 4) {
                        Image(systemName: tool.symbol).font(.system(size: 17)).frame(height: 22)
                        Text(tool.title).font(DinizFont.interface(DinizFontSize.label, weight: .medium)).lineLimit(1).minimumScaleFactor(0.7)
                            .padding(.horizontal, 3)
                    }
                    .frame(maxWidth: .infinity, minHeight: 50)
                    .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
            }
        }
        .padding(.horizontal, DinizSpacing.sm)
        .overlay(alignment: .top) { Rectangle().fill(.white.opacity(0.15)).frame(height: 0.5) }
    }

    private func remove(_ change: () -> Void) {
        session.checkpoint()
        change()
        selection = nil
        textSelection = nil
        session.scheduleSave()
    }

    private func duplicate(clip index: Int) {
        guard session.clips.count < StudioSession.maxClips else { return bubbleFor(String(localized: "\(StudioSession.maxClips) prises au plus")) }
        session.checkpoint()
        let before = session.montageSnapshot
        let source = session.clips[index]
        let copy = StudioClip(itemID: source.itemID, edit: source.edit, photoDuration: source.photoDuration)
        session.clips.insert(copy, at: index + 1)
        session.settleMontage(from: before)
        select(.clip(copy.id))
        session.scheduleSave()
    }

    private func duplicate(layer id: UUID) {
        guard let source = session.layers.first(where: { $0.id == id }) else { return }
        guard session.layers.count < StudioSession.maxLayers else { return bubbleFor(String(localized: "\(StudioSession.maxLayers) éléments par-dessus au plus")) }
        session.checkpoint()
        let length = source.end - source.start
        let start = min(source.end, max(total - length, 0))
        let copy = StudioLayer(
            itemID: source.itemID, start: start, end: start + length, x: source.x, y: source.y, width: source.width, rotation: source.rotation
        )
        session.layers.append(copy)
        select(.layer(copy.id))
        session.scheduleSave()
    }

    private func duplicate(text id: UUID) {
        guard let source = session.montageTexts.first(where: { $0.id == id }) else { return }
        guard session.montageTexts.count < StudioSession.maxTexts else { return bubbleFor(String(localized: "\(StudioSession.maxTexts) textes au plus")) }
        session.checkpoint()
        var copy = source
        copy.id = UUID()
        copy.y = min(source.y + 0.08, 0.95)
        session.montageTexts.append(copy)
        select(.text(copy.id))
        session.scheduleSave()
    }

    private func duplicate(sound id: UUID) {
        guard let source = session.sounds.first(where: { $0.id == id }) else { return }
        guard session.sounds.count < StudioSession.maxSounds else { return bubbleFor(String(localized: "\(StudioSession.maxSounds) morceaux de son au plus")) }
        session.checkpoint()
        var copy = source
        copy.id = UUID()
        copy.start = min(source.end, max(total - 0.2, 0))
        session.sounds.append(copy)
        select(.sound(copy.id))
        session.scheduleSave()
    }

    // MARK: - Les ciseaux

    /// Couper sous la tête de lecture ce qui est choisi (sans rien de choisi : la prise qui passe). Les deux morceaux
    /// restent sur la piste, on retire ou déplace celui qu'on veut.
    private func cut() {
        isPlaying = false
        let at = playhead
        switch selection {
        case .clip(let id):
            if let index = session.clips.firstIndex(where: { $0.id == id }) { split(index) }
        case nil where soundOnly:
            // Rien de choisi : le son qui passe sous la tête de lecture.
            guard let piece = session.sounds.first(where: { at > $0.start + 0.1 && at < $0.end - 0.1 }) else {
                return bubbleFor(String(localized: "Place la tête de lecture sur un son"))
            }
            selection = .sound(piece.id)
            cut()
        case nil:
            if let (index, _) = session.clip(at: at) { split(index) }
        case .layer(let id):
            guard let index = session.layers.firstIndex(where: { $0.id == id }) else { return }
            let layer = session.layers[index]
            guard at > layer.start + 0.1, at < layer.end - 0.1 else { return bubbleFor(String(localized: "Place la tête de lecture dans l'élément")) }
            session.checkpoint()
            var second = StudioLayer(
                itemID: layer.itemID, start: at, end: layer.end, x: layer.x, y: layer.y, width: layer.width, rotation: layer.rotation
            )
            second.end = layer.end
            session.layers[index].end = at
            session.layers.insert(second, at: index + 1)
            select(.layer(second.id))
            session.scheduleSave()
        case .text(let id):
            guard let index = session.montageTexts.firstIndex(where: { $0.id == id }) else { return }
            let text = session.montageTexts[index]
            let end = text.end > 0 ? text.end : total
            guard at > text.start + 0.2, at < end - 0.2 else { return bubbleFor(String(localized: "Place la tête de lecture dans le texte")) }
            session.checkpoint()
            var second = text
            second.id = UUID()
            second.start = at
            second.end = end
            session.montageTexts[index].end = at
            session.montageTexts.insert(second, at: index + 1)
            select(.text(second.id))
            session.scheduleSave()
        case .sound(let id):
            guard let index = session.sounds.firstIndex(where: { $0.id == id }) else { return }
            let piece = session.sounds[index]
            guard at > piece.start + 0.1, at < piece.end - 0.1 else { return bubbleFor(String(localized: "Place la tête de lecture dans le son")) }
            session.checkpoint()
            var second = piece
            second.id = UUID()
            second.start = at
            second.offset = piece.offset + (at - piece.start)
            second.length = piece.end - at
            second.fadeIn = 0
            session.sounds[index].length = at - piece.start
            session.sounds[index].fadeOut = 0
            session.sounds.insert(second, at: index + 1)
            select(.sound(second.id))
            session.scheduleSave()
        }
    }

    private func bubbleFor(_ message: String) {
        bubble = message
        Task {
            try? await Task.sleep(for: .seconds(1.6))
            if bubble == message { bubble = nil }
        }
    }

    /// Sépare la prise `index` sous la tête de lecture en deux prises.
    private func split(_ index: Int) {
        guard let (at, local) = session.clip(at: playhead), at == index else { return bubbleFor(String(localized: "Place la tête de lecture dans la prise")) }
        let clip = session.clips[index]
        let length = session.duration(of: clip)
        guard local > 0.05, local < length - 0.05 else { return bubbleFor(String(localized: "Place la tête de lecture dans la prise")) }
        if mode == nil { session.checkpoint() }
        var first = clip
        var second = StudioClip(itemID: clip.itemID, edit: clip.edit, photoDuration: clip.photoDuration)
        if session.item(clip.itemID)?.isVideo == true {
            let cut = clip.edit.trimStart + local * clip.edit.speed
            first.edit.trimEnd = cut
            first.edit.fadeOut = 0
            second.edit.trimStart = cut
            second.edit.fadeIn = 0
        } else {
            first.photoDuration = local
            second.photoDuration = length - local
        }
        session.clips[index] = first
        session.clips.insert(second, at: index + 1)
        selection = .clip(second.id)
        if mode == nil { session.scheduleSave() }
    }

    // MARK: - Les outils en mode

    private func enter(_ new: Mode) {
        isPlaying = false
        isFine = false
        session.checkpoint()
        modeStart = session.montageSnapshot
        mode = new
    }

    /// « Annuler » : le montage revient à l'état d'avant le mode.
    private func cancelMode() {
        if let modeStart { session.revert(to: modeStart) }
        mode = nil
        modeStart = nil
    }

    /// « OK » : on garde les réglages (le mode n'a rien changé : pas de trace dans « Annuler »).
    private func commitMode() {
        if let modeStart, modeStart == session.montageSnapshot { session.revert(to: modeStart) } else { session.scheduleSave() }
        mode = nil
        modeStart = nil
        isFine = false
    }

    @ViewBuilder
    private func modePanel(_ mode: Mode) -> some View {
        Group {
            switch (mode, selection) {
            case (.trim, .clip(let id)?):
                if let index = session.clips.firstIndex(where: { $0.id == id }) { trimPanel(index) }
            case (.duration, .clip(let id)?):
                if let index = session.clips.firstIndex(where: { $0.id == id }) { durationPanel(index) }
            case (.speed, .clip(let id)?):
                if let index = session.clips.firstIndex(where: { $0.id == id }) { speedPanel(index) }
            case (.volume, .clip(let id)?):
                if let index = session.clips.firstIndex(where: { $0.id == id }) { volumePanel(clip: index) }
            case (.volume, .sound(let id)?):
                if let index = session.sounds.firstIndex(where: { $0.id == id }) { volumePanel(sound: index) }
            case (.passage, .sound(let id)?):
                if let index = session.sounds.firstIndex(where: { $0.id == id }) { passagePanel(index) }
            case (.length, _):
                lengthPanel
            case (.place, .layer?), (.place, .text?):
                if isFine { finePanel } else { placePanel }
            case (.style, .text?):
                StudioTextPanel(
                    texts: $session.montageTexts, span: max(total, 0.5), palette: palette, subject: String(localized: "ton montage"),
                    selection: $textSelection, showsDuration: false, onChange: {}, onAdd: { commitMode(); startWriting() }
                )
            default:
                EmptyView()
            }
        }
        .padding(.vertical, DinizSpacing.md)
        .frame(maxWidth: .infinity)
        .background(RoundedRectangle(cornerRadius: 16).fill(.white.opacity(0.07)))
        .padding(.horizontal, DinizSpacing.sm)
    }

    /// Rogner : la prise en gros plan autour de la tête de lecture, le temps au centième, des pas d'une image ou d'une
    /// seconde, puis ce qu'on garde.
    private func trimPanel(_ index: Int) -> some View {
        let start = session.start(ofClip: index)
        let length = session.duration(of: session.clips[index])
        let isInside = playhead > start + 0.05 && playhead < start + length - 0.05
        return VStack(spacing: 10) {
            HStack(spacing: 2) {
                ForEach([-0.6, -0.3, 0, 0.3, 0.6], id: \.self) { offset in
                    zoomFrame(at: playhead + offset)
                        .frame(width: 54, height: 42)
                        .clipped()
                        .overlay { if offset == 0 { Rectangle().fill(.white).frame(width: 2) } }
                }
            }
            .clipShape(RoundedRectangle(cornerRadius: 6))
            Text(preciseClock(playhead)).font(DinizFont.interface(DinizFontSize.workTitle, weight: .semibold)).monospacedDigit()
            HStack {
                step(String(localized: "1 s"), "chevron.left.2") { playhead = max(playhead - 1, start) }
                step(String(localized: "1 image"), "chevron.left") { playhead = max(playhead - 1.0 / 30, start) }
                step(String(localized: "1 image"), "chevron.right") { playhead = min(playhead + 1.0 / 30, start + length) }
                step(String(localized: "1 s"), "chevron.right.2") { playhead = min(playhead + 1, start + length) }
            }
            .padding(.horizontal, DinizSpacing.md)
            HStack(spacing: 8) {
                chip(String(localized: "Garder l'avant"), isOn: false) { trim(index, keepingAfter: false) }
                chip(String(localized: "Couper ici"), isOn: true) { split(index) }
                chip(String(localized: "Garder l'après"), isOn: false) { trim(index, keepingAfter: true) }
            }
            .opacity(isInside ? 1 : 0.4)
            .disabled(!isInside)
            Text(isInside ? String(localized: "Fais glisser la frise jusqu'à l'image voulue.") : String(localized: "Place la tête de lecture dans la prise."))
                .font(DinizFont.interface(DinizFontSize.caption))
                .foregroundStyle(.white.opacity(0.55))
        }
    }

    @ViewBuilder
    private func zoomFrame(at time: Double) -> some View {
        if time >= 0, time <= total, let (index, local) = session.clip(at: time), let item = session.item(session.clips[index].itemID) {
            let clip = session.clips[index]
            if item.isVideo, let url = item.videoURL {
                MontageFrameView(frames: frames, url: url, time: clip.edit.trimStart + local * clip.edit.speed, poster: item.preview, fills: true)
            } else if let image = item.preview {
                Image(uiImage: image).resizable().scaledToFill()
            }
        } else {
            Color.white.opacity(0.06)
        }
    }

    /// Durée d'une photo : une molette au dixième, des durées toutes prêtes, la même pour toutes les photos.
    private func durationPanel(_ index: Int) -> some View {
        let value = session.clips[index].photoDuration
        return VStack(spacing: 10) {
            Text(value.formatted(.number.precision(.fractionLength(1))) + " s")
                .font(DinizFont.interface(28, weight: .semibold))
                .monospacedDigit()
            StudioWheel(
                title: String(localized: "Durée"), value: value, step: 0.1, range: 0.5...30,
                display: value.formatted(.number.precision(.fractionLength(1))) + " s",
                showsTitle: false
            ) { session.clips[index].photoDuration = $0 }
            .padding(.horizontal, DinizSpacing.md)
            HStack(spacing: 8) {
                ForEach([1.0, 2.0, 3.0, 5.0], id: \.self) { preset in
                    chip(String(localized: "\(Int(preset)) s"), isOn: value == preset) { session.clips[index].photoDuration = preset }
                }
                chip(String(localized: "Toutes les photos"), isOn: false) {
                    for k in session.clips.indices where session.item(session.clips[k].itemID)?.isVideo == false {
                        session.clips[k].photoDuration = value
                    }
                }
            }
        }
    }

    /// Passage : quelle partie du fichier joue ce morceau de piste ; la fenêtre glisse sur le fichier entier.
    @ViewBuilder
    private func passagePanel(_ index: Int) -> some View {
        let piece = session.sounds[index]
        let file = session.soundFileDuration(piece)
        VStack(spacing: 10) {
            Text("\(preciseClock(piece.offset)) → \(preciseClock(piece.offset + piece.length))")
                .font(DinizFont.interface(DinizFontSize.bodyLarge, weight: .semibold))
                .monospacedDigit()
            if file > piece.length {
                StudioPassageBand(total: file, window: piece.length, start: piece.offset) { session.sounds[index].offset = $0 }
                    .padding(.horizontal, DinizSpacing.md)
                Text("Fais glisser la fenêtre sur le morceau entier")
                    .font(DinizFont.interface(DinizFontSize.caption))
                    .foregroundStyle(.white.opacity(0.55))
            } else {
                Text(file > 0 ? String(localized: "Le morceau entier joue déjà.") : String(localized: "La durée de ce son n'est pas connue."))
                    .font(DinizFont.interface(DinizFontSize.caption))
                    .foregroundStyle(.white.opacity(0.55))
            }
        }
    }

    /// La durée du son, à la seconde près (jusqu'à une minute sur des photos, un quart d'heure pour un morceau).
    private var lengthPanel: some View {
        let value = session.mixLength
        let display = value.formatted(.number.precision(.fractionLength(1))) + " s"
        return VStack(spacing: 10) {
            Text(display).font(DinizFont.interface(28, weight: .semibold)).monospacedDigit()
            // Raccourcir seulement : jamais au-delà du son le plus long.
            StudioWheel(title: String(localized: "Durée"), value: value, step: 0.5, range: 1...max(longest, 1), display: display, showsTitle: false) {
                session.mixLength = $0
                session.mixLengthPinned = $0 < longest - 0.05
                playhead = min(playhead, $0)
            }
            .padding(.horizontal, DinizSpacing.md)
            if value < longest - 0.05 {
                chip(String(localized: "Jusqu'à la fin du son le plus long · \(preciseClock(longest))"), isOn: false) {
                    session.mixLength = longest
                    session.mixLengthPinned = false
                }
            }
        }
    }

    private func speedPanel(_ index: Int) -> some View {
        let speed = session.clips[index].edit.speed
        return VStack(spacing: 12) {
            Text(Self.speedLabel(speed)).font(DinizFont.interface(28, weight: .semibold))
            HStack(spacing: 8) {
                ForEach([0.5, 1, 1.5, 2], id: \.self) { value in
                    chip(Self.speedLabel(value), isOn: speed == value) { session.clips[index].edit.speed = value }
                }
            }
            Text("La prise dure \(preciseClock(session.duration(of: session.clips[index]))).")
                .font(DinizFont.interface(DinizFontSize.caption))
                .foregroundStyle(.white.opacity(0.6))
        }
    }

    /// Volume et fondus d'une prise vidéo (son d'origine).
    private func volumePanel(clip index: Int) -> some View {
        let edit = session.clips[index].edit
        return volumeControls(
            volume: Double(edit.volume), fadeIn: edit.fadeIn, fadeOut: edit.fadeOut,
            setVolume: { session.clips[index].edit.volume = Int($0) },
            setFadeIn: { session.clips[index].edit.fadeIn = $0 },
            setFadeOut: { session.clips[index].edit.fadeOut = $0 }
        )
    }

    /// Volume et fondus d'un morceau de son.
    private func volumePanel(sound index: Int) -> some View {
        let piece = session.sounds[index]
        return volumeControls(
            volume: Double(piece.volume), fadeIn: piece.fadeIn, fadeOut: piece.fadeOut,
            setVolume: { session.sounds[index].volume = Int($0) },
            setFadeIn: { session.chooseFade(piece.id, fadeIn: $0) },
            setFadeOut: { session.chooseFade(piece.id, fadeOut: $0) }
        )
    }

    private func volumeControls(
        volume: Double, fadeIn: Double, fadeOut: Double, setVolume: @escaping (Double) -> Void,
        setFadeIn: @escaping (Double) -> Void, setFadeOut: @escaping (Double) -> Void
    ) -> some View {
        VStack(spacing: 12) {
            HStack(spacing: 10) {
                Image(systemName: volume == 0 ? "speaker.slash" : "speaker.wave.2").frame(width: 22)
                Slider(value: Binding(get: { volume }, set: setVolume), in: 0...100, step: 5).tint(.white).accessibilityLabel("Volume")
                Text("\(Int(volume)) %")
                    .font(DinizFont.interface(DinizFontSize.caption, weight: .semibold))
                    .monospacedDigit()
                    .frame(width: 44, alignment: .trailing)
            }
            .padding(.horizontal, DinizSpacing.lg)
            fadeRow(String(localized: "fondu.entree", defaultValue: "Entrée"), label: String(localized: "Fondu d'entrée"), value: fadeIn, set: setFadeIn)
            fadeRow(String(localized: "fondu.sortie", defaultValue: "Sortie"), label: String(localized: "Fondu de sortie"), value: fadeOut, set: setFadeOut)
        }
    }

    private func fadeRow(_ title: String, label: String, value: Double, set: @escaping (Double) -> Void) -> some View {
        HStack(spacing: 6) {
            Text(title)
                .font(DinizFont.interface(DinizFontSize.caption, weight: .medium))
                .foregroundStyle(.white.opacity(0.7))
                .lineLimit(1)
                .minimumScaleFactor(0.6)
                .frame(width: 50, alignment: .leading)
            ForEach([0.0, 0.5, 1, 2], id: \.self) { option in
                chip(option == 0 ? String(localized: "Sans fondu") : option.formatted(.number.precision(.fractionLength(0...1))) + " s", isOn: value == option) { set(option) }
            }
        }
        .padding(.horizontal, DinizSpacing.lg)
        .accessibilityElement(children: .contain)
        .accessibilityLabel(label)
    }

    // MARK: - Placer

    /// La place de l'élément ou du texte choisi.
    private var placement: StudioPlacement? {
        switch selection {
        case .layer(let id): session.layers.first { $0.id == id }.map { StudioPlacement(x: $0.x, y: $0.y, scale: $0.width, rotation: $0.rotation) }
        case .text(let id): session.montageTexts.first { $0.id == id }.map { StudioPlacement(x: $0.x, y: $0.y, scale: $0.size, rotation: $0.rotation) }
        default: nil
        }
    }

    private func setPlacement(_ change: (inout StudioPlacement) -> Void) {
        guard var placed = placement else { return }
        change(&placed)
        switch selection {
        case .layer(let id):
            update(layer: id) {
                $0.x = min(max(placed.x, 0), 1)
                $0.y = min(max(placed.y, 0), 1)
                $0.width = min(max(placed.scale, 0.05), 1)
                $0.rotation = placed.rotation
            }
        case .text(let id):
            if let index = session.montageTexts.firstIndex(where: { $0.id == id }) {
                session.montageTexts[index].x = min(max(placed.x, 0), 1)
                session.montageTexts[index].y = min(max(placed.y, 0), 1)
                session.montageTexts[index].size = min(max(placed.scale, 0.02), 0.4)
                session.montageTexts[index].rotation = placed.rotation
            }
        default:
            break
        }
    }

    /// Placer : on manipule l'élément sur l'aperçu (cadre, repères) ; ici, les gestes tout faits, et « Précis ».
    private var placePanel: some View {
        let isLayer = { if case .layer = selection { true } else { false } }()
        return VStack(spacing: 10) {
            Text("Glisse, pince ou tourne sur l'aperçu ; le rond du cadre tourne, le coin agrandit.")
                .font(DinizFont.interface(DinizFontSize.caption))
                .foregroundStyle(.white.opacity(0.6))
                .multilineTextAlignment(.center)
                .padding(.horizontal, DinizSpacing.lg)
            HStack(spacing: 0) {
                placeAction(String(localized: "Centrer"), "align.horizontal.center") { setPlacement { $0.x = 0.5; $0.y = 0.5 } }
                placeAction(String(localized: "Droit"), "rotate.left") { setPlacement { $0.rotation = 0 } }
                if isLayer { placeAction(String(localized: "Plein cadre"), "arrow.up.left.and.arrow.down.right") { setPlacement { $0.x = 0.5; $0.y = 0.5; $0.scale = 1; $0.rotation = 0 } } }
                placeAction(String(localized: "Précis"), "slider.horizontal.3") { isFine = true }
            }
        }
    }

    private func placeAction(_ title: String, _ symbol: String, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            VStack(spacing: 4) {
                Image(systemName: symbol).font(.system(size: 17)).frame(height: 22)
                Text(title).font(DinizFont.interface(DinizFontSize.label, weight: .medium))
            }
            .frame(maxWidth: .infinity, minHeight: 50)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
    }

    /// Précis : une molette par réglage (un cran = 1 % ou 0,5°), les − et + pour le pas le plus fin.
    @ViewBuilder
    private var finePanel: some View {
        if let placed = placement {
            let isText = isTextSelected
            VStack(spacing: 8) {
                StudioWheel(title: String(localized: "Gauche"), value: placed.x * 100, step: 1, range: 0...100, display: String(localized: "\(Int((placed.x * 100).rounded())) %")) { v in
                    setPlacement { $0.x = v / 100 }
                }
                StudioWheel(title: String(localized: "Haut"), value: placed.y * 100, step: 1, range: 0...100, display: String(localized: "\(Int((placed.y * 100).rounded())) %")) { v in
                    setPlacement { $0.y = v / 100 }
                }
                StudioWheel(
                    title: String(localized: "Taille"), value: placed.scale * 100, step: isText ? 0.5 : 1, range: isText ? 2...40 : 5...100,
                    display: "\(Int((placed.scale * 100).rounded()))\(isText ? "" : " %")"
                ) { v in setPlacement { $0.scale = v / 100 } }
                StudioWheel(
                    title: String(localized: "Angle"), value: placed.rotation, step: 0.5, range: -180...180,
                    display: placed.rotation.formatted(.number.precision(.fractionLength(1))) + "°"
                ) { v in setPlacement { $0.rotation = v } }
                HStack {
                    Toggle(isOn: $snaps) {
                        Label("Aimanter", systemImage: "dot.circle.and.hand.point.up.left.fill")
                            .font(DinizFont.interface(DinizFontSize.caption, weight: .medium))
                    }
                    .toggleStyle(.button)
                    .tint(.white)
                    Spacer()
                    Button("Tout remettre") {
                        if let modeStart {
                            let original: StudioPlacement? = {
                                switch selection {
                                case .layer(let id): modeStart.layers.first { $0.id == id }.map { StudioPlacement(x: $0.x, y: $0.y, scale: $0.width, rotation: $0.rotation) }
                                case .text(let id): modeStart.texts.first { $0.id == id }.map { StudioPlacement(x: $0.x, y: $0.y, scale: $0.size, rotation: $0.rotation) }
                                default: nil
                                }
                            }()
                            if let original { setPlacement { $0 = original } }
                        }
                    }
                    .font(DinizFont.interface(DinizFontSize.caption, weight: .medium))
                    .buttonStyle(.plain)
                }
                .padding(.horizontal, DinizSpacing.lg)
            }
        }
    }

    private func step(_ title: String, _ symbol: String, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            VStack(spacing: 2) {
                Image(systemName: symbol).font(.system(size: 15, weight: .semibold))
                Text(title).font(DinizFont.interface(DinizFontSize.label, weight: .medium))
            }
            .frame(maxWidth: .infinity, minHeight: 40)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityLabel(symbol.contains("left") ? (title == String(localized: "1 s") ? String(localized: "Reculer d'une seconde") : String(localized: "Reculer d'une image")) : (title == String(localized: "1 s") ? String(localized: "Avancer d'une seconde") : String(localized: "Avancer d'une image")))
    }

    private func chip(_ title: String, isOn: Bool, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            Text(title)
                .font(DinizFont.interface(DinizFontSize.caption, weight: .semibold))
                .lineLimit(1)
                .foregroundStyle(isOn ? Color(dinizHex: 0x0A0A0B) : .white)
                .padding(.horizontal, 11)
                .frame(height: 30)
                .background(Capsule().fill(isOn ? Color.white : Color.white.opacity(0.14)))
        }
        .buttonStyle(.plain)
        .accessibilityAddTraits(isOn ? .isSelected : [])
    }

    // MARK: - Choisir, rogner, écrire

    private var isTextSelected: Bool { if case .text = selection { true } else { false } }

    /// Choisir un bloc ; pendant un mode, le choix reste celui du mode.
    private func select(_ target: Selection) {
        guard mode == nil else { return }
        isPlaying = false
        selection = target
        if case .text(let id) = target { textSelection = id } else { textSelection = nil }
    }

    private func update(layer id: UUID, _ change: (inout StudioLayer) -> Void) {
        guard let index = session.layers.firstIndex(where: { $0.id == id }) else { return }
        // Sur une copie, remise en place ensuite : le changement peut relire les éléments (l'aimantation le fait) sans
        // toucher à la liste pendant qu'elle est modifiée (accès simultané : Swift arrête l'app).
        var layer = session.layers[index]
        change(&layer)
        session.layers[index] = layer
    }

    /// Garde la prise à partir de la tête de lecture (« Garder l'après ») ou jusqu'à elle (« Garder l'avant »).
    private func trim(_ index: Int, keepingAfter: Bool) {
        guard let (at, local) = session.clip(at: playhead), at == index else { return }
        let length = session.duration(of: session.clips[index])
        guard local > 0.05, local < length - 0.05 else { return }
        if session.item(session.clips[index].itemID)?.isVideo == true {
            let point = session.clips[index].edit.trimStart + local * session.clips[index].edit.speed
            if keepingAfter { session.clips[index].edit.trimStart = point } else { session.clips[index].edit.trimEnd = point }
        } else {
            session.clips[index].photoDuration = max(keepingAfter ? length - local : local, 0.5)
        }
        if keepingAfter { playhead = session.start(ofClip: index) }
    }

    private func startWriting(layerID: UUID? = nil) {
        isPlaying = false
        if layerID == nil, session.montageTexts.count >= StudioSession.maxTexts {
            return bubbleFor(String(localized: "\(StudioSession.maxTexts) textes au plus"))
        }
        let layer = layerID.flatMap { id in session.montageTexts.first { $0.id == id } }
            ?? TextLayer(text: "", style: .simple, y: 0.3, size: 0.08, font: .simple)
        withoutSlide { writing = Writing(layerID: layerID, layer: layer) }
    }

    /// Annulé : rien ne change. Un nouveau texte commence sous la tête de lecture et dure trois secondes ; un texte
    /// vidé est retiré.
    private func finishWriting(_ writing: Writing, result: StudioTextEditor.Result?) {
        withoutSlide { self.writing = nil }
        guard let result else { return }
        let written = result.text.trimmingCharacters(in: .whitespacesAndNewlines)
        func apply(_ layer: inout TextLayer) {
            layer.text = written
            layer.style = result.style
            layer.color = result.color
            layer.font = result.font
            layer.align = result.align
            layer.size = result.size
        }
        if let id = writing.layerID, let index = session.montageTexts.firstIndex(where: { $0.id == id }) {
            session.checkpoint()
            if written.isEmpty {
                session.montageTexts.remove(at: index)
                textSelection = nil
                selection = nil
            } else {
                var text = session.montageTexts[index]
                apply(&text)
                session.montageTexts[index] = text
            }
        } else if !written.isEmpty, total > 0 {
            session.checkpoint()
            // Un nouveau texte couvre la prise sous la tête de lecture, du début à la fin de cette prise.
            var start = min(playhead, max(total - 0.5, 0))
            var end = min(start + 3, max(total, start + 0.5))
            if let (index, _) = session.clip(at: playhead) {
                start = session.start(ofClip: index)
                end = start + session.duration(of: session.clips[index])
            }
            var layer = writing.layer
            layer.id = UUID()
            apply(&layer)
            layer.start = start
            layer.end = end
            session.montageTexts.append(layer)
            select(.text(layer.id))
        } else {
            return
        }
        session.scheduleSave()
    }

    /// Range des blocs qui durent un temps en pistes : deux qui se chevauchent vont sur deux pistes.
    static func pack<T>(_ items: [T], start: (T) -> Double, end: (T) -> Double) -> [[T]] {
        var lanes: [[T]] = []
        var ends: [Double] = []
        for item in items.sorted(by: { start($0) < start($1) }) {
            if let index = ends.firstIndex(where: { $0 <= start(item) + 0.001 }) {
                lanes[index].append(item)
                ends[index] = end(item)
            } else {
                lanes.append([item])
                ends.append(end(item))
            }
        }
        return lanes
    }

    /// Le rangement d'un geste en cours : chaque bloc garde la rangée qu'il avait dans `base` ; un bloc apparu depuis
    /// est rangé après. Sans `base`, le rangement ordinaire.
    static func pack<T: Identifiable>(_ items: [T], frozenOn base: [T]?, start: (T) -> Double, end: (T) -> Double) -> [[T]] {
        guard let base else { return pack(items, start: start, end: end) }
        let rows = pack(base, start: start, end: end)
        var rowOf: [T.ID: Int] = [:]
        for (index, row) in rows.enumerated() { for item in row { rowOf[item.id] = index } }
        var lanes = Array(repeating: [T](), count: rows.count)
        var later: [T] = []
        for item in items {
            if let index = rowOf[item.id] { lanes[index].append(item) } else { later.append(item) }
        }
        return lanes + pack(later, start: start, end: end)
    }

    static func speedLabel(_ speed: Double) -> String {
        switch speed {
        case 0.5: "0,5×"
        case 1.5: "1,5×"
        case 2: "2×"
        default: "1×"
        }
    }
}

/// Une molette : on la fait glisser (un cran = un pas), − et + pour un pas exact, la valeur à droite.
struct StudioWheel: View {
    let title: String
    let value: Double
    let step: Double
    let range: ClosedRange<Double>
    let display: String
    var showsTitle = true
    let onChange: (Double) -> Void
    @State private var base: Double?

    var body: some View {
        HStack(spacing: 6) {
            if showsTitle {
                Text(title).font(DinizFont.interface(DinizFontSize.caption)).foregroundStyle(.white.opacity(0.75))
                    .lineLimit(1).minimumScaleFactor(0.6).frame(width: 50, alignment: .leading)
            }
            nudge("minus") { onChange(clamp(value - step)) }
            Canvas { context, size in
                let spacing: CGFloat = 7
                let shift = CGFloat((value / step).truncatingRemainder(dividingBy: 1)) * spacing
                var x = size.width / 2 - shift
                var k = Int((value / step).rounded(.down))
                while x > 0 { x -= spacing; k -= 1 }
                while x < size.width {
                    let major = k % 5 == 0
                    let height: CGFloat = major ? 16 : 9
                    context.fill(
                        Path(CGRect(x: x, y: (size.height - height) / 2, width: 1, height: height)),
                        with: .color(.white.opacity(major ? 0.6 : 0.28))
                    )
                    x += spacing
                    k += 1
                }
                context.fill(Path(CGRect(x: size.width / 2 - 1, y: 0, width: 2, height: size.height)), with: .color(.white))
            }
            .frame(height: 26)
            .contentShape(Rectangle())
            .gesture(
                DragGesture(minimumDistance: 1)
                    .onChanged { drag in
                        if base == nil { base = value }
                        let cranks = (Double(-drag.translation.width) / 7).rounded()
                        onChange(clamp((base ?? value) + cranks * step))
                    }
                    .onEnded { _ in base = nil }
            )
            nudge("plus") { onChange(clamp(value + step)) }
            Text(display)
                .font(DinizFont.interface(DinizFontSize.caption, weight: .semibold))
                .monospacedDigit()
                .frame(width: 52, alignment: .trailing)
        }
        .accessibilityElement()
        .accessibilityLabel(title)
        .accessibilityValue(display)
        .accessibilityAdjustableAction { direction in onChange(clamp(value + (direction == .increment ? step : -step))) }
    }

    private func clamp(_ v: Double) -> Double { min(max((v / step).rounded() * step, range.lowerBound), range.upperBound) }

    private func nudge(_ symbol: String, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            Image(systemName: symbol)
                .font(.system(size: 11, weight: .bold))
                .frame(width: 24, height: 24)
                .background(RoundedRectangle(cornerRadius: 6).fill(.white.opacity(0.12)))
        }
        .buttonStyle(.plain)
        .buttonRepeatBehavior(.enabled)
    }
}

/// « 0:09,63 » : le temps au centième, pour les réglages fins.
func preciseClock(_ seconds: Double) -> String {
    let value = max(seconds, 0)
    let minutes = Int(value) / 60
    let rest = value - Double(minutes * 60)
    return "\(minutes):" + String(format: "%05.2f", rest).replacingOccurrences(of: ".", with: Locale.current.decimalSeparator ?? ",")
}

/// Les images des vidéos du montage, tirées à l'instant demandé.
///
/// Le décodeur vidéo du téléphone est partagé par tout le système : le saturer fige l'appareil entier (le rapport de
/// l'iPhone le montrait à 1,7 Go). D'où : un seul décodeur par vidéo et par taille, réutilisé ; deux images tirées à
/// la fois au plus ; une demande devenue inutile (la tête de lecture est déjà ailleurs) abandonnée avant de décoder ;
/// une mémoire bornée. Les vignettes de la frise sont petites et espacées d'une demi-seconde.
@MainActor
final class MontageFrames {
    /// Une seule réserve pour toute l'app : l'atelier et l'Aperçu partagent leurs images et leurs décodeurs.
    static let shared = MontageFrames()

    enum Size {
        /// L'aperçu : 720 points de côté au plus, au dixième de seconde.
        case preview
        /// Une vignette de la frise : 160 points, à la demi-seconde.
        case thumb

        var side: CGFloat { self == .preview ? 720 : 160 }
        var step: Double { self == .preview ? 0.1 : 0.5 }
    }

    private let cache = NSCache<NSString, UIImage>()
    private let decoder = MontageFrameDecoder()

    init() {
        cache.totalCostLimit = 64 * 1024 * 1024
    }

    /// L'instant réellement tiré : arrondi au pas de la taille (on ne décode jamais deux fois presque la même image).
    static func slot(_ time: Double, size: Size) -> Double { (time / size.step).rounded() * size.step }

    func image(_ url: URL, at time: Double, size: Size = .preview) -> UIImage? {
        cache.object(forKey: Self.key(url, Self.slot(time, size: size), size))
    }

    func load(_ url: URL, at time: Double, size: Size = .preview) async -> UIImage? {
        let slot = Self.slot(time, size: size)
        let key = Self.key(url, slot, size)
        if let kept = cache.object(forKey: key) { return kept }
        guard !Task.isCancelled, let frame = await decoder.frame(url, at: slot, side: size.side, tolerance: size.step / 2) else { return nil }
        let image = UIImage(cgImage: frame)
        cache.setObject(image, forKey: key, cost: frame.width * frame.height * 4)
        return image
    }

    private static func key(_ url: URL, _ slot: Double, _ size: Size) -> NSString {
        "\(url.lastPathComponent)@\(Int((slot * 10).rounded()))\(size == .thumb ? "v" : "a")" as NSString
    }
}

/// Le tirage des images, hors du fil principal : deux à la fois au plus, un décodeur gardé par vidéo et par taille
/// (huit au plus, les plus anciens libérés).
actor MontageFrameDecoder {
    private var generators: [String: AVAssetImageGenerator] = [:]
    private var order: [String] = []
    private var running = 0
    private var waiting: [CheckedContinuation<Void, Never>] = []
    private let parallel = 2

    func frame(_ url: URL, at time: Double, side: CGFloat, tolerance: Double) async -> CGImage? {
        await enter()
        defer { leave() }
        // Attendu longtemps derrière d'autres : si la demande n'a plus lieu d'être, on ne décode rien.
        guard !Task.isCancelled else { return nil }
        let generator = generator(url, side: side, tolerance: tolerance)
        let at = CMTime(seconds: max(time, 0), preferredTimescale: 600)
        return await withCheckedContinuation { (done: CheckedContinuation<CGImage?, Never>) in
            generator.generateCGImageAsynchronously(for: at) { image, _, _ in done.resume(returning: image) }
        }
    }

    private func generator(_ url: URL, side: CGFloat, tolerance: Double) -> AVAssetImageGenerator {
        let key = "\(url.absoluteString)#\(Int(side))"
        if let kept = generators[key] {
            order.removeAll { $0 == key }
            order.append(key)
            return kept
        }
        let generator = AVAssetImageGenerator(asset: AVURLAsset(url: url))
        generator.appliesPreferredTrackTransform = true
        generator.maximumSize = CGSize(width: side, height: side)
        generator.requestedTimeToleranceBefore = CMTime(seconds: tolerance, preferredTimescale: 600)
        generator.requestedTimeToleranceAfter = CMTime(seconds: tolerance, preferredTimescale: 600)
        generators[key] = generator
        order.append(key)
        if order.count > 8 {
            let oldest = order.removeFirst()
            generators[oldest]?.cancelAllCGImageGeneration()
            generators[oldest] = nil
        }
        return generator
    }

    private func enter() async {
        if running < parallel {
            running += 1
            return
        }
        await withCheckedContinuation { waiting.append($0) }
    }

    private func leave() {
        if waiting.isEmpty {
            running -= 1
        } else {
            waiting.removeFirst().resume()
        }
    }
}

/// L'image d'une vidéo à un instant : la dernière tirée reste affichée le temps de tirer la suivante.
struct MontageFrameView: View {
    let frames: MontageFrames
    let url: URL
    let time: Double
    let poster: UIImage?
    var fills = false
    var size: MontageFrames.Size = .preview
    @State private var shown: UIImage?

    var body: some View {
        // Un vrai conteneur, même vide : sans image encore tirée, la tâche qui la tire doit quand même démarrer.
        ZStack {
            if let image = frames.image(url, at: time, size: size) ?? shown ?? poster {
                if fills {
                    Image(uiImage: image).resizable().scaledToFill()
                } else {
                    Image(uiImage: image).resizable().scaledToFit()
                }
            }
        }
        .task(id: "\(url.lastPathComponent)@\(MontageFrames.slot(time, size: size))") {
            if let image = await frames.load(url, at: time, size: size) { shown = image }
        }
    }
}


/// Le mixeur (planche S3) : une ligne par piste Son, de la couleur de la piste dans la frise. Huit pistes au plus tiennent
/// sur la feuille sans défiler, et se comparent d'un coup d'œil : le curseur de volume, « M » (muette), « S » (seule,
/// pour l'écouter à part, jamais gardé) et « Baisse » (elle s'efface quand la voix ou les prises parlent).
struct StudioMixerSheet: View {
    @Bindable var session: StudioSession
    @Binding var solo: Int?
    @Environment(\.dismiss) private var dismiss

    private var lanes: [Int] {
        let top = session.sounds.map(\.lane).max() ?? 0
        return Array(0...top)
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            HStack(alignment: .firstTextBaseline) {
                Text("Mixeur").font(DinizFont.interface(DinizFontSize.bodyLarge + 2, weight: .semibold))
                Spacer()
                Text("OK")
                    .font(DinizFont.interface(DinizFontSize.bodyLarge, weight: .semibold))
                    .frame(minHeight: 44)
                    .contentShape(Rectangle())
                    .onTapGesture { dismiss() }
                    .accessibilityAddTraits(.isButton)
            }
            .padding(.horizontal, DinizSpacing.xl)
            .padding(.top, DinizSpacing.lg)
            Text("Le volume d'une piste s'ajoute à celui de ses morceaux. « S » fait écouter une piste seule : la publication garde tout.")
                .font(DinizFont.interface(DinizFontSize.caption))
                .foregroundStyle(.white.opacity(0.55))
                .fixedSize(horizontal: false, vertical: true)
                .padding(.horizontal, DinizSpacing.xl)
                .padding(.top, 4)
                .padding(.bottom, DinizSpacing.sm)
            ScrollView {
                VStack(spacing: 0) {
                    // Le son de la vidéo en tête, réglé comme une piste.
                    if session.hasClipSound {
                        row(
                            name: String(localized: "Son de la vidéo"), color: .white, settings: session.clipLane,
                            soloKey: StudioSession.videoLane, change: session.setClipLane
                        )
                    }
                    ForEach(lanes, id: \.self) { lane in
                        row(
                            name: name(lane),
                            color: Color(dinizHex: StudioMontageView.laneColors[lane % StudioMontageView.laneColors.count]),
                            settings: session.lane(lane), soloKey: lane, change: { session.setLane(lane, $0) }
                        )
                    }
                }
                .frame(maxWidth: .infinity, alignment: .leading)
            }
        }
        .foregroundStyle(.white)
    }

    private func name(_ lane: Int) -> String {
        session.sounds.first { $0.lane == lane }.map { session.soundName($0) } ?? String(localized: "Piste \(lane + 1)")
    }

    /// Une ligne du mixeur : une piste Son, ou le son de la vidéo (`soloKey` le désigne pour « S »).
    private func row(
        name: String, color: Color, settings: Montage.SoundLane, soloKey: Int, change: @escaping ((inout Montage.SoundLane) -> Void) -> Void
    ) -> some View {
        VStack(alignment: .leading, spacing: 6) {
            HStack(spacing: 8) {
                Circle().fill(color).frame(width: 10, height: 10)
                Text(name).font(DinizFont.interface(DinizFontSize.body, weight: .semibold)).lineLimit(1)
                Spacer(minLength: 4)
                chip("M", isOn: settings.muted, tint: .white, label: String(localized: "Muette")) {
                    session.checkpoint()
                    change { $0.muted.toggle() }
                }
                chip("S", isOn: solo == soloKey, tint: Color(dinizHex: 0xFFD66B), label: String(localized: "Seule")) {
                    solo = solo == soloKey ? nil : soloKey
                }
                chip(String(localized: "Baisse"), isOn: settings.ducked, tint: .white, label: String(localized: "Baisse sous les autres pistes")) {
                    session.checkpoint()
                    change { $0.ducked.toggle() }
                }
            }
            HStack(spacing: 10) {
                StudioFader(value: Double(settings.volume), color: color, dimmed: settings.muted) { value, isFirst in
                    if isFirst { session.checkpoint() }
                    change { $0.volume = Int(value.rounded()) }
                }
                .frame(height: 26)
                Text("\(settings.volume) %")
                    .font(DinizFont.interface(DinizFontSize.caption, weight: .semibold))
                    .monospacedDigit()
                    .frame(width: 44, alignment: .trailing)
            }
        }
        .padding(.horizontal, DinizSpacing.xl)
        .padding(.vertical, 10)
        .overlay(alignment: .bottom) { Rectangle().fill(.white.opacity(0.08)).frame(height: 0.5) }
        .accessibilityElement(children: .contain)
        .accessibilityLabel(name)
    }

    private func chip(_ title: String, isOn: Bool, tint: Color, label: String, action: @escaping () -> Void) -> some View {
        Text(title)
            .font(DinizFont.interface(DinizFontSize.label, weight: .bold))
            .foregroundStyle(isOn ? Color(dinizHex: 0x0A0A0B) : .white.opacity(0.8))
            .padding(.horizontal, 8)
            .frame(minWidth: 30, minHeight: 28)
            .background(RoundedRectangle(cornerRadius: 7).fill(isOn ? tint : .clear))
            .overlay(RoundedRectangle(cornerRadius: 7).strokeBorder(.white.opacity(isOn ? 0 : 0.35), lineWidth: 1))
            .contentShape(Rectangle())
            .onTapGesture(perform: action)
            .accessibilityLabel(label)
            .accessibilityAddTraits(isOn ? [.isButton, .isSelected] : .isButton)
    }
}

/// Un curseur de 0 à 100, à l'horizontale, au doigt ; `onChange` dit si c'est le début du geste (pour « Annuler »).
struct StudioFader: View {
    let value: Double
    let color: Color
    var dimmed = false
    let onChange: (Double, Bool) -> Void
    @State private var dragging = false

    var body: some View {
        GeometryReader { geo in
            let width = geo.size.width
            let knob: CGFloat = 22
            ZStack(alignment: .leading) {
                Capsule().fill(.white.opacity(0.08)).frame(height: 8)
                Capsule().fill(color.opacity(dimmed ? 0.35 : 1)).frame(width: max((width - knob) * value / 100 + knob / 2, 8), height: 8)
                Circle().fill(.white).frame(width: knob, height: knob)
                    .offset(x: (width - knob) * value / 100)
            }
            .frame(maxHeight: .infinity)
            .contentShape(Rectangle())
            .gesture(
                DragGesture(minimumDistance: 0)
                    .onChanged { drag in
                        let level = min(max((drag.location.x - knob / 2) / (width - knob) * 100, 0), 100)
                        onChange(level, !dragging)
                        dragging = true
                    }
                    .onEnded { _ in dragging = false }
            )
        }
        .accessibilityElement()
        .accessibilityLabel(String(localized: "Volume de la piste"))
        .accessibilityValue("\(Int(value)) %")
        .accessibilityAdjustableAction { direction in onChange(min(max(value + (direction == .increment ? 5 : -5), 0), 100), true) }
    }
}
