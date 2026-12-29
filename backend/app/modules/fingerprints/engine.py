"""Le calcul des empreintes, sans base ni réseau : reconnaître une œuvre transformée (son, photo, vidéo).

- Son : les pics du spectrogramme reliés deux à deux, en codes (le principe de Shazam). Un fichier suspect est
  retrouvé s'il partage assez de codes alignés sur un même décalage dans le temps : un extrait, un réencodage, un
  enregistrement au téléphone, un sample mixé sous un autre son. Ralenti, accéléré, transposé ou « sped up » : on
  essaie le fichier suspect sous ces variantes.
- Image : des points clés (ORB) et leur disposition (homographie RANSAC) : une photo recadrée, filtrée, réduite,
  tournée, en miroir, glissée dans un collage ou une capture d'écran. Une vidéo : ses images, une toutes les 2 s.

Le banc d'essai : 494 copies retrouvées sur 515, aucune fausse alerte sur 1 050 témoins.
"""

from __future__ import annotations

import io
import re
import subprocess
from collections import Counter, defaultdict
from dataclasses import dataclass, field
from pathlib import Path
from typing import Any

import cv2
import imageio_ffmpeg  # type: ignore[import-untyped]
import numpy as np

ENGINE_VERSION = "v1"

# ------------------------------------------------------------------------------------------------ son
RATE = 11025
WINDOW = 1024
HOP = 256
FRAME_S = HOP / RATE  # ≈ 23 ms
PEAK_ZONE = (21, 15)  # (fréquences, trames) : un pic est le plus fort de son voisinage
FAN_OUT = 6
TARGET_DT = (2, 64)  # écart entre deux pics reliés, en trames (≈ 0,05 à 1,5 s)
TARGET_DF = 96
SOUND_MIN_VOTES = 25
SOUND_MIN_RATIO = 0.02
SOUND_SURE = 50
DECODE_TIMEOUT = 300.0

SEMITONE = 2 ** (1 / 12)


def _variants() -> list[tuple[str, str]]:
    """Ce qu'on défait sur un fichier suspect, dans l'ordre : le tempo seul, la hauteur seule, la vitesse (les deux,
    comme un disque joué trop vite, le « sped up » des réseaux). Chaque filtre annule la transformation supposée."""
    out: list[tuple[str, str]] = []
    for pct in (-8, -6, -4, -2, 2, 4, 6, 8):
        out.append(("tempo", f"atempo={1 / (1 + pct / 100):.5f}"))
    for st in (-2, -1, 1, 2):
        ratio = SEMITONE**st
        out.append(("pitch", f"asetrate=44100/{ratio:.6f},aresample=44100,atempo={ratio:.6f}"))
    for pct in (-20, -10, 10, 20, 30):
        out.append(("speed", f"asetrate=44100/{1 + pct / 100:.4f},aresample=44100"))
    return out


VARIANTS = _variants()


def _ffmpeg() -> str:
    return str(imageio_ffmpeg.get_ffmpeg_exe())


def decode(path: Path, af: str = "") -> np.ndarray:
    """Le son d'un fichier (son ou vidéo) en mono, 11 025 Hz ; vide s'il n'en a pas."""
    cmd = [_ffmpeg(), "-loglevel", "error", "-i", str(path), "-vn"]
    if af:
        cmd += ["-af", f"aresample=44100,{af}"]
    cmd += ["-ac", "1", "-ar", str(RATE), "-f", "s16le", "-"]
    done = subprocess.run(cmd, capture_output=True, timeout=DECODE_TIMEOUT, check=False)
    if done.returncode != 0:
        return np.zeros(0, np.float32)
    return np.frombuffer(done.stdout, dtype=np.int16).astype(np.float32) / 32768


def _spectrogram(samples: np.ndarray) -> np.ndarray:
    if len(samples) < WINDOW:
        samples = np.pad(samples, (0, WINDOW - len(samples)))
    frames = 1 + (len(samples) - WINDOW) // HOP
    idx = np.arange(WINDOW)[None, :] + HOP * np.arange(frames)[:, None]
    mag = np.abs(np.fft.rfft(samples[idx] * np.hanning(WINDOW)[None, :], axis=1)).T
    return (20 * np.log10(mag + 1e-6)).astype(np.float32)


def _peaks(spec: np.ndarray) -> np.ndarray:
    local_max = cv2.dilate(spec, np.ones(PEAK_ZONE, np.uint8))
    floor = np.median(spec) + 10
    # Sous ~50 Hz : du grondement, peu fiable.
    mask = (spec == local_max) & (spec > floor) & (np.arange(spec.shape[0])[:, None] > 4)
    f, t = np.nonzero(mask)
    order = np.lexsort((f, t))
    return np.stack([t[order], f[order]], axis=1)


def landmarks(samples: np.ndarray) -> tuple[np.ndarray, np.ndarray]:
    """Les codes d'un son (f1 · Δf · Δt sur 23 bits) et la trame de leur premier pic."""
    if len(samples) < RATE:  # moins d'une seconde : rien de fiable
        return np.zeros(0, np.int32), np.zeros(0, np.int32)
    pts = _peaks(_spectrogram(samples))
    codes: list[int] = []
    times: list[int] = []
    n = len(pts)
    for i in range(n):
        t1, f1 = int(pts[i, 0]), int(pts[i, 1])
        linked = 0
        j = i + 1
        while j < n and linked < FAN_OUT:
            t2, f2 = int(pts[j, 0]), int(pts[j, 1])
            dt = t2 - t1
            if dt > TARGET_DT[1]:
                break
            if dt >= TARGET_DT[0] and abs(f2 - f1) < TARGET_DF:
                codes.append((f1 & 0x1FF) << 14 | ((f2 - f1 + 128) & 0xFF) << 6 | (dt & 0x3F))
                times.append(t1)
                linked += 1
            j += 1
    return np.asarray(codes, np.int32), np.asarray(times, np.int32)


@dataclass
class SoundHit:
    ref: str  # l'identifiant de l'œuvre de référence
    votes: int
    offset: int  # en trames : où le début du fichier suspect tombe dans l'œuvre
    suspect_from: float  # en secondes, dans le fichier suspect
    suspect_to: float
    marks: int  # codes du fichier suspect
    variant: str = ""

    @property
    def found(self) -> bool:
        """Assez de codes alignés, en nombre et en proportion du fichier suspect ; un passage mixé sous un autre son
        n'en garde qu'une petite part, mais au-delà de SOUND_SURE codes, ce n'est jamais le hasard (banc d'essai : 16
        au plus pour un fichier sans rapport)."""
        if self.votes < SOUND_MIN_VOTES:
            return False
        return self.votes >= SOUND_SURE or self.votes >= SOUND_MIN_RATIO * max(self.marks, 1)

    @property
    def work_at(self) -> float:
        """Où commence le passage repris, dans l'œuvre de référence (en secondes)."""
        return max(0.0, self.suspect_from + self.offset * FRAME_S)


class SoundTable:
    """Les codes des œuvres de référence : code → [(œuvre, trame)]."""

    def __init__(self) -> None:
        self.table: dict[int, list[tuple[str, int]]] = defaultdict(list)

    def add(self, ref: str, codes: np.ndarray, times: np.ndarray) -> None:
        for code, t in zip(codes.tolist(), times.tolist(), strict=True):
            self.table[code].append((ref, t))

    def search(self, codes: np.ndarray, times: np.ndarray) -> SoundHit | None:
        offsets: dict[str, Counter[int]] = defaultdict(Counter)
        for code, tq in zip(codes.tolist(), times.tolist(), strict=True):
            for ref, tr in self.table.get(code, ()):
                offsets[ref][tr - tq] += 1
        best: tuple[str, int, int] | None = None
        for ref, counter in offsets.items():
            for offset, _ in counter.most_common(3):
                votes = counter[offset - 1] + counter[offset] + counter[offset + 1]
                if best is None or votes > best[1]:
                    best = (ref, votes, offset)
        if best is None:
            return None
        ref, votes, offset = best
        # Le passage repris : les codes du suspect qui tombent sur ce décalage.
        aligned = [
            tq
            for code, tq in zip(codes.tolist(), times.tolist(), strict=True)
            if any(r == ref and abs((tr - tq) - offset) <= 1 for r, tr in self.table.get(code, ()))
        ]
        start = min(aligned) * FRAME_S if aligned else 0.0
        end = max(aligned) * FRAME_S if aligned else 0.0
        return SoundHit(ref, votes, offset, start, end, len(codes))


def search_sound(table: SoundTable, path: Path) -> SoundHit | None:
    """Le fichier tel quel ; s'il ne donne rien de sûr, ses variantes (tempo, hauteur, vitesse)."""
    best = table.search(*landmarks(decode(path)))
    # Reconnu tel quel, et sur une bonne part du fichier : inutile d'essayer les variantes.
    if best is not None and best.votes >= SOUND_MIN_VOTES and best.votes >= SOUND_MIN_RATIO * max(best.marks, 1):
        return best
    for name, af in VARIANTS:
        hit = table.search(*landmarks(decode(path, af)))
        if hit is not None and (best is None or hit.votes > best.votes):
            hit.variant = name
            best = hit
            if hit.votes >= SOUND_MIN_RATIO * max(hit.marks, 1) and hit.found:
                break
    return best


# ------------------------------------------------------------------------------------------------ image
ORB_REF = cv2.ORB.create(nfeatures=1500, scaleFactor=1.2, nlevels=10)
ORB_QUERY = cv2.ORB.create(nfeatures=4000, scaleFactor=1.2, nlevels=10)
IMAGE_MIN_INLIERS = 25
FRAME_EVERY = 2.0  # une image toutes les 2 s dans une vidéo
FRAMES_MAX = 60


def _gray(image: np.ndarray, longest: int) -> np.ndarray:
    h, w = image.shape[:2]
    scale = longest / max(h, w)
    if scale < 1:
        image = cv2.resize(image, (int(w * scale), int(h * scale)), interpolation=cv2.INTER_AREA)
    return cv2.cvtColor(image, cv2.COLOR_BGR2GRAY) if image.ndim == 3 else image


@dataclass
class ImageRef:
    ref: str
    at: float  # l'instant de cette image dans une vidéo (0 pour une photo)
    points: np.ndarray  # (n, 2)
    descriptors: np.ndarray  # (n, 32) octets
    size: tuple[int, int]


def describe(ref: str, image: np.ndarray, at: float = 0.0) -> ImageRef | None:
    gray = _gray(image, 1024)
    kp, des = ORB_REF.detectAndCompute(gray, None)
    if des is None or len(kp) < 10:
        return None
    return ImageRef(ref, at, np.asarray([k.pt for k in kp], np.float32), des, (gray.shape[1], gray.shape[0]))


def read_image(path: Path) -> np.ndarray | None:
    image = cv2.imread(str(path), cv2.IMREAD_COLOR)
    return image if image is not None and image.size else None


_DURATION = re.compile(rb"Duration: (\d+):(\d+):(\d+(?:\.\d+)?)")


def duration(path: Path) -> float:
    """La durée d'un fichier, en secondes, lue dans ce qu'en dit ffmpeg ; 0 si elle est inconnue."""
    done = subprocess.run([_ffmpeg(), "-hide_banner", "-i", str(path)], capture_output=True, timeout=30, check=False)
    found = _DURATION.search(done.stderr)
    return int(found[1]) * 3600 + int(found[2]) * 60 + float(found[3]) if found else 0.0


def video_frames(path: Path, every: float = FRAME_EVERY, limit: int = FRAMES_MAX) -> list[tuple[float, np.ndarray]]:
    """Les images d'une vidéo, une toutes les `every` secondes, avec leur instant ; une vidéo trop longue pour `limit`
    images est parcourue en entier, à intervalles plus grands."""
    seconds = duration(path)
    if seconds > every * limit:
        every = seconds / limit
    cmd = [
        _ffmpeg(),
        "-loglevel",
        "error",
        "-i",
        str(path),
        "-vf",
        f"fps=1/{every:g},scale=960:-2",
        "-frames:v",
        str(limit),
        "-f",
        "image2pipe",
        "-vcodec",
        "png",
        "-",
    ]
    done = subprocess.run(cmd, capture_output=True, timeout=DECODE_TIMEOUT, check=False)
    if done.returncode != 0:
        return []
    frames: list[tuple[float, np.ndarray]] = []
    data = done.stdout
    signature = b"\x89PNG\r\n\x1a\n"
    starts: list[int] = []
    at = data.find(signature) if data else -1
    while at >= 0:
        starts.append(at)
        at = data.find(signature, at + 1)
    for k, start in enumerate(starts):
        end = starts[k + 1] if k + 1 < len(starts) else len(data)
        image = cv2.imdecode(np.frombuffer(data[start:end], np.uint8), cv2.IMREAD_COLOR)
        if image is not None:
            frames.append((k * every, image))
    return frames


def _plausible(h_matrix: np.ndarray | None, ref_size: tuple[int, int], query_size: tuple[int, int]) -> bool:
    """L'image de référence, projetée dans la suspecte, reste-t-elle une image (convexe, ni minuscule ni démesurée,
    sans perspective extrême) ? Sinon les points alignés le sont par hasard."""
    if h_matrix is None or not np.all(np.isfinite(h_matrix)):
        return False
    w, h = ref_size
    corners = np.asarray([[0, 0], [w, 0], [w, h], [0, h]], np.float32).reshape(-1, 1, 2)
    try:
        quad = cv2.perspectiveTransform(corners, h_matrix).reshape(-1, 2).astype(np.float32)
    except cv2.error:
        return False
    if not cv2.isContourConvex(quad):
        return False
    area = cv2.contourArea(quad)
    qw, qh = query_size
    if area < 0.02 * qw * qh or area > 60 * qw * qh:
        return False
    det = np.linalg.det(h_matrix[:2, :2])
    return bool(0.002 < abs(det) < 400 and abs(h_matrix[2, 0]) < 0.002 and abs(h_matrix[2, 1]) < 0.002)


@dataclass
class ImageHit:
    ref: str
    inliers: int
    ref_at: float  # l'instant de l'image retrouvée dans la vidéo de référence
    suspect_at: float = 0.0  # l'instant dans la vidéo suspecte
    mirrored: bool = False

    @property
    def found(self) -> bool:
        return self.inliers >= IMAGE_MIN_INLIERS


# Beaucoup d'images de référence (les vidéos d'un projet : une image toutes les 2 s) : un index approché (LSH) désigne
# d'abord les quelques images qui partagent le plus de points avec l'image suspecte ; seules celles-ci passent la
# comparaison complète (appariement exact, homographie). En dessous de ce nombre, toutes y passent, comme avant.
PREFILTER_FROM = 8
PREFILTER_KEEP = 4
PREFILTER_DISTANCE = 48  # distance de Hamming (sur 256 bits) d'un point qui compte comme une voix


@dataclass
class ImageTable:
    refs: list[ImageRef] = field(default_factory=list)
    _index: cv2.FlannBasedMatcher | None = field(default=None, init=False, repr=False)
    _indexed: int = field(default=0, init=False, repr=False)

    def _candidates(self, des: np.ndarray) -> list[ImageRef]:
        """Les images de référence à comparer en entier : toutes s'il y en a peu, sinon celles que l'index désigne."""
        if len(self.refs) < PREFILTER_FROM:
            return self.refs
        if self._index is None or self._indexed != len(self.refs):
            index = cv2.FlannBasedMatcher(
                {"algorithm": 6, "table_number": 6, "key_size": 12, "multi_probe_level": 1}, {"checks": 32}
            )
            index.add([ref.descriptors for ref in self.refs])
            index.train()
            self._index, self._indexed = index, len(self.refs)
        votes: Counter[int] = Counter()
        for pair in self._index.knnMatch(des, k=1):
            if pair and pair[0].distance < PREFILTER_DISTANCE:
                votes[pair[0].imgIdx] += 1
        return [self.refs[i] for i, _ in votes.most_common(PREFILTER_KEEP)]

    def search(self, image: np.ndarray) -> ImageHit | None:
        straight = self._search(image)
        mirrored = self._search(cv2.flip(image, 1))
        if mirrored is not None and (straight is None or mirrored.inliers > straight.inliers):
            mirrored.mirrored = True
            return mirrored
        return straight

    def _search(self, image: np.ndarray) -> ImageHit | None:
        gray = _gray(image, 1600)
        kp, des = ORB_QUERY.detectAndCompute(gray, None)
        if des is None or len(kp) < 10:
            return None
        qh, qw = gray.shape[:2]
        matcher = cv2.BFMatcher(cv2.NORM_HAMMING)
        best: ImageHit | None = None
        for ref in self._candidates(des):
            pairs = matcher.knnMatch(ref.descriptors, des, k=2)
            good = [p[0] for p in pairs if len(p) == 2 and p[0].distance < 0.75 * p[1].distance]
            if len(good) < 8:
                continue
            src = ref.points[[m.queryIdx for m in good]].reshape(-1, 1, 2)
            dst = np.asarray([kp[m.trainIdx].pt for m in good], np.float32).reshape(-1, 1, 2)
            h_matrix, mask = cv2.findHomography(src, dst, cv2.RANSAC, 6.0)
            inliers = int(mask.sum()) if mask is not None else 0
            if inliers and not _plausible(h_matrix, ref.size, (qw, qh)):
                inliers = 0
            if inliers and (best is None or inliers > best.inliers):
                best = ImageHit(ref.ref, inliers, ref.at)
        return best


# ------------------------------------------------------------------------------------------------ stockage
def pack(arrays: dict[str, np.ndarray]) -> bytes:
    buffer = io.BytesIO()
    named: dict[str, Any] = dict(arrays)
    np.savez_compressed(buffer, **named)
    return buffer.getvalue()


def unpack(blob: bytes) -> dict[str, np.ndarray]:
    with np.load(io.BytesIO(blob), allow_pickle=False) as data:
        return {k: data[k] for k in data.files}


def pack_images(refs: list[ImageRef]) -> bytes:
    """Les points clés de plusieurs images (une photo, ou les images d'une vidéo) dans un seul bloc."""
    if not refs:
        return b""
    counts = np.asarray([len(r.points) for r in refs], np.int32)
    return pack(
        {
            "counts": counts,
            "at": np.asarray([r.at for r in refs], np.float32),
            "sizes": np.asarray([r.size for r in refs], np.int32),
            "points": np.concatenate([r.points for r in refs]),
            "descriptors": np.concatenate([r.descriptors for r in refs]),
        }
    )


def unpack_images(ref: str, blob: bytes) -> list[ImageRef]:
    if not blob:
        return []
    data = unpack(blob)
    out, start = [], 0
    for count, at, size in zip(data["counts"].tolist(), data["at"].tolist(), data["sizes"].tolist(), strict=True):
        out.append(
            ImageRef(
                ref,
                float(at),
                data["points"][start : start + count],
                data["descriptors"][start : start + count],
                (int(size[0]), int(size[1])),
            )
        )
        start += count
    return out
