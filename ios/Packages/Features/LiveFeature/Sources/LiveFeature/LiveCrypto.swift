import CryptoKit
import Foundation

/// Le chiffrement de bout en bout d'un direct. LiveKit chiffre chaque image (AES-256-GCM) avec la clé du direct, tirée
/// au hasard par l'iPhone de l'artiste ; le serveur vidéo ne relaie que des images illisibles.
///
/// La clé du direct est remise à chaque personne qui regarde, par le canal de données de la salle :
/// 1. elle envoie ses clés publiques d'un instant, X25519 et ML-KEM-768 ;
/// 2. l'artiste répond par un échange hybride (X25519 + encapsulation ML-KEM-768, puis HKDF-SHA256), la clé du direct
///    scellée en AES-256-GCM, le tout signé par sa clé ML-DSA-65 ;
/// 3. elle vérifie la signature avec la clé publique ML-DSA-65 annoncée par DINIZ au lancement du direct, puis ouvre la
///    clé du direct. Une réponse détournée ou rejouée pour quelqu'un d'autre ne se vérifie pas.
@available(iOS 26, *)
enum LiveCrypto {
    static let requestTopic = "diniz.direct.cle.demande"
    static let keyTopic = "diniz.direct.cle"
    private static let context = Data("DINIZ direct v1".utf8)

    enum Failure: Error {
        case invalidMessage, invalidSignature
    }

    // MARK: - L'artiste

    struct Host: @unchecked Sendable {
        let signer: MLDSA65.PrivateKey
        /// La clé du direct (32 octets), que LiveKit utilise pour chiffrer chaque image.
        let roomKey: Data

        init() throws {
            signer = try MLDSA65.PrivateKey()
            roomKey = SymmetricKey(size: .bits256).withUnsafeBytes { Data($0) }
        }

        /// Ma clé publique ML-DSA-65, annoncée par DINIZ à ceux qui regardent.
        var signingKey: String { signer.publicKey.rawRepresentation.base64EncodedString() }

        /// La réponse à une demande : la clé du direct, pour cette personne seulement, signée.
        func answer(_ request: Data, streamID: String, viewer: String) throws -> Data {
            guard let asked = try? JSONDecoder().decode(Request.self, from: request),
                  let theirX = Data(base64Encoded: asked.x25519), theirX.count == 32,
                  let theirKEM = Data(base64Encoded: asked.mlkem) else { throw Failure.invalidMessage }
            let mine = Curve25519.KeyAgreement.PrivateKey()
            let encapsulation = try MLKEM768.PublicKey(rawRepresentation: theirKEM).encapsulate()
            let sharedX = try mine.sharedSecretFromKeyAgreement(with: Curve25519.KeyAgreement.PublicKey(rawRepresentation: theirX))
            let wrapping = try LiveCrypto.wrappingKey(sharedX: sharedX, sharedKEM: encapsulation.sharedSecret, streamID: streamID)
            guard let sealed = try AES.GCM.seal(roomKey, using: wrapping).combined else { throw Failure.invalidMessage }
            let ephemeral = mine.publicKey.rawRepresentation
            let signed = LiveCrypto.transcript(
                streamID: streamID, viewer: viewer, theirX: theirX, theirKEM: theirKEM,
                ephemeral: ephemeral, ciphertext: encapsulation.encapsulated, sealed: sealed
            )
            let signature = try signer.signature(for: signed, context: LiveCrypto.context)
            return try JSONEncoder().encode(Answer(
                x25519: ephemeral.base64EncodedString(),
                ciphertext: encapsulation.encapsulated.base64EncodedString(),
                sealed: sealed.base64EncodedString(),
                signature: signature.base64EncodedString()
            ))
        }
    }

    // MARK: - Ceux qui regardent

    struct Viewer: @unchecked Sendable {
        let x25519 = Curve25519.KeyAgreement.PrivateKey()
        let mlkem: MLKEM768.PrivateKey

        init() throws {
            mlkem = try MLKEM768.PrivateKey()
        }

        /// Ma demande : mes deux clés publiques d'un instant.
        func request() throws -> Data {
            try JSONEncoder().encode(Request(
                x25519: x25519.publicKey.rawRepresentation.base64EncodedString(),
                mlkem: mlkem.publicKey.rawRepresentation.base64EncodedString()
            ))
        }

        /// Ouvre la réponse de l'artiste : la clé du direct, si sa signature est bien la sienne et qu'elle m'est destinée.
        func open(_ payload: Data, streamID: String, me: String, signingKey: String) throws -> Data {
            guard let answer = try? JSONDecoder().decode(Answer.self, from: payload),
                  let ephemeral = Data(base64Encoded: answer.x25519), ephemeral.count == 32,
                  let ciphertext = Data(base64Encoded: answer.ciphertext),
                  let sealed = Data(base64Encoded: answer.sealed),
                  let signature = Data(base64Encoded: answer.signature),
                  let artistKey = Data(base64Encoded: signingKey) else { throw Failure.invalidMessage }
            let signed = LiveCrypto.transcript(
                streamID: streamID, viewer: me, theirX: x25519.publicKey.rawRepresentation,
                theirKEM: mlkem.publicKey.rawRepresentation, ephemeral: ephemeral, ciphertext: ciphertext, sealed: sealed
            )
            let artist = try MLDSA65.PublicKey(rawRepresentation: artistKey)
            guard artist.isValidSignature(signature, for: signed, context: LiveCrypto.context) else {
                throw Failure.invalidSignature
            }
            let sharedKEM = try mlkem.decapsulate(ciphertext)
            let sharedX = try x25519.sharedSecretFromKeyAgreement(with: Curve25519.KeyAgreement.PublicKey(rawRepresentation: ephemeral))
            let wrapping = try LiveCrypto.wrappingKey(sharedX: sharedX, sharedKEM: sharedKEM, streamID: streamID)
            return try AES.GCM.open(AES.GCM.SealedBox(combined: sealed), using: wrapping)
        }
    }

    // MARK: - Commun

    private struct Request: Codable {
        let x25519: String
        let mlkem: String
    }

    private struct Answer: Codable {
        let x25519: String
        let ciphertext: String
        let sealed: String
        let signature: String
    }

    /// `ikm = ss_x || ss_kem`, `salt` = les 16 octets de l'identifiant du direct.
    private static func wrappingKey(sharedX: SharedSecret, sharedKEM: SymmetricKey, streamID: String) throws -> SymmetricKey {
        guard let uuid = UUID(uuidString: streamID) else { throw Failure.invalidMessage }
        let salt = withUnsafeBytes(of: uuid.uuid) { Data($0) }
        var material = Data()
        sharedX.withUnsafeBytes { material.append(contentsOf: $0) }
        sharedKEM.withUnsafeBytes { material.append(contentsOf: $0) }
        return HKDF<SHA256>.deriveKey(
            inputKeyMaterial: SymmetricKey(data: material), salt: salt, info: Data("DINIZ direct v1 cle".utf8),
            outputByteCount: 32
        )
    }

    /// Ce que signe l'artiste : chaque élément précédé de sa longueur, pour qu'aucun ne déborde sur le suivant.
    private static func transcript(
        streamID: String, viewer: String, theirX: Data, theirKEM: Data, ephemeral: Data, ciphertext: Data, sealed: Data
    ) -> Data {
        var out = Data()
        for part in [Data(streamID.utf8), Data(viewer.utf8), theirX, theirKEM, ephemeral, ciphertext, sealed] {
            withUnsafeBytes(of: UInt32(part.count).bigEndian) { out.append(contentsOf: $0) }
            out.append(part)
        }
        return out
    }
}
