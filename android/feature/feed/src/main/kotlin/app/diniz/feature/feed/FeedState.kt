package app.diniz.feature.feed

import app.diniz.core.domain.FeedMode
import app.diniz.core.domain.LoadState
import app.diniz.core.domain.Work

data class FeedState(
    /** « Pour toi » par défaut : les œuvres auxquelles je donnerais de l'aura. */
    val mode: FeedMode = FeedMode.POUR_TOI,
    val works: List<Work> = emptyList(),
    val loadState: LoadState = LoadState.IDLE,
    /** Œuvre dont le panneau de don est ouvert. */
    /** Œuvre affichée à l'écran, et part vue de chaque œuvre (0 à 1), envoyée avec le don. */
    val currentWorkId: String? = null,
    val watched: Map<String, Double> = emptyMap(),
    /** Mon identifiant : masque le bouton « Suivre » sur mes propres œuvres. */
    val myHandle: String? = null,
)

sealed interface FeedIntent {
    data class SelectMode(val mode: FeedMode) : FeedIntent
    data object Load : FeedIntent
    /** Le lendemain, ou Général touché à nouveau : la première œuvre, puis le fil rechargé. */
    data object BackToTop : FeedIntent
    data class Show(val workId: String) : FeedIntent

    /** L'app passe en arrière-plan : l'œuvre affichée est enregistrée et la file envoyée. */
    data object Pause : FeedIntent
    data object Resume : FeedIntent
    /** On quitte Général (un autre onglet) : le temps passé sur l'œuvre affichée est enregistré. */
    data object Leave : FeedIntent
    data class Progress(val workId: String, val ratio: Double) : FeedIntent
    data class ToggleFollow(val workId: String) : FeedIntent
}
