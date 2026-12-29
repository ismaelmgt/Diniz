import uuid
from enum import StrEnum
from typing import Literal

from pydantic import BaseModel, Field, field_validator, model_validator

from app.modules.media.filters import ADJUSTMENTS, FILTERS, POSITIVE


class MediaKind(StrEnum):
    IMAGE = "image"
    VIDEO = "video"
    # Son posé sur une publication (photos, carrousel) : joué en boucle pendant qu'on la regarde.
    AUDIO = "audio"


class MediaOut(BaseModel):
    id: uuid.UUID
    kind: MediaKind
    url: str = Field(description="Chemin du fichier, à joindre à l'adresse du serveur. Accepte les requêtes Range.")
    width: int = Field(description="Largeur en pixels, 0 si inconnue")
    height: int = Field(description="Hauteur en pixels, 0 si inconnue")
    dominant_color: str = Field(description="Couleur dominante #RRGGBB (images), vide si inconnue")
    duration: float = Field(default=0, description="Durée en secondes (vidéo, son) ; 0 si inconnue ou photo")
    poster_url: str = Field(default="", description="Couverture d'une vidéo (l'instant choisi) ; vide sinon")
    texts: list["TextLayer"] = Field(
        default_factory=list,
        description="Photo : les textes qui n'apparaissent qu'un temps, que l'app dessine par-dessus pendant qu'on la "
        "regarde (ceux qui restent tout du long sont dans l'image)",
    )
    eco_url: str = Field(
        default="",
        description="Version économie : photo de 720 px, vidéo MP4 de 640 px de grand côté ; vide tant qu'elle n'est "
        "pas prête (l'app prend alors `url`)",
    )
    standard_url: str = Field(
        default="",
        description="Version standard : photo de 1 080 px, vidéo MP4 de 854 px ; vide si elle n'existe pas (média "
        "déjà petit) ou pas encore",
    )
    stream_url: str = Field(
        default="",
        description="Vidéo : flux adaptatif HLS (liste maîtresse .m3u8) qui réunit les paliers ; le lecteur choisit "
        "selon le débit. Vide pour une photo, ou tant qu'il n'est pas prêt",
    )


Aspect = Literal["original", "1:1", "4:5", "9:16", "16:9"]
ASPECTS: dict[str, float] = {"1:1": 1.0, "4:5": 4 / 5, "9:16": 9 / 16, "16:9": 16 / 9}


class CropRect(BaseModel):
    """Le cadrage : un rectangle dans l'image (déjà tournée, retournée et redressée), en proportions de 0 à 1."""

    x: float = Field(ge=0, le=1)
    y: float = Field(ge=0, le=1)
    w: float = Field(gt=0, le=1)
    h: float = Field(gt=0, le=1)

    @model_validator(mode="after")
    def _inside(self) -> "CropRect":
        if self.x + self.w > 1.0001 or self.y + self.h > 1.0001:
            raise ValueError("Le cadrage sort de l'image.")
        return self


TextStyle = Literal["titre", "simple", "bandeau"]
# Les polices du texte par-dessus ; vide : celle du style (« titre » : l'italique des œuvres, sinon l'interface).
TextFont = Literal["", "titre", "simple", "machine", "affiche", "manuscrit", "elegant", "arrondi"]
TextAlign = Literal["center", "left", "right"]


class TextLayer(BaseModel):
    """Un texte écrit par-dessus l'image : il est incrusté au rendu, comme les retouches.

    « titre » : l'italique des œuvres ; « simple » : la police de l'interface ; « bandeau » : sur un fond plein, de
    la couleur choisie (le texte prend alors le noir ou le blanc, le plus lisible des deux).
    """

    text: str = Field(min_length=1, max_length=280)
    style: TextStyle = "titre"
    color: str = Field(default="#FFFFFF", pattern=r"^#[0-9A-Fa-f]{6}$", description="#RRGGBB")
    x: float = Field(default=0.5, ge=0, le=1, description="Centre du texte, en proportion de la largeur")
    y: float = Field(default=0.5, ge=0, le=1, description="Centre du texte, en proportion de la hauteur")
    size: float = Field(default=0.08, ge=0.02, le=0.4, description="Taille des lettres, en proportion de la largeur")
    rotation: float = Field(default=0, ge=-180, le=180, description="En degrés, dans le sens des aiguilles")
    font: TextFont = Field(default="", description="La police ; vide : celle du style")
    align: TextAlign = Field(default="center", description="L'alignement des lignes")
    start: float = Field(default=0, ge=0, description="Sur une vidéo ou un montage : quand il apparaît, en secondes")
    end: float = Field(
        default=0, ge=0, description="Quand il disparaît, en secondes ; 0 : jusqu'au bout (tout du long, par défaut)"
    )

    @model_validator(mode="after")
    def _span(self) -> "TextLayer":
        if self.end and self.end < self.start + 0.2:
            raise ValueError("Un texte dure au moins un cinquième de seconde.")
        return self

    @property
    def font_key(self) -> str:
        """La police qui dessine ce texte."""
        return self.font or ("titre" if self.style == "titre" else "simple")


class MediaEdit(BaseModel):
    """Ce que la retouche a décidé pour un média, sans jamais toucher à l'original."""

    filter: str = Field(default="", description="Nom du filtre (GET /v1/media/filters) ; vide : aucun")
    filter_version: int = Field(default=1, ge=1, description="Version du filtre retenue")
    intensity: int = Field(default=100, ge=0, le=100, description="Intensité du filtre")
    adjust: dict[str, int] = Field(
        default_factory=dict,
        description="Réglages : exposure, brightness, contrast, highlights, shadows, saturation, vibrance, warmth, "
        "tint, sharpness, structure (−100 à 100) ; grain, vignette, fade (0 à 100). Absent : 0.",
    )
    crop: CropRect = Field(
        default_factory=lambda: CropRect(x=0, y=0, w=1, h=1),
        description="Cadrage ; l'image entière : le format du carrousel, au centre",
    )
    quarter_turns: int = Field(default=0, ge=0, le=3, description="Quarts de tour dans le sens des aiguilles")
    straighten: float = Field(default=0, ge=-45, le=45, description="Redressement en degrés")
    corners: list[float] = Field(
        default_factory=list,
        description="Redresser une œuvre photographiée (photo seulement) : ses 4 coins dans l'image d'origine, en "
        "proportion (x, y) — haut-gauche, haut-droit, bas-droit, bas-gauche ; vide : rien",
    )
    neutral: bool = Field(default=False, description="Photo : neutraliser le reflet jaune d'un éclairage de salle")
    mirror: bool = False
    trim_start: float = Field(default=0, ge=0, description="Vidéo : début gardé, en secondes")
    trim_end: float = Field(default=0, ge=0, description="Vidéo : fin gardée, en secondes ; 0 : jusqu'au bout")
    speed: float = Field(default=1, description="Vidéo : 0,5, 1, 1,5 ou 2")
    volume: int = Field(default=100, ge=0, le=100, description="Vidéo : volume du son d'origine")
    cover_time: float = Field(default=0, ge=0, description="Vidéo : instant de la couverture, dans la vidéo coupée")
    fade_in: float = Field(default=0, ge=0, le=10, description="Vidéo : fondu d'entrée du son d'origine, en secondes")
    fade_out: float = Field(default=0, ge=0, le=10, description="Vidéo : fondu de sortie du son d'origine, en secondes")
    texts: list[TextLayer] = Field(
        default_factory=list, max_length=10, description="Textes écrits par-dessus, incrustés au rendu"
    )

    @field_validator("corners")
    @classmethod
    def _four_corners(cls, value: list[float]) -> list[float]:
        if value and (len(value) != 8 or not all(0 <= v <= 1 for v in value)):
            raise ValueError("Quatre coins, chacun en proportion de l'image (de 0 à 1).")
        return value

    @field_validator("filter")
    @classmethod
    def _known_filter(cls, value: str) -> str:
        if value and value not in FILTERS:
            raise ValueError("Filtre inconnu.")
        return value

    @field_validator("adjust")
    @classmethod
    def _known_adjustments(cls, value: dict[str, int]) -> dict[str, int]:
        for name, amount in value.items():
            if name not in ADJUSTMENTS:
                raise ValueError(f"Réglage inconnu : {name}.")
            low = 0 if name in POSITIVE else -100
            if not low <= amount <= 100:
                raise ValueError(f"{name} : de {low} à 100.")
        return value

    @field_validator("speed")
    @classmethod
    def _known_speed(cls, value: float) -> float:
        if value not in (0.5, 1, 1.5, 2):
            raise ValueError("Vitesse : 0,5, 1, 1,5 ou 2.")
        return value

    @model_validator(mode="after")
    def _trim(self) -> "MediaEdit":
        if self.trim_end and self.trim_end <= self.trim_start + 0.5:
            raise ValueError("La vidéo coupée doit durer au moins une demi-seconde.")
        return self


# ─── Montage : une seule vidéo, montée sur des pistes ───

MONTAGE_WIDTH, MONTAGE_HEIGHT = 1080, 1920  # toujours vertical, au format du fil (9:16)


class MontageClip(BaseModel):
    """Une prise de la piste Vidéo, dans l'ordre. Une même prise coupée en deux donne deux prises."""

    upload_id: uuid.UUID
    edit: MediaEdit = Field(default_factory=MediaEdit, description="Ses retouches : coupe, vitesse, volume, filtre…")
    photo_duration: float = Field(default=3, ge=0.5, le=30, description="Une photo : combien de secondes elle dure")


class MontageLayer(BaseModel):
    """Une photo ou une vidéo posée par-dessus, de `start` à `end` (secondes du montage)."""

    upload_id: uuid.UUID
    edit: MediaEdit = Field(default_factory=MediaEdit)
    start: float = Field(ge=0)
    end: float = Field(gt=0)
    x: float = Field(default=0.5, ge=0, le=1, description="Centre, en proportion de la largeur")
    y: float = Field(default=0.5, ge=0, le=1, description="Centre, en proportion de la hauteur")
    width: float = Field(default=0.4, ge=0.05, le=1, description="Largeur, en proportion de la largeur du montage")
    rotation: float = Field(default=0, ge=-180, le=180, description="En degrés, dans le sens des aiguilles")

    @model_validator(mode="after")
    def _span(self) -> "MontageLayer":
        if self.end < self.start + 0.2:
            raise ValueError("Un élément posé par-dessus dure au moins un cinquième de seconde.")
        return self


SOUND_LANES = 8


class SoundLane(BaseModel):
    """Une piste Son, telle que le mixeur la règle : son volume, muette ou non, et si elle baisse d'elle-même quand les
    autres se font entendre (la musique sous la voix). « Seule » n'est qu'un réglage d'écoute : il n'est pas gardé."""

    volume: int = Field(default=100, ge=0, le=100, description="Le volume de toute la piste, en plus de chaque morceau")
    muted: bool = Field(default=False, description="Muette : on ne l'entend plus, ni à l'écoute ni à la sortie")
    ducked: bool = Field(
        default=False,
        description="Elle baisse d'elle-même quand une autre piste, ou le son des prises, se fait entendre",
    )


class MontageSound(BaseModel):
    """Un morceau de son posé sur le montage : un passage d'un fichier son, de `start` (secondes du montage).

    Le fichier est un envoi de l'auteur (`upload_id`), un morceau de la bibliothèque libre (`track_id`) ou un son repris
    sur Diniz (`sound_id`). Couper un
    son aux ciseaux en donne deux, qui lisent chacun leur passage du même fichier (`offset`, `length`).
    """

    upload_id: str = Field(
        default="", max_length=36, description="L'envoi du son ; vide : un morceau de la bibliothèque"
    )
    track_id: str = Field(
        default="", max_length=36, description="Le morceau de la bibliothèque libre ; vide : un envoi"
    )
    sound_id: str = Field(
        default="", max_length=36, description="Un son repris à un autre (ou à soi) sur Diniz ; vide : un envoi"
    )
    start: float = Field(default=0, ge=0, description="Quand on l'entend, en secondes du montage")
    offset: float = Field(default=0, ge=0, description="Où il commence dans le fichier son, en secondes")
    length: float = Field(default=0, ge=0, description="Combien de temps on l'entend ; 0 : jusqu'au bout du fichier")
    volume: int = Field(default=100, ge=0, le=100)
    fade_in: float = Field(default=0, ge=0, le=10, description="Fondu d'entrée, en secondes")
    fade_out: float = Field(default=0, ge=0, le=10, description="Fondu de sortie, en secondes")
    lane: int = Field(default=0, ge=0, lt=SOUND_LANES, description="La piste Son où il est posé (mixeur)")

    @model_validator(mode="after")
    def _one_source(self) -> "MontageSound":
        sources = [s for s in (self.upload_id, self.track_id, self.sound_id) if s]
        if len(sources) != 1:
            raise ValueError("Un son vient d'un envoi, de la bibliothèque ou d'un son repris : un seul des trois.")
        uuid.UUID(sources[0])
        return self


class MontageText(TextLayer):
    """Un texte de la piste Texte, de `start` à `end` (secondes du montage ; `end` à 0 : jusqu'au bout)."""


class Montage(BaseModel):
    """Le montage d'une publication : la piste Vidéo, ce qui passe par-dessus, les textes et le son posé."""

    clips: list[MontageClip] = Field(
        default_factory=list, max_length=30, description="La piste Vidéo, dans l'ordre ; vide : pas de montage"
    )
    # Autant de pistes Dessus et Texte que voulu : ce qui se chevauche se superpose, le dernier de la liste au-dessus.
    layers: list[MontageLayer] = Field(default_factory=list, max_length=20)
    texts: list[MontageText] = Field(default_factory=list, max_length=50)
    sound_start: float = Field(default=0, ge=0, description="Quand le son posé commence, en secondes du montage")
    sound_volume: int = Field(default=100, ge=0, le=100, description="Volume du son posé")
    sound_fade_in: float = Field(default=0, ge=0, le=10, description="Fondu d'entrée du son posé, en secondes")
    sound_fade_out: float = Field(default=0, ge=0, le=10, description="Fondu de sortie du son posé, en secondes")
    sounds: list[MontageSound] = Field(
        default_factory=list,
        max_length=40,
        description="Les pistes Son : autant de morceaux que voulu ; vide : le son du brouillon, réglé par sound_*",
    )
    lanes: list[SoundLane] = Field(
        default_factory=list,
        max_length=SOUND_LANES,
        description="Le mixeur : les réglages de chaque piste Son, par numéro ; sans réglage : 100 %, entendue",
    )

    clip_lane: SoundLane = Field(
        default_factory=SoundLane,
        description="Le mixeur pour le son des prises (la vidéo) : son volume, muet, ou baissé sous les pistes Son",
    )

    def lane(self, index: int) -> SoundLane:
        """Les réglages d'une piste Son ; une piste que le mixeur n'a pas touchée garde ceux par défaut."""
        return self.lanes[index] if 0 <= index < len(self.lanes) else SoundLane()

    def upload_ids(self) -> set[uuid.UUID]:
        return {c.upload_id for c in self.clips} | {layer.upload_id for layer in self.layers}

    def sound_upload_ids(self) -> set[uuid.UUID]:
        return {uuid.UUID(s.upload_id) for s in self.sounds if s.upload_id}

    def sound_ids(self) -> list[uuid.UUID]:
        """Les sons repris sur Diniz, dans l'ordre (le nom de leur auteur s'affiche sur l'œuvre)."""
        return list(dict.fromkeys(uuid.UUID(s.sound_id) for s in self.sounds if s.sound_id))

    def sound_track_ids(self) -> list[uuid.UUID]:
        """Les morceaux de la bibliothèque utilisés, dans l'ordre (leurs crédits s'affichent sur l'œuvre)."""
        return list(dict.fromkeys(uuid.UUID(s.track_id) for s in self.sounds if s.track_id))


class FilterOut(BaseModel):
    """Un filtre du catalogue : ses réglages, pour que l'aperçu des apps suive le rendu du serveur."""

    name: str
    version: int
    adjust: dict[str, int]
    mono: bool
    family: str = Field(default="", description="Sa famille (« Chauds », « Film »…), dans l'ordre de l'écran")


class UploadIn(BaseModel):
    """Déclarer un fichier avant de l'envoyer par morceaux."""

    mime: str = Field(min_length=3, max_length=40, description="image/jpeg, video/mp4, audio/mp4…")
    size: int = Field(gt=0, description="Taille exacte en octets")
    sha256: str = Field(min_length=64, max_length=64, pattern="^[0-9a-f]{64}$", description="Empreinte du fichier")


UploadState = Literal["en_envoi", "pret", "echec"]


class UploadOut(BaseModel):
    id: uuid.UUID
    state: UploadState = Field(description="en_envoi : des morceaux manquent ; pret : le média existe ; echec")
    received: int = Field(description="Octets déjà reçus : reprendre à partir d'ici")
    size: int
    chunk_size: int = Field(description="Taille conseillée des morceaux")
    media_id: str = Field(description="Le média, une fois l'envoi fini et vérifié ; vide avant")
    failure: str = Field(description="Raison de l'échec ; vide sinon")


MediaOut.model_rebuild()
