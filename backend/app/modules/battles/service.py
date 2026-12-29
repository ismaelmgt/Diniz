import builtins
import hashlib
import uuid
from datetime import UTC, date, datetime, time, timedelta

from sqlalchemy.ext.asyncio import AsyncSession

from app.core.config import Settings
from app.core.errors import ConflictError, NotFoundError, RuleViolationError
from app.core.i18n import tr
from app.modules.aura import rules
from app.modules.aura.service import AuraService
from app.modules.battles import rules as duel_rules
from app.modules.battles.models import (
    Battle,
    BattleDuel,
    BattleParticipant,
    BattleTheme,
    BattleThemeProposal,
    BattleThemeVote,
)
from app.modules.battles.repository import BattleRepository
from app.modules.battles.schemas import (
    BattleEntryOut,
    BattleHomeOut,
    BattleOut,
    BattleResultOut,
    BattleScope,
    ChallengeIn,
    EntryIn,
    JudgedOut,
    PersonOut,
    SeasonOut,
    SeasonRowOut,
    ThemeOut,
    ThemesOut,
)
from app.modules.content.service import ContentService
from app.modules.follows.service import FollowService
from app.modules.identity.schemas import AccountOut, ChallengePolicy
from app.modules.identity.service import IdentityService
from app.modules.meanings.service import MeaningService
from app.modules.notifications.service import NotificationService
from app.modules.screening.gate import Gate
from app.shared.domains import ArtDomain

DURATIONS = (24, 48, 72)
MAX_PARTICIPANTS = 10
CHALLENGE_COOLDOWN_DAYS = 30
ANONYMOUS = PersonOut(handle="", display_name="Participation anonyme")
RECENT_DAYS = 7  # un duel fini reste une semaine dans « Tes duels »
INVITE_HOURS = 24  # un défi sans réponse, ou un « Jouer » sans adversaire, s'annule au bout de 24 h
SEASON_TOP = 20
JUDGED_DAYS = 30  # « Tes jugements » : les duels de ces 30 derniers jours
ARENA_SHOWN = 30  # duels de l'arène servis d'un coup (l'app 1.0 ; l'app d'aujourd'hui demande des pages de 10)
# Dernier passage sur le stock de chaque salon (par processus) : la boucle de fond et les lectures se le partagent.
_ARENA_TICKED: dict[str, datetime] = {}
_EVER = datetime(2000, 1, 1, tzinfo=UTC)  # « depuis toujours »


def now() -> datetime:
    """Horloge du module (remplacée dans les tests pour simuler l'échéance d'une battle)."""
    return datetime.now(UTC)


def rotation(viewer: AccountOut | None, battle_id: uuid.UUID, n: int) -> int:
    """Décalage de l'ordre tournant : chaque spectateur voit les participations dans un ordre différent."""
    if n == 0:
        return 0
    seed = f"{viewer.id if viewer else 'anonyme'}:{battle_id}".encode()
    return int(hashlib.sha256(seed).hexdigest(), 16) % n


def _midnight_after(day: date) -> datetime:
    return datetime.combine(day + timedelta(days=1), time(0), UTC)


def _show(theme: str) -> str:
    """Le thème d'un duel tel qu'on l'affiche : écrit par un membre, ou « Thème libre » un jour sans thème."""
    return theme or tr("Thème libre")


class BattleService:
    def __init__(
        self,
        battles: BattleRepository,
        contents: ContentService,
        aura: AuraService,
        identity: IdentityService,
        notifications: NotificationService,
        follows: FollowService,
        gate: Gate | None = None,
        meanings: MeaningService | None = None,
        meaning_min: float = 0.65,
        tick_every: timedelta = duel_rules.ARENA_TICK_EVERY,
    ) -> None:
        self._gate = gate
        self._tick_every = tick_every
        self._meanings = meanings
        self._meaning_min = meaning_min
        self._notifications = notifications
        self._follows = follows
        self._battles = battles
        self._contents = contents
        self._aura = aura
        self._identity = identity

    @classmethod
    def for_session(cls, session: AsyncSession, settings: Settings) -> "BattleService":
        return cls(
            BattleRepository(session),
            ContentService.for_session(session, settings),
            AuraService.for_session(session, settings),
            IdentityService.for_session(session),
            NotificationService.for_session(session),
            FollowService.for_session(session),
            Gate(settings),
            MeaningService.for_session(session, settings),
            settings.arena_meaning_min,
            # En essai, chaque lecture de l'arène revoit le stock (pas de boucle de fond, l'horloge saute).
            timedelta(0) if settings.environment == "test" else duel_rules.ARENA_TICK_EVERY,
        )

    # ------------------------------------------------------------------ défi (battles d'avant la D, de 2 à 10)
    async def challenge(self, challenger: AccountOut, data: ChallengeIn) -> BattleOut:
        if data.duration_hours not in DURATIONS:
            raise RuleViolationError("Durée possible : 24, 48 ou 72 heures.")
        handles = list(dict.fromkeys(h.strip().lower() for h in data.invitees if h.strip()))
        if challenger.handle in handles:
            raise RuleViolationError("On ne peut pas se défier soi-même.")
        if not 1 <= len(handles) <= MAX_PARTICIPANTS - 1:
            raise RuleViolationError("Une battle réunit de 2 à 10 créateurs.")
        invitees = [await self._identity.get_visible_by_handle(h) for h in handles]
        for invitee in invitees:
            await self._can_challenge(challenger, invitee)
        if self._gate is not None and (refusal := await self._gate.text_refusal(data.theme)):
            raise RuleViolationError(refusal)
        since = now() - timedelta(days=CHALLENGE_COOLDOWN_DAYS)
        for invitee in invitees:
            if await self._battles.recent_challenges(challenger.id, invitee.id, since):
                raise RuleViolationError(tr("Tu as déjà défié {name} ce mois-ci.", name=invitee.display_name))
        participants = [BattleParticipant(account_id=challenger.id, response="accepted")]
        participants += [BattleParticipant(account_id=i.id, response="pending") for i in invitees]
        battle = await self._battles.create(
            Battle(
                domain=data.domain.value,
                theme=data.theme.strip(),
                created_by=challenger.id,
                duration_hours=data.duration_hours,
            ),
            participants,
        )
        await self._notifications.challenged([i.id for i in invitees], challenger.id, battle.id, battle.theme)
        return await self._out(battle, challenger)

    async def _can_challenge(self, challenger: AccountOut, invitee: AccountOut) -> None:
        if await self._follows.separated(challenger.id, invitee.id):
            raise NotFoundError(tr("Aucun compte « {handle} ».", handle=invitee.handle))
        policy = await self._identity.challenge_policy(invitee.id)
        if policy is ChallengePolicy.NOBODY or (
            policy is ChallengePolicy.CLOSE and not await self._follows.is_following(challenger.id, invitee.id)
        ):
            raise RuleViolationError(tr("{name} n'accepte pas de défi de ta part.", name=invitee.display_name))

    async def respond(self, account: AccountOut, battle_id: uuid.UUID, accept: bool) -> BattleOut:
        battle = await self._refresh(await self._get(battle_id))
        mine = await self._participant(battle, account)
        if battle.status != "pending" or mine.response != "pending":
            raise ConflictError("Cette invitation n'attend plus de réponse.")
        mine.response = "accepted" if accept else "declined"
        everyone = await self._battles.participants(battle.id)
        if all(p.response != "pending" for p in everyone):
            accepted = sum(p.response == "accepted" for p in everyone)
            if accepted >= 2:
                duel = await self._battles.duel(battle.id)
                if duel is not None:
                    self._start(battle, duel, now())
                else:
                    start = now()
                    battle.status, battle.starts_at = "active", start
                    battle.ends_at = start + timedelta(hours=battle.duration_hours)
            else:
                battle.status = "cancelled"
        await self._battles.save()
        return await self._out(battle, account)

    async def submit_entry(self, account: AccountOut, battle_id: uuid.UUID, data: EntryIn) -> BattleOut:
        battle = await self._refresh(await self._get(battle_id))
        mine = await self._participant(battle, account)
        if mine.response != "accepted":
            raise RuleViolationError("Seuls les créateurs qui ont accepté le défi peuvent participer.")
        if battle.status != "active" or not await self._creating(battle):
            raise RuleViolationError("Cette battle n'est pas en cours.")
        if mine.content_id is not None:
            raise ConflictError("Ta participation est déjà envoyée.")
        if self._gate is not None and (refusal := await self._gate.text_refusal(data.title)):
            raise RuleViolationError(refusal)
        entry = await self._contents.publish_battle_entry(
            account.id, battle.id, ArtDomain(battle.domain), data.title, uuid.UUID(data.media_id)
        )
        mine.content_id = entry.id
        await self._vote_when_both_sent(battle)
        await self._battles.save()
        return await self._out(battle, account)

    # ------------------------------------------------------------------ version D : jouer, défier, revanche
    async def play(self, viewer: AccountOut, domain: ArtDomain) -> BattleOut:
        """« Jouer » : un adversaire de mon niveau, sur le thème du jour du salon. S'il n'y en a pas encore, j'attends
        (24 h au plus) et le premier qui convient me rejoint."""
        at = now()
        season = duel_rules.season_of(at)
        mine = await self._battles.rating(viewer.id, domain.value, season.key)
        level = mine.rating if mine else duel_rules.START_RATING
        best: tuple[float, Battle, uuid.UUID] | None = None
        absent = await self._identity.absent_ids()
        for battle, waiting_id in await self._battles.waiting_players(domain.value):
            if waiting_id in absent:
                continue  # jamais d'adversaire absent : sa recherche s'annulera d'elle-même au bout de 24 h
            await self._refresh(battle)
            if battle.status != "pending":
                continue
            if waiting_id == viewer.id:
                return await self._out(battle, viewer)  # déjà en recherche : la même attente
            if await self._follows.separated(viewer.id, waiting_id):
                continue
            theirs = await self._battles.rating(waiting_id, domain.value, season.key)
            other = theirs.rating if theirs else duel_rules.START_RATING
            if duel_rules.can_pair(level, other, at - battle.created_at):
                gap = abs(level - other)
                if best is None or gap < best[0]:
                    best = (gap, battle, waiting_id)
        if best is not None:
            _, battle, waiting_id = best
            await self._battles.add_participant(
                BattleParticipant(battle_id=battle.id, account_id=viewer.id, response="accepted")
            )
            duel = await self._battles.duel(battle.id)
            assert duel is not None
            self._start(battle, duel, at)
            await self._battles.save()
            await self._notifications.duel_started(waiting_id, viewer.id, battle.id, _show(battle.theme))
            return await self._out(battle, viewer)
        theme = await self._theme_of(domain.value, at)
        battle = await self._battles.create(
            Battle(domain=domain.value, theme=theme, created_by=viewer.id, duration_hours=duel_rules.CREATE_HOURS),
            [BattleParticipant(account_id=viewer.id, response="accepted")],
        )
        await self._battles.add_duel(
            BattleDuel(battle_id=battle.id, kind="play", series_id=battle.id, round=1, season=season.key)
        )
        return await self._out(battle, viewer)

    async def withdraw(self, viewer: AccountOut, battle_id: uuid.UUID) -> BattleOut:
        """Se désister tant que le vote n'a pas commencé. Pendant la recherche ou le défi, le duel s'annule ; pendant la
        création aussi, sauf si l'adversaire a déjà envoyé son œuvre : il gagne alors par forfait."""
        battle = await self._refresh(await self._get(battle_id))
        duel = await self._battles.duel(battle.id)
        if duel is None:
            raise RuleViolationError("On ne peut se désister que d'un duel.")
        mine = await self._participant(battle, viewer)
        phase = self._phase(battle, duel, now())
        if phase == "voting":
            raise ConflictError("Le vote a commencé : on ne peut plus se désister.")
        if phase in ("closed", "cancelled"):
            raise ConflictError("Ce duel est terminé.")
        if duel.kind == "arena":
            # L'arène : l'artiste retire son œuvre avant le vote. Le duel s'annule sans perdant ni forfait, et DINIZ
            # ne remet plus cette œuvre en battle. L'autre artiste n'en est pas prévenu (il ne savait pas contre qui).
            mine.response = "withdrawn"
            battle.status = "cancelled"
            await self._battles.save()
            if mine.content_id is not None:
                await self._contents.close_to_battles(mine.content_id)
            return await self._out(battle, viewer)
        everyone = await self._battles.participants(battle.id)
        other = next((p for p in everyone if p.account_id != viewer.id and p.response != "declined"), None)
        won = False
        if phase == "creating" and other is not None and other.content_id is not None:
            other.share, mine.share = 1.0, 0.0
            await self._finish(battle, duel, [other, mine], forfeit=True)
            won = True
        else:
            # « withdrawn » : on sait ensuite qui s'est retiré (l'écran le dit, au lieu de « personne n'est venu »).
            mine.response = "withdrawn"
            battle.status = "cancelled"
            await self._battles.save()
        if other is not None:
            await self._notifications.duel_withdrawn(
                other.account_id, viewer.id, battle.id, _show(battle.theme), won=won
            )
        return await self._out(battle, viewer)

    async def duel(self, viewer: AccountOut, domain: ArtDomain, handle: str, theme: str = "") -> BattleOut:
        """« Défier » : la personne de mon choix, sur le thème que j'écris (sinon celui du jour du salon). Le duel
        commence quand elle accepte."""
        opponent = await self._identity.get_visible_by_handle(handle.strip().lstrip("@").lower())
        if opponent.id == viewer.id:
            raise RuleViolationError("On ne peut pas se défier soi-même.")
        await self._can_challenge(viewer, opponent)
        since = now() - timedelta(days=CHALLENGE_COOLDOWN_DAYS)
        if await self._battles.recent_challenges(viewer.id, opponent.id, since):
            raise RuleViolationError(tr("Tu as déjà défié {name} ce mois-ci.", name=opponent.display_name))
        at = now()
        chosen = duel_rules.clean_theme(theme)
        if chosen:
            await self._check_theme(chosen)
        else:
            chosen = await self._theme_of(domain.value, at)
        battle = await self._new_duel(domain.value, chosen, viewer.id, opponent.id, "challenge", None, 1)
        await self._notifications.challenged([opponent.id], viewer.id, battle.id, _show(battle.theme))
        return await self._out(battle, viewer)

    async def rematch(self, viewer: AccountOut, battle_id: uuid.UUID) -> BattleOut:
        """La revanche (le perdant du premier duel), puis la belle à 1 partout : même thème, même rythme."""
        battle = await self._refresh(await self._get(battle_id))
        duel = await self._battles.duel(battle.id)
        if duel is None:
            raise NotFoundError("Ce duel n'existe pas.")
        await self._participant(battle, viewer)
        offer = await self._rematch_offer(battle, duel, viewer)
        if not offer:
            raise RuleViolationError("Pas de revanche possible pour ce duel.")
        for later, later_duel in await self._battles.series(duel.series_id):
            if later_duel.round > duel.round and later.status != "cancelled":
                return await self._out(later, viewer)  # déjà lancée : la même
        opponent_id = next(
            p.account_id for p in await self._battles.participants(battle.id) if p.account_id != viewer.id
        )
        new = await self._new_duel(
            battle.domain, battle.theme, viewer.id, opponent_id, offer, duel.series_id, duel.round + 1
        )
        await self._notifications.challenged([opponent_id], viewer.id, new.id, _show(new.theme))
        return await self._out(new, viewer)

    async def _new_duel(
        self,
        domain: str,
        theme: str,
        challenger_id: uuid.UUID,
        opponent_id: uuid.UUID,
        kind: str,
        series_id: uuid.UUID | None,
        round_: int,
    ) -> Battle:
        battle = await self._battles.create(
            Battle(domain=domain, theme=theme, created_by=challenger_id, duration_hours=duel_rules.CREATE_HOURS),
            [
                BattleParticipant(account_id=challenger_id, response="accepted"),
                BattleParticipant(account_id=opponent_id, response="pending"),
            ],
        )
        await self._battles.add_duel(
            BattleDuel(
                battle_id=battle.id,
                kind=kind,
                series_id=series_id or battle.id,
                round=round_,
                season=duel_rules.season_of(now()).key,
            )
        )
        return battle

    @staticmethod
    def _start(battle: Battle, duel: BattleDuel, at: datetime) -> None:
        """Le duel commence : 24 h pour créer, puis 24 h pour voter."""
        battle.status, battle.starts_at = "active", at
        duel.vote_starts_at = at + timedelta(hours=duel_rules.CREATE_HOURS)
        battle.ends_at = duel.vote_starts_at + timedelta(hours=duel_rules.VOTE_HOURS)

    async def _rematch_offer(self, battle: Battle, duel: BattleDuel, viewer: AccountOut) -> str:
        """Ce que ce participant peut lancer après la fin : la revanche s'il a perdu le premier duel, la belle à 1-1.
        Jamais dans l'arène : les deux œuvres y sont tirées par le sens, sans adversaire choisi à défier de nouveau."""
        if battle.status != "closed" or duel.kind in ("final", "arena"):
            return ""
        mine, theirs = await self._series_score(duel.series_id, viewer.id)
        if duel.round == 1 and theirs == 1 and mine == 0:
            return "revenge"
        if duel.round == 2 and mine == 1 and theirs == 1:
            return "belle"
        return ""

    async def _series_score(self, series_id: uuid.UUID, account_id: uuid.UUID) -> tuple[int, int]:
        mine = theirs = 0
        for battle, _ in await self._battles.series(series_id):
            if battle.status != "closed":
                continue
            winners = [p for p in await self._battles.participants(battle.id) if p.rank == 1]
            if len(winners) != 1:
                continue  # égalité : personne ne marque
            if winners[0].account_id == account_id:
                mine += 1
            else:
                theirs += 1
        return mine, theirs

    # ------------------------------------------------------------------ version D : la participation (studio)
    async def entry_domain(self, author_id: uuid.UUID, battle_id: uuid.UUID) -> str:
        """Vérifie qu'une œuvre du studio peut devenir ma participation à ce duel ; rend le salon du duel."""
        battle = await self._refresh(await self._get(battle_id))
        mine = next((p for p in await self._battles.participants(battle.id) if p.account_id == author_id), None)
        if mine is None or mine.response != "accepted":
            raise RuleViolationError("Seuls les créateurs du duel peuvent y participer.")
        if battle.status != "active" or not await self._creating(battle):
            raise RuleViolationError("Le temps de création de ce duel est fini.")
        if mine.content_id is not None:
            raise ConflictError("Ta participation est déjà envoyée.")
        return battle.domain

    async def attach_entry(self, author_id: uuid.UUID, battle_id: uuid.UUID, content_id: uuid.UUID) -> None:
        await self.entry_domain(author_id, battle_id)
        battle = await self._get(battle_id)
        for p in await self._battles.participants(battle.id):
            if p.account_id == author_id:
                p.content_id = content_id
        await self._vote_when_both_sent(battle)
        await self._battles.save()

    async def _vote_when_both_sent(self, battle: Battle) -> None:
        """Les deux œuvres sont là avant la fin des 24 h de création : le vote commence tout de suite, pour 24 h.
        Personne n'attend une échéance qui ne sert plus à rien."""
        duel = await self._battles.duel(battle.id)
        if duel is None or duel.vote_starts_at is None:
            return
        participants = await self._battles.participants(battle.id)
        if len(participants) == 2 and all(p.content_id is not None for p in participants):
            at = now()
            if at < duel.vote_starts_at:
                duel.vote_starts_at = at
                battle.ends_at = at + timedelta(hours=duel_rules.VOTE_HOURS)

    async def _creating(self, battle: Battle) -> bool:
        duel = await self._battles.duel(battle.id)
        return duel is None or duel.vote_starts_at is None or now() < duel.vote_starts_at

    # ------------------------------------------------------------------ version D : le thème du jour
    async def _theme_of(self, domain: str, at: datetime) -> str:
        """Le thème du jour du salon : la proposition de la veille la plus soutenue ; "" (thème libre) sans proposition.
        Fixé à la première lecture du jour."""
        day = at.date().isoformat()
        found = await self._battles.theme(domain, day)
        if found is not None:
            return found.theme
        proposals = [p.theme for p in await self._battles.theme_proposals(domain, day)]
        theme = duel_rules.chosen(await self._battles.theme_votes(domain, day), proposals)
        saved = await self._battles.add_theme(BattleTheme(domain=domain, day=day, theme=theme))
        return saved.theme

    async def _check_theme(self, theme: str) -> None:
        """Un thème écrit par un membre (proposition, défi) : de 2 à 80 caractères, et passé au filtre des textes."""
        if not duel_rules.THEME_MIN <= len(theme) <= duel_rules.THEME_MAX:
            raise RuleViolationError("Un thème fait de 2 à 80 caractères.")
        if self._gate is not None and (refusal := await self._gate.text_refusal(theme)):
            raise RuleViolationError(refusal)

    def _theme_out(self, domain: ArtDomain, theme: str, at: datetime) -> ThemeOut:
        return ThemeOut(domain=domain, theme=_show(theme), free=not theme, ends_at=_midnight_after(at.date()))

    async def themes(self, viewer: AccountOut | None, domain: ArtDomain) -> ThemesOut:
        """Le thème du jour et les thèmes proposés pour demain, les plus soutenus d'abord (sans compteur de voix)."""
        at = now()
        theme = await self._theme_of(domain.value, at)
        tomorrow = (at.date() + timedelta(days=1)).isoformat()
        proposals = await self._battles.theme_proposals(domain.value, tomorrow)
        votes = await self._battles.theme_votes(domain.value, tomorrow)
        shown = duel_rules.ranked(votes, [p.theme for p in proposals])[: duel_rules.SHOWN_PROPOSALS]
        vote = await self._battles.my_theme_vote(domain.value, tomorrow, viewer.id) if viewer else None
        proposal = next((p.theme for p in proposals if viewer and p.account_id == viewer.id), "")
        # Mon vote et ma proposition restent à l'écran, même hors des plus soutenus.
        shown += [t for t in dict.fromkeys((vote.theme if vote else "", proposal)) if t and t not in shown]
        return ThemesOut(
            today=self._theme_out(domain, theme, at),
            candidates=shown,
            keys=shown,
            my_vote=vote.theme if vote else "",
            my_proposal=proposal,
        )

    async def propose_theme(self, viewer: AccountOut, domain: ArtDomain, text: str) -> ThemesOut:
        """Proposer un thème pour demain, un par personne et par jour ; le proposer, c'est aussi le soutenir (si je n'ai
        pas encore voté). Déjà proposé par quelqu'un : je le soutiens, sans doublon."""
        theme = duel_rules.clean_theme(text)
        tomorrow = (now().date() + timedelta(days=1)).isoformat()
        proposals = await self._battles.theme_proposals(domain.value, tomorrow)
        if any(p.account_id == viewer.id for p in proposals):
            raise RuleViolationError("Tu as déjà proposé un thème pour demain.")
        if (same := next((p.theme for p in proposals if duel_rules.same_theme(p.theme, theme)), None)) is not None:
            return await self.vote_theme(viewer, domain, same)
        await self._check_theme(theme)
        await self._battles.add_theme_proposal(
            BattleThemeProposal(domain=domain.value, day=tomorrow, theme=theme, account_id=viewer.id)
        )
        if await self._battles.my_theme_vote(domain.value, tomorrow, viewer.id) is None:
            await self._battles.add_theme_vote(
                BattleThemeVote(domain=domain.value, day=tomorrow, theme=theme, account_id=viewer.id)
            )
        return await self.themes(viewer, domain)

    async def vote_theme(self, viewer: AccountOut, domain: ArtDomain, theme: str) -> ThemesOut:
        """Mon vote pour le thème de demain, parmi les propositions du salon ; on peut changer d'avis jusqu'à minuit."""
        tomorrow = (now().date() + timedelta(days=1)).isoformat()
        proposals = await self._battles.theme_proposals(domain.value, tomorrow)
        match = next((p.theme for p in proposals if duel_rules.same_theme(p.theme, theme)), None)
        if match is None:
            raise RuleViolationError("Ce thème n'est pas proposé pour demain.")
        mine = await self._battles.my_theme_vote(domain.value, tomorrow, viewer.id)
        if mine is None:
            await self._battles.add_theme_vote(
                BattleThemeVote(domain=domain.value, day=tomorrow, theme=match, account_id=viewer.id)
            )
        else:
            mine.theme = match
            await self._battles.save()
        return await self.themes(viewer, domain)

    # ------------------------------------------------------------------ version D : l'onglet, la saison
    async def home(self, viewer: AccountOut | None, domain: ArtDomain) -> BattleHomeOut:
        at = now()
        theme = await self._theme_of(domain.value, at)
        featured = await self._featured(at)
        mine: list[BattleOut] = []
        to_vote = 0
        if viewer is not None:
            for battle in await self._battles.duels_involving(viewer.id, at - timedelta(days=RECENT_DAYS)):
                await self._refresh(battle)
                mine.append(await self._out(battle, viewer))
            for battle in await self._voting(at):
                if await self._participant_of(battle, viewer.id) is None and not await self._gave(battle, viewer.id):
                    to_vote += 1
        season = duel_rules.season_of(at)
        return BattleHomeOut(
            theme=self._theme_out(domain, theme, at),
            featured=[await self._out(featured, viewer, featured=True)] if featured else [],
            mine=mine,
            to_vote=to_vote,
            season=[row] if viewer and (row := await self._season_row(viewer, domain.value, season.key)) else [],
            season_name=tr(season.name),
        )

    async def season(self, viewer: AccountOut | None, domain: ArtDomain) -> SeasonOut:
        at = now()
        season = duel_rules.season_of(at)
        ranking = await self._battles.ranking(domain.value, season.key)
        rows = [
            SeasonRowOut(rank=i, person=await self._person(r.account_id), wins=r.wins, losses=r.losses)
            for i, r in enumerate(ranking[:SEASON_TOP], start=1)
        ]
        previous = duel_rules.previous_season(season)
        return SeasonOut(
            domain=domain,
            key=season.key,
            name=tr(season.name),
            starts_at=season.starts_at,
            ends_at=season.ends_at,
            finalists=duel_rules.FINALISTS,
            ranking=rows,
            me=[row] if viewer and (row := await self._season_row(viewer, domain.value, season.key)) else [],
            flair=await self._battles.flair_of(viewer.id) if viewer else 0,
            final=[await self._out(b, viewer) for b, _ in await self._battles.finals(domain.value, previous.key)],
        )

    async def _season_row(self, viewer: AccountOut | None, domain: str, season: str) -> SeasonRowOut | None:
        if viewer is None:
            return None
        for i, r in enumerate(await self._battles.ranking(domain, season), start=1):
            if r.account_id == viewer.id:
                return SeasonRowOut(rank=i, person=await self._person(r.account_id), wins=r.wins, losses=r.losses)
        return None

    async def _voting(self, at: datetime) -> builtins.list[Battle]:
        out = []
        for battle in await self._battles.duels_in(("active",)):
            await self._refresh(battle)
            duel = await self._battles.duel(battle.id)
            if battle.status == "active" and duel and duel.vote_starts_at and duel.vote_starts_at <= at:
                out.append(battle)
        return out

    async def _featured(self, at: datetime) -> Battle | None:
        """Le duel à la une : celui que le plus de monde a soutenu depuis le début de son vote."""
        best: tuple[int, Battle] | None = None
        for battle in await self._voting(at):
            duel = await self._battles.duel(battle.id)
            assert duel is not None and duel.vote_starts_at is not None
            entries = [p.content_id for p in await self._battles.participants(battle.id) if p.content_id]
            voters = len(await self._aura.weights_by_giver(entries, duel.vote_starts_at, battle.ends_at or at))
            if best is None or voters > best[0]:
                best = (voters, battle)
        return best[1] if best else None

    async def _public(
        self, entries: builtins.list[BattleParticipant], since: datetime, until: datetime
    ) -> dict[uuid.UUID, float]:
        """Ce que le public a donné à chaque œuvre pendant le vote, le partage de chaque juge respecté."""
        ids = [p.content_id for p in entries if p.content_id]
        return rules.duel_votes((await self._aura.votes_by_giver(ids, since, until)).values())

    async def _gave(self, battle: Battle, account_id: uuid.UUID) -> bool:
        duel = await self._battles.duel(battle.id)
        if duel is None or duel.vote_starts_at is None:
            return False
        entries = [p.content_id for p in await self._battles.participants(battle.id) if p.content_id]
        givers = await self._aura.weights_by_giver(entries, duel.vote_starts_at, battle.ends_at or now())
        return account_id in givers

    # ------------------------------------------------------------------ l'arène : DINIZ monte les duels
    async def arena_tick(self, domain: str) -> None:
        """Garde l'arène d'un salon remplie, au rythme de ceux qui jugent : Diniz ouvre des duels entre des œuvres
        ouvertes aux battles (comptes publics), une par artiste, face à un artiste de niveau proche (voir
        `rules.arena_want`). La boucle de fond le fait chaque minute pour chaque salon ; une lecture de l'arène aussi,
        au plus une fois par minute et par salon."""
        at = now()
        last = _ARENA_TICKED.get(domain)
        if last is not None and abs(at - last) < self._tick_every:
            return
        _ARENA_TICKED[domain] = at
        live = announced = 0
        busy: set[uuid.UUID] = set()
        rested: set[uuid.UUID] = set()
        faced: set[frozenset[uuid.UUID]] = set()
        voting = 0
        judged: dict[uuid.UUID, int] = {}  # duels au vote qu'un juge a déjà jugés
        lately: dict[uuid.UUID, int] = {}  # ceux qu'il a jugés la dernière heure
        for battle in await self._battles.arena_since(domain, at - duel_rules.PAIR_REST):
            await self._refresh(battle)
            players = await self._battles.participants(battle.id)
            ids = [p.account_id for p in players]
            if len(ids) == 2:
                faced.add(frozenset(ids))
            if battle.status == "active":
                live += 1
                busy.update(ids)
                duel = await self._battles.duel(battle.id)
                if duel is not None and duel.vote_starts_at is not None:
                    if at < duel.vote_starts_at:
                        announced += 1
                    else:
                        voting += 1
                        entries = [p.content_id for p in players if p.content_id]
                        # Déjà noté avant le vote, sur une autre page : le duel ne lui sera pas proposé (voir `arena`).
                        for giver in await self._aura.weights_by_giver(entries, _EVER, at):
                            judged[giver] = judged.get(giver, 0) + 1
                        since = max(duel.vote_starts_at, at - duel_rules.ARENA_PACE_WINDOW)
                        for giver in await self._aura.weights_by_giver(entries, since, at):
                            lately[giver] = lately.get(giver, 0) + 1
            if battle.created_at >= at - duel_rules.WORK_REST or battle.status == "active":
                rested.update(p.content_id for p in players if p.content_id)
        pace = max(lately.values(), default=0)
        hungry = any(voting - judged.get(giver, 0) < duel_rules.ARENA_LOW for giver in lately)
        want = duel_rules.arena_want(live, announced, pace, hungry)
        if want <= 0:
            return
        away = busy | await self._identity.absent_ids() | await self._identity.private_ids()
        briefs = [b for b in await self._contents.battle_candidates(domain) if b.creator_id not in away]
        # Avec le service de sens, deux œuvres ne se rencontrent que sur un même thème ; sans lui, le niveau seul.
        meanings: dict[uuid.UUID, tuple[float, ...]] = {}
        by_meaning = self._meanings is not None and self._meanings.enabled
        if self._meanings is not None and by_meaning:
            meanings = await self._meanings.vectors([b.id for b in briefs])
        candidates = []
        for brief in briefs:
            level = await self._battles.rating(brief.creator_id, domain, duel_rules.ARENA_LEVEL)
            candidates.append(
                duel_rules.Candidate(
                    brief.id,
                    brief.creator_id,
                    level.rating if level else duel_rules.START_RATING,
                    meanings.get(brief.id),
                )
            )
        meaning_min = self._meaning_min if by_meaning else None
        for a, b in duel_rules.arena_pairs(candidates, rested, faced, want, meaning_min):
            await self._new_arena_duel(domain, a, b, at)

    async def _new_arena_duel(
        self, domain: str, a: duel_rules.Candidate, b: duel_rules.Candidate, at: datetime
    ) -> Battle:
        """Un duel de l'arène : deux œuvres déjà publiées, le vote dans une heure (le temps pour chaque artiste de
        retirer la sienne), pour 24 h. Chacun est prévenu, sans le nom de l'autre."""
        vote = at + duel_rules.ARENA_NOTICE
        battle = await self._battles.create(
            Battle(
                domain=domain,
                theme="",
                created_by=a.creator_id,
                duration_hours=duel_rules.VOTE_HOURS,
                status="active",
                starts_at=at,
                ends_at=vote + timedelta(hours=duel_rules.VOTE_HOURS),
            ),
            [
                BattleParticipant(account_id=a.creator_id, response="accepted", content_id=a.content_id),
                BattleParticipant(account_id=b.creator_id, response="accepted", content_id=b.content_id),
            ],
        )
        await self._battles.add_duel(
            BattleDuel(
                battle_id=battle.id,
                kind="arena",
                series_id=battle.id,
                vote_starts_at=vote,
                season=duel_rules.ARENA_LEVEL,
            )
        )
        for c in (a, b):
            work = await self._contents.get(c.content_id)
            await self._notifications.arena_started(c.creator_id, battle.id, work.title)
        return battle

    async def arena(
        self, viewer: AccountOut | None, domain: ArtDomain | None, limit: int = ARENA_SHOWN
    ) -> builtins.list[BattleOut]:
        """L'arène : les duels au vote, d'un salon ou de tous, une page à la fois. Ceux que je n'ai pas encore jugés
        d'abord, les moins votés en tête (les votes ne s'éparpillent pas), puis ceux qui finissent le plus tôt ; ceux
        que j'ai jugés ensuite. Jamais les miens, ni ceux dont j'ai déjà noté une œuvre ailleurs. L'app redemande quand
        elle arrive au bout : les nouveaux duels viennent en tête, puisque les siens sont jugés."""
        for d in [domain] if domain else list(ArtDomain):
            await self.arena_tick(d.value)
        at = now()
        found: builtins.list[tuple[bool, int, datetime, Battle]] = []
        for battle in await self._battles.arena_since(domain.value if domain else None, at):
            if battle.ends_at is None or battle.ends_at <= at:
                await self._refresh(battle)
            duel = await self._battles.duel(battle.id)
            if duel is None or duel.vote_starts_at is None or self._phase(battle, duel, at) != "voting":
                continue
            players = await self._battles.participants(battle.id)
            if viewer is not None and any(p.account_id == viewer.id for p in players):
                continue
            entries = [p.content_id for p in players if p.content_id]
            givers = await self._aura.weights_by_giver(entries, duel.vote_starts_at, battle.ends_at or at)
            mine = viewer is not None and viewer.id in givers
            if viewer is not None:
                given = builtins.list((await self._aura.given_by(viewer.id, entries)).values())
                if duel_rules.judged_elsewhere(given, duel.vote_starts_at, rules.BATTLE_BUDGET):
                    continue
            found.append((mine, len(givers), battle.ends_at or at, battle))
        found.sort(key=lambda row: (row[0], 0 if row[0] else row[1], row[2]))
        return [await self._out(battle, viewer) for *_, battle in found[:limit]]

    async def judged(self, viewer: AccountOut) -> JudgedOut:
        """« Tes jugements » : les duels où j'ai donné de l'aura pendant le vote, et combien de fois j'ai vu juste."""
        results: builtins.list[BattleOut] = []
        ongoing: builtins.list[BattleOut] = []
        right = 0
        for battle in await self._battles.duels_since(now() - timedelta(days=JUDGED_DAYS)):
            await self._refresh(battle)
            if battle.status not in ("active", "closed"):
                continue
            if await self._participant_of(battle, viewer.id) is not None or not await self._gave(battle, viewer.id):
                continue
            out = await self._out(battle, viewer)
            if battle.status == "closed":
                results.append(out)
                right += out.my_flair
            else:
                ongoing.append(out)
        streak = 0
        for out in sorted(results, key=lambda r: r.ends_at, reverse=True):
            if not out.my_flair:
                break
            streak += 1
        return JudgedOut(right=right, streak=streak, total=len(results), results=results, ongoing=ongoing)

    # ------------------------------------------------------------------ lecture
    async def detail(self, battle_id: uuid.UUID, viewer: AccountOut | None) -> BattleOut:
        return await self._out(await self._refresh(await self._get(battle_id)), viewer)

    async def list(
        self, scope: BattleScope, viewer: AccountOut | None, domain: ArtDomain | None = None, limit: int | None = None
    ) -> list[BattleOut]:
        """`limit` : seulement les premières à finir (le Salon en montre trois), préparées seules."""
        if scope in (BattleScope.INVITATIONS, BattleScope.MINE):
            if viewer is None:
                return []
            responses = ("pending",) if scope is BattleScope.INVITATIONS else ("accepted",)
            battles = await self._battles.involving(viewer.id, responses)
            if scope is BattleScope.INVITATIONS:
                battles = [b for b in battles if b.status == "pending"]
        else:
            salon = domain.value if domain is not None else None
            for battle in await self._battles.by_status("active", domain=salon):
                await self._refresh(battle)
            status = "active" if scope is BattleScope.ACTIVE else "closed"
            battles = await self._battles.by_status(status, domain=salon)
        if domain is not None:
            battles = [b for b in battles if b.domain == domain.value]
        if limit is not None:
            never = datetime.max.replace(tzinfo=UTC)

            def ends(b: Battle) -> datetime:
                if b.ends_at is None:
                    return never
                return b.ends_at if b.ends_at.tzinfo else b.ends_at.replace(tzinfo=UTC)

            battles = sorted(battles, key=ends)[:limit]
        return [await self._out(b, viewer) for b in battles]

    async def count(self, scope: BattleScope, domain: ArtDomain | None = None) -> int:
        """Combien de battles en cours (ou de résultats) : un simple compte, sans les préparer."""
        status = "closed" if scope is BattleScope.RESULTS else "active"
        return await self._battles.count_by_status(status, domain.value if domain is not None else None)

    async def tag(self, battle_id: str) -> tuple[bool, BattleOut | None]:
        """Pour le fil : (participation révélée ?, battle). Une battle inconnue donne (True, None)."""
        try:
            battle = await self._refresh(await self._get(uuid.UUID(battle_id)))
        except (NotFoundError, ValueError):
            return True, None
        return battle.status == "closed", await self._out(battle, None)

    async def results_of(self, account_id: uuid.UUID) -> builtins.list[BattleResultOut]:
        """Battles clôturées d'un créateur, avec son rang (profil, palmarès)."""
        for battle in await self._battles.by_status("active"):
            await self._refresh(battle)
        results = []
        for battle, mine in await self._battles.results_of(account_id):
            entries = [p for p in await self._battles.participants(battle.id) if p.content_id is not None]
            duel = await self._battles.duel(battle.id)
            if duel is not None and duel.kind == "arena" and mine.rank != 1:
                continue  # une défaite dans l'arène ne s'affiche nulle part
            results.append(
                BattleResultOut(
                    battle_id=battle.id.hex,
                    theme=_show(battle.theme) if duel else battle.theme,
                    domain=ArtDomain(battle.domain),
                    rank=mine.rank,
                    entries_count=len(entries),
                    ended_at=battle.ends_at or battle.created_at,
                )
            )
        return results

    # ------------------------------------------------------------------ clôture
    async def _refresh(self, battle: Battle) -> Battle:
        """Fait avancer la battle à ses échéances (calcul paresseux, à la lecture)."""
        duel = await self._battles.duel(battle.id)
        if duel is not None:
            return await self._refresh_duel(battle, duel)
        if battle.status != "active" or battle.ends_at is None or now() < battle.ends_at:
            return battle
        entries = [p for p in await self._battles.participants(battle.id) if p.content_id is not None]
        if len(entries) >= 2 and battle.starts_at is not None:
            weights = await self._aura.positive_weights(
                [p.content_id for p in entries if p.content_id], battle.starts_at, battle.ends_at
            )
            total = sum(weights.values())
            for p in entries:
                assert p.content_id is not None
                p.share = weights.get(p.content_id, 0.0) / total if total > 0 else 1 / len(entries)
            for rank, p in enumerate(sorted(entries, key=lambda e: e.share, reverse=True), start=1):
                p.rank = rank
                p.stake = rules.battle_stake(p.share, len(entries))
                assert p.content_id is not None
                await self._aura.record_battle_stake(p.account_id, p.content_id, battle.domain, p.stake)
        battle.status = "closed"
        await self._battles.save()
        for p in entries:
            if p.rank:
                await self._notifications.battle_result(p.account_id, battle.id, battle.theme, p.rank)
        return battle

    async def _refresh_duel(self, battle: Battle, duel: BattleDuel) -> Battle:
        at = now()
        if battle.status == "pending":
            if at - battle.created_at >= timedelta(hours=INVITE_HOURS):
                battle.status = "cancelled"  # personne n'a répondu, ou aucun adversaire n'est venu
                await self._battles.save()
            return battle
        if battle.status != "active" or duel.vote_starts_at is None or battle.ends_at is None:
            return battle
        if at < duel.vote_starts_at:
            return battle
        everyone = await self._battles.participants(battle.id)
        entries = [p for p in everyone if p.content_id is not None]
        if len(entries) < 2:
            # La création est finie sans les deux œuvres : forfait (l'autre gagne), ou rien si personne n'a créé.
            if not entries:
                battle.status = "cancelled"
                await self._battles.save()
                return battle
            winner = entries[0]
            loser = next(p for p in everyone if p.account_id != winner.account_id)
            winner.share, loser.share = 1.0, 0.0
            await self._finish(battle, duel, [winner, loser], forfeit=True)
            return battle
        if at < battle.ends_at:
            return battle
        weights = await self._public(entries, duel.vote_starts_at, battle.ends_at)
        total = sum(weights.values())
        for p in entries:
            assert p.content_id is not None
            p.share = weights.get(p.content_id, 0.0) / total if total > 0 else 0.5
        ordered = sorted(entries, key=lambda e: e.share, reverse=True)
        await self._finish(battle, duel, ordered, forfeit=False)
        return battle

    async def _finish(
        self, battle: Battle, duel: BattleDuel, ordered: builtins.list[BattleParticipant], *, forfeit: bool
    ) -> None:
        """Clôt un duel : rangs, enjeux d'aura, niveaux et victoires de la saison, flair des spectateurs."""
        winner, loser = ordered[0], ordered[1]
        draw = not forfeit and abs(winner.share - loser.share) < 1e-9
        winner.rank, loser.rank = (1, 1) if draw else (1, 2)
        for p in ordered:
            # L'arène met en duel des œuvres sans que leur artiste l'ait demandé : rien ne s'y perd.
            p.stake = 0.0 if draw or duel.kind == "arena" else rules.battle_stake(p.share, 2)
            if p.content_id is not None and p.stake:
                await self._aura.record_battle_stake(p.account_id, p.content_id, battle.domain, p.stake)
        battle.status = "closed"
        if not draw:
            season = duel.season or duel_rules.season_of(battle.ends_at or now()).key
            won = await self._battles.rating_or_new(winner.account_id, battle.domain, season)
            lost = await self._battles.rating_or_new(loser.account_id, battle.domain, season)
            won.rating, lost.rating = duel_rules.elo(won.rating, lost.rating)
            won.wins += 1
            lost.losses += 1
        await self._battles.save()
        if not draw and not forfeit and duel.vote_starts_at is not None and battle.ends_at is not None:
            assert winner.content_id is not None and loser.content_id is not None
            players = {winner.account_id, loser.account_id}
            votes = await self._aura.votes_by_giver(
                [winner.content_id, loser.content_id], duel.vote_starts_at, battle.ends_at
            )
            nothing = (0.0, 0.0)
            backers = [
                g
                for g, given in votes.items()
                if g not in players
                and given.get(winner.content_id, nothing)[0] > given.get(loser.content_id, nothing)[0]
            ]
            await self._battles.add_flair(backers, battle.id)
        for p in ordered:
            await self._notifications.battle_result(p.account_id, battle.id, battle.theme, p.rank)

    # ------------------------------------------------------------------ outils
    async def _get(self, battle_id: uuid.UUID) -> Battle:
        battle = await self._battles.get(battle_id)
        if battle is None:
            raise NotFoundError("Cette battle n'existe pas.")
        return battle

    async def _participant(self, battle: Battle, account: AccountOut) -> BattleParticipant:
        found = await self._participant_of(battle, account.id)
        if found is None:
            raise NotFoundError("Tu ne participes pas à cette battle.")
        return found

    async def _participant_of(self, battle: Battle, account_id: uuid.UUID) -> BattleParticipant | None:
        for p in await self._battles.participants(battle.id):
            if p.account_id == account_id:
                return p
        return None

    async def _person(self, account_id: uuid.UUID) -> PersonOut:
        """Un créateur tel que les autres le voient : absent, sa place reste (classement, adversaire, auteur),
        « Compte supprimé », sans identifiant."""
        account = await self._identity.visible(account_id)
        return PersonOut(handle=account.handle, display_name=account.display_name, avatar_url=account.avatar_url)

    @staticmethod
    def _phase(battle: Battle, duel: BattleDuel, at: datetime) -> str:
        if battle.status == "pending":
            return "waiting" if duel.kind == "play" else "invited"
        if battle.status in ("closed", "cancelled"):
            return battle.status
        if duel.vote_starts_at is not None and at < duel.vote_starts_at:
            # L'arène : les deux œuvres sont là, l'heure de prévenance court avant le vote.
            return "announced" if duel.kind == "arena" else "creating"
        return "voting"

    async def _out(self, battle: Battle, viewer: AccountOut | None, *, featured: bool = False) -> BattleOut:
        duel = await self._battles.duel(battle.id)
        at = now()
        phase = self._phase(battle, duel, at) if duel else ""
        everyone = await self._battles.participants(battle.id)
        accepted = [p for p in everyone if p.response == "accepted"]
        entries = [p for p in accepted if p.content_id is not None]
        alive = await self._contents.existing([p.content_id for p in entries if p.content_id])
        entries = [p for p in entries if p.content_id in alive]  # œuvre supprimée après la clôture
        mine = next((p for p in everyone if viewer and p.account_id == viewer.id), None)
        if phase in ("creating", "waiting", "invited", "cancelled"):
            # Sous scellé : personne ne voit l'œuvre de l'autre, seulement la sienne.
            entries = [p for p in entries if mine is not None and p.account_id == mine.account_id]
        closed = battle.status == "closed"
        if closed:
            ordered = sorted(entries, key=lambda e: e.rank or len(entries) + 1)
        else:
            shift = rotation(viewer, battle.id, len(entries))
            ordered = entries[shift:] + entries[:shift]
        auras = await self._aura.summaries([p.content_id for p in ordered if p.content_id])
        points: dict[uuid.UUID, float] = {}
        # La tendance : pendant le vote, à qui a déjà donné son aura à ce duel, la part de chaque œuvre jusqu'ici.
        live: dict[uuid.UUID, float] = {}
        if phase == "voting" and viewer is not None and mine is None and await self._gave(battle, viewer.id):
            assert duel is not None and duel.vote_starts_at is not None
            weights = await self._public(ordered, duel.vote_starts_at, battle.ends_at or at)
            total = sum(weights.values())
            live = {cid: w * 100 / total for cid, w in weights.items()} if total > 0 else {}
        if closed and duel is not None and duel.vote_starts_at is not None and battle.ends_at is not None:
            points = await self._public(ordered, duel.vote_starts_at, battle.ends_at)
        entry_out = []
        for position, p in enumerate(ordered, start=1):
            assert p.content_id is not None
            entry_out.append(
                BattleEntryOut(
                    content=await self._contents.get(p.content_id),
                    aura=auras[p.content_id],
                    position=position,
                    revealed=closed,
                    author=await self._person(p.account_id) if closed else ANONYMOUS,
                    share_percent=round(p.share * 100, 1) if closed else 0.0,
                    rank=p.rank if closed else 0,
                    stake=float(rules.display_aura(rules.battle_stake_weight(p.stake))) if closed else 0.0,
                    points=rules.display_aura(points.get(p.content_id, 0.0)) if closed else 0,
                    mine=mine is not None and p.account_id == mine.account_id,
                    live_percent=round(live.get(p.content_id, 0.0), 1),
                )
            )
        role = "none"
        if mine is not None and mine.response == "pending":
            role = "invited"
        elif mine is not None and mine.response in ("accepted", "withdrawn"):
            role = "participant"
        extra: dict[str, object] = {}
        if duel is not None:
            extra = {"kind": duel.kind, "phase": phase, "round": duel.round}
            gone = next((p for p in everyone if p.response == "withdrawn"), None)
            # L'arène : qui a retiré son œuvre ne se dit qu'à lui-même (l'autre ne savait pas contre qui il jouait).
            if gone is not None and (duel.kind != "arena" or (viewer is not None and gone.account_id == viewer.id)):
                extra["withdrawn_by"] = (await self._person(gone.account_id)).handle
            if mine is not None and mine.response != "declined":
                other = next((p for p in everyone if p.account_id != mine.account_id), None)
                # L'arène : l'artiste voit l'œuvre d'en face, son nom tombe au résultat.
                hidden = duel.kind == "arena" and not closed
                extra["opponent"] = [await self._person(other.account_id)] if other and not hidden else []
                extra["score"] = list(await self._series_score(duel.series_id, mine.account_id))
                if viewer is not None:
                    extra["rematch"] = await self._rematch_offer(battle, duel, viewer)
            elif viewer is not None and closed:
                extra["my_flair"] = await self._battles.has_flair(viewer.id, battle.id)
            extra["featured"] = featured
        return BattleOut(
            id=battle.id.hex,
            domain=ArtDomain(battle.domain),
            theme=("" if duel.kind == "arena" else _show(battle.theme)) if duel else battle.theme,
            status=battle.status,
            started=battle.starts_at is not None,
            ends_at=battle.ends_at or battle.created_at,
            vote_starts_at=(duel.vote_starts_at if duel else None) or battle.created_at,
            # L'arène n'a pas de lanceur : personne ne choisit son adversaire, et aucun nom avant le résultat.
            challenger=ANONYMOUS
            if duel and duel.kind == "arena" and not closed
            else await self._person(battle.created_by),
            participants_count=len(accepted),
            entries_count=len(entries),
            my_role=role,
            my_entry_sent=mine is not None and mine.content_id is not None,
            entries=entry_out,
            **extra,
        )

    async def holds(self, account_id: uuid.UUID) -> bool:
        """Vrai si ce compte joue encore un duel ou une battle en cours (accepté, pas encore clos) : sa ligne attend
        la fin, pour qu'aucun niveau ni enjeu ne se calcule jamais sur le compte technique « Compte supprimé ». Une
        battle d'avant la D restée en attente de réponses ne le retient pas : elle ne commencera jamais sans lui."""
        for battle in await self._battles.involving(account_id, ("accepted",)):
            await self._refresh(battle)
            if battle.status == "active":
                return True
            if battle.status == "pending" and await self._battles.duel(battle.id) is not None:
                return True  # un duel en attente s'annule de lui-même au bout de 24 h
        return False

    async def locks_content(self, battle_id: str) -> bool:
        """Vrai si la battle de cette œuvre n'est pas close : l'œuvre ne peut pas être supprimée."""
        if not battle_id:
            return False
        battle = await self._battles.get(uuid.UUID(battle_id))
        return battle is not None and (await self._refresh(battle)).status in ("pending", "active")
