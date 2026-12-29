package app.diniz.feature.live

import java.nio.ByteBuffer
import java.security.SecureRandom
import java.util.Base64
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import org.bouncycastle.crypto.agreement.X25519Agreement
import org.bouncycastle.crypto.digests.SHA256Digest
import org.bouncycastle.crypto.generators.HKDFBytesGenerator
import org.bouncycastle.crypto.kems.MLKEMExtractor
import org.bouncycastle.crypto.kems.MLKEMGenerator
import org.bouncycastle.crypto.params.HKDFParameters
import org.bouncycastle.crypto.params.MLDSAParameters
import org.bouncycastle.crypto.params.MLDSAPrivateKeyParameters
import org.bouncycastle.crypto.params.MLDSAPublicKeyParameters
import org.bouncycastle.crypto.params.MLKEMParameters
import org.bouncycastle.crypto.params.MLKEMPrivateKeyParameters
import org.bouncycastle.crypto.params.MLKEMPublicKeyParameters
import org.bouncycastle.crypto.params.ParametersWithContext
import org.bouncycastle.crypto.params.ParametersWithRandom
import org.bouncycastle.crypto.params.X25519PrivateKeyParameters
import org.bouncycastle.crypto.params.X25519PublicKeyParameters
import org.bouncycastle.crypto.signers.MLDSASigner

/**
 * Le chiffrement de bout en bout d'un direct, octet pour octet celui de l'iPhone (LiveCrypto.swift). LiveKit chiffre
 * chaque image (AES-256-GCM) avec la clé du direct, tirée au hasard par le téléphone de l'artiste ; le serveur vidéo ne
 * relaie que des images illisibles.
 *
 * La clé du direct est remise à chaque personne qui regarde, par le canal de données de la salle :
 * 1. elle envoie ses clés publiques d'un instant, X25519 et ML-KEM-768 ([REQUEST_TOPIC]) ;
 * 2. l'artiste répond par un échange hybride (X25519 + encapsulation ML-KEM-768, puis HKDF-SHA256), la clé du direct
 *    scellée en AES-256-GCM, le tout signé par sa clé ML-DSA-65 ([KEY_TOPIC], à elle seule) ;
 * 3. elle vérifie la signature avec la clé publique ML-DSA-65 annoncée par DINIZ au lancement du direct, puis ouvre la
 *    clé du direct. Une réponse détournée ou rejouée pour quelqu'un d'autre ne se vérifie pas.
 *
 * Les messages (JSON, champs en base64) sont lus et écrits par [LiveMessages] ; ici, seulement des octets.
 */
internal object LiveCrypto {
    const val REQUEST_TOPIC = "diniz.direct.cle.demande" // i18n: sujet du canal de données
    const val KEY_TOPIC = "diniz.direct.cle" // i18n: sujet du canal de données
    const val X25519_SIZE = 32
    const val MLKEM_PUBLIC_SIZE = 1184
    const val MLKEM_CIPHERTEXT_SIZE = 1088
    const val MLDSA_PUBLIC_SIZE = 1952
    const val ROOM_KEY_SIZE = 32
    private const val NONCE_SIZE = 12
    private const val TAG_SIZE = 16

    private val CONTEXT = "DINIZ direct v1".toByteArray(Charsets.UTF_8) // i18n: contexte de signature du protocole
    private val KEY_INFO = "DINIZ direct v1 cle".toByteArray(Charsets.UTF_8) // i18n: info HKDF du protocole
    private val random = SecureRandom()

    /** Une réponse ou une demande illisible, ou une signature qui n'est pas celle de l'artiste. */
    class Failure(message: String) : Exception(message)

    // ─── L'artiste ───

    /** Ce que l'artiste renvoie à une personne : sa clé X25519 d'un instant, l'encapsulation, la clé scellée, la signature. */
    class Answer(val x25519: ByteArray, val ciphertext: ByteArray, val sealed: ByteArray, val signature: ByteArray)

    class Host internal constructor(private val signer: MLDSAPrivateKeyParameters, val roomKey: ByteArray) {
        /** Ma clé publique ML-DSA-65 (base64), annoncée par DINIZ à ceux qui regardent. */
        val signingKey: String get() = Base64.getEncoder().encodeToString(signer.getPublicKeyParameters().encoded)

        /** La réponse à une demande : la clé du direct, pour cette personne seulement, signée. */
        fun answer(theirX: ByteArray, theirKem: ByteArray, streamId: String, viewer: String): Answer =
            answer(theirX, theirKem, streamId, viewer, X25519PrivateKeyParameters(random), encapsulationRandom = null, nonce = null, signing = random)

        /**
         * [encapsulationRandom] (32 octets), [nonce] (12 octets) et [signing] `null` fixent la réponse : seulement pour
         * les vecteurs de test (la signature est alors la variante déterministe de FIPS 204).
         */
        internal fun answer(
            theirX: ByteArray,
            theirKem: ByteArray,
            streamId: String,
            viewer: String,
            mine: X25519PrivateKeyParameters,
            encapsulationRandom: ByteArray?,
            nonce: ByteArray?,
            signing: SecureRandom?,
        ): Answer {
            if (theirX.size != X25519_SIZE || theirKem.size != MLKEM_PUBLIC_SIZE) throw Failure("demande") // i18n: message technique
            val publicKey = MLKEMPublicKeyParameters(MLKEMParameters.ml_kem_768, theirKem)
            val encapsulated = if (encapsulationRandom == null) MLKEMGenerator(random).generateEncapsulated(publicKey)
            else MLKEMGenerator.internalGenerateEncapsulated(publicKey, encapsulationRandom)
            val sharedX = agree(mine, theirX)
            val wrapping = wrappingKey(sharedX, encapsulated.secret, streamId)
            val sealed = seal(wrapping, roomKey, nonce ?: ByteArray(NONCE_SIZE).also(random::nextBytes))
            val ephemeral = mine.generatePublicKey().encoded
            val signed = transcript(streamId, viewer, theirX, theirKem, ephemeral, encapsulated.encapsulation, sealed)
            return Answer(ephemeral, encapsulated.encapsulation, sealed, sign(signer, signed, signing))
        }
    }

    fun host(): Host = Host(MLDSAPrivateKeyParameters(MLDSAParameters.ml_dsa_65, ByteArray(32).also(random::nextBytes)), ByteArray(ROOM_KEY_SIZE).also(random::nextBytes))

    /** L'artiste à partir d'une graine ML-DSA-65 (32 octets) et d'une clé de direct fixes : seulement pour les vecteurs de test. */
    internal fun host(signingSeed: ByteArray, roomKey: ByteArray): Host = Host(MLDSAPrivateKeyParameters(MLDSAParameters.ml_dsa_65, signingSeed), roomKey)

    // ─── Ceux qui regardent ───

    class Viewer internal constructor(private val x25519: X25519PrivateKeyParameters, private val mlkem: MLKEMPrivateKeyParameters) {
        val x25519Public: ByteArray = x25519.generatePublicKey().encoded
        val mlkemPublic: ByteArray = mlkem.getPublicKeyParameters().encoded

        /** Ouvre la réponse de l'artiste : la clé du direct, si sa signature est bien la sienne et qu'elle m'est destinée. */
        fun open(answer: Answer, streamId: String, me: String, signingKey: String): ByteArray {
            if (answer.x25519.size != X25519_SIZE) throw Failure("x25519") // i18n: message technique
            val artistKey = runCatching { Base64.getDecoder().decode(signingKey) }.getOrNull()
            if (artistKey == null || artistKey.size != MLDSA_PUBLIC_SIZE) throw Failure("signing_key") // i18n: message technique
            val signed = transcript(streamId, me, x25519Public, mlkemPublic, answer.x25519, answer.ciphertext, answer.sealed)
            if (!verify(artistKey, signed, answer.signature)) throw Failure("signature") // i18n: message technique
            if (answer.ciphertext.size != MLKEM_CIPHERTEXT_SIZE) throw Failure("ciphertext") // i18n: message technique
            val sharedKem = MLKEMExtractor(mlkem).extractSecret(answer.ciphertext)
            val sharedX = agree(x25519, answer.x25519)
            return open(wrappingKey(sharedX, sharedKem, streamId), answer.sealed)
        }
    }

    fun viewer(): Viewer {
        val seed = ByteArray(64).also(random::nextBytes)
        return Viewer(X25519PrivateKeyParameters(random), MLKEMPrivateKeyParameters(MLKEMParameters.ml_kem_768, seed))
    }

    /** Celui qui regarde, à partir de graines fixes : seulement pour les vecteurs de test. */
    internal fun viewer(x25519Private: ByteArray, mlkemSeed: ByteArray): Viewer =
        Viewer(X25519PrivateKeyParameters(x25519Private), MLKEMPrivateKeyParameters(MLKEMParameters.ml_kem_768, mlkemSeed))

    // ─── Commun ───

    /** `ikm = ss_x || ss_kem`, `salt` = les 16 octets de l'identifiant du direct, `info` = « DINIZ direct v1 cle ». */
    fun wrappingKey(sharedX: ByteArray, sharedKem: ByteArray, streamId: String): ByteArray {
        val salt = uuidBytes(streamId)
        val generator = HKDFBytesGenerator(SHA256Digest()).apply { init(HKDFParameters(sharedX + sharedKem, salt, KEY_INFO)) }
        return ByteArray(32).also { generator.generateBytes(it, 0, it.size) }
    }

    /**
     * Ce que signe l'artiste : l'identifiant du direct, l'identité LiveKit de la personne, ses deux clés publiques, ma clé
     * d'un instant, l'encapsulation et la clé scellée, chacun précédé de sa longueur (u32 gros-boutiste), pour qu'aucun
     * ne déborde sur le suivant.
     */
    fun transcript(
        streamId: String,
        viewer: String,
        theirX: ByteArray,
        theirKem: ByteArray,
        ephemeral: ByteArray,
        ciphertext: ByteArray,
        sealed: ByteArray,
    ): ByteArray {
        val parts = listOf(streamId.toByteArray(Charsets.UTF_8), viewer.toByteArray(Charsets.UTF_8), theirX, theirKem, ephemeral, ciphertext, sealed)
        val out = ByteBuffer.allocate(parts.sumOf { 4 + it.size })
        parts.forEach { out.putInt(it.size).put(it) }
        return out.array()
    }

    /** Les 16 octets d'un UUID, dans l'ordre de son écriture (gros-boutiste, comme `uuid.uuid` en Swift). */
    fun uuidBytes(streamId: String): ByteArray {
        val uuid = runCatching { UUID.fromString(streamId) }.getOrElse { throw Failure("stream_id") } // i18n: message technique
        return ByteBuffer.allocate(16).putLong(uuid.mostSignificantBits).putLong(uuid.leastSignificantBits).array()
    }

    /** `nonce(12) || chiffré || tag(16)`, comme `AES.GCM.SealedBox.combined`. */
    internal fun seal(key: ByteArray, plaintext: ByteArray, nonce: ByteArray): ByteArray {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding") // i18n: nom d'algorithme
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_SIZE * 8, nonce)) // i18n: nom d'algorithme
        return nonce + cipher.doFinal(plaintext)
    }

    internal fun open(key: ByteArray, payload: ByteArray): ByteArray {
        if (payload.size < NONCE_SIZE + TAG_SIZE) throw Failure("sealed") // i18n: message technique
        val cipher = Cipher.getInstance("AES/GCM/NoPadding") // i18n: nom d'algorithme
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_SIZE * 8, payload, 0, NONCE_SIZE)) // i18n: nom d'algorithme
        return cipher.doFinal(payload, NONCE_SIZE, payload.size - NONCE_SIZE)
    }

    /** ML-DSA-65 « pure », contexte « DINIZ direct v1 » (comme `signature(for:context:)` de CryptoKit). */
    private fun sign(key: MLDSAPrivateKeyParameters, message: ByteArray, signing: SecureRandom?): ByteArray {
        val inner = if (signing == null) key else ParametersWithRandom(key, signing)
        val signer = MLDSASigner().apply { init(true, ParametersWithContext(inner, CONTEXT)) }
        signer.update(message, 0, message.size)
        return signer.generateSignature()
    }

    internal fun verify(publicKey: ByteArray, message: ByteArray, signature: ByteArray): Boolean = runCatching {
        val key = MLDSAPublicKeyParameters(MLDSAParameters.ml_dsa_65, publicKey)
        val signer = MLDSASigner().apply { init(false, ParametersWithContext(key, CONTEXT)) }
        signer.update(message, 0, message.size)
        signer.verifySignature(signature)
    }.getOrDefault(false)

    private fun agree(own: X25519PrivateKeyParameters, other: ByteArray): ByteArray {
        val agreement = X25519Agreement().apply { init(own) }
        return ByteArray(agreement.agreementSize).also { agreement.calculateAgreement(X25519PublicKeyParameters(other, 0), it, 0) }
    }
}
