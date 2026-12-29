package app.diniz.core.calls

import java.nio.ByteBuffer
import java.security.SecureRandom
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import org.bouncycastle.crypto.agreement.X25519Agreement
import org.bouncycastle.crypto.digests.SHA256Digest
import org.bouncycastle.crypto.generators.HKDFBytesGenerator
import org.bouncycastle.crypto.generators.MLKEMKeyPairGenerator
import org.bouncycastle.crypto.kems.MLKEMExtractor
import org.bouncycastle.crypto.kems.MLKEMGenerator
import org.bouncycastle.crypto.params.HKDFParameters
import org.bouncycastle.crypto.params.MLKEMKeyGenerationParameters
import org.bouncycastle.crypto.params.MLKEMParameters
import org.bouncycastle.crypto.params.MLKEMPrivateKeyParameters
import org.bouncycastle.crypto.params.MLKEMPublicKeyParameters
import org.bouncycastle.crypto.params.X25519PrivateKeyParameters
import org.bouncycastle.crypto.params.X25519PublicKeyParameters

/**
 * Le chiffrement de bout en bout d'un appel, octet pour octet celui du protocole commun (iPhone, Android) :
 * X25519 + ML-KEM-768 (FIPS 203), puis HKDF-SHA256 pour la clé AES-256-GCM et le code de sécurité.
 *
 * L'appelant crée ses deux paires ([CallerKeys]) ; l'appelé encapsule vers sa clé ML-KEM et répond ([accept]) ;
 * l'appelant décapsule ([CallerKeys.finish]). Les deux tiennent alors la même [VoiceSecret].
 */
internal object VoiceCrypto {
    const val X25519_SIZE = 32
    const val MLKEM_PUBLIC_SIZE = 1184
    const val MLKEM_CIPHERTEXT_SIZE = 1088
    const val NONCE_SIZE = 12
    const val TAG_SIZE = 16

    private val KEY_INFO = "DINIZ appel v1 cle".toByteArray(Charsets.UTF_8) // i18n: info HKDF du protocole
    private val CODE_INFO = "DINIZ appel v1 code".toByteArray(Charsets.UTF_8) // i18n: info HKDF du protocole
    private val random = SecureRandom()

    /** Les deux paires de l'appelant ; seules les clés publiques partent (`x25519`, `mlkem`). */
    class CallerKeys internal constructor(
        private val x25519: X25519PrivateKeyParameters,
        private val mlkem: MLKEMPrivateKeyParameters,
    ) {
        val x25519Public: ByteArray = x25519.generatePublicKey().encoded
        val mlkemPublic: ByteArray = mlkem.getPublicKeyParameters().encoded

        /** À `call_accepted` : décapsuler `kem_ct`, puis l'échange X25519 avec la clé de l'appelé. */
        fun finish(calleeX25519: ByteArray, kemCiphertext: ByteArray, callId: String): VoiceSecret {
            require(calleeX25519.size == X25519_SIZE) { "x25519" } // i18n: message technique
            require(kemCiphertext.size == MLKEM_CIPHERTEXT_SIZE) { "kem_ct" } // i18n: message technique
            val ssKem = MLKEMExtractor(mlkem).extractSecret(kemCiphertext)
            val ssX = agree(x25519, calleeX25519)
            return derive(ssX, ssKem, callId)
        }
    }

    /** Ce que l'appelé renvoie dans `accept`, et la clé qu'il en tire. */
    class Accepted(val x25519Public: ByteArray, val kemCiphertext: ByteArray, val secret: VoiceSecret)

    fun callerKeys(): CallerKeys {
        val generator = MLKEMKeyPairGenerator().apply { init(MLKEMKeyGenerationParameters(random, MLKEMParameters.ml_kem_768)) }
        val mlkem = generator.generateKeyPair().private as MLKEMPrivateKeyParameters
        return CallerKeys(X25519PrivateKeyParameters(random), mlkem)
    }

    /** Les paires de l'appelant à partir de graines fixes : seulement pour les vecteurs de test. */
    internal fun callerKeys(x25519Private: ByteArray, mlkemSeed: ByteArray): CallerKeys =
        CallerKeys(X25519PrivateKeyParameters(x25519Private), MLKEMPrivateKeyParameters(MLKEMParameters.ml_kem_768, mlkemSeed))

    /** L'appelé : sa paire X25519, l'encapsulation vers la clé ML-KEM de l'appelant, la clé de l'appel. */
    fun accept(callerX25519: ByteArray, callerMlkem: ByteArray, callId: String): Accepted =
        accept(X25519PrivateKeyParameters(random), callerX25519, callerMlkem, callId, encapsulationRandom = null)

    /** [encapsulationRandom] (32 octets) fixe l'encapsulation : seulement pour les vecteurs de test. */
    internal fun accept(
        own: X25519PrivateKeyParameters,
        callerX25519: ByteArray,
        callerMlkem: ByteArray,
        callId: String,
        encapsulationRandom: ByteArray?,
    ): Accepted {
        require(callerX25519.size == X25519_SIZE) { "x25519" } // i18n: message technique
        require(callerMlkem.size == MLKEM_PUBLIC_SIZE) { "mlkem" } // i18n: message technique
        val publicKey = MLKEMPublicKeyParameters(MLKEMParameters.ml_kem_768, callerMlkem)
        val encapsulated = if (encapsulationRandom == null) MLKEMGenerator(random).generateEncapsulated(publicKey)
        else MLKEMGenerator.internalGenerateEncapsulated(publicKey, encapsulationRandom)
        val ssX = agree(own, callerX25519)
        return Accepted(own.generatePublicKey().encoded, encapsulated.encapsulation, derive(ssX, encapsulated.secret, callId))
    }

    /** La clé et le code : HKDF-SHA256(ss_x || ss_kem, sel = les 16 octets de call_id). */
    fun derive(ssX: ByteArray, ssKem: ByteArray, callId: String): VoiceSecret {
        val ikm = ssX + ssKem
        val salt = uuidBytes(callId)
        val key = hkdf(ikm, salt, KEY_INFO, 32)
        val code = ByteBuffer.wrap(hkdf(ikm, salt, CODE_INFO, 4)).int.toLong() and 0xFFFF_FFFFL
        val digits = "%06d".format(code % 1_000_000L)
        return VoiceSecret(key, digits.substring(0, 3) + " " + digits.substring(3))
    }

    /** `nonce(12) || chiffré || tag(16)`, sans données associées. */
    fun seal(key: ByteArray, plaintext: ByteArray): ByteArray = seal(key, plaintext, ByteArray(NONCE_SIZE).also(random::nextBytes))

    internal fun seal(key: ByteArray, plaintext: ByteArray, nonce: ByteArray): ByteArray {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_SIZE * 8, nonce)) // i18n: nom d'algorithme
        return nonce + cipher.doFinal(plaintext)
    }

    /** L'inverse de [seal] ; une charge altérée ou d'une autre clé échoue (exception). */
    fun open(key: ByteArray, payload: ByteArray): ByteArray {
        require(payload.size >= NONCE_SIZE + TAG_SIZE) { "payload" } // i18n: message technique
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_SIZE * 8, payload, 0, NONCE_SIZE)) // i18n: nom d'algorithme
        return cipher.doFinal(payload, NONCE_SIZE, payload.size - NONCE_SIZE)
    }

    /** Les 16 octets d'un UUID, dans l'ordre de son écriture (gros-boutiste, comme `uuid` en Swift). */
    fun uuidBytes(callId: String): ByteArray {
        val uuid = UUID.fromString(callId)
        return ByteBuffer.allocate(16).putLong(uuid.mostSignificantBits).putLong(uuid.leastSignificantBits).array()
    }

    private fun agree(own: X25519PrivateKeyParameters, other: ByteArray): ByteArray {
        val agreement = X25519Agreement().apply { init(own) }
        return ByteArray(agreement.agreementSize).also { agreement.calculateAgreement(X25519PublicKeyParameters(other, 0), it, 0) }
    }

    private fun hkdf(ikm: ByteArray, salt: ByteArray, info: ByteArray, length: Int): ByteArray {
        val generator = HKDFBytesGenerator(SHA256Digest()).apply { init(HKDFParameters(ikm, salt, info)) }
        return ByteArray(length).also { generator.generateBytes(it, 0, length) }
    }
}

/** La clé AES-256 d'un appel et son code de sécurité (« 482 913 »). */
internal class VoiceSecret(val key: ByteArray, val code: String)
