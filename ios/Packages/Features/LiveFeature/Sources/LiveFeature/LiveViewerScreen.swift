import DinizDomain
import DinizUIKit
import LiveKit
import SwiftUI

/// Regarder le direct d'un artiste que je suis : son image en plein écran, son nom (un toucher ouvre son profil),
/// l'œuvre dont il parle, le temps écoulé et combien de personnes regardent. Pas de commentaires. Glisser vers le bas
/// quitte.
struct LiveViewerScreen: View {
    let stream: LiveStream
    let streams: StreamCenter
    let onClose: () -> Void
    @Environment(\.dinizOpenProfile) private var openProfile
    @State private var session = LiveSession()
    @State private var isOver = false

    var body: some View {
        // iPad : l'écran se pose sur une scène au format portrait, centrée sur le noir (rien ne change sur iPhone).
        screen.dinizTabletStage()
    }

    private var screen: some View {
        ZStack {
            Color.black.ignoresSafeArea()
            if let picture = session.picture, session.canSee, !isOver {
                SwiftUIVideoView(picture, layoutMode: .fill).ignoresSafeArea()
            } else if !isOver {
                ProgressView().tint(.white)
            }
            LinearGradient(
                stops: [.init(color: .black.opacity(0.55), location: 0), .init(color: .clear, location: 0.22),
                        .init(color: .clear, location: 0.62), .init(color: .black.opacity(0.8), location: 1)],
                startPoint: .top, endPoint: .bottom
            )
            .ignoresSafeArea()
            .allowsHitTesting(false)
            VStack(alignment: .leading, spacing: DinizSpacing.md) {
                header
                if !isOver { LiveBadges(startedAt: stream.startedAt, viewers: session.viewers) }
                Spacer(minLength: 0)
                if isOver { over }
            }
            .padding(.horizontal, DinizSpacing.xl)
            .padding(.top, DinizSpacing.sm)
        }
        .foregroundStyle(.white)
        .preferredColorScheme(.dark)
        .statusBarHidden()
        .shrinkToClose(directions: .down, onClose: onClose)
        .task { await watch() }
        .onChange(of: session.hostLeft) { _, left in if left { finished() } }
        .onDisappear { Task { await session.leave() } }
    }

    private var header: some View {
        Button {
            let handle = stream.creator.handle
            onClose()
            openProfile(handle)
        } label: {
            HStack(spacing: DinizSpacing.md) {
                DinizAvatar(url: stream.creator.avatarURL, name: stream.creator.displayName, size: 36, onMedia: true)
                VStack(alignment: .leading, spacing: 1) {
                    Text(stream.creator.displayName).font(DinizFont.interface(DinizFontSize.body, weight: .semibold))
                    if !stream.title.isEmpty {
                        Text(stream.title).font(DinizFont.oeuvre(DinizFontSize.body)).foregroundStyle(.white.opacity(0.85))
                    }
                }
                .lineLimit(1)
                Spacer(minLength: 0)
            }
            .frame(minHeight: 44)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityHint("Ouvre son profil")
    }

    private var over: some View {
        VStack(spacing: DinizSpacing.lg) {
            Text("Le direct est terminé.").font(DinizFont.interface(DinizFontSize.workTitle, weight: .bold))
            Button(action: onClose) {
                Text("OK").font(DinizFont.interface(DinizFontSize.bodyLarge, weight: .bold)).frame(maxWidth: .infinity, minHeight: 44)
            }
            .buttonStyle(.plain)
        }
        .frame(maxWidth: .infinity)
        .padding(.bottom, DinizSpacing.xxl)
    }

    private func watch() async {
        do {
            let access = try await streams.repository.join(streamID: stream.id)
            try await session.watch(access)
        } catch {
            finished()
        }
    }

    private func finished() {
        isOver = true
        Task {
            await session.leave()
            await streams.load()
        }
    }
}

/// Les écrans des directs, à donner à l'interface (`dinizLive`) quand l'app embarque LiveKit.
@MainActor
public enum LiveScreens {
    public static func make(
        streams: StreamCenter, publications: DinizPublicationCenter, geneses: GenesisCenter
    ) -> DinizLiveScreens {
        let replays = LiveReplays(streams: streams.repository, publications: publications)
        replays.onPublished = { Task { await geneses.loadRail() } }
        replays.resume()
        return DinizLiveScreens(
            host: { onClose in AnyView(LiveHostScreen(streams: streams, replays: replays, onClose: onClose)) },
            viewer: { stream, onClose in AnyView(LiveViewerScreen(stream: stream, streams: streams, onClose: onClose)) }
        )
    }
}
