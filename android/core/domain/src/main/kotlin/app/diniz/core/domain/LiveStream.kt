package app.diniz.core.domain

import java.time.Instant

/** Un direct en cours : un artiste filme son atelier pour ses abonnés. */
data class LiveStream(
    val id: String,
    val creator: Person,
    /** L'œuvre en cours dont il parle ; vide : aucune. */
    val title: String,
    val startedAt: Instant,
    val isMine: Boolean,
    /** Une image du direct, renouvelée toutes les dix secondes par l'artiste (la vignette la montre) ; `null` : aucune. */
    val snapshotUrl: String? = null,
    /** Chiffré de bout en bout : la clé publique ML-DSA-65 de l'artiste (base64) ; vide : non chiffré. */
    val signingKey: String = "",
)

/** De quoi entrer dans la salle d'un direct : l'adresse du serveur vidéo et mon jeton (publier ou regarder). */
data class LiveAccess(val stream: LiveStream, val url: String, val token: String)

/** Lancer, regarder et terminer un direct (la liste seule, pour la rangée de Messages : [LiveStreamsRepository]). */
interface StreamRepository {
    /** Les directs en cours de ceux que je suis (et le mien). */
    suspend fun live(): List<LiveStream>
    /** Lancer un direct, qui parle peut-être d'une œuvre en cours (existante, ou nouvelle à ce nom). */
    suspend fun start(genesisId: String?, newTitle: String?, signingKey: String): LiveAccess
    suspend fun join(streamId: String): LiveAccess
    suspend fun end(streamId: String)
    /** Le revoir en story : l'enregistrement du direct (déjà envoyé) devient une story. */
    suspend fun replay(streamId: String, mediaId: String)
    /** Une image de mon direct en cours (JPEG), pour sa vignette. */
    suspend fun sendSnapshot(streamId: String, jpeg: ByteArray)
}
