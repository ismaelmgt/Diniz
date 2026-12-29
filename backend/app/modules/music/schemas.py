import uuid

from pydantic import BaseModel, Field

# Seules ces licences entrent : elles permettent un usage public, commercial compris, et la synchronisation avec une
# image. Jamais de « NC » (pas d'usage commercial), de « ND » (pas de modification) ni de « SA » (l'œuvre entière
# devrait passer sous la même licence).
LICENSE_LABELS: dict[str, str] = {
    "domaine-public": "Domaine public",
    "cc0": "CC0",
    "cc-by-2.0": "CC BY 2.0",
    "cc-by-2.5": "CC BY 2.5",
    "cc-by-3.0": "CC BY 3.0",
    "cc-by-4.0": "CC BY 4.0",
    # Un morceau du catalogue Epidemic Sound : sous leur licence, réglée par DINIZ (pas une licence libre).
    "epidemic": "Epidemic Sound",
}

LICENSE_URLS: dict[str, str] = {
    "domaine-public": "https://creativecommons.org/publicdomain/mark/1.0/",
    "cc0": "https://creativecommons.org/publicdomain/zero/1.0/",
    "cc-by-2.0": "https://creativecommons.org/licenses/by/2.0/",
    "cc-by-2.5": "https://creativecommons.org/licenses/by/2.5/",
    "cc-by-3.0": "https://creativecommons.org/licenses/by/3.0/",
    "cc-by-4.0": "https://creativecommons.org/licenses/by/4.0/",
    "epidemic": "https://www.epidemicsound.com/",
}

# Les ambiances proposées dans l'app, et ce qu'elles cherchent (les catalogues sont surtout en anglais).
MOODS: dict[str, str] = {
    "Calme": "calm",
    "Joyeux": "happy",
    "Énergique": "energetic",
    "Piano": "piano",
    "Guitare": "guitar",
    "Électro": "electronic",
    "Cinéma": "cinematic",
    "Classique": "classical",
}

# Le passage d'un morceau posé sur une photo (joué en boucle) : sa première minute.
PHOTO_PASSAGE_SECONDS = 60.0
# Un morceau publié seul, monté sur des pistes Son : un quart d'heure au plus.
SOUND_MIX_MAX_SECONDS = 900.0


class TrackOut(BaseModel):
    """Un morceau de la bibliothèque libre."""

    id: uuid.UUID
    title: str
    artist: str
    license: str = Field(description="domaine-public, cc0, cc-by-<version>, ou epidemic (catalogue sous licence)")
    license_label: str = Field(description="La licence en clair (« CC BY 4.0 »)")
    license_url: str
    source_url: str = Field(description="La page d'origine du morceau")
    source: str = Field(description="« Openverse », « Internet Archive » ou « Epidemic Sound »")
    credit: str = Field(description="Le crédit tel qu'il s'affiche sur une œuvre")
    duration: float = Field(description="En secondes ; 0 : inconnue")
    genre: str = Field(description="Son genre s'il est connu ; vide sinon")
    url: str = Field(
        description="Le fichier son, chez sa source (pour l'écouter) ; vide : GET /v1/music/tracks/{id}/listen"
    )


class MusicSourceOut(BaseModel):
    """Un catalogue sous licence proposé en plus de la bibliothèque libre (aujourd'hui : Epidemic Sound)."""

    id: str = Field(description="À passer en `source` à GET /v1/music/tracks")
    name: str = Field(description="Son nom, tel qu'il s'affiche")


class ListenOut(BaseModel):
    """Le lien d'écoute d'un morceau (le morceau entier, pour choisir ; il expire)."""

    url: str


class MusicCreditOut(BaseModel):
    """Le crédit d'un morceau de la bibliothèque utilisé par une œuvre."""

    title: str
    artist: str
    license_label: str
    license_url: str
    source_url: str
    credit: str


def credit_line(title: str, artist: str, license: str) -> str:
    """« Titre » — Artiste · Licence : titre, auteur et licence, comme le demande CC BY ; pour un catalogue sous
    licence, son nom à la place."""
    return f"« {title} » — {artist} · {LICENSE_LABELS.get(license, license)}"
