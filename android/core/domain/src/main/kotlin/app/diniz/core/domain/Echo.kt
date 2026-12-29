package app.diniz.core.domain

import java.time.Instant

/** Une œuvre en vignette dans l'infini : dans le portefeuille, une pile ou les échos enregistrés. */
data class EchoCard(
    val id: String,
    val media: WorkMedia,
    /** Son art (domaine) ; `null` : non précisé. */
    val domain: ArtDomain?,
    val creatorHandle: String,
    val creatorName: String,
    val creatorAvatarUrl: String?,
)

/**
 * Une œuvre dans l'infini, en grand, avec son portefeuille : celle qu'elle continue (s'il y en a une), puis ses suites
 * — les chemins que l'artiste a ouverts depuis elle, comme des histoires alternatives.
 */
data class EchoWork(
    val work: Work,
    val mother: EchoCard?,
    /** Ses suites, la plus récente d'abord. */
    val replies: List<EchoCard>,
    val isSaved: Boolean,
    /** Le fil d'Ariane : du départ jusqu'à elle (vide hors d'un fil). */
    val path: List<EchoStep> = emptyList(),
    /** À son auteur : pourquoi elle ne peut plus être continuée (plafond du fil) ; vide si elle peut l'être. */
    val continueBlock: String = "",
) {
    val id: String get() = work.id
}

/** Une étape du fil d'Ariane : une œuvre du fil et son nom (« Départ », « Suite 2 », « Suite 1 · B »). */
data class EchoStep(val id: String, val label: String)

/** Le plan d'un fil : son départ, puis chaque chemin jusqu'au bout, dans l'ordre de lecture. */
data class EchoThread(val rootId: String, val nodes: List<EchoThreadNode>) {
    /** Le nombre de chemins : une variante de plus à chaque œuvre continuée plusieurs fois. */
    val paths: Int get() = nodes.count { node -> nodes.none { it.parentId == node.id } }.coerceAtLeast(1)
    /** Le nombre de niveaux de suites. */
    val levels: Int get() = nodes.maxOfOrNull { it.depth } ?: 0
}

/** Une œuvre dans le plan d'un fil ; [parentId] vide pour le départ. */
data class EchoThreadNode(val card: EchoCard, val parentId: String, val depth: Int, val label: String) {
    val id: String get() = card.id
}

/** Une pile de l'infini (la galerie, ou les fils d'un profil) : l'œuvre de départ dessus, ses suites derrière. */
data class EchoGalleryItem(
    val card: EchoCard,
    /** La première ligne de son texte ; vide si elle n'en a pas. */
    val title: String,
    /** Le nombre de suites du fil, variantes comprises. */
    val echoes: Int,
    /** Le chemin des arts, du départ à la suite la plus récente de chaque niveau (`null` : non précisé). */
    val arts: List<ArtDomain?>,
    /** Jusqu'à trois de ses suites, sous la pile. */
    val under: List<WorkMedia>,
    val aura: WorkAura,
    /** Variantes : une de plus chaque fois qu'une œuvre du fil a été continuée plusieurs fois. */
    val branches: Int = 0,
    /** Le nombre de niveaux de suites. */
    val depth: Int = 0,
    /** La suite la plus récente ; `null` sans suite. */
    val lastAt: Instant? = null,
    /** Je suis abonné à l'auteur du fil. */
    val following: Boolean = false,
) {
    val id: String get() = card.id
    /** Le nombre de chemins de bout en bout. */
    val paths: Int get() = branches + 1
}

/** L'infini : le fil d'un artiste. Seul l'auteur continue son œuvre, avec autant de variantes qu'il veut. */
interface EchoRepository {
    /** Les œuvres de départ des fils, celle continuée le plus récemment d'abord. */
    suspend fun mothers(): List<EchoWork>
    /** La galerie : une pile par fil, dans le même ordre. */
    suspend fun gallery(): List<EchoGalleryItem>
    /** Une œuvre dans l'infini, avec celle qu'elle continue et ses suites. */
    suspend fun work(id: String): EchoWork
    /** Le plan du fil auquel appartient cette œuvre. */
    suspend fun thread(id: String): EchoThread
    /** Enregistrer un écho : à part des œuvres, dans la catégorie Échos de mes enregistrements. */
    suspend fun save(id: String)
    suspend fun unsave(id: String)
    /** Mes échos enregistrés (privés), le dernier d'abord. */
    suspend fun saved(): List<EchoCard>
    /** La section Échos d'un profil : ses fils, une pile par œuvre de départ. */
    suspend fun echoes(handle: String): List<EchoGalleryItem>
}
