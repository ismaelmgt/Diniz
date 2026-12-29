package app.diniz.core.domain

import java.time.Instant

/*
 * La Genèse : les stories de DINIZ (« story » à l'écran). Un artiste montre son œuvre en train de naître, fragment par
 * fragment ; ceux qui le suivent les voient 24 h en haut de Messages ; le jour où l'œuvre est publiée, la Genèse s'y
 * attache pour toujours. Une story simple, elle, ne raconte aucune œuvre et s'efface après 24 h.
 */

/** Une de mes Genèses : pour y ranger un fragment, et pour l'attacher à l'œuvre qui en est née. */
data class GenesisSummary(
    val id: String,
    val title: String,
    val fragments: Int,
    /** L'œuvre publiée à laquelle elle est attachée ; `null` tant qu'elle est en cours. */
    val workId: String?,
    val lastFragmentAt: Instant?,
) {
    val isOpen: Boolean get() = workId == null
}

/** Le morceau de la bibliothèque libre joué sur une story, et son crédit (toujours affiché). */
data class StorySound(
    val title: String,
    val artist: String,
    val credit: String,
    val url: String,
    /** Où il commence, en secondes. */
    val start: Double,
)

/** Le morceau choisi pour une story qui part. */
data class StorySoundChoice(val trackId: String, val start: Double = 0.0)

/** Un fragment : une photo ou une courte vidéo, un mot, une date ; scellé sur KHIS Rights quand le registre a répondu. */
data class GenesisFragment(
    val id: String,
    val genesisId: String,
    /** Vide : une story simple, qui ne raconte aucune œuvre. */
    val genesisTitle: String,
    val media: WorkMedia,
    val note: String,
    val createdAt: Instant,
    /** Jour de la Genèse (1 : le jour du premier fragment). */
    val day: Int,
    val index: Int,
    val total: Int,
    val sealedAt: Instant?,
    val seen: Boolean,
    /** Le morceau joué dessus ; `null` : aucun. */
    val sound: StorySound? = null,
)

/** Une vignette de la rangée en haut de Messages : un artiste qui a posé des fragments ces dernières 24 h. */
data class GenesisRailEntry(
    val creator: Person,
    val cover: WorkMedia,
    val fragments: Int,
    val unseen: Int,
    val isMe: Boolean,
    val lastAt: Instant?,
)

/** La naissance d'une œuvre publiée : tous ses fragments, dans l'ordre, et son antériorité prouvée. */
data class WorkGenesis(
    val genesisId: String,
    val title: String,
    val fragments: List<GenesisFragment>,
    val firstSealedAt: Instant?,
)

/** Le fichier d'une story, pris à l'appareil ou dans la pellicule, prêt à partir. */
class GenesisMediaFile(val bytes: ByteArray, val mimeType: String, val filename: String)

interface GenesisRepository {
    suspend fun mine(): List<GenesisSummary>
    suspend fun create(title: String): GenesisSummary
    suspend fun delete(genesisId: String)
    suspend fun addFragment(genesisId: String, file: GenesisMediaFile, note: String, sound: StorySoundChoice?): GenesisFragment
    /** Une story simple, qui ne raconte aucune œuvre : vue 24 h, puis effacée. */
    suspend fun addSimple(file: GenesisMediaFile, note: String, sound: StorySoundChoice?): GenesisFragment
    suspend fun deleteFragment(id: String)
    suspend fun attach(genesisId: String, workId: String)
    suspend fun rail(): List<GenesisRailEntry>
    suspend fun fragments(handle: String): List<GenesisFragment>
    suspend fun markSeen(fragmentId: String)
    suspend fun ofWork(workId: String): WorkGenesis?
}

/**
 * Un direct en cours, tel que la rangée de Messages et les photos de profil le montrent (un artiste filme son atelier
 * pour ses abonnés). Le reste des directs (lancer, regarder) vit dans les écrans fournis par `LocalLive`.
 */
data class LiveStreamEntry(
    val id: String,
    val creator: Person,
    /** L'œuvre en cours dont il parle ; vide : aucune. */
    val title: String,
    val startedAt: Instant?,
    val isMine: Boolean,
    /** Une image du direct, renouvelée toutes les dix secondes par l'artiste ; `null` : aucune. */
    val snapshotUrl: String?,
)

/** Les directs en cours de ceux que je suis (et le mien). */
interface LiveStreamsRepository {
    suspend fun live(): List<LiveStreamEntry>
}
