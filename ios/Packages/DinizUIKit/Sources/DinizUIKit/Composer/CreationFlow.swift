import AVFoundation
import PhotosUI
import SwiftUI
import UniformTypeIdentifiers
import DinizDomain

/// Création d'une publication en plein écran : choisir, éditer (format, cadre, coupe, son), publier.
struct CreationFlow: View {
    let heading: String
    let domains: [ArtDomain]
    let actionTitle: String
    let isSending: Bool
    let message: String?
    let maxMedia: Int
    let allowsCredits: Bool
    let onSubmit: (ArtDomain?, String, [MediaUpload], [CreditDraft]) -> Void

    @Environment(\.dismiss) private var dismiss
    @State private var model = ComposerModel()
    @State private var picks: [PhotosPickerItem] = []
    @State private var loaded: [String: ComposerItem] = [:]
    @State private var step = Step.choose
    @State private var text = ""
    @State private var toCreatif = false
    @State private var domain: ArtDomain?
    @State private var renderError: String?
    @State private var isPreviewing = false
    @State private var loading: Task<Void, Never>?
    /// Étape d'où l'on a ouvert le son, pour y revenir.
    @State private var soundReturn = Step.edit
    @State private var credits: [CreditDraft] = []
    @State private var isCrediting = false
    @State private var isDescribing = false
    /// Texte alternatif : la description de l'image pour les lecteurs d'écran.
    @State private var altText = ""
    @State private var isCapturing = false


    private enum Step { case choose, edit, sound, publish }

    var body: some View {
        ZStack {
            Color.black.ignoresSafeArea()
            switch step {
            case .choose: choose
            case .edit:
                EditStep(model: model, onBack: { step = .choose }, onSound: { soundReturn = .edit; step = .sound }, onNext: { step = .publish })
            case .sound:
                if model.mixesIntoVideo, let item = model.items.first {
                    SoundStep(item: item, aspect: model.aspect) { step = soundReturn }
                } else {
                    PublicationSoundStep(model: model) { step = soundReturn }
                }
            case .publish: publish
            }
        }
        .preferredColorScheme(.dark)
        .animation(.easeOut(duration: 0.2), value: step)
    }

    // MARK: - 1 · Choisir

    private var choose: some View {
        VStack(spacing: 0) {
            CreationBar(
                leading: String(localized: "Annuler"), title: heading, trailing: String(localized: "Suivant"),
                canAdvance: !model.items.isEmpty && !model.isLoading, onLeading: { dismiss() }, onTrailing: { step = .edit }
            )
            ZStack {
                if let item = model.selected, let image = item.image {
                    Image(uiImage: image).resizable().scaledToFit()
                } else if model.isLoading {
                    ProgressView().tint(.white)
                } else {
                    Text(maxMedia > 1 ? String(localized: "Choisis jusqu'à \(maxMedia) photos ou vidéos") : String(localized: "Choisis une photo ou une vidéo"))
                        .font(DinizFont.interface(DinizFontSize.body))
                        .foregroundStyle(.white.opacity(0.6))
                }
            }
            .frame(maxWidth: .infinity)
            .frame(height: 300)
            .background(Color.white.opacity(0.06))
            if CameraCapture.isAvailable {
                HStack {
                    Spacer()
                    cameraButton
                }
                .padding(.horizontal, DinizSpacing.md)
                .padding(.vertical, DinizSpacing.xs)
            }
            PhotosPicker(
                // Sélection continue : la galerie intégrée transmet chaque toucher, sans bouton « Ajouter ».
                // Les médias pris avec l'appareil comptent dans le maximum.
                selection: $picks, maxSelectionCount: max(maxMedia - model.captured.count, 1), selectionBehavior: .continuousAndOrdered,
                matching: .any(of: [.images, .videos])
            ) { EmptyView() }
                .photosPickerStyle(.inline)
                .photosPickerDisabledCapabilities([.selectionActions])
                .photosPickerAccessoryVisibility(.hidden, edges: .all)
                .ignoresSafeArea(edges: .bottom)
        }
        .onChange(of: picks) { _, new in
            // Seul le dernier chargement compte quand on touche plusieurs médias à la suite.
            loading?.cancel()
            loading = Task {
                let result = await model.load(new, keeping: loaded, limit: maxMedia)
                if !Task.isCancelled { loaded = result }
            }
        }
        .fullScreenCover(isPresented: $isCapturing) {
            Group {
                CameraCapture { capture in
                    Task {
                        await model.add(capture, limit: maxMedia)
                        // Un seul média : la prise remplace le choix fait dans la galerie.
                        if maxMedia == 1 { picks = [] }
                    }
                }
                .ignoresSafeArea()
            }
            .dinizLayer(.work)
        }
    }

    /// Prendre une photo ou une vidéo sur le moment ; grisé quand la publication est complète.
    private var cameraButton: some View {
        let isFull = maxMedia > 1 && model.items.count >= maxMedia
        return Button { isCapturing = true } label: {
            Label("Appareil", systemImage: "camera")
                .font(DinizFont.interface(DinizFontSize.caption))
                .foregroundStyle(.white)
                .padding(.horizontal, DinizSpacing.sm)
                .frame(minHeight: 30)
                .background(Capsule().fill(Color.white.opacity(0.12)))
                .contentShape(Capsule())
        }
        .buttonStyle(.plain)
        .disabled(isFull)
        .opacity(isFull ? 0.4 : 1)
    }

    // MARK: - 3 · Publier

    /// Format de l'aperçu : celui choisi, ou celui du premier média en « Original ».
    private var previewRatio: CGFloat {
        if let ratio = model.aspect.ratio { return ratio }
        guard let size = model.items.first?.size, size.height > 0 else { return 0.8 }
        return size.width / size.height
    }

    private var cleanText: String { text.trimmingCharacters(in: .whitespacesAndNewlines) }
    private var salon: ArtDomain? { toCreatif ? (domain ?? domains.first) : nil }

    private var publish: some View {
        VStack(spacing: 0) {
            CreationBar(leading: "‹", title: String(localized: "Publier"), trailing: nil, canAdvance: false, onLeading: { step = .edit }, onTrailing: {})
            ScrollView {
                VStack(alignment: .leading, spacing: DinizSpacing.lg) {
                    // L'aperçu à gauche (le toucher l'ouvre en plein écran), le texte et son compteur à droite.
                    HStack(alignment: .top, spacing: DinizSpacing.md) {
                        Button { isPreviewing = true } label: {
                            ZStack {
                                Color.white.opacity(0.06)
                                if let image = model.items.first?.image { Image(uiImage: image).resizable().scaledToFill() }
                            }
                            .frame(width: 96, height: 120)
                            .clipShape(RoundedRectangle(cornerRadius: 10))
                            .overlay(alignment: .topTrailing) {
                                if model.items.count > 1 {
                                    Text("1/\(model.items.count)")
                                        .font(DinizFont.interface(DinizFontSize.label, weight: .semibold))
                                        .padding(.horizontal, 6).padding(.vertical, 2)
                                        .background(Capsule().fill(.black.opacity(0.6)))
                                        .padding(6)
                                }
                            }
                        }
                        .buttonStyle(.plain)
                        .accessibilityLabel("Aperçu plein écran")
                        VStack(alignment: .trailing, spacing: 4) {
                            ZStack(alignment: .topLeading) {
                                if text.isEmpty {
                                    Text("Écris un texte…")
                                        .font(DinizFont.interface(DinizFontSize.bodyLarge))
                                        .foregroundStyle(.white.opacity(0.4))
                                        .padding(.top, 8).padding(.leading, 5)
                                        .accessibilityHidden(true)
                                }
                                TextEditor(text: $text)
                                    .font(DinizFont.interface(DinizFontSize.bodyLarge))
                                    .scrollContentBackground(.hidden)
                                    .frame(minHeight: 104)
                                    .accessibilityLabel("Texte de la publication")
                                    .onChange(of: text) { _, value in
                                        if value.count > WorkSubmissionForm.textLimit { text = String(value.prefix(WorkSubmissionForm.textLimit)) }
                                    }
                            }
                            Text("\(text.count) / 2 200")
                                .font(DinizFont.interface(DinizFontSize.label))
                                .foregroundStyle(.white.opacity(0.45))
                        }
                    }
                    .padding(.horizontal, DinizSpacing.lg)
                    .padding(.top, DinizSpacing.sm)
                    if !domains.isEmpty {
                        whereItAppears
                    }
                    VStack(spacing: 0) {
                        if allowsCredits {
                            CreationOption(icon: "person.2", title: String(localized: "Crédits"), detail: creditsSummary ?? String(localized: "Les personnes avec qui tu as créé")) { isCrediting = true }
                        }
                        CreationOption(icon: "music.note", title: String(localized: "Son"), detail: model.soundName ?? String(localized: "Ajouter un son")) {
                            soundReturn = .publish
                            step = .sound
                        }
                        CreationOption(icon: "text.alignleft", title: String(localized: "Décrire l'image"), detail: altText.isEmpty ? String(localized: "Décris l'image pour les personnes aveugles") : altText) {
                            isDescribing = true
                        }
                        CreationOption(icon: "eye", title: String(localized: "Aperçu dans le fil"), detail: String(localized: "Exactement comme on la verra")) { isPreviewing = true }
                    }
                    if let note = renderError ?? message {
                        Text(note)
                            .font(DinizFont.interface(DinizFontSize.body))
                            .foregroundStyle(DinizPalette.auraTextOnMedia)
                            .padding(.horizontal, DinizSpacing.xl)
                    }
                }
                .frame(maxWidth: .infinity, alignment: .leading)
                .foregroundStyle(.white)
            }
            .scrollDismissesKeyboard(.interactively)
            VStack(spacing: DinizSpacing.sm) {
                Rectangle().fill(Color.white.opacity(0.12)).frame(height: 0.5)
                Text(summary)
                    .font(DinizFont.interface(DinizFontSize.caption))
                    .foregroundStyle(.white.opacity(0.55))
                    .padding(.top, DinizSpacing.xs)
                Button { Task { await send() } } label: {
                    Group {
                            if isSending || model.isRendering {
                                HStack(spacing: DinizSpacing.sm) {
                                    ProgressView().tint(.black)
                                    Text(model.isRendering ? String(localized: "Préparation…") : String(localized: "Envoi…"))
                                }
                            } else {
                                Text(actionTitle)
                            }
                        }
                        .font(DinizFont.interface(DinizFontSize.bodyLarge, weight: .semibold))
                        .foregroundStyle(.black)
                        .frame(maxWidth: .infinity, minHeight: 52)
                        .background(RoundedRectangle(cornerRadius: DinizRadius.md).fill(.white))
                    }
                    .buttonStyle(.plain)
                    .disabled(needsText || isSending || model.isRendering)
                    .opacity(needsText ? 0.4 : 1)
                    .padding(.horizontal, DinizSpacing.lg)
                    .padding(.bottom, DinizSpacing.md)
                }
            }
            .fullScreenCover(isPresented: $isPreviewing) {
                Group {
                CreationPreview(model: model, text: cleanText) { isPreviewing = false }
            }
            .dinizLayer(.work)
        }
        .sheet(isPresented: $isCrediting) {
            Group {
                ComposerCreditsSheet(credits: $credits)
                    .presentationDetents([.medium, .large])
                    .preferredColorScheme(.dark)
            }
            .dinizLayer(.work)
        }
        .sheet(isPresented: $isDescribing) {
            Group {
                AltTextSheet(text: $altText)
                    .presentationDetents([.medium])
                    .preferredColorScheme(.dark)
            }
            .dinizLayer(.work)
        }
    }

    /// Le domaine de l'œuvre : publication libre, ou un domaine choisi.
    private var whereItAppears: some View {
        VStack(alignment: .leading, spacing: DinizSpacing.sm) {
            Text("DOMAINE").font(DinizFont.interface(DinizFontSize.label, weight: .medium)).dinizTracking(2).foregroundStyle(.white.opacity(0.45))
            DinizSwitch([false, true], selection: $toCreatif.animation(.easeOut(duration: 0.2))) { $0 ? String(localized: "Choisir un domaine") : String(localized: "Libre") }
            Text(toCreatif ? String(localized: "Son aura compte dans ce domaine, et elle peut entrer en battle.") : String(localized: "Ton profil et le fil Général."))
                .font(DinizFont.interface(DinizFontSize.caption))
                .foregroundStyle(.white.opacity(0.55))
            if toCreatif {
                ScrollView(.horizontal, showsIndicators: false) {
                    HStack(spacing: DinizSpacing.sm) {
                        ForEach(domains) { item in
                            CreationPill(title: item.label, isOn: (domain ?? domains.first) == item) { domain = item }
                        }
                    }
                }
            }
        }
        .padding(.horizontal, DinizSpacing.lg)
    }

    /// Une publication a besoin d'un texte.
    private var needsText: Bool { cleanText.isEmpty }

    /// « Publication libre · 3 médias · 2 personnes créditées »
    private var summary: String {
        let media = model.items.count
        let credited = credits.filter { !$0.handle.isEmpty && !$0.role.isEmpty }.count
        var parts = [salon?.label ?? String(localized: "Publication libre"), media > 1 ? String(localized: "\(media) médias") : String(localized: "1 média")]
        if credited > 0 { parts.append(credited > 1 ? String(localized: "\(credited) personnes créditées") : String(localized: "1 personne créditée")) }
        return parts.joined(separator: " · ")
    }

    private var creditsSummary: String? {
        let named = credits.filter { !$0.handle.isEmpty }
        guard !named.isEmpty else { return nil }
        return named.map { "@\($0.handle.replacingOccurrences(of: "@", with: ""))" }.joined(separator: ", ")
    }

    private func send() async {
        renderError = nil
        do {
            var uploads = try await model.render()
            if let first = uploads.firstIndex(where: { !$0.isSound }) { uploads[first].altText = altText }
            onSubmit(salon, cleanText, uploads, credits.filter { !$0.handle.isEmpty && !$0.role.isEmpty })
        } catch {
            renderError = String(localized: "Les médias n'ont pas pu être préparés. Réessaie.")
        }
    }
}

// MARK: - 2 · Éditer

/// Le média choisi en grand, un format pour tout le carrousel, la bande des médias et les outils.
private struct EditStep: View {
    let model: ComposerModel
    let onBack: () -> Void
    let onSound: () -> Void
    let onNext: () -> Void
    @State private var tool: Tool = .format

    private enum Tool { case format, adjust, trim }

    var body: some View {
        VStack(spacing: DinizSpacing.md) {
            CreationBar(leading: "‹", title: String(localized: "Retouche"), trailing: String(localized: "Suivant"), canAdvance: !model.items.isEmpty, onLeading: onBack, onTrailing: onNext)
            if let item = model.selected {
                CroppedMedia(item: item, aspect: model.aspect, isCropping: tool == .format)
                    .frame(maxWidth: .infinity, maxHeight: .infinity)
                    .padding(.horizontal, DinizSpacing.md)
                    .id(item.id)
                strip
                // Le panneau de l'outil choisi, au-dessus de la barre d'outils.
                Group {
                    switch tool {
                    case .format:
                        VStack(spacing: DinizSpacing.sm) {
                            HStack(spacing: DinizSpacing.xs) {
                                ForEach(MontageAspect.allCases, id: \.self) { aspect in
                                    CreationPill(title: aspect.label, isOn: model.aspect == aspect) { model.aspect = aspect }
                                }
                            }
                            Text("Fais glisser l'image pour la placer dans le cadre")
                                .font(DinizFont.interface(DinizFontSize.caption)).foregroundStyle(.white.opacity(0.6))
                        }
                    case .adjust:
                        VStack(spacing: DinizSpacing.md) {
                            AdjustSlider(title: String(localized: "Lumière"), value: Binding(get: { item.settings.light }, set: { item.settings.light = $0 }))
                            AdjustSlider(title: String(localized: "Contraste"), value: Binding(get: { item.settings.contrast }, set: { item.settings.contrast = $0 }))
                            AdjustSlider(title: String(localized: "Couleurs"), value: Binding(get: { item.settings.colors }, set: { item.settings.colors = $0 }))
                        }
                        .padding(.horizontal, DinizSpacing.xl)
                    case .trim:
                        if item.isVideo {
                            ImageTrack(
                                settings: Binding(get: { item.settings }, set: { item.settings = $0 }),
                                duration: item.duration, position: 0
                            )
                            .padding(.horizontal, DinizSpacing.lg)
                            .colorScheme(.dark)
                        }
                    }
                }
                .frame(minHeight: 96)
                tools(item)
            }
        }
        .onChange(of: model.selected?.isVideo) { _, isVideo in
            // Couper n'existe que pour une vidéo.
            if isVideo == false && tool == .trim { tool = .format }
        }
        .foregroundStyle(.white)
        .padding(.bottom, DinizSpacing.sm)
    }

    /// Bande des médias : toucher pour éditer, glisser l'un sur l'autre pour réordonner.
    private var strip: some View {
        ScrollView(.horizontal, showsIndicators: false) {
            HStack(spacing: DinizSpacing.xs) {
                ForEach(model.items) { item in
                    let on = item.id == model.selected?.id
                    ZStack(alignment: .bottomLeading) {
                        Color.white.opacity(0.1)
                        if let image = item.image { Image(uiImage: image).resizable().scaledToFill() }
                        if item.isVideo {
                            Text(clock(item.settings.length))
                                .font(DinizFont.interface(DinizFontSize.label, weight: .semibold))
                                .padding(3)
                                .shadow(radius: 2)
                        }
                    }
                    .frame(width: 48, height: 64)
                    .clipShape(RoundedRectangle(cornerRadius: 6))
                    .overlay(RoundedRectangle(cornerRadius: 6).strokeBorder(.white, lineWidth: on ? 2 : 0))
                    .onTapGesture { model.selectedID = item.id }
                    .draggable(item.id.uuidString)
                    .dropDestination(for: String.self) { ids, _ in
                        guard let id = ids.first.flatMap(UUID.init(uuidString:)),
                              let from = model.items.firstIndex(where: { $0.id == id }),
                              let to = model.items.firstIndex(where: { $0.id == item.id }) else { return false }
                        withAnimation { model.move(id, by: to - from) }
                        return true
                    }
                    .accessibilityLabel(item.isVideo ? String(localized: "Vidéo") : String(localized: "Photo"))
                    .accessibilityAddTraits(on ? .isSelected : [])
                }
            }
            .padding(.horizontal, DinizSpacing.lg)
        }
        .frame(height: 68)
    }

    /// Barre d'outils : une icône ronde par outil, pleine quand il est ouvert.
    private func tools(_ item: ComposerItem) -> some View {
        HStack {
            toolButton(String(localized: "Format"), "crop", on: tool == .format) { tool = .format }
            if item.isVideo { toolButton(String(localized: "Couper"), "scissors", on: tool == .trim) { tool = .trim } }
            toolButton(String(localized: "Ajuster"), "sun.max", on: tool == .adjust) { tool = .adjust }
            toolButton(String(localized: "Son"), "music.note", on: model.soundName != nil, action: onSound)
            if model.items.count > 1 { toolButton(String(localized: "Retirer"), "trash", on: false) { withAnimation { model.remove(item.id) } } }
        }
        .padding(.horizontal, DinizSpacing.md)
        .padding(.top, DinizSpacing.sm)
        .overlay(alignment: .top) { Rectangle().fill(Color.white.opacity(0.12)).frame(height: 0.5) }
    }

    private func toolButton(_ title: String, _ icon: String, on: Bool, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            VStack(spacing: 6) {
                Image(systemName: icon)
                    .font(.system(size: 18, weight: .medium))
                    .foregroundStyle(on ? .black : .white)
                    .frame(width: 44, height: 44)
                    .background(Circle().fill(on ? Color.white : Color.white.opacity(0.12)))
                Text(title).font(DinizFont.interface(DinizFontSize.label)).foregroundStyle(.white.opacity(on ? 1 : 0.6))
            }
            .frame(maxWidth: .infinity)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityAddTraits(on ? .isSelected : [])
    }
}

/// Un réglage de −1 à 1, centré sur 0 (inchangé) ; un double toucher le remet à zéro.
private struct AdjustSlider: View {
    let title: String
    @Binding var value: Double

    var body: some View {
        VStack(spacing: 4) {
            HStack {
                Text(title)
                Spacer()
                Text(value == 0 ? "0" : String(format: "%+d", Int((value * 100).rounded())))
                    .foregroundStyle(.white.opacity(0.6))
                    .monospacedDigit()
            }
            .font(DinizFont.interface(DinizFontSize.caption))
            Slider(value: $value, in: -1...1)
                .tint(.white)
                .onTapGesture(count: 2) { value = 0 }
                .accessibilityLabel(title)
        }
    }
}

/// Le média dans le cadre du format : la photo se déplace au doigt ; la vidéo joue, coupée et cadrée comme publiée.
private struct CroppedMedia: View {
    let item: ComposerItem
    let aspect: MontageAspect
    let isCropping: Bool
    @State private var drag: CGSize = .zero

    var body: some View {
        GeometryReader { geometry in
            let ratio = aspect.ratio ?? item.size.width / max(item.size.height, 1)
            let frame = fit(ratio: ratio, in: geometry.size)
            let fill = max(frame.width / max(item.size.width, 1), frame.height / max(item.size.height, 1))
            let shown = CGSize(width: item.size.width * fill, height: item.size.height * fill)
            let slack = CGSize(width: shown.width - frame.width, height: shown.height - frame.height)
            ZStack {
                if item.isVideo {
                    ComposedVideo(item: item, aspect: aspect)
                } else if let image = item.image {
                    Image(uiImage: image)
                        .resizable()
                        .brightness(item.settings.light * 0.25)
                        .contrast(1 + item.settings.contrast * 0.5)
                        .saturation(1 + item.settings.colors)
                        .frame(width: shown.width, height: shown.height)
                        .offset(
                            x: -item.settings.cropX * slack.width / 2 + drag.width,
                            y: -item.settings.cropY * slack.height / 2 + drag.height
                        )
                }
                if isCropping { CropGrid() }
            }
            .frame(width: frame.width, height: frame.height)
            .clipped()
            .contentShape(Rectangle())
            .gesture(isCropping ? DragGesture()
                .onChanged { drag = $0.translation }
                .onEnded { value in
                    if slack.width > 1 { item.settings.cropX = clamp(item.settings.cropX - 2 * value.translation.width / slack.width) }
                    if slack.height > 1 { item.settings.cropY = clamp(item.settings.cropY - 2 * value.translation.height / slack.height) }
                    drag = .zero
                } : nil)
            .frame(maxWidth: .infinity, maxHeight: .infinity)
        }
    }

    private func fit(ratio: CGFloat, in size: CGSize) -> CGSize {
        size.width / max(size.height, 1) > ratio
            ? CGSize(width: size.height * ratio, height: size.height)
            : CGSize(width: size.width, height: size.width / ratio)
    }

    private func clamp(_ value: Double) -> Double { min(max(value, -1), 1) }
}

/// Grille des tiers pendant le cadrage.
private struct CropGrid: View {
    var body: some View {
        GeometryReader { geometry in
            Path { path in
                for i in 1...2 {
                    let x = geometry.size.width * CGFloat(i) / 3, y = geometry.size.height * CGFloat(i) / 3
                    path.move(to: CGPoint(x: x, y: 0)); path.addLine(to: CGPoint(x: x, y: geometry.size.height))
                    path.move(to: CGPoint(x: 0, y: y)); path.addLine(to: CGPoint(x: geometry.size.width, y: y))
                }
            }
            .stroke(.white.opacity(0.5), lineWidth: 0.5)
        }
        .allowsHitTesting(false)
    }
}

/// Vidéo composée en direct (coupe, cadre, son) : on voit et entend ce qui sera publié.
struct ComposedVideo: View {
    let item: ComposerItem
    let aspect: MontageAspect
    @State private var player = AVQueuePlayer()
    @State private var looper: AVPlayerLooper?
    @State private var composer: MontageComposer?
    @State private var isPlaying = true

    /// Ce qui oblige à recomposer la vidéo ; la lumière, le contraste et les couleurs se changent sans la relancer.
    private struct Key: Equatable { let settings: MontageSettings; let aspect: MontageAspect }

    var body: some View {
        MontagePlayerView(player: player)
            .overlay {
                if !isPlaying {
                    Image(systemName: "play.fill").font(.system(size: 30)).foregroundStyle(.white.opacity(0.9)).allowsHitTesting(false)
                }
            }
            .onTapGesture {
                isPlaying.toggle()
                if isPlaying { player.play() } else { player.pause() }
            }
            .task(id: Key(settings: item.settings.framing, aspect: aspect)) { await rebuild() }
            .onChange(of: [item.settings.light, item.settings.contrast, item.settings.colors]) { recolor() }
            .onDisappear { player.pause() }
    }

    /// Nouveaux réglages de couleur, appliqués à la vidéo qui joue, sans la reprendre au début.
    private func recolor() {
        guard let composer, let looper else { return }
        var settings = item.settings
        settings.aspect = aspect
        let video = composer.video(for: settings)
        for replica in looper.loopingPlayerItems { replica.videoComposition = video }
    }

    private func rebuild() async {
        guard let file = item.file else { return }
        try? await Task.sleep(for: .milliseconds(120))
        guard !Task.isCancelled else { return }
        var settings = item.settings
        settings.aspect = aspect
        guard let composer = try? await MontageComposer(
            source: AVURLAsset(url: file), sound: settings.soundURL.map { AVURLAsset(url: $0) }, settings: settings
        ) else { return }
        self.composer = composer
        let template = AVPlayerItem(asset: composer.asset)
        template.videoComposition = composer.video
        template.audioMix = composer.audio
        player.removeAllItems()
        looper = AVPlayerLooper(player: player, templateItem: template)
        if isPlaying { player.play() }
    }
}

// MARK: - Son (vidéo seule)

/// Le son ajouté, calé en direct sur l'image, et les deux volumes.
private struct SoundStep: View {
    let item: ComposerItem
    let aspect: MontageAspect
    let onDone: () -> Void
    @State private var isPicking = false
    @State private var soundName = ""
    @State private var soundDuration: Double = 0
    @State private var levels: [Float] = []
    @State private var message: String?

    var body: some View {
        VStack(spacing: DinizSpacing.md) {
            CreationBar(leading: nil, title: String(localized: "Son"), trailing: "OK", canAdvance: true, onLeading: {}, onTrailing: onDone)
            ComposedVideo(item: item, aspect: aspect)
                .clipShape(RoundedRectangle(cornerRadius: DinizRadius.md))
                .frame(maxWidth: .infinity, maxHeight: .infinity)
                .padding(.horizontal, DinizSpacing.md)
            VStack(alignment: .leading, spacing: DinizSpacing.sm) {
                if item.settings.soundURL != nil {
                    Text("\(soundName) · fais glisser pour caler")
                        .font(DinizFont.interface(DinizFontSize.caption)).foregroundStyle(.white.opacity(0.6))
                    SoundTrack(
                        settings: Binding(get: { item.settings }, set: { item.settings = $0 }),
                        sourceDuration: item.duration, soundDuration: soundDuration, levels: levels, position: 0
                    )
                    .colorScheme(.dark)
                }
                HStack(spacing: DinizSpacing.xs) {
                    CreationPill(title: String(localized: "Mes sons"), isOn: item.settings.soundURL != nil) { isPicking = true }
                    CreationPill(title: String(localized: "Sans son ajouté"), isOn: item.settings.soundURL == nil) { item.settings.soundURL = nil }
                }
                volume(String(localized: "Son de la vidéo"), value: Binding(get: { item.settings.originalVolume }, set: { item.settings.originalVolume = $0 }))
                if item.settings.soundURL != nil {
                    volume(String(localized: "Son ajouté"), value: Binding(get: { item.settings.soundVolume }, set: { item.settings.soundVolume = $0 }))
                }
                if let message { Text(message).font(DinizFont.interface(DinizFontSize.body)).foregroundStyle(DinizPalette.auraTextOnMedia) }
            }
            .padding(.horizontal, DinizSpacing.lg)
        }
        .foregroundStyle(.white)
        .padding(.bottom, DinizSpacing.md)
        .fileImporter(isPresented: $isPicking, allowedContentTypes: [.audio]) { result in
            if case .success(let url) = result { Task { await add(url) } }
        }
    }

    private func volume(_ title: String, value: Binding<Float>) -> some View {
        HStack(spacing: DinizSpacing.md) {
            Text(title).font(DinizFont.interface(DinizFontSize.body)).frame(width: 120, alignment: .leading)
            Slider(value: value, in: 0...1).tint(.white).accessibilityLabel(title)
        }
    }

    private func add(_ picked: URL) async {
        let scoped = picked.startAccessingSecurityScopedResource()
        defer { if scoped { picked.stopAccessingSecurityScopedResource() } }
        let copy = FileManager.default.temporaryDirectory.appendingPathComponent("son-\(UUID().uuidString).\(picked.pathExtension)")
        do {
            try FileManager.default.copyItem(at: picked, to: copy)
            let length = try await AVURLAsset(url: copy).load(.duration).seconds
            guard length > 0 else { throw MontageError.unreadable }
            soundDuration = length
            soundName = picked.deletingPathExtension().lastPathComponent
            levels = await MontageWaveform.levels(of: copy, count: 160)
            item.settings.soundURL = copy
            item.settings.soundStart = 0
            message = nil
        } catch {
            message = String(localized: "Ce son ne peut pas être lu.")
        }
    }
}

// MARK: - Aperçu

/// La publication en plein écran, comme dans le fil : on fait défiler le carrousel.
private struct CreationPreview: View {
    let model: ComposerModel
    let text: String
    let onClose: () -> Void

    var body: some View {
        ZStack(alignment: .bottomLeading) {
            Color.black.ignoresSafeArea()
            TabView {
                ForEach(model.items) { item in
                    CroppedMedia(item: item, aspect: model.aspect, isCropping: false)
                }
            }
            .tabViewStyle(.page(indexDisplayMode: model.items.count > 1 ? .always : .never))
            .ignoresSafeArea()
            LinearGradient(colors: [.clear, .black.opacity(0.7)], startPoint: .center, endPoint: .bottom)
                .ignoresSafeArea().allowsHitTesting(false)
            Text(text)
                .font(DinizFont.oeuvre(DinizFontSize.workTitle))
                .foregroundStyle(.white)
                .lineLimit(3)
                .padding(DinizSpacing.xl)
                .padding(.bottom, DinizSpacing.xl)
                .allowsHitTesting(false)
        }
        .overlay(alignment: .topLeading) {
            Button(action: onClose) {
                Image(systemName: "chevron.left").font(.system(size: 18, weight: .semibold)).foregroundStyle(.white)
                    .frame(width: 44, height: 44)
            }
            .accessibilityLabel("Retour")
            .padding(DinizSpacing.sm)
        }
        .preferredColorScheme(.dark)
    }
}

// MARK: - Éléments

/// Barre du haut : action de gauche, titre, action de droite.
private struct CreationBar: View {
    let leading: String?
    let title: String
    let trailing: String?
    let canAdvance: Bool
    let onLeading: () -> Void
    let onTrailing: () -> Void

    var body: some View {
        HStack {
            Group {
                if let leading {
                    Button(action: onLeading) {
                        if leading == "‹" {
                            Image(systemName: "chevron.left")
                                .font(.system(size: 18, weight: .semibold))
                                .frame(width: 40, height: 40)
                                .background(Circle().fill(Color.white.opacity(0.12)))
                        } else {
                            Text(leading)
                        }
                    }
                    .accessibilityLabel(leading == "‹" ? String(localized: "Retour") : leading)
                }
            }
            .frame(width: 90, alignment: .leading)
            Spacer()
            Text(title).font(DinizFont.interface(DinizFontSize.bodyLarge, weight: .semibold))
            Spacer()
            Group {
                if let trailing {
                    Button(trailing, action: onTrailing).fontWeight(.semibold).disabled(!canAdvance).opacity(canAdvance ? 1 : 0.4)
                }
            }
            .frame(width: 90, alignment: .trailing)
        }
        .font(DinizFont.interface(DinizFontSize.bodyLarge))
        .foregroundStyle(.white)
        .padding(.horizontal, DinizSpacing.lg)
        .frame(height: 52)
    }
}

/// Ligne d'option : icône, titre, détail éventuel, chevron.
private struct CreationOption: View {
    let icon: String
    let title: String
    let detail: String?
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            HStack(spacing: DinizSpacing.lg) {
                Image(systemName: icon).font(.system(size: 20)).frame(width: 28)
                VStack(alignment: .leading, spacing: 2) {
                    Text(title).font(DinizFont.interface(DinizFontSize.bodyLarge))
                    if let detail {
                        Text(detail).font(DinizFont.interface(DinizFontSize.body)).foregroundStyle(.white.opacity(0.55)).lineLimit(1)
                    }
                }
                Spacer()
                Image(systemName: "chevron.right").font(.system(size: 15, weight: .semibold)).opacity(0.6)
            }
            .padding(.horizontal, DinizSpacing.xl)
            .padding(.vertical, DinizSpacing.lg)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
    }
}

/// Bande qui sépare les groupes d'options.
private struct CreationBand: View {
    var body: some View {
        Rectangle().fill(Color.white.opacity(0.08)).frame(height: 6).padding(.vertical, DinizSpacing.xs)
    }
}

/// Texte alternatif : décrire l'image pour les personnes aveugles ou malvoyantes.
struct AltTextSheet: View {
    @Binding var text: String
    /// Le rappel avant de publier : « Publier » (avec ou sans description) referme la feuille et publie.
    var onPublish: (() -> Void)?
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        NavigationStack {
            VStack(alignment: .leading, spacing: DinizSpacing.md) {
                Text("Ce texte est lu aux personnes aveugles ou malvoyantes à la place de l'image. Décris ce qu'on y voit.")
                    .font(DinizFont.interface(DinizFontSize.body))
                    .foregroundStyle(.white.opacity(0.6))
                TextField("Des vagues frappent des rochers au coucher du soleil…", text: $text, axis: .vertical)
                    .lineLimit(3...8)
                    .font(DinizFont.interface(DinizFontSize.bodyLarge))
                    .padding(DinizSpacing.md)
                    .background(RoundedRectangle(cornerRadius: 12).fill(Color.white.opacity(0.08)))
                    .onChange(of: text) { _, value in if value.count > 1000 { text = String(value.prefix(1000)) } }
                Spacer()
            }
            .padding(DinizSpacing.xl)
            .navigationTitle("Décrire l'image")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .confirmationAction) {
                    if let onPublish {
                        let empty = text.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
                        DinizBarWord(verbatim: empty ? String(localized: "Publier sans") : String(localized: "Publier"), isBold: true) {
                            dismiss()
                            onPublish()
                        }
                    } else {
                        DinizBarWord("OK", isBold: true) { dismiss() }
                    }
                }
                .dinizPlain()
            }
        }
        .tint(.white)
        // Opaque, comme les autres feuilles du studio : le texte reste lisible sur une œuvre claire ou vive.
        .presentationBackground(Color(dinizHex: 0x141416))
    }
}

/// Crédits de la publication : @identifiant et rôle (« au son », « à l'image »…).
struct ComposerCreditsSheet: View {
    @Binding var credits: [CreditDraft]
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        NavigationStack {
            List {
                Section {
                    HStack(alignment: .top, spacing: DinizSpacing.sm) {
                        AuraSparkleShape().fill(DinizPalette.auraTextOnMedia).frame(width: 12, height: 12).padding(.top, 3)
                        Text("Chaque personne créditée confirme. Tant qu'elle n'a pas confirmé, son nom s'affiche en attente.")
                            .font(DinizFont.interface(DinizFontSize.body))
                            .foregroundStyle(.white.opacity(0.85))
                    }
                    .accessibilityElement(children: .combine)
                }
                ForEach(credits.indices, id: \.self) { index in
                    VStack(spacing: DinizSpacing.sm) {
                        DinizPersonField(handle: $credits[index].handle)
                        TextField("rôle (au son…)", text: $credits[index].role)
                            .padding(.horizontal, DinizSpacing.md)
                            .frame(minHeight: 44)
                            .background(RoundedRectangle(cornerRadius: 12).fill(DinizPalette.surface))
                    }
                    .listRowSeparator(.hidden)
                }
                .onDelete { credits.remove(atOffsets: $0) }
                if credits.count < 10 {
                    Button { credits.append(CreditDraft(handle: "", role: "")) } label: {
                        Label("Ajouter une personne", systemImage: "plus")
                    }
                }
            }
            .navigationTitle("Créditer des personnes")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar { ToolbarItem(placement: .confirmationAction) { DinizBarWord("OK", isBold: true) { dismiss() } }.dinizPlain() }
            .onAppear { if credits.isEmpty { credits.append(CreditDraft(handle: "", role: "")) } }
        }
        .tint(.white)
    }
}

private struct CreationSeparator: View {
    var body: some View {
        Rectangle().fill(Color.white.opacity(0.12)).frame(height: 0.5).padding(.vertical, DinizSpacing.sm)
    }
}

/// Son posé sur une publication de photos ou un carrousel : un passage de 30 s, choisi sur la forme d'onde, joué en boucle.
private struct PublicationSoundStep: View {
    let model: ComposerModel
    let onDone: () -> Void
    @State private var isPicking = false
    @State private var player = AVPlayer()
    @State private var loop: NSObjectProtocol?
    @State private var dragFrom: Double?
    @State private var message: String?

    var body: some View {
        VStack(spacing: DinizSpacing.md) {
            CreationBar(leading: nil, title: String(localized: "Son"), trailing: "OK", canAdvance: true, onLeading: {}, onTrailing: done)
            ZStack {
                Color.white.opacity(0.06)
                if let image = model.selected?.image { Image(uiImage: image).resizable().scaledToFit() }
            }
            .clipShape(RoundedRectangle(cornerRadius: DinizRadius.md))
            .frame(maxWidth: .infinity, maxHeight: .infinity)
            .padding(.horizontal, DinizSpacing.md)
            VStack(alignment: .leading, spacing: DinizSpacing.sm) {
                if let sound = model.sound {
                    Text("\(sound.name) · glisse le cadre sur le passage voulu")
                        .font(DinizFont.interface(DinizFontSize.caption)).foregroundStyle(.white.opacity(0.6)).lineLimit(1)
                    waveform(sound)
                    Text("\(clock(sound.start)) → \(clock(sound.end)) · joué en boucle sur la publication")
                        .font(DinizFont.interface(DinizFontSize.caption)).foregroundStyle(.white.opacity(0.45))
                }
                HStack(spacing: DinizSpacing.xs) {
                    CreationPill(title: String(localized: "Mes sons"), isOn: model.sound != nil) { isPicking = true }
                    CreationPill(title: String(localized: "Sans son"), isOn: model.sound == nil) { model.sound = nil; player.pause() }
                }
                if let message { Text(message).font(DinizFont.interface(DinizFontSize.body)).foregroundStyle(DinizPalette.auraTextOnMedia) }
            }
            .padding(.horizontal, DinizSpacing.lg)
        }
        .foregroundStyle(.white)
        .padding(.bottom, DinizSpacing.md)
        .task(id: model.sound?.start) { play() }
        .onDisappear { player.pause() }
        .fileImporter(isPresented: $isPicking, allowedContentTypes: [.audio]) { result in
            if case .success(let url) = result { Task { await add(url) } }
        }
    }

    private func waveform(_ sound: PublicationSound) -> some View {
        GeometryReader { geometry in
            let scale = geometry.size.width / max(sound.duration, 1)
            ZStack(alignment: .leading) {
                Path { path in
                    let step = geometry.size.width / CGFloat(max(sound.levels.count, 1))
                    for (index, level) in sound.levels.enumerated() {
                        let height = max(CGFloat(level) * geometry.size.height * 0.8, 2)
                        path.addRect(CGRect(x: CGFloat(index) * step, y: (geometry.size.height - height) / 2, width: max(step - 1, 1), height: height))
                    }
                }
                .fill(.white.opacity(0.4))
                RoundedRectangle(cornerRadius: 6)
                    .strokeBorder(.white, lineWidth: 2)
                    .background(RoundedRectangle(cornerRadius: 6).fill(.white.opacity(0.12)))
                    .frame(width: max((sound.end - sound.start) * scale, 12))
                    .offset(x: sound.start * scale)
            }
            .contentShape(Rectangle())
            .gesture(DragGesture().onChanged { value in
                let from = dragFrom ?? sound.start
                dragFrom = from
                model.sound?.start = min(max(from + value.translation.width / scale, 0), max(sound.duration - PublicationSound.length, 0))
            }.onEnded { _ in dragFrom = nil })
        }
        .frame(height: 44)
        .accessibilityLabel("Passage du son, glisser pour le choisir")
    }

    private func play() {
        guard let sound = model.sound else { return }
        if (player.currentItem?.asset as? AVURLAsset)?.url != sound.url {
            player.replaceCurrentItem(with: AVPlayerItem(url: sound.url))
        }
        player.currentItem?.forwardPlaybackEndTime = CMTime(seconds: sound.end, preferredTimescale: 600)
        player.seek(to: CMTime(seconds: sound.start, preferredTimescale: 600))
        if let loop { NotificationCenter.default.removeObserver(loop) }
        loop = NotificationCenter.default.addObserver(
            forName: AVPlayerItem.didPlayToEndTimeNotification, object: player.currentItem, queue: .main
        ) { _ in
            MainActor.assumeIsolated {
                guard let start = model.sound?.start else { return }
                player.seek(to: CMTime(seconds: start, preferredTimescale: 600))
                player.play()
            }
        }
        player.play()
    }

    private func done() {
        player.pause()
        onDone()
    }

    private func add(_ picked: URL) async {
        let scoped = picked.startAccessingSecurityScopedResource()
        defer { if scoped { picked.stopAccessingSecurityScopedResource() } }
        let copy = FileManager.default.temporaryDirectory.appendingPathComponent("son-\(UUID().uuidString).\(picked.pathExtension)")
        do {
            try FileManager.default.copyItem(at: picked, to: copy)
            let length = try await AVURLAsset(url: copy).load(.duration).seconds
            guard length > 0 else { throw MontageError.unreadable }
            model.sound = PublicationSound(
                url: copy, name: picked.deletingPathExtension().lastPathComponent, duration: length,
                levels: await MontageWaveform.levels(of: copy, count: 120)
            )
            message = nil
        } catch {
            message = String(localized: "Ce son ne peut pas être lu.")
        }
    }
}

struct CreationPill: View {
    let title: String
    let isOn: Bool
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            Text(title)
                .font(DinizFont.interface(DinizFontSize.caption, weight: isOn ? .semibold : .regular))
                .foregroundStyle(isOn ? .black : .white)
                .padding(.horizontal, DinizSpacing.sm)
                .frame(minHeight: 30)
                .background(Capsule().fill(isOn ? Color.white : Color.white.opacity(0.12)))
        }
        .buttonStyle(.plain)
        .accessibilityAddTraits(isOn ? .isSelected : [])
    }
}

private func clock(_ seconds: Double) -> String {
    let total = Int(seconds.rounded())
    return String(format: "%d:%02d", total / 60, total % 60)
}
