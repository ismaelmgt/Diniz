"""Prévenir chaque compte d'un changement des conditions d'utilisation, par mail, depuis le serveur seulement.

    python -m app.modules.identity.mail_cli conditions --date 2027-01-15 \\
        --changement "Les battles en direct arrivent." --changement "Les données de modération sont gardées 6 mois."

Seuls les comptes à l'adresse vérifiée reçoivent le mail (dans leur ordre d'inscription). Brevo gratuit envoie
300 mails par jour : `--limite` (250 par défaut) arrête l'envoi, et la commande dit d'où reprendre le lendemain
(`--depuis N`). `--essai` montre seulement à qui le mail partirait.

La base est celle de `DINIZ_DATABASE_URL`, l'envoi celui de `DINIZ_SMTP_*` (voir app/core/config.py).
"""

import argparse
import asyncio
from collections.abc import Sequence
from datetime import UTC, datetime

from app.core.config import get_settings
from app.core.db import Database
from app.core.mail import MailUnavailableError, mailer_of
from app.modules.identity.emails import terms_changed_email
from app.modules.identity.service import IdentityService


async def notify_terms(
    database: Database, effective: datetime, changes: list[str], *, start: int, limit: int, dry_run: bool
) -> str:
    mailer = mailer_of(get_settings())
    if mailer is None and not dry_run:
        return "Aucun envoi réglé (DINIZ_SMTP_*) : rien n'est parti."
    try:
        async for session in database.session():
            recipients = (await IdentityService.for_session(session).mail_addresses())[start : start + limit]
            content = terms_changed_email(effective, changes)
            for index, (_, address) in enumerate(recipients, start=start):
                if dry_run:
                    print(f"  → {address}")
                    continue
                if mailer is None:
                    continue
                try:
                    await mailer.send(address, content.subject, content.text, html=content.html, images=content.images)
                except MailUnavailableError:
                    # Le serveur d'envoi ne répond plus (ou le quota du jour est atteint) : on s'arrête là, et l'on dit
                    # exactement d'où reprendre, sans sauter personne.
                    return f"Arrêt au compte {index} (serveur d'envoi indisponible) : --depuis {index} pour reprendre."
            done = start + len(recipients)
            more = len(recipients) == limit
            verb = "partirait" if dry_run else "est parti"
            follow = f" Reprendre demain avec --depuis {done}." if more else " Tous les comptes sont prévenus."
            return f"{len(recipients)} mail(s) : le mail {verb} (comptes {start} à {done - 1}).{follow}"
        return ""
    finally:
        await database.dispose()


def main(argv: Sequence[str] | None = None) -> None:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    sub = parser.add_subparsers(dest="command", required=True)
    terms = sub.add_parser("conditions", help="Prévenir d'un changement des conditions d'utilisation")
    terms.add_argument("--date", required=True, help="Leur entrée en vigueur, AAAA-MM-JJ")
    terms.add_argument("--changement", action="append", required=True, help="Ce qui change (à répéter)")
    terms.add_argument("--depuis", type=int, default=0, help="Reprendre à ce compte (voir le message de la veille)")
    terms.add_argument("--limite", type=int, default=250, help="Combien de mails au plus aujourd'hui")
    terms.add_argument("--essai", action="store_true", help="Montrer à qui le mail partirait, sans l'envoyer")
    args = parser.parse_args(argv)
    effective = datetime.strptime(args.date, "%Y-%m-%d").replace(tzinfo=UTC)
    database = Database(get_settings().database_url)
    print(
        asyncio.run(
            notify_terms(database, effective, args.changement, start=args.depuis, limit=args.limite, dry_run=args.essai)
        )
    )


if __name__ == "__main__":
    main()
