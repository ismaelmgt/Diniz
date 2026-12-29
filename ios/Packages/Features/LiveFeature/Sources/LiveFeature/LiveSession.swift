import AVFoundation
import DinizDomain
import DinizUIKit
import LiveKit
import Observation
import SwiftUI
import UIKit

/// Une salle de direct LiveKit, vue de l'app : l'appareil de l'artiste, l'image reçue par ceux qui regardent, combien
/// de personnes regardent. Tout le monde voit le même nombre : ceux qui regardent, sans compter l'artiste.
@MainActor
@Observable
final class LiveSession {
    let room = Room()
    /// L'appareil de l'artiste : allumé dès la préparation, publié au lancement.
    private(set) var camera: LocalVideoTrack?
    /// L'image du direct, chez ceux qui regardent.
    private(set) var picture: VideoTrack?
    private(set) var viewers = 0
    /// Le plus de personnes en même temps, pour le bilan de l'artiste.
    private(set) var peakViewers = 0
    private(set) var isMicOn = true
    /// L'app est passée en fond pendant le direct : ni son ni image ne partent jusqu'au retour.
    private(set) var isPaused = false
    /// L'artiste est parti (chez ceux qui regardent) : le direct est terminé.
    private(set) var hostLeft = false
    private var sawHost = false
    private var poll: Task<Void, Never>?
    /// L'enregistrement du direct sur cet iPhone (chez l'artiste seulement), pour « Le revoir en story ».
    private var recorder: LiveRecorder?
    private var snapshots: Task<Void, Never>?
    /// Le chiffrement de bout en bout : la clé du direct, donnée à LiveKit (voir `LiveCrypto`).
    private let keyProvider = BaseKeyProvider(isSharedKey: true)
    private let relay = LiveDataRelay()
    private var hostKeys: LiveCrypto.Host?
    private var viewerKeys: LiveCrypto.Viewer?
    private var askingForKey: Task<Void, Never>?
    /// La dernière réponse faite à chacun (sa demande et l'heure) : une même demande n'est refaite qu'au bout de
    /// `repeatedAnswerDelay`, une nouvelle (il est revenu, avec d'autres clés) pas avant `answerDelay`.
    @ObservationIgnored private var answered: [String: (request: Data, at: ContinuousClock.Instant)] = [:]
    private static let answerDelay = Duration.seconds(1)
    private static let repeatedAnswerDelay = Duration.seconds(5)
    /// Chez ceux qui regardent un direct chiffré : la clé du direct est arrivée, l'image se lit.
    private(set) var hasKey = false
    private(set) var isEncrypted = false

    /// Ce qu'on voit : tout de suite si le direct n'est pas chiffré, sinon une fois sa clé reçue.
    var canSee: Bool { !isEncrypted || hasKey }

    // MARK: - L'artiste

    /// Allume l'appareil, après l'accord de l'artiste (demandé la première fois) ; rend faux s'il l'a refusé : rien
    /// n'est allumé.
    func prepareCamera() async -> Bool {
        guard camera == nil else { return true }
        guard await Self.isCameraAllowed() else { return false }
        let track = await LocalVideoTrack.createCameraTrack(options: CameraCaptureOptions(position: .back))
        try? await track.start()
        camera = track
        return true
    }

    private static func isCameraAllowed() async -> Bool {
        switch AVCaptureDevice.authorizationStatus(for: .video) {
        case .authorized: true
        case .notDetermined: await AVCaptureDevice.requestAccess(for: .video)
        default: false
        }
    }

    /// Prépare le chiffrement de mon direct : la clé du direct et ma clé de signature ; rend ma clé publique ML-DSA-65
    /// (vide si l'iPhone ne sait pas chiffrer, le direct part alors sans).
    func makeHostKeys() -> String {
        guard let keys = try? LiveCrypto.Host() else { return "" }
        hostKeys = keys
        answered = [:]  // une nouvelle clé du direct : chacun la redemande
        isEncrypted = true
        keyProvider.setKey(keyData: keys.roomKey)
        return keys.signingKey
    }

    func publish(_ access: LiveAccess) async throws {
        relay.onData = { [weak self] data, topic, sender in self?.received(data, topic: topic, from: sender, stream: access.stream) }
        room.add(delegate: relay)
        try await room.connect(url: access.url, token: access.token, roomOptions: roomOptions)
        do {
            if let camera { _ = try await room.localParticipant.publish(videoTrack: camera) }
            try await room.localParticipant.setMicrophone(enabled: isMicOn)
        } catch {
            // Ni image ni son : la salle ne reste pas ouverte, le direct n'a pas démarré.
            await room.disconnect()
            throw error
        }
        UIApplication.shared.isIdleTimerDisabled = true
        startCounting(isHost: true)
        let recorder = LiveRecorder()
        camera?.add(videoRenderer: recorder)
        AudioManager.shared.add(localAudioRenderer: recorder)
        self.recorder = recorder
    }

    /// La vignette du direct : une petite image envoyée toutes les dix secondes (la première au bout de deux).
    func sendSnapshots(streamID: String, through repository: StreamRepository) {
        snapshots?.cancel()
        snapshots = Task { [weak self] in
            try? await Task.sleep(for: .seconds(2))
            while !Task.isCancelled {
                guard let self else { return }
                if let jpeg = await recorder?.snapshot() {
                    try? await repository.sendSnapshot(streamID: streamID, jpeg: jpeg)
                }
                try? await Task.sleep(for: .seconds(10))
            }
        }
    }

    /// Arrête l'enregistrement ; rend le fichier du direct (`nil` : rien d'enregistré).
    func stopRecording() async -> URL? {
        snapshots?.cancel()
        snapshots = nil
        guard let recorder else { return nil }
        self.recorder = nil
        camera?.remove(videoRenderer: recorder)
        AudioManager.shared.remove(localAudioRenderer: recorder)
        return await recorder.finish()
    }

    func flip() async {
        _ = try? await (camera?.capturer as? CameraCapturer)?.switchCameraPosition()
    }

    func toggleMicrophone() async {
        isMicOn.toggle()
        guard !isPaused else { return }
        _ = try? await room.localParticipant.setMicrophone(enabled: isMicOn)
    }

    /// L'app passe en fond : le micro et l'appareil se coupent (iOS arrêterait l'image, pas le son). Le direct reste
    /// ouvert ; ceux qui regardent attendent le retour de l'artiste.
    func pause() async {
        guard !isPaused else { return }
        isPaused = true
        _ = try? await room.localParticipant.setMicrophone(enabled: false)
        try? await camera?.mute()
    }

    /// De retour dans l'app : l'appareil se rallume, le micro reprend comme l'artiste l'avait laissé.
    func resume() async {
        guard isPaused else { return }
        isPaused = false
        try? await camera?.unmute()
        _ = try? await room.localParticipant.setMicrophone(enabled: isMicOn)
    }

    // MARK: - Ceux qui regardent

    func watch(_ access: LiveAccess) async throws {
        if !access.stream.signingKey.isEmpty {
            viewerKeys = try LiveCrypto.Viewer()
            isEncrypted = true
        }
        relay.onData = { [weak self] data, topic, sender in self?.received(data, topic: topic, from: sender, stream: access.stream) }
        room.add(delegate: relay)
        try await room.connect(url: access.url, token: access.token, roomOptions: roomOptions)
        UIApplication.shared.isIdleTimerDisabled = true
        startCounting(isHost: false)
        if isEncrypted { askForKey() }
    }

    // MARK: - La clé du direct

    private var roomOptions: RoomOptions? {
        isEncrypted ? RoomOptions(e2eeOptions: E2EEOptions(keyProvider: keyProvider)) : nil
    }

    /// Demande la clé du direct toutes les deux secondes jusqu'à la recevoir (l'artiste peut être encore en route).
    private func askForKey() {
        guard let request = try? viewerKeys?.request() else { return }
        askingForKey?.cancel()
        askingForKey = Task { [weak self] in
            while !Task.isCancelled, self?.hasKey == false {
                let options = DataPublishOptions(topic: LiveCrypto.requestTopic, reliable: true)
                try? await self?.room.localParticipant.publish(data: request, options: options)
                try? await Task.sleep(for: .seconds(2))
            }
        }
    }

    private func received(_ data: Data, topic: String, from sender: Participant.Identity?, stream: LiveStream) {
        if topic == LiveCrypto.requestTopic, let hostKeys, let sender {
            // Une demande : la clé du direct, pour cette personne seulement. Le calcul (ML-KEM, ML-DSA) se fait hors de
            // l'interface, et pas plus d'une fois par délai pour une même personne.
            let viewer = sender.stringValue
            let now = ContinuousClock.now
            if let last = answered[viewer] {
                let delay = last.request == data ? Self.repeatedAnswerDelay : Self.answerDelay
                guard now - last.at >= delay else { return }
            }
            answered[viewer] = (data, now)
            let streamID = stream.id
            let options = DataPublishOptions(destinationIdentities: [sender], topic: LiveCrypto.keyTopic, reliable: true)
            Task {
                let answer = await Task.detached(priority: .userInitiated) {
                    try? hostKeys.answer(data, streamID: streamID, viewer: viewer)
                }.value
                guard let answer else { return }
                try? await room.localParticipant.publish(data: answer, options: options)
            }
        } else if topic == LiveCrypto.keyTopic, !hasKey, let viewerKeys,
                  let me = room.localParticipant.identity?.stringValue,
                  let key = try? viewerKeys.open(data, streamID: stream.id, me: me, signingKey: stream.signingKey) {
            keyProvider.setKey(keyData: key)
            hasKey = true
            askingForKey?.cancel()
        }
    }

    // MARK: - Partir

    func leave() async {
        askingForKey?.cancel()
        // Un enregistrement que personne n'a repris (le direct coupé) ne reste pas sur l'iPhone.
        if let recorder {
            _ = await stopRecording()
            recorder.discard()
        }
        poll?.cancel()
        poll = nil
        isPaused = false
        UIApplication.shared.isIdleTimerDisabled = false
        await room.disconnect()
        try? await camera?.stop()
        camera = nil
    }

    /// Le compte de ceux qui regardent et l'image reçue, relus deux fois par seconde : simple et sûr, quoi que fasse
    /// la salle entre-temps.
    private func startCounting(isHost: Bool) {
        poll?.cancel()
        poll = Task { [weak self] in
            while !Task.isCancelled {
                guard let self else { return }
                refresh(isHost: isHost)
                try? await Task.sleep(for: .milliseconds(500))
            }
        }
    }

    private func refresh(isHost: Bool) {
        let others = Array(room.remoteParticipants.values)
        if isHost {
            viewers = others.count
        } else {
            // L'artiste est celui qui publie l'image ; les autres regardent, et moi aussi.
            let host = others.first { !$0.videoTracks.isEmpty }
            picture = host?.videoTracks.first?.track as? VideoTrack
            if host != nil { sawHost = true }
            viewers = others.count - (host == nil ? 0 : 1) + 1
            if sawHost, host == nil { hostLeft = true }
            if room.connectionState == .disconnected, sawHost { hostLeft = true }
        }
        peakViewers = max(peakViewers, viewers)
    }
}

/// « 12:40 » depuis le début du direct (« 1:05:12 » après une heure).
func liveClock(since start: Date, now: Date) -> String {
    let seconds = max(0, Int(now.timeIntervalSince(start)))
    let (h, m, s) = (seconds / 3600, seconds / 60 % 60, seconds % 60)
    return h > 0 ? String(format: "%d:%02d:%02d", h, m, s) : String(format: "%d:%02d", m, s)
}

/// La pastille rouge « EN DIRECT · 12:40 » et le compte de ceux qui regardent, vus par tous.
struct LiveBadges: View {
    let startedAt: Date
    let viewers: Int

    var body: some View {
        HStack(spacing: DinizSpacing.sm) {
            TimelineView(.periodic(from: .now, by: 1)) { context in
                HStack(spacing: 6) {
                    Circle().fill(DinizPalette.onLive).frame(width: 6, height: 6)
                    Text(verbatim: "\(String(localized: "EN DIRECT")) · \(liveClock(since: startedAt, now: context.date))")
                        .monospacedDigit()
                }
                .font(DinizFont.interface(DinizFontSize.label, weight: .bold))
                .tracking(0.6)
                .foregroundStyle(DinizPalette.onLive)
                .padding(.horizontal, 10)
                .frame(height: 26)
                .background(Capsule().fill(DinizPalette.live))
            }
            Label {
                Text(verbatim: "\(viewers)").monospacedDigit().contentTransition(.numericText())
            } icon: {
                Image(systemName: "eye")
            }
            .font(DinizFont.interface(DinizFontSize.label, weight: .semibold))
            .foregroundStyle(.white)
            .padding(.horizontal, 10)
            .frame(height: 26)
            .background(Capsule().fill(.black.opacity(0.5)))
            .animation(.snappy, value: viewers)
            .accessibilityElement(children: .ignore)
            .accessibilityLabel(String(localized: "\(viewers) personnes regardent"))
        }
    }
}

/// Reçoit les messages de la salle (les demandes et les remises de la clé du direct) et les passe à la session.
final class LiveDataRelay: NSObject, RoomDelegate, @unchecked Sendable {
    var onData: (@MainActor (Data, String, Participant.Identity?) -> Void)?

    func room(
        _ room: Room, participant: RemoteParticipant?, didReceiveData data: Data, forTopic topic: String,
        encryptionType: EncryptionType
    ) {
        let sender = participant?.identity
        Task { @MainActor in self.onData?(data, topic, sender) }
    }
}

