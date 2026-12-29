import AVFoundation
import DinizDomain
import SwiftUI

/// Ce qui ouvre la page d'un son ; `stamps` : tous les sons d'une œuvre qui en porte plusieurs.
struct SoundPageRef: Identifiable {
    let id: String
    var stamps: [SoundStamp] = []
}

/// Les sons d'une œuvre qui en porte plusieurs, dans l'ordre où ils sont posés : chacun avec sa pochette et le nom de son
/// auteur ; en toucher un ouvre sa page.
struct SoundStampsScreen: View {
    let stamps: [SoundStamp]
    @State private var opened: SoundStamp?

    var body: some View {
        if let opened {
            VStack(alignment: .leading, spacing: 0) {
                Button { self.opened = nil } label: {
                    Label("Les sons", systemImage: "chevron.left")
                        .font(DinizFont.interface(DinizFontSize.body, weight: .semibold))
                        .foregroundStyle(DinizPalette.textPrimary)
                        .frame(minHeight: 44)
                        .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .padding(.horizontal, DinizSpacing.lg)
                .padding(.top, DinizSpacing.md)
                SoundScreen(soundID: opened.id).id(opened.id)
            }
            .background(DinizPalette.background.ignoresSafeArea())
        } else {
            ScrollView {
                VStack(alignment: .leading, spacing: 4) {
                    Text("\(stamps.count) sons sur cette œuvre")
                        .font(DinizFont.interface(DinizFontSize.workTitle, weight: .semibold))
                        .foregroundStyle(DinizPalette.textPrimary)
                        .padding(.bottom, DinizSpacing.sm)
                    ForEach(stamps, id: \.id) { stamp in row(stamp) }
                }
                .frame(maxWidth: .infinity, alignment: .leading)
                .padding(DinizSpacing.lg)
            }
            .background(DinizPalette.background.ignoresSafeArea())
        }
    }

    private func row(_ stamp: SoundStamp) -> some View {
        Button { opened = stamp } label: {
            HStack(spacing: 12) {
                AsyncImage(url: stamp.coverURL) { phase in
                    if let image = phase.image {
                        image.resizable().scaledToFill()
                    } else {
                        DinizPalette.surfaceRaised.overlay { Image(systemName: "waveform").foregroundStyle(DinizPalette.textMuted) }
                    }
                }
                .frame(width: 44, height: 44)
                .clipShape(RoundedRectangle(cornerRadius: 8))
                VStack(alignment: .leading, spacing: 2) {
                    Text(stamp.name)
                        .font(DinizFont.interface(DinizFontSize.body, weight: .semibold))
                        .foregroundStyle(DinizPalette.textPrimary)
                        .lineLimit(1)
                    Text(stamp.authorHandle.isEmpty ? "Son sans nom d'auteur" : "@\(stamp.authorHandle)")
                        .font(DinizFont.interface(DinizFontSize.caption))
                        .foregroundStyle(DinizPalette.textSecondary)
                }
                Spacer()
                Image(systemName: "chevron.right")
                    .font(.system(size: 13, weight: .semibold))
                    .foregroundStyle(DinizPalette.textMuted)
            }
            .padding(.vertical, 8)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityLabel("Son : \(stamp.label)")
        .accessibilityHint("Ouvre la page du son")
    }
}

/// La page d'un son : l'écouter, l'utiliser, les œuvres qui le portent (l'originale d'abord). L'auteur l'ouvre ou le
/// ferme à la reprise (pour la suite) ; les autres peuvent signaler un son qui n'est pas à qui l'a posté.
public struct SoundScreen: View {
    let soundID: String
    @Environment(\.publicationCenter) private var center
    @Environment(\.dinizEcho) private var echo
    @State private var sound: DinizSound?
    @State private var failure: String?
    @State private var message: String?
    @State private var isPlaying = false
    @State private var player = AVPlayer()
    @State private var isUsing = false
    @State private var isReporting = false
    @State private var viewing: SoundPageRef?

    public init(soundID: String) {
        self.soundID = soundID
    }

    public var body: some View {
        ScrollView {
            if let sound {
                content(sound)
            } else if let failure {
                Text(failure)
                    .font(DinizFont.interface(DinizFontSize.body))
                    .foregroundStyle(DinizPalette.textSecondary)
                    .frame(maxWidth: .infinity)
                    .padding(.top, 80)
            } else {
                ProgressView().frame(maxWidth: .infinity).padding(.top, 80)
            }
        }
        .background(DinizPalette.background.ignoresSafeArea())
        .task { await load() }
        .onDisappear { player.pause() }
        .fullScreenCover(isPresented: $isUsing) {
            Group {
                if let center, let sound {
                    PublicationStudio(center: center, domains: echo?.domains ?? [], sound: sound) { isUsing = false }
                }
            }
            .dinizLayer(.work)
        }
        .fullScreenCover(item: $viewing) { ref in
            Group {
                EchoViewer(startID: ref.id)
            }
            .dinizLayer(.reading)
        }
        .sheet(isPresented: $isReporting) {
            Group {
                DinizConfirmSheet(
                    title: String(localized: "Ce son n'est pas à la personne qui l'a posté ?"),
                    lines: [("speaker.slash", String(localized: "Il sera coupé sur toutes les œuvres le temps de l'examen."))],
                    action: String(localized: "Signaler ce son (droits)"), isDestructive: true
                ) {
                    Task { await report() }
                }
            }
            .dinizLayer(.reading)
        }
    }

    private func content(_ sound: DinizSound) -> some View {
        VStack(alignment: .leading, spacing: DinizSpacing.lg) {
            HStack(spacing: 14) {
                // La pochette de l'œuvre d'origine, l'avatar de l'auteur dessus.
                ZStack(alignment: .bottomTrailing) {
                    AsyncImage(url: sound.coverURL) { phase in
                        if let image = phase.image {
                            image.resizable().scaledToFill()
                        } else {
                            DinizPalette.surfaceRaised.overlay { Image(systemName: "waveform").foregroundStyle(DinizPalette.textMuted) }
                        }
                    }
                    .frame(width: 72, height: 72)
                    .clipShape(RoundedRectangle(cornerRadius: 12))
                    DinizAvatar(url: sound.authorAvatarURL, name: sound.authorName, size: 26)
                        .overlay(Circle().strokeBorder(DinizPalette.background, lineWidth: 2))
                        .offset(x: 7, y: 7)
                }
                VStack(alignment: .leading, spacing: 4) {
                    Text(sound.name)
                        .font(DinizFont.interface(DinizFontSize.workTitle, weight: .semibold))
                        .foregroundStyle(DinizPalette.textPrimary)
                        .lineLimit(2)
                    Text(
                        [sound.isTrack ? String(localized: "morceau de @\(sound.authorHandle)") : String(localized: "son de @\(sound.authorHandle)"), sound.duration > 0 ? clock(sound.duration) : ""]
                            .filter { !$0.isEmpty }.joined(separator: " · ")
                    )
                    .font(DinizFont.interface(DinizFontSize.caption))
                    .foregroundStyle(DinizPalette.textSecondary)
                    if sound.uses > 0 {
                        Text(sound.uses == 1 ? "Repris 1 fois" : "Repris \(sound.uses) fois")
                            .font(DinizFont.interface(DinizFontSize.caption))
                            .foregroundStyle(DinizPalette.textSecondary)
                    }
                }
            }
            HStack(spacing: 18) {
                Button { toggle(sound) } label: {
                    Label(isPlaying ? "Pause" : "Écouter", systemImage: isPlaying ? "pause.fill" : "play.fill")
                        .font(DinizFont.interface(DinizFontSize.body, weight: .semibold))
                        .foregroundStyle(DinizPalette.textPrimary)
                        .padding(.horizontal, 14)
                        .frame(height: 36)
                        .background(Capsule().fill(DinizPalette.surfaceRaised))
                }
                .buttonStyle(.plain)
                .disabled(sound.url == nil)
                if (sound.isOpen || sound.isMine), center != nil {
                    Button { player.pause(); isPlaying = false; isUsing = true } label: {
                        Text("Utiliser ce son")
                            .font(DinizFont.interface(DinizFontSize.body, weight: .bold))
                            .foregroundStyle(DinizPalette.textPrimary)
                            .frame(minHeight: 44)
                    }
                    .buttonStyle(.plain)
                }
                Spacer()
            }
            if !sound.isMine, sound.isOpen {
                // Le crédit dit d'avance : il s'affichera tout seul sur l'œuvre qui le reprend.
                VStack(alignment: .leading, spacing: 4) {
                    Text("Crédit automatique sur ton œuvre :")
                        .font(DinizFont.interface(DinizFontSize.caption))
                        .foregroundStyle(DinizPalette.textSecondary)
                    Text("♪ \(sound.name) · @\(sound.authorHandle)")
                        .font(DinizFont.interface(DinizFontSize.body, weight: .semibold))
                        .foregroundStyle(DinizPalette.textPrimary)
                }
                .padding(12)
                .frame(maxWidth: .infinity, alignment: .leading)
                .background(RoundedRectangle(cornerRadius: 12).fill(DinizPalette.surfaceRaised))
            }
            if sound.isMine {
                // Ouvert ou fermé à la reprise : pour la suite seulement, les œuvres déjà publiées restent.
                VStack(alignment: .leading, spacing: 6) {
                    HStack(spacing: 18) {
                        ForEach([true, false], id: \.self) { open in
                            let isOn = sound.isOpen == open
                            Text(open ? "Ouvert" : "Fermé")
                                .font(DinizFont.interface(DinizFontSize.body, weight: isOn ? .semibold : .regular))
                                .foregroundStyle(isOn ? DinizPalette.textPrimary : DinizPalette.textMuted)
                                .frame(minHeight: 36)
                                .contentShape(Rectangle())
                                .onTapGesture { Task { await setOpen(open) } }
                                .accessibilityAddTraits(isOn ? [.isButton, .isSelected] : .isButton)
                        }
                    }
                    Text("Les autres peuvent l'utiliser tant qu'il est ouvert. Ton nom reste sur chaque reprise.")
                        .font(DinizFont.interface(DinizFontSize.caption))
                        .foregroundStyle(DinizPalette.textSecondary)
                }
            }
            if let message {
                Text(message)
                    .font(DinizFont.interface(DinizFontSize.caption))
                    .foregroundStyle(DinizPalette.textSecondary)
            }
            Text(sound.works.count == 1 ? String(localized: "1 œuvre avec ce son") : String(localized: "\(sound.works.count) œuvres avec ce son"))
                .font(DinizFont.interface(DinizFontSize.caption, weight: .semibold))
                .foregroundStyle(DinizPalette.textSecondary)
            LazyVGrid(columns: Array(repeating: GridItem(.flexible(), spacing: 3), count: 3), spacing: 3) {
                ForEach(sound.works) { work in
                    Button { viewing = SoundPageRef(id: work.id) } label: {
                        (Color(dinizHexString: work.media.dominantColorHex) ?? DinizPalette.surfaceRaised)
                            .overlay {
                                if work.media.kind == .image {
                                    AsyncImage(url: work.media.thumbnailURL) { phase in
                                        if let image = phase.image { image.resizable().scaledToFill() } else { Color.clear }
                                    }
                                } else {
                                    VideoThumbnail(url: work.media.thumbnailURL)
                                }
                            }
                            .aspectRatio(3 / 4, contentMode: .fit)
                            .clipped()
                            .overlay(alignment: .bottomLeading) {
                                Text("@\(work.creatorHandle)")
                                    .font(DinizFont.interface(DinizFontSize.label, weight: .semibold))
                                    .foregroundStyle(.white)
                                    .shadow(color: .black.opacity(0.6), radius: 3)
                                    .padding(5)
                            }
                            .contentShape(Rectangle())
                    }
                    .buttonStyle(.plain)
                    .accessibilityLabel("Œuvre de @\(work.creatorHandle)")
                }
            }
            if !sound.isMine {
                Button { isReporting = true } label: {
                    Text("Signaler ce son")
                        .font(DinizFont.interface(DinizFontSize.caption))
                        .foregroundStyle(DinizPalette.textMuted)
                        .frame(minHeight: 44)
                }
                .buttonStyle(.plain)
            }
        }
        .padding(DinizSpacing.xl)
    }

    private func load() async {
        guard let center else { return }
        do {
            sound = try await center.repository.sound(id: soundID)
        } catch DinizFailure.rejected(let reason) {
            failure = reason
        } catch {
            failure = String(localized: "Ce son n'est pas joignable pour l'instant.")
        }
    }

    private func toggle(_ sound: DinizSound) {
        if isPlaying {
            player.pause()
            isPlaying = false
        } else if let url = sound.url {
            try? AVAudioSession.sharedInstance().setCategory(.playback)
            if player.currentItem == nil { player.replaceCurrentItem(with: AVPlayerItem(url: url)) }
            player.play()
            isPlaying = true
        }
    }

    private func setOpen(_ open: Bool) async {
        guard let center, let sound, sound.isOpen != open else { return }
        if let updated = try? await center.repository.updateSound(id: sound.id, isOpen: open, name: "") { self.sound = updated }
    }

    private func report() async {
        guard let center else { return }
        do {
            try await center.repository.reportSound(id: soundID, details: "")
            message = String(localized: "Merci : le son est coupé le temps de l'examen.")
        } catch DinizFailure.rejected(let reason) {
            message = reason
        } catch {
            message = String(localized: "Le signalement n'est pas parti. Réessaie dans un instant.")
        }
    }

    private func clock(_ seconds: Double) -> String {
        let value = Int(max(seconds, 0).rounded())
        return "\(value / 60):" + String(format: "%02d", value % 60)
    }
}
