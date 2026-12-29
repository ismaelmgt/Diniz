import AVFoundation
import DinizDomain
import PhotosUI
import SwiftUI
import UIKit

/// Créer une story, l'appareil d'abord : l'appareil s'ouvre en plein écran (toucher : photo ; maintenir : vidéo d'une
/// minute au plus), tes dernières photos défilent en bandeau, « Ta pellicule » les ouvre toutes. Puis l'aperçu : « Aa »
/// pour écrire sur l'image, « Elle parle de… » (facultatif) pour l'accrocher à une œuvre en cours, et « Partager ».
public struct StoryCreator: View {
    let center: GenesisCenter
    let onClose: () -> Void
    @State private var camera = StoryCamera()
    @State private var shot: StoryShot?
    @State private var pick: PhotosPickerItem?
    @State private var rollPick: PhotosPickerItem?
    @State private var isRollOpen = false
    @State private var isLoading = false
    @State private var notice: String?
    /// Le doigt sur le déclencheur : le moment où il s'est posé (maintenu, on filme).
    @State private var pressedAt: Date?
    @State private var holdTask: Task<Void, Never>?
    /// Le maintien a demandé une vidéo (le micro peut encore être en train de s'ouvrir) : lâcher l'arrête, sans photo.
    @State private var recordingRequested = false

    public init(center: GenesisCenter, onClose: @escaping () -> Void) {
        self.center = center
        self.onClose = onClose
    }

    public var body: some View {
        // iPad : l'écran se pose sur une scène au format portrait, centrée sur le noir (rien ne change sur iPhone).
        screen.dinizTabletStage()
    }

    private var screen: some View {
        ZStack {
            Color.black.ignoresSafeArea()
            if let shot {
                StoryPreview(center: center, shot: shot, onRetake: {
                    shot.removeFile()
                    self.shot = nil
                }, onShared: {
                    shot.removeFile()
                    onClose()
                })
                    .transition(.opacity)
            } else {
                cameraScreen
            }
        }
        .foregroundStyle(.white)
        .preferredColorScheme(.dark)
        .statusBarHidden()
        .task { await camera.start() }
        .onDisappear {
            camera.stop()
            // La vidéo filmée ou copiée de la pellicule ne reste pas dans les fichiers temporaires.
            shot?.removeFile()
        }
        .onChange(of: shot == nil) { _, isCamera in if isCamera { camera.engine.start() } else { camera.engine.stop() } }
        .onChange(of: pick) { _, item in Task { await load(item) } }
        .onChange(of: rollPick) { _, item in Task { await load(item) } }
        .photosPicker(isPresented: $isRollOpen, selection: $rollPick, matching: .any(of: [.images, .videos]), photoLibrary: .shared())
        // La minute est atteinte : la vidéo s'arrête d'elle-même.
        .onChange(of: camera.recorded >= StoryCamera.maxSeconds) { _, full in if full { Task { await finishRecording() } } }
    }

    // MARK: - L'appareil

    private var cameraScreen: some View {
        ZStack {
            switch camera.availability {
            case .ready:
                StoryCameraPreview(session: camera.engine.session).ignoresSafeArea()
            case .starting:
                Color.black.ignoresSafeArea()
            case .denied, .unavailable:
                VStack(spacing: DinizSpacing.md) {
                    Image(systemName: "camera").font(.system(size: 30, weight: .light)).accessibilityHidden(true)
                    Text(camera.availability == .denied
                         ? String(localized: "Autorise l'appareil photo dans les Réglages, ou choisis une photo dans ta pellicule.")
                         : String(localized: "L'appareil photo n'est pas disponible : choisis une photo dans ta pellicule."))
                        .font(DinizFont.interface(DinizFontSize.body))
                        .multilineTextAlignment(.center)
                        .foregroundStyle(.white.opacity(0.8))
                }
                .padding(.horizontal, DinizSpacing.xxl)
                .padding(.bottom, 160)
            }
            LinearGradient(
                stops: [.init(color: .black.opacity(0.45), location: 0), .init(color: .clear, location: 0.18),
                        .init(color: .clear, location: 0.6), .init(color: .black.opacity(0.7), location: 1)],
                startPoint: .top, endPoint: .bottom
            )
            .ignoresSafeArea()
            .allowsHitTesting(false)
            VStack(spacing: 0) {
                topBar
                Spacer(minLength: 0)
                if let notice {
                    Text(notice)
                        .font(DinizFont.interface(DinizFontSize.body, weight: .semibold))
                        .multilineTextAlignment(.center)
                        .padding(.horizontal, DinizSpacing.lg)
                        .padding(.vertical, DinizSpacing.sm)
                        .background(Capsule().fill(.black.opacity(0.6)))
                        .padding(.bottom, DinizSpacing.md)
                }
                bottom
            }
            if isLoading { ProgressView().tint(.white) }
        }
    }

    private var topBar: some View {
        HStack(spacing: DinizSpacing.lg) {
            Button(String(localized: "Annuler"), action: onClose)
                .font(DinizFont.interface(DinizFontSize.bodyLarge, weight: .medium))
                .frame(minHeight: 44)
                .buttonStyle(.plain)
            Spacer()
            Text("Ta story").font(DinizFont.interface(DinizFontSize.body, weight: .semibold))
            Spacer()
            Button { camera.isFlashOn.toggle() } label: {
                StoryFlashIcon(isOn: camera.isFlashOn).frame(width: 24, height: 24).frame(width: 36, height: 44)
            }
            .buttonStyle(.plain)
            .accessibilityLabel(camera.isFlashOn ? "Flash allumé" : "Flash éteint")
            Button { Task { await camera.flip() } } label: {
                StoryFlipIcon().stroke(.white, style: StrokeStyle(lineWidth: 1.8, lineCap: .round, lineJoin: .round))
                    .frame(width: 24, height: 24)
                    .frame(width: 36, height: 44)
            }
            .buttonStyle(.plain)
            .accessibilityLabel("Changer de caméra")
        }
        .padding(.horizontal, DinizSpacing.xl)
        .opacity(camera.isRecording ? 0 : 1)
    }

    private var bottom: some View {
        VStack(spacing: DinizSpacing.md) {
            if !camera.isRecording {
                Button { isRollOpen = true } label: {
                    VStack(spacing: 2) {
                        Image(systemName: "chevron.up").font(.system(size: 13, weight: .bold))
                        Text("Ta pellicule").font(DinizFont.interface(DinizFontSize.caption + 1, weight: .semibold))
                    }
                    .frame(minWidth: 120, minHeight: 44)
                    .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                // Tes dernières photos et vidéos : elles défilent ; une touchée s'ouvre dans l'aperçu.
                PhotosPicker(selection: $pick, matching: .any(of: [.images, .videos]), photoLibrary: .shared()) {
                    Text("Ta pellicule")
                }
                .photosPickerStyle(.compact)
                .photosPickerDisabledCapabilities([.selectionActions, .search, .collectionNavigation, .stagingArea])
                .photosPickerAccessoryVisibility(.hidden, edges: .all)
                .frame(height: 76)
                .accessibilityLabel("Tes dernières photos et vidéos")
            }
            shutter
            Text(camera.isRecording
                 ? String(localized: "Lâche pour terminer")
                 : String(localized: "Toucher : photo · Maintenir : vidéo, une minute au plus"))
                .font(DinizFont.interface(DinizFontSize.caption + 1))
                .foregroundStyle(.white.opacity(0.8))
        }
        .padding(.bottom, DinizSpacing.lg)
        // Glisser vers le haut au-dessus du déclencheur : toute la pellicule.
        .simultaneousGesture(
            DragGesture(minimumDistance: 30).onEnded { drag in
                if drag.translation.height < -50, abs(drag.translation.width) < abs(drag.translation.height), !camera.isRecording {
                    isRollOpen = true
                }
            }
        )
    }

    private var shutter: some View {
        ZStack {
            Circle().strokeBorder(.white.opacity(camera.isRecording ? 0.35 : 1), lineWidth: 5)
            if camera.isRecording {
                Circle()
                    .trim(from: 0, to: camera.recorded / StoryCamera.maxSeconds)
                    .stroke(DinizPalette.live, style: StrokeStyle(lineWidth: 5, lineCap: .round))
                    .rotationEffect(.degrees(-90))
                    .padding(2.5)
                RoundedRectangle(cornerRadius: 8).fill(DinizPalette.live).frame(width: 30, height: 30)
            } else {
                Circle().fill(.white.opacity(0.92)).padding(9)
            }
        }
        .frame(width: 82, height: 82)
        .scaleEffect(camera.isRecording ? 1.15 : 1)
        .animation(.snappy(duration: 0.2), value: camera.isRecording)
        .contentShape(Circle())
        .gesture(
            DragGesture(minimumDistance: 0)
                .onChanged { _ in pressDown() }
                .onEnded { _ in pressUp() }
        )
        .opacity(camera.availability == .ready ? 1 : 0.35)
        .allowsHitTesting(camera.availability == .ready && shot == nil)
        .accessibilityLabel("Prendre une photo")
        .accessibilityHint("Maintenir pour filmer")
        .accessibilityAddTraits(.isButton)
        .accessibilityAction { Task { await takePhoto() } }
    }

    /// Le doigt se pose : s'il reste un instant, on filme.
    private func pressDown() {
        guard pressedAt == nil else { return }
        pressedAt = .now
        holdTask = Task {
            try? await Task.sleep(for: .milliseconds(280))
            guard !Task.isCancelled, pressedAt != nil else { return }
            UIImpactFeedbackGenerator(style: .medium).impactOccurred()
            recordingRequested = true
            await camera.startRecording()
        }
    }

    /// Le doigt se lève : la vidéo s'arrête, ou c'était un toucher (une photo).
    private func pressUp() {
        pressedAt = nil
        let hold = holdTask
        holdTask = nil
        if recordingRequested {
            // La vidéo a été demandée : on attend qu'elle ait démarré (le micro peut s'ouvrir), puis on l'arrête.
            recordingRequested = false
            Task {
                await hold?.value
                await finishRecording()
            }
        } else {
            hold?.cancel()
            Task { await takePhoto() }
        }
    }

    private func takePhoto() async {
        guard let image = await camera.takePhoto() else { return }
        withAnimation(.easeOut(duration: 0.2)) { shot = StoryShot(photo: image) }
    }

    private func finishRecording() async {
        guard camera.isRecording else { return }
        var url = await camera.stopRecording()
        if url == nil {
            try? await Task.sleep(for: .milliseconds(300))
            url = await camera.engine.takeFinishedRecording()
        }
        guard let url else { return }
        let made = await StoryShot(video: url)
        withAnimation(.easeOut(duration: 0.2)) { shot = made }
    }

    // MARK: - La pellicule

    private func load(_ item: PhotosPickerItem?) async {
        guard let item else { return }
        isLoading = true
        notice = nil
        defer {
            isLoading = false
            pick = nil
            rollPick = nil
        }
        if item.supportedContentTypes.contains(where: { $0.conforms(to: .movie) }) {
            // Une vidéo arrive en fichier, copiée par le système : jamais chargée entière en mémoire.
            guard let movie = try? await item.loadTransferable(type: StoryRollMovie.self) else {
                notice = String(localized: "Ce média ne s'ouvre pas. Choisis-en un autre.")
                return
            }
            let made = await StoryShot(video: movie.url)
            withAnimation(.easeOut(duration: 0.2)) { shot = made }
            return
        }
        guard let data = try? await item.loadTransferable(type: Data.self) else {
            notice = String(localized: "Ce média ne s'ouvre pas. Choisis-en un autre.")
            return
        }
        if let image = UIImage(data: data) {
            withAnimation(.easeOut(duration: 0.2)) { shot = StoryShot(photo: image) }
        } else {
            notice = String(localized: "Ce média ne s'ouvre pas. Choisis-en un autre.")
        }
    }
}

/// Une vidéo de la pellicule, reçue en fichier : copiée dans les fichiers temporaires de l'app (« story-… »).
struct StoryRollMovie: Transferable {
    let url: URL

    static var transferRepresentation: some TransferRepresentation {
        FileRepresentation(importedContentType: .movie) { received in
            let ext = received.file.pathExtension.isEmpty ? "mov" : received.file.pathExtension.lowercased()
            let copy = FileManager.default.temporaryDirectory.appendingPathComponent("story-\(UUID().uuidString).\(ext)")
            try FileManager.default.copyItem(at: received.file, to: copy)
            return StoryRollMovie(url: copy)
        }
    }
}

/// Ce qui deviendra la story : une photo, ou une vidéo (et sa première image).
struct StoryShot {
    enum Media {
        case photo(UIImage)
        case video(URL)
    }

    let media: Media
    let poster: UIImage?
    /// Une vidéo de plus d'une minute est coupée à la première minute au partage.
    let duration: Double

    init(photo: UIImage) {
        media = .photo(photo)
        poster = photo
        duration = 0
    }

    init(video url: URL) async {
        media = .video(url)
        let asset = AVURLAsset(url: url)
        let generator = AVAssetImageGenerator(asset: asset)
        generator.appliesPreferredTrackTransform = true
        poster = (try? await generator.image(at: .zero).image).map { UIImage(cgImage: $0) }
        duration = (try? await asset.load(.duration).seconds) ?? 0
    }

    /// Efface la vidéo filmée ou copiée (toujours dans les fichiers temporaires de l'app) quand elle ne sert plus.
    func removeFile() {
        guard case .video(let url) = media,
              url.standardizedFileURL.path.hasPrefix(FileManager.default.temporaryDirectory.standardizedFileURL.path)
        else { return }
        try? FileManager.default.removeItem(at: url)
    }
}

// MARK: - L'aperçu

/// L'aperçu, en plein écran : « ‹ Reprendre » et « Aa » en haut ; en bas, « Elle parle de… » et « Partager ». Les
/// textes se glissent, se pincent, se touchent pour les réécrire, comme pour une publication.
struct StoryPreview: View {
    let center: GenesisCenter
    let shot: StoryShot
    let onRetake: () -> Void
    let onShared: () -> Void
    @State private var texts: [TextLayer] = []
    @State private var selection: UUID?
    @State private var writing: Writing?
    @State private var target = StoryTarget.simple
    @State private var isChoosingTarget = false
    @State private var isSending = false
    /// La taille de l'écran : la story garde ses proportions, et les textes leur place.
    @State private var canvas = CGSize(width: 390, height: 844)
    /// ♪ : un morceau de la bibliothèque libre, joué en boucle sur l'aperçu.
    @State private var track: LibraryTrack?
    @State private var isPickingTrack = false
    @State private var music = StoryMusic()
    @Environment(\.publicationCenter) private var publicationCenter

    struct Writing: Identifiable {
        let id = UUID()
        let layerID: UUID?
        let layer: TextLayer
    }

    private var aspect: Double { canvas.height > 0 ? canvas.width / canvas.height : 9.0 / 19.5 }

    var body: some View {
        ZStack {
            media
                .ignoresSafeArea()
            StudioTextCanvas(
                texts: $texts, contentAspect: aspect, isEditing: !isSending, selection: $selection,
                onChange: {}, onEdit: { startWriting(layerID: $0) }, isStory: true
            )
            .ignoresSafeArea()
            VStack(spacing: 0) {
                top
                if let track {
                    StudioSoundPill(
                        label: studioSoundLabel(title: track.title, license: track.licenseLabel), progress: nil,
                        isPlaying: music.isPlaying, canPlay: true, onToggle: { music.toggle() },
                        choices: [
                            .init(title: String(localized: "Changer de morceau")) { isPickingTrack = true },
                            .init(title: String(localized: "Retirer"), isDestructive: true) { self.track = nil },
                        ]
                    )
                    .padding(.top, DinizSpacing.xs)
                    .opacity(isSending ? 0 : 1)
                }
                Spacer(minLength: 0)
                if let message = center.message {
                    Text(message)
                        .font(DinizFont.interface(DinizFontSize.body, weight: .semibold))
                        .multilineTextAlignment(.center)
                        .padding(.horizontal, DinizSpacing.lg)
                        .padding(.vertical, DinizSpacing.sm)
                        .background(Capsule().fill(.black.opacity(0.6)))
                        .padding(.bottom, DinizSpacing.md)
                }
                bottom
            }
        }
        .onGeometryChange(for: CGSize.self) { proxy in
            CGSize(width: proxy.size.width, height: proxy.size.height + proxy.safeAreaInsets.top + proxy.safeAreaInsets.bottom)
        } action: { canvas = $0 }
        .modifier(StudioTextPinch(texts: $texts, selection: $selection, isEnabled: !isSending, onEnd: {}))
        .studioTextEditor(item: $writing) { writing in
            StudioTextEditor(layer: writing.layer, palette: StudioText.palette(for: shot.poster), backdrop: shot.poster) { result in
                finishWriting(writing, result: result)
            }
        }
        .sheet(isPresented: $isPickingTrack) {
            Group {
                if let publicationCenter {
                    StudioLibraryPicker(center: publicationCenter) { picked in track = picked }
                        .preferredColorScheme(.dark)
                }
            }
            .dinizLayer(.transient)
        }
        .onChange(of: track) { _, picked in music.play(picked?.url, from: 0) }
        .onDisappear { music.stop() }
        .sheet(isPresented: $isChoosingTarget) {
            StoryTargetSheet(center: center, target: $target)
                .dinizLayer(.transient)
        }
        .task {
            center.message = nil
            await center.loadMine()
            // On reprend l'œuvre en cours nourrie cette semaine ; sinon une story simple.
            if let recent = center.openGeneses
                .filter({ ($0.lastFragmentAt ?? .distantPast) > .now.addingTimeInterval(-7 * 86_400) })
                .max(by: { ($0.lastFragmentAt ?? .distantPast) < ($1.lastFragmentAt ?? .distantPast) }) {
                target = .existing(id: recent.id, title: recent.title)
            }
        }
    }

    @ViewBuilder
    private var media: some View {
        switch shot.media {
        case .photo(let image):
            Color.black.overlay { Image(uiImage: image).resizable().scaledToFill() }.clipped()
        case .video(let url):
            Color.black.overlay {
                // Un morceau posé remplace le son de la vidéo.
                LoopingVideoView(url: url, isActive: true, isPaused: isSending, isMuted: track != nil, onProgress: { _ in })
            }
            .clipped()
        }
    }

    private var top: some View {
        HStack {
            Button { onRetake() } label: {
                Text("‹ Reprendre").font(DinizFont.interface(DinizFontSize.bodyLarge, weight: .medium)).frame(minHeight: 44)
            }
            .buttonStyle(.plain)
            Spacer()
            Button { startWriting(layerID: nil) } label: {
                Text(verbatim: "Aa").font(DinizFont.interface(22, weight: .bold)).frame(minWidth: 44, minHeight: 44)
            }
            .buttonStyle(.plain)
            .accessibilityLabel("Écrire sur la photo")
            if publicationCenter != nil {
                Button { isPickingTrack = true } label: {
                    Text(verbatim: "♪").font(.system(size: 24)).frame(minWidth: 44, minHeight: 44)
                }
                .buttonStyle(.plain)
                .padding(.leading, DinizSpacing.sm)
                .accessibilityLabel("Ajouter un morceau")
            }
        }
        .shadow(color: .black.opacity(0.5), radius: 4)
        .padding(.horizontal, DinizSpacing.xl)
        .opacity(isSending ? 0 : 1)
    }

    private var bottom: some View {
        HStack(alignment: .center) {
            Button { isChoosingTarget = true } label: {
                HStack(spacing: 6) {
                    Text("Elle parle de…").foregroundStyle(.white.opacity(0.9))
                    Text(target.label)
                        .font(target.isWork ? DinizFont.oeuvre(DinizFontSize.bodyLarge + 2) : DinizFont.interface(DinizFontSize.bodyLarge))
                        .underline()
                        .lineLimit(1)
                }
                .font(DinizFont.interface(DinizFontSize.bodyLarge))
                .frame(minHeight: 44)
                .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            Spacer(minLength: DinizSpacing.md)
            Button { Task { await share() } } label: {
                HStack(spacing: 6) {
                    if isSending { ProgressView().tint(.white) }
                    Text("Partager").font(DinizFont.interface(18, weight: .bold))
                    if !isSending { Image(systemName: "chevron.right").font(.system(size: 14, weight: .bold)) }
                }
                .frame(minHeight: 44)
                .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .disabled(isSending)
        }
        .shadow(color: .black.opacity(0.5), radius: 4)
        .padding(.horizontal, DinizSpacing.xl)
        .padding(.bottom, DinizSpacing.lg)
    }

    // MARK: - Écrire

    private func startWriting(layerID: UUID?) {
        let layer = layerID.flatMap { id in texts.first { $0.id == id } }
            ?? TextLayer(text: "", style: .simple, x: 0.5, y: 0.45, size: 0.08, font: .simple)
        withoutSlide { writing = Writing(layerID: layerID, layer: layer) }
    }

    private func finishWriting(_ writing: Writing, result: StudioTextEditor.Result?) {
        withoutSlide { self.writing = nil }
        guard let result else { return }
        let written = result.text.trimmingCharacters(in: .whitespacesAndNewlines)
        if let id = writing.layerID, let index = texts.firstIndex(where: { $0.id == id }) {
            if written.isEmpty {
                texts.remove(at: index)
                selection = nil
            } else {
                texts[index].text = written
                apply(result, to: &texts[index])
            }
        } else if !written.isEmpty {
            var layer = TextLayer(text: written, x: writing.layer.x, y: writing.layer.y)
            apply(result, to: &layer)
            texts.append(layer)
            selection = layer.id
        }
    }

    private func apply(_ result: StudioTextEditor.Result, to layer: inout TextLayer) {
        layer.style = result.style
        layer.color = result.color
        layer.font = result.font
        layer.align = result.align
        layer.size = result.size
    }

    // MARK: - Partager

    private func share() async {
        guard !isSending else { return }
        isSending = true
        selection = nil
        defer { isSending = false }
        guard let file = await StoryRender.file(shot, texts: texts, aspect: aspect) else {
            center.message = String(localized: "La story n'a pas pu se préparer. Réessaie.")
            return
        }
        let sound = track.map { StorySoundChoice(trackID: $0.id) }
        let sent = switch target {
        case .simple: await center.add(file, to: nil, newTitle: nil, note: "", sound: sound)
        case .existing(let id, _): await center.add(file, to: id, newTitle: nil, note: "", sound: sound)
        case .new(let title): await center.add(file, to: nil, newTitle: title, note: "", sound: sound)
        }
        if sent {
            music.stop()
            UINotificationFeedbackGenerator().notificationOccurred(.success)
            onShared()
        }
    }
}

/// De quoi parle la story (ou le direct) : rien de précis, une œuvre en cours, ou une nouvelle.
public enum StoryTarget: Equatable, Sendable {
    case simple
    case existing(id: String, title: String)
    case new(title: String)

    public var label: String {
        switch self {
        case .simple: String(localized: "rien de précis")
        case .existing(_, let title), .new(let title): title
        }
    }

    public var isWork: Bool { self != .simple }
}

/// « Elle parle de… » (une story) ou « Il parle de… » (un direct) : mes œuvres en cours, une nouvelle, ou rien de précis.
public struct StoryTargetSheet: View {
    public enum Kind: Sendable { case story, live }

    let center: GenesisCenter
    @Binding var target: StoryTarget
    var kind: Kind = .story
    @Environment(\.dismiss) private var dismiss
    @State private var isNaming = false

    public init(center: GenesisCenter, target: Binding<StoryTarget>, kind: Kind = .story) {
        self.center = center
        _target = target
        self.kind = kind
    }

    public var body: some View {
        VStack(alignment: .leading, spacing: DinizSpacing.md) {
            Text(kind == .story ? String(localized: "Elle parle de…") : String(localized: "Il parle de…"))
                .font(DinizFont.interface(22, weight: .bold))
                .accessibilityAddTraits(.isHeader)
            Text(kind == .story
                 ? String(localized: "Facultatif. Quand tu publieras cette œuvre, ces stories resteront avec elle : on verra comment elle est née.")
                 : String(localized: "Facultatif. Tes abonnés verront de quelle œuvre il parle."))
                .font(DinizFont.interface(DinizFontSize.body))
                .foregroundStyle(DinizPalette.textSecondary)
                .fixedSize(horizontal: false, vertical: true)
            card {
                ForEach(Array(center.openGeneses.enumerated()), id: \.element.id) { index, genesis in
                    row(divided: index > 0, chosen: target == .existing(id: genesis.id, title: genesis.title)) {
                        Text(genesis.title).font(DinizFont.oeuvre(19))
                    } detail: {
                        Text(detail(genesis))
                    } action: {
                        target = .existing(id: genesis.id, title: genesis.title)
                        dismiss()
                    }
                }
                if case .new(let title) = target {
                    row(divided: !center.openGeneses.isEmpty, chosen: true) {
                        Text(title).font(DinizFont.oeuvre(19))
                    } detail: {
                        Text("Nouvelle œuvre")
                    } action: { isNaming = true }
                }
                row(divided: !center.openGeneses.isEmpty || isNewChosen, chosen: false) {
                    Text("Une nouvelle œuvre").font(DinizFont.interface(DinizFontSize.bodyLarge))
                } detail: {
                    Text("Lui donner un nom")
                } action: { isNaming = true }
            }
            card {
                row(divided: false, chosen: target == .simple) {
                    Text("Rien de précis").font(DinizFont.interface(DinizFontSize.bodyLarge))
                } detail: {
                    Text(kind == .story ? String(localized: "Une story simple, qui s'efface après 24 h") : String(localized: "Un direct, sans œuvre précise"))
                } action: {
                    target = .simple
                    dismiss()
                }
            }
        }
        .foregroundStyle(DinizPalette.textPrimary)
        .padding(.horizontal, DinizSpacing.xl)
        .padding(.top, DinizSpacing.xl)
        .padding(.bottom, DinizSpacing.lg)
        .background(DinizPalette.background)
        .dinizFittedSheet()
        .preferredColorScheme(nil)
        .sheet(isPresented: $isNaming) {
            DinizNameSheet(
                title: String(localized: "Nouvelle œuvre"),
                placeholder: String(localized: "Le nom de l'œuvre en train de naître"),
                action: String(localized: "Choisir")
            ) { name in
                target = .new(title: name)
                dismiss()
            }
        }
    }

    private var isNewChosen: Bool {
        if case .new = target { return true }
        return false
    }

    private func detail(_ genesis: GenesisSummary) -> String {
        let count = genesis.fragments == 1 ? String(localized: "1 story") : String(localized: "\(genesis.fragments) stories")
        guard let last = genesis.lastFragmentAt else { return count }
        return "\(count) · \(last.formatted(.relative(presentation: .named)))"
    }

    private func card<Content: View>(@ViewBuilder _ content: () -> Content) -> some View {
        VStack(spacing: 0) { content() }
            .background(RoundedRectangle(cornerRadius: 14).fill(DinizPalette.surface))
            .overlay(RoundedRectangle(cornerRadius: 14).strokeBorder(DinizPalette.border, lineWidth: 1))
            .clipShape(RoundedRectangle(cornerRadius: 14))
    }

    private func row<Title: View, Detail: View>(
        divided: Bool, chosen: Bool, @ViewBuilder title: () -> Title, @ViewBuilder detail: () -> Detail,
        action: @escaping () -> Void
    ) -> some View {
        Button(action: action) {
            HStack(spacing: DinizSpacing.md) {
                VStack(alignment: .leading, spacing: 1) {
                    title()
                    detail().font(DinizFont.interface(DinizFontSize.caption)).foregroundStyle(DinizPalette.textSecondary)
                }
                Spacer(minLength: 0)
                if chosen { Image(systemName: "checkmark").font(.system(size: 15, weight: .bold)) }
            }
            .padding(.horizontal, DinizSpacing.lg)
            .frame(minHeight: 58)
            .contentShape(Rectangle())
            .overlay(alignment: .top) {
                if divided { Rectangle().fill(DinizPalette.border).frame(height: 1).padding(.leading, DinizSpacing.lg) }
            }
        }
        .buttonStyle(.plain)
        .accessibilityAddTraits(chosen ? .isSelected : [])
    }
}

// MARK: - Le rendu

/// La story telle qu'elle part : aux proportions de l'écran (elle s'y montre entière), les textes incrustés.
@MainActor
enum StoryRender {
    static let width: CGFloat = 1080

    static func file(_ shot: StoryShot, texts: [TextLayer], aspect: Double) async -> GenesisMediaFile? {
        let size = CGSize(width: width, height: (width / aspect / 2).rounded() * 2)
        switch shot.media {
        case .photo(let image):
            let renderer = ImageRenderer(content: photo(image, texts: texts, size: size))
            renderer.scale = 1
            guard let jpeg = renderer.uiImage?.jpegData(compressionQuality: 0.88) else { return nil }
            return GenesisMediaFile(data: jpeg, mime: "image/jpeg", filename: "story.jpg")
        case .video(let url):
            if texts.isEmpty, shot.duration <= StoryCamera.maxSeconds + 0.5,
               let data = try? Data(contentsOf: url) {
                let mp4 = url.pathExtension.lowercased() == "mp4"
                return GenesisMediaFile(data: data, mime: mp4 ? "video/mp4" : "video/quicktime", filename: mp4 ? "story.mp4" : "story.mov")
            }
            let overlay = textsImage(texts, size: size)
            guard let out = await video(url, overlay: overlay, size: size), let data = try? Data(contentsOf: out) else { return nil }
            try? FileManager.default.removeItem(at: out)
            return GenesisMediaFile(data: data, mime: "video/mp4", filename: "story.mp4")
        }
    }

    private static func photo(_ image: UIImage, texts: [TextLayer], size: CGSize) -> some View {
        ZStack {
            Color.black
            Image(uiImage: image).resizable().scaledToFill().frame(width: size.width, height: size.height).clipped()
            textsLayer(texts, size: size)
        }
        .frame(width: size.width, height: size.height)
    }

    private static func textsLayer(_ texts: [TextLayer], size: CGSize) -> some View {
        ZStack {
            ForEach(texts) { layer in
                TextLayerView(layer: layer, width: size.width)
                    .position(x: layer.x * size.width, y: layer.y * size.height)
            }
        }
        .frame(width: size.width, height: size.height)
    }

    private static func textsImage(_ texts: [TextLayer], size: CGSize) -> CGImage? {
        guard !texts.isEmpty else { return nil }
        let renderer = ImageRenderer(content: textsLayer(texts, size: size))
        renderer.scale = 1
        renderer.isOpaque = false
        return renderer.cgImage
    }

    /// La vidéo cadrée aux proportions de la story (remplie, comme à l'écran), coupée à la minute, les textes par-dessus.
    private static func video(_ url: URL, overlay: CGImage?, size: CGSize) async -> URL? {
        let asset = AVURLAsset(url: url)
        guard let track = try? await asset.loadTracks(withMediaType: .video).first,
              let natural = try? await track.load(.naturalSize),
              let transform = try? await track.load(.preferredTransform),
              let duration = try? await asset.load(.duration) else { return nil }
        let shown = CGRect(origin: .zero, size: natural).applying(transform)
        let display = CGSize(width: abs(shown.width), height: abs(shown.height))
        let scale = max(size.width / display.width, size.height / display.height)
        let placed = transform
            .concatenating(CGAffineTransform(translationX: -shown.minX, y: -shown.minY))
            .concatenating(CGAffineTransform(scaleX: scale, y: scale))
            .concatenating(CGAffineTransform(
                translationX: (size.width - display.width * scale) / 2, y: (size.height - display.height * scale) / 2
            ))
        let range = CMTimeRange(start: .zero, duration: CMTimeMinimum(duration, CMTime(seconds: StoryCamera.maxSeconds, preferredTimescale: 600)))

        let layer = AVMutableVideoCompositionLayerInstruction(assetTrack: track)
        layer.setTransform(placed, at: .zero)
        let instruction = AVMutableVideoCompositionInstruction()
        instruction.timeRange = range
        instruction.layerInstructions = [layer]
        let composition = AVMutableVideoComposition()
        composition.renderSize = size
        composition.frameDuration = CMTime(value: 1, timescale: 30)
        composition.instructions = [instruction]
        if let overlay {
            let parent = CALayer()
            parent.frame = CGRect(origin: .zero, size: size)
            let videoLayer = CALayer()
            videoLayer.frame = parent.frame
            let textLayer = CALayer()
            textLayer.frame = parent.frame
            textLayer.contents = overlay
            parent.addSublayer(videoLayer)
            parent.addSublayer(textLayer)
            composition.animationTool = AVVideoCompositionCoreAnimationTool(postProcessingAsVideoLayer: videoLayer, in: parent)
        }
        guard let export = AVAssetExportSession(asset: asset, presetName: AVAssetExportPresetHighestQuality) else { return nil }
        export.videoComposition = composition
        export.timeRange = range
        let out = FileManager.default.temporaryDirectory.appendingPathComponent("story-\(UUID().uuidString).mp4")
        do {
            try await export.export(to: out, as: .mp4)
            return out
        } catch {
            return nil
        }
    }
}

// MARK: - Les icônes de l'appareil (celles de la maquette)

/// Retourner l'appareil : deux arcs fléchés, dessinés sur une grille de 24 (l'appareil des stories et des directs).
public struct StoryFlipIcon: Shape {
    public init() {}

    public func path(in rect: CGRect) -> Path {
        let unit = min(rect.width, rect.height) / 24
        func point(_ x: Double, _ y: Double) -> CGPoint {
            CGPoint(x: rect.minX + x * unit, y: rect.minY + y * unit)
        }
        var path = Path()
        func arc(center: (Double, Double), from: Double, to: Double) {
            let steps = 32
            for step in 0...steps {
                let angle = (from + (to - from) * Double(step) / Double(steps)) * .pi / 180
                let p = point(center.0 + 8 * cos(angle), center.1 + 8 * sin(angle))
                if step == 0 { path.move(to: p) } else { path.addLine(to: p) }
            }
        }
        // Le haut, de gauche à droite, puis sa pointe ; le bas, de droite à gauche, puis la sienne.
        arc(center: (11.748, 10.992), from: 194.5, to: 321.3)
        path.addLine(to: point(20, 8))
        arc(center: (12.252, 13.008), from: 14.5, to: 141.3)
        path.addLine(to: point(4, 16))
        path.move(to: point(20, 4))
        path.addLine(to: point(20, 8))
        path.addLine(to: point(16, 8))
        path.move(to: point(4, 20))
        path.addLine(to: point(4, 16))
        path.addLine(to: point(8, 16))
        return path
    }
}

/// Le flash : l'éclair de la maquette, plein quand il est allumé.
struct StoryFlashIcon: View {
    let isOn: Bool

    var body: some View {
        ZStack {
            if isOn { Bolt().fill(.white) }
            Bolt().stroke(.white, style: StrokeStyle(lineWidth: 1.8, lineJoin: .round))
        }
        .accessibilityHidden(true)
    }

    private struct Bolt: Shape {
        func path(in rect: CGRect) -> Path {
            let unit = min(rect.width, rect.height) / 24
            let points: [(Double, Double)] = [(13, 2), (4, 14), (11, 14), (10, 22), (19, 10), (12, 10)]
            var path = Path()
            for (index, p) in points.enumerated() {
                let at = CGPoint(x: rect.minX + p.0 * unit, y: rect.minY + p.1 * unit)
                if index == 0 { path.move(to: at) } else { path.addLine(to: at) }
            }
            path.closeSubpath()
            return path
        }
    }
}

// MARK: - Le morceau d'une story

/// Le morceau d'une story, joué en boucle depuis sa source (l'aperçu, puis le lecteur des stories).
@MainActor
@Observable
final class StoryMusic {
    private(set) var isPlaying = false
    private var player: AVPlayer?
    private var looper: NSObjectProtocol?
    private var start = 0.0
    /// La session audio a été prise pour ce morceau : elle est rendue à l'arrêt.
    private var isSessionActive = false

    func play(_ url: URL?, from start: Double) {
        stop()
        guard let url else { return }
        self.start = start
        let player = AVPlayer(url: url)
        player.seek(to: CMTime(seconds: start, preferredTimescale: 600))
        looper = NotificationCenter.default.addObserver(
            forName: .AVPlayerItemDidPlayToEndTime, object: player.currentItem, queue: .main
        ) { [weak player] _ in
            player?.seek(to: CMTime(seconds: start, preferredTimescale: 600))
            player?.play()
        }
        try? AVAudioSession.sharedInstance().setCategory(.playback, mode: .default)
        try? AVAudioSession.sharedInstance().setActive(true)
        isSessionActive = true
        player.play()
        self.player = player
        isPlaying = true
    }

    func toggle() {
        guard let player else { return }
        if isPlaying { player.pause() } else { player.play() }
        isPlaying.toggle()
    }

    func pause() {
        player?.pause()
        isPlaying = false
    }

    func resume() {
        guard let player else { return }
        player.play()
        isPlaying = true
    }

    func stop() {
        player?.pause()
        player = nil
        if let looper { NotificationCenter.default.removeObserver(looper) }
        looper = nil
        isPlaying = false
        // Le son rendu : la musique des autres apps reprend.
        if isSessionActive {
            isSessionActive = false
            try? AVAudioSession.sharedInstance().setActive(false, options: .notifyOthersOnDeactivation)
        }
    }
}
