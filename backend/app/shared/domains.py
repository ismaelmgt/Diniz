from enum import StrEnum

from app.core.i18n import N_


class ArtDomain(StrEnum):
    """Domaine artistique : chaque domaine a son salon, son aura et son statut Créateur."""

    CINEMA = "cinema"
    MUSIQUE = "musique"
    PHOTO = "photo"
    DANSE = "danse"
    THEATRE = "theatre"
    ECRITURE = "ecriture"
    PEINTURE = "peinture"
    ILLUSTRATION = "illustration"
    STREETART = "streetart"
    NUMERIQUE = "numerique"
    MODE = "mode"
    ARTISANAT = "artisanat"
    ARCHITECTURE = "architecture"
    SOCIETE = "societe"

    @property
    def label(self) -> str:
        return _LABELS[self]


_LABELS: dict[ArtDomain, str] = {
    ArtDomain.CINEMA: N_("Cinéma"),
    ArtDomain.MUSIQUE: N_("Musique"),
    ArtDomain.PHOTO: N_("Photo"),
    ArtDomain.DANSE: N_("Danse"),
    ArtDomain.THEATRE: N_("Théâtre"),
    ArtDomain.ECRITURE: N_("Écriture"),
    ArtDomain.PEINTURE: N_("Peinture"),
    ArtDomain.ILLUSTRATION: N_("Illustration"),
    ArtDomain.STREETART: N_("Street art"),
    ArtDomain.NUMERIQUE: N_("Art numérique"),
    ArtDomain.MODE: N_("Mode"),
    ArtDomain.ARTISANAT: N_("Artisanat"),
    ArtDomain.ARCHITECTURE: N_("Architecture"),
    ArtDomain.SOCIETE: N_("Société"),
}
