from pydantic import BaseModel, Field


class CollabOut(BaseModel):
    """Mon droit à Collab : l'abonnement en cours et l'invitation offerte."""

    active: bool = Field(description="Abonnement en cours : tout Collab est ouvert")
    until: str = Field(description="Fin de l'abonnement en cours (ISO 8601, UTC) ; vide sans abonnement")
    plan: str = Field(description="« mensuel » ou « annuel » ; vide sans abonnement")
    platform: str = Field(default="", description="« apple » ou « google » : où gérer l'abonnement ; vide sinon")
    guest_project_id: str = Field(
        description="Le projet rejoint avec l'invitation offerte (tout y est ouvert) ; vide si elle n'a pas servi"
    )
    guest_pass_available: bool = Field(
        description="L'invitation offerte est libre : une invitation reçue peut être acceptée sans abonnement"
    )
    store_open: bool = Field(
        default=False,
        description="L'abonnement se vend : faux quand Collab est ouvert à tous (l'app cache alors tout achat)",
    )
    licences_open: bool = Field(
        default=False,
        description="La vente de licences est ouverte : faux en attente (l'app cache alors les pages de licence)",
    )
