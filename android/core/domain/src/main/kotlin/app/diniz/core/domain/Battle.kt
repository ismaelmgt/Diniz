package app.diniz.core.domain

import java.time.Instant

enum class BattleStatus { PENDING, ACTIVE, CLOSED, CANCELLED }

/** Place de l'utilisateur dans une battle. */
enum class BattleRole { NONE, INVITED, PARTICIPANT }

enum class BattleScope { ACTIVE, INVITATIONS, RESULTS, MINE }

/** Bandeau de battle affiché sur une œuvre du fil. */
data class BattleTag(val battleId: String, val theme: String, val entriesCount: Int, val endsAt: Instant)

/** Participation : anonyme tant que la battle n'est pas clôturée. */
data class BattleEntry(
    val work: Work,
    val position: Int,
    val revealed: Boolean,
    val authorName: String,
    val sharePercent: Double,
    val rank: Int,
    val stake: Double,
    /** Aura reçue pendant le vote, affichée à la fin (0 avant). */
    val points: Int = 0,
    /** Ma propre participation : je la reconnais, les autres non. */
    val mine: Boolean = false,
    /** La tendance : pendant le vote, sa part de l'aura jusqu'ici, montrée seulement une fois mon aura donnée (0 sinon). */
    val livePercent: Double = 0.0,
)

/** Où en est un duel de la version D : un thème, deux œuvres, le public choisit avec son aura. */
enum class DuelPhase(val value: String) {
    /** « Jouer » : on cherche un adversaire de mon niveau. */
    WAITING("waiting"),
    /** Un défi attend la réponse de l'autre. */
    INVITED("invited"),
    /** 24 h pour créer, sous scellé. */
    CREATING("creating"),
    /** L'arène : DINIZ a monté le duel ; l'heure où chaque artiste peut retirer son œuvre, avant le vote. */
    ANNOUNCED("announced"),
    /** 24 h de vote, sans nom. */
    VOTING("voting"),
    CLOSED("closed"),
    CANCELLED("cancelled"),
}

/** Ce que je peux lancer après la fin d'un duel. */
enum class DuelRematch(val value: String) { REVENGE("revenge"), BELLE("belle") }

/** Une personne dans un duel (adversaire, classement). */
data class BattlePerson(val name: String, val handle: String, val avatarUrl: String?)

data class Battle(
    val id: String,
    val domain: ArtDomain,
    val theme: String,
    val status: BattleStatus,
    val endsAt: Instant,
    val challengerName: String,
    val participantsCount: Int,
    val entriesCount: Int,
    val myRole: BattleRole,
    val myEntrySent: Boolean,
    val entries: List<BattleEntry>,
    // Version D (vides pour une battle d'avant) :
    /** play, challenge, revenge, belle, final ; vide : une battle d'avant la version D. */
    val kind: String = "",
    val phase: DuelPhase? = null,
    val voteStartsAt: Instant? = null,
    /** 1, 2 (la revanche), 3 (la belle). */
    val round: Int = 0,
    /** Le score de la série pour un participant : [moi, l'adversaire] ; vide sinon. */
    val score: List<Int> = emptyList(),
    val opponent: BattlePerson? = null,
    val rematch: DuelRematch? = null,
    /** Spectateur : j'avais soutenu l'œuvre gagnante (+1 flair). */
    val myFlair: Boolean = false,
    /** Le duel à la une du jour. */
    val featured: Boolean = false,
    /** Duel annulé par un désistement : l'identifiant de qui s'est retiré ; vide sinon. */
    val withdrawnBy: String = "",
) {
    /** Un duel de la version D (sinon, une battle d'avant, de 2 à 10 créateurs). */
    val isDuel: Boolean get() = kind.isNotEmpty()

    /** Un duel de l'arène : monté par DINIZ entre deux œuvres ouvertes aux battles. */
    val isArena: Boolean get() = kind == "arena"
}

interface BattleRepository {
    /** [domain] limite aux battles d'un salon ; `null` pour tous. */
    suspend fun battles(scope: BattleScope, domain: ArtDomain?): List<Battle>
    suspend fun battle(id: String): Battle
    suspend fun respond(battleId: String, accept: Boolean): Battle
    suspend fun submitEntry(battleId: String, title: String, media: MediaUpload): Battle
    /** Défier une personne en duel dans un salon ; [theme] vide : le thème du jour du salon. */
    suspend fun duel(domain: ArtDomain, handle: String, theme: String): Battle
    suspend fun home(domain: ArtDomain): DuelsHome
    /** « Jouer » : un adversaire de mon niveau sur le thème du jour, ou l'attente du premier qui convient. */
    suspend fun play(domain: ArtDomain): Battle
    /** La revanche, puis la belle à 1 partout. */
    suspend fun rematch(battleId: String): Battle
    /** Se désister tant que le vote n'a pas commencé (forfait si l'adversaire a déjà envoyé son œuvre). */
    suspend fun withdraw(battleId: String): Battle
    suspend fun season(domain: ArtDomain): DuelSeason
    suspend fun themes(domain: ArtDomain): DuelThemes
    suspend fun voteTheme(domain: ArtDomain, key: String): DuelThemes
    /** Proposer un thème pour demain (un par personne et par jour). */
    suspend fun proposeTheme(domain: ArtDomain, theme: String): DuelThemes
    /** L'arène : les duels au vote que DINIZ a montés, d'un salon ou de tous ([domain] `null`). */
    suspend fun arena(domain: ArtDomain?): List<Battle>
}

/** Le thème du jour d'un salon : proposé la veille par ses membres ; sans proposition, le jour est à thème libre. */
data class DuelTheme(val domain: ArtDomain, val theme: String, val isFree: Boolean, val endsAt: Instant)

/** Le thème du jour et les thèmes proposés pour demain, les plus soutenus d'abord ; [keys] sont ce qu'on envoie pour voter. */
data class DuelThemes(
    val today: DuelTheme,
    val candidates: List<String>,
    val keys: List<String>,
    val myVote: String,
    /** Le thème que j'ai proposé pour demain ; vide : aucun (je peux encore en proposer un). */
    val myProposal: String,
)

/** Une ligne du classement de la saison. */
data class SeasonRow(val rank: Int, val person: BattlePerson, val wins: Int, val losses: Int)

/** La saison d'un salon : son classement, ma place, mon flair, la finale de la saison passée. */
data class DuelSeason(
    val domain: ArtDomain,
    val name: String,
    val endsAt: Instant,
    val finalists: Int,
    val ranking: List<SeasonRow>,
    val me: SeasonRow?,
    val flair: Int,
    val final: List<Battle>,
)

/** L'onglet Battles : le thème du jour, le duel à la une, mes duels, ma place. */
data class DuelsHome(
    val theme: DuelTheme,
    val featured: Battle?,
    val mine: List<Battle>,
    /** Duels au vote que je n'ai pas encore soutenus. */
    val toVote: Int,
    val season: SeasonRow?,
    val seasonName: String,
)

/** Battles : lecture, défi, réponse et participation. Les règles (anonymat, proches, clôture) sont côté serveur. */
class LoadBattles(private val repository: BattleRepository) {
    suspend operator fun invoke(scope: BattleScope, domain: ArtDomain? = null): List<Battle> = repository.battles(scope, domain)
}

class LoadBattle(private val repository: BattleRepository) {
    suspend operator fun invoke(id: String): Battle = repository.battle(id)
}

class RespondToBattle(private val repository: BattleRepository) {
    suspend operator fun invoke(battleId: String, accept: Boolean): Battle = repository.respond(battleId, accept)
}

class SubmitBattleEntry(private val repository: BattleRepository) {
    suspend operator fun invoke(battleId: String, title: String, media: MediaUpload): Battle =
        repository.submitEntry(battleId, title, media)
}

/** Version D des battles : l'onglet, jouer, défier, la revanche, la saison et le thème de demain. */
class ManageDuels(private val repository: BattleRepository) {
    suspend fun home(domain: ArtDomain): DuelsHome = repository.home(domain)
    suspend fun play(domain: ArtDomain): Battle = repository.play(domain)
    /** [theme] : le thème choisi par qui défie ; vide, le thème du jour du salon. */
    suspend fun duel(domain: ArtDomain, handle: String, theme: String = ""): Battle = repository.duel(domain, handle, theme)
    suspend fun rematch(battleId: String): Battle = repository.rematch(battleId)
    suspend fun withdraw(battleId: String): Battle = repository.withdraw(battleId)
    suspend fun battle(id: String): Battle = repository.battle(id)
    suspend fun respond(battleId: String, accept: Boolean): Battle = repository.respond(battleId, accept)
    suspend fun season(domain: ArtDomain): DuelSeason = repository.season(domain)
    suspend fun themes(domain: ArtDomain): DuelThemes = repository.themes(domain)
    suspend fun voteTheme(domain: ArtDomain, key: String): DuelThemes = repository.voteTheme(domain, key)
    suspend fun proposeTheme(domain: ArtDomain, theme: String): DuelThemes = repository.proposeTheme(domain, theme)
    suspend fun arena(domain: ArtDomain?): List<Battle> = repository.arena(domain)
}
