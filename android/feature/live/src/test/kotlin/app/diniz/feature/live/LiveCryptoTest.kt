package app.diniz.feature.live

import java.security.MessageDigest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.bouncycastle.crypto.params.X25519PrivateKeyParameters

/**
 * La clé du direct face à LiveCrypto.swift. Vecteurs communs avec l'iPhone (valeurs fixes) ; les valeurs attendues ont
 * été calculées à part, en Python (`hmac` et `hashlib` de la bibliothèque standard, `cryptography` 50 pour X25519,
 * ML-KEM-768, ML-DSA-65 et AES-GCM), pas par ce code :
 *
 * - direct `3f2a1b4c-5d6e-4f70-8a9b-0c1d2e3f4a5b`, personne qui regarde (identité LiveKit)
 *   `b9c8d7e6-f5a4-4b3c-9d2e-1f0a9b8c7d6e` ;
 * - X25519 de la RFC 7748 (§ 6.1) : Alice pour la personne qui regarde, Bob pour la clé d'un instant de l'artiste ;
 * - ML-KEM-768 de la personne tiré de la graine 00‥3f (64 octets), encapsulation de graine 80‥9f ;
 * - ML-DSA-65 de l'artiste tiré de la graine 00‥1f (32 octets), signature déterministe (FIPS 204, rnd = 0), contexte
 *   « DINIZ direct v1 » ; clé du direct 40‥5f, nonce AES-GCM 00‥0b.
 *
 * Sur l'iPhone, le même vecteur se vérifie avec CryptoKit : `HKDF<SHA256>` sur ss_x ‖ ss_kem donne [WRAP], la clé du
 * direct scellée avec le nonce fixe donne [SEALED], et `MLDSA65.PublicKey` (graine 00‥1f) accepte la signature.
 */
class LiveCryptoTest {
    private val streamId = "3f2a1b4c-5d6e-4f70-8a9b-0c1d2e3f4a5b"
    private val viewerId = "b9c8d7e6-f5a4-4b3c-9d2e-1f0a9b8c7d6e"

    @Test
    fun selEstLUuidEnOctets() {
        assertEquals("3f2a1b4c5d6e4f708a9b0c1d2e3f4a5b", hex(LiveCrypto.uuidBytes(streamId)))
        assertEquals("3f2a1b4c5d6e4f708a9b0c1d2e3f4a5b", hex(LiveCrypto.uuidBytes(streamId.uppercase())))
        assertFailsWith<LiveCrypto.Failure> { LiveCrypto.uuidBytes("pas-un-uuid") }
    }

    /** Vecteur 1 : ss_x = 01‥20, ss_kem = 21‥40 → HKDF-SHA256(sel = l'UUID, info = « DINIZ direct v1 cle »). */
    @Test
    fun vecteurFixeDeDerivation() {
        val key = LiveCrypto.wrappingKey(ByteArray(32) { (it + 1).toByte() }, ByteArray(32) { (it + 33).toByte() }, streamId)
        assertEquals("c115bc2e92022e943d89593c10e9dc72ace75c82324778633696a17664337038", hex(key))
    }

    /** Vecteur 2 : la transcription, chaque élément précédé de sa longueur en u32 gros-boutiste (vides compris). */
    @Test
    fun formatDeLaTranscription() {
        val signed = LiveCrypto.transcript(
            streamId, "viewer", byteArrayOf(1, 2), ByteArray(0), byteArrayOf(0xff.toByte()), "abc".toByteArray(), "z".toByteArray(),
        )
        assertEquals(
            "00000024" + hex(streamId.toByteArray()) + "00000006" + hex("viewer".toByteArray()) + "000000020102" + "00000000" +
                "00000001ff" + "00000003616263" + "000000017a",
            hex(signed),
        )
        assertEquals(
            "0000002433663261316234632d356436652d346637302d386139622d306331643265336634613562000000067669657765720000000201020000000000000001ff00000003616263000000017a",
            hex(signed),
        )
        // Une identité de 300 octets : sa longueur sur quatre octets (00 00 01 2c), jamais sur un seul.
        val long = LiveCrypto.transcript(streamId, "é".repeat(150), ByteArray(0), ByteArray(0), ByteArray(0), ByteArray(0), ByteArray(0))
        assertEquals("0000012c", hex(long.copyOfRange(40, 44)))
    }

    /** Vecteur 3 : la chaîne entière, de la demande à la clé du direct ouverte. */
    @Test
    fun vecteurFixeDeLaChaineEntiere() {
        val viewer = LiveCrypto.viewer(unhex(ALICE), ByteArray(64) { it.toByte() })
        assertEquals("8520f0098930a754748b7ddcb43ef75a0dbf3a0d26381af4eba4a98eaa9b4e6a", hex(viewer.x25519Public))
        assertEquals("0b7934c83125c788995e2ba6bd761e33046b3e40571be53e023309a29f398cc9", sha256(viewer.mlkemPublic))
        val host = LiveCrypto.host(ByteArray(32) { it.toByte() }, ROOM_KEY)
        assertEquals(LiveCrypto.MLDSA_PUBLIC_SIZE, java.util.Base64.getDecoder().decode(host.signingKey).size)
        assertEquals("d666806e11cee19a7c989f7445f90dd419cf4d2d51db8c0fdb4c0f0a542238c9", sha256(java.util.Base64.getDecoder().decode(host.signingKey)))

        val answer = fixedAnswer(host, viewer)
        assertEquals("de9edb7d7b7dc1b4d35b61c2ece435373f8343c85b78674dadfc7e146f882b4f", hex(answer.x25519))
        assertEquals("1f16e217ad23771f7f72522c602dcf10cd1e2eea2648e72d29c1255a3949c33e", sha256(answer.ciphertext))
        assertEquals(SEALED, hex(answer.sealed))
        // La clé scellée s'ouvre avec la clé d'emballage calculée à part (ss_x et ss_kem du vecteur).
        assertContentEquals(ROOM_KEY, LiveCrypto.open(unhex(WRAP), answer.sealed))
        val signed = LiveCrypto.transcript(streamId, viewerId, viewer.x25519Public, viewer.mlkemPublic, answer.x25519, answer.ciphertext, answer.sealed)
        assertEquals(2496, signed.size)
        assertEquals("e58756bbf9d7fd0d50e53e773c1a0171a04fa46b79d1699915aff4950af50775", sha256(signed))
        assertEquals(3309, answer.signature.size)
        assertEquals("2d29a5553eb83003f311cbd7474af8d9688cb282d574a03c05c45e572ae90fcf", sha256(answer.signature))

        assertContentEquals(ROOM_KEY, viewer.open(answer, streamId, viewerId, host.signingKey))
    }

    @Test
    fun reponseDetourneeOuAltereeRefusee() {
        val viewer = LiveCrypto.viewer(unhex(ALICE), ByteArray(64) { it.toByte() })
        val host = LiveCrypto.host(ByteArray(32) { it.toByte() }, ROOM_KEY)
        val answer = fixedAnswer(host, viewer)
        // Pour quelqu'un d'autre, dans un autre direct, ou signée par un autre artiste : la signature ne se vérifie pas.
        assertFailsWith<LiveCrypto.Failure> { viewer.open(answer, streamId, "quelqu-un-d-autre", host.signingKey) }
        assertFailsWith<LiveCrypto.Failure> { viewer.open(answer, "0f2a1b4c-5d6e-4f70-8a9b-0c1d2e3f4a5b", viewerId, host.signingKey) }
        assertFailsWith<LiveCrypto.Failure> { viewer.open(answer, streamId, viewerId, LiveCrypto.host().signingKey) }
        val altered = LiveCrypto.Answer(answer.x25519, answer.ciphertext, answer.sealed.copyOf().also { it[20] = (it[20].toInt() xor 1).toByte() }, answer.signature)
        assertFailsWith<LiveCrypto.Failure> { viewer.open(altered, streamId, viewerId, host.signingKey) }
        // Le contexte de signature fait partie du protocole : une signature sans lui ne passe pas.
        assertFalse(LiveCrypto.verify(java.util.Base64.getDecoder().decode(host.signingKey), "autre".toByteArray(), answer.signature))
    }

    @Test
    fun allerRetourAuHasard() {
        val host = LiveCrypto.host()
        val viewer = LiveCrypto.viewer()
        assertEquals(LiveCrypto.ROOM_KEY_SIZE, host.roomKey.size)
        assertEquals(LiveCrypto.MLKEM_PUBLIC_SIZE, viewer.mlkemPublic.size)
        val answer = host.answer(viewer.x25519Public, viewer.mlkemPublic, streamId, viewerId)
        assertEquals(LiveCrypto.MLKEM_CIPHERTEXT_SIZE, answer.ciphertext.size)
        // nonce (12) + clé (32) + tag (16), comme `AES.GCM.SealedBox.combined`.
        assertEquals(12 + 32 + 16, answer.sealed.size)
        assertContentEquals(host.roomKey, viewer.open(answer, streamId, viewerId, host.signingKey))
        // Deux réponses à la même demande diffèrent (clé d'un instant, encapsulation, nonce, signature).
        val again = host.answer(viewer.x25519Public, viewer.mlkemPublic, streamId, viewerId)
        assertTrue(!again.sealed.contentEquals(answer.sealed) && !again.signature.contentEquals(answer.signature))
        assertFailsWith<LiveCrypto.Failure> { host.answer(ByteArray(31), viewer.mlkemPublic, streamId, viewerId) }
    }

    private fun fixedAnswer(host: LiveCrypto.Host, viewer: LiveCrypto.Viewer) = host.answer(
        viewer.x25519Public, viewer.mlkemPublic, streamId, viewerId,
        X25519PrivateKeyParameters(unhex(BOB)),
        encapsulationRandom = ByteArray(32) { (0x80 + it).toByte() }, nonce = ByteArray(12) { it.toByte() }, signing = null,
    )

    private companion object {
        const val ALICE = "77076d0a7318a57d3c16c17251b26645df4c2f87ebc0992ab177fba51db92c2a"
        const val BOB = "5dab087e624a8a4b79e17f8b83800ee66f3bb1292618b6fd1c2f8b27ff88e0eb"
        /** HKDF-SHA256(ss_x ‖ ss_kem) du vecteur 3 : ss_x = 4a5d9d5b…161742 (RFC 7748), ss_kem = ef91db44…a45ed9. */
        const val WRAP = "ebc87acb4d1838cfe9354792997d7b189a4365dcd72454e404a62ca4a358db46"
        const val SEALED = "000102030405060708090a0bb51a009f0508cbb2cdcd074dfe6c7fab35f54961a779daf90972f29d2126272724c0965a239501a6fed9f2fb9d2d9429"
        val ROOM_KEY = ByteArray(32) { (0x40 + it).toByte() }

        fun hex(bytes: ByteArray) = bytes.joinToString("") { "%02x".format(it) }
        fun unhex(text: String) = ByteArray(text.length / 2) { text.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
        fun sha256(bytes: ByteArray) = hex(MessageDigest.getInstance("SHA-256").digest(bytes))
    }
}
