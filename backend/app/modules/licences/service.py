"""Les licences d'œuvres : un son, un film ou une photo vendu pour un usage hors de Diniz, et le reversement.

Dans Diniz, rien ne change : remixer et poser un son restent gratuits et sans licence. Chaque créateur choisit, œuvre
par œuvre, de vendre une licence personnelle et/ou commerciale, dans une grille de prix fixe (éteint par défaut).

Ne se vend pas : une œuvre qui contient un son de la bibliothèque libre, qui reprend l'œuvre d'un autre compte, qui
est retirée, floutée ou contestée ; ni avant que chaque auteur ait déclaré avoir 18 ans ou plus, et que chaque
co-auteur ait accepté la vente. Les parts suivent l'accord signé de l'atelier si l'œuvre vient d'un projet dont
l'accord est complet ; sinon, parts égales.

Une vente : la boutique (Apple ou Google) garde 15 %, puis 80 % du reste aux créateurs et 20 % à Diniz, au centime
(app/modules/licences/rules.py). L'acheteur reçoit un numéro, un certificat inscrit à KHIS Rights et le fichier
original, qu'il garde même si l'œuvre est retirée ensuite.
"""

import asyncio
import hashlib
import uuid
from dataclasses import dataclass, field
from datetime import UTC, datetime
from fractions import Fraction
from pathlib import Path
from zoneinfo import ZoneInfo

from sqlalchemy.ext.asyncio import AsyncSession

from app.core.config import Settings
from app.core.errors import ConflictError, DomainError, ForbiddenError, NotFoundError
from app.core.i18n import N_, tr
from app.modules.atelier.service import AtelierService
from app.modules.content.schemas import ContentOut
from app.modules.content.service import ContentService
from app.modules.identity.schemas import AccountOut
from app.modules.identity.service import IdentityService
from app.modules.licences.certificate import Certificate, render_certificate
from app.modules.licences.models import Licence, LicenceRevenue
from app.modules.licences.repository import LicenceRepository
from app.modules.licences.rules import accord_weights, equal_weights, split
from app.modules.licences.schemas import (
    LicenceIn,
    LicenceKind,
    LicenceOfferIn,
    LicenceOfferOut,
    LicenceOut,
    LicenceShareOut,
    PayoutOut,
    RevenueOut,
    RevenueSaleOut,
    SellerOut,
)
from app.modules.media.schemas import MediaKind
from app.modules.media.service import MediaService
from app.modules.moderation.service import ModerationService
from app.modules.protection.service import ProtectionService
from app.modules.store.google import GooglePlay
from app.modules.store.products import COMMERCIAL_TIERS, PERSONAL_TIERS, licence_product
from app.modules.store.service import StoreService

PARIS = ZoneInfo("Europe/Paris")
PAYOUT_THRESHOLD_CENTS = 2000
PRICES = {**PERSONAL_TIERS, **COMMERCIAL_TIERS}

# Pourquoi une œuvre ne se vend pas (codes stables, lus par les apps), dans l'ordre où on les vérifie.
REFUSALS = {
    "kind": N_("Seuls un son, un film ou une photo se vendent en licence."),
    "battle": N_("Une participation de battle ne se vend pas en licence."),
    "library": N_("Cette œuvre contient un son de la bibliothèque libre : elle ne se vend pas en licence."),
    "remix": N_("Cette œuvre reprend celle d'un autre compte : elle ne se vend pas en licence."),
    "moderation": N_("Cette œuvre est floutée ou contestée : elle ne se vend pas en licence."),
    "adult": N_("Chaque auteur doit déclarer avoir 18 ans ou plus."),
    "consent": N_("Chaque co-auteur doit accepter la vente."),
    "waiting": N_("La vente de licences ouvre bientôt."),
}
# Ce qui empêche de proposer une licence (les deux derniers se règlent ensuite, entre auteurs).
BLOCKING = ("kind", "battle", "library", "remix", "moderation")
CREDIT_LABELS = {"son": N_("Musique"), "film": N_("Film"), "photo": N_("Photo")}


def _now() -> datetime:
    return datetime.now(UTC)


def _aware(moment: datetime) -> datetime:
    return moment if moment.tzinfo else moment.replace(tzinfo=UTC)


def _month(moment: datetime) -> str:
    return _aware(moment).astimezone(PARIS).strftime("%Y-%m")


def not_adult() -> ForbiddenError:
    return ForbiddenError("Déclare d'abord avoir 18 ans ou plus.")


def not_on_sale() -> ConflictError:
    return ConflictError("Cette licence n'est plus en vente.")


@dataclass
class _Sale:
    """Ce qu'il faut savoir d'une œuvre pour la vendre."""

    work: ContentOut
    work_kind: str
    file_media_id: uuid.UUID | None
    authors: list[AccountOut]
    weights: dict[uuid.UUID, Fraction]
    from_accord: bool
    people: dict[uuid.UUID, AccountOut]
    required: list[uuid.UUID]
    consents: set[uuid.UUID]
    adults: set[uuid.UUID]
    personal: str = ""
    commercial: str = ""
    blocking: str = ""
    author_ids: set[uuid.UUID] = field(default_factory=set)

    @property
    def refusal(self) -> str:
        if self.blocking:
            return self.blocking
        if not (self.personal or self.commercial):
            return ""
        if any(i not in self.adults for i in self.required):
            return "adult"
        if any(i not in self.consents for i in self.required):
            return "consent"
        return ""

    @property
    def on_sale(self) -> bool:
        return bool(self.personal or self.commercial) and not self.refusal


class LicenceService:
    def __init__(
        self,
        licences: LicenceRepository,
        contents: ContentService,
        identity: IdentityService,
        media: MediaService,
        protection: ProtectionService,
        atelier: AtelierService,
        moderation: ModerationService,
        store: StoreService,
        is_open: bool = True,
    ) -> None:
        self._open = is_open
        self._licences = licences
        self._contents = contents
        self._identity = identity
        self._media = media
        self._protection = protection
        self._atelier = atelier
        self._moderation = moderation
        self._store = store

    @classmethod
    def for_session(
        cls, session: AsyncSession, settings: Settings, google: GooglePlay | None = None
    ) -> "LicenceService":
        return cls(
            LicenceRepository(session),
            ContentService.for_session(session, settings),
            IdentityService.for_session(session),
            MediaService.for_session(session, settings),
            ProtectionService.for_session(session, settings),
            AtelierService.for_session(session, settings),
            ModerationService.for_session(session, settings),
            StoreService.for_session(session, settings, google),
            settings.licences_open,
        )

    # ─── Le vendeur : 18 ans ou plus ───

    async def seller(self, me: AccountOut) -> SellerOut:
        found = await self._licences.seller(me.id)
        return SellerOut(
            adult=bool(found and found.adult),
            declared_at=_aware(found.declared_at).isoformat() if found and found.adult else "",
        )

    async def declare(self, me: AccountOut, adult: bool) -> SellerOut:
        """La déclaration d'âge, gardée avec sa date ; la retirer (faux) arrête toute vente où l'on est auteur."""
        await self._licences.declare(me.id, adult)
        return await self.seller(me)

    # ─── L'offre d'une œuvre ───

    async def offer(self, me: AccountOut, content_id: uuid.UUID) -> LicenceOfferOut:
        # L'œuvre d'un compte privé : son offre n'existe que pour ses abonnés.
        return await self._offer_out(await self._sale(await self._contents.get_for(me, content_id)), me)

    async def set_offer(self, me: AccountOut, content_id: uuid.UUID, data: LicenceOfferIn) -> LicenceOfferOut:
        """Un auteur règle l'offre. La changer efface les accords des co-auteurs : chacun relit la nouvelle."""
        sale = await self._sale(await self._contents.get(content_id))
        if me.id not in sale.author_ids:
            raise NotFoundError("Cette œuvre n'existe pas ou n'est pas à toi.")
        personal, commercial = data.personal_tier.strip(), data.commercial_tier.strip()
        if (personal and personal not in PERSONAL_TIERS) or (commercial and commercial not in COMMERCIAL_TIERS):
            raise DomainError("Ce prix n'est pas dans la grille des licences.")
        if (personal or commercial) and not self._open:
            raise ConflictError(REFUSALS["waiting"])
        if personal or commercial:
            if me.id not in sale.adults:
                raise not_adult()
            if sale.blocking:
                raise ConflictError(REFUSALS[sale.blocking])
        if (personal, commercial) != (sale.personal, sale.commercial):
            await self._licences.set_offer(content_id, personal, commercial)
            await self._licences.clear_consents(content_id)
            if personal or commercial:
                await self._licences.consent(content_id, me.id)
            await self._licences.save()
        return await self.offer(me, content_id)

    async def consent(self, me: AccountOut, content_id: uuid.UUID) -> LicenceOfferOut:
        """Un co-auteur accepte la vente de l'offre en cours."""
        sale = await self._sale(await self._contents.get(content_id))
        if me.id not in sale.required:
            raise NotFoundError("Cette œuvre ne te crédite pas.")
        if not (sale.personal or sale.commercial):
            raise ConflictError("Aucune licence n'est proposée sur cette œuvre.")
        if me.id not in sale.adults:
            raise not_adult()
        await self._licences.consent(content_id, me.id)
        await self._licences.save()
        return await self.offer(me, content_id)

    # ─── Acheter ───

    async def buy(self, me: AccountOut, data: LicenceIn) -> LicenceOut:
        """Une licence achetée : l'achat vérifié (produit du palier de l'offre, compte rattaché, transaction neuve),
        un numéro, les lignes de revenus, l'inscription à KHIS Rights."""
        if not self._open:
            raise ConflictError(REFUSALS["waiting"])
        sale = await self._sale(await self._contents.get_for(me, data.content_id))
        if me.id in sale.author_ids or me.id in sale.weights:
            raise ConflictError("Tu es l'un des auteurs de cette œuvre.")
        tier = sale.personal if data.kind is LicenceKind.PERSONAL else sale.commercial
        if not sale.on_sale or not tier or sale.file_media_id is None:
            raise not_on_sale()
        if data.product_id != licence_product(tier):
            raise ConflictError("Ce prix ne correspond plus à l'offre : rouvre la licence.")
        file_path = await self._media.stored_path(sale.file_media_id)
        if file_path is None or not file_path.exists():
            raise not_on_sale()
        purchase = await self._store.licence_purchase(me, data.product_id, data.apple_jws, data.google_token)
        price = PRICES[tier]
        store_cents, creators, diniz_cents = split(price, sale.weights)
        sold_at = _now()
        month = _month(sold_at)
        lines = [
            LicenceRevenue(account_id=None, role="store", amount_cents=store_cents, month=month),
            *(
                LicenceRevenue(account_id=who, role="creator", amount_cents=amount, month=month)
                for who, amount in creators.items()
            ),
            LicenceRevenue(account_id=None, role="diniz", amount_cents=diniz_cents, month=month),
        ]
        work = sale.work
        licence = await self._licences.add(
            Licence(
                number=await self._licences.next_number(_aware(sold_at).astimezone(PARIS).year),
                content_id=work.id,
                buyer_id=me.id,
                kind=data.kind.value,
                tier=tier,
                product_id=data.product_id,
                price_cents=price,
                platform=purchase.platform,
                store_transaction_id=purchase.id,
                title=_heading(work),
                work_kind=sale.work_kind,
                authors=", ".join(a.display_name for a in sale.authors),
                credit_line=f"{CREDIT_LABELS[sale.work_kind]} : {', '.join(a.display_name for a in sale.authors)}",
                file_media_id=sale.file_media_id,
                cover_media_id=work.media.id,
                sha256=await asyncio.to_thread(_sha256, file_path),
                created_at=sold_at,
            ),
            lines,
        )
        await self._register(licence)
        return await self._out(licence, me)

    async def mine(self, me: AccountOut) -> list[LicenceOut]:
        return [await self._out(licence, me) for licence in await self._licences.of_buyer(me.id)]

    async def licence(self, me: AccountOut, licence_id: uuid.UUID) -> LicenceOut:
        licence = await self._owned(me, licence_id)
        if licence.rights_state == "pending":
            await self._register(licence)  # le registre ne répondait pas : on réessaie
        return await self._out(licence, me)

    async def file(self, me: AccountOut, licence_id: uuid.UUID) -> tuple[Path, str]:
        """Le fichier original et son nom ; il reste même si l'œuvre a été retirée depuis."""
        licence = await self._owned(me, licence_id)
        if licence.store_transaction_id in await self._store.refunded([licence.store_transaction_id]):
            raise ForbiddenError("Cette licence a été remboursée.")
        original = await self._media.original_file(licence.file_media_id)
        if original is None:
            raise NotFoundError("Ce fichier n'est plus disponible.")
        path, extension = original
        return path, f"{_slug(licence.title)}-{licence.number}{extension}"

    async def certificate(self, me: AccountOut, licence_id: uuid.UUID) -> tuple[bytes, str]:
        licence = await self._owned(me, licence_id)
        pdf = await asyncio.to_thread(
            render_certificate,
            Certificate(
                number=licence.number,
                title=licence.title,
                authors=licence.authors,
                holder=f"@{me.handle}",
                kind=licence.kind,
                credit_line=licence.credit_line,
                sold_at=_aware(licence.created_at),
                sha256=licence.sha256,
                registered_at=_aware(licence.registered_at) if licence.registered_at else None,
                tree_size=licence.tree_size,
                root_hash=licence.root_hash,
            ),
        )
        return pdf, f"licence-{licence.number}.pdf"

    # ─── Revenus ───

    async def revenue(self, me: AccountOut, month: str) -> RevenueOut:
        """Mes parts des licences vendues ce mois-là (à l'heure de Paris), sans les ventes remboursées."""
        month = month or _month(_now())
        rows = await self._licences.sales_of(me.id, month)
        refunded = await self._store.refunded([licence.store_transaction_id for _, licence in rows])
        kept = [(line, licence) for line, licence in rows if licence.store_transaction_id not in refunded]
        buyers = await self._identity.present_many([licence.buyer_id for _, licence in kept])
        sales = [
            RevenueSaleOut(
                content_id=licence.content_id,
                title=licence.title,
                kind=LicenceKind(licence.kind),
                buyer_handle=buyers[licence.buyer_id].handle if licence.buyer_id in buyers else "",
                amount_cents=line.amount_cents,
                at=_aware(licence.created_at),
            )
            for line, licence in kept
        ]
        return RevenueOut(
            month=month,
            total_cents=sum(s.amount_cents for s in sales),
            count=len(sales),
            sales=sales,
            payout=PayoutOut(state="bientot", threshold_cents=PAYOUT_THRESHOLD_CENTS),
        )

    # ─── Outils ───

    async def _sale(self, work: ContentOut) -> _Sale:
        offer = await self._licences.offer(work.id)
        credited = await self._contents.confirmed_credit_ids(work.id)
        author_ids = list(dict.fromkeys([work.creator_id, *credited]))
        accord = await self._atelier.accord_of_work(work.id)
        accord_ids = [who for shares in (accord or {}).values() for who in shares]
        # Un compte absent (supprimé, suspendu) n'est plus auteur : sa part revient aux autres.
        people = await self._identity.present_many([*author_ids, *accord_ids])
        authors = [people[i] for i in author_ids if i in people]
        weights: dict[uuid.UUID, Fraction] = {}
        if accord:
            weights = accord_weights({r: {a: p for a, p in s.items() if a in people} for r, s in accord.items()})
        from_accord = bool(weights)
        if not weights:
            weights = equal_weights([a.id for a in authors])
        required = list(dict.fromkeys([*(a.id for a in authors), *weights]))
        work_kind, file_media_id = await self._kind(work)
        sale = _Sale(
            work=work,
            work_kind=work_kind,
            file_media_id=file_media_id,
            authors=authors,
            weights=weights,
            from_accord=from_accord,
            people=people,
            required=required,
            consents=await self._licences.consents(work.id),
            adults=await self._licences.adults(required),
            personal=offer.personal_tier if offer else "",
            commercial=offer.commercial_tier if offer else "",
            author_ids={a.id for a in authors},
        )
        handles = {a.handle for a in authors}
        if not work_kind:
            sale.blocking = "kind"
        elif work.battle_id:
            sale.blocking = "battle"
        elif work.music_credits:
            sale.blocking = "library"
        elif any(not s.is_original and s.author_handle not in handles for s in work.sounds):
            sale.blocking = "remix"
        elif work.warning or await self._moderation.under_appeal(work.id):
            sale.blocking = "moderation"
        return sale

    async def _kind(self, work: ContentOut) -> tuple[str, uuid.UUID | None]:
        """son, film ou photo, et le fichier remis à l'acheteur ; un texte mis en page ne se vend pas."""
        if work.pages:
            return "", None
        if work.habillage:
            sound = await self._contents.sound_media(work.id)
            return ("son", sound) if sound else ("", None)
        kinds = {MediaKind.AUDIO: "son", MediaKind.VIDEO: "film", MediaKind.IMAGE: "photo"}
        return kinds[work.media.kind], work.media.id

    async def _offer_out(self, sale: _Sale, me: AccountOut) -> LicenceOfferOut:
        is_author = me.id in sale.author_ids
        involved = me.id in sale.required
        # Les autres ne voient que ce qui s'achète.
        on_sale = sale.on_sale and self._open
        shown = involved or on_sale
        personal = sale.personal if shown else ""
        commercial = sale.commercial if shown else ""
        refusal = sale.refusal if involved else ""
        if involved and not self._open:
            refusal = "waiting"
        total = sum(sale.weights.values(), Fraction(0))
        shares = (
            [
                LicenceShareOut(
                    handle=sale.people[who].handle,
                    display_name=sale.people[who].display_name,
                    percent=round(float(weight / total * 100), 2) if total else 0.0,
                    consented=who in sale.consents,
                )
                for who, weight in sale.weights.items()
                if who in sale.people
            ]
            if involved
            else []
        )
        return LicenceOfferOut(
            content_id=sale.work.id,
            work_kind=sale.work_kind,
            personal_tier=personal,
            commercial_tier=commercial,
            personal_product_id=licence_product(personal) if personal else "",
            commercial_product_id=licence_product(commercial) if commercial else "",
            personal_price_cents=PRICES.get(personal, 0),
            commercial_price_cents=PRICES.get(commercial, 0),
            on_sale=on_sale,
            is_author=is_author,
            i_must_consent=involved and bool(sale.personal or sale.commercial) and me.id not in sale.consents,
            seller_declared=me.id in sale.adults or me.id in await self._licences.adults([me.id]),
            from_accord=sale.from_accord,
            shares=shares,
            refusal_code=refusal,
            refusal=tr(REFUSALS[refusal]) if refusal else "",
            credit_line=_credit(sale.work_kind, ", ".join(a.display_name for a in sale.authors)),
        )

    async def _owned(self, me: AccountOut, licence_id: uuid.UUID) -> Licence:
        licence = await self._licences.licence(licence_id)
        if licence is None or licence.buyer_id != me.id:
            raise NotFoundError("Cette licence n'existe pas.")
        return licence

    async def _register(self, licence: Licence) -> None:
        """Inscrit la licence à KHIS Rights ; sans réponse, elle attend (on réessaie à la lecture)."""
        if not self._protection.registry_available:
            return
        media = await self._media.get(licence.file_media_id)
        record = await self._protection.register_licence(
            licence.number, licence.title, media.kind.value, licence.sha256
        )
        licence.rights_attempts = (licence.rights_attempts or 0) + 1
        if record is None:
            licence.rights_state = "pending"
        else:
            licence.rights_state, licence.rights_work_id = "registered", record.rights_work_id
            licence.registered_at, licence.tree_size, licence.root_hash = (
                record.registered_at,
                record.tree_size,
                record.root_hash,
            )
        await self._licences.save()

    async def _out(self, licence: Licence, me: AccountOut) -> LicenceOut:
        refunded = licence.store_transaction_id in await self._store.refunded([licence.store_transaction_id])
        original = await self._media.original_file(licence.file_media_id)
        cover = ""
        if licence.cover_media_id is not None:
            try:
                media = await self._media.get(licence.cover_media_id)
                cover = media.poster_url or (media.url if media.kind is MediaKind.IMAGE else "")
            except NotFoundError:
                cover = ""
        return LicenceOut(
            id=licence.id,
            number=licence.number,
            content_id=licence.content_id,
            title=licence.title,
            kind=LicenceKind(licence.kind),
            work_kind=licence.work_kind,
            authors=licence.authors,
            holder_handle=me.handle,
            credit_line=_credit(licence.work_kind, licence.authors),
            credit_required=licence.kind == LicenceKind.COMMERCIAL.value,
            price_cents=licence.price_cents,
            product_id=licence.product_id,
            platform=licence.platform,
            sha256=licence.sha256,
            file_extension=original[1] if original else "",
            cover_url=cover,
            rights_state=licence.rights_state,
            rights_registered_at=_aware(licence.registered_at).isoformat() if licence.registered_at else "",
            rights_work_id=licence.rights_work_id,
            tree_size=licence.tree_size,
            root_hash=licence.root_hash,
            refunded=refunded,
            created_at=_aware(licence.created_at),
        )


def _credit(work_kind: str, authors: str) -> str:
    """« Musique : Karim Lahlali, Lina », le libellé dans la langue de qui le lit."""
    return f"{tr(CREDIT_LABELS[work_kind])} : {authors}" if work_kind in CREDIT_LABELS and authors else ""


def _heading(work: ContentOut) -> str:
    return (work.title.strip().splitlines() or [""])[0][:180] or "Sans titre"


def _slug(title: str) -> str:
    return "".join(c if c.isalnum() else "-" for c in title.lower()).strip("-")[:40] or "oeuvre"


def _sha256(path: Path) -> str:
    digest = hashlib.sha256()
    with path.open("rb") as file:
        for block in iter(lambda: file.read(1 << 20), b""):
            digest.update(block)
    return digest.hexdigest()
