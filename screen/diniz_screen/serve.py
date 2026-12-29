"""Service d'examen des images de DINIZ. SANS ÉTAT, sur la machine du serveur (127.0.0.1 seulement).

    python3 -m diniz_screen.serve --models models --allow ../backend/media --allow "$TMPDIR" --port 8200

POST /v1/screen {"images": ["/chemin/a.jpg", …]} → {"tool", "version", "results": [{"path", "scores": {…}}]}
GET  /v1/health → {"tool", "version"}

Il ne lit que les fichiers sous les dossiers permis (`--allow`), ne garde rien, ne journalise aucune requête.
Les images ne quittent jamais la machine.
"""

from __future__ import annotations

import argparse
import json
import os
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from threading import Lock
from typing import Any, Dict, List

import torch
from PIL import Image, ImageFile, ImageStat

from diniz_screen.detectors import Screener

ImageFile.LOAD_TRUNCATED_IMAGES = True
MAX_IMAGES = 400
# Une image presque unie (un fondu au noir, un aplat) : rien à voir. Le détecteur de nudité y voit à tort du sexuel
# (0,93 sur une image toute noire) ; on ne la lui montre pas.
UNIFORM_STD = 6.0


def uniform(image: Image.Image) -> bool:
    return float(ImageStat.Stat(image.convert("L").resize((64, 64))).stddev[0]) < UNIFORM_STD


def allowed(path: Path, roots: List[Path]) -> bool:
    resolved = path.resolve()
    return any(resolved == r or r in resolved.parents for r in roots)


def handle(screener: Screener, roots: List[Path], body: Dict[str, Any]) -> Dict[str, Any]:
    paths = [str(p) for p in body.get("images", [])][:MAX_IMAGES]
    for p in paths:
        if not allowed(Path(p), roots):
            raise PermissionError(p)
    images, readable = [], []
    for p in paths:
        try:
            with Image.open(p) as image:
                rgb = image.convert("RGB")
        except OSError:
            continue  # illisible : rien à montrer, donc rien à examiner
        if uniform(rgb):
            continue  # presque unie : rien à voir
        images.append(rgb)
        readable.append(p)
    scores = dict(zip(readable, screener.scores(images)))
    empty = {"sexual": 0.0, "nudity": 0.0, "violence": 0.0}
    return {
        "tool": screener.tool,
        "version": screener.version,
        "results": [{"path": p, "scores": scores.get(p, empty)} for p in paths],
    }


def make_handler(screener: Screener, roots: List[Path]) -> type:
    lock = Lock()  # un examen à la fois : les modèles ne sont pas faits pour être appelés en parallèle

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
                self._send(200, {"tool": screener.tool, "version": screener.version})
            else:
                self._send(404, {"error": "inconnu"})

        def do_POST(self) -> None:  # noqa: N802
            if self.path != "/v1/screen":
                self._send(404, {"error": "inconnu"})
                return
            try:
                length = int(self.headers.get("Content-Length", "0"))
                body = json.loads(self.rfile.read(length).decode("utf-8") or "{}")
                with lock:
                    self._send(200, handle(screener, roots, body))
            except PermissionError:
                self._send(403, {"error": "fichier hors des dossiers permis"})
            except (ValueError, KeyError):
                self._send(400, {"error": "requête illisible"})

        def log_message(self, *args: Any) -> None:  # aucun journal des requêtes
            return

    return Handler


def main() -> None:
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--models", type=Path, default=Path("models"))
    ap.add_argument("--allow", type=Path, action="append", required=True, help="dossier que le service peut lire")
    ap.add_argument("--host", default="127.0.0.1")
    ap.add_argument("--port", type=int, default=8200)
    ap.add_argument("--device", default="mps" if torch.backends.mps.is_available() else "cpu")
    ap.add_argument("--violent-index", type=int, default=1)
    a = ap.parse_args()
    screener = Screener(a.models, a.device, a.violent_index)
    roots = [Path(os.path.expandvars(str(r))).resolve() for r in a.allow]
    server = ThreadingHTTPServer((a.host, a.port), make_handler(screener, roots))
    print(f"Examen prêt sur {a.host}:{a.port} · {screener.version} · {a.device}", flush=True)
    server.serve_forever()


if __name__ == "__main__":
    main()
