package app.diniz.core.calls

import java.security.MessageDigest
import java.util.Base64
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.bouncycastle.crypto.params.X25519PrivateKeyParameters

/**
 * Le chiffrement des appels face au protocole commun : les mêmes vecteurs sont écrits à la fin du protocole
 * (« Vecteurs de test ») pour l'iPhone. Les valeurs attendues ont été calculées à part (Python : hmac de la
 * bibliothèque standard, `cryptography` pour X25519, ML-KEM-768 et AES-GCM), pas par ce code.
 */
class VoiceCryptoTest {
    private val callId = "6f1c2a9e-3b4d-4e5f-8a7b-9c0d1e2f3a4b"

    @Test
    fun allerRetourAppelantAppele() {
        val caller = VoiceCrypto.callerKeys()
        val accepted = VoiceCrypto.accept(caller.x25519Public, caller.mlkemPublic, callId)
        val secret = caller.finish(accepted.x25519Public, accepted.kemCiphertext, callId)
        assertContentEquals(accepted.secret.key, secret.key)
        assertEquals(accepted.secret.code, secret.code)

        val message = """{"kind":"offer","sdp":"v=0"}""".toByteArray()
        val payload = VoiceCrypto.seal(secret.key, message)
        assertContentEquals(message, VoiceCrypto.open(accepted.secret.key, payload))
    }

    @Test
    fun taillesDesEncodages() {
        val caller = VoiceCrypto.callerKeys()
        assertEquals(32, caller.x25519Public.size)
        assertEquals(1184, caller.mlkemPublic.size)
        val accepted = VoiceCrypto.accept(caller.x25519Public, caller.mlkemPublic, callId)
        assertEquals(32, accepted.x25519Public.size)
        assertEquals(1088, accepted.kemCiphertext.size)
        assertEquals(32, accepted.secret.key.size)
        // nonce (12) + chiffré (taille du clair) + tag (16)
        assertEquals(12 + 5 + 16, VoiceCrypto.seal(accepted.secret.key, ByteArray(5)).size)
    }

    @Test
    fun codeDeSecuriteSurSixChiffres() {
        repeat(20) {
            val code = VoiceCrypto.derive(random(32), random(32), callId).code
            assertTrue(Regex("""\d{3} \d{3}""").matches(code), code)
        }
    }

    @Test
    fun saltEstLeUuidEnOctets() {
        assertEquals("6f1c2a9e3b4d4e5f8a7b9c0d1e2f3a4b", hex(VoiceCrypto.uuidBytes(callId)))
        assertEquals("6f1c2a9e3b4d4e5f8a7b9c0d1e2f3a4b", hex(VoiceCrypto.uuidBytes(callId.uppercase())))
    }

    /** Vecteur 1 : ss_x, ss_kem et call_id fixes → la même clé, le même code, le même chiffré. */
    @Test
    fun vecteurFixeDeDerivation() {
        val ssX = unhex("0102030405060708090a0b0c0d0e0f101112131415161718191a1b1c1d1e1f20")
        val ssKem = unhex("2122232425262728292a2b2c2d2e2f303132333435363738393a3b3c3d3e3f40")
        val secret = VoiceCrypto.derive(ssX, ssKem, callId)
        assertEquals("ae47e40890a412b4e9aa71141f5114abae0ad8f0582466489c45c67226f49023", hex(secret.key))
        assertEquals("262 047", secret.code)
        val again = VoiceCrypto.derive(ssX, ssKem, callId)
        assertContentEquals(secret.key, again.key)
        assertEquals(secret.code, again.code)

        val payload = VoiceCrypto.seal(secret.key, """{"kind":"answer","sdp":"v=0"}""".toByteArray(), ByteArray(12) { it.toByte() })
        assertEquals("AAECAwQFBgcICQoL8Q4TRoC18BIo3TiN/DK29ij9WipPJ0Dl/0iCfErEVmGLHjelmbD6rYM5UHs3", Base64.getEncoder().encodeToString(payload))
        assertEquals("""{"kind":"answer","sdp":"v=0"}""", String(VoiceCrypto.open(secret.key, payload)))
    }

    /** Vecteur 2 : la chaîne entière, X25519 de la RFC 7748 et ML-KEM-768 tiré d'une graine. */
    @Test
    fun vecteurFixeDeLaChaineEntiere() {
        val caller = VoiceCrypto.callerKeys(
            x25519Private = unhex("77076d0a7318a57d3c16c17251b26645df4c2f87ebc0992ab177fba51db92c2a"),
            mlkemSeed = ByteArray(64) { it.toByte() },
        )
        assertEquals("8520f0098930a754748b7ddcb43ef75a0dbf3a0d26381af4eba4a98eaa9b4e6a", hex(caller.x25519Public))
        assertEquals("0b7934c83125c788995e2ba6bd761e33046b3e40571be53e023309a29f398cc9", sha256(caller.mlkemPublic))

        val callee = X25519PrivateKeyParameters(unhex("5dab087e624a8a4b79e17f8b83800ee66f3bb1292618b6fd1c2f8b27ff88e0eb"))
        val accepted = VoiceCrypto.accept(
            callee, caller.x25519Public, caller.mlkemPublic, callId,
            encapsulationRandom = ByteArray(32) { (0x80 + it).toByte() },
        )
        assertEquals("de9edb7d7b7dc1b4d35b61c2ece435373f8343c85b78674dadfc7e146f882b4f", hex(accepted.x25519Public))
        assertEquals(EXPECTED_KEM_CT_SHA256, sha256(accepted.kemCiphertext))
        val secret = caller.finish(accepted.x25519Public, accepted.kemCiphertext, callId)
        assertEquals(EXPECTED_KEY, hex(secret.key))
        assertEquals(EXPECTED_CODE, secret.code)
        assertContentEquals(accepted.secret.key, secret.key)
    }

    @Test
    fun chargeAltereeOuAutreCleRefusee() {
        val key = random(32)
        val payload = VoiceCrypto.seal(key, "candidat".toByteArray())
        val altered = payload.copyOf().also { it[it.size - 1] = (it[it.size - 1].toInt() xor 1).toByte() }
        assertFailsWith<Exception> { VoiceCrypto.open(key, altered) }
        assertFailsWith<Exception> { VoiceCrypto.open(random(32), payload) }
        // Le nonce est tiré à chaque message : deux chiffrés d'un même texte diffèrent.
        assertFalse(payload.contentEquals(VoiceCrypto.seal(key, "candidat".toByteArray())))
    }

    private companion object {
        const val EXPECTED_KEM_CT_SHA256 = "1f16e217ad23771f7f72522c602dcf10cd1e2eea2648e72d29c1255a3949c33e"
        const val EXPECTED_KEY = "299dc22aed2874eff59667ee4136b5b24330c32de76fde5bbd5ea2ad0ab04ca2"
        const val EXPECTED_CODE = "987 812"

        fun random(size: Int) = ByteArray(size).also { java.security.SecureRandom().nextBytes(it) }
        fun hex(bytes: ByteArray) = bytes.joinToString("") { "%02x".format(it) }
        fun unhex(text: String) = ByteArray(text.length / 2) { text.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
        fun sha256(bytes: ByteArray) = hex(MessageDigest.getInstance("SHA-256").digest(bytes))
    }
}
