from pathlib import Path
from typing import BinaryIO, Protocol


class StorageFullError(Exception):
    """Le fichier dépasse la taille autorisée."""


class MediaStorage(Protocol):
    """Stockage des médias. En développement : disque local ; en production : stockage objet (S3)."""

    def save(self, key: str, source: BinaryIO, max_bytes: int) -> int: ...

    def path(self, key: str) -> Path: ...

    def delete(self, key: str) -> None: ...


class LocalMediaStorage:
    def __init__(self, root: str | Path) -> None:
        self.root = Path(root)
        self.root.mkdir(parents=True, exist_ok=True)

    def save(self, key: str, source: BinaryIO, max_bytes: int) -> int:
        """Copie par morceaux, en refusant au-delà de `max_bytes` (le fichier partiel est supprimé)."""
        target = self.path(key)
        written = 0
        with target.open("wb") as out:
            while chunk := source.read(1024 * 1024):
                written += len(chunk)
                if written > max_bytes:
                    out.close()
                    target.unlink(missing_ok=True)
                    raise StorageFullError(key)
                out.write(chunk)
        return written

    def path(self, key: str) -> Path:
        if "/" in key or ".." in key:
            raise ValueError("Clé de stockage invalide.")
        return self.root / key

    def delete(self, key: str) -> None:
        self.path(key).unlink(missing_ok=True)
