"""Command-line admin tasks, run inside the API container:

    python -m app.cli migrate
    python -m app.cli create-staff --email a@b.pg --name "Jane" --role ADMIN   (asks for the password)
    python -m app.cli reset-password --email a@b.pg
"""

import argparse
import getpass
import sys

import psycopg
from psycopg.rows import dict_row

from .auth import create_staff_user
from .config import load_settings
from .db import migrate
from .security import hash_password


def _password() -> str:
    first = getpass.getpass("Password (10+ characters): ")
    if first != getpass.getpass("Again: "):
        sys.exit("Passwords did not match")
    if len(first) < 10:
        sys.exit("Password must be at least 10 characters")
    return first


def main(argv: list[str] | None = None) -> None:
    parser = argparse.ArgumentParser(prog="python -m app.cli")
    sub = parser.add_subparsers(dest="cmd", required=True)
    sub.add_parser("migrate")
    c = sub.add_parser("create-staff")
    c.add_argument("--email", required=True)
    c.add_argument("--name", required=True)
    # Business logins (EXPORTER, OPERATOR) need a business: add them on the dashboard Staff tab.
    c.add_argument("--role", choices=["ADMIN", "REGISTRY", "INSPECTOR", "FINANCE", "VIEWER", "CUSTOMS"], default="VIEWER")
    r = sub.add_parser("reset-password")
    r.add_argument("--email", required=True)
    args = parser.parse_args(argv)

    settings = load_settings()
    applied = migrate(settings.database_url)
    if args.cmd == "migrate":
        print("Applied:", ", ".join(applied) if applied else "nothing (up to date)")
        return
    with psycopg.connect(settings.database_url, autocommit=True, row_factory=dict_row) as conn:
        if args.cmd == "create-staff":
            create_staff_user(conn, args.email, args.name, _password(), args.role)
            print("Created", args.email)
        elif args.cmd == "reset-password":
            cur = conn.execute(
                "UPDATE staff_users SET password_hash = %s WHERE lower(email) = lower(%s)",
                (hash_password(_password()), args.email),
            )
            if cur.rowcount == 0:
                sys.exit("No such user")
            conn.execute(
                "DELETE FROM staff_sessions WHERE user_id IN (SELECT id FROM staff_users WHERE lower(email) = lower(%s))",
                (args.email,),
            )
            print("Password changed; existing sessions signed out")


if __name__ == "__main__":
    main()
