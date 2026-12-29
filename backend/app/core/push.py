"""Les notifications poussées vers les téléphones, vues des modules qui en envoient.

Le module `voice` les fait partir (APNs) ; la messagerie et l'activité ne connaissent que ces interfaces, pour ne pas
dépendre de lui. Un envoi ne bloque jamais la requête et n'échoue jamais : il part en arrière-plan, ses erreurs sont
journalisées. Sans clé APNs, rien ne part.
"""

import uuid
from collections.abc import Collection
from dataclasses import dataclass
from typing import Any, Protocol, cast


class MessagePush(Protocol):
    def new_message(self, recipients: Collection[uuid.UUID], sender_name: str, conversation_id: str) -> None:
        """« Nouveau message » chez ces comptes (jamais le texte du message), regroupé par conversation."""
        ...

    def badge(self, account_ids: Collection[uuid.UUID]) -> None:
        """Remet à jour la pastille de l'icône (ce qui reste à lire) sur les téléphones de ces comptes."""
        ...


@dataclass(frozen=True)
class BellEvent:
    """Une ligne d'activité qui part aussi sur le téléphone : son type, qui en est à l'origine (son nom affiché, et
    son identifiant pour ouvrir son profil), et ce qu'elle désigne (battle, projet, décision). Jamais de contenu
    privé : au plus le titre d'une œuvre ou d'un projet."""

    recipient_id: uuid.UUID
    kind: str
    actor_name: str = ""
    actor_handle: str = ""
    title: str = ""
    ref_id: str = ""
    rank: int = 0


class BellPush(Protocol):
    def bell(self, event: BellEvent) -> None:
        """Une notification de l'activité sur le téléphone de son destinataire, pastille à jour."""
        ...

    def badge(self, account_ids: Collection[uuid.UUID]) -> None:
        """Remet à jour la pastille de l'icône sur les téléphones de ces comptes (après une lecture)."""
        ...


def push_of(info: dict[Any, Any]) -> BellPush | None:
    """Les notifications du serveur, posées par la base sur chaque session (`Database.push`) ; None : aucune."""
    return cast("BellPush | None", info.get("push"))


class StreamPush(Protocol):
    def stream_started(self, recipients: Collection[uuid.UUID], name: str, stream_id: str, title: str) -> None:
        """« … est en direct » chez ses abonnés ; la toucher ouvre le direct."""
        ...


def stream_push_of(info: dict[Any, Any]) -> StreamPush | None:
    """L'envoi « … est en direct », s'il y a de quoi pousser (la même instance que `push_of`) ; None : aucun."""
    push = info.get("push")
    return cast("StreamPush", push) if push is not None and hasattr(push, "stream_started") else None
