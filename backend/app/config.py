"""Settings come from environment variables so the same image runs anywhere."""

import os
from dataclasses import dataclass
from pathlib import Path


def _bool(name: str, default: bool) -> bool:
    raw = os.environ.get(name)
    if raw is None:
        return default
    return raw.strip().lower() in {"1", "true", "yes", "on"}


@dataclass(frozen=True)
class Settings:
    database_url: str
    # First-run admin. Only used when there are no staff users at all.
    admin_email: str | None
    admin_password: str | None
    # Session cookie is Secure by default; set COOKIE_SECURE=false only for local http testing.
    cookie_secure: bool
    session_hours: int
    dashboard_dir: Path | None
    enrollment_code_days: int


def load_settings() -> Settings:
    default_dashboard = Path(__file__).resolve().parent.parent.parent / "dashboard"
    dashboard = os.environ.get("DASHBOARD_DIR") or (str(default_dashboard) if default_dashboard.is_dir() else "")
    return Settings(
        database_url=os.environ.get("DATABASE_URL", "postgresql://spiceboard:spiceboard@localhost:5432/spiceboard"),
        admin_email=os.environ.get("ADMIN_EMAIL") or None,
        admin_password=os.environ.get("ADMIN_PASSWORD") or None,
        cookie_secure=_bool("COOKIE_SECURE", True),
        session_hours=int(os.environ.get("SESSION_HOURS", "12")),
        dashboard_dir=Path(dashboard) if dashboard else None,
        enrollment_code_days=int(os.environ.get("ENROLLMENT_CODE_DAYS", "7")),
    )
