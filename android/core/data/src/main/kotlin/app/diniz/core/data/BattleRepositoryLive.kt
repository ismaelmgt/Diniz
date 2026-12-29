package app.diniz.core.data

import app.diniz.core.domain.BattlePerson
import app.diniz.core.domain.DuelPhase
import app.diniz.core.domain.DuelRematch
import app.diniz.core.domain.DuelSeason
import app.diniz.core.domain.DuelTheme
import app.diniz.core.domain.DuelThemes
import app.diniz.core.domain.DuelsHome
import app.diniz.core.domain.SeasonRow
import app.diniz.core.network.generated.model.PersonOut
import app.diniz.core.network.generated.model.PlayIn
import app.diniz.core.network.generated.model.SeasonRowOut
import app.diniz.core.network.generated.model.ThemeOut
import app.diniz.core.network.generated.model.ThemesOut
import app.diniz.core.network.generated.model.ThemeVoteIn
import app.diniz.core.network.generated.model.ThemeProposalIn
import app.diniz.core.domain.ArtDomain
import app.diniz.core.domain.tr
import app.diniz.core.domain.Battle
import app.diniz.core.domain.BattleEntry
import app.diniz.core.domain.BattleRepository
import app.diniz.core.domain.BattleRole
import app.diniz.core.domain.BattleScope
import app.diniz.core.domain.BattleStatus
import app.diniz.core.domain.BattleTag
import app.diniz.core.domain.DinizFailure
import app.diniz.core.domain.MediaUpload
import app.diniz.core.network.generated.api.BattlesApi
import app.diniz.core.network.generated.api.MediasApi
import app.diniz.core.network.generated.model.BattleOut
import app.diniz.core.network.generated.model.DuelIn
import app.diniz.core.network.generated.model.EntryIn
import app.diniz.core.network.generated.model.RespondIn
import java.time.Instant
import javax.inject.Inject
import retrofit2.Response
import app.diniz.core.network.generated.model.BattleScope as GeneratedBattleScope

class BattleRepositoryLive @Inject constructor(
    private val api: BattlesApi,
    private val media: MediasApi,
) : BattleRepository {
    override suspend fun battles(scope: BattleScope, domain: ArtDomain?): List<Battle> = mapFailures {
        val response = api.listBattles(GeneratedBattleScope.entries.first { it.name == scope.name }, domain?.toDto())
        response.body()?.takeIf { response.isSuccessful }?.map { it.toBattle() } ?: throw DinizFailure.Unavailable
    }

    override suspend fun battle(id: String): Battle = mapFailures { api.getBattle(id).toBattleOrThrow() }

    override suspend fun respond(battleId: String, accept: Boolean): Battle = mapFailures {
        api.respondToBattle(battleId, RespondIn(accept = accept)).toBattleOrThrow()
    }

    override suspend fun submitEntry(battleId: String, title: String, media: MediaUpload): Battle = mapFailures {
        val mediaId = uploadMedia(this.media, media)
        api.submitBattleEntry(battleId, EntryIn(mediaId = mediaId, title = title)).toBattleOrThrow()
    }

    override suspend fun duel(domain: ArtDomain, handle: String, theme: String): Battle = mapFailures {
        api.challengeDuel(DuelIn(domain = domain.toDto(), opponent = handle, theme = theme)).toBattleOrThrow()
    }

    override suspend fun home(domain: ArtDomain): DuelsHome = mapFailures {
        val response = api.battlesHome(domain.toDto())
        val h = response.body()?.takeIf { response.isSuccessful } ?: throw DinizFailure.Unavailable
        DuelsHome(
            theme = h.theme.toTheme(),
            featured = h.featured?.firstOrNull()?.toBattle(),
            mine = h.mine.map { it.toBattle() },
            toVote = h.toVote,
            season = h.season?.firstOrNull()?.toRow(),
            seasonName = h.seasonName,
        )
    }

    override suspend fun play(domain: ArtDomain): Battle = mapFailures { api.playDuel(PlayIn(domain.toDto())).toBattleOrThrow() }

    override suspend fun rematch(battleId: String): Battle = mapFailures { api.rematchDuel(battleId).toBattleOrThrow() }

    override suspend fun withdraw(battleId: String): Battle = mapFailures { api.withdrawFromDuel(battleId).toBattleOrThrow() }

    override suspend fun season(domain: ArtDomain): DuelSeason = mapFailures {
        val response = api.battleSeason(domain.toDto())
        val s = response.body()?.takeIf { response.isSuccessful } ?: throw DinizFailure.Unavailable
        DuelSeason(
            domain = s.domain.toDomain(),
            name = s.name,
            endsAt = Instant.parse(s.endsAt),
            finalists = s.finalists,
            ranking = s.ranking.map { it.toRow() },
            me = s.me?.firstOrNull()?.toRow(),
            flair = s.flair ?: 0,
            final = s.`final`.orEmpty().map { it.toBattle() },
        )
    }

    override suspend fun themes(domain: ArtDomain): DuelThemes = mapFailures { api.battleThemes(domain.toDto()).toThemesOrThrow() }

    override suspend fun voteTheme(domain: ArtDomain, key: String): DuelThemes = mapFailures {
        api.voteBattleTheme(ThemeVoteIn(domain.toDto(), key)).toThemesOrThrow()
    }

    override suspend fun proposeTheme(domain: ArtDomain, theme: String): DuelThemes = mapFailures {
        api.proposeBattleTheme(ThemeProposalIn(domain.toDto(), theme)).toThemesOrThrow()
    }

    override suspend fun arena(domain: ArtDomain?): List<Battle> = mapFailures {
        // L'arène par pages : redemander au bout donne la suite (ce que j'ai jugé passe après ce que je n'ai pas jugé).
        val response = api.battleArena(domain?.toDto(), limit = ARENA_PAGE)
        response.body()?.takeIf { response.isSuccessful }?.map { it.toBattle() } ?: throw DinizFailure.Unavailable
    }

    private fun Response<ThemesOut>.toThemesOrThrow(): DuelThemes = when (code()) {
        200, 201 -> body()?.let { t ->
            DuelThemes(t.today.toTheme(), t.candidates, t.propertyKeys, t.myVote.orEmpty(), t.myProposal.orEmpty())
        } ?: throw DinizFailure.Unavailable
        401 -> throw DinizFailure.NotSignedIn
        403, 404, 409 -> throw DinizFailure.Rejected(errorMessage() ?: tr("Action refusée."))
        else -> throw DinizFailure.Unavailable
    }

    private fun Response<BattleOut>.toBattleOrThrow(): Battle = when (code()) {
        200, 201 -> body()?.toBattle() ?: throw DinizFailure.Unavailable
        401 -> throw DinizFailure.NotSignedIn
        403, 404, 409 -> throw DinizFailure.Rejected(errorMessage() ?: tr("Action refusée."))
        else -> throw DinizFailure.Unavailable
    }
}

/** Les duels de l'arène demandés à chaque fois : la suite vient en redemandant au bout. */
private const val ARENA_PAGE = 10

private fun BattleOut.toBattle(): Battle {
    val ends = Instant.parse(endsAt)
    val tag = BattleTag(id, theme, entriesCount, ends)
    return Battle(
        id = id,
        domain = domain.toDomain(),
        theme = theme,
        status = BattleStatus.entries.firstOrNull { it.name.equals(status, ignoreCase = true) } ?: BattleStatus.PENDING,
        endsAt = ends,
        challengerName = challenger.displayName,
        participantsCount = participantsCount,
        entriesCount = entriesCount,
        myRole = BattleRole.entries.firstOrNull { it.name.equals(myRole, ignoreCase = true) } ?: BattleRole.NONE,
        myEntrySent = myEntrySent,
        entries = propertyEntries.map { e ->
            BattleEntry(
                work = e.content.toWork(e.author.displayName, e.author.handle, e.aura, tag),
                position = e.position,
                revealed = e.revealed,
                authorName = e.author.displayName,
                sharePercent = e.sharePercent,
                rank = e.rank,
                stake = e.stake,
                points = e.points ?: 0,
                mine = e.mine ?: false,
                livePercent = e.livePercent ?: 0.0,
            )
        },
        kind = kind.orEmpty(),
        phase = DuelPhase.entries.firstOrNull { it.value == phase },
        voteStartsAt = runCatching { Instant.parse(voteStartsAt) }.getOrNull(),
        round = round ?: 0,
        score = score.orEmpty(),
        opponent = opponent?.firstOrNull()?.toPerson(),
        rematch = DuelRematch.entries.firstOrNull { it.value == rematch },
        myFlair = myFlair ?: false,
        featured = featured ?: false,
        withdrawnBy = withdrawnBy.orEmpty(),
    )
}

private fun PersonOut.toPerson() = BattlePerson(displayName, handle, mediaUrl(avatarUrl))

private fun SeasonRowOut.toRow() = SeasonRow(rank, person.toPerson(), wins, losses)

private fun ThemeOut.toTheme() = DuelTheme(domain.toDomain(), theme, free ?: false, Instant.parse(endsAt))
