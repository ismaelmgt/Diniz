import SwiftUI
import DinizDomain

/// « Voir sans les boutons » : l'œuvre seule, entière, sur sa couleur dominante, sans rien par-dessus. Un toucher ou un
/// glissé vers la droite la referme ; une œuvre de plusieurs photos se feuillette de côté.
struct WorkBareViewer: View {
    let work: Work
    let onClose: () -> Void
    @State private var page: Int? = 0
    @AppStorage("diniz.video.muted") private var isMuted = false

    var body: some View {
        ZStack {
            Color(dinizHexString: work.media.dominantColorHex) ?? Color.black
            if work.gallery.count > 1 {
                ScrollView(.horizontal, showsIndicators: false) {
                    LazyHStack(spacing: 0) {
                        ForEach(work.gallery.indices, id: \.self) { index in
                            media(work.gallery[index], active: page == index)
                                .containerRelativeFrame([.horizontal, .vertical])
                                .id(index)
                        }
                    }
                    .scrollTargetLayout()
                }
                .scrollTargetBehavior(.paging)
                .scrollPosition(id: $page)
            } else {
                media(work.media, active: true)
            }
        }
        .ignoresSafeArea()
        .contentShape(Rectangle())
        .onTapGesture(perform: onClose)
        .statusBarHidden()
        // Une seule image : le glissé ferme de partout ; un carrousel se feuillette, il ne ferme que depuis le bord.
        .shrinkToClose(canStart: { work.gallery.count <= 1 || $0.x < 40 }, onClose: onClose)
        .accessibilityAction(named: "Revenir à l'œuvre", onClose)
    }

    @ViewBuilder
    private func media(_ item: WorkMedia, active: Bool) -> some View {
        switch item.kind {
        case .image:
            DinizCachedImage(url: item.shownURL, fills: false)
                .accessibilityLabel(work.altText.isEmpty ? String(localized: "Photo de \(work.creatorName)") : work.altText)
        case .video:
            LoopingVideoView(url: item.shownURL, fills: item.fillsIfKnown, isActive: active, isMuted: isMuted || work.soundURL != nil, onProgress: { _ in })
        }
    }
}
