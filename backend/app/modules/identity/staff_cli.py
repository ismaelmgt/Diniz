"""Accorder ou retirer un rôle d'équipe, depuis le serveur seulement (aucune route de l'API ne le permet).

    python -m app.modules.identity.staff_cli grant @handle moderator
    python -m app.modules.identity.staff_cli revoke @handle

La base est celle de `DINIZ_DATABASE_URL` (voir app/core/config.py).
"""

import argparse
import asyncio
from collections.abc import Sequence

from app.core.config import get_settings
from app.core.db import Database
from app.core.errors import DomainError
from app.modules.identity.schemas import StaffRole
from app.modules.identity.service import IdentityService


async def run(handle: str, role: StaffRole | None, database: Database) -> str:
    try:
        async for session in database.session():
            account = await IdentityService.for_session(session).set_staff_role(handle, role)
            return f"@{account.handle} : {role.value if role else 'aucun rôle'}"
        return ""
    finally:
        await database.dispose()


def main(argv: Sequence[str] | None = None) -> None:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    sub = parser.add_subparsers(dest="command", required=True)
    grant = sub.add_parser("grant")
    grant.add_argument("handle")
    grant.add_argument("role", choices=[r.value for r in StaffRole])
    revoke = sub.add_parser("revoke")
    revoke.add_argument("handle")
    args = parser.parse_args(argv)
    role = StaffRole(args.role) if args.command == "grant" else None
    try:
        print(asyncio.run(run(args.handle, role, Database(get_settings().database_url))))
    except DomainError as error:
        raise SystemExit(error.message) from error


if __name__ == "__main__":
    main()
