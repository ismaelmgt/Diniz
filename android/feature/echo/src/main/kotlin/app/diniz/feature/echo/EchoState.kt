package app.diniz.feature.echo

import app.diniz.core.domain.EchoGalleryItem
import app.diniz.core.domain.EchoWork
import app.diniz.core.domain.FeedMode
import app.diniz.core.domain.LoadState

data class EchoState(
    /** Les œuvres qui ont reçu des réponses, celle qui en a reçu une le plus récemment d'abord. */
    val mothers: List<EchoWork> = emptyList(),
    /** La galerie : une pile par mère, dans le même ordre. */
    val gallery: List<EchoGalleryItem> = emptyList(),
    /** Le fil choisi en tête, comme dans Général. */
    val mode: FeedMode = FeedMode.POUR_TOI,
    /** La mère ouverte en plein écran ; `null` : la galerie. */
    val openedId: String? = null,
    val loadState: LoadState = LoadState.IDLE,
) {
    /**
     * Les piles du fil choisi :
     * - Pour toi : les fils des artistes que je suis d'abord, puis ceux des autres, les miens en dernier ;
     * - Abonnements : les fils des artistes que je suis ;
     * - Récent : tous les fils, le dernier continué d'abord.
     * Chaque groupe garde l'ordre de la galerie, le plus récemment continué d'abord.
     */
    fun visible(myHandle: String?): List<EchoGalleryItem> = when (mode) {
        FeedMode.POUR_TOI -> {
            val (mine, others) = gallery.partition { it.card.creatorHandle == myHandle }
            others.filter { it.following } + others.filterNot { it.following } + mine
        }
        FeedMode.ABONNEMENTS -> gallery.filter { it.following }
        FeedMode.RECENT -> gallery
    }

    /** Les mères du plein écran : celles des piles affichées, dans leur ordre. */
    fun visibleMothers(myHandle: String?): List<EchoWork> {
        val byId = mothers.associateBy { it.id }
        return visible(myHandle).mapNotNull { byId[it.id] }
    }
}

sealed interface EchoIntent {
    data object Load : EchoIntent
    /** Change de fil en tête : Pour toi, Abonnements ou Récent. */
    data class SelectMode(val mode: FeedMode) : EchoIntent
    /** Ouvre une pile de la galerie : ses mères en plein écran, à partir de celle-ci. */
    data class Open(val workId: String) : EchoIntent
    /** Revient à la galerie. */
    data object Close : EchoIntent
}
