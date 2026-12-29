import uuid
from datetime import datetime
from enum import StrEnum

from pydantic import BaseModel, Field


class ReportKind(StrEnum):
    WORK = "work"
    ACCOUNT = "account"
    PROBLEM = "problem"
    SOUND = "sound"  # un son repris sur DINIZ (ses droits, en général)
    MESSAGE = "message"  # un message privé, signalé depuis sa conversation (module messages)


class ReportReason(StrEnum):
    ILLEGAL = "illegal"  # contenu illégal, en particulier impliquant des mineurs : traité en premier
    INAPPROPRIATE = "inappropriate"
    HARASSMENT = "harassment"
    RIGHTS = "rights"
    SPAM = "spam"
    IMPERSONATION = "impersonation"
    PRODUCT_PLACEMENT = "product_placement"
    BUG = "bug"
    OTHER = "other"


class ReportStatus(StrEnum):
    RECEIVED = "received"
    IN_REVIEW = "in_review"
    REVIEWED = "reviewed"


class ReportIn(BaseModel):
    kind: ReportKind
    target: str = Field(
        default="",
        max_length=64,
        description="Id de l'œuvre ou du son, ou identifiant du compte ; vide pour un problème",
    )
    reason: ReportReason
    details: str = Field(default="", max_length=1000)


class ReportOut(BaseModel):
    id: uuid.UUID
    kind: ReportKind
    target_label: str = Field(description="Ce qui a été signalé, lisible (début du texte de l'œuvre, @identifiant)")
    reason: ReportReason
    status: ReportStatus
    created_at: datetime


class ReportRecord(BaseModel):
    """Un signalement tel que le lit l'équipe de modération (jamais renvoyé au public)."""

    id: uuid.UUID
    reporter_id: uuid.UUID
    kind: ReportKind
    target: str
    target_label: str
    reason: ReportReason
    details: str
    status: ReportStatus
    created_at: datetime
