import Foundation
import DinizDomain

/// La connexion temps réel de l'app (`/v1/live`) : ouverte avec le jeton tant que quelqu'un écoute, reprise d'elle-même
/// si elle tombe (l'app passée en arrière-plan, le réseau perdu), gardée ouverte par un « ping » régulier.
/// Elle n'annonce que l'essentiel (« un message est arrivé ») : le contenu se demande ensuite au serveur.
/// Elle porte aussi les évènements des appels audio (`call_*`), pour leur propre écoute.
public actor ChatLiveConnection: ChatLive, VoiceLive {
    private let url: URL
    private let baseURL: URL
    private let accessToken: @Sendable () -> String?
    private let session = URLSession(configuration: .default)
    private var socket: URLSessionWebSocketTask?
    private var listeners: [UUID: AsyncStream<ChatEvent>.Continuation] = [:]
    private var voiceListeners: [UUID: AsyncStream<VoiceEvent>.Continuation] = [:]
    /// Les écoutes arrêtées avant d'avoir été inscrites (la messagerie coupée aussitôt relancée) : elles ne s'inscrivent
    /// plus, sinon la connexion resterait ouverte pour personne.
    private var endedEarly: Set<UUID> = []
    private var runner: Task<Void, Never>?

    public init(baseURL: URL, accessToken: @escaping @Sendable () -> String?) {
        var components = URLComponents(url: baseURL.appending(path: "v1/live"), resolvingAgainstBaseURL: false)
        components?.scheme = baseURL.scheme == "https" ? "wss" : "ws"
        url = components?.url ?? baseURL
        self.baseURL = baseURL
        self.accessToken = accessToken
    }

    public nonisolated func events() -> AsyncStream<ChatEvent> {
        AsyncStream { continuation in
            let id = UUID()
            Task { await self.listen(id, continuation) }
            continuation.onTermination = { _ in Task { await self.stopListening(id) } }
        }
    }

    /// Les évènements d'appel ; tant que quelqu'un les écoute, la connexion reste ouverte (même sans la messagerie).
    public nonisolated func voiceEvents() -> AsyncStream<VoiceEvent> {
        AsyncStream { continuation in
            let id = UUID()
            Task { await self.listenVoice(id, continuation) }
            continuation.onTermination = { _ in Task { await self.stopListeningVoice(id) } }
        }
    }

    public func typing(conversationID: String) async {
        await send(["type": "typing", "conversation_id": conversationID])
    }

    private func listen(_ id: UUID, _ continuation: AsyncStream<ChatEvent>.Continuation) {
        if endedEarly.remove(id) != nil { return }
        listeners[id] = continuation
        startIfNeeded()
    }

    private func listenVoice(_ id: UUID, _ continuation: AsyncStream<VoiceEvent>.Continuation) {
        voiceListeners[id] = continuation
        startIfNeeded()
    }

    private func startIfNeeded() {
        if runner == nil {
            runner = Task { await self.run() }
        }
    }

    private func stopListening(_ id: UUID) {
        if listeners.removeValue(forKey: id) == nil { endedEarly.insert(id) }
        stopIfUnused()
    }

    private func stopListeningVoice(_ id: UUID) {
        voiceListeners[id] = nil
        stopIfUnused()
    }

    private func stopIfUnused() {
        guard listeners.isEmpty, voiceListeners.isEmpty else { return }
        runner?.cancel()
        runner = nil
        socket?.cancel(with: .goingAway, reason: nil)
        socket = nil
    }

    /// Se connecte, lit jusqu'à la coupure, puis recommence en espaçant les essais (1 s, 2 s… jusqu'à 30 s).
    private func run() async {
        var pause: UInt64 = 1
        // La première ouverture ne rattrape rien : la messagerie vient de se charger.
        var isFirst = true
        while !Task.isCancelled {
            if let token = accessToken() {
                var request = URLRequest(url: url)
                // En-tête technique, jamais affiché (les noms d'en-tête ne tiennent pas compte de la casse).
                request.setValue(["bearer", token].joined(separator: " "), forHTTPHeaderField: "authorization")
                let task = session.webSocketTask(with: request)
                socket = task
                task.resume()
                if !isFirst { announceReconnection(of: task) }
                isFirst = false
                let pinger = Task { [weak self] in
                    while !Task.isCancelled {
                        try? await Task.sleep(for: .seconds(25))
                        await self?.send(["type": "ping"])
                    }
                }
                if await read(task) { pause = 1 }
                pinger.cancel()
                // Une connexion fermée puis aussitôt rouverte : la nouvelle ne se perd pas.
                if socket === task { socket = nil }
            }
            try? await Task.sleep(for: .seconds(Double(pause)))
            pause = min(pause * 2, 30)
        }
    }

    /// La réponse au premier « ping » dit que la nouvelle connexion est ouverte : rien d'annoncé pendant la coupure
    /// n'arrivera plus par elle, la messagerie le redemande.
    private func announceReconnection(of task: URLSessionWebSocketTask) {
        task.sendPing { [weak self] error in
            guard error == nil, let self else { return }
            Task { await self.tellReconnected() }
        }
    }

    private func tellReconnected() {
        for listener in listeners.values { listener.yield(.reconnected) }
    }

    /// Lit les évènements jusqu'à la coupure ; vrai si au moins un est arrivé (la connexion avait tenu).
    private func read(_ task: URLSessionWebSocketTask) async -> Bool {
        var received = false
        while !Task.isCancelled {
            guard let frame = try? await task.receive() else { break }
            received = true
            let data: Data? = switch frame {
            case .string(let text): text.data(using: .utf8)
            case .data(let bytes): bytes
            @unknown default: nil
            }
            guard let data else { continue }
            if let event = Self.event(from: data) {
                for listener in listeners.values { listener.yield(event) }
            } else if let event = voiceEvent(from: data) {
                for listener in voiceListeners.values { listener.yield(event) }
            }
        }
        return received
    }

    private func send(_ payload: [String: String]) async {
        guard let socket, let data = try? JSONSerialization.data(withJSONObject: payload),
              let text = String(data: data, encoding: .utf8) else { return }
        try? await socket.send(.string(text))
    }

    private static func event(from data: Data) -> ChatEvent? {
        guard let object = try? JSONSerialization.jsonObject(with: data) as? [String: Any],
              let type = object["type"] as? String else { return nil }
        let conversation = object["conversation_id"] as? String ?? ""
        let message = object["message_id"] as? String ?? ""
        switch type {
        case "message": return .message(conversationID: conversation, messageID: message)
        case "message_updated": return .messageUpdated(conversationID: conversation, messageID: message)
        case "message_deleted": return .messageDeleted(conversationID: conversation, messageID: message)
        case "read": return .read(conversationID: conversation)
        case "typing": return .typing(conversationID: conversation, handle: object["handle"] as? String ?? "")
        // Une demande pour écrire dans un groupe que j'anime : l'en-tête du groupe en donne le nombre.
        case "conversation", "write_request": return .conversation(conversationID: conversation)
        case "conversation_deleted": return .conversationDeleted(conversationID: conversation)
        default: return nil
        }
    }

    /// `call_incoming`, `call_accepted`, `call_ended`, `call_signal` (protocole commun des appels).
    private func voiceEvent(from data: Data) -> VoiceEvent? {
        guard let object = try? JSONSerialization.jsonObject(with: data) as? [String: Any],
              let type = object["type"] as? String, let callID = object["call_id"] as? String else { return nil }
        let bytes: (String) -> Data? = { key in (object[key] as? String).flatMap { Data(base64Encoded: $0) } }
        switch type {
        case "call_incoming":
            guard let caller = object["caller"] as? [String: Any], let handle = caller["handle"] as? String,
                  let x25519 = bytes("x25519"), let mlkem = bytes("mlkem") else { return nil }
            let person = Person(
                handle: handle, displayName: caller["display_name"] as? String ?? handle,
                avatarURL: mediaURL(caller["avatar_url"] as? String, baseURL: baseURL)
            )
            return .incoming(VoiceIncoming(callID: callID, caller: person, x25519: x25519, mlkem: mlkem))
        case "call_accepted":
            guard let x25519 = bytes("x25519"), let kem = bytes("kem_ct") else { return nil }
            return .accepted(callID: callID, x25519: x25519, kemCiphertext: kem)
        case "call_ended":
            let reason = (object["reason"] as? String).flatMap(VoiceCallState.init(rawValue:)) ?? .ended
            return .ended(callID: callID, reason: reason)
        case "call_signal":
            guard let payload = bytes("payload") else { return nil }
            return .signal(callID: callID, payload: payload)
        default:
            return nil
        }
    }
}
