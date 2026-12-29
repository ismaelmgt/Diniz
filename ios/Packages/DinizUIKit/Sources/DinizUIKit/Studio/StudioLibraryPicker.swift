import AVFoundation
import DinizDomain
import SwiftUI
import UniformTypeIdentifiers

/// Un son à poser sur une piste (du montage, ou une couche d'un morceau) : les sons de DINIZ ou la bibliothèque libre ;
/// la liste se referme dès qu'un son est choisi.
struct StudioLibraryPicker: View {
    let center: DinizPublicationCenter
    /// Un son repris sur DINIZ ; `nil` : la bibliothèque libre seule.
    var onPickSound: ((SoundCard) -> Void)?
    /// Un de mes fichiers son ; `nil` : pas de « Mes fichiers ».
    var onFile: ((URL) -> Void)?
    let onPick: (LibraryTrack) -> Void
    @Environment(\.dismiss) private var dismiss
    @State private var isPickingFile = false

    var body: some View {
        VStack(spacing: 12) {
            StudioBar(leading: String(localized: "Fermer"), title: onPickSound == nil ? String(localized: "Bibliothèque libre") : String(localized: "Ajouter un son"), onLeading: { dismiss() })
            StudioLibraryList(
                center: center,
                onFiles: onFile == nil ? nil : { isPickingFile = true },
                onDinizSound: onPickSound.map { pick in { card in
                    pick(card)
                    dismiss()
                } }
            ) { track in
                onPick(track)
                dismiss()
            }
        }
        .padding(.top, DinizSpacing.sm)
        .foregroundStyle(.white)
        .background(Color(dinizHex: 0x141416).ignoresSafeArea())
        .fileImporter(isPresented: $isPickingFile, allowedContentTypes: [.audio]) { result in
            guard case .success(let url) = result else { return }
            onFile?(url)
            dismiss()
        }
    }
}

/// Les sons à poser : « Sons DINIZ » (les sons ouverts des autres : une voix, un bruit, un morceau publié seul ; le
/// crédit de leur auteur s'affiche tout seul), puis la bibliothèque libre (domaine public, CC0, CC BY), puis les
/// catalogues sous licence que le serveur ouvre (Epidemic Sound, en essai sur DINIZ Dev). On écoute d'un toucher sur ▶ ;
/// on choisit d'un toucher sur la ligne. `onFiles` : « Mes fichiers » à côté.
struct StudioLibraryList: View {
    enum Source: Equatable { case diniz, library, catalogue(MusicSource) }

    let center: DinizPublicationCenter
    var onFiles: (() -> Void)?
    /// Un son de DINIZ choisi ; `nil` : pas de source « Sons DINIZ ».
    var onDinizSound: ((SoundCard) -> Void)?
    let onPick: (LibraryTrack) -> Void
    @State private var source: Source?
    @State private var sort = SoundCard.Sort.popular
    @State private var cards: [SoundCard] = []
    @State private var query = ""
    @State private var mood = ""
    @State private var tracks: [LibraryTrack] = []
    @State private var moods: [String] = []
    /// Les catalogues sous licence ouverts par le serveur (souvent aucun).
    @State private var catalogues: [MusicSource] = []
    @State private var isLoading = true
    @State private var failure: String?
    @State private var playing: String?
    @State private var player = AVPlayer()

    var body: some View {
        VStack(alignment: .leading, spacing: 10) {
            HStack(spacing: 8) {
                Image(systemName: "magnifyingglass").foregroundStyle(.white.opacity(0.6))
                TextField("Chercher un son", text: $query)
                    .textInputAutocapitalization(.never)
                    .autocorrectionDisabled()
                    .submitLabel(.search)
                    .accessibilityLabel("Chercher un son")
            }
            .font(DinizFont.interface(DinizFontSize.body))
            .padding(.horizontal, 12)
            .frame(height: 40)
            .background(RoundedRectangle(cornerRadius: 10).fill(.white.opacity(0.1)))
            .padding(.horizontal, DinizSpacing.lg)
            if onFiles != nil || onDinizSound != nil || !catalogues.isEmpty {
                ScrollView(.horizontal, showsIndicators: false) {
                    HStack(spacing: 8) {
                        if onDinizSound != nil {
                            sourceChip(String(localized: "Sons Diniz"), isOn: current == .diniz) { source = .diniz }
                        }
                        sourceChip(String(localized: "Bibliothèque libre"), isOn: current == .library) { source = .library }
                        ForEach(catalogues) { catalogue in
                            sourceChip(catalogue.name, isOn: current == .catalogue(catalogue)) { source = .catalogue(catalogue) }
                        }
                        if let onFiles {
                            sourceChip(String(localized: "Mes fichiers"), isOn: false, action: onFiles)
                        }
                    }
                    .padding(.horizontal, DinizSpacing.lg)
                }
            }
            if current == .diniz {
                dinizSounds
            } else {
                libraryTracks
            }
        }
        .foregroundStyle(.white)
        .task(id: "\(query)|\(mood)|\(catalogueID)") { if current != .diniz { await load() } }
        .task(id: "\(query)|\(sort.rawValue)|\(current == .diniz)") { if current == .diniz { await loadCards() } }
        .task { moods = (try? await center.repository.libraryMoods()) ?? [] }
        .task { catalogues = (try? await center.repository.musicSources()) ?? [] }
        .onChange(of: current) {
            player.pause()
            playing = nil
            tracks = []
            failure = nil
        }
        .onDisappear {
            player.pause()
            playing = nil
        }
    }

    /// La source affichée : les sons de DINIZ d'abord, quand on les propose.
    private var current: Source { source ?? (onDinizSound != nil ? .diniz : .library) }

    /// Le catalogue affiché ; vide : la bibliothèque libre (ou les sons de DINIZ).
    private var catalogueID: String {
        if case .catalogue(let catalogue) = current { return catalogue.id }
        return ""
    }

    // MARK: - Sons DINIZ

    private var dinizSounds: some View {
        VStack(alignment: .leading, spacing: 6) {
            HStack(spacing: 4) {
                ForEach(SoundCard.Sort.allCases, id: \.self) { value in
                    let isOn = sort == value
                    Text(value.label)
                        .font(DinizFont.interface(DinizFontSize.body, weight: isOn ? .semibold : .regular))
                        .foregroundStyle(.white.opacity(isOn ? 1 : 0.6))
                        .padding(.horizontal, 8)
                        .frame(minHeight: 36)
                        .contentShape(Rectangle())
                        .onTapGesture { sort = value }
                        .accessibilityAddTraits(isOn ? [.isButton, .isSelected] : .isButton)
                }
            }
            .padding(.horizontal, DinizSpacing.lg - 8)
            ScrollView {
                LazyVStack(alignment: .leading, spacing: 0) {
                    if isLoading, cards.isEmpty {
                        ProgressView().tint(.white).frame(maxWidth: .infinity).padding(.top, 40)
                    } else if cards.isEmpty {
                        note(sort == .following ? String(localized: "Les comptes que tu suis n'ont pas encore de son ouvert.") : String(localized: "Aucun son ne correspond."))
                    }
                    ForEach(cards) { card in cardRow(card) }
                }
            }
            .scrollDismissesKeyboard(.interactively)
        }
    }

    private func cardRow(_ card: SoundCard) -> some View {
        let isPlaying = playing == card.id
        return HStack(spacing: 12) {
            // La pochette de l'œuvre d'origine, l'avatar de l'auteur dessus.
            ZStack(alignment: .bottomTrailing) {
                AsyncImage(url: card.coverURL) { phase in
                    if let image = phase.image { image.resizable().scaledToFill() } else { Color.white.opacity(0.1) }
                }
                .frame(width: 44, height: 44)
                .clipShape(RoundedRectangle(cornerRadius: 7))
                AsyncImage(url: card.authorAvatarURL) { phase in
                    if let image = phase.image { image.resizable().scaledToFill() } else { Color.white.opacity(0.35) }
                }
                .frame(width: 18, height: 18)
                .clipShape(Circle())
                .overlay(Circle().strokeBorder(Color(dinizHex: 0x0A0A0B), lineWidth: 2))
                .offset(x: 5, y: 5)
            }
            VStack(alignment: .leading, spacing: 2) {
                Text(card.name).font(DinizFont.interface(DinizFontSize.bodyLarge, weight: .semibold)).lineLimit(1)
                Text(
                    ["@\(card.authorHandle)", card.isTrack ? String(localized: "morceau") : "", card.duration > 0 ? studioClock(card.duration) : "",
                     card.uses == 1 ? String(localized: "1 œuvre") : card.uses > 1 ? String(localized: "\(card.uses) œuvres") : ""]
                        .filter { !$0.isEmpty }.joined(separator: " · ")
                )
                .font(DinizFont.interface(DinizFontSize.caption))
                .foregroundStyle(.white.opacity(0.6))
                .lineLimit(1)
            }
            Spacer(minLength: 8)
            Button { toggle(card.id, url: card.url) } label: {
                Image(systemName: isPlaying ? "pause.fill" : "play.fill")
                    .font(.system(size: 13, weight: .semibold))
                    .frame(width: 36, height: 36)
                    .background(Circle().fill(.white.opacity(0.12)))
                    .contentShape(Circle())
            }
            .buttonStyle(.plain)
            .accessibilityLabel(isPlaying ? String(localized: "Arrêter l'écoute") : String(localized: "Écouter \(card.name)"))
        }
        .padding(.horizontal, DinizSpacing.lg)
        .padding(.vertical, 6)
        .frame(minHeight: 60)
        .contentShape(Rectangle())
        .onTapGesture {
            player.pause()
            playing = nil
            onDinizSound?(card)
        }
        .accessibilityElement(children: .combine)
        .accessibilityLabel("\(card.name), de @\(card.authorHandle)")
        .accessibilityHint("Choisir ce son")
        .accessibilityAction {
            player.pause()
            onDinizSound?(card)
        }
    }

    private func loadCards() async {
        try? await Task.sleep(for: .milliseconds(250))
        guard !Task.isCancelled else { return }
        isLoading = true
        defer { isLoading = false }
        cards = (try? await center.repository.sounds(query: query, sort: sort)) ?? []
    }

    // MARK: - La bibliothèque libre

    private var libraryTracks: some View {
        VStack(alignment: .leading, spacing: 10) {
            if !moods.isEmpty {
                ScrollView(.horizontal, showsIndicators: false) {
                    HStack(spacing: 4) {
                        ForEach(moods, id: \.self) { value in moodWord(value) }
                    }
                    .padding(.horizontal, DinizSpacing.lg - 8)
                }
            }
            // Dans un défilement : un glissé vers le bas referme le clavier.
            ScrollView {
                LazyVStack(alignment: .leading, spacing: 0) {
                    if isLoading, tracks.isEmpty {
                        ProgressView().tint(.white).frame(maxWidth: .infinity).padding(.top, 40)
                    } else if let failure {
                        note(failure)
                    } else if tracks.isEmpty {
                        note(query.isEmpty && mood.isEmpty ? String(localized: "La bibliothèque est encore vide.") : String(localized: "Aucun morceau ne correspond."))
                    }
                    ForEach(tracks) { track in row(track) }
                    if !tracks.isEmpty {
                        Text(libraryNote)
                            .font(DinizFont.interface(DinizFontSize.caption))
                            .foregroundStyle(.white.opacity(0.45))
                            .padding(.horizontal, DinizSpacing.lg)
                            .padding(.vertical, DinizSpacing.lg)
                    }
                }
            }
            .scrollDismissesKeyboard(.interactively)
        }
    }

    /// D'où viennent les morceaux affichés, et ce qui s'affichera sur la publication.
    private var libraryNote: String {
        if case .catalogue(let catalogue) = current {
            return String(localized: "Morceaux de \(catalogue.name), sous licence : le crédit du morceau s'affiche sur ta publication.")
        }
        return String(localized: "Domaine public, CC0 et CC BY, par Openverse et Internet Archive : le crédit du morceau s'affiche sur ta publication.")
    }

    private func note(_ text: String) -> some View {
        Text(text)
            .font(DinizFont.interface(DinizFontSize.body))
            .foregroundStyle(.white.opacity(0.7))
            .frame(maxWidth: .infinity)
            .padding(.top, 40)
    }

    private func row(_ track: LibraryTrack) -> some View {
        let isPlaying = playing == track.id
        return HStack(spacing: 12) {
            Button { toggle(track) } label: {
                Image(systemName: isPlaying ? "pause.fill" : "play.fill")
                    .font(.system(size: 14, weight: .semibold))
                    .frame(width: 40, height: 40)
                    .background(Circle().fill(.white.opacity(0.12)))
                    .contentShape(Circle())
            }
            .buttonStyle(.plain)
            .accessibilityLabel(isPlaying ? String(localized: "Arrêter l'écoute") : String(localized: "Écouter \(track.title)"))
            VStack(alignment: .leading, spacing: 2) {
                Text(track.title).font(DinizFont.interface(DinizFontSize.bodyLarge, weight: .semibold)).lineLimit(1)
                // La source, sauf quand la pastille de licence la dit déjà (un catalogue).
                Text([track.artist, track.duration > 0 ? studioClock(track.duration) : "", track.source == track.licenseLabel ? "" : track.source]
                    .filter { !$0.isEmpty }.joined(separator: " · "))
                    .font(DinizFont.interface(DinizFontSize.caption))
                    .foregroundStyle(.white.opacity(0.6))
                    .lineLimit(1)
            }
            Spacer(minLength: 8)
            Text(track.licenseLabel)
                .font(DinizFont.interface(DinizFontSize.label, weight: .semibold))
                .lineLimit(1)
                .padding(.horizontal, 8)
                .frame(height: 22)
                .overlay(Capsule().strokeBorder(.white.opacity(0.4), lineWidth: 1))
        }
        .padding(.horizontal, DinizSpacing.lg)
        .padding(.vertical, 6)
        .frame(minHeight: 56)
        .contentShape(Rectangle())
        .onTapGesture { pick(track) }
        .accessibilityElement(children: .combine)
        .accessibilityLabel("\(track.title), \(track.artist), \(track.licenseLabel)")
        .accessibilityHint("Choisir ce morceau")
        .accessibilityAction { pick(track) }
        .accessibilityAction(named: isPlaying ? String(localized: "Arrêter l'écoute") : String(localized: "Écouter")) { toggle(track) }
    }

    /// D'où vient le son : la bibliothèque libre, ou mes fichiers.
    private func sourceChip(_ title: String, isOn: Bool, action: @escaping () -> Void) -> some View {
        Text(title)
            .font(DinizFont.interface(DinizFontSize.caption, weight: .semibold))
            .foregroundStyle(isOn ? Color(dinizHex: 0x0A0A0B) : .white)
            .padding(.horizontal, 12)
            .frame(height: 30)
            .background(Capsule().fill(isOn ? Color.white : Color.white.opacity(0.12)))
            .frame(minHeight: 44)
            .contentShape(Rectangle())
            .onTapGesture(perform: action)
            .accessibilityAddTraits(isOn ? [.isButton, .isSelected] : .isButton)
    }

    /// Une ambiance, en mot : la choisie en blanc ; la toucher encore la retire.
    private func moodWord(_ value: String) -> some View {
        let isOn = mood == value
        return Text(value)
            .font(DinizFont.interface(DinizFontSize.body, weight: isOn ? .semibold : .regular))
            .foregroundStyle(.white.opacity(isOn ? 1 : 0.6))
            .padding(.horizontal, 8)
            .frame(minHeight: 36)
            .contentShape(Rectangle())
            .onTapGesture { mood = isOn ? "" : value }
            .accessibilityAddTraits(isOn ? [.isButton, .isSelected] : .isButton)
    }

    /// Les morceaux qui correspondent, un instant après la dernière lettre tapée.
    private func load() async {
        try? await Task.sleep(for: .milliseconds(250))
        guard !Task.isCancelled else { return }
        isLoading = true
        defer { isLoading = false }
        do {
            let found = try await center.repository.libraryTracks(query: query, mood: mood, source: catalogueID)
            guard !Task.isCancelled else { return }
            tracks = found
            failure = nil
        } catch DinizFailure.rejected(let reason) {
            failure = reason
        } catch {
            failure = String(localized: "La bibliothèque n'est pas joignable pour l'instant.")
        }
    }

    private func toggle(_ track: LibraryTrack) {
        guard track.url == nil, playing != track.id else { return toggle(track.id, url: track.url) }
        // Un morceau de catalogue : son lien d'écoute expire, il se demande au moment d'écouter.
        Task {
            guard let url = try? await center.repository.listenURL(trackID: track.id) else { return }
            toggle(track.id, url: url)
        }
    }

    private func toggle(_ id: String, url: URL?) {
        if playing == id {
            player.pause()
            playing = nil
        } else if let url {
            try? AVAudioSession.sharedInstance().setCategory(.playback)
            player.replaceCurrentItem(with: AVPlayerItem(url: url))
            player.play()
            playing = id
        }
    }

    private func pick(_ track: LibraryTrack) {
        player.pause()
        playing = nil
        onPick(track)
    }
}
