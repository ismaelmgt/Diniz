"""Les détecteurs de l'examen : deux modèles libres (Apache 2.0), lus sur le disque, sans réseau.

- `models/nsfw` (LukeJacob2023/nsfw-image-detector, ViT) : dessins, hentai, neutre, porno, suggestif.
  sexual = porno + hentai (explicite, photo ou dessin) ; nudity = suggestif.
- `models/violence` (jaranohaal/vit-base-violence-detection, ViT) : non violent, violent.
  Ses étiquettes ne sont pas nommées ; le jeu d'entraînement (Real Life Violence Situations) range « NonViolence »
  avant « Violence » : l'indice 1 est « violent » (réglable, vérifié à l'essai).
"""

from __future__ import annotations

import hashlib
from dataclasses import dataclass
from pathlib import Path
from typing import Any, Dict, List

import torch
from PIL import Image
from safetensors.torch import load_file
from transformers import ViTConfig, ViTForImageClassification, ViTImageProcessor

SEXUAL = ("porn", "hentai")
NUDITY = ("sexy",)
BATCH = 16


@dataclass
class Detector:
    processor: Any
    model: Any
    labels: Dict[int, str]
    fingerprint: str


def fingerprint(folder: Path) -> str:
    """L'empreinte des poids : elle change quand le modèle change, et l'audit réexamine alors la base."""
    digest = hashlib.sha256()
    with (folder / "model.safetensors").open("rb") as f:
        for chunk in iter(lambda: f.read(1 << 20), b""):
            digest.update(chunk)
    return digest.hexdigest()


def timm_to_transformers(sd: Dict[str, torch.Tensor], layers: int, hidden: int) -> Dict[str, torch.Tensor]:
    """Les poids d'un ViT enregistré par timm, renommés pour transformers : le même réseau, d'autres noms. L'attention
    de timm range requête, clé et valeur dans un seul tenseur (`qkv`) : on le coupe en trois, dans cet ordre."""
    out = {
        "vit.embeddings.cls_token": sd["cls_token"],
        "vit.embeddings.position_embeddings": sd["pos_embed"],
        "vit.embeddings.patch_embeddings.projection.weight": sd["patch_embed.proj.weight"],
        "vit.embeddings.patch_embeddings.projection.bias": sd["patch_embed.proj.bias"],
        "vit.layernorm.weight": sd["norm.weight"],
        "vit.layernorm.bias": sd["norm.bias"],
        "classifier.weight": sd["head.weight"],
        "classifier.bias": sd["head.bias"],
    }
    for i in range(layers):
        b, h = f"blocks.{i}.", f"vit.encoder.layer.{i}."
        q, k, v = sd[b + "attn.qkv.weight"].split(hidden, dim=0)
        qb, kb, vb = sd[b + "attn.qkv.bias"].split(hidden, dim=0)
        pairs = {
            "layernorm_before": "norm1",
            "attention.output.dense": "attn.proj",
            "layernorm_after": "norm2",
            "intermediate.dense": "mlp.fc1",
            "output.dense": "mlp.fc2",
        }
        for ours, theirs in pairs.items():
            out[h + ours + ".weight"] = sd[b + theirs + ".weight"]
            out[h + ours + ".bias"] = sd[b + theirs + ".bias"]
        for name, weight, bias in (("query", q, qb), ("key", k, kb), ("value", v, vb)):
            out[h + f"attention.attention.{name}.weight"] = weight
            out[h + f"attention.attention.{name}.bias"] = bias
    return out


def load(folder: Path, device: str) -> Detector:
    processor = ViTImageProcessor.from_pretrained(str(folder), local_files_only=True)
    weights = load_file(str(folder / "model.safetensors"))
    if "blocks.0.attn.qkv.weight" in weights:
        # Enregistré par timm (le modèle de la violence) : chargé tel quel, transformers ignorerait tous ses poids et
        # répondrait au hasard. On le convertit, et le chargement strict vérifie que chaque poids est repris.
        config = ViTConfig.from_pretrained(str(folder), local_files_only=True)
        config.layer_norm_eps = 1e-6  # celui de timm
        model = ViTForImageClassification(config)
        model.load_state_dict(timm_to_transformers(weights, config.num_hidden_layers, config.hidden_size), strict=True)
    else:
        model = ViTForImageClassification.from_pretrained(str(folder), local_files_only=True)
    model = model.to(device).eval()
    labels = {int(k): str(v).lower() for k, v in model.config.id2label.items()}
    return Detector(processor, model, labels, fingerprint(folder))


class Screener:
    def __init__(self, models: Path, device: str = "cpu", violent_index: int = 1) -> None:
        self.device = device
        self.nsfw = load(models / "nsfw", device)
        self.violence = load(models / "violence", device)
        self.violent_index = violent_index
        self.tool = "diniz-screen"
        self.version = f"nsfw-{self.nsfw.fingerprint[:8]}+violence-{self.violence.fingerprint[:8]}+v1"

    def _probabilities(self, detector: Detector, images: List[Image.Image]) -> torch.Tensor:
        out = []
        for start in range(0, len(images), BATCH):
            inputs = detector.processor(images=images[start : start + BATCH], return_tensors="pt").to(self.device)
            with torch.no_grad():
                out.append(detector.model(**inputs).logits.softmax(-1).cpu())
        return torch.cat(out) if out else torch.empty(0)

    def scores(self, images: List[Image.Image]) -> List[Dict[str, float]]:
        """Pour chaque image : `sexual`, `nudity`, `violence`, de 0 à 1."""
        if not images:
            return []
        nsfw = self._probabilities(self.nsfw, images)
        violence = self._probabilities(self.violence, images)
        index = {name: i for i, name in self.nsfw.labels.items()}
        found = []
        for i in range(len(images)):
            found.append(
                {
                    "sexual": round(float(sum(nsfw[i, index[n]] for n in SEXUAL if n in index)), 4),
                    "nudity": round(float(sum(nsfw[i, index[n]] for n in NUDITY if n in index)), 4),
                    "violence": round(float(violence[i, self.violent_index]), 4),
                }
            )
        return found
