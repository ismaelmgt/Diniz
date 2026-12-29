package app.diniz.feature.battles

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.diniz.core.designsystem.theme.DinizPreferences
import app.diniz.core.domain.ArtDomain
import app.diniz.core.domain.AuraGiftSession
import app.diniz.core.domain.Battle
import app.diniz.core.domain.BattleRole
import app.diniz.core.domain.BattleScope
import app.diniz.core.domain.DinizFailure
import app.diniz.core.domain.DuelPhase
import app.diniz.core.domain.FollowCreator
import app.diniz.core.domain.FollowStatus
import app.diniz.core.domain.GiveAura
import app.diniz.core.domain.LoadBattle
import app.diniz.core.domain.LoadBattles
import app.diniz.core.domain.LoadMyWorkAura
import app.diniz.core.domain.LoadState
import app.diniz.core.domain.ManageDuels
import app.diniz.core.domain.MediaUpload
import app.diniz.core.domain.RecordWorkView
import app.diniz.core.domain.RespondToBattle
import app.diniz.core.domain.SubmitBattleEntry
import app.diniz.core.domain.UnfollowCreator
import app.diniz.core.domain.ViewSurface
import app.diniz.core.domain.WorkAura
import app.diniz.core.domain.WorkViewTracker
import app.diniz.core.domain.tr
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * L'onglet Battles (comme l'iPhone) : l'arène, où DINIZ monte les duels et le public les juge avec son aura, en flash ;
 * mon œuvre annoncée en battle ; un duel ouvert depuis une notification (recherche, défi, création, vote, résultat), la
 * revanche et le thème de demain. Une battle d'avant s'ouvre encore.
 */
@HiltViewModel
class BattlesViewModel @Inject constructor(
    private val loadBattles: LoadBattles,
    private val loadBattle: LoadBattle,
    private val respondToBattle: RespondToBattle,
    private val submitBattleEntry: SubmitBattleEntry,
    private val duels: ManageDuels,
    private val followCreator: FollowCreator,
    private val unfollowCreator: UnfollowCreator,
    loadMyWorkAura: LoadMyWorkAura,
    giveAura: GiveAura,
    private val recordWorkView: RecordWorkView,
) : ViewModel() {
    private val _state = MutableStateFlow(
        BattlesState(
            domain = ArtDomain.entries.firstOrNull { it.name == DinizPreferences.battlesDomain } ?: ArtDomain.MUSIQUE,
            arenaDomain = ArtDomain.entries.firstOrNull { it.name == DinizPreferences.arenaDomain },
        ),
    )
    val state: StateFlow<BattlesState> = _state.asStateFlow()

    /** Don d'aura par geste, annulable quelques secondes (bouton Aura des pages d'œuvre et du vote). */
    val gifts = AuraGiftSession(giveAura, loadMyWorkAura, viewModelScope) { id, aura -> applyAura(id, aura) }
    private val tracker = WorkViewTracker(ViewSurface.BATTLE)
    private var arenaJob: Job? = null

    fun onIntent(intent: BattlesIntent) {
        when (intent) {
            is BattlesIntent.Open -> {
                _state.update { it.copy(message = null, themes = null) }
                open(intent.battleId)
            }
            BattlesIntent.RefreshDetail -> _state.value.detail?.id?.let { open(it) }
            BattlesIntent.CloseDetail -> {
                _state.update { it.copy(detail = null, detailLoadState = LoadState.IDLE, themes = null, message = null) }
                loadHome()
            }
            is BattlesIntent.Respond -> sending { respondToBattle(it.id, intent.accept) }
            BattlesIntent.OpenEntryForm -> _state.update { it.copy(isEntryFormVisible = true, message = null) }
            BattlesIntent.DismissEntryForm -> _state.update { it.copy(isEntryFormVisible = false) }
            is BattlesIntent.SubmitEntry -> sending { battle ->
                submitBattleEntry(battle.id, intent.title, intent.media).also { _state.update { s -> s.copy(isEntryFormVisible = false) } }
            }
            is BattlesIntent.View -> _state.update { it.copy(viewerEntryId = intent.entryId) }
            BattlesIntent.CloseViewer -> _state.update { it.copy(viewerEntryId = null) }
            is BattlesIntent.Shown -> {
                val s = _state.value
                val position = s.detail?.entries?.indexOfFirst { it.work.id == intent.workId }?.coerceAtLeast(0) ?: 0
                tracker.show(intent.workId, position) { s.watched[it] ?: 0.0 }?.let { viewModelScope.launch { recordWorkView(it) } }
            }
            is BattlesIntent.Progress -> _state.update {
                it.copy(watched = it.watched + (intent.workId to maxOf(it.watched[intent.workId] ?: 0.0, intent.ratio)))
            }
            BattlesIntent.LoadHome -> loadHome()
            is BattlesIntent.Ask -> _state.update { it.copy(message = null, pending = intent.pending) }
            BattlesIntent.CancelPending -> _state.update { it.copy(pending = null) }
            BattlesIntent.ConfirmPending -> {
                val pending = _state.value.pending ?: return
                _state.update { it.copy(pending = null) }
                when (pending) {
                    DuelPending.Play -> play()
                    DuelPending.Withdraw -> withdraw()
                }
            }
            BattlesIntent.Withdraw -> withdraw()
            BattlesIntent.Rematch -> sending({ loadHome() }) { duels.rematch(it.id) }
            is BattlesIntent.VoteTheme -> themeDomain()?.let { domain ->
                viewModelScope.launch {
                    runCatching { duels.voteTheme(domain, intent.key) }
                        .onSuccess { t -> _state.update { it.copy(themes = t) } }
                        .onFailure { e -> _state.update { it.copy(message = message(e)) } }
                }
            }
            is BattlesIntent.ProposeTheme -> propose(intent.theme)
            BattlesIntent.OpenStudio -> _state.update { it.copy(isStudioVisible = true) }
            BattlesIntent.StudioClosed -> {
                _state.update { it.copy(isStudioVisible = false) }
                _state.value.detail?.id?.let { open(it) }
            }
            is BattlesIntent.ToggleFollow -> toggleFollow(intent.workId)
            BattlesIntent.NextDuel -> nextDuel()
            BattlesIntent.LoadArena -> loadArena()
            is BattlesIntent.SelectArenaDomain -> if (intent.domain != _state.value.arenaDomain) {
                _state.update { it.copy(arenaDomain = intent.domain, arena = emptyList()) }
                DinizPreferences.updateArenaDomain(intent.domain?.name.orEmpty())
                arenaJob?.cancel()
                loadArena()
            }
            BattlesIntent.RecapShown -> _state.update { it.copy(flash = it.flash.copy(recap = null)) }
            BattlesIntent.KeepAnnounced -> {
                _state.value.announced?.id?.let { DinizPreferences.rememberAnnounced(listOf(it)) }
                _state.update { it.copy(announced = null) }
            }
            BattlesIntent.WithdrawAnnounced -> withdrawAnnounced()
        }
    }

    // ---------------------------------------------------------------- l'arène

    private fun loadArena() {
        if (arenaJob?.isActive == true) return
        val domain = _state.value.arenaDomain
        if (_state.value.arena.isEmpty()) _state.update { it.copy(arenaLoadState = LoadState.LOADING) }
        arenaJob = viewModelScope.launch {
            runCatching { duels.arena(domain) }
                .onSuccess { duels ->
                    if (domain != _state.value.arenaDomain) return@launch
                    // Recharger ne réordonne jamais ce qui défile déjà : les duels connus restent à leur place (mis à
                    // jour), les nouveaux s'ajoutent à la fin, ceux dont le vote est fini partent. Une page ne renvoie
                    // pas tout : un duel connu absent de la page reste tant que son vote court.
                    val fresh = duels.associateBy { it.id }
                    val now = java.time.Instant.now()
                    _state.update { s ->
                        val kept = s.arena.mapNotNull { fresh[it.id] ?: it.takeIf { battle -> battle.endsAt.isAfter(now) } }
                        val known = kept.mapTo(HashSet()) { it.id }
                        s.copy(arena = kept + duels.filter { it.id !in known }.distinctBy { it.id }, arenaLoadState = LoadState.LOADED)
                    }
                }
                .onFailure { if (_state.value.arena.isEmpty()) _state.update { it.copy(arenaLoadState = LoadState.FAILED) } }
            loadAnnounced()
        }
    }

    /** Le duel à l'écran et le suivant : ce que j'ai déjà donné à leurs œuvres, pour que les 5 points se partagent dès le
     * premier geste. */
    internal fun prepareVotes(battleId: String?) {
        val arena = _state.value.arena
        val index = arena.indexOfFirst { it.id == battleId }
        if (index < 0) return
        arena.drop(index).take(2).forEach { battle -> battle.entries.forEach { gifts.refresh(it.work.id) } }
    }

    /** Je reviens aux deux œuvres. Vote complet (les 5 points donnés, ou un don à chacune) : il part aussitôt, et l'écran
     * se partage selon ce que je viens de choisir. Sinon l'attente reste : le temps d'ouvrir l'autre œuvre. */
    internal fun settleVotes(workIds: List<String>) {
        val state = gifts.state.value
        val given = workIds.map { kotlin.math.abs(state.given(it)?.points ?: 0) }
        if (given.sum() >= AuraGiftSession.DUEL_BUDGET || given.all { it > 0 }) gifts.sendNow()
    }

    /** Mon œuvre que DINIZ vient de mettre en duel, pas encore vue : le panneau la montre. */
    private suspend fun loadAnnounced() {
        if (_state.value.announced != null) return
        val home = runCatching { duels.home(_state.value.domain) }.getOrNull() ?: return
        val seen = DinizPreferences.seenAnnounced.toSet()
        val announced = home.mine.firstOrNull { it.isArena && it.phase == DuelPhase.ANNOUNCED && it.id !in seen }
        _state.update { it.copy(announced = announced) }
    }

    private fun withdrawAnnounced() {
        val battle = _state.value.announced ?: return
        launchSending {
            duels.withdraw(battle.id)
            DinizPreferences.rememberAnnounced(listOf(battle.id))
            _state.update { it.copy(announced = null) }
        }
    }

    /** Ai-je déjà jugé ce duel ? Mon don en cours, ou la tendance que le serveur ne montre qu'après un don. */
    internal fun hasJudged(battle: Battle): Boolean {
        val given = gifts.state.value
        return battle.entries.any { it.livePercent > 0 || (given.given(it.work.id)?.points ?: 0) != 0 }
    }

    /**
     * Mon don est parti sur une œuvre de l'arène : je relis le duel pour en voir la tendance, et je compte au flash si
     * mon choix va dans le sens du public ; tous les dix, le bilan.
     */
    private fun revealTendency(battleId: String) {
        viewModelScope.launch {
            val fresh = runCatching { loadBattle(battleId) }.getOrNull() ?: return@launch
            val mine = myChoice(fresh)
            _state.update { s ->
                val index = s.arena.indexOfFirst { it.id == battleId }
                if (index < 0) return@update s
                var flash = s.flash
                val leader = fresh.entries.maxByOrNull { it.livePercent }
                if (battleId !in flash.counted && mine != null && leader != null) {
                    flash = flash.copy(
                        counted = flash.counted + battleId,
                        judged = flash.judged + 1,
                        withPublicInBlock = flash.withPublicInBlock + if (mine == leader.work.id) 1 else 0,
                    )
                    if (flash.judged % Flash.RECAP_EVERY == 0) flash = flash.copy(recap = flash.withPublicInBlock, withPublicInBlock = 0)
                }
                s.copy(arena = s.arena.toMutableList().also { it[index] = fresh }, flash = flash)
            }
        }
    }

    /** Le flash vient de juger ce duel (et attend sa tendance pour passer au suivant). */
    internal fun judgedInFlash(battle: Battle): Boolean = battle.id in _state.value.flash.counted

    /** La fin de l'arène approche : on la recharge, pour qu'il y ait toujours un duel à l'écran. */
    internal fun refillArena() = loadArena()

    /** L'œuvre que j'ai le plus soutenue dans ce duel ; `null` si je n'ai rien donné. */
    internal fun myChoice(battle: Battle): String? {
        val given = gifts.state.value
        val best = battle.entries.map { it.work.id to (given.given(it.work.id)?.points ?: 0) }.maxByOrNull { it.second }
        return best?.takeIf { it.second > 0 }?.first
    }

    private fun loadHome() {
        val domain = _state.value.domain
        if (_state.value.home == null) _state.update { it.copy(homeLoadState = LoadState.LOADING) }
        viewModelScope.launch {
            runCatching { duels.home(domain) }
                .onSuccess { home -> if (domain == _state.value.domain) _state.update { it.copy(home = home, homeLoadState = LoadState.LOADED) } }
                .onFailure { if (_state.value.home == null) _state.update { it.copy(homeLoadState = LoadState.FAILED) } }
        }
    }

    private fun open(battleId: String) {
        if (_state.value.detail?.id != battleId) _state.update { it.copy(detailLoadState = LoadState.LOADING) }
        viewModelScope.launch {
            runCatching { loadBattle(battleId) }
                .onSuccess { battle ->
                    _state.update { it.copy(detail = battle, detailLoadState = LoadState.LOADED) }
                    battle.entries.forEach { gifts.refresh(it.work.id) }
                    // Un duel fini, vu du public : le thème de demain se vote juste en dessous.
                    if (battle.phase == DuelPhase.CLOSED && battle.myRole == BattleRole.NONE) {
                        runCatching { duels.themes(battle.domain) }.onSuccess { t -> _state.update { it.copy(themes = t) } }
                    }
                }
                .onFailure { _state.update { it.copy(detailLoadState = LoadState.FAILED) } }
        }
    }

    /** « Jouer » (ou « Rejouer » à la fin d'un duel) : le duel trouvé, ou l'attente, s'ouvre aussitôt. */
    private fun play() = launchSending {
        val duel = duels.play(_state.value.detail?.domain ?: _state.value.domain)
        _state.update { it.copy(detail = duel, detailLoadState = LoadState.LOADED, message = null) }
        loadHome()
    }

    private fun withdraw() = sending({ loadHome() }) { duels.withdraw(it.id) }

    private fun themeDomain(): ArtDomain? = _state.value.detail?.domain ?: _state.value.home?.theme?.domain

    private fun propose(theme: String) {
        val domain = themeDomain() ?: return
        launchSending {
            val themes = duels.proposeTheme(domain, theme)
            _state.update { it.copy(themes = themes, message = null) }
        }
    }

    /** Suivre l'auteur d'une participation révélée : bascule optimiste, revert si le serveur refuse. */
    private fun toggleFollow(workId: String) {
        val work = _state.value.detail?.entries?.firstOrNull { it.work.id == workId }?.work ?: return
        if (work.creatorHandle.isEmpty()) return
        val handle = work.creatorHandle
        val was = when {
            work.isFollowing -> FollowStatus.FOLLOWING
            work.isRequested -> FollowStatus.REQUESTED
            else -> FollowStatus.NONE
        }
        setStatus(handle, if (was == FollowStatus.NONE) FollowStatus.FOLLOWING else FollowStatus.NONE)
        viewModelScope.launch {
            runCatching { if (was == FollowStatus.NONE) followCreator(handle) else unfollowCreator(handle) }
                .onSuccess { setStatus(handle, it) }
                .onFailure { e ->
                    setStatus(handle, was)
                    _state.update { it.copy(message = message(e)) }
                }
        }
    }

    private fun setStatus(handle: String, status: FollowStatus) {
        _state.update { s ->
            s.copy(detail = s.detail?.let { b ->
                b.copy(entries = b.entries.map { e ->
                    if (e.work.creatorHandle == handle) {
                        e.copy(work = e.work.copy(isFollowing = status == FollowStatus.FOLLOWING, isRequested = status == FollowStatus.REQUESTED))
                    } else {
                        e
                    }
                })
            })
        }
    }

    /** « Autre duel » : un duel au vote dont je ne suis pas, du même salon d'abord, sans don de ma part si possible. */
    private fun nextDuel() {
        val current = _state.value.detail
        viewModelScope.launch {
            runCatching { loadBattles(BattleScope.ACTIVE) }
                .onSuccess { active ->
                    val voting = active.filter { it.isDuel && it.phase == DuelPhase.VOTING && it.myRole == BattleRole.NONE && it.id != current?.id }
                    val ordered = voting.filter { it.domain == current?.domain } + voting.filter { it.domain != current?.domain }
                    val given = gifts.state.value
                    val untouched = ordered.firstOrNull { duel -> duel.entries.all { (given.given(it.work.id)?.points ?: 0) == 0 } }
                    val next = untouched ?: ordered.firstOrNull()
                    if (next == null) {
                        _state.update { it.copy(message = tr("Aucun autre duel au vote pour l'instant.")) }
                    } else {
                        _state.update { it.copy(message = null, themes = null) }
                        open(next.id)
                    }
                }
                .onFailure { e -> _state.update { it.copy(message = message(e)) } }
        }
    }

    /** Action sur la battle ouverte ; le serveur renvoie la battle à jour. */
    private fun sending(after: () -> Unit = {}, block: suspend (Battle) -> Battle) {
        val battle = _state.value.detail ?: return
        launchSending {
            val updated = block(battle)
            _state.update { it.copy(detail = updated, message = null) }
            after()
        }
    }

    private fun launchSending(block: suspend () -> Unit) {
        if (_state.value.isSending) return
        _state.update { it.copy(isSending = true, message = null) }
        viewModelScope.launch {
            try {
                block()
            } catch (failure: DinizFailure) {
                _state.update { it.copy(message = message(failure)) }
            } finally {
                _state.update { it.copy(isSending = false) }
            }
        }
    }

    private fun message(failure: Throwable): String = when (failure) {
        DinizFailure.NotSignedIn -> tr("Crée ton compte dans Profil pour participer.")
        is DinizFailure.Rejected -> failure.reason
        else -> tr("Le serveur est injoignable. Réessaie dans un instant.")
    }

    /** Aura mise à jour après un don accepté par le serveur. */
    private fun applyAura(workId: String, aura: WorkAura) {
        _state.update { s ->
            s.copy(detail = s.detail?.let { b ->
                b.copy(entries = b.entries.map { e -> if (e.work.id == workId) e.copy(work = e.work.copy(aura = aura)) else e })
            })
        }
        _state.value.arena.firstOrNull { b -> b.entries.any { it.work.id == workId } }?.let { revealTendency(it.id) }
    }
}
