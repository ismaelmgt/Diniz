import CryptoKit
import Foundation

/// Le chiffrement de bout en bout d'un appel, exactement celui du protocole commun (identique sur Android) :
/// échange hybride X25519 + ML-KEM-768, puis HKDF-SHA256 pour la clé et le code de sécurité, puis AES-256-GCM pour
/// chaque message de mise en relation. Le serveur relaie des charges qu'il ne peut pas lire.
@available(iOS 26, *)
enum VoiceCallCrypto {
    /// Mes deux paires de clés d'appelant ; les clés privées ne quittent jamais la mémoire de l'appel.
    struct CallerKeys {
        let x25519 = Curve25519.KeyAgreement.PrivateKey()
        let mlkem: MLKEM768.PrivateKey

        init() throws {
            mlkem = try MLKEM768.PrivateKey()
        }

        /// X25519 brut (32 octets).
        var publicX25519: Data { x25519.publicKey.rawRepresentation }
        /// ML-KEM-768 encodée (1184 octets).
        var publicMLKEM: Data { mlkem.publicKey.rawRepresentation }
    }

    /// Ce que l'appelé envoie dans `accept`, et le secret qu'il garde.
    struct CalleeAnswer {
        let publicX25519: Data
        /// `kem_ct`, 1088 octets.
        let kemCiphertext: Data
        let secrets: Secrets
    }

    /// La clé de l'appel et son code de sécurité, les mêmes des deux côtés.
    struct Secrets {
        let key: SymmetricKey
        /// « 482 913 ».
        let code: String
    }

    enum Failure: Error {
        case invalidCallID, invalidKey
    }

    /// L'appelé : sa paire X25519, l'encapsulation vers la clé ML-KEM de l'appelant, puis les secrets.
    static func answer(callID: String, callerX25519: Data, callerMLKEM: Data) throws -> CalleeAnswer {
        let mine = Curve25519.KeyAgreement.PrivateKey()
        guard callerX25519.count == 32 else { throw Failure.invalidKey }
        let theirX25519 = try Curve25519.KeyAgreement.PublicKey(rawRepresentation: callerX25519)
        let theirMLKEM = try MLKEM768.PublicKey(rawRepresentation: callerMLKEM)
        let encapsulation = try theirMLKEM.encapsulate()
        let sharedX = try mine.sharedSecretFromKeyAgreement(with: theirX25519)
        let secrets = try derive(sharedX: sharedX, sharedKEM: encapsulation.sharedSecret, callID: callID)
        return CalleeAnswer(publicX25519: mine.publicKey.rawRepresentation, kemCiphertext: encapsulation.encapsulated, secrets: secrets)
    }

    /// L'appelant, à `call_accepted` : la décapsulation de `kem_ct`, puis les secrets.
    static func finish(_ keys: CallerKeys, callID: String, calleeX25519: Data, kemCiphertext: Data) throws -> Secrets {
        guard calleeX25519.count == 32 else { throw Failure.invalidKey }
        let sharedKEM = try keys.mlkem.decapsulate(kemCiphertext)
        let sharedX = try keys.x25519.sharedSecretFromKeyAgreement(with: Curve25519.KeyAgreement.PublicKey(rawRepresentation: calleeX25519))
        return try derive(sharedX: sharedX, sharedKEM: sharedKEM, callID: callID)
    }

    /// `ikm = ss_x || ss_kem`, `salt` = les 16 octets de l'UUID de l'appel ; la clé (32 octets) et le code (4 octets
    /// lus en entier non signé gros-boutiste, modulo 1 000 000, sur 6 chiffres en deux groupes de 3).
    static func derive(sharedX: some ContiguousBytes, sharedKEM: SymmetricKey, callID: String) throws -> Secrets {
        guard let uuid = UUID(uuidString: callID) else { throw Failure.invalidCallID }
        let salt = withUnsafeBytes(of: uuid.uuid) { Data($0) }
        var material = Data()
        sharedX.withUnsafeBytes { material.append(contentsOf: $0) }
        sharedKEM.withUnsafeBytes { material.append(contentsOf: $0) }
        let ikm = SymmetricKey(data: material)
        let key = HKDF<SHA256>.deriveKey(inputKeyMaterial: ikm, salt: salt, info: Data("DINIZ appel v1 cle".utf8), outputByteCount: 32)
        let codeKey = HKDF<SHA256>.deriveKey(inputKeyMaterial: ikm, salt: salt, info: Data("DINIZ appel v1 code".utf8), outputByteCount: 4)
        let number = codeKey.withUnsafeBytes { bytes in bytes.reduce(UInt32(0)) { ($0 << 8) | UInt32($1) } } % 1_000_000
        let digits = String(format: "%06u", number)
        return Secrets(key: key, code: "\(digits.prefix(3)) \(digits.suffix(3))")
    }

    /// `base64(nonce(12) || chiffré || tag(16))`, sans données associées : ici les octets, la couche réseau encode.
    static func seal(_ message: VoiceSignalMessage, with key: SymmetricKey) throws -> Data {
        guard let combined = try AES.GCM.seal(message.json(), using: key).combined else { throw Failure.invalidKey }
        return combined
    }

    static func open(_ payload: Data, with key: SymmetricKey) throws -> VoiceSignalMessage? {
        let plain = try AES.GCM.open(AES.GCM.SealedBox(combined: payload), using: key)
        return VoiceSignalMessage(json: plain)
    }
}

/// Un message de mise en relation, tel qu'il est chiffré : `{"kind": "offer"|"answer", "sdp"}` ou
/// `{"kind": "candidate", "candidate", "sdpMid": str|null, "sdpMLineIndex": int}`.
enum VoiceSignalMessage: Equatable, Sendable {
    case offer(sdp: String)
    case answer(sdp: String)
    case candidate(String, sdpMid: String?, sdpMLineIndex: Int32)

    func json() throws -> Data {
        let object: [String: Any] = switch self {
        case .offer(let sdp): ["kind": "offer", "sdp": sdp]
        case .answer(let sdp): ["kind": "answer", "sdp": sdp]
        case .candidate(let candidate, let mid, let index):
            ["kind": "candidate", "candidate": candidate, "sdpMid": mid.map { $0 as Any } ?? NSNull(), "sdpMLineIndex": Int(index)]
        }
        return try JSONSerialization.data(withJSONObject: object)
    }

    init?(json: Data) {
        guard let object = try? JSONSerialization.jsonObject(with: json) as? [String: Any],
              let kind = object["kind"] as? String else { return nil }
        switch kind {
        case "offer":
            guard let sdp = object["sdp"] as? String else { return nil }
            self = .offer(sdp: sdp)
        case "answer":
            guard let sdp = object["sdp"] as? String else { return nil }
            self = .answer(sdp: sdp)
        case "candidate":
            guard let candidate = object["candidate"] as? String else { return nil }
            let index = (object["sdpMLineIndex"] as? NSNumber)?.int32Value ?? 0
            self = .candidate(candidate, sdpMid: object["sdpMid"] as? String, sdpMLineIndex: index)
        default:
            return nil
        }
    }
}
