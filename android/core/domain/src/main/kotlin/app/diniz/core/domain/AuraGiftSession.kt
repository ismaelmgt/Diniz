package app.diniz.core.domain

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Don réglé, pas encore envoyé : [points] est la valeur voulue sur l'œuvre (−5 à +5 ; 0 le reprend). */
data class PendingGift(val workId: String, val creatorName: String, val points: Int)

data class AuraGiftState(
    val pending: PendingGift? = null,
    val message: String? = null,
    /** Mon don sur chaque œuvre déjà affichée (pour les cinq crans du bouton). */
    val mine: Map<String, MyWorkAura> = emptyMap(),
    /** Dons partis, réponse du serveur attendue : ils comptent déjà, sinon l'œuvre reprendrait son ancien don un instant
     * et l'autre œuvre du duel, ses 5 points. */
    val leaving: Map<String, Int> = emptyMap(),
) {
    /** Un don réglé ou en route attend encore sur l'une de ces œuvres. */
    fun isWaiting(workIds: List<String>): Boolean = workIds.any { pending?.workId == it || it in leaving }

    /** Mon don sur cette œuvre, réglage en attente ou en route compris (`null` avant chargement ou sans compte). */
    fun given(workId: String): MyWorkAura? {
        val waiting = pending?.takeIf { it.workId == workId }?.points ?: leaving[workId] ?: return mine[workId]
        return MyWorkAura(waiting, mine[workId]?.cap ?: 5, mine[workId]?.isOwn ?: false)
    }

    /**
     * En duel : mon don sur cette œuvre, plafonné par ce que les autres œuvres du duel m'ont laissé du budget de 5 points.
     * [live] : la valeur sous le doigt sur une autre œuvre, pendant le geste (les crans d'ici se grisent au fur et à
     * mesure). Tant que le don sur une autre œuvre n'est pas chargé, le plafond reste celui donné par le serveur ;
     * [AuraGiftSession.vote] le charge avant d'envoyer.
     */
    fun given(workId: String, sharingWith: List<String>, live: Map<String, Int> = emptyMap()): MyWorkAura? {
        val here = given(workId)
        var elsewhere = 0
        for (other in sharingWith) {
            if (other == workId) continue
            val points = live[other] ?: given(other)?.points ?: return here?.copy(isDuel = true)
            elsewhere += kotlin.math.abs(points)
        }
        val room = (AuraGiftSession.DUEL_BUDGET - elsewhere).coerceIn(0, 5)
        return MyWorkAura(here?.points ?: 0, room, here?.isOwn ?: false, isDuel = true)
    }
}

/**
 * Don d'aura par geste : le don relâché reste annulable [UNDO_DELAY_MS] avant d'être envoyé.
 * Pas de budget : au plus 5 points par œuvre, dans un seul sens (en duel, 5 points à partager, sans négatif) ; la session retient mon don sur chaque œuvre vue.
 * Partagé par tous les écrans qui affichent des œuvres en plein écran ; [onGiven] met à jour l'aura affichée.
 */
class AuraGiftSession(
    private val giveAura: GiveAura,
    private val loadMyWorkAura: LoadMyWorkAura,
    private val scope: CoroutineScope,
    private val onGiven: (workId: String, aura: WorkAura) -> Unit,
) {
    private val _state = MutableStateFlow(AuraGiftState())
    val state: StateFlow<AuraGiftState> = _state.asStateFlow()
    private var sending: Job? = null
    private var pendingRatio = 0.0
    private var messageJob: Job? = null

    /** Charge (ou recharge) mon don sur une œuvre : quand elle s'affiche, ou après l'avoir reprise. */
    fun refresh(workId: String) {
        scope.launch { load(workId) }
    }

    private suspend fun load(workId: String) {
        val loaded = runCatching { loadMyWorkAura(workId) }.getOrNull() ?: return
        _state.update { it.copy(mine = it.mine + (workId to loaded)) }
    }

    /**
     * En duel : régler mon vote sur une œuvre. Ce que j'ai mis sur l'autre est lu d'abord s'il manque encore, puis la
     * valeur est ramenée à ce qui reste des 5 points : 4 à l'une ne laisse jamais plus de 1 à l'autre. Rien ne se retire.
     */
    fun vote(work: Work, points: Int, sharingWith: List<String>, watchedRatio: Double) {
        val others = sharingWith.filter { it != work.id }
        val unknown = others.filter { _state.value.given(it) == null }
        if (unknown.isEmpty()) return share(work, points, others, watchedRatio)
        scope.launch {
            unknown.forEach { load(it) }
            share(work, points, others, watchedRatio)
        }
    }

    private fun share(work: Work, points: Int, others: List<String>, watchedRatio: Double) {
        val state = _state.value
        val current = state.given(work.id)?.points ?: 0
        val elsewhere = others.sumOf { kotlin.math.abs(state.given(it)?.points ?: 0) }
        val room = (DUEL_BUDGET - elsewhere).coerceAtLeast(0)
        val wanted = points.coerceAtLeast(minOf(0, current)).coerceAtMost(room)
        if (wanted == current) {
            if (points > room) remindFull(MyWorkAura(current, room, isDuel = true))
            return
        }
        stage(work, wanted, watchedRatio)
    }

    /** L'œuvre a déjà reçu tout ce que je peux lui donner : rappeler que le geste change le don. */
    fun remindFull(mine: MyWorkAura) {
        if (mine.cap < DUEL_BUDGET) {
            show(tr("Tes 5 points du duel sont déjà donnés. Reprends-en sur l'autre œuvre pour en donner ici."))
            return
        }
        show(
            if (mine.points < 0) tr("Tu as donné le maximum en négatif à cette œuvre. Appuie longuement sur le bouton Aura pour changer ton don.")
            else tr("Tu as tout donné à cette œuvre. Appuie longuement sur le bouton Aura pour changer ton don."),
        )
    }

    /** Le geste est relâché sur une valeur : elle attend, puis part. Un nouveau réglage envoie le précédent tout de suite. */
    fun stage(work: Work, points: Int, watchedRatio: Double) {
        val current = _state.value
        if (points == (current.given(work.id)?.points ?: 0) && current.pending?.workId != work.id) return
        _state.value.pending?.let { previous ->
            sending?.cancel()
            val ratio = pendingRatio
            scope.launch { commit(previous, ratio) }
        }
        val gift = PendingGift(work.id, work.creatorName, points)
        pendingRatio = watchedRatio
        _state.update { it.copy(pending = gift, message = null) }
        sending = scope.launch {
            delay(UNDO_DELAY_MS)
            if (_state.value.pending == gift) commit(gift, watchedRatio)
        }
    }

    /** Envoyer tout de suite le don réglé, sans attendre la fin du délai d'annulation. */
    fun sendNow() {
        val gift = _state.value.pending ?: return
        sending?.cancel()
        val ratio = pendingRatio
        scope.launch { commit(gift, ratio) }
    }

    fun undo() {
        sending?.cancel()
        _state.update { it.copy(pending = null) }
    }

    private suspend fun commit(gift: PendingGift, ratio: Double) {
        _state.update {
            it.copy(pending = it.pending.takeIf { p -> p != gift }, leaving = it.leaving + (gift.workId to gift.points))
        }
        try {
            val result = giveAura(gift.workId, gift.points, ratio)
            _state.update { it.copy(mine = it.mine + (gift.workId to result.mine)) }
            onGiven(gift.workId, result.aura)
        } catch (_: DinizFailure.NotSignedIn) {
            show(tr("Crée ton compte dans Profil pour donner de l'aura."))
        } catch (failure: DinizFailure.Rejected) {
            show(failure.reason)
            refresh(gift.workId)
        } catch (_: DinizFailure) {
            show(tr("Le serveur est injoignable. Ton aura n'est pas partie."))
        } finally {
            // Un réglage plus récent de la même œuvre, parti entre-temps, garde la main.
            _state.update { if (it.leaving[gift.workId] == gift.points) it.copy(leaving = it.leaving - gift.workId) else it }
        }
    }

    private fun show(text: String) {
        _state.update { it.copy(message = text) }
        messageJob?.cancel()
        messageJob = scope.launch {
            delay(MESSAGE_MS)
            _state.update { it.copy(message = null) }
        }
    }

    companion object {
        /** En duel : les points d'aura qu'on partage entre les deux œuvres. */
        const val DUEL_BUDGET = 5
        const val UNDO_DELAY_MS = 4_000L
        private const val MESSAGE_MS = 4_000L
    }
}
