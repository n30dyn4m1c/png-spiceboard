"""Settings come from environment variables so the same image runs anywhere."""

import logging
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
    # Photos from phones and documents attached to export returns are kept under here.
    data_dir: Path = Path("data")
    # Publishes active licences (business, type, number, expiry) at /register.html.
    public_register: bool = False
    # Declared kg may exceed the inspected kg of the lots named by this much before it is flagged.
    return_tolerance_pct: float = 5.0
    # A month's return counts as late after this day of the following month (Board to confirm).
    return_due_day: int = 15

    @property
    def photo_dir(self) -> Path:
        return self.data_dir / "photos"

    @property
    def document_dir(self) -> Path:
        return self.data_dir / "documents"


def load_settings() -> Settings:
    default_dashboard = Path(__file__).resolve().parent.parent.parent / "dashboard"
    dashboard = os.environ.get("DASHBOARD_DIR") or (str(default_dashboard) if default_dashboard.is_dir() else "")
    # Levy rates moved to the database (levy_rates, set on the dashboard) in migration 005.
    stale = [n for n in ("LEVY_ENABLED", "LEVY_RATE_TOEA_PER_KG", "LEVY_COMMODITIES") if os.environ.get(n, "").strip()]
    if stale:
        logging.getLogger(__name__).warning(
            "%s no longer used: enter levy rates on the dashboard (Finance tab) instead", ", ".join(stale))
    return Settings(
        database_url=os.environ.get("DATABASE_URL", "postgresql://spiceboard:spiceboard@localhost:5432/spiceboard"),
        admin_email=os.environ.get("ADMIN_EMAIL") or None,
        admin_password=os.environ.get("ADMIN_PASSWORD") or None,
        cookie_secure=_bool("COOKIE_SECURE", True),
        session_hours=int(os.environ.get("SESSION_HOURS", "12")),
        dashboard_dir=Path(dashboard) if dashboard else None,
        enrollment_code_days=int(os.environ.get("ENROLLMENT_CODE_DAYS", "7")),
        data_dir=Path(os.environ.get("DATA_DIR", "data")),
        public_register=_bool("PUBLIC_REGISTER", False),
        return_tolerance_pct=float(os.environ.get("RETURN_TOLERANCE_PCT", "5")),
        return_due_day=int(os.environ.get("RETURN_DUE_DAY", "15")),
    )
