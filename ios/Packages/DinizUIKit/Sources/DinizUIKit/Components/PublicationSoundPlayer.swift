import AVFoundation
import SwiftUI

/// Son d'une publication (photos, carrousel, morceau seul) : joué en boucle tant qu'elle est active, coupé avec le
/// bouton muet. Un morceau dit où il en est (`onPosition`, de 0 à 1) et va à l'instant que montre la barre de lecture
/// (`scrub`) : il s'arrête sous le doigt et reprend au lâcher.
struct PublicationSoundPlayer: View {
    let url: URL
    let isActive: Bool
    let isMuted: Bool
    var isPaused = false
    var rate: Float = 1
    var scrub: Double?
    var onPosition: ((Double) -> Void)?
    var onDuration: ((Double) -> Void)?
    @State private var player = AVQueuePlayer()
    @State private var looper: AVPlayerLooper?
    @State private var observer: Any?
    @State private var duration = 0.0

    var body: some View {
        Color.clear
            .allowsHitTesting(false)
            .accessibilityHidden(true)
            .onAppear {
                if looper == nil { looper = AVPlayerLooper(player: player, templateItem: AVPlayerItem(url: url)) }
                watch()
                apply()
            }
            .onChange(of: isActive) { _, _ in apply() }
            .onChange(of: isMuted) { _, _ in apply() }
            .onChange(of: isPaused) { _, _ in apply() }
            .onChange(of: rate) { _, _ in apply() }
            .onChange(of: scrub) { _, new in
                if let new {
                    player.pause()
                    seek(to: new)
                } else {
                    apply()
                }
            }
            .onDisappear {
                player.pause()
                if let observer { player.removeTimeObserver(observer) }
                observer = nil
            }
    }

    private func apply() {
        player.isMuted = isMuted
        if isActive {
            if scrub == nil, !isPaused { player.playImmediately(atRate: rate) } else { player.pause() }
        } else {
            player.pause()
            player.seek(to: .zero)
            onPosition?(0)
        }
    }

    /// Où en est le son, quatre fois par seconde.
    private func watch() {
        guard onPosition != nil, observer == nil else { return }
        observer = player.addPeriodicTimeObserver(forInterval: CMTime(seconds: 0.25, preferredTimescale: 600), queue: .main) { time in
            MainActor.assumeIsolated {
                if let length = player.currentItem?.duration.seconds, length.isFinite, length > 0 {
                    if length != duration {
                        duration = length
                        onDuration?(length)
                    }
                    if scrub == nil { onPosition?(min(max(time.seconds / length, 0), 1)) }
                }
            }
        }
    }

    private func seek(to fraction: Double) {
        guard duration > 0 else { return }
        player.seek(to: CMTime(seconds: fraction * duration, preferredTimescale: 600), toleranceBefore: .zero, toleranceAfter: .zero)
    }
}
