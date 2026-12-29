import Foundation

// Les appels audio à deux (module `voice` du serveur).
// Le serveur ne fait que la mise en relation : le son passe de téléphone à téléphone, chiffré de bout en bout.

/// Où en est un appel : `ringing` → `active` → `ended`, ou une autre issue.
public enum VoiceCallState: String, Sendable, Equatable {
    case ringing, active, ended
    /// L'appelé a refusé.
    case declined
    /// Aucune réponse en 45 s.
    case missed
    /// L'appelé était déjà en appel.
    case busy
    /// L'appelant a raccroché avant la réponse.
    case canceled

    /// L'appel est fini, quelle qu'en soit l'issue.
    public var isOver: Bool { self != .ringing && self != .active }
}

/// Un appel tel que le serveur le décrit.
public struct VoiceCall: Sendable, Equatable {
    public let id: String
    public let state: VoiceCallState
    public let caller: Person
    public let callee: Person
    public let createdAt: Date

    public init(id: String, state: VoiceCallState, caller: Person, callee: Person, createdAt: Date) {
        self.id = id
        self.state = state
        self.caller = caller
        self.callee = callee
        self.createdAt = createdAt
    }
}

/// Un appel qui arrive (temps réel ou push VoIP) : qui appelle, et ses deux clés publiques.
public struct VoiceIncoming: Sendable, Equatable {
    public let callID: String
    public let caller: Person
    /// X25519 brut, 32 octets.
    public let x25519: Data
    /// ML-KEM-768 encodée, 1184 octets.
    public let mlkem: Data

    public init(callID: String, caller: Person, x25519: Data, mlkem: Data) {
        self.callID = callID
        self.caller = caller
        self.x25519 = x25519
        self.mlkem = mlkem
    }
}

/// Un serveur ICE (STUN ou relais TURN de la machine du serveur), avec ses identifiants temporaires.
public struct VoiceIceServer: Sendable, Equatable {
    public let urls: [String]
    public let username: String
    public let credential: String

    public init(urls: [String], username: String, credential: String) {
        self.urls = urls
        self.username = username
        self.credential = credential
    }
}

/// Ce que la connexion temps réel annonce d'un appel.
public enum VoiceEvent: Sendable, Equatable {
    /// → l'appelé.
    case incoming(VoiceIncoming)
    /// → l'appelant : la clé X25519 de l'appelé et le chiffré ML-KEM.
    case accepted(callID: String, x25519: Data, kemCiphertext: Data)
    /// → l'un et l'autre.
    case ended(callID: String, reason: VoiceCallState)
    /// → l'autre partie : un message de mise en relation, chiffré (opaque pour le serveur).
    case signal(callID: String, payload: Data)
}

public protocol VoiceRepository: Sendable {
    func iceServers() async throws -> [VoiceIceServer]
    /// Appeler quelqu'un, avec mes deux clés publiques.
    func start(callee handle: String, x25519: Data, mlkem: Data) async throws -> VoiceCall
    /// Répondre (l'appelé, seulement pendant la sonnerie).
    func accept(callID: String, x25519: Data, kemCiphertext: Data) async throws
    func decline(callID: String) async throws
    /// Raccrocher, l'un ou l'autre ; pendant la sonnerie, venant de l'appelant : « annulé ».
    func end(callID: String) async throws
    /// Relayer une charge chiffrée à l'autre partie (16 Ko au plus).
    func signal(callID: String, payload: Data) async throws
    /// L'état d'un appel, pour reprendre après une coupure.
    func call(id: String) async throws -> VoiceCall
    /// Le corps d'un push VoIP (JSON) : l'appel qu'il annonce, ou `nil` s'il est illisible.
    func incoming(fromPush json: Data) -> VoiceIncoming?
}

/// Les évènements d'appel de la connexion temps réel.
public protocol VoiceLive: Sendable {
    func voiceEvents() -> AsyncStream<VoiceEvent>
}

/// Les appels audio : une seule porte d'entrée pour leur écran et CallKit.
public struct ManageVoiceCalls: Sendable {
    private let repository: any VoiceRepository
    private let live: any VoiceLive

    public init(repository: any VoiceRepository, live: any VoiceLive) {
        self.repository = repository
        self.live = live
    }

    public func iceServers() async throws -> [VoiceIceServer] { try await repository.iceServers() }
    public func start(callee handle: String, x25519: Data, mlkem: Data) async throws -> VoiceCall {
        try await repository.start(callee: handle, x25519: x25519, mlkem: mlkem)
    }
    public func accept(callID: String, x25519: Data, kemCiphertext: Data) async throws {
        try await repository.accept(callID: callID, x25519: x25519, kemCiphertext: kemCiphertext)
    }
    public func decline(callID: String) async throws { try await repository.decline(callID: callID) }
    public func end(callID: String) async throws { try await repository.end(callID: callID) }
    public func signal(callID: String, payload: Data) async throws { try await repository.signal(callID: callID, payload: payload) }
    public func call(id: String) async throws -> VoiceCall { try await repository.call(id: id) }
    public func incoming(fromPush json: Data) -> VoiceIncoming? { repository.incoming(fromPush: json) }
    public func events() -> AsyncStream<VoiceEvent> { live.voiceEvents() }
}
