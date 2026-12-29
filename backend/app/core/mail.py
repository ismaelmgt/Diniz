"""Envoyer un e-mail (un code de vérification) : par le serveur d'envoi du domaine, en SSL (465) ou STARTTLS (587).

Deux envoyeurs au plus, sur deux domaines : si le premier refuse ou ne répond pas, le second prend le relais. Sans
réglage, en développement, le message s'écrit dans le journal du serveur (pour essayer sans boîte mail).
"""

import asyncio
import logging
import smtplib
import ssl
from dataclasses import dataclass
from email.message import EmailMessage
from email.utils import formataddr, make_msgid
from typing import Any, Protocol

from fastapi import Request

from app.core.config import Settings

log = logging.getLogger("diniz.mail")


class MailUnavailableError(Exception):
    """Aucun envoyeur n'a pu envoyer le message."""


class Mailer(Protocol):
    async def send(
        self, to: str, subject: str, body: str, html: str | None = None, images: dict[str, bytes] | None = None
    ) -> None:
        """`body` : la version texte ; `html` : la version mise en page, ses images jointes (`cid:nom` → octets)."""
        ...


@dataclass(frozen=True)
class SmtpAccount:
    host: str
    port: int
    user: str
    password: str
    sender: str

    def send(self, message: EmailMessage) -> None:
        context = ssl.create_default_context()
        if self.port == 465:
            with smtplib.SMTP_SSL(self.host, self.port, context=context, timeout=20) as server:
                server.login(self.user, self.password)
                server.send_message(message, to_addrs=[message["To"]])
        else:
            with smtplib.SMTP(self.host, self.port, timeout=20) as server:
                server.starttls(context=context)
                server.login(self.user, self.password)
                # Le seul destinataire voulu, jamais ce que l'en-tête « To » pourrait en dire d'autre.
                server.send_message(message, to_addrs=[message["To"]])


class SmtpMailer:
    def __init__(self, accounts: list[SmtpAccount]) -> None:
        self._accounts = accounts

    async def send(
        self, to: str, subject: str, body: str, html: str | None = None, images: dict[str, bytes] | None = None
    ) -> None:
        for account in self._accounts:
            message = EmailMessage()
            message["From"] = formataddr(("Diniz", account.sender))
            message["To"] = to
            message["Subject"] = subject
            message["Message-ID"] = make_msgid(domain=account.sender.rpartition("@")[2] or None)
            message.set_content(body)
            if html:
                message.add_alternative(html, subtype="html")
                html_part = message.get_payload()[-1]
                for name, data in (images or {}).items():
                    html_part.add_related(data, "image", "png", cid=f"<{name}>", filename=f"{name}.png")
            try:
                await asyncio.to_thread(account.send, message)
                return
            except (OSError, smtplib.SMTPException) as error:
                log.warning("envoi refusé par %s : %s", account.host, type(error).__name__)
        raise MailUnavailableError


class LogMailer:
    """En développement, sans boîte mail : le message s'écrit dans le journal du serveur."""

    async def send(
        self, to: str, subject: str, body: str, html: str | None = None, images: dict[str, bytes] | None = None
    ) -> None:
        log.warning("e-mail (développement, non envoyé) pour %s — %s\n%s", to, subject, body)


def mailer_of(settings: Settings) -> Mailer | None:
    accounts = [
        SmtpAccount(host, port, user, password.get_secret_value(), sender or user)
        for host, port, user, password, sender in (
            (settings.smtp_host, settings.smtp_port, settings.smtp_user, settings.smtp_password, settings.mail_from),
            (
                settings.backup_smtp_host,
                settings.backup_smtp_port,
                settings.backup_smtp_user,
                settings.backup_smtp_password,
                settings.backup_mail_from,
            ),
        )
        if host and user
    ]
    if accounts:
        return SmtpMailer(accounts)
    return LogMailer() if settings.environment == "development" else None


def get_mailer(request: Request) -> Mailer | None:
    """L'envoyeur de l'app (les tests en posent un qui garde les messages)."""
    return mail_of({"mail": getattr(request.app.state.database, "mail", None)})


def mail_of(info: dict[Any, Any]) -> Mailer | None:
    """L'envoyeur porté par une session de base (`session.info["mail"]`) ; None : aucun."""
    mailer = info.get("mail")
    return mailer if mailer is not None else None


@dataclass(frozen=True)
class MailContent:
    subject: str
    text: str
    html: str
    images: dict[str, bytes]


_pending: set[asyncio.Task[None]] = set()


def deliver_later(mailer: Mailer | None, to: str, mail: MailContent) -> None:
    """Envoie en arrière-plan : une connexion, une décision n'attendent jamais le serveur d'envoi. Un échec est
    seulement noté au journal (ces mails doublent ce que l'app montre déjà)."""
    if mailer is None or not to:
        return

    async def send() -> None:
        try:
            await mailer.send(to, mail.subject, mail.text, html=mail.html, images=mail.images)
        except Exception:
            log.warning("mail non parti (%s)", mail.subject.split(":")[0])

    task = asyncio.create_task(send())
    _pending.add(task)
    task.add_done_callback(_pending.discard)


async def drain() -> None:
    """Attend les mails en route (les tests, avant de regarder la boîte)."""
    while _pending:
        await asyncio.gather(*list(_pending), return_exceptions=True)
