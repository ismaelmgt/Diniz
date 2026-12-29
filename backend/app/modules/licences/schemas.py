import uuid
from datetime import datetime
from enum import StrEnum

from pydantic import BaseModel, Field


class LicenceKind(StrEnum):
    PERSONAL = "personal"  # vidéo perso, réseaux sociaux sans publicité, école
    COMMERCIAL = "commercial"  # pub, clip, film, podcast, jeu, édition ; crédit obligatoire


class LicenceOfferIn(BaseModel):
    personal_tier: str = Field(default="", description="p299, p499 ou p999 ; vide : pas de licence personnelle")
    commercial_tier: str = Field(default="", description="c1999, c4999 ou c9999 ; vide : pas de licence commerciale")


class LicenceShareOut(BaseModel):
    handle: str
    display_name: str
    percent: float = Field(description="Sa part des 80 % du net qui vont aux créateurs, en pourcentage")
    consented: bool = Field(description="Il a accepté la vente de l'offre en cours")


class LicenceOfferOut(BaseModel):
    """La licence d'une œuvre : l'offre, les parts, les accords des co-auteurs et, s'il y a lieu, pourquoi elle ne
    se vend pas. Les parts et les accords ne sont montrés qu'aux auteurs."""

    content_id: uuid.UUID
    work_kind: str = Field(description="son, film ou photo ; vide : cette œuvre ne se vend pas en licence")
    personal_tier: str = Field(description="p299, p499 ou p999 ; vide : pas de licence personnelle")
    commercial_tier: str = Field(description="c1999, c4999 ou c9999 ; vide : pas de licence commerciale")
    personal_product_id: str = Field(description="Le produit à acheter (app.diniz.licence.p…) ; vide sinon")
    commercial_product_id: str = Field(description="Le produit à acheter (app.diniz.licence.c…) ; vide sinon")
    personal_price_cents: int
    commercial_price_cents: int
    on_sale: bool = Field(description="Une licence s'achète maintenant (offre, accords et règles réunis)")
    is_author: bool = Field(description="Je suis l'un des auteurs : je peux régler l'offre")
    i_must_consent: bool = Field(description="J'en suis co-auteur et je n'ai pas encore accepté la vente")
    seller_declared: bool = Field(description="J'ai déclaré avoir 18 ans ou plus")
    from_accord: bool = Field(description="Les parts suivent l'accord signé de l'atelier (sinon, parts égales)")
    shares: list[LicenceShareOut] = Field(description="Les parts des créateurs (auteurs seulement)")
    refusal_code: str = Field(
        description="Pourquoi elle ne se vend pas : kind, battle, library, remix, moderation, adult, consent ; "
        "vide sinon"
    )
    refusal: str = Field(description="La même raison, à montrer ; vide sinon")
    credit_line: str = Field(description="« Musique : Karim Lahlali, Lina » : le crédit d'une licence commerciale")


class SellerIn(BaseModel):
    adult: bool = Field(description="J'ai 18 ans ou plus")


class SellerOut(BaseModel):
    adult: bool
    declared_at: str = Field(description="Date de la déclaration (ISO 8601) ; vide sans déclaration")


class LicenceIn(BaseModel):
    content_id: uuid.UUID
    kind: LicenceKind
    product_id: str = Field(description="app.diniz.licence.p299… : le palier de l'offre")
    apple_jws: str = Field(default="", description="La transaction signée de StoreKit 2 ; vide sur Android")
    google_token: str = Field(default="", description="Le jeton d'achat de Google Play ; vide sur l'iPhone")


class LicenceOut(BaseModel):
    """Une licence achetée, et son certificat."""

    id: uuid.UUID
    number: str = Field(description="DZ-AAAA-NNNNNN")
    content_id: uuid.UUID = Field(description="L'œuvre (elle peut avoir été retirée depuis : la licence reste)")
    title: str
    kind: LicenceKind
    work_kind: str = Field(description="son, film ou photo")
    authors: str = Field(description="Les auteurs, tels qu'à l'achat")
    holder_handle: str = Field(description="Le titulaire")
    credit_line: str = Field(description="Le crédit à faire figurer (exigé pour une licence commerciale)")
    credit_required: bool
    price_cents: int
    product_id: str
    platform: str = Field(description="apple ou google")
    sha256: str = Field(description="L'empreinte du fichier original remis")
    file_extension: str = Field(description="L'extension du fichier original (.wav, .jpg…)")
    cover_url: str = Field(description="La vignette de l'œuvre, à joindre à l'adresse du serveur ; vide sinon")
    rights_state: str = Field(description="KHIS Rights : registered, pending (on réessaie) ou off (pas de registre)")
    rights_registered_at: str = Field(description="Date de l'inscription (ISO 8601) ; vide avant")
    rights_work_id: str
    tree_size: int
    root_hash: str
    refunded: bool = Field(description="Apple ou Google l'ont remboursée : elle ne vaut plus")
    created_at: datetime


class RevenueSaleOut(BaseModel):
    content_id: uuid.UUID
    title: str
    kind: LicenceKind
    buyer_handle: str = Field(description="L'acheteur ; vide si son compte n'existe plus")
    amount_cents: int = Field(description="Ma part de cette vente")
    at: datetime


class PayoutOut(BaseModel):
    state: str = Field(description="« bientot » : les versements arrivent bientôt")
    threshold_cents: int = Field(description="Le seuil d'un versement")


class RevenueOut(BaseModel):
    month: str = Field(description="AAAA-MM")
    total_cents: int = Field(description="Mes parts du mois (déjà déduites celles d'Apple, de Google et de Diniz)")
    count: int = Field(description="Le nombre de licences vendues ce mois")
    sales: list[RevenueSaleOut]
    payout: PayoutOut
