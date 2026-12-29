import CryptoKit
import Foundation
import Observation
import DinizDomain

/// Un appel, de la sonnerie à l'issue : ce que l'écran montre, et ce que l'appel garde pour lui (clés, son, attentes).
@available(iOS 26, *)
@MainActor
@Observable
final class VoiceCallSession {
    enum Phase: Equatable {
        /// J'appelle : « Sonnerie… ».
        case calling
        /// On m'appelle (l'écran de CallKit).
        case ringing
        /// Décroché : la mise en relation des deux téléphones.
        case connecting
        /// Le son passe, depuis cette date.
        case active(since: Date)
        case ended(Outcome)
    }

    enum Outcome: Equatable {
        case hungUp, declined, missed, busy, canceled
        /// Ce qui a empêché l'appel, à lire avant de fermer.
        case failed(String)
    }

    /// L'identifiant de l'appel pour CallKit (celui du serveur pour un appel reçu).
    let uuid: UUID
    let peer: Person
    let isOutgoing: Bool
    var phase: Phase
    var isMuted = false
    var isSpeaker = false
    /// « 482 913 » : le même chez les deux, l'appel est chiffré de bout en bout.
    var securityCode: String?

    /// L'appel chez le serveur ; pour un appel que je passe, connu à sa réponse.
    @ObservationIgnored var callID: String?
    /// Mes clés d'appelant, jusqu'à `call_accepted`.
    @ObservationIgnored var callerKeys: VoiceCallCrypto.CallerKeys?
    /// L'appel reçu : les clés publiques de l'appelant.
    @ObservationIgnored var incoming: VoiceIncoming?
    @ObservationIgnored var key: SymmetricKey?
    @ObservationIgnored var media: VoiceCallMedia?
    @ObservationIgnored var iceServers: Task<[VoiceIceServer], Never>?
    /// Messages chiffrés arrivés avant que le son soit prêt.
    @ObservationIgnored var pendingSignals: [Data] = []
    /// Évènements arrivés avant que le serveur ait donné le numéro de l'appel que je passe.
    @ObservationIgnored var early: [VoiceEvent] = []
    /// Les messages partent un par un, dans l'ordre.
    @ObservationIgnored var sending: Task<Void, Never>?
    @ObservationIgnored var watchdog: Task<Void, Never>?
    @ObservationIgnored var interruption: Task<Void, Never>?
    @ObservationIgnored let startedAt = Date()

    init(uuid: UUID, peer: Person, isOutgoing: Bool, phase: Phase) {
        self.uuid = uuid
        self.peer = peer
        self.isOutgoing = isOutgoing
        self.phase = phase
    }

    var isOver: Bool {
        if case .ended = phase { true } else { false }
    }

    var isActive: Bool {
        if case .active = phase { true } else { false }
    }
}
