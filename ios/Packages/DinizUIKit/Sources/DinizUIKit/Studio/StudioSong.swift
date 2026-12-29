import DinizDomain
import SwiftUI
import UniformTypeIdentifiers

/// Un morceau seul : le morceau, rogné à ses deux bouts, et des couches posées par-dessus (une voix, un instrument) dont
/// on choisit quand elles entrent et leur volume. Pas de frise à manier au doigt. Le morceau dure ce qu'il dure une
/// fois rogné ; une couche s'arrête avec lui.
struct StudioSongView: View {
    @Bindable var session: StudioSession
    let onBack: () -> Void
    let onNext: () -> Void
    @State private var playhead = 0.0
    @State private var isPlaying = false
    @State private var deck = StudioSoundDeck()
    @State private var editing: LayerRef?
    @State private var isPickingLibrary = false
    @State private var isPreparing = false

    struct LayerRef: Identifiable { let id: UUID }

    /// Le morceau : le premier son posé ; les autres sont ses couches.
    private var main: StudioSoundPiece? { session.sounds.first }
    private var layers: [StudioSoundPiece] { Array(session.sounds.dropFirst()) }
    private var length: Double { main?.length ?? 0 }

    var body: some View {
        VStack(alignment: .leading, spacing: 16) {
            StudioBar(leading: "‹", title: String(localized: "Façonner"), trailing: String(localized: "Suivant"), trailingEnabled: main != nil, onLeading: {
                stop()
                onBack()
            }) {
                stop()
                onNext()
            }
            StudioSteps(current: .shape, isDuel: !session.draft.battleID.isEmpty)
            ScrollView {
                VStack(alignment: .leading, spacing: 18) {
                    if let main { trim(main) }
                    transport
                    layersList
                }
                .frame(maxWidth: .infinity, alignment: .leading)
                .padding(.horizontal, DinizSpacing.lg)
                .padding(.bottom, DinizSpacing.xl)
            }
        }
        .foregroundStyle(.white)
        .task(id: isPlaying) { await play() }
        .onDisappear { stop() }
        .sheet(isPresented: $isPickingLibrary) {
            Group {
                StudioLibraryPicker(center: session.center, onPickSound: { card in
                    let piece = session.addReusedSound(card, at: layerStart)
                    fitLayer(piece.id)
                    editing = LayerRef(id: piece.id)
                }, onFile: { url in
                    isPreparing = true
                    Task {
                        let piece = await session.addMontageSound(from: url, at: layerStart)
                        isPreparing = false
                        if let piece {
                            fitLayer(piece.id)
                            editing = LayerRef(id: piece.id)
                        }
                    }
                }) { track in
                    let piece = session.addLibrarySound(track, at: layerStart)
                    fitLayer(piece.id)
                    editing = LayerRef(id: piece.id)
                }
                .preferredColorScheme(.dark)
            }
            .dinizLayer(.work)
        }
        .sheet(item: $editing) { ref in
            Group {
            StudioLayerSheet(session: session, layerID: ref.id, songLength: length) { editing = nil }
                .presentationDetents([.medium, .large])
                .preferredColorScheme(.dark)
            }
            .dinizLayer(.work)
        }
    }

    /// Une nouvelle couche entre à la tête de lecture (au début si elle est au bout).
    private var layerStart: Double { playhead < length - 1 ? playhead : 0 }

    // MARK: - Le morceau, rogné à ses deux bouts

    private func trim(_ piece: StudioSoundPiece) -> some View {
        let file = session.soundFileDuration(piece)
        return VStack(alignment: .leading, spacing: 10) {
            Text("Le morceau · \(studioClock(piece.offset)) → \(studioClock(piece.offset + piece.length))")
                .font(DinizFont.interface(DinizFontSize.caption, weight: .semibold))
                .foregroundStyle(.white.opacity(0.65))
            if file > 1 {
                StudioTrimBand(total: file, start: piece.offset, end: piece.offset + piece.length) { start, end in
                    guard let index = session.sounds.firstIndex(where: { $0.id == piece.id }) else { return }
                    session.sounds[index].start = 0
                    session.sounds[index].offset = start
                    session.sounds[index].length = end - start
                    session.mixLength = end - start
                    playhead = min(playhead, end - start)
                    deck.stop()
                } onEnd: {
                    session.scheduleSave()
                }
                Text("Tire les deux bords pour couper le début et la fin.")
                    .font(DinizFont.interface(DinizFontSize.caption))
                    .foregroundStyle(.white.opacity(0.5))
            }
        }
    }

    // MARK: - L'écoute

    private var transport: some View {
        VStack(spacing: 10) {
            HStack(spacing: 18) {
                Button { isPlaying.toggle() } label: {
                    Image(systemName: isPlaying ? "pause.fill" : "play.fill")
                        .font(.system(size: 18, weight: .semibold))
                        .foregroundStyle(Color(dinizHex: 0x0A0A0B))
                        .frame(width: 50, height: 50)
                        .background(Circle().fill(.white))
                }
                .buttonStyle(.plain)
                .accessibilityLabel(isPlaying ? "Pause" : "Écouter le morceau")
                Text("\(studioClock(playhead)) / \(studioClock(length))")
                    .font(DinizFont.interface(DinizFontSize.body, weight: .semibold))
                    .monospacedDigit()
            }
            .frame(maxWidth: .infinity)
            StudioScrubBar(value: playhead, total: max(length, 0.1)) { time in
                playhead = time
                deck.stop()
            }
        }
    }

    private func play() async {
        guard isPlaying else {
            deck.stop()
            return
        }
        if playhead >= length - 0.05 { playhead = 0 }
        var last = Date()
        while isPlaying, !Task.isCancelled {
            try? await Task.sleep(for: .milliseconds(40))
            let now = Date()
            playhead = min(playhead + now.timeIntervalSince(last), length)
            last = now
            deck.sync(session.audibleSounds(at: playhead, solo: nil, clipsSpeak: false), files: session.soundFiles, at: playhead)
            if playhead >= length { isPlaying = false }
        }
        deck.stop()
    }

    private func stop() {
        isPlaying = false
        deck.stop()
    }

    // MARK: - Les couches

    private var layersList: some View {
        VStack(alignment: .leading, spacing: 8) {
            StudioLabel(text: String(localized: "Couches par-dessus"))
            ForEach(layers) { layer in
                Button { editing = LayerRef(id: layer.id) } label: {
                    HStack(spacing: 10) {
                        VStack(alignment: .leading, spacing: 3) {
                            Text(session.soundName(layer))
                                .font(DinizFont.interface(DinizFontSize.bodyLarge, weight: .semibold))
                                .lineLimit(1)
                            Text("entre à \(studioClock(layer.start)) · volume \(layer.volume)")
                                .font(DinizFont.interface(DinizFontSize.caption))
                                .foregroundStyle(.white.opacity(0.6))
                        }
                        .multilineTextAlignment(.leading)
                        Spacer(minLength: 8)
                        StudioMiniWave(seed: layer.fileID).frame(width: 70, height: 24)
                        Image(systemName: "chevron.right").font(.system(size: 12, weight: .semibold)).foregroundStyle(.white.opacity(0.4))
                    }
                    .padding(12)
                    .background(RoundedRectangle(cornerRadius: 12).fill(.white.opacity(0.07)))
                    .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
            }
            if isPreparing {
                HStack(spacing: 10) {
                    ProgressView().tint(.white)
                    Text("Préparation du son…").font(DinizFont.interface(DinizFontSize.body)).foregroundStyle(.white.opacity(0.7))
                }
                .frame(minHeight: 44)
            }
            StudioAction(title: String(localized: "Ajouter une couche"), systemImage: "plus", isPrimary: true) {
                stop()
                isPickingLibrary = true
            }
            if layers.isEmpty {
                Text("Une voix, un instrument, un bruit : posés par-dessus le morceau, à l'instant choisi.")
                    .font(DinizFont.interface(DinizFontSize.caption))
                    .foregroundStyle(.white.opacity(0.5))
            }
        }
    }

    /// Une couche s'arrête avec le morceau.
    private func fitLayer(_ id: UUID) {
        guard let index = session.sounds.firstIndex(where: { $0.id == id }) else { return }
        let piece = session.sounds[index]
        let file = session.soundFileDuration(piece)
        let available = file > 0 ? file - piece.offset : piece.length
        session.sounds[index].length = max(min(available, length - piece.start), 0.5)
        session.scheduleSave()
    }
}

/// Une couche : quand elle entre, son volume, ses fondus, et quel passage de son fichier on entend.
struct StudioLayerSheet: View {
    @Bindable var session: StudioSession
    let layerID: UUID
    let songLength: Double
    let onClose: () -> Void

    private var index: Int? { session.sounds.firstIndex { $0.id == layerID } }

    var body: some View {
        VStack(alignment: .leading, spacing: 16) {
            StudioBar(leading: String(localized: "Retirer"), title: index.map { session.soundName(session.sounds[$0]) } ?? String(localized: "Couche"), trailing: "OK", onLeading: {
                session.sounds.removeAll { $0.id == layerID }
                session.scheduleSave()
                onClose()
            }, onTrailing: onClose)
            if let index {
                let layer = session.sounds[index]
                let file = session.soundFileDuration(layer)
                ScrollView {
                    VStack(alignment: .leading, spacing: 18) {
                        VStack(alignment: .leading, spacing: 6) {
                            StudioLabel(text: String(localized: "Entre à \(studioClock(layer.start))"))
                            StudioWheel(
                                title: String(localized: "Entre à"), value: layer.start, step: 0.5, range: 0...max(songLength - 0.5, 0),
                                display: studioClock(layer.start), showsTitle: false
                            ) { start in
                                session.sounds[index].start = start
                                let available = file > 0 ? file - layer.offset : layer.length
                                session.sounds[index].length = max(min(available, songLength - start), 0.5)
                                session.scheduleSave()
                            }
                        }
                        VStack(alignment: .leading, spacing: 6) {
                            StudioLabel(text: String(localized: "Volume \(layer.volume)"))
                            Slider(value: Binding(get: { Double(layer.volume) }, set: {
                                session.sounds[index].volume = Int($0.rounded())
                                session.scheduleSave()
                            }), in: 0...100)
                            .tint(.white)
                        }
                        VStack(alignment: .leading, spacing: 6) {
                            StudioLabel(text: String(localized: "Fondus"))
                            HStack(spacing: 8) {
                                ForEach([0.0, 1.0, 2.0], id: \.self) { value in
                                    chip(value == 0 ? String(localized: "Sans") : String(localized: "\(Int(value)) s"), isOn: layer.fadeIn == value && layer.fadeOut == value) {
                                        session.sounds[index].fadeIn = value
                                        session.sounds[index].fadeOut = value
                                        session.scheduleSave()
                                    }
                                }
                            }
                        }
                        if file > layer.length + 0.5 {
                            VStack(alignment: .leading, spacing: 6) {
                                StudioLabel(text: String(localized: "Passage · \(studioClock(layer.offset)) → \(studioClock(layer.offset + layer.length))"))
                                StudioPassageBand(total: file, window: layer.length, start: layer.offset) { offset in
                                    session.sounds[index].offset = offset
                                } onEnd: {
                                    session.scheduleSave()
                                }
                            }
                        }
                    }
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .padding(.horizontal, DinizSpacing.lg)
                }
            }
            Spacer(minLength: 0)
        }
        .padding(.top, DinizSpacing.sm)
        .foregroundStyle(.white)
        .background(Color(dinizHex: 0x141416).ignoresSafeArea())
    }

    private func chip(_ title: String, isOn: Bool, action: @escaping () -> Void) -> some View {
        Text(title)
            .font(DinizFont.interface(DinizFontSize.caption, weight: .semibold))
            .foregroundStyle(isOn ? Color(dinizHex: 0x0A0A0B) : .white)
            .padding(.horizontal, 14)
            .frame(height: 30)
            .background(Capsule().fill(isOn ? Color.white : Color.white.opacity(0.14)))
            .frame(minHeight: 44)
            .contentShape(Rectangle())
            .onTapGesture(perform: action)
            .accessibilityAddTraits(isOn ? [.isButton, .isSelected] : .isButton)
    }
}

/// Le fichier entier en barres, et la partie gardée entre deux poignées blanches qu'on tire : le début, la fin.
struct StudioTrimBand: View {
    let total: Double
    let start: Double
    let end: Double
    let onChange: (_ start: Double, _ end: Double) -> Void
    var onEnd: () -> Void = {}
    @State private var grab: (start: Double, end: Double)?

    var body: some View {
        GeometryReader { geo in
            let full = max(total, 0.1)
            let x0 = geo.size.width * start / full
            let x1 = geo.size.width * end / full
            ZStack(alignment: .leading) {
                StudioMiniWave(seed: nil, density: 4).opacity(0.5)
                Rectangle().fill(.black.opacity(0.55)).frame(width: max(x0, 0))
                Rectangle().fill(.black.opacity(0.55)).frame(width: max(geo.size.width - x1, 0)).offset(x: x1)
                RoundedRectangle(cornerRadius: 8)
                    .strokeBorder(.white, lineWidth: 2.5)
                    .frame(width: max(x1 - x0, 12))
                    .offset(x: x0)
                    .allowsHitTesting(false)
                handle.offset(x: x0 - 11).gesture(drag(geo.size.width, full, leading: true))
                handle.offset(x: x1 - 11).gesture(drag(geo.size.width, full, leading: false))
            }
        }
        .frame(height: 64)
        .accessibilityElement()
        .accessibilityLabel("Le morceau gardé")
        .accessibilityValue("De \(studioClock(start)) à \(studioClock(end))")
    }

    private var handle: some View {
        RoundedRectangle(cornerRadius: 3)
            .fill(.white)
            .frame(width: 10, height: 64)
            .overlay(Capsule().fill(Color(dinizHex: 0x0A0A0B).opacity(0.5)).frame(width: 2, height: 16))
            .frame(width: 22)
            .contentShape(Rectangle())
    }

    private func drag(_ width: CGFloat, _ full: Double, leading: Bool) -> some Gesture {
        DragGesture(minimumDistance: 1)
            .onChanged { value in
                if grab == nil { grab = (start, end) }
                guard let grab else { return }
                let moved = Double(value.translation.width / max(width, 1)) * full
                if leading {
                    onChange(((min(max(grab.start + moved, 0), grab.end - 1)) * 10).rounded() / 10, grab.end)
                } else {
                    onChange(grab.start, ((max(min(grab.end + moved, total), grab.start + 1)) * 10).rounded() / 10)
                }
            }
            .onEnded { _ in
                grab = nil
                onEnd()
            }
    }
}

/// Une petite onde dessinée : la même pour un même fichier.
struct StudioMiniWave: View {
    let seed: UUID?
    var density: CGFloat = 3

    var body: some View {
        Canvas { context, size in
            let bytes = seed.map { value in withUnsafeBytes(of: value.uuid) { Array($0) } } ?? []
            var x: CGFloat = 0
            var k = 0
            while x < size.width {
                let value = bytes.isEmpty
                    ? 0.3 + 0.7 * abs(sin(Double(k) * 0.55) * cos(Double(k) * 0.21))
                    : 0.25 + 0.6 * Double(bytes[k % bytes.count]) / 255
                let height = size.height * value
                context.fill(Path(CGRect(x: x, y: (size.height - height) / 2, width: 1.6, height: height)), with: .color(.white.opacity(0.55)))
                x += density
                k += 1
            }
        }
    }
}
