import AVFoundation
import DinizDomain
import SwiftUI

/// Un passage joué en boucle (`length` secondes à partir de `start`), sans blanc entre deux tours.
@MainActor
@Observable
final class StudioLoopPlayer {
    private(set) var isPlaying = false
    @ObservationIgnored private let player = AVQueuePlayer()
    @ObservationIgnored private var looper: AVPlayerLooper?
    @ObservationIgnored private var current: (url: URL, start: Double, length: Double)?

    func loop(_ url: URL, from start: Double, length: Double, autoplay: Bool = true) {
        if let current, current.url == url, current.start == start, current.length == length {
            if autoplay, !isPlaying { resume() }
            return
        }
        looper?.disableLooping()
        player.removeAllItems()
        let range = CMTimeRange(
            start: CMTime(seconds: max(start, 0), preferredTimescale: 600), duration: CMTime(seconds: max(length, 0.5), preferredTimescale: 600)
        )
        looper = AVPlayerLooper(player: player, templateItem: AVPlayerItem(url: url), timeRange: range)
        current = (url, start, length)
        if autoplay { resume() } else { pause() }
    }

    func resume() {
        try? AVAudioSession.sharedInstance().setCategory(.playback)
        player.play()
        isPlaying = true
    }

    func pause() {
        player.pause()
        isPlaying = false
    }

    func toggle() {
        if isPlaying { pause() } else { resume() }
    }

    func stop() {
        pause()
        looper?.disableLooping()
        looper = nil
        player.removeAllItems()
        current = nil
    }
}

/// Les pistes Son qu'on entend pendant la lecture : chaque morceau sous la tête de lecture joue au bon endroit de son
/// fichier, à son volume et avec ses fondus ; les autres se taisent.
@MainActor
final class StudioSoundDeck {
    private var players: [UUID: AVPlayer] = [:]
    private var urls: [UUID: URL] = [:]
    /// Quand chaque morceau a été calé : un son qui démarre en retard (le réseau) n'est pas recalé en boucle.
    private var seekedAt: [UUID: Date] = [:]

    /// `rates` : la vitesse d'un morceau (le son d'une prise ralentie ou accélérée) ; 1 par défaut.
    func sync(_ pieces: [StudioSoundPiece], files: [UUID: StudioSound], at time: Double, rates: [UUID: Double] = [:]) {
        var heard = Set<UUID>()
        for piece in pieces where piece.volume > 0 && time >= piece.start && time < piece.end {
            guard let url = files[piece.fileID]?.playableURL else { continue }
            heard.insert(piece.id)
            let player: AVPlayer
            if let existing = players[piece.id], urls[piece.id] == url {
                player = existing
            } else if Self.isMovie(url) {
                // Le son d'une prise vidéo : sa seule piste audio. Lire le fichier entier décoderait aussi l'image, pour
                // rien, et le décodeur vidéo du téléphone est partagé par tout le système.
                player = AVPlayer()
                players[piece.id] = player
                urls[piece.id] = url
                Task { [weak player] in
                    guard let item = await Self.audioOnly(url) else { return }
                    player?.replaceCurrentItem(with: item)
                }
            } else {
                player = AVPlayer(url: url)
                players[piece.id] = player
                urls[piece.id] = url
            }
            guard player.currentItem != nil else { continue }
            let local = time - piece.start
            let rate = rates[piece.id] ?? 1
            player.volume = Float(min(Double(piece.volume) / 100, 1) * Self.fade(piece, at: local))
            let wanted = piece.offset + local * rate
            let settled = Date().timeIntervalSince(seekedAt[piece.id] ?? .distantPast) > 1.5
            switch player.timeControlStatus {
            case .paused:
                StudioAudioSession.shared.begin()
                player.seek(to: CMTime(seconds: wanted, preferredTimescale: 600), toleranceBefore: .zero, toleranceAfter: .zero)
                player.play()
                player.rate = Float(rate)
                seekedAt[piece.id] = Date()
            case .playing where settled && abs(player.currentTime().seconds - wanted) > 0.35:
                player.seek(to: CMTime(seconds: wanted, preferredTimescale: 600), toleranceBefore: .zero, toleranceAfter: .zero)
                seekedAt[piece.id] = Date()
            default:
                break
            }
        }
        for (id, player) in players where !heard.contains(id) { player.pause() }
    }

    func stop() {
        players.values.forEach { $0.pause() }
        players = [:]
        urls = [:]
        seekedAt = [:]
        // La musique qu'on écoutait avant (autre app, enceinte Bluetooth) reprend.
        StudioAudioSession.shared.end()
    }

    private static func isMovie(_ url: URL) -> Bool {
        ["mov", "mp4", "m4v", "qt"].contains(url.pathExtension.lowercased())
    }

    /// La seule piste audio d'une vidéo, pour l'écouter sans en décoder l'image ; `nil` : la vidéo est muette.
    private static func audioOnly(_ url: URL) async -> AVPlayerItem? {
        let asset = AVURLAsset(url: url)
        guard let track = try? await asset.loadTracks(withMediaType: .audio).first,
              let duration = try? await asset.load(.duration)
        else { return nil }
        let composition = AVMutableComposition()
        guard let audio = composition.addMutableTrack(withMediaType: .audio, preferredTrackID: kCMPersistentTrackID_Invalid),
              (try? audio.insertTimeRange(CMTimeRange(start: .zero, duration: duration), of: track, at: .zero)) != nil
        else { return nil }
        return AVPlayerItem(asset: composition)
    }

    private static func fade(_ piece: StudioSoundPiece, at local: Double) -> Double {
        var level = 1.0
        if piece.fadeIn > 0 { level = min(level, local / piece.fadeIn) }
        if piece.fadeOut > 0 { level = min(level, (piece.length - local) / piece.fadeOut) }
        return min(max(level, 0), 1)
    }
}

/// Les pistes Son seules jouées en boucle sur l'aperçu (la musique des photos), ou une fois (un morceau).
@MainActor
@Observable
final class StudioMixPlayer {
    private(set) var isPlaying = false
    @ObservationIgnored private let deck = StudioSoundDeck()
    @ObservationIgnored private var clock: Task<Void, Never>?

    func play(_ session: StudioSession, loops: Bool = true) {
        stop()
        isPlaying = true
        clock = Task { [weak self] in
            var time = 0.0
            var last = Date()
            while !Task.isCancelled {
                try? await Task.sleep(for: .milliseconds(50))
                let now = Date()
                time += now.timeIntervalSince(last)
                last = now
                if time >= session.mixLength {
                    guard loops else { break }
                    time = 0
                }
                self?.deck.sync(session.audibleSounds(at: time, solo: nil, clipsSpeak: false), files: session.soundFiles, at: time)
            }
            self?.deck.stop()
            if !Task.isCancelled { self?.isPlaying = false }
        }
    }

    func stop() {
        clock?.cancel()
        clock = nil
        deck.stop()
        isPlaying = false
    }

    func toggle(_ session: StudioSession, loops: Bool = true) {
        if isPlaying { stop() } else { play(session, loops: loops) }
    }
}

/// La musique d'une publication : la bibliothèque libre et mes fichiers ; un morceau choisi, on passe tout de suite à
/// ses pistes Son, où l'on en ajoute d'autres, coupe, décale, et règle la durée à la seconde près.
struct StudioMusicScreen: View {
    /// Par où l'écran s'ouvre : la liste des morceaux, ou les pistes déjà posées.
    enum Opening: Identifiable {
        case list, tracks
        var id: Self { self }
    }

    let session: StudioSession
    let onClose: () -> Void
    @State private var showsTracks: Bool
    @State private var isPickingFile = false
    @State private var isPreparing = false

    init(session: StudioSession, opening: Opening, onClose: @escaping () -> Void) {
        self.session = session
        self.onClose = onClose
        _showsTracks = State(initialValue: opening == .tracks && session.hasSoundMix)
    }

    var body: some View {
        ZStack {
            if showsTracks {
                StudioMontageView(session: session, onBack: onClose, onNext: onClose, soundOnly: true)
                    .transition(.move(edge: .trailing))
            } else {
                VStack(spacing: 10) {
                    StudioBar(leading: String(localized: "Annuler"), title: String(localized: "Musique"), onLeading: onClose)
                    StudioLibraryList(center: session.center, onFiles: { isPickingFile = true }, onDinizSound: { card in
                        session.startSoundMix(with: card.sound)
                        withAnimation(.easeOut(duration: 0.22)) { showsTracks = true }
                    }) { track in
                        guard track.url != nil else { return }
                        session.startSoundMix(with: track)
                        withAnimation(.easeOut(duration: 0.22)) { showsTracks = true }
                    }
                }
                .padding(.top, DinizSpacing.sm)
            }
            if isPreparing {
                ProgressView().tint(.white).padding(20).background(RoundedRectangle(cornerRadius: 14).fill(.black.opacity(0.6)))
            }
        }
        .foregroundStyle(.white)
        .background(Color(dinizHex: 0x0A0A0B).ignoresSafeArea())
        .fileImporter(isPresented: $isPickingFile, allowedContentTypes: [.audio]) { result in
            guard case .success(let picked) = result else { return }
            isPreparing = true
            Task {
                await session.startSoundMix(with: picked)
                isPreparing = false
                if session.hasSoundMix { withAnimation(.easeOut(duration: 0.22)) { showsTracks = true } }
            }
        }
    }
}

/// Le passage d'un fichier son dans un morceau de piste : le fichier entier en barres, la fenêtre blanche (la durée du
/// morceau) qu'on fait glisser dessus.
struct StudioPassageBand: View {
    /// La durée du fichier entier, et celle du morceau posé.
    let total: Double
    let window: Double
    let start: Double
    let onChange: (Double) -> Void
    var onEnd: () -> Void = {}
    @State private var grab: Double?

    var body: some View {
        // Le temps va de gauche à droite dans toutes les langues : la bande ne se retourne pas.
        band.dinizFixedLayout()
    }

    private var band: some View {
        GeometryReader { geo in
            let full = max(total, 1)
            let windowWidth = max(geo.size.width * window / full, 24)
            let x = geo.size.width * start / full
            ZStack(alignment: .leading) {
                Canvas { context, size in
                    let step: CGFloat = 4
                    var position: CGFloat = 0
                    var k = 0
                    while position < size.width {
                        let value = 0.3 + 0.7 * abs(sin(Double(k) * 0.55) * cos(Double(k) * 0.21))
                        let height = size.height * value
                        context.fill(
                            Path(roundedRect: CGRect(x: position, y: (size.height - height) / 2, width: 2, height: height), cornerRadius: 1),
                            with: .color(.white.opacity(0.35))
                        )
                        position += step
                        k += 1
                    }
                }
                RoundedRectangle(cornerRadius: 8)
                    .strokeBorder(.white, lineWidth: 2.5)
                    .background(RoundedRectangle(cornerRadius: 8).fill(.white.opacity(0.12)))
                    .frame(width: windowWidth)
                    .offset(x: min(x, max(geo.size.width - windowWidth, 0)))
            }
            .contentShape(Rectangle())
            .gesture(
                DragGesture(minimumDistance: 0)
                    .onChanged { value in
                        if grab == nil { grab = start }
                        let moved = Double(value.translation.width / max(geo.size.width, 1)) * full
                        onChange(((min(max((grab ?? 0) + moved, 0), max(total - window, 0))) * 10).rounded() / 10)
                    }
                    .onEnded { _ in
                        grab = nil
                        onEnd()
                    }
            )
        }
        .frame(height: 52)
        .accessibilityElement()
        .accessibilityLabel("Passage")
        .accessibilityValue("De \(studioClock(start)) à \(studioClock(start + window))")
        .accessibilityAdjustableAction { direction in
            onChange(min(max(start + (direction == .increment ? 1 : -1), 0), max(total - window, 0)))
            onEnd()
        }
    }
}

/// La musique posée sur une publication, pendant qu'on la façonne (photos ou texte) : le passage joué en boucle sur
/// l'aperçu (ou les pistes Son), sa pastille, et l'écran de la musique quand on l'ouvre. Une seule pièce pour la
/// retouche des photos et l'écriture d'un texte : ils se comportent pareil.
@MainActor
@Observable
final class StudioMusicPlayback {
    /// La musique ouverte (liste des morceaux ou pistes) ; nulle : refermée.
    var opening: StudioMusicScreen.Opening?
    @ObservationIgnored let loop = StudioLoopPlayer()
    @ObservationIgnored let mix = StudioMixPlayer()
    private var isPausedByHand = false

    /// Ce qui relance la musique : les pistes Son (ou l'ancien son unique), la musique ouverte ou refermée.
    func key(_ session: StudioSession) -> String {
        "\(session.hasSoundMix)|\(session.sound?.playableURL?.absoluteString ?? "")|\(session.draft.soundStart)|\(session.draft.soundLength)|\(opening == nil)"
    }

    /// Les pistes Son jouent en boucle sur l'aperçu tant que la musique est refermée (sauf pause à la main).
    func play(_ session: StudioSession) {
        if session.hasSoundMix {
            loop.stop()
            if opening == nil, !isPausedByHand { mix.play(session) } else { mix.stop() }
            return
        }
        mix.stop()
        guard opening == nil, let url = session.sound?.playableURL else {
            loop.stop()
            return
        }
        loop.loop(url, from: session.draft.soundStart, length: Self.passageLength(session), autoplay: !isPausedByHand)
    }

    func open(_ opening: StudioMusicScreen.Opening) {
        loop.pause()
        mix.stop()
        self.opening = opening
    }

    func stop() {
        loop.stop()
        mix.stop()
    }

    /// La note : les pistes si elles existent, sinon la liste des morceaux.
    func openFromNote(_ session: StudioSession) { open(session.hasSoundMix ? .tracks : .list) }

    private static func passageLength(_ session: StudioSession) -> Double {
        guard let sound = session.sound, sound.duration > 0 else { return session.draft.soundLength }
        return max(min(session.draft.soundLength, sound.duration - session.draft.soundStart), 0.5)
    }

    /// La pastille du morceau posé (rien s'il n'y en a pas) : ▶/⏸, changer, modifier les pistes, retirer.
    @ViewBuilder
    func pill(_ session: StudioSession) -> some View {
        if session.hasSoundMix {
            let pending = session.sounds.compactMap { session.soundFiles[$0.fileID] }.filter { $0.trackID.isEmpty }
                .map { $0.uploadID.isEmpty ? 0 : session.center.uploads.progress($0.uploadID) ?? 1 }
            StudioSoundPill(
                label: session.mixLabel, progress: pending.min().flatMap { $0 < 1 ? $0 : nil }, isPlaying: mix.isPlaying, canPlay: true,
                onToggle: { [self] in
                    mix.toggle(session)
                    isPausedByHand = !mix.isPlaying
                },
                choices: [
                    .init(title: String(localized: "Modifier les pistes")) { [self] in open(.tracks) },
                    .init(title: String(localized: "Changer de morceau")) { [self] in open(.list) },
                    .init(title: String(localized: "Retirer"), isDestructive: true) { [self] in
                        mix.stop()
                        session.clearSoundMix()
                        session.scheduleSave()
                    },
                ]
            )
        } else if let sound = session.sound {
            let progress: Double? = sound.trackID.isEmpty
                ? (sound.uploadID.isEmpty ? 0 : session.center.uploads.progress(sound.uploadID)).flatMap { $0 < 1 ? $0 : nil }
                : nil
            StudioSoundPill(
                label: studioSoundLabel(title: sound.name, license: sound.license), progress: progress, isPlaying: loop.isPlaying,
                canPlay: sound.playableURL != nil,
                onToggle: { [self] in
                    loop.toggle()
                    isPausedByHand = !loop.isPlaying
                },
                choices: [
                    .init(title: String(localized: "Changer de morceau")) { [self] in open(.list) },
                    .init(title: String(localized: "Retirer"), isDestructive: true) { [self] in
                        loop.stop()
                        session.removeSound()
                    },
                ]
            )
        }
    }
}

extension View {
    /// Branche la musique d'une publication sur un écran : la boucle suit le morceau, s'arrête en quittant l'écran, et
    /// l'écran de la musique s'ouvre par-dessus.
    func studioMusic(_ playback: StudioMusicPlayback, session: StudioSession) -> some View {
        modifier(StudioMusicHost(playback: playback, session: session))
    }
}

private struct StudioMusicHost: ViewModifier {
    @Bindable var playback: StudioMusicPlayback
    let session: StudioSession

    func body(content: Content) -> some View {
        content
            .task(id: playback.key(session)) { playback.play(session) }
            .onDisappear { playback.stop() }
            .fullScreenCover(item: $playback.opening) { opening in
                StudioMusicScreen(session: session, opening: opening) { playback.opening = nil }
                    .preferredColorScheme(.dark)
                    .dinizLayer(.work)
            }
    }
}

/// Le son posé, en pastille sur l'aperçu : ▶/⏸ l'écoute ; le reste ouvre ce qu'on peut en faire.
struct StudioSoundPill: View {
    struct Choice: Identifiable {
        let title: String
        var isDestructive = false
        let action: () -> Void
        var id: String { title }
    }

    let label: String
    /// L'envoi d'un fichier en cours ; `nil` : rien à envoyer.
    let progress: Double?
    let isPlaying: Bool
    let canPlay: Bool
    let onToggle: () -> Void
    let choices: [Choice]

    var body: some View {
        HStack(spacing: 7) {
            if canPlay {
                Image(systemName: isPlaying ? "pause.fill" : "play.fill")
                    .font(.system(size: 11, weight: .bold))
                    .frame(width: 30, height: 30)
                    .contentShape(Rectangle())
                    .onTapGesture(perform: onToggle)
                    .accessibilityLabel(isPlaying ? "Mettre la musique en pause" : "Écouter la musique")
                    .accessibilityAddTraits(.isButton)
            } else {
                Image(systemName: "music.note").font(.system(size: 11, weight: .bold)).frame(width: 30, height: 30)
            }
            Menu {
                ForEach(choices) { choice in
                    Button(choice.title, role: choice.isDestructive ? .destructive : nil, action: choice.action)
                }
            } label: {
                HStack(spacing: 6) {
                    Text(label)
                        .font(DinizFont.interface(DinizFontSize.caption, weight: .semibold))
                        .lineLimit(1)
                    if let progress {
                        StudioRing(progress: progress, size: 12)
                    }
                }
                .foregroundStyle(.white)
                .frame(height: 30)
                .padding(.trailing, 11)
            }
            .accessibilityLabel("Musique : \(label)")
        }
        .padding(.leading, 2)
        .background(Capsule().fill(.black.opacity(0.55)))
        .foregroundStyle(.white)
    }
}

/// La note en haut de l'aperçu : elle ouvre la musique.
struct StudioMusicNote: View {
    let action: () -> Void

    var body: some View {
        Image(systemName: "music.note")
            .font(.system(size: 15, weight: .semibold))
            .foregroundStyle(.white)
            .frame(width: 34, height: 34)
            .background(Circle().fill(.black.opacity(0.45)))
            .frame(width: 44, height: 44)
            .contentShape(Rectangle())
            .onTapGesture(perform: action)
            .accessibilityLabel("Musique")
            .accessibilityAddTraits(.isButton)
    }
}

/// « Titre · licence », ou « Titre · Mon fichier ».
func studioSoundLabel(title: String, license: String) -> String {
    let source = license.isEmpty ? String(localized: "Mon fichier") : license
    return "\(title) · \(source)"
}


/// Le son du téléphone pendant qu'on écoute un montage ou ses pistes. On ne le prend qu'au moment de la lecture, une
/// seule fois, et on le rend à la fin : la musique d'une autre app reprend d'elle-même. Le redemander à chaque image
/// renégociait la sortie (enceinte Bluetooth comprise) en boucle et faisait tout ramer.
@MainActor
final class StudioAudioSession {
    static let shared = StudioAudioSession()
    private var isActive = false
    private var observers: [NSObjectProtocol] = []

    private init() {
        let center = NotificationCenter.default
        // Un appel, une alarme, une autre app qui prend le son : on le lâche ; on le reprendra à la prochaine lecture.
        observers.append(center.addObserver(forName: AVAudioSession.interruptionNotification, object: nil, queue: .main) { _ in
            MainActor.assumeIsolated { StudioAudioSession.shared.isActive = false }
        })
        // L'enceinte ou le casque change : la session est reprise proprement à la prochaine lecture.
        observers.append(center.addObserver(forName: AVAudioSession.routeChangeNotification, object: nil, queue: .main) { _ in
            MainActor.assumeIsolated { StudioAudioSession.shared.isActive = false }
        })
    }

    func begin() {
        guard !isActive else { return }
        let session = AVAudioSession.sharedInstance()
        try? session.setCategory(.playback, mode: .moviePlayback, options: [.allowBluetoothA2DP, .allowAirPlay])
        try? session.setActive(true)
        isActive = true
    }

    func end() {
        guard isActive else { return }
        let session = AVAudioSession.sharedInstance()
        try? session.setActive(false, options: .notifyOthersOnDeactivation)
        // La règle de l'app revient (muet : se mêler à la musique), sans reprendre la main tout de suite.
        let muted = UserDefaults.standard.bool(forKey: DinizPreferences.mutedKey)
        try? session.setCategory(.playback, mode: .moviePlayback, options: muted ? [.mixWithOthers] : [])
        isActive = false
    }
}

/// La vraie onde d'un son (règle du son 3) : le niveau du fichier, 50 valeurs par seconde, lu une seule fois hors du
/// fil principal et gardé. On y voit les silences et les attaques.
@MainActor
@Observable
final class StudioWaveforms {
    static let shared = StudioWaveforms()
    nonisolated static let perSecond = 50.0
    private(set) var peaks: [URL: [Float]] = [:]
    private var loading: Set<URL> = []

    /// L'onde d'un fichier si elle est prête ; sinon elle se prépare, et la vue se redessine quand elle l'est.
    func peaks(for url: URL) -> [Float]? {
        if let found = peaks[url] { return found }
        if !loading.contains(url) {
            loading.insert(url)
            Task {
                let read = await Task.detached(priority: .utility) { await Self.read(url) }.value
                peaks[url] = read
                loading.remove(url)
                if peaks.count > 40, let first = peaks.keys.first { peaks[first] = nil }
            }
        }
        return nil
    }

    /// Le niveau maximal de chaque cinquantième de seconde, ramené entre 0 et 1.
    nonisolated private static func read(_ url: URL) async -> [Float] {
        let asset = AVURLAsset(url: url)
        guard let track = try? await asset.loadTracks(withMediaType: .audio).first, let reader = try? AVAssetReader(asset: asset)
        else { return [] }
        let rate = 8_000.0
        let output = AVAssetReaderTrackOutput(track: track, outputSettings: [
            AVFormatIDKey: kAudioFormatLinearPCM, AVLinearPCMBitDepthKey: 16, AVLinearPCMIsFloatKey: false,
            AVLinearPCMIsBigEndianKey: false, AVNumberOfChannelsKey: 1, AVSampleRateKey: rate,
        ])
        reader.add(output)
        guard reader.startReading() else { return [] }
        let bucket = Int(rate / perSecond)
        var result: [Float] = []
        var current: Int16 = 0
        var count = 0
        while let buffer = output.copyNextSampleBuffer(), let block = CMSampleBufferGetDataBuffer(buffer) {
            let length = CMBlockBufferGetDataLength(block)
            var data = [Int16](repeating: 0, count: length / 2)
            data.withUnsafeMutableBytes { raw in
                _ = CMBlockBufferCopyDataBytes(block, atOffset: 0, dataLength: length, destination: raw.baseAddress!)
            }
            for sample in data {
                let level = sample == Int16.min ? Int16.max : abs(sample)
                if level > current { current = level }
                count += 1
                if count == bucket {
                    result.append(Float(current) / Float(Int16.max))
                    current = 0
                    count = 0
                }
            }
        }
        guard let loudest = result.max(), loudest > 0 else { return result }
        // Ramenée à la plus forte : une onde lisible même pour un son enregistré bas.
        return result.map { $0 / loudest }
    }
}
