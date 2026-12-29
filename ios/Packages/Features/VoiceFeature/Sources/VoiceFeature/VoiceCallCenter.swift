import AVFoundation
import CallKit
import Foundation
import Observation
import PushKit
@preconcurrency import WebRTC
import DinizDomain
import DinizUIKit

/// Les appels audio de l'app : CallKit (l'écran natif pour l'appel reçu, le système pour le son), PushKit (l'iPhone
/// sonne app fermée), la mise en relation par le serveur et le temps réel, le son de téléphone à téléphone.
///
/// Un seul appel à la fois. Raccrocher, d'où que ce soit (l'écran, CallKit, le serveur, une coupure), libère tout : le
/// son, la session audio, CallKit. Une coupure du temps réel n'arrête pas un appel établi : le son ne passe pas par lui.
@available(iOS 26, *)
@MainActor
@Observable
final class VoiceCallCenter: NSObject, VoiceCalls {
    /// L'appel en cours, ou celui qui vient de finir (son issue reste affichée un instant).
    private(set) var session: VoiceCallSession?

    var isInCall: Bool { session.map { !$0.isOver } ?? false }

    @ObservationIgnored private let manage: ManageVoiceCalls
    @ObservationIgnored private let provider: CXProvider
    @ObservationIgnored private let controller = CXCallController()
    @ObservationIgnored private var registry: PKPushRegistry?
    @ObservationIgnored private var onVoipToken: (@MainActor (String?) -> Void)?
    @ObservationIgnored private var listening: Task<Void, Never>?
    /// Les appels déjà finis : un push ou un évènement en retard ne les fait pas revivre.
    @ObservationIgnored private var finished: [String] = []
    /// CallKit a activé la session audio de l'appel.
    @ObservationIgnored private var audioActive = false
    @ObservationIgnored private var window: VoiceCallWindow?

    init(manage: ManageVoiceCalls) {
        self.manage = manage
        let configuration = CXProviderConfiguration()
        configuration.supportsVideo = false
        configuration.maximumCallGroups = 1
        configuration.maximumCallsPerCallGroup = 1
        configuration.supportedHandleTypes = [.generic]
        // Les appels DINIZ ne rejoignent pas l'historique du téléphone : rappeler se fait depuis la conversation.
        configuration.includesCallsInRecents = false
        provider = CXProvider(configuration: configuration)
        super.init()
        provider.setDelegate(self, queue: nil)
        window = VoiceCallWindow(center: self)
        // Le son de l'appel ne démarre que quand CallKit active la session audio (didActivate).
        let audio = RTCAudioSession.sharedInstance()
        audio.useManualAudio = true
        audio.isAudioEnabled = false
        let webRTC = RTCAudioSessionConfiguration.webRTC()
        webRTC.category = AVAudioSession.Category.playAndRecord.rawValue
        webRTC.mode = AVAudioSession.Mode.voiceChat.rawValue
        webRTC.categoryOptions = [.allowBluetoothHFP]
        RTCAudioSessionConfiguration.setWebRTC(webRTC)
    }

    // MARK: - Entrée de l'app

    func start() {
        listen()
    }

    func stop() {
        listening?.cancel()
        listening = nil
        if let session, !session.isOver { hangUp(session, outcome: .hungUp) }
    }

    func registerForVoIPPushes(onToken: @escaping @MainActor (String?) -> Void) {
        onVoipToken = onToken
        guard registry == nil else { return }
        let registry = PKPushRegistry(queue: .main)
        registry.delegate = self
        registry.desiredPushTypes = [.voIP]
        self.registry = registry
    }

    /// Appeler quelqu'un : l'écran d'appel s'ouvre aussitôt, CallKit prend l'appel, puis le serveur.
    func call(_ person: Person) {
        if let session {
            guard session.isOver else { return }  // un seul appel à la fois
            close(session)
        }
        let session = VoiceCallSession(uuid: UUID(), peer: person, isOutgoing: true, phase: .calling)
        self.session = session
        window?.show()
        listen()
        Task { await place(session) }
    }

    // MARK: - Écran d'appel

    func hangUp() {
        guard let session else { return }
        guard !session.isOver else { return close(session) }
        Task {
            do {
                try await request(CXEndCallAction(call: session.uuid))
            } catch {
                hangUpLocally(session)
            }
        }
    }

    func toggleMute() {
        guard let session, !session.isOver else { return }
        let muted = !session.isMuted
        Task {
            do {
                try await request(CXSetMutedCallAction(call: session.uuid, muted: muted))
            } catch {
                session.isMuted = muted
                session.media?.setMuted(muted)
            }
        }
    }

    func toggleSpeaker() {
        guard let session, !session.isOver else { return }
        session.isSpeaker.toggle()
        routeAudio(toSpeaker: session.isSpeaker)
    }

    /// Fermer l'écran d'un appel fini (un échec reste affiché jusque-là).
    func dismiss() {
        guard let session, session.isOver else { return }
        close(session)
    }

    // MARK: - Appel sortant

    private func place(_ session: VoiceCallSession) async {
        guard await Self.microphoneAllowed() else {
            return tearDown(session, outcome: .failed(String(localized: "Autorise le micro pour Diniz dans les Réglages de l'iPhone pour appeler.")))
        }
        guard self.session === session, !session.isOver else { return }
        let action = CXStartCallAction(call: session.uuid, handle: CXHandle(type: .generic, value: session.peer.handle))
        action.isVideo = false
        do {
            try await request(action)
        } catch {
            tearDown(session, outcome: .failed(String(localized: "L'appel n'a pas pu partir. Réessaie dans un instant.")))
        }
    }

    /// CallKit a pris l'appel : les clés, puis le serveur.
    private func dial(_ session: VoiceCallSession) async {
        session.iceServers = iceServers()
        do {
            let keys = try VoiceCallCrypto.CallerKeys()
            session.callerKeys = keys
            let call = try await manage.start(callee: session.peer.handle, x25519: keys.publicX25519, mlkem: keys.publicMLKEM)
            guard self.session === session, !session.isOver else {
                // Raccroché pendant que l'appel partait : il s'arrête aussi chez le serveur.
                if !call.state.isOver { Task { [manage] in try? await manage.end(callID: call.id) } }
                return
            }
            session.callID = call.id
            if call.state.isOver { return endFromRemote(session, outcome: Self.outcome(call.state)) }
            let early = session.early
            session.early = []
            for event in early { handle(event) }
            watch(session)
        } catch {
            endFromRemote(session, outcome: .failed(Self.text(for: error)))
        }
    }

    /// L'appelé a décroché : la clé de l'appel, puis l'offre (l'appelant ne la crée qu'à ce moment).
    private func accepted(_ session: VoiceCallSession, x25519: Data, kemCiphertext: Data) {
        guard session.isOutgoing, session.phase == .calling, let keys = session.callerKeys, let callID = session.callID else { return }
        do {
            let secrets = try VoiceCallCrypto.finish(keys, callID: callID, calleeX25519: x25519, kemCiphertext: kemCiphertext)
            session.callerKeys = nil
            session.key = secrets.key
            session.securityCode = secrets.code
        } catch {
            return hangUp(session, outcome: .failed(String(localized: "Le chiffrement de l'appel a échoué.")))
        }
        session.phase = .connecting
        Task { await startMedia(session) { $0.makeOffer() } }
    }

    // MARK: - Appel reçu

    /// Un appel arrive (temps réel ou push VoIP ; le même deux fois est ignoré par son numéro). Un push doit toujours
    /// être annoncé à CallKit, même quand l'appel est refusé aussitôt : iOS l'exige.
    private func receive(_ incoming: VoiceIncoming, fromPush: Bool) {
        let uuid = UUID(uuidString: incoming.callID) ?? UUID()
        if let current = session, !current.isOver {
            if current.callID == incoming.callID {
                // Doublon (push et temps réel) : déjà annoncé ; un push le redit à CallKit, qui l'ignore.
                if fromPush { provider.reportNewIncomingCall(with: uuid, update: Self.update(for: incoming.caller)) { @Sendable _ in } }
                return
            }
            // Un appel à la fois : le second s'arrête tout de suite.
            if fromPush { reportAndEnd(uuid, caller: incoming.caller) }
            if !finished.contains(incoming.callID) {
                remember(incoming.callID)
                Task { [manage] in try? await manage.decline(callID: incoming.callID) }
            }
            return
        }
        if finished.contains(incoming.callID) {
            if fromPush { reportAndEnd(uuid, caller: incoming.caller) }
            return
        }
        if let current = session { close(current) }
        let session = VoiceCallSession(uuid: uuid, peer: incoming.caller, isOutgoing: false, phase: .ringing)
        session.callID = incoming.callID
        session.incoming = incoming
        self.session = session
        listen()
        session.iceServers = iceServers()
        provider.reportNewIncomingCall(with: uuid, update: Self.update(for: incoming.caller)) { @Sendable [weak self] error in
            guard let error else { return }
            Task { @MainActor in self?.incomingRefused(uuid, error: error) }
        }
        watch(session)
        // Un push en retard : l'appel est peut-être déjà fini.
        Task { await checkState(session) }
    }

    /// iOS n'a pas fait sonner (Ne pas déranger, numéro bloqué…) : l'appel s'oublie ici ; le serveur le dira manqué.
    private func incomingRefused(_ uuid: UUID, error: Error) {
        if (error as? CXErrorCodeIncomingCallError)?.code == .callUUIDAlreadyExists { return }
        guard let session, session.uuid == uuid, !session.isOver else { return }
        tearDown(session, outcome: .missed)
    }

    /// Annoncer un appel à CallKit pour aussitôt le terminer (un push qu'on ne peut pas prendre).
    private func reportAndEnd(_ uuid: UUID, caller: Person?) {
        let update = Self.update(for: caller ?? Person(handle: "", displayName: String(localized: "Appel Diniz")))
        provider.reportNewIncomingCall(with: uuid, update: update) { @Sendable [weak self] _ in
            Task { @MainActor in self?.provider.reportCall(with: uuid, endedAt: Date(), reason: .unanswered) }
        }
    }

    /// Décroché : ma clé, l'encapsulation, le son prêt avant d'accepter (l'offre suit de près), puis `accept`.
    private func pickUp(_ session: VoiceCallSession, answer: VoiceCallCrypto.CalleeAnswer) async {
        await startMedia(session) { _ in }
        guard self.session === session, !session.isOver, let callID = session.callID else { return }
        do {
            try await manage.accept(callID: callID, x25519: answer.publicX25519, kemCiphertext: answer.kemCiphertext)
        } catch {
            endFromRemote(session, outcome: .failed(Self.text(for: error)))
        }
    }

    // MARK: - Temps réel

    private func listen() {
        guard listening == nil else { return }
        let events = manage.events()
        listening = Task { [weak self] in
            for await event in events {
                self?.handle(event)
            }
        }
    }

    private func handle(_ event: VoiceEvent) {
        let callID: String
        switch event {
        case .incoming(let incoming):
            return receive(incoming, fromPush: false)
        case .accepted(let id, _, _), .ended(let id, _), .signal(let id, _):
            callID = id
        }
        guard let session, !session.isOver else { return }
        guard let current = session.callID else {
            // L'appel que je passe attend encore son numéro : l'évènement attend avec lui.
            if session.isOutgoing { session.early.append(event) }
            return
        }
        guard current == callID else { return }
        switch event {
        case .accepted(_, let x25519, let kem): accepted(session, x25519: x25519, kemCiphertext: kem)
        case .ended(_, let reason): endFromRemote(session, outcome: Self.outcome(reason))
        case .signal(_, let payload): receiveSignal(session, payload)
        case .incoming: break
        }
    }

    // MARK: - Son

    private func startMedia(_ session: VoiceCallSession, then begin: (VoiceCallMedia) -> Void) async {
        let servers = await (session.iceServers ?? iceServers()).value
        guard self.session === session, !session.isOver, session.media == nil else { return }
        let media = VoiceCallMedia(iceServers: servers) { [weak self, weak session] event in
            guard let self, let session else { return }
            self.mediaEvent(session, event)
        }
        guard let media else {
            return hangUp(session, outcome: .failed(String(localized: "L'appel n'a pas pu s'établir.")))
        }
        media.setMuted(session.isMuted)
        session.media = media
        begin(media)
        let waiting = session.pendingSignals
        session.pendingSignals = []
        for payload in waiting { receiveSignal(session, payload) }
    }

    private func receiveSignal(_ session: VoiceCallSession, _ payload: Data) {
        guard let key = session.key, let media = session.media else {
            session.pendingSignals.append(payload)
            return
        }
        // Une charge illisible (mauvaise clé, abîmée) est ignorée.
        guard let message = try? VoiceCallCrypto.open(payload, with: key) else { return }
        switch message {
        case .offer(let sdp): if !session.isOutgoing { media.acceptOffer(sdp) }
        case .answer(let sdp): if session.isOutgoing { media.acceptAnswer(sdp) }
        case .candidate(let candidate, let mid, let index): media.addRemoteCandidate(candidate, sdpMid: mid, sdpMLineIndex: index)
        }
    }

    private func mediaEvent(_ session: VoiceCallSession, _ event: VoiceCallMedia.Event) {
        guard self.session === session, !session.isOver else { return }
        switch event {
        case .localDescription(let message), .localCandidate(let message):
            send(session, message)
        case .connected:
            session.interruption?.cancel()
            session.interruption = nil
            guard !session.isActive else { return }
            session.phase = .active(since: Date())
            session.watchdog?.cancel()
            if session.isOutgoing { provider.reportOutgoingCall(with: session.uuid, connectedAt: Date()) }
        case .interrupted:
            // Le réseau a lâché : ICE se donne le temps de le retrouver, puis on demande au serveur où en est l'appel.
            guard session.interruption == nil else { return }
            session.interruption = Task { [weak self, weak session] in
                try? await Task.sleep(for: .seconds(20))
                guard !Task.isCancelled, let self, let session else { return }
                session.interruption = nil
                await self.checkState(session)
            }
        case .failed:
            hangUp(session, outcome: .failed(String(localized: "La connexion a été perdue.")))
        }
    }

    /// Chiffre et envoie un message de mise en relation ; ils partent un par un, dans l'ordre.
    private func send(_ session: VoiceCallSession, _ message: VoiceSignalMessage) {
        guard let key = session.key, let callID = session.callID,
              let payload = try? VoiceCallCrypto.seal(message, with: key) else { return }
        let previous = session.sending
        session.sending = Task { [manage] in
            await previous?.value
            try? await manage.signal(callID: callID, payload: payload)
        }
    }

    private func routeAudio(toSpeaker speaker: Bool) {
        let audio = RTCAudioSession.sharedInstance()
        audio.lockForConfiguration()
        try? audio.overrideOutputAudioPort(speaker ? .speaker : .none)
        audio.unlockForConfiguration()
    }

    /// La session audio d'un appel (CallKit l'active ensuite) ; les œuvres ne la reprennent pas pendant l'appel.
    private func prepareAudio() {
        DinizAudioSession.isCallActive = true
        let audio = RTCAudioSession.sharedInstance()
        audio.lockForConfiguration()
        try? audio.setCategory(.playAndRecord, mode: .voiceChat, options: [.allowBluetoothHFP])
        audio.unlockForConfiguration()
    }

    // MARK: - Fin

    /// La sonnerie ne dure pas sans nouvelles : le serveur est relu régulièrement (un évènement perdu pendant une
    /// coupure), et un appel qui ne s'établit pas s'arrête.
    private func watch(_ session: VoiceCallSession) {
        session.watchdog?.cancel()
        session.watchdog = Task { [weak self, weak session] in
            while !Task.isCancelled {
                try? await Task.sleep(for: .seconds(8))
                guard !Task.isCancelled, let self, let session, self.session === session, !session.isOver, !session.isActive else { return }
                await self.checkState(session)
                guard self.session === session, !session.isOver, !session.isActive else { return }
                // 45 s de sonnerie au serveur, puis le temps de la mise en relation.
                if Date().timeIntervalSince(session.startedAt) > 80 {
                    let outcome: VoiceCallSession.Outcome = session.phase == .connecting
                        ? .failed(String(localized: "L'appel n'a pas pu s'établir.")) : .missed
                    self.hangUp(session, outcome: outcome)
                    return
                }
            }
        }
    }

    private func checkState(_ session: VoiceCallSession) async {
        guard let id = session.callID, let call = try? await manage.call(id: id) else { return }
        guard self.session === session, !session.isOver, call.state.isOver else { return }
        endFromRemote(session, outcome: Self.outcome(call.state))
    }

    /// Je raccroche (l'écran ou CallKit) : le serveur le sait, tout se libère.
    private func hangUpLocally(_ session: VoiceCallSession) {
        guard !session.isOver else { return }
        let declining = !session.isOutgoing && session.phase == .ringing
        if let id = session.callID {
            Task { [manage] in
                if declining { try? await manage.decline(callID: id) } else { try? await manage.end(callID: id) }
            }
        }
        // Sans numéro encore, la fin part avec la réponse du serveur (`dial`).
        tearDown(session, outcome: declining ? .declined : .hungUp)
    }

    /// L'app arrête l'appel (échec, sonnerie sans fin) : le serveur, CallKit, puis tout se libère.
    private func hangUp(_ session: VoiceCallSession, outcome: VoiceCallSession.Outcome) {
        guard !session.isOver else { return }
        if let id = session.callID {
            let declining = !session.isOutgoing && session.phase == .ringing
            Task { [manage] in
                if declining { try? await manage.decline(callID: id) } else { try? await manage.end(callID: id) }
            }
        }
        provider.reportCall(with: session.uuid, endedAt: Date(), reason: Self.reason(outcome))
        tearDown(session, outcome: outcome)
    }

    /// L'appel s'est arrêté ailleurs (l'autre, le serveur) : CallKit le sait, tout se libère.
    private func endFromRemote(_ session: VoiceCallSession, outcome: VoiceCallSession.Outcome) {
        guard !session.isOver else { return }
        provider.reportCall(with: session.uuid, endedAt: Date(), reason: Self.reason(outcome))
        tearDown(session, outcome: outcome)
    }

    private func tearDown(_ session: VoiceCallSession, outcome: VoiceCallSession.Outcome) {
        guard !session.isOver else { return }
        session.phase = .ended(outcome)
        session.media?.close()
        session.media = nil
        session.watchdog?.cancel()
        session.interruption?.cancel()
        session.key = nil
        session.callerKeys = nil
        session.incoming = nil
        session.pendingSignals = []
        session.early = []
        if session.isSpeaker {
            session.isSpeaker = false
            routeAudio(toSpeaker: false)
        }
        if let id = session.callID { remember(id) }
        // CallKit n'a pas (encore) activé le son : l'app reprend la main sur sa session audio tout de suite.
        if !audioActive { DinizAudioSession.callEnded() }
        if case .failed = outcome { return }  // un échec reste affiché, le temps de le lire
        Task { [weak self, weak session] in
            try? await Task.sleep(for: .seconds(1.6))
            guard let self, let session else { return }
            self.close(session)
        }
    }

    private func close(_ session: VoiceCallSession) {
        guard self.session === session else { return }
        self.session = nil
        window?.hide()
    }

    private func remember(_ callID: String) {
        finished.append(callID)
        if finished.count > 50 { finished.removeFirst(finished.count - 50) }
    }

    // MARK: - Outils

    private func request(_ action: CXAction) async throws {
        let transaction = CXTransaction(action: action)
        try await withCheckedThrowingContinuation { (continuation: CheckedContinuation<Void, Error>) in
            controller.request(transaction) { @Sendable error in
                if let error { continuation.resume(throwing: error) } else { continuation.resume() }
            }
        }
    }

    private func iceServers() -> Task<[VoiceIceServer], Never> {
        Task { [manage] in (try? await manage.iceServers()) ?? [] }
    }

    private static func microphoneAllowed() async -> Bool {
        switch AVAudioApplication.shared.recordPermission {
        case .granted: true
        case .denied: false
        default: await AVAudioApplication.requestRecordPermission()
        }
    }

    private static func update(for person: Person) -> CXCallUpdate {
        let update = CXCallUpdate()
        update.remoteHandle = CXHandle(type: .generic, value: person.handle)
        update.localizedCallerName = person.displayName
        update.hasVideo = false
        update.supportsHolding = false
        update.supportsGrouping = false
        update.supportsUngrouping = false
        update.supportsDTMF = false
        return update
    }

    private static func outcome(_ state: VoiceCallState) -> VoiceCallSession.Outcome {
        switch state {
        case .declined: .declined
        case .missed: .missed
        case .busy: .busy
        case .canceled: .canceled
        case .ringing, .active, .ended: .hungUp
        }
    }

    private static func reason(_ outcome: VoiceCallSession.Outcome) -> CXCallEndedReason {
        switch outcome {
        case .missed: .unanswered
        case .failed: .failed
        case .hungUp, .declined, .busy, .canceled: .remoteEnded
        }
    }

    private static func text(for error: Error) -> String {
        switch error {
        case DinizFailure.rejected(let message): message
        case DinizFailure.notSignedIn: String(localized: "Connecte-toi pour appeler.")
        default: String(localized: "Le serveur est injoignable. Réessaie dans un instant.")
        }
    }
}

// MARK: - CallKit

@available(iOS 26, *)
extension VoiceCallCenter: @preconcurrency CXProviderDelegate {
    func providerDidReset(_ provider: CXProvider) {
        if let session, !session.isOver { hangUpLocally(session) }
    }

    func provider(_ provider: CXProvider, perform action: CXStartCallAction) {
        guard let session, session.uuid == action.callUUID, session.isOutgoing, !session.isOver else { return action.fail() }
        prepareAudio()
        action.fulfill()
        provider.reportCall(with: session.uuid, updated: Self.update(for: session.peer))
        provider.reportOutgoingCall(with: session.uuid, startedConnectingAt: Date())
        Task { await dial(session) }
    }

    func provider(_ provider: CXProvider, perform action: CXAnswerCallAction) {
        guard let session, session.uuid == action.callUUID, !session.isOutgoing, session.phase == .ringing,
              let incoming = session.incoming else { return action.fail() }
        let answer: VoiceCallCrypto.CalleeAnswer
        do {
            answer = try VoiceCallCrypto.answer(callID: incoming.callID, callerX25519: incoming.x25519, callerMLKEM: incoming.mlkem)
        } catch {
            action.fail()
            return hangUp(session, outcome: .failed(String(localized: "Le chiffrement de l'appel a échoué.")))
        }
        prepareAudio()
        session.key = answer.secrets.key
        session.securityCode = answer.secrets.code
        session.phase = .connecting
        action.fulfill()
        window?.show()
        Task { await pickUp(session, answer: answer) }
    }

    func provider(_ provider: CXProvider, perform action: CXEndCallAction) {
        action.fulfill()
        guard let session, session.uuid == action.callUUID else { return }
        hangUpLocally(session)
    }

    func provider(_ provider: CXProvider, perform action: CXSetMutedCallAction) {
        guard let session, session.uuid == action.callUUID else { return action.fail() }
        session.isMuted = action.isMuted
        session.media?.setMuted(action.isMuted)
        action.fulfill()
    }

    /// Mettre en attente n'existe pas dans DINIZ.
    func provider(_ provider: CXProvider, perform action: CXSetHeldCallAction) {
        action.fail()
    }

    func provider(_ provider: CXProvider, didActivate audioSession: AVAudioSession) {
        audioActive = true
        let audio = RTCAudioSession.sharedInstance()
        audio.audioSessionDidActivate(audioSession)
        audio.isAudioEnabled = true
    }

    func provider(_ provider: CXProvider, didDeactivate audioSession: AVAudioSession) {
        audioActive = false
        let audio = RTCAudioSession.sharedInstance()
        audio.audioSessionDidDeactivate(audioSession)
        audio.isAudioEnabled = false
        if !isInCall { DinizAudioSession.callEnded() }
    }
}

// MARK: - PushKit

@available(iOS 26, *)
extension VoiceCallCenter: @preconcurrency PKPushRegistryDelegate {
    func pushRegistry(_ registry: PKPushRegistry, didUpdate pushCredentials: PKPushCredentials, for type: PKPushType) {
        guard type == .voIP else { return }
        onVoipToken?(pushCredentials.token.map { String(format: "%02x", $0) }.joined())
    }

    func pushRegistry(_ registry: PKPushRegistry, didInvalidatePushTokenFor type: PKPushType) {
        guard type == .voIP else { return }
        onVoipToken?(nil)
    }

    /// Un appel arrive app fermée : CallKit l'apprend avant que ce rappel rende la main (iOS l'exige).
    func pushRegistry(
        _ registry: PKPushRegistry, didReceiveIncomingPushWith payload: PKPushPayload, for type: PKPushType,
        completion: @escaping () -> Void
    ) {
        defer { completion() }
        guard type == .voIP else { return }
        let json = try? JSONSerialization.data(withJSONObject: payload.dictionaryPayload)
        if let incoming = json.flatMap({ manage.incoming(fromPush: $0) }) {
            receive(incoming, fromPush: true)
        } else {
            reportAndEnd(UUID(), caller: nil)
        }
        listen()
    }
}
