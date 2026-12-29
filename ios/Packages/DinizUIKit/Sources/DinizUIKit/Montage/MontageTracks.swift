import AVFoundation
import SwiftUI
import UniformTypeIdentifiers

/// Piste image : toute la vidéo d'origine ; les poignées gardent le passage voulu.
struct ImageTrack: View {
    @Binding var settings: MontageSettings
    let duration: Double
    /// Position de lecture, en secondes du montage.
    let position: Double

    var body: some View {
        GeometryReader { geometry in
            let scale = geometry.size.width / max(duration, 0.1)
            let start = settings.trimStart * scale, end = settings.trimEnd * scale
            ZStack(alignment: .leading) {
                RoundedRectangle(cornerRadius: 6).fill(DinizPalette.surfaceRaised)
                Rectangle().fill(DinizPalette.textPrimary.opacity(0.25))
                    .frame(width: max(end - start, 0)).offset(x: start)
                RoundedRectangle(cornerRadius: 6).strokeBorder(DinizPalette.textPrimary, lineWidth: 2)
                    .frame(width: max(end - start, 0)).offset(x: start)
                handle.offset(x: start - 6)
                    .gesture(DragGesture().onChanged { value in
                        settings.trimStart = min(max(value.location.x / scale, 0), settings.trimEnd - 1)
                    })
                    .accessibilityLabel("Début")
                handle.offset(x: end - 6)
                    .gesture(DragGesture().onChanged { value in
                        settings.trimEnd = max(min(value.location.x / scale, duration), settings.trimStart + 1)
                    })
                    .accessibilityLabel("Fin")
                Rectangle().fill(DinizPalette.textPrimary).frame(width: 2)
                    .offset(x: start + position * scale).allowsHitTesting(false)
            }
        }
        .frame(height: 40)
    }

    private var handle: some View {
        Capsule().fill(DinizPalette.textPrimary).frame(width: 12, height: 40)
    }
}

/// Piste son : le morceau entier, à faire glisser sous l'image pour caler un moment sur un geste.
struct SoundTrack: View {
    @Binding var settings: MontageSettings
    let sourceDuration: Double
    let soundDuration: Double
    let levels: [Float]
    let position: Double
    @State private var dragFrom: Double?

    var body: some View {
        GeometryReader { geometry in
            let scale = geometry.size.width / max(sourceDuration, 0.1)
            let start = settings.trimStart * scale, end = settings.trimEnd * scale
            ZStack(alignment: .leading) {
                RoundedRectangle(cornerRadius: 6).fill(DinizPalette.surface)
                waveform
                    .frame(width: soundDuration * scale)
                    .offset(x: start - settings.soundStart * scale)
                RoundedRectangle(cornerRadius: 6).strokeBorder(DinizPalette.textPrimary, lineWidth: 2)
                    .frame(width: max(end - start, 0)).offset(x: start)
                Rectangle().fill(DinizPalette.textPrimary).frame(width: 2)
                    .offset(x: start + position * scale).allowsHitTesting(false)
            }
            .clipShape(RoundedRectangle(cornerRadius: 6))
            .contentShape(Rectangle())
            .gesture(DragGesture().onChanged { value in
                let from = dragFrom ?? settings.soundStart
                dragFrom = from
                settings.soundStart = min(max(from - value.translation.width / scale, 0), max(soundDuration - 0.5, 0))
            }.onEnded { _ in dragFrom = nil })
        }
        .frame(height: 40)
        .accessibilityLabel("Son ajouté, glisser pour caler")
    }

    /// Forme d'onde réelle du son, étalée sur toute sa durée.
    private var waveform: some View {
        GeometryReader { geometry in
            let step = geometry.size.width / CGFloat(max(levels.count, 1))
            Path { path in
                for (index, level) in levels.enumerated() {
                    let x = CGFloat(index) * step + step / 2
                    let height = max(CGFloat(level) * geometry.size.height * 0.8, 2)
                    path.addRect(CGRect(x: x - 0.75, y: (geometry.size.height - height) / 2, width: 1.5, height: height))
                }
            }
            .fill(DinizPalette.textSecondary)
        }
    }
}

/// Lecteur nu (sans contrôles système) pour l'aperçu du montage.
struct MontagePlayerView: UIViewRepresentable {
    let player: AVPlayer

    func makeUIView(context: Context) -> PlayerLayerView {
        let view = PlayerLayerView()
        view.playerLayer.player = player
        view.playerLayer.videoGravity = .resizeAspect
        return view
    }

    func updateUIView(_ view: PlayerLayerView, context: Context) {}

    final class PlayerLayerView: UIView {
        override static var layerClass: AnyClass { AVPlayerLayer.self }
        var playerLayer: AVPlayerLayer { layer as! AVPlayerLayer }
    }
}
