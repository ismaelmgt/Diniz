package app.diniz.feature.battles

import app.diniz.core.domain.ArtDomain
import app.diniz.core.domain.Battle
import app.diniz.core.domain.DuelThemes
import app.diniz.core.domain.DuelsHome
import app.diniz.core.domain.LoadState
import app.diniz.core.domain.MediaUpload

data class BattlesState(
    /** Battle ouverte en détail (rechargée à chaque ouverture) : un duel de la version D, ou une battle d'avant. */
    val detail: Battle? = null,
    val detailLoadState: LoadState = LoadState.IDLE,
    /** Participations affichées en plein écran, à partir de celle touchée. */
    val viewerEntryId: String? = null,
    val watched: Map<String, Double> = emptyMap(),
    val isEntryFormVisible: Boolean = false,
    val isSending: Boolean = false,
    val message: String? = null,
    // Version D : un thème, deux œuvres, le public choisit avec son aura.
    /** Le salon des duels d'avant l'arène (« Rejouer », mes duels annoncés). */
    val domain: ArtDomain = ArtDomain.MUSIQUE,
    val home: DuelsHome? = null,
    val homeLoadState: LoadState = LoadState.IDLE,
    /** Le thème de demain : les propositions du salon, au vote à la fin d'un duel. */
    val themes: DuelThemes? = null,
    /** Ce qui attend une confirmation : lancer une recherche, se désister. */
    val pending: DuelPending? = null,
    /** Le studio, ouvert pour créer ma participation au duel en détail. */
    val isStudioVisible: Boolean = false,
    // L'arène : DINIZ monte les duels, le public juge.
    /** Les duels au vote, ceux que je n'ai pas encore jugés d'abord. */
    val arena: List<Battle> = emptyList(),
    val arenaLoadState: LoadState = LoadState.IDLE,
    /** Le salon de l'arène ; `null` : tous les salons. */
    val arenaDomain: ArtDomain? = null,
    /** Le flash : les duels jugés depuis l'ouverture de l'arène, et le petit bilan tous les dix. */
    val flash: Flash = Flash(),
    /** Mon œuvre que DINIZ vient de mettre en duel : je la laisse, ou je la retire avant le vote. */
    val announced: Battle? = null,
)

/**
 * Le flash : je juge, la tendance s'affiche, le duel suivant arrive tout seul, sans fin. Le compteur ⚡ dit combien
 * j'en ai jugé depuis l'ouverture de l'arène ; tous les dix, un petit bilan passe (combien dans le sens du public).
 */
data class Flash(
    val judged: Int = 0,
    /** Depuis le dernier bilan : duels où mon choix allait dans le sens du public à ce moment-là. */
    val withPublicInBlock: Int = 0,
    /** Les duels déjà comptés (la tendance d'un duel peut revenir deux fois). */
    val counted: Set<String> = emptySet(),
    /** Le bilan à montrer : dans le sens du public sur les dix derniers ; `null` : rien à montrer. */
    val recap: Int? = null,
) {
    companion object {
        const val RECAP_EVERY = 10
    }
}

/** Une action de duel qui ne part qu'après confirmation : on n'entre jamais dans un duel sans le vouloir. */
sealed interface DuelPending {
    data object Play : DuelPending
    data object Withdraw : DuelPending
}

sealed interface BattlesIntent {
    data class Open(val battleId: String) : BattlesIntent
    /** Relire le duel ouvert, sans rien effacer (le vote commence dès que les deux œuvres sont envoyées). */
    data object RefreshDetail : BattlesIntent
    data object CloseDetail : BattlesIntent
    data class Respond(val accept: Boolean) : BattlesIntent
    data object OpenEntryForm : BattlesIntent
    data object DismissEntryForm : BattlesIntent
    data class SubmitEntry(val title: String, val media: MediaUpload) : BattlesIntent
    data class View(val entryId: String) : BattlesIntent
    data object CloseViewer : BattlesIntent
    data class Shown(val workId: String?) : BattlesIntent
    data class Progress(val workId: String, val ratio: Double) : BattlesIntent
    // Version D
    data object LoadHome : BattlesIntent
    /** Demander une confirmation avant de jouer, de se désister. */
    data class Ask(val pending: DuelPending) : BattlesIntent
    data object ConfirmPending : BattlesIntent
    data object CancelPending : BattlesIntent
    /** Se désister du duel ouvert (recherche ou défi : sans confirmation, rien n'est perdu). */
    data object Withdraw : BattlesIntent
    data object Rematch : BattlesIntent
    data class VoteTheme(val key: String) : BattlesIntent
    /** Proposer un thème pour demain. */
    data class ProposeTheme(val theme: String) : BattlesIntent
    data object OpenStudio : BattlesIntent
    data object StudioClosed : BattlesIntent
    /** Suivre (ou ne plus suivre) l'auteur d'une participation révélée. */
    data class ToggleFollow(val workId: String) : BattlesIntent
    /** Un autre duel au vote, que je n'ai pas encore soutenu si possible. */
    data object NextDuel : BattlesIntent
    // L'arène
    data object LoadArena : BattlesIntent
    data class SelectArenaDomain(val domain: ArtDomain?) : BattlesIntent
    /** Le bilan des dix derniers a été montré. */
    data object RecapShown : BattlesIntent
    /** Mon œuvre annoncée : la laisser en battle, ou la retirer avant le vote. */
    data object KeepAnnounced : BattlesIntent
    data object WithdrawAnnounced : BattlesIntent
}
