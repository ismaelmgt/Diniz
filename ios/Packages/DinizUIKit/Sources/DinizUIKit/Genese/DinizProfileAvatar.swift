import SwiftUI
import DinizDomain

/// La photo d'un profil, avec son anneau d'aura. Une story en cours : un liseré sur le bord intérieur de la photo (violet
/// tant qu'elle n'est pas vue, toujours pour la mienne), et un toucher l'ouvre. Sinon, un toucher montre la photo en grand. Sur mon profil, un appui long modifie
/// le profil.
public struct DinizProfileAvatar: View {
    private let handle: String
    private let url: URL?
    private let name: String
    private let size: CGFloat
    private let palier: Int
    private let onLongPress: (() -> Void)?
    @Environment(\.dinizGenesis) private var genesis
    @Environment(\.dinizStreams) private var streams
    @Environment(\.dinizLive) private var liveScreens
    @State private var watchingLive: LiveStream?
    @State private var watching: GenesisRailEntry?
    @State private var isPhotoShown = false

    /// - Parameter onLongPress: mon profil seulement (modifier le profil) ; `nil` ailleurs.
    public init(handle: String, url: URL?, name: String, size: CGFloat, palier: Int, onLongPress: (() -> Void)? = nil) {
        self.handle = handle
        self.url = url
        self.name = name
        self.size = size
        self.palier = palier
        self.onLongPress = onLongPress
    }

    /// Sa story en cours (les dernières 24 h), telle que la rangée de Messages la connaît.
    private var story: GenesisRailEntry? { genesis?.rail.first { $0.creator.handle == handle && $0.fragments > 0 } }

    /// Son direct en cours (pas le mien : je le filme), s'il y en a un et que les directs sont allumés.
    private var live: LiveStream? {
        guard liveScreens != nil, let found = streams?.live(of: handle), !found.isMine else { return nil }
        return found
    }

    public var body: some View {
        let ring = DinizAuraRing(url: url, name: name, size: size, palier: palier)
        // À voir : une story pas encore vue, ou la mienne (toujours en couleur, comme une invitation à la regarder).
        let unseen = (story?.unseen ?? 0) > 0 || story?.isMe == true
        ring
            .overlay {
                // Sur la tranche intérieure de la photo, pas autour : l'anneau d'aura garde sa place.
                if live != nil {
                    Circle()
                        .strokeBorder(DinizPalette.live, lineWidth: max(3, size * 0.05))
                        .frame(width: size, height: size)
                        .allowsHitTesting(false)
                } else if story != nil {
                    Circle()
                        .strokeBorder(
                            unseen
                                ? AnyShapeStyle(LinearGradient(colors: DinizGradient.aube, startPoint: .topLeading, endPoint: .bottomTrailing))
                                : AnyShapeStyle(DinizPalette.textMuted),
                            lineWidth: max(3, size * 0.05)
                        )
                        .frame(width: size, height: size)
                        .allowsHitTesting(false)
                }
            }
            .contentShape(Circle())
            .onTapGesture {
                if let live { watchingLive = live } else if let story { watching = story } else if url != nil { isPhotoShown = true }
            }
            .simultaneousGesture(
                LongPressGesture(minimumDuration: 0.45).onEnded { _ in
                    guard let onLongPress else { return }
                    UIImpactFeedbackGenerator(style: .medium).impactOccurred()
                    onLongPress()
                }
            )
            .accessibilityElement(children: .combine)
            .accessibilityAddTraits(live != nil || story != nil || url != nil ? .isButton : [])
            // Le même ordre que le toucher : son direct, puis sa story, puis la photo.
            .accessibilityHint(
                live != nil ? String(localized: "Ouvre son direct")
                    : story != nil ? String(localized: "Ouvre sa story")
                    : url != nil ? String(localized: "Montre la photo en grand") : ""
            )
            .accessibilityActions {
                if let onLongPress { Button(String(localized: "Modifier le profil"), action: onLongPress) }
            }
            .fullScreenCover(item: $watching) { entry in
                if let genesis {
                    GenesisViewer(center: genesis, source: .creator(entry.creator)) { watching = nil }
                        .dinizLayer(.reading)
                }
            }
            .fullScreenCover(isPresented: $isPhotoShown) {
                ProfilePhotoViewer(url: url, name: name) { isPhotoShown = false }
                    .dinizLayer(.reading)
            }
            .fullScreenCover(item: $watchingLive) { stream in
                Group { liveScreens?.viewer(stream) { watchingLive = nil } }
                    .dinizLayer(.reading)
            }
            .task { await genesis?.loadRail() }
            .task { await streams?.follow() }
    }
}

/// La photo de profil en grand, sur fond noir ; un toucher ou un glissé la referme.
private struct ProfilePhotoViewer: View {
    let url: URL?
    let name: String
    let onClose: () -> Void

    var body: some View {
        GeometryReader { geometry in
            let side = min(geometry.size.width, geometry.size.height) - 2 * DinizSpacing.xl
            ZStack {
                Color.black.ignoresSafeArea()
                Group {
                    if let url {
                        DinizCachedImage(url: url, fills: true)
                    } else {
                        DinizAvatar(url: nil, name: name, size: side)
                    }
                }
                .frame(width: side, height: side)
                .clipShape(Circle())
                .accessibilityLabel(String(localized: "Photo de profil de \(name)"))
            }
            .frame(maxWidth: .infinity, maxHeight: .infinity)
        }
        .contentShape(Rectangle())
        .onTapGesture(perform: onClose)
        .shrinkToClose(directions: [.down, .left, .right], onClose: onClose)
    }
}
