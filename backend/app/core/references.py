"""Rien ne pointe vers ce qui est supprimé.

Une œuvre supprimée, un compte effacé : chaque colonne qui les désignait est traitée ici, en un seul endroit, selon une
règle écrite à côté d'elle :

- ``DELETE`` : la ligne part (un enregistrement, une notification, un abonnement…), avec les lignes qui en dépendent
  par clé étrangère ;
- ``NULL`` : le lien se vide, la ligne reste (une stat anonyme, un rôle de projet qui se libère…) ;
- ``KEEP`` : la ligne reste, pour une raison écrite (le classement des autres en dépend, la trace d'une décision de
  modération…). Pour un compte, elle passe au compte technique « Compte supprimé » (`hand_over`), puis la ligne de la
  personne quitte la base (`remove_account`) : les autres n'y voient plus que « Compte supprimé », sans identifiant.

Une colonne ``KEEP`` prise dans une contrainte d'unicité (ou une clé primaire) ferait se rencontrer deux comptes effacés
sur le compte technique : chacune a sa règle dans ``MERGED_BEFORE``, appliquée avant. Si une rencontre restait quand
même, `hand_over` refuse (``HandOverConflictError``) plutôt que de casser l'intégrité : le compte reste effacé,
anonyme, et la purge suivante réessaie.

Le test ``tests/test_references.py`` refuse toute colonne qui désigne un compte ou une œuvre sans règle ici : un module
ajouté plus tard ne peut pas l'oublier.
"""

import uuid
from collections.abc import Mapping
from enum import StrEnum
from typing import Any, Literal

from sqlalchemy import Column, ColumnElement, PrimaryKeyConstraint, Table, UniqueConstraint, delete, select, update
from sqlalchemy.ext.asyncio import AsyncSession

from app.core.db import Base


class Rule(StrEnum):
    DELETE = "delete"
    NULL = "null"
    KEEP = "keep"


Kind = Literal["account", "content"]

# Ce que désigne une œuvre ou un compte, hors clé étrangère déclarée (identifiant rangé en texte).
CONTENT_TABLE = "content_items"
ACCOUNT_TABLE = "identity_accounts"

# Colonne → (règle, raison). Une raison est exigée pour KEEP.
ACCOUNT_REFERENCES: Mapping[str, tuple[Rule, str]] = {
    # Ce qui n'appartient qu'à lui : tout part.
    "identity_access_tokens.account_id": (Rule.DELETE, ""),
    "identity_sessions.account_id": (Rule.DELETE, ""),
    "identity_recovery_codes.account_id": (Rule.DELETE, ""),
    "identity_email_codes.account_id": (Rule.DELETE, ""),
    "identity_staff.account_id": (Rule.DELETE, ""),
    "identity_suspensions.account_id": (Rule.DELETE, ""),
    "drafts.author_id": (Rule.DELETE, ""),
    "media_uploads.owner_id": (Rule.DELETE, ""),
    "import_items.account_id": (Rule.DELETE, ""),
    "pro_profiles.account_id": (Rule.DELETE, ""),
    "notification_settings.account_id": (Rule.DELETE, ""),
    "notifications.recipient_id": (Rule.DELETE, ""),
    "moderation_notices.account_id": (Rule.DELETE, ""),
    "msg_prefs.account_id": (Rule.DELETE, ""),
    "msg_pins.account_id": (Rule.DELETE, ""),
    "msg_write_requests.account_id": (Rule.DELETE, ""),
    "msg_message_auras.account_id": (Rule.DELETE, ""),
    "save_collections.account_id": (Rule.DELETE, ""),
    "saved_works.account_id": (Rule.DELETE, ""),
    "geneses.owner_id": (Rule.DELETE, ""),
    "genesis_fragments.owner_id": (Rule.DELETE, ""),
    "genesis_views.viewer_id": (Rule.DELETE, ""),
    "echo_saves.account_id": (Rule.DELETE, ""),
    "feed_hides.account_id": (Rule.DELETE, ""),
    "feed_servings.account_id": (Rule.DELETE, ""),
    "feed_relays.account_id": (Rule.DELETE, ""),
    "streams.owner_id": (Rule.DELETE, ""),
    "mention_views.account_id": (Rule.DELETE, ""),
    "project_reads.account_id": (Rule.DELETE, ""),
    "project_applications.applicant_id": (Rule.DELETE, ""),
    "atelier_notes.author_id": (Rule.DELETE, ""),
    "battle_ratings.account_id": (Rule.DELETE, ""),
    "battle_theme_votes.account_id": (Rule.DELETE, ""),
    "battle_theme_proposals.account_id": (Rule.DELETE, ""),
    "battle_flair.account_id": (Rule.DELETE, ""),
    "protection_settings.account_id": (Rule.DELETE, ""),
    "protected_media.account_id": (Rule.DELETE, ""),
    # Ses téléphones et ses appels audio : le serveur n'en garde aucune trace utile aux autres.
    "voice_devices.account_id": (Rule.DELETE, ""),
    "voice_calls.caller_id": (Rule.DELETE, ""),
    "voice_calls.callee_id": (Rule.DELETE, ""),
    # Son droit à Collab, ses offres de licence (avec ses œuvres), ses accords de vente et sa déclaration d'âge.
    "collab_access.account_id": (Rule.DELETE, ""),
    "licence_consents.account_id": (Rule.DELETE, ""),
    "licence_sellers.account_id": (Rule.DELETE, ""),
    # Ses liens avec les autres : ils disparaissent des deux côtés.
    "follows.follower_id": (Rule.DELETE, ""),
    "follows.followee_id": (Rule.DELETE, ""),
    "follow_requests.requester_id": (Rule.DELETE, ""),
    "follow_requests.target_id": (Rule.DELETE, ""),
    "blocks.blocker_id": (Rule.DELETE, ""),
    "blocks.blocked_id": (Rule.DELETE, ""),
    "mutes.muter_id": (Rule.DELETE, ""),
    "mutes.muted_id": (Rule.DELETE, ""),
    "pro_access.requester_id": (Rule.DELETE, ""),
    "pro_access.target_id": (Rule.DELETE, ""),
    "msg_restrictions.account_id": (Rule.DELETE, ""),
    "msg_restrictions.restricted_id": (Rule.DELETE, ""),
    "content_credits.account_id": (Rule.DELETE, ""),
    # Une place qui se libère.
    "project_roles.member_id": (Rule.NULL, ""),
    "signal_work_views.account_id": (Rule.NULL, ""),
    # Gardé, sans nom.
    "content_items.creator_id": (
        Rule.KEEP,
        "ses œuvres partent avant ; seule reste, anonyme, celle d'une battle en cours",
    ),
    "media_assets.owner_id": (Rule.KEEP, "les médias suivent leur œuvre : gardés tant qu'une œuvre anonyme les montre"),
    "sounds.author_id": (Rule.KEEP, "un son repris par d'autres œuvres reste, « Son original » sans nom"),
    "aura_gifts.giver_id": (Rule.KEEP, "l'aura donnée reste sur les œuvres des autres, sans nom"),
    "aura_gifts.creator_id": (Rule.KEEP, "les dons de ses œuvres partent avec elles (oubli de l'œuvre)"),
    "battles.created_by": (Rule.KEEP, "la battle et le classement des autres restent"),
    "battle_participants.account_id": (Rule.KEEP, "le résultat de l'adversaire en dépend"),
    "calls.created_by": (Rule.KEEP, "l'appel et son classement restent"),
    "call_entries.creator_id": (Rule.KEEP, "le podium des autres en dépend"),
    "call_votes.voter_id": (Rule.KEEP, "le classement de l'appel en dépend"),
    "projects.owner_id": (Rule.KEEP, "le projet reste à son équipe"),
    "project_messages.author_id": (Rule.KEEP, "la discussion de l'équipe garde son fil, auteur effacé"),
    "atelier_versions.author_id": (Rule.KEEP, "le fil des versions de l'équipe reste, auteur effacé"),
    "atelier_validations.validated_by": (Rule.KEEP, "la version validée reste celle de l'équipe"),
    "atelier_accord_shares.account_id": (Rule.KEEP, "l'accord garde ses parts : la trace de ce qui a été convenu"),
    "atelier_accord_signatures.account_id": (Rule.KEEP, "la trace d'une signature de l'accord"),
    "msg_conversations.created_by": (Rule.KEEP, "la messagerie applique sa règle (MessageService.forget)"),
    "msg_members.account_id": (Rule.KEEP, "la messagerie applique sa règle (MessageService.forget)"),
    "msg_messages.author_id": (Rule.KEEP, "la messagerie applique sa règle (MessageService.forget)"),
    "msg_reactions.account_id": (Rule.KEEP, "la messagerie applique sa règle (MessageService.forget)"),
    "reports.reporter_id": (Rule.KEEP, "trace d'un signalement traité (obligation légale)"),
    "moderation_decisions.moderator_id": (Rule.KEEP, "trace d'une décision de modération"),
    "moderation_appeals.account_id": (Rule.KEEP, "trace d'un recours traité"),
    "moderation_appeals.handler_id": (Rule.KEEP, "trace d'un recours traité"),
    "moderation_checks.moderator_id": (Rule.KEEP, "trace d'une décision automatique revue"),
    # Ses achats et les licences : la trace comptable reste, rattachée au compte technique.
    "store_transactions.account_id": (Rule.KEEP, "trace comptable d'un achat (abonnement ou licence)"),
    "licences.buyer_id": (Rule.KEEP, "trace comptable d'une licence vendue"),
    "licence_revenue.account_id": (Rule.KEEP, "trace comptable de la part d'une vente"),
}

# Les colonnes KEEP d'un compte prises dans une contrainte d'unicité, et ce qui les vide avant `hand_over`.
MERGED_BEFORE: Mapping[str, str] = {
    "call_entries.creator_id": (
        "aucune ne reste : la purge attend la fin de l'appel, puis son œuvre part avec sa participation"
    ),
    "atelier_accord_signatures.account_id": (
        "AtelierService.hand_over : le compte technique signe si chacun avait signé"
    ),
    "msg_members.account_id": "MessageService.forget : sa place dans les conversations part",
    "msg_reactions.account_id": "MessageService.forget : ses réactions partent",
}

CONTENT_REFERENCES: Mapping[str, tuple[Rule, str]] = {
    # Ce qui la complète : part avec elle.
    "content_credits.content_id": (Rule.DELETE, ""),
    "content_dresses.content_id": (Rule.DELETE, ""),
    "content_meanings.content_id": (Rule.DELETE, ""),
    "content_pages.content_id": (Rule.DELETE, ""),
    "content_media.content_id": (Rule.DELETE, ""),
    "content_moderation.content_id": (Rule.DELETE, ""),
    "content_warnings.content_id": (Rule.DELETE, ""),
    "content_replies.content_id": (Rule.DELETE, ""),
    "content_music_credits.content_id": (Rule.DELETE, ""),
    "project_works.content_id": (Rule.DELETE, ""),
    "content_sounds.content_id": (Rule.DELETE, ""),
    "aura_gifts.content_id": (Rule.DELETE, ""),
    # Son offre de licence et les accords des co-auteurs : plus rien à vendre.
    "licence_offers.content_id": (Rule.DELETE, ""),
    "licence_consents.content_id": (Rule.DELETE, ""),
    # Ce que les autres en gardaient : disparaît chez eux aussi.
    "saved_works.content_id": (Rule.DELETE, ""),
    "geneses.content_id": (Rule.NULL, ""),
    "save_collection_items.content_id": (Rule.DELETE, ""),
    "echo_saves.content_id": (Rule.DELETE, ""),
    "feed_hides.content_id": (Rule.DELETE, ""),
    "feed_servings.content_id": (Rule.DELETE, ""),
    "feed_relays.content_id": (Rule.DELETE, ""),
    "signal_work_views.content_id": (Rule.DELETE, ""),
    "notifications.content_id": (Rule.DELETE, ""),
    "notifications.ref_id": (Rule.DELETE, ""),
    "call_entries.content_id": (Rule.DELETE, ""),
    "draft_continuations.parent_id": (Rule.DELETE, ""),
    # L'inscription au registre KHIS Rights, elle, ne s'efface pas : seule la trace locale part.
    "protected_media.content_id": (Rule.DELETE, ""),
    # La ligne reste, le lien se vide.
    "content_replies.parent_id": (Rule.NULL, ""),
    "battle_participants.content_id": (Rule.NULL, ""),
    "drafts.content_id": (Rule.NULL, ""),
    # Un remix dont l'original part : il reste, sans « Remix de ».
    "content_items.remix_of_id": (Rule.NULL, ""),
    "drafts.remix_of_id": (Rule.NULL, ""),
    "import_items.content_id": (Rule.NULL, ""),
    "msg_messages.content_id": (Rule.NULL, ""),
    # Gardé.
    "licences.content_id": (
        Rule.KEEP,
        "l'acheteur garde sa licence, son certificat et le fichier original même si l'œuvre est retirée",
    ),
    "sounds.content_id": (
        Rule.KEEP,
        "un son repris par d'autres œuvres leur reste ; sa page n'ouvre plus l'œuvre d'origine",
    ),
}

# Colonnes en texte (identifiant hexadécimal) plutôt qu'en UUID.
_AS_TEXT = {"notifications.ref_id"}


def references(kind: Kind) -> Mapping[str, tuple[Rule, str]]:
    return ACCOUNT_REFERENCES if kind == "account" else CONTENT_REFERENCES


async def forget(session: AsyncSession, kind: Kind, target: uuid.UUID) -> None:
    """Applique la règle de chaque colonne qui désigne cette œuvre (ou ce compte). Ne valide pas la session."""
    for name, (rule, _) in references(kind).items():
        if rule is Rule.KEEP:
            continue
        table_name, column_name = name.split(".")
        table = Base.metadata.tables.get(table_name)
        if table is None:
            continue  # module absent de cette application
        column = table.c[column_name]
        value: object = target.hex if name in _AS_TEXT else target
        if rule is Rule.NULL:
            await session.execute(update(table).where(column == value).values({column_name: None}))
        else:
            await _delete_with_children(session, table, column == value)


class HandOverConflictError(Exception):
    """Une ligne du compte ne peut pas passer au compte technique sans en rencontrer une autre (unicité)."""


async def hand_over(session: AsyncSession, target: uuid.UUID, heir: uuid.UUID) -> None:
    """Chaque colonne KEEP qui désigne ce compte désigne désormais `heir`, le compte technique « Compte supprimé ».
    Vérifie d'abord qu'aucune contrainte d'unicité n'en souffrirait (sinon ``HandOverConflictError``, rien n'est
    changé). Ne valide pas la session."""
    kept = [_column(name) for name, (rule, _) in ACCOUNT_REFERENCES.items() if rule is Rule.KEEP]
    present = [(table, column) for table, column in kept if table is not None and column is not None]
    for table, column in present:
        await _check_no_collision(session, table, column, target, heir)
    for table, column in present:
        await session.execute(update(table).where(column == target).values({column.name: heir}))


async def remove_account(session: AsyncSession, target: uuid.UUID) -> None:
    """La ligne du compte quitte la base, avec ce qui en dépend encore (rien, après `forget` et `hand_over`).
    Ne valide pas la session."""
    table = Base.metadata.tables[ACCOUNT_TABLE]
    await _delete_with_children(session, table, table.c.id == target)


def unique_groups(table: Table, column: Column[Any]) -> list[list[Column[Any]]]:
    """Les autres colonnes de chaque contrainte d'unicité (ou clé primaire, ou index unique) qui contient celle-ci."""
    groups: list[list[Column[Any]]] = []
    for constraint in table.constraints:
        if isinstance(constraint, UniqueConstraint | PrimaryKeyConstraint) and column.name in constraint.columns:
            groups.append([c for c in constraint.columns if c.name != column.name])
    for index in table.indexes:
        if index.unique and column.name in index.columns:
            groups.append([c for c in index.columns if c.name != column.name])
    if column.unique:
        groups.append([])
    return groups


async def _check_no_collision(
    session: AsyncSession, table: Table, column: Column[Any], target: uuid.UUID, heir: uuid.UUID
) -> None:
    for others in unique_groups(table, column):
        if not others:
            mine = await session.scalar(select(column).where(column == target).limit(1))
            theirs = await session.scalar(select(column).where(column == heir).limit(1))
            if mine is not None and theirs is not None:
                raise HandOverConflictError(f"{table.name}.{column.name}")
            continue
        # Une contrainte d'unicité laisse passer les valeurs vides : elles ne se rencontrent jamais.
        mine = {tuple(r) for r in await session.execute(select(*others).where(column == target)) if None not in r}
        if not mine:
            continue
        theirs = {tuple(r) for r in await session.execute(select(*others).where(column == heir))}
        if mine & theirs:
            raise HandOverConflictError(f"{table.name}.{column.name}")


def _column(name: str) -> tuple[Table | None, Column[Any] | None]:
    table_name, column_name = name.split(".")
    table = Base.metadata.tables.get(table_name)
    return (table, table.c[column_name]) if table is not None else (None, None)


async def _delete_with_children(session: AsyncSession, table: Table, condition: ColumnElement[bool]) -> None:
    """Supprime des lignes et, d'abord, celles qui les désignent par clé étrangère (sans compter sur la base)."""
    keys = list(table.primary_key.columns)
    if len(keys) == 1:
        ids = list(await session.scalars(select(keys[0]).where(condition)))
        if ids:
            for child, column in _children(table):
                if column.nullable:
                    await session.execute(update(child).where(column.in_(ids)).values({column.name: None}))
                else:
                    await _delete_with_children(session, child, column.in_(ids))
    await session.execute(delete(table).where(condition))


def _children(table: Table) -> list[tuple[Table, Column[Any]]]:
    found: list[tuple[Table, Column[Any]]] = []
    for other in Base.metadata.sorted_tables:
        for column in other.columns:
            if any(fk.column.table is table for fk in column.foreign_keys):
                found.append((other, column))
    return found
