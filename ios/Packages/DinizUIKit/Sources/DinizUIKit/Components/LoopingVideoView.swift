import AVFoundation
import SwiftUI
import UIKit

/// Vidéo en boucle : plein cadre si elle est au format vertical d'écran, entière sinon. Elle ne joue que si `isActive` ;
/// quittée, elle reprendra au début. La part la plus avancée vue est remontée, et la position de lecture à part.
public struct LoopingVideoView: UIViewRepresentable {
    private let url: URL
    private let fills: Bool?
    private let isActive: Bool
    private let isPaused: Bool
    private let isMuted: Bool
    private let rate: Float
    /// Le doigt sur la barre de lecture : la vidéo s'arrête et montre cet instant (0 à 1) ; `nil` : elle reprend.
    private let scrub: Double?
    private let onPosition: (Double) -> Void
    private let onDuration: (Double) -> Void
    private let onProgress: (Double) -> Void

    /// - Parameters:
    ///   - isPaused: mise en pause par l'utilisateur (un toucher sur la vidéo).
    ///   - rate: vitesse de lecture (2 pendant un appui maintenu à gauche).
    ///   - onPosition: position dans la boucle en cours (0 à 1), pour la barre de lecture : elle revient à 0 à chaque tour.
    ///   - fills: plein cadre (vidéo verticale) ou entière ; `nil` : lu dans le fichier (un flux HLS ne le dit pas).
    public init(
        url: URL, fills: Bool? = nil, isActive: Bool, isPaused: Bool = false, isMuted: Bool = false, rate: Float = 1, scrub: Double? = nil,
        onPosition: @escaping (Double) -> Void = { _ in },
        onDuration: @escaping (Double) -> Void = { _ in },
        onProgress: @escaping (Double) -> Void
    ) {
        self.url = url
        self.fills = fills
        self.isActive = isActive
        self.isPaused = isPaused
        self.isMuted = isMuted
        self.rate = rate
        self.scrub = scrub
        self.onPosition = onPosition
        self.onDuration = onDuration
        self.onProgress = onProgress
    }

    public func makeCoordinator() -> Coordinator { Coordinator() }

    public func makeUIView(context: Context) -> PlayerView {
        let view = PlayerView()
        // Onglet quitté ou écran recouvert : la vue sort de la fenêtre, la vidéo s'arrête ; elle reprend au retour.
        view.onWindowChange = { [weak coordinator = context.coordinator] onScreen in coordinator?.apply(onScreen: onScreen) }
        context.coordinator.attach(url: url, fills: fills, to: view, onProgress: onProgress)
        return view
    }

    public func updateUIView(_ view: PlayerView, context: Context) {
        context.coordinator.onProgress = onProgress
        context.coordinator.onPosition = onPosition
        context.coordinator.onDuration = onDuration
        context.coordinator.setActive(isActive)
        if isActive { context.coordinator.loadIfNeeded() }
        context.coordinator.player.isMuted = isMuted
        context.coordinator.seek(to: scrub)
        context.coordinator.wanted = isActive && !isPaused && scrub == nil && !context.environment.dinizVideosSuspended ? rate : nil
        context.coordinator.apply(onScreen: view.window != nil)
    }

    public static func dismantleUIView(_ view: PlayerView, coordinator: Coordinator) {
        coordinator.detach()
    }

    public final class PlayerView: UIView {
        override public static var layerClass: AnyClass { AVPlayerLayer.self }
        var playerLayer: AVPlayerLayer { layer as! AVPlayerLayer }
        var onWindowChange: (Bool) -> Void = { _ in }

        override public func didMoveToWindow() {
            super.didMoveToWindow()
            onWindowChange(window != nil)
        }
    }

    @MainActor
    public final class Coordinator {
        let player = AVQueuePlayer()
        private var looper: AVPlayerLooper?
        private var observer: Any?
        /// Un flux HLS boucle à la main (fin de lecture → retour au début) : AVPlayerLooper copie des éléments de
        /// fichier, pas des flux.
        private var endObserver: NSObjectProtocol?
        private var streamLoops = 0
        /// En économie, rien n'est chargé avant que la vidéo soit à l'écran : les voisines du fil ne préchargent pas.
        private var pendingURL: URL?
        private var furthest: Double = 0
        private var wasActive = false
        var onProgress: (Double) -> Void = { _ in }
        var onPosition: (Double) -> Void = { _ in }
        var onDuration: (Double) -> Void = { _ in }
        /// Vitesse voulue par la page (`nil` : arrêtée).
        var wanted: Float?
        private var reported: Double = 0
        /// L'instant demandé par la barre, et celui qu'on rejoint : un seul déplacement à la fois, le dernier gagne.
        private var target: Double?
        private var isSeeking = false

        /// Le doigt sur la barre : montrer cet instant (0 à 1), image exacte ; `nil` : rien à faire.
        func seek(to fraction: Double?) {
            guard let fraction, let duration = player.currentItem?.duration.seconds, duration.isFinite, duration > 0 else { return }
            let time = min(max(fraction, 0), 1) * duration
            guard time != target else { return }
            target = time
            chase()
        }

        private func chase() {
            guard !isSeeking, let time = target else { return }
            isSeeking = true
            player.seek(to: CMTime(seconds: time, preferredTimescale: 600), toleranceBefore: .zero, toleranceAfter: .zero) {
                [weak self] _ in
                Task { @MainActor in
                    guard let self else { return }
                    self.isSeeking = false
                    if self.target != time { self.chase() } else { self.target = nil }
                }
            }
        }

        /// Quittée (on a glissé vers une autre œuvre), la vidéo revient au début : on la reprendra du début, comme sur Instagram.
        /// Une simple pause, elle, garde la position.
        func setActive(_ active: Bool) {
            if wasActive && !active {
                player.seek(to: .zero)
                onPosition(0)
            }
            wasActive = active
        }

        func apply(onScreen: Bool) {
            if let rate = wanted, onScreen {
                player.playImmediately(atRate: rate)
            } else {
                player.pause()
            }
        }

        func attach(url: URL, fills: Bool?, to view: PlayerView, onProgress: @escaping (Double) -> Void) {
            self.onProgress = onProgress
            view.playerLayer.player = player
            // Vidéo verticale : plein cadre ; carrée ou paysage : entière, rien n'est coupé.
            view.playerLayer.videoGravity = fills == false ? .resizeAspect : .resizeAspectFill
            player.isMuted = false
            if DinizMediaQuality.current == .economy {
                pendingURL = url
            } else {
                load(url)
            }
            guard fills == nil else { return }
            Task { [weak view] in
                guard let track = try? await AVURLAsset(url: url).loadTracks(withMediaType: .video).first,
                      let (size, transform) = try? await track.load(.naturalSize, .preferredTransform) else { return }
                let shown = size.applying(transform)
                let ratio = abs(shown.height) / max(abs(shown.width), 1)
                if ratio < 1.2 { view?.playerLayer.videoGravity = .resizeAspect }
            }
            observer = player.addPeriodicTimeObserver(forInterval: CMTime(seconds: 0.25, preferredTimescale: 600), queue: .main) {
                [weak self] time in
                MainActor.assumeIsolated { self?.report(time) }
            }
        }

        func loadIfNeeded() {
            guard let url = pendingURL else { return }
            pendingURL = nil
            load(url)
        }

        private func load(_ url: URL) {
            let item = AVPlayerItem(url: url)
            // En économie, peu d'avance : on ne télécharge pas une vidéo entière qu'on quittera peut-être.
            if DinizMediaQuality.current == .economy { item.preferredForwardBufferDuration = 4 }
            guard url.pathExtension == "m3u8" else {
                looper = AVPlayerLooper(player: player, templateItem: item)
                return
            }
            player.replaceCurrentItem(with: item)
            endObserver = NotificationCenter.default.addObserver(
                forName: AVPlayerItem.didPlayToEndTimeNotification, object: item, queue: .main
            ) { [weak self] _ in
                MainActor.assumeIsolated {
                    guard let self else { return }
                    self.streamLoops += 1
                    self.player.seek(to: .zero)
                    if let rate = self.wanted { self.player.playImmediately(atRate: rate) }
                }
            }
        }

        private func report(_ time: CMTime) {
            guard let duration = player.currentItem?.duration.seconds, duration.isFinite, duration > 0 else { return }
            if duration != reported {
                reported = duration
                onDuration(duration)
            }
            // Chaque tour de la boucle repart de 0 : la barre aussi.
            onPosition(min(max(time.seconds / duration, 0), 1))
            // Une boucle complète vaut 100 % vu ; sinon on retient le point le plus avancé.
            if (looper?.loopCount ?? streamLoops) > 0 { furthest = 1 } else { furthest = max(furthest, time.seconds / duration) }
            onProgress(min(furthest, 1))
        }

        func detach() {
            if let observer { player.removeTimeObserver(observer) }
            if let endObserver { NotificationCenter.default.removeObserver(endObserver) }
            player.pause()
            looper = nil
        }
    }
}

/// Vrai quand un écran recouvre le fil (profil ouvert par-dessus) : les vidéos dessous s'arrêtent.
private struct DinizVideosSuspendedKey: EnvironmentKey {
    static let defaultValue = false
}

extension EnvironmentValues {
    public var dinizVideosSuspended: Bool {
        get { self[DinizVideosSuspendedKey.self] }
        set { self[DinizVideosSuspendedKey.self] = newValue }
    }
}
