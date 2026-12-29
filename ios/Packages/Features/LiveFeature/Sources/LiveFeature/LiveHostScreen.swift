import DinizDomain
import DinizUIKit
import LiveKit
import SwiftUI
import UIKit

/// Lancer mon direct : l'appareil allumé, de quoi il parle, qui le voit (mes abonnés), puis « Lancer le direct ». En
/// direct : le temps écoulé et le nombre de personnes qui regardent, le micro, changer de caméra, « Terminer ».
/// Terminé : sa durée et combien de personnes l'ont regardé, puis OK.
struct LiveHostScreen: View {
    private enum Phase: Equatable {
        case preparing
        case starting
        case live(LiveStream)
        case ended(stream: LiveStream, duration: TimeInterval, viewers: Int, recording: URL?)
    }

    let streams: StreamCenter
    let replays: LiveReplays
    let onClose: () -> Void
    @Environment(\.dinizGenesis) private var genesis
    @Environment(\.scenePhase) private var scenePhase
    @State private var session = LiveSession()
    @State private var phase = Phase.preparing
    @State private var target = StoryTarget.simple
    @State private var isChoosingTarget = false
    @State private var notice: String?
    @State private var isCameraDenied = false
    /// « Le revoir en story » : allumé d'office, l'artiste l'éteint s'il ne veut pas.
    @State private var keepsReplay = true

    var body: some View {
        // iPad : l'écran se pose sur une scène au format portrait, centrée sur le noir (rien ne change sur iPhone).
        screen.dinizTabletStage()
    }

    private var screen: some View {
        ZStack {
            Color.black.ignoresSafeArea()
            if case .ended(let stream, let duration, let viewers, let recording) = phase {
                ended(stream: stream, duration: duration, viewers: viewers, recording: recording)
            } else {
                picture
                shade
                VStack(spacing: 0) {
                    topBar.padding(.top, DinizSpacing.sm)
                    Spacer(minLength: 0)
                    if let notice { noticeView(notice) }
                    if case .live = phase { liveControls } else { prepareControls }
                }
                .padding(.horizontal, DinizSpacing.xl)
            }
        }
        .foregroundStyle(.white)
        .preferredColorScheme(.dark)
        .statusBarHidden()
        .task { await prepare() }
        // En fond, le micro et l'appareil se coupent ; ils reprennent au retour (« inactive », le centre de contrôle
        // ou un appel entrant, ne compte pas).
        .onChange(of: scenePhase) { _, scene in
            guard case .live = phase else { return }
            if scene == .background { Task { await session.pause() } }
            if scene == .active { Task { await session.resume() } }
        }
        .onDisappear {
            // Quitter l'écran en direct (l'app fermée, l'écran retiré) termine le direct.
            if case .live(let stream) = phase { Task { try? await streams.repository.end(streamID: stream.id) } }
            Task { await session.leave() }
        }
        .sheet(isPresented: $isChoosingTarget) {
            if let genesis { StoryTargetSheet(center: genesis, target: $target, kind: .live) }
        }
    }

    // MARK: - L'image

    @ViewBuilder
    private var picture: some View {
        if let camera = session.camera {
            SwiftUIVideoView(camera, layoutMode: .fill).ignoresSafeArea()
        } else if isCameraDenied {
            Text("Autorise l'appareil photo dans les Réglages de l'iPhone pour lancer un direct.")
                .font(DinizFont.interface(DinizFontSize.body))
                .multilineTextAlignment(.center)
                .foregroundStyle(.white.opacity(0.8))
                .padding(.horizontal, DinizSpacing.xxl)
        } else {
            ProgressView().tint(.white)
        }
    }

    private var shade: some View {
        LinearGradient(
            stops: [.init(color: .black.opacity(0.55), location: 0), .init(color: .clear, location: 0.22),
                    .init(color: .clear, location: 0.62), .init(color: .black.opacity(0.8), location: 1)],
            startPoint: .top, endPoint: .bottom
        )
        .ignoresSafeArea()
        .allowsHitTesting(false)
    }

    // MARK: - En haut

    @ViewBuilder
    private var topBar: some View {
        if case .live(let stream) = phase {
            HStack {
                LiveBadges(startedAt: stream.startedAt, viewers: session.viewers)
                Spacer()
                Button { Task { await finish(stream) } } label: {
                    Text("Terminer").font(DinizFont.interface(DinizFontSize.bodyLarge, weight: .bold)).frame(minHeight: 44)
                }
                .buttonStyle(.plain)
            }
        } else {
            HStack {
                Button {
                    Task { await session.leave() }
                    onClose()
                } label: {
                    Text("Annuler").font(DinizFont.interface(DinizFontSize.bodyLarge, weight: .medium)).frame(minHeight: 44)
                }
                .buttonStyle(.plain)
                Spacer()
                Text("Un direct").font(DinizFont.interface(DinizFontSize.body, weight: .semibold))
                Spacer()
                flipButton(size: 24).frame(width: 60, alignment: .trailing)
            }
        }
    }

    private func flipButton(size: CGFloat) -> some View {
        Button { Task { await session.flip() } } label: {
            StoryFlipIcon().stroke(.white, style: StrokeStyle(lineWidth: 1.8, lineCap: .round, lineJoin: .round))
                .frame(width: size, height: size)
                .frame(minWidth: 44, minHeight: 44)
                .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityLabel("Changer de caméra")
    }

    // MARK: - Préparer

    private var prepareControls: some View {
        VStack(spacing: 0) {
            VStack(alignment: .leading, spacing: 4) {
                Button { isChoosingTarget = true } label: {
                    HStack(spacing: 6) {
                        Text("Il parle de…").foregroundStyle(.white.opacity(0.9))
                        Text(target.label)
                            .font(target.isWork ? DinizFont.oeuvre(DinizFontSize.bodyLarge + 2) : DinizFont.interface(DinizFontSize.bodyLarge))
                            .underline()
                            .lineLimit(1)
                    }
                    .font(DinizFont.interface(DinizFontSize.bodyLarge))
                    .frame(minHeight: 40)
                    .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .disabled(genesis == nil)
                HStack(spacing: 6) {
                    Text("Qui le voit :").foregroundStyle(.white.opacity(0.9))
                    Text("tes abonnés").underline()
                }
                .font(DinizFont.interface(DinizFontSize.bodyLarge))
                .frame(minHeight: 40)
                .accessibilityElement(children: .combine)
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            .padding(.bottom, DinizSpacing.xl)
            Button { Task { await launch() } } label: {
                VStack(spacing: 10) {
                    ZStack {
                        Circle().strokeBorder(.white, lineWidth: 5).frame(width: 82, height: 82)
                        if phase == .starting {
                            ProgressView().tint(.white)
                        } else {
                            Circle().fill(DinizPalette.live).frame(width: 64, height: 64)
                        }
                    }
                    Text("Lancer le direct").font(DinizFont.interface(DinizFontSize.body, weight: .bold))
                }
                .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .disabled(phase == .starting || session.camera == nil)
            Text("Tes abonnés sont prévenus. Pas de commentaires : on regarde créer.")
                .font(DinizFont.interface(DinizFontSize.label))
                .foregroundStyle(.white.opacity(0.7))
                .multilineTextAlignment(.center)
                .padding(.top, DinizSpacing.md)
                .padding(.bottom, DinizSpacing.lg)
        }
    }

    // MARK: - En direct

    private var liveControls: some View {
        HStack(spacing: 44) {
            Button { Task { await session.toggleMicrophone() } } label: {
                VStack(spacing: 6) {
                    Image(systemName: session.isMicOn ? "mic" : "mic.slash")
                        .font(.system(size: 22, weight: .regular))
                        .frame(width: 26, height: 26)
                    Text("Micro").font(DinizFont.interface(DinizFontSize.label))
                }
                .frame(minWidth: 44, minHeight: 44)
                .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .accessibilityLabel(session.isMicOn ? "Couper le micro" : "Rallumer le micro")
            Button { Task { await session.flip() } } label: {
                VStack(spacing: 6) {
                    StoryFlipIcon().stroke(.white, style: StrokeStyle(lineWidth: 1.8, lineCap: .round, lineJoin: .round))
                        .frame(width: 26, height: 26)
                    Text("Caméra").font(DinizFont.interface(DinizFontSize.label))
                }
                .frame(minWidth: 44, minHeight: 44)
                .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .accessibilityLabel("Changer de caméra")
        }
        .padding(.bottom, DinizSpacing.xxl)
    }

    // MARK: - Terminé

    private func ended(stream: LiveStream, duration: TimeInterval, viewers: Int, recording: URL?) -> some View {
        VStack(spacing: 10) {
            Spacer()
            Text("Direct terminé").font(DinizFont.interface(DinizFontSize.title, weight: .bold))
            Text(verbatim: "\(Duration.seconds(duration).formatted(.units(allowed: [.hours, .minutes, .seconds], width: .abbreviated, maximumUnitCount: 2))) · \(String(localized: "\(viewers) spectateurs"))")
                .font(DinizFont.interface(DinizFontSize.body))
                .foregroundStyle(.white.opacity(0.8))
            Spacer()
            if recording != nil {
                Toggle(isOn: $keepsReplay) {
                    VStack(alignment: .leading, spacing: 2) {
                        Text("Le revoir en story").font(DinizFont.interface(DinizFontSize.bodyLarge, weight: .semibold))
                        Text("Tes abonnés peuvent le revoir pendant 24 h")
                            .font(DinizFont.interface(DinizFontSize.label))
                            .foregroundStyle(.white.opacity(0.75))
                    }
                }
                .tint(DinizPalette.textPrimary)
                .padding(.horizontal, DinizSpacing.lg)
                .padding(.vertical, DinizSpacing.md)
                .background(RoundedRectangle(cornerRadius: 16).fill(.white.opacity(0.12)))
                .padding(.bottom, DinizSpacing.xl)
            }
            Button { done(stream: stream, recording: recording) } label: {
                Text("OK").font(DinizFont.interface(DinizFontSize.bodyLarge, weight: .bold)).frame(maxWidth: .infinity, minHeight: 44)
            }
            .buttonStyle(.plain)
            .padding(.bottom, DinizSpacing.xxl)
        }
        .padding(.horizontal, DinizSpacing.xl)
    }

    private func noticeView(_ text: String) -> some View {
        Text(text)
            .font(DinizFont.interface(DinizFontSize.body, weight: .semibold))
            .multilineTextAlignment(.center)
            .padding(.horizontal, DinizSpacing.lg)
            .padding(.vertical, DinizSpacing.sm)
            .background(Capsule().fill(.black.opacity(0.6)))
            .padding(.bottom, DinizSpacing.md)
    }

    // MARK: - Les gestes

    private func prepare() async {
        await genesis?.loadMine()
        isCameraDenied = await !session.prepareCamera()
    }

    private func launch() async {
        guard phase == .preparing else { return }
        phase = .starting
        notice = nil
        do {
            let signingKey = session.makeHostKeys()
            let access = switch target {
            case .simple: try await streams.repository.start(genesisID: nil, newTitle: nil, signingKey: signingKey)
            case .existing(let id, _): try await streams.repository.start(genesisID: id, newTitle: nil, signingKey: signingKey)
            case .new(let title): try await streams.repository.start(genesisID: nil, newTitle: title, signingKey: signingKey)
            }
            do {
                try await session.publish(access)
            } catch {
                try? await streams.repository.end(streamID: access.stream.id)
                throw error
            }
            phase = .live(access.stream)
            session.sendSnapshots(streamID: access.stream.id, through: streams.repository)
            UINotificationFeedbackGenerator().notificationOccurred(.success)
            await streams.load()
        } catch DinizFailure.rejected(let reason) {
            notice = reason
            phase = .preparing
        } catch {
            notice = String(localized: "Le direct n'a pas pu démarrer. Réessaie dans un instant.")
            phase = .preparing
        }
    }

    private func finish(_ stream: LiveStream) async {
        let duration = Date.now.timeIntervalSince(stream.startedAt)
        let viewers = session.peakViewers
        let recording = await session.stopRecording()
        phase = .ended(stream: stream, duration: duration, viewers: viewers, recording: recording)
        try? await streams.repository.end(streamID: stream.id)
        await session.leave()
        await streams.load()
    }

    /// OK : l'enregistrement part (il devient une story une fois reçu ; gardé sur l'iPhone tant qu'il n'est pas parti)
    /// ou quitte l'iPhone.
    private func done(stream: LiveStream, recording: URL?) {
        if let recording {
            if keepsReplay {
                Task { await replays.send(recording, streamID: stream.id) }
            } else {
                try? FileManager.default.removeItem(at: recording)
            }
        }
        onClose()
    }
}
