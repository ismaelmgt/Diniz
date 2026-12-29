"""Service de sens : lit une œuvre (quelques images, ou à défaut son texte) et rend un vecteur normé. SANS ÉTAT.

    python -m diniz_sens.service --model <dossier du modèle SigLIP 2> --port 8102

Sert au serveur DINIZ, sur la même machine, à n'opposer en battle que des œuvres de même thème, et au fil « Pour toi »
à rapprocher les œuvres qui se ressemblent. Le modèle (google/siglip2-base-patch16-224, Apache 2.0, multilingue)
tourne sur le processeur. Le service ne garde rien : ni image, ni texte, ni journal des requêtes.

POST /v1/sens  {"images": [JPEG en base64…], "text": "titre et description"}
            →  {"model": "...", "vector": [...], "from": "images" | "text"}
GET  /v1/health

Une œuvre avec images est lue par ses images (moyenne des vecteurs de chacune) : chez SigLIP, une image et un texte
qui se correspondent restent loin en cosinus (l'écart des modalités), mêler les deux brouillerait la comparaison.
Une œuvre sans image (un texte seul) est lue par son texte ; elle ne ressemblera qu'à d'autres textes.
"""

from __future__ import annotations

import argparse
import base64
import io
import json
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from typing import Any, Dict, List

import torch
from PIL import Image
from transformers import AutoModel, AutoProcessor

MAX_IMAGES = 8
MAX_BODY = 8 * 1024 * 1024
TEXT_TOKENS = 64  # SigLIP a appris avec des textes complétés à 64 jetons


def _features(output: Any) -> torch.Tensor:
    """Selon la version de transformers, `get_*_features` rend le tenseur ou une sortie qui le porte."""
    if isinstance(output, torch.Tensor):
        return output
    return output.pooler_output


class Reader:
    def __init__(self, model_dir: Path) -> None:
        # Le nom du modèle tel que Hugging Face le range (…/models--google--siglip2-…/snapshots/<version>).
        cached = model_dir.resolve().parent.parent.name
        self.name = cached.replace("models--", "", 1).replace("--", "/") if cached.startswith("models--") else "siglip2"
        self.model = AutoModel.from_pretrained(model_dir).eval()
        self.processor = AutoProcessor.from_pretrained(model_dir)

    @torch.inference_mode()
    def read(self, images: List[Image.Image], text: str) -> Dict[str, Any]:
        if images:
            inputs = self.processor(images=images, return_tensors="pt")
            each = torch.nn.functional.normalize(_features(self.model.get_image_features(**inputs)), dim=-1)
            vector, source = each.mean(dim=0), "images"
        elif text.strip():
            inputs = self.processor(
                text=[text], padding="max_length", max_length=TEXT_TOKENS, truncation=True, return_tensors="pt"
            )
            vector, source = _features(self.model.get_text_features(**inputs))[0], "text"
        else:
            raise ValueError("rien à lire")
        vector = torch.nn.functional.normalize(vector, dim=-1)
        return {"model": self.name, "vector": [round(float(x), 6) for x in vector], "from": source}


def handle(reader: Reader, body: Dict[str, Any]) -> Dict[str, Any]:
    images = []
    for item in body.get("images", [])[:MAX_IMAGES]:
        with Image.open(io.BytesIO(base64.b64decode(item))) as image:
            images.append(image.convert("RGB"))
    return reader.read(images, str(body.get("text", ""))[:1000])


def make_handler(reader: Reader) -> type:
    class Handler(BaseHTTPRequestHandler):
        def _send(self, code: int, payload: Dict[str, Any]) -> None:
            data = json.dumps(payload).encode("utf-8")
            self.send_response(code)
            self.send_header("Content-Type", "application/json")
            self.send_header("Content-Length", str(len(data)))
            self.end_headers()
            self.wfile.write(data)

        def do_GET(self) -> None:  # noqa: N802
            if self.path == "/v1/health":
                self._send(200, {"ok": True, "model": reader.name})
            else:
                self._send(404, {"error": "inconnu"})

        def do_POST(self) -> None:  # noqa: N802
            if self.path != "/v1/sens":
                self._send(404, {"error": "inconnu"})
                return
            length = int(self.headers.get("Content-Length", "0"))
            if length > MAX_BODY:
                self._send(413, {"error": "trop lourd"})
                return
            try:
                self._send(200, handle(reader, json.loads(self.rfile.read(length) or b"{}")))
            except (ValueError, OSError):
                self._send(400, {"error": "illisible"})

        def log_message(self, *_: Any) -> None:  # rien n'est journalisé
            return

    return Handler


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("--model", type=Path, required=True)
    parser.add_argument("--host", default="127.0.0.1")
    parser.add_argument("--port", type=int, default=8102)
    parser.add_argument("--threads", type=int, default=4, help="cœurs du processeur pris au plus")
    args = parser.parse_args()
    torch.set_num_threads(args.threads)
    reader = Reader(args.model)
    ThreadingHTTPServer((args.host, args.port), make_handler(reader)).serve_forever()


if __name__ == "__main__":
    main()
