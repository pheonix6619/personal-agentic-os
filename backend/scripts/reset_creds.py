"""Operator CLI utility to inspect users or reset credentials directly on the host."""

import argparse
import asyncio

from app.config import Settings
from app.db import get_db, init_db
from app.routes.auth import _generate_recovery_code
from app.security import hash_password


async def _run(args: argparse.Namespace) -> None:
    settings = Settings(_env_file=args.env_file)
    await init_db(settings.db_path)

    if args.list_users:
        async with get_db(settings.db_path) as conn:
            async with conn.execute("SELECT id, username, role, created_at FROM users ORDER BY created_at ASC") as cur:
                for row in await cur.fetchall():
                    print(f"{row['username']} | role={row['role']} | id={row['id']} | created={row['created_at']}")
        return

    if not args.username or not args.password:
        raise SystemExit("Provide --username and --password (min 10 chars), or --list-users.")
    if len(args.password) < 10:
        raise SystemExit("Password must be at least 10 characters.")

    pw_hash = await hash_password(args.password)
    rec_code = _generate_recovery_code()
    rec_hash = await hash_password(rec_code)

    async with get_db(settings.db_path) as conn:
        async with conn.execute("SELECT id, username FROM users WHERE LOWER(username) = LOWER(?)", (args.username,)) as cur:
            row = await cur.fetchone()
        if not row:
            raise SystemExit(f"User '{args.username}' not found.")
        await conn.execute(
            "UPDATE users SET password_hash = ?, recovery_code_hash = ? WHERE id = ?",
            (pw_hash, rec_hash, row["id"]),
        )
        await conn.execute("DELETE FROM sessions WHERE user_id = ?", (row["id"],))
        await conn.commit()

    print(f"Credentials reset for '{row['username']}'. Active sessions revoked.")
    print(f"New one-time recovery code: {rec_code}")


def main() -> None:
    parser = argparse.ArgumentParser(description="Reset user credentials in Agentic OS SQLite DB.")
    parser.add_argument("--env-file", default="/opt/agentic-os/.env")
    parser.add_argument("--list-users", action="store_true")
    parser.add_argument("--username")
    parser.add_argument("--password")
    asyncio.run(_run(parser.parse_args()))


if __name__ == "__main__":
    main()
