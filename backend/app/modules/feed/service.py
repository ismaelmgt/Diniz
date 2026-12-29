import random
import uuid
from dataclasses import dataclass
from datetime import UTC, datetime, timedelta
from enum import StrEnum
from typing import Any

from sqlalchemy.ext.asyncio import AsyncSession

from app.core.config import Settings
from app.core.errors import RuleViolationError
from app.core.i18n import N_, tr
from app.modules.aura.schemas import AuraSummary, GiftRecord
from app.modules.aura.service import AuraService
from app.modules.battles.service import BattleService
from app.modules.content.schemas import ContentBrief, ContentOut
from app.modules.content.service import ContentService
from app.modules.feed.models import FeedServing
from app.modules.feed.ranking import (
    TWIN,
    Affinity,
    Candidate,
    Reason,
    Slot,
    closeness_share,
    compose_slots,
    no_triplets,
    personal_score,
    reason,
    recent_key,
    spread,
    weave,
)
from app.modules.feed.repository import FeedHideRepository, FeedRelayRepository, FeedServingRepository
from app.modules.feed.schemas import CreatorOut, FeedBattleTag, FeedItem
from app.modules.follows.service import FollowService
from app.modules.genesis.service import GenesisService
from app.modules.identity.schemas import AccountOut
from app.modules.identity.service import IdentityService
from app.modules.meanings.service import MeaningService
from app.modules.signals.service import SignalService
from app.shared.domains import ArtDomain


class FeedMode(StrEnum):
    """Le fil où une œuvre a été servie (journal)."""

    FOR_YOU = "pour_toi"
    FOLLOWING = "abonnements"
    RECENT = "recent"


class Ranker(StrEnum):
    """Ce qui a classé un lot (journal) : le modèle, la formule personnalisée, ou l'ordre du fil Récent."""

    MODEL = "modele"
    FORMULA = "formule"
    RECENT = "recent"


RECENT_WHY = N_(
    "Fil Récent : les plus récentes d'abord, un peu avancées selon leur aura publique (+ et − comptent pareil). "
    "Le même ordre pour tout le monde : rien n'est personnalisé."
)


RELAY_WINDOW = timedelta(days=14)  # un relais pousse l'œuvre dans le Pour toi des abonnés pendant deux semaines
AURA_WINDOW = timedelta(days=7)  # l'aura donnée par quelqu'un que je suis, pendant une semaine
TASTE_REFERENCES = 300  # les dons (et « pas pour moi ») les plus récents auxquels on compare le sens des candidates


@dataclass(frozen=True)
class Proof:
    """Quelqu'un que le lecteur suit a relayé l'œuvre (« relais ») ou lui a donné de l'aura (« aura »)."""

    kind: str
    account_id: uuid.UUID
    at: datetime


def _domain_label(domain: str) -> str:
    try:
        return tr(ArtDomain(domain).label).lower()
    except ValueError:
        return domain


def _why(slot: Slot, ranker: Ranker, mode: FeedMode, motive: Reason | None, handle: str, domain: str) -> str:
    """La phrase du « Pourquoi » (DSA, art. 27) : ce qui a placé l'œuvre ici, sans rien inventer."""
    who = f"@{handle}" if handle else tr("cet artiste")
    if slot == Slot.RECENT:
        return tr(RECENT_WHY)
    if slot == Slot.EXPLORATION:
        return tr(
            "Exploration : tirée au hasard, hors de tes habitudes. Près d'une œuvre sur trois l'est, pour que ton fil "
            "ne se referme pas."
        )
    if slot == Slot.NEW_CREATOR:
        return tr(
            "Nouveau créateur : une place est gardée aux artistes qui débutent, pour que l'aura n'aille pas toujours "
            "aux mêmes."
        )
    if slot == Slot.SEEN:
        if mode == FeedMode.FOLLOWING:
            return tr("Tu l'as déjà vue : elle passe après les œuvres que tu n'as pas encore vues.")
        return tr("Tu l'as déjà vue : elle revient parce que tu as fait le tour des nouveautés.")
    if slot == Slot.RELAYED:
        return tr(
            "Quelqu'un que tu suis l'a relayée, ou lui a donné de l'aura : une œuvre sur cinq de ce fil peut venir de "
            "tes abonnements."
        )
    if slot == Slot.FOLLOWED:
        return tr(
            "Tu suis {who}. Ses œuvres que tu n'as pas encore vues passent en premier, dans l'ordre où tu y "
            "réagirais le plus.",
            who=who,
        )
    if ranker == Ranker.MODEL:
        return tr("Classée pour toi d'après tes dons passés : tu y réagirais probablement, en + comme en −.")
    because = {
        Reason.FOLLOWED: tr("tu suis {who}.", who=who),
        Reason.CREATOR: tr("tu as déjà donné de l'aura aux œuvres de {who}.", who=who),
        Reason.DOMAIN: tr("tu donnes souvent de l'aura en {domain}.", domain=_domain_label(domain)),
        Reason.AURA: tr("elle reçoit de l'aura en ce moment."),
        Reason.FRESH: tr("elle vient d'être publiée."),
        Reason.TASTE: tr("elle ressemble à des œuvres auxquelles tu as donné de l'aura."),
    }[motive or Reason.FRESH]
    return tr(
        "Classée pour toi : {because} Ce fil prévoit les œuvres auxquelles tu donnerais de l'aura, en + comme en −.",
        because=because,
    )


class FeedService:
    """Compose les fils.

    - Pour toi et Abonnements : classés par le modèle s'il répond, sinon par la formule personnalisée (ce que le lecteur
      a dit lui-même : ses dons, ses abonnements, ses « pas pour moi »). Une œuvre déjà vue passe après les autres.
    - Récent : le même ordre pour tout le monde.
    Chaque œuvre servie à un compte est notée au journal (fil, place, raison, classement) : avec les vues et les dons,
    c'est le jeu sur lequel le modèle sera réentraîné.
    """

    def __init__(
        self,
        contents: ContentService,
        aura: AuraService,
        identity: IdentityService,
        battles: BattleService,
        follows: FollowService,
        signals: SignalService | None = None,
        settings: Settings | None = None,
        hides: FeedHideRepository | None = None,
        servings: FeedServingRepository | None = None,
        geneses: GenesisService | None = None,
        relays: FeedRelayRepository | None = None,
        meanings: MeaningService | None = None,
    ) -> None:
        self._meanings = meanings
        self._contents = contents
        self._aura = aura
        self._identity = identity
        self._battles = battles
        self._follows = follows
        self._signals = signals
        self._settings = settings
        self._hides = hides
        self._servings = servings
        self._geneses = geneses
        self._relays = relays

    @classmethod
    def for_session(cls, session: AsyncSession, settings: Settings) -> "FeedService":
        return cls(
            ContentService.for_session(session, settings),
            AuraService.for_session(session, settings),
            IdentityService.for_session(session),
            BattleService.for_session(session, settings),
            FollowService.for_session(session),
            SignalService.for_session(session),
            settings,
            FeedHideRepository(session),
            FeedServingRepository(session),
            GenesisService.for_session(session, settings),
            FeedRelayRepository(session),
            MeaningService.for_session(session, settings),
        )

    @property
    def _st(self) -> Settings:
        assert self._settings is not None
        return self._settings

    # ------------------------------------------------------------ Récent : le même ordre pour tous
    async def recent(self, limit: int, domain: ArtDomain | None, viewer: AccountOut | None = None) -> list[FeedItem]:
        """Les plus récentes d'abord, avancées selon leur aura publique, sans deux œuvres du même artiste d'affilée.
        Rien du lecteur n'y entre, sauf ce qu'il a lui-même écarté (artistes masqués, « pas pour moi »)."""
        creators, works = await self.set_aside(viewer)
        # Un compte privé ne montre ses œuvres qu'à ses abonnés.
        closed = await self._follows.closed_to(viewer.id if viewer else None)
        # Un peu plus que demandé : de quoi laisser l'aura avancer une œuvre, et ce que le lecteur a écarté ne doit
        # pas raccourcir son fil.
        found = [
            c
            for c in await self._contents.recent(max(3 * limit, limit + len(works) + 20), domain)
            if c.creator_id not in creators and c.id not in works and (c.battle_id or c.creator_id not in closed)
        ]
        auras = await self._aura.summaries([c.id for c in found])
        boost = self._settings.feed_recent_boost_h if self._settings is not None else 6.0

        def key(c: ContentOut) -> float:
            # Une participation de battle garde son score caché : l'aura ne l'avance pas.
            plus, minus = (0.0, 0.0) if c.battle_id else (auras[c.id].plus, auras[c.id].minus)
            return recent_key(c.created_at.timestamp(), plus, minus, boost)

        ordered = spread(sorted(found, key=key, reverse=True), lambda c: c.creator_id)[:limit]
        items = await self.items(ordered, viewer=viewer, auras=auras)
        for item in items:
            item.why = tr(RECENT_WHY)
        if viewer is not None:
            await self._log(viewer, FeedMode.RECENT, Ranker.RECENT, [(i.content.id, Slot.RECENT, 0.0) for i in items])
        return items

    # ------------------------------------------------------------ écarté par le lecteur
    async def set_aside(self, viewer: AccountOut | None) -> tuple[set[uuid.UUID], set[uuid.UUID]]:
        """Ce que le lecteur a écarté de ses fils : les artistes qu'il a masqués et les œuvres « pas pour moi ».
        Seulement dans les fils (Général, l'infini) : le profil d'un artiste et les salons restent entiers."""
        if viewer is None:
            return set(), set()
        works = await self._hides.hidden_by(viewer.id) if self._hides is not None else set()
        return await self._follows.muted_by(viewer.id), works

    async def hide(self, viewer: AccountOut, content_id: uuid.UUID) -> None:
        """« Pas pour moi » : l'œuvre quitte mes fils ; elle reste sur le profil de son auteur."""
        assert self._hides is not None
        await self._contents.get(content_id)  # 404 si elle n'existe pas
        await self._hides.hide(viewer.id, content_id)

    async def unhide(self, viewer: AccountOut, content_id: uuid.UUID) -> None:
        assert self._hides is not None
        await self._hides.unhide(viewer.id, content_id)

    async def forget(self, account_id: uuid.UUID) -> None:
        """Un compte effacé : son journal et ses « pas pour moi » partent avec lui."""
        if self._servings is not None:
            await self._servings.forget(account_id)
        if self._hides is not None:
            await self._hides.forget(account_id)
        if self._relays is not None:
            await self._relays.forget(account_id)

    # ------------------------------------------------------------ relayer
    async def relay(self, viewer: AccountOut, content_id: uuid.UUID) -> None:
        """Relayer l'œuvre d'un autre : elle passe dans le Pour toi de mes abonnés, avec « relayé par » dessus."""
        assert self._relays is not None
        content = await self._contents.get_for(viewer, content_id)  # 404 : absente, privée ou bloquée
        if content.creator_id == viewer.id:
            raise RuleViolationError("Tes œuvres vont déjà à tes abonnés : seules celles des autres se relaient.")
        if content.battle_id:
            raise RuleViolationError("Une participation de battle ne se relaie pas.")
        await self._relays.relay(viewer.id, content_id)

    async def unrelay(self, viewer: AccountOut, content_id: uuid.UUID) -> None:
        assert self._relays is not None
        await self._relays.unrelay(viewer.id, content_id)

    async def my_relays(self, viewer: AccountOut) -> list[uuid.UUID]:
        assert self._relays is not None
        return await self._relays.relayed_by(viewer.id)

    async def _proofs(self, viewer: AccountOut) -> dict[uuid.UUID, Proof]:
        """Ce que les comptes que je suis ont relayé (deux semaines) ou aimé (aura positive, une semaine). Le relais
        l'emporte sur l'aura ; le plus récent l'emporte."""
        followed = await self._follows.following_of(viewer.id)
        if not followed or self._relays is None:
            return {}
        now = datetime.now(UTC)
        proofs: dict[uuid.UUID, Proof] = {}
        for content_id, giver_id, at in await self._aura.positive_by(followed, now - AURA_WINDOW):
            known = proofs.get(content_id)
            if known is None or at > known.at:
                proofs[content_id] = Proof("aura", giver_id, at)
        relayed: set[uuid.UUID] = set()
        for r in await self._relays.relays_by(followed, now - RELAY_WINDOW):  # le plus récent d'abord
            if r.content_id not in relayed:
                relayed.add(r.content_id)
                proofs[r.content_id] = Proof("relais", r.account_id, r.created_at)
        return proofs

    # ------------------------------------------------------------ Pour toi
    async def for_you(self, limit: int, viewer: AccountOut, *, seed: int | None = None) -> list[FeedItem]:
        """Toutes les œuvres récentes, classées par le don prévu (le modèle, sinon la formule personnalisée), avec les
        parts d'exploration et de nouveaux créateurs fixées hors du classement. Une œuvre déjà vue ne revient qu'une
        fois les nouveautés épuisées ; une œuvre à laquelle on a déjà donné de l'aura ne revient pas."""
        assert self._signals is not None
        st = self._st
        absent = await self._identity.absent_ids() | await self._follows.hidden_for(viewer.id)
        absent |= await self._follows.closed_to(viewer.id)  # un compte privé : ses abonnés seulement
        muted, set_aside = await self.set_aside(viewer)
        absent |= muted

        def allowed(b: ContentBrief) -> bool:
            mine_or_absent = b.creator_id in absent or b.creator_id == viewer.id
            return not mine_or_absent and not b.battle_id and b.id not in set_aside

        briefs = [b for b in await self._contents.recent_briefs(st.feed_candidates) if allowed(b)]
        # Ce que mes abonnements ont relayé ou aimé, même plus ancien que les candidats récents.
        proofs = await self._proofs(viewer)
        known = {b.id for b in briefs}
        extra = await self._contents.briefs([cid for cid in proofs if cid not in known])
        briefs += [b for b in extra.values() if allowed(b)]
        if not briefs:
            return []
        gifts = await self._aura.gifts_given(viewer.id)
        gifted = {g.content_id for g in gifts}
        seen = await self._signals.seen_by(viewer.id) | gifted
        fresh = [b for b in briefs if b.id not in seen]
        again = [b for b in briefs if b.id in seen and b.id not in gifted]
        # Une place sur cinq au plus pour ce que mes abonnements ont relayé ou aimé, le plus récent d'abord.
        shared = sorted((b for b in fresh if b.id in proofs), key=lambda b: proofs[b.id].at, reverse=True)
        shared = shared[: max(limit // 5, 1)]
        woven = {b.id for b in shared}
        cands = await self._candidates(fresh + again, beginners=True)
        affinity = await self._affinity(viewer, gifts, set_aside, list(cands))
        scores, ranker = await self._scores(viewer, cands, affinity)
        placed = compose_slots(
            [cands[b.id] for b in fresh if b.id not in woven],
            scores,
            limit - len(shared),
            exploration_share=st.feed_exploration_share,
            new_creators_share=st.feed_new_creators_share,
            rng=random.Random(seed),
        )
        by_id = {b.id: b for b in briefs}
        placed = spread(placed, lambda p: by_id[p[0]].creator_id, lambda p: by_id[p[0]].domain)
        placed = await self._no_triplets(placed)
        placed = weave(placed, [(b.id, Slot.RELAYED) for b in shared])
        if len(placed) < limit:
            rest = sorted(again, key=lambda b: -scores.get(b.id, 0.0))[: limit - len(placed)]
            placed += [(b.id, Slot.SEEN) for b in spread(rest, lambda b: b.creator_id, lambda b: b.domain)]
        return await self._serve(viewer, FeedMode.FOR_YOU, ranker, placed, cands, scores, affinity, proofs)

    # ------------------------------------------------------------ Abonnements
    async def following(self, limit: int, viewer: AccountOut) -> list[FeedItem]:
        """Les œuvres des artistes que je suis : celles que je n'ai pas encore vues d'abord, classées par le don prévu,
        puis les autres, les plus récentes d'abord. Rien ne se perd ; pas d'exploration ici."""
        assert self._signals is not None
        st = self._st
        absent = await self._identity.absent_ids() | await self._follows.hidden_for(viewer.id)
        muted, set_aside = await self.set_aside(viewer)
        followed = [c for c in await self._follows.following_of(viewer.id) if c not in absent and c not in muted]
        briefs = [
            b
            for b in await self._contents.briefs_by_creators(followed, st.feed_candidates)
            if not b.battle_id and b.id not in set_aside
        ]
        if not briefs:
            return []
        gifts = await self._aura.gifts_given(viewer.id)
        seen = await self._signals.seen_by(viewer.id) | {g.content_id for g in gifts}
        fresh = [b for b in briefs if b.id not in seen]
        cands = await self._candidates(fresh, beginners=False)
        affinity = await self._affinity(viewer, gifts, set_aside, list(cands))
        scores, ranker = await self._scores(viewer, cands, affinity)
        first = spread(sorted(fresh, key=lambda b: -scores.get(b.id, 0.0)), lambda b: b.creator_id)
        then = spread([b for b in briefs if b.id in seen], lambda b: b.creator_id)  # les plus récentes d'abord
        placed = ([(b.id, Slot.FOLLOWED) for b in first] + [(b.id, Slot.SEEN) for b in then])[:limit]
        return await self._serve(viewer, FeedMode.FOLLOWING, ranker, placed, cands, scores, affinity)

    # ------------------------------------------------------------ le classement
    async def _candidates(self, briefs: list[ContentBrief], *, beginners: bool) -> dict[uuid.UUID, Candidate]:
        """Les candidats et leurs nombres publics : aura + et −, âge, et (Pour toi) créateur débutant ou non."""
        auras = await self._aura.summaries([b.id for b in briefs])
        now = datetime.now(UTC)
        first_palier: dict[tuple[uuid.UUID, str], bool] = {}
        out: dict[uuid.UUID, Candidate] = {}
        for b in briefs:
            key = (b.creator_id, b.domain)
            if beginners and key not in first_palier:
                # Débutant : au premier palier (pas encore d'aura, ou presque) dans le salon de l'œuvre.
                first_palier[key] = not b.domain or await self._aura.palier_in(b.creator_id, ArtDomain(b.domain)) <= 1
            created = b.created_at if b.created_at.tzinfo else b.created_at.replace(tzinfo=UTC)
            out[b.id] = Candidate(
                b.id,
                b.creator_id,
                float(auras[b.id].plus),
                float(auras[b.id].minus),
                first_palier.get(key, False),
                domain=b.domain,
                age_h=max((now - created).total_seconds() / 3600, 0.0),
            )
        return out

    async def _no_triplets(self, placed: list[tuple[uuid.UUID, Slot]]) -> list[tuple[uuid.UUID, Slot]]:
        """Pas trois œuvres presque identiques d'affilée (même série, même image), d'après leur sens."""
        if self._meanings is None or not self._meanings.enabled:
            return placed
        found = await self._meanings.vectors([p[0] for p in placed])

        def twins(x: tuple[uuid.UUID, Slot], y: tuple[uuid.UUID, Slot]) -> bool:
            a, b = found.get(x[0]), found.get(y[0])
            return a is not None and b is not None and sum(u * v for u, v in zip(a, b, strict=True)) >= TWIN

        return no_triplets(placed, twins)

    async def _taste(
        self, candidates: list[uuid.UUID], gifted: list[uuid.UUID], hidden: set[uuid.UUID]
    ) -> tuple[dict[uuid.UUID, float], dict[uuid.UUID, float]]:
        """Par candidate, de 0 à 1 : sa proximité de sens avec ce que le lecteur a soutenu ou contesté (ses dons), et
        avec ce qu'il a écarté (« pas pour moi »). Sous le seuil de « même thème » de l'arène, rien."""
        if self._meanings is None or not self._meanings.enabled or not candidates:
            return {}, {}
        floor = self._st.arena_meaning_min
        taste = await self._meanings.nearest(candidates, gifted[-TASTE_REFERENCES:])
        unwanted = await self._meanings.nearest(candidates, list(hidden)[-TASTE_REFERENCES:])
        return (
            {c: s for c, v in taste.items() if (s := closeness_share(v, floor)) > 0},
            {c: s for c, v in unwanted.items() if (s := closeness_share(v, floor)) > 0},
        )

    async def _affinity(
        self,
        viewer: AccountOut,
        gifts: list[GiftRecord],
        hidden: set[uuid.UUID],
        candidates: list[uuid.UUID] | None = None,
    ) -> Affinity:
        """Ce que le lecteur a dit lui-même : ses dons par artiste et par domaine (réagir en + ou en − compte pareil),
        ses abonnements, ses « pas pour moi » ; et, si le sens des œuvres est lu, la proximité de chaque candidate avec
        ce qu'il a soutenu ou écarté."""
        net: dict[uuid.UUID, tuple[uuid.UUID, float]] = {}
        for g in gifts:
            creator, points = net.get(g.content_id, (g.creator_id, 0.0))
            net[g.content_id] = (creator, points + g.points)
        briefs = await self._contents.briefs(list(set(net) | hidden))
        creators: dict[uuid.UUID, float] = {}
        domains: dict[str, float] = {}
        for content_id, (creator, points) in net.items():
            creators[creator] = creators.get(creator, 0.0) + abs(points)
            brief = briefs.get(content_id)
            if brief is not None and brief.domain:
                domains[brief.domain] = domains.get(brief.domain, 0.0) + abs(points)
        hidden_creators: dict[uuid.UUID, int] = {}
        hidden_domains: dict[str, int] = {}
        for content_id in hidden:
            brief = briefs.get(content_id)
            if brief is None:
                continue
            hidden_creators[brief.creator_id] = hidden_creators.get(brief.creator_id, 0) + 1
            if brief.domain:
                hidden_domains[brief.domain] = hidden_domains.get(brief.domain, 0) + 1
        following = frozenset(await self._follows.following_of(viewer.id))
        gifted = [content_id for content_id, (_, points) in net.items() if points]
        taste, unwanted = await self._taste(candidates or [], gifted, hidden)
        return Affinity(creators, domains, following, hidden_creators, hidden_domains, taste, unwanted)

    async def _scores(
        self, viewer: AccountOut, cands: dict[uuid.UUID, Candidate], affinity: Affinity
    ) -> tuple[dict[uuid.UUID, float], Ranker]:
        """La formule personnalisée."""
        st = self._st
        return {cid: personal_score(c, affinity, st.feed_half_life_h) for cid, c in cands.items()}, Ranker.FORMULA

    async def _serve(
        self,
        viewer: AccountOut,
        mode: FeedMode,
        ranker: Ranker,
        placed: list[tuple[uuid.UUID, Slot]],
        cands: dict[uuid.UUID, Candidate],
        scores: dict[uuid.UUID, float],
        affinity: Affinity,
        proofs: dict[uuid.UUID, Proof] | None = None,
    ) -> list[FeedItem]:
        """Les œuvres choisies, construites seulement maintenant, avec leur « Pourquoi », puis notées au journal.
        Pour toi : « relayé par » (ou l'aura donnée) quelqu'un que je suis, sur chaque œuvre qui en a."""
        slots = dict(placed)
        items = await self.items(await self._contents.many([cid for cid, _ in placed]), viewer=viewer)
        people: dict[uuid.UUID, CreatorOut] = {}
        for item in items:
            proof = (proofs or {}).get(item.content.id)
            if proof is not None and item.creator.handle:
                if proof.account_id not in people:
                    who = await self._identity.get_account(proof.account_id)
                    people[proof.account_id] = CreatorOut(
                        handle=who.handle, display_name=who.display_name, avatar_url=who.avatar_url
                    )
                if proof.kind == "relais":
                    item.relayed_by = people[proof.account_id]
                else:
                    item.aura_by = people[proof.account_id]
        for item in items:
            slot = slots[item.content.id]
            cand = cands.get(item.content.id)
            motive = reason(cand, affinity) if cand is not None and slot == Slot.RANKED else None
            item.why = _why(slot, ranker, mode, motive, item.creator.handle, item.content.domain)
        await self._log(
            viewer, mode, ranker, [(i.content.id, slots[i.content.id], scores.get(i.content.id, 0.0)) for i in items]
        )
        return items

    async def _log(
        self, viewer: AccountOut, mode: FeedMode, ranker: Ranker, served: list[tuple[uuid.UUID, Slot, float]]
    ) -> None:
        """Le journal des œuvres servies : le futur jeu d'entraînement du modèle (gardé `feed_journal_days` jours)."""
        if self._servings is None or not served:
            return
        now = datetime.now(UTC)
        batch = uuid.uuid4()
        keep = self._settings.feed_journal_days if self._settings is not None else 180
        rows = [
            FeedServing(
                account_id=viewer.id,
                content_id=content_id,
                mode=mode.value,
                position=position,
                slot=slot.value,
                ranker=ranker.value,
                score=round(score, 5),
                batch_id=batch,
                served_at=now,
            )
            for position, (content_id, slot, score) in enumerate(served)
        ]
        await self._servings.log(viewer.id, rows, now - timedelta(days=keep))

    async def _history(self, viewer: AccountOut, limit: int) -> list[dict[str, Any]]:
        """Ce que le lecteur a eu devant lui et son don actuel sur chaque œuvre, du plus ancien au plus récent.
        Un don repris n'est plus dans le registre : il n'est plus envoyé."""
        assert self._signals is not None
        gifts: dict[uuid.UUID, tuple[float, datetime]] = {}
        for g in await self._aura.gifts_given(viewer.id):
            pts, first = gifts.get(g.content_id, (0.0, g.given_at))
            gifts[g.content_id] = (pts + g.points, min(first, g.given_at))
        seen = await self._signals.first_views_by(viewer.id, limit)
        moments = {cid: min(t, gifts[cid][1]) if cid in gifts else t for cid, t in seen.items()}
        for cid, (_, first) in gifts.items():
            moments.setdefault(cid, first)
        recent = sorted(moments.items(), key=lambda kv: kv[1])[-limit:]
        briefs = await self._contents.briefs([cid for cid, _ in recent])  # une seule requête
        history: list[dict[str, Any]] = []
        for cid, at in recent:
            brief = briefs.get(cid)
            if brief is None:  # œuvre supprimée ou masquée : elle sort de l'historique
                continue
            pts = gifts.get(cid, (0.0, at))[0]
            history.append(
                {
                    "item": str(cid),
                    "creator": str(brief.creator_id),
                    "domain": brief.domain or "autre",
                    "t": at.timestamp(),
                    "points": round(max(-5.0, min(5.0, pts))),
                }
            )
        return history

    async def items(
        self,
        contents: list[ContentOut],
        *,
        revealed_only: bool = False,
        viewer: AccountOut | None = None,
        auras: dict[uuid.UUID, AuraSummary] | None = None,
    ) -> list[FeedItem]:
        """Œuvres prêtes à afficher : créateur, aura, bandeau de battle et anonymat tant qu'elle court.

        `revealed_only` écarte les participations encore anonymes (bibliothèque d'un salon).
        `viewer` renseigne, s'il est connecté, l'abonnement à chaque créateur ; `auras`, si on les a déjà lues.
        """
        hidden = await self._identity.absent_ids()
        if viewer is not None:
            hidden |= await self._follows.hidden_for(viewer.id)
        # Partout où une œuvre s'affiche (fils, salons, profils, enregistrements, Infinite) : celles d'un compte
        # privé, à ses abonnés seulement.
        closed = await self._follows.closed_to(viewer.id if viewer else None)
        # Une participation à une battle est publique par nature (le compte privé en a été prévenu en participant).
        contents = [c for c in contents if c.creator_id not in hidden and (c.battle_id or c.creator_id not in closed)]
        if auras is None or any(c.id not in auras for c in contents):
            auras = await self._aura.summaries([c.id for c in contents])
        following = (
            await self._follows.following_among(viewer.id, [c.creator_id for c in contents]) if viewer else set()
        )
        items = []
        paliers: dict[tuple[object, object], int] = {}
        # La Genèse de l'œuvre, quand elle en a une : « Genèse · 6 fragments · voir la naissance ».
        births = await self._geneses.fragment_counts([c.id for c in contents]) if self._geneses is not None else {}
        for c in contents:
            creator = await self._identity.get_account(c.creator_id)
            person = CreatorOut(handle=creator.handle, display_name=creator.display_name, avatar_url=creator.avatar_url)
            tags: list[FeedBattleTag] = []
            if c.battle_id:
                revealed, battle = await self._battles.tag(c.battle_id)
                if battle is not None and battle.phase in ("waiting", "invited", "creating", "cancelled"):
                    continue  # un duel sous scellé : son œuvre ne paraît qu'au début du vote
                if battle is not None:
                    tags.append(
                        FeedBattleTag(
                            battle_id=battle.id,
                            theme=battle.theme,
                            entries_count=battle.entries_count,
                            ends_at=battle.ends_at,
                        )
                    )
                if not revealed:
                    if revealed_only:
                        continue
                    person = CreatorOut(handle="", display_name="Participation anonyme")
            palier = 0
            if person.handle and c.domain:  # palier calculé une fois par créateur et par salon
                key = (c.creator_id, c.domain)
                if key not in paliers:
                    paliers[key] = await self._aura.palier_in(c.creator_id, ArtDomain(c.domain))
                palier = paliers[key]
            items.append(
                FeedItem(
                    content=c,
                    creator=person,
                    aura=auras[c.id],
                    battle=tags,
                    palier=palier,
                    is_following=person.handle != "" and c.creator_id in following,
                    genesis_fragments=births.get(c.id, 0),
                )
            )
        return items
