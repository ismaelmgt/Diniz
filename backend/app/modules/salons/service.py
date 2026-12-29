import time
import uuid

from sqlalchemy.ext.asyncio import AsyncSession

from app.core.config import Settings
from app.core.errors import NotFoundError
from app.modules.aura.schemas import AuraSummary
from app.modules.aura.service import AuraService
from app.modules.content.service import ContentService
from app.modules.feed.schemas import CreatorOut, FeedItem
from app.modules.feed.service import FeedService
from app.modules.identity.schemas import AccountOut
from app.modules.identity.service import IdentityService
from app.modules.media.schemas import MediaKind
from app.modules.salons.schemas import LibrarySort, SalonCoverOut, TalentOut
from app.shared.domains import ArtDomain

# Fenêtre d'œuvres examinées pour la bibliothèque. Au-delà, le classement passera par un index d'aura (Redis).
LIBRARY_WINDOW = 500
# Œuvres les mieux placées examinées pour trouver l'image d'un salon.
COVER_WINDOW = 12
# Les images des salons, gardées cinq minutes par processus (elles suivent l'aura, qui bouge lentement).
COVERS_TTL = 300.0
_COVERS: dict[tuple[object, ...], tuple[float, list[SalonCoverOut]]] = {}


class SalonService:
    """Un salon par domaine : bibliothèque d'œuvres permanentes et nouveaux talents."""

    def __init__(
        self,
        settings: Settings,
        contents: ContentService,
        feed: FeedService,
        aura: AuraService,
        identity: IdentityService,
    ) -> None:
        self._settings = settings
        self._contents = contents
        self._feed = feed
        self._aura = aura
        self._identity = identity

    @classmethod
    def for_session(cls, session: AsyncSession, settings: Settings) -> "SalonService":
        return cls(
            settings,
            ContentService.for_session(session, settings),
            FeedService.for_session(session, settings),
            AuraService.for_session(session, settings),
            IdentityService.for_session(session),
        )

    def _check_open(self, domain: ArtDomain) -> None:
        if self._settings.open_domains and domain.value not in self._settings.open_domains:
            raise NotFoundError("Ce salon n'est pas encore ouvert.")

    async def library(
        self, domain: ArtDomain, sort: LibrarySort, limit: int, viewer: AccountOut | None = None
    ) -> list[FeedItem]:
        """Œuvres du salon, participations de battle comprises une fois révélées. Connecté, le lecteur y voit qui il
        suit (le bouton « Suivre » de chaque œuvre), et plus ceux qu'il a bloqués ou masqués.

        Tri « aura » : aura nette (+ moins −) décroissante, puis la plus récente.
        """
        self._check_open(domain)
        # Les suites de l'infini proposées à ce salon y sont classées comme les autres œuvres.
        ids = [content_id for content_id, _ in await self._contents.recent_ids(LIBRARY_WINDOW, domain, True)]
        return await self._top(ids, sort, limit, viewer)

    async def _top(
        self, ids: list[uuid.UUID], sort: LibrarySort, limit: int, viewer: AccountOut | None
    ) -> list[FeedItem]:
        """Les `limit` premières œuvres prêtes à afficher. Le classement se fait sur les identifiants et l'aura, lue en
        une fois pour toute la fenêtre ; seules les œuvres montrées sont lues et préparées (média, créateur, battle,
        Genèse…), par paquets, jusqu'à en avoir assez : celles qu'on écarte (compte absent, bloqué, duel sous scellé)
        ne laissent pas de trou."""
        auras = await self._aura.summaries(ids)
        if sort is LibrarySort.THREADS:
            # Savoir qui a des suites demande les œuvres elles-mêmes : la fenêtre entière est lue.
            threads = [c.id for c in await self._contents.many(ids) if c.continued]
            ordered = sorted(threads, key=lambda i: auras[i].plus - auras[i].minus if i in auras else 0, reverse=True)
        else:
            ordered = _ranked(ids, auras, sort)
        step = max(limit * 2, 12)
        items: list[FeedItem] = []
        for start in range(0, len(ordered), step):
            chunk = await self._contents.many(ordered[start : start + step])
            items += await self._feed.items(chunk, revealed_only=True, viewer=viewer, auras=auras)
            if len(items) >= limit:
                break
        return items[:limit]

    def _open_domains(self) -> list[ArtDomain]:
        """Les salons ouverts, dans l'ordre configuré (tous si rien n'est configuré)."""
        if self._settings.open_domains:
            return [ArtDomain(d) for d in self._settings.open_domains]
        return list(ArtDomain)

    async def library_all(self, sort: LibrarySort, limit: int, viewer: AccountOut | None = None) -> list[FeedItem]:
        """Œuvres de tous les salons ouverts, sans les publications libres, classées comme dans un salon."""
        open_values = {d.value for d in self._open_domains()}
        recent = await self._contents.recent_ids(LIBRARY_WINDOW, with_continuations=True)
        return await self._top([i for i, domain in recent if domain in open_values], sort, limit, viewer)

    async def talents_all(self, limit: int) -> list[TalentOut]:
        """Nouveaux talents de tous les salons : les premiers de chaque salon tour à tour, une seule fois chacun."""
        per_domain = [await self.talents(domain, limit) for domain in self._open_domains()]
        seen: set[str] = set()
        result: list[TalentOut] = []
        for rank in range(limit):
            for talents in per_domain:
                if rank < len(talents) and talents[rank].creator.handle not in seen:
                    seen.add(talents[rank].creator.handle)
                    result.append(talents[rank])
        return result[:limit]

    async def covers(self) -> list[SalonCoverOut]:
        """Une image par salon ouvert : la première photo parmi ses œuvres les mieux placées en aura. Elles changent
        lentement : gardées quelques minutes, pour que le Salon s'ouvre sans les recalculer à chaque fois."""
        # Par réglages du serveur : un serveur, une liste (les essais, chacun la sienne).
        key = (id(self._settings), *(d.value for d in self._open_domains()))
        cached = _COVERS.get(key)
        if cached is not None and time.monotonic() - cached[0] < COVERS_TTL:
            return list(cached[1])
        covers = [
            SalonCoverOut(domain=domain.value, cover_url=await self._cover(domain)) for domain in self._open_domains()
        ]
        _COVERS[key] = (time.monotonic(), covers)
        return covers

    async def _cover(self, domain: ArtDomain) -> str:
        """La première photo de ses œuvres les mieux placées : lues quatre par quatre, on s'arrête à la première."""
        ids = [content_id for content_id, _ in await self._contents.recent_ids(LIBRARY_WINDOW, domain, True)]
        auras = await self._aura.summaries(ids)
        ordered = _ranked(ids, auras, LibrarySort.AURA)[:COVER_WINDOW]
        for start in range(0, len(ordered), 4):
            chunk = await self._contents.many(ordered[start : start + 4])
            for item in await self._feed.items(chunk, revealed_only=True, auras=auras):
                if item.content.media.kind is MediaKind.IMAGE:
                    return item.content.media.url
        return ""

    async def talents(self, domain: ArtDomain, limit: int) -> list[TalentOut]:
        self._check_open(domain)
        result: list[TalentOut] = []
        # Un compte absent n'est pas un talent à découvrir : on en demande d'autant plus, puis il sort de la liste.
        absent = await self._identity.absent_ids()
        for talent in await self._aura.talents(domain, limit + len(absent)):
            account = await self._identity.present(talent.account_id)
            if account is None:
                continue
            if len(result) >= limit:
                break
            result.append(
                TalentOut(
                    creator=CreatorOut(
                        handle=account.handle, display_name=account.display_name, avatar_url=account.avatar_url
                    ),
                    palier=talent.palier,
                    peers=talent.peers,
                    public=talent.public,
                    domain=domain.value,
                )
            )
        return result


def _ranked(ids: list[uuid.UUID], auras: dict[uuid.UUID, AuraSummary], sort: LibrarySort) -> list[uuid.UUID]:
    """Classe les œuvres d'un salon par leur aura seule, avant de préparer leurs cartes (elles arrivent de la plus
    récente à la plus ancienne : le tri garde cet ordre à égalité). Les classements par sens ne gardent que les œuvres
    qui en ont. (« Fils de l'infini » se classe à part : il doit savoir quelles œuvres ont des suites.)"""
    empty = AuraSummary(content_id=uuid.UUID(int=0), plus=0, minus=0, contested=False, has_today=False, today_percent=0)

    def aura(content_id: uuid.UUID) -> AuraSummary:
        return auras.get(content_id, empty)

    match sort:
        case LibrarySort.RECENT:
            return ids
        case LibrarySort.POSITIVE:
            return sorted([i for i in ids if aura(i).plus > 0], key=lambda i: aura(i).plus, reverse=True)
        case LibrarySort.NEGATIVE:
            return sorted([i for i in ids if aura(i).minus > 0], key=lambda i: aura(i).minus, reverse=True)
        case LibrarySort.VOTES:
            kept = [i for i in ids if aura(i).plus + aura(i).minus > 0]
            return sorted(kept, key=lambda i: aura(i).plus + aura(i).minus, reverse=True)
        case LibrarySort.DISPUTED:
            kept = [i for i in ids if aura(i).plus > 0 and aura(i).minus > 0]
            return sorted(kept, key=lambda i: (min(aura(i).plus, aura(i).minus), aura(i).contested), reverse=True)
        case LibrarySort.RISING:
            kept = [i for i in ids if aura(i).has_today and aura(i).today_percent > 0]
            return sorted(kept, key=lambda i: aura(i).today_percent, reverse=True)
        case _:
            return sorted(ids, key=lambda i: aura(i).plus - aura(i).minus, reverse=True)
