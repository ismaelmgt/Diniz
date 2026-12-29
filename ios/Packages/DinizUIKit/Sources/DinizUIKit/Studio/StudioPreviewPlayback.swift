import AVFoundation
import DinizDomain
import SwiftUI

/// L'aperçu qui bouge (C15) : la publication telle qu'elle passera dans le fil, en boucle. Une vidéo seule tourne avec
/// ses retouches et son volume ; des photos jouent leur son posé (le passage choisi) ; un montage se lit sur ses pistes,
/// prises, éléments posés par-dessus, textes et pistes Son, comme dans l'atelier de montage.
struct StudioPreviewPlayback: View {
    let session: StudioSession

    var body: some View {
        if session.isMontage, !session.clips.isEmpty {
            StudioMontagePlayback(session: session)
        } else if let item = session.items.first, item.isVideo, let url = item.videoURL, session.items.count == 1 {
            StudioVideoPreview(url: url, edit: item.edit, filters: session.center.filters, aspect: session.draft.aspect)
                .aspectRatio(contentMode: .fit)
        } else if let item = session.items.first {
            StudioPhotoPreview(item: item, aspect: session.draft.aspect, filters: session.center.filters, showsOriginal: false)
                .overlay { StudioPreviewSound(session: session) }
        }
    }
}

/// Le son posé sur des photos ou sur un texte, tant que l'aperçu est à l'écran : ses pistes Son en boucle, ou le
/// passage choisi d'un seul morceau.
struct StudioPreviewSound: View {
    let session: StudioSession
    @State private var mix = StudioMixPlayer()

    var body: some View {
        if session.hasSoundMix {
            Color.clear
                .allowsHitTesting(false)
                .accessibilityHidden(true)
                .onAppear { mix.play(session) }
                .onDisappear { mix.stop() }
        } else if let url = session.sound?.playableURL {
            StudioPassagePlayer(url: url, start: session.draft.soundStart, length: session.draft.soundLength)
        }
    }
}

/// Le son posé sur des photos : le passage choisi, en boucle, tant que l'aperçu est à l'écran.
struct StudioPassagePlayer: View {
    let url: URL
    let start: Double
    let length: Double
    @State private var player = AVPlayer()
    @State private var observer: Any?

    var body: some View {
        Color.clear
            .allowsHitTesting(false)
            .accessibilityHidden(true)
            .task(id: url) {
                StudioAudioSession.shared.begin()
                player.replaceCurrentItem(with: AVPlayerItem(url: url))
                let from = CMTime(seconds: start, preferredTimescale: 600)
                await player.seek(to: from, toleranceBefore: .zero, toleranceAfter: .zero)
                if let observer { player.removeTimeObserver(observer) }
                let end = start + (length > 0 ? length : 60)
                observer = player.addPeriodicTimeObserver(forInterval: CMTime(seconds: 0.2, preferredTimescale: 600), queue: .main) { [player] time in
                    if time.seconds >= end { player.seek(to: from, toleranceBefore: .zero, toleranceAfter: .zero) }
                }
                player.play()
            }
            .onDisappear {
                player.pause()
                if let observer { player.removeTimeObserver(observer) }
                observer = nil
                StudioAudioSession.shared.end()
            }
    }
}

/// Un montage lu dans l'aperçu : la prise sous la tête de lecture, ce qui est posé par-dessus, les textes de cet
/// instant et les pistes Son, en boucle du début à la fin.
private struct StudioMontagePlayback: View {
    let session: StudioSession
    @State private var playhead = 0.0
    private let frames = MontageFrames.shared
    @State private var deck = StudioSoundDeck()
    @State private var noSelection: UUID?
    private static let frameAspect = 9.0 / 16.0

    var body: some View {
        GeometryReader { geo in
            let size = Self.fitted(in: geo.size)
            ZStack {
                currentFrame
                ForEach(session.layers.filter { playhead >= $0.start && playhead < $0.end }) { layer in
                    Group {
                        if let image = session.item(layer.itemID)?.preview {
                            Image(uiImage: image).resizable().scaledToFit()
                        }
                    }
                    .frame(width: size.width * layer.width)
                    .rotationEffect(.degrees(layer.rotation))
                    .position(x: layer.x * size.width, y: layer.y * size.height)
                }
                StudioTextCanvas(
                    texts: .constant(session.montageTexts), contentAspect: Self.frameAspect, isEditing: false,
                    selection: $noSelection, time: playhead, onChange: {}, onEdit: { _ in }
                )
            }
            .frame(width: size.width, height: size.height)
            .clipped()
            .position(x: geo.size.width / 2, y: geo.size.height / 2)
            .allowsHitTesting(false)
        }
        .task { await play() }
        .onDisappear { deck.stop() }
    }

    @ViewBuilder
    private var currentFrame: some View {
        if let (index, local) = session.clip(at: playhead), let item = session.item(session.clips[index].itemID) {
            let clip = session.clips[index]
            if item.isVideo, let url = item.videoURL {
                MontageFrameView(frames: frames, url: url, time: clip.edit.trimStart + local * clip.edit.speed, poster: item.preview, fills: true)
            } else if let image = item.preview {
                Image(uiImage: image).resizable().scaledToFill()
            }
        }
    }

    private func play() async {
        let total = session.montageDuration
        guard total > 0 else { return }
        var last = Date()
        while !Task.isCancelled {
            try? await Task.sleep(for: .milliseconds(40))
            let now = Date()
            playhead += now.timeIntervalSince(last)
            last = now
            if playhead >= total {
                // En boucle, comme dans le fil.
                playhead = 0
                deck.stop()
            }
            let heard = session.heardMontage(at: playhead, solo: nil)
            deck.sync(heard.pieces, files: heard.files, at: playhead, rates: heard.rates)
        }
        deck.stop()
    }

    private static func fitted(in box: CGSize) -> CGSize {
        let width = min(box.width, box.height * frameAspect)
        return CGSize(width: width, height: width / frameAspect)
    }
}
