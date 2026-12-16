"""Tests run against a real PostGIS database (the CI workflow starts one).

    TEST_DATABASE_URL=postgresql://postgres@localhost:5432/spice_test pytest

The schema is dropped and rebuilt once per run; tables are emptied before each test.
"""

import os
import time
import uuid
from pathlib import Path

import psycopg
import pytest
from fastapi.testclient import TestClient

from app.auth import enroll_limiter, login_limiter
from app.config import Settings
from app.main import create_app

DB_URL = os.environ.get("TEST_DATABASE_URL", "postgresql://postgres@localhost:5432/spice_test")
ADMIN_EMAIL = "admin@spiceboard.test"
ADMIN_PASSWORD = "correct horse battery"

TABLES = [
    "sync_conflicts", "enrollment_codes", "staff_sessions", "devices", "officers", "farmers", "plots",
    "visits", "harvests", "purchases", "inspection_lots", "photos", "compliance_cases", "case_reviews",
    "audit_log", "site_audits", "levy_payments", "export_clearance_lines", "export_clearances", "fund_transactions",
    "grower_bounties", "market_prices", "levy_rates",
]
# Deleted rather than truncated: TRUNCATE ... CASCADE on businesses would also empty staff_users.
REGISTER_TABLES = ["return_documents", "export_consignments", "export_returns", "licences", "businesses"]


@pytest.fixture(scope="session")
def settings(tmp_path_factory) -> Settings:
    with psycopg.connect(DB_URL, autocommit=True) as conn:
        conn.execute("DROP SCHEMA IF EXISTS public CASCADE")
        conn.execute("CREATE SCHEMA public")
    return Settings(
        database_url=DB_URL, admin_email=ADMIN_EMAIL, admin_password=ADMIN_PASSWORD,
        cookie_secure=False, session_hours=12,
        dashboard_dir=Path(__file__).resolve().parents[2] / "dashboard", enrollment_code_days=7,
        data_dir=tmp_path_factory.mktemp("data"),
    )


@pytest.fixture(scope="session")
def app(settings):
    return create_app(settings)


@pytest.fixture()
def client(app):
    with TestClient(app) as c:
        with psycopg.connect(DB_URL, autocommit=True) as conn:
            conn.execute(f"TRUNCATE {', '.join(TABLES)} RESTART IDENTITY CASCADE")
            conn.execute("UPDATE stabilization_accounts SET active = true, levy_trigger_toea_per_kg = NULL,"
                         " bounty_floor_toea_per_kg = NULL, bounty_share_pct = 50, bounty_cap_toea_per_kg = NULL")
            for t in REGISTER_TABLES[:-1]:
                conn.execute(f"DELETE FROM {t}")
            conn.execute("UPDATE businesses SET created_by = NULL, updated_by = NULL")
            conn.execute("DELETE FROM staff_users WHERE email <> %s", (ADMIN_EMAIL,))
            conn.execute("DELETE FROM businesses")
        login_limiter.reset()
        enroll_limiter.reset()
        yield c


@pytest.fixture()
def admin(client) -> TestClient:
    r = client.post("/api/auth/login", json={"email": ADMIN_EMAIL, "password": ADMIN_PASSWORD})
    assert r.status_code == 200, r.text
    return client


def enroll_device(client: TestClient, device_id: str | None = None) -> tuple[str, dict]:
    """Uses the admin session already on `client`. Returns (device_id, auth headers)."""
    device_id = device_id or str(uuid.uuid4())
    code = client.post("/api/admin/enrollment-codes", json={"label": "Wewak phone 1"}).json()["code"]
    r = client.post("/api/v1/devices/enroll", json={"code": code, "device_id": device_id})
    assert r.status_code == 200, r.text
    return device_id, {"Authorization": f"Bearer {r.json()['device_token']}"}


@pytest.fixture()
def device(admin) -> tuple[str, dict]:
    return enroll_device(admin)


NOW_MS = int(time.time() * 1000)


def meta(device_id: str, version: int = 1, officer: str = "officer-1", **extra) -> dict:
    return {
        "id": str(uuid.uuid4()), "created_by": officer, "device_id": device_id,
        "created_at": NOW_MS - 86_400_000, "updated_at": NOW_MS - 86_400_000 + version,
        "updated_by": officer, "version": version, "deleted": False, **extra,
    }


def farmer(device_id: str, **kw) -> dict:
    return meta(device_id, **{
        "full_name": "Mary Kaupa", "gender": "FEMALE", "birth_year": 1985, "age_band": "AGE_35_44",
        "phone": None, "province": "East Sepik", "district": "Wewak", "llg": "Wewak Islands",
        "village": "Kairiru", "group_name": "Kairiru Vanilla Group", "photo": None,
        "consent_given": True, "consent_at": NOW_MS - 86_400_000, "notes": None, **kw,
    })


def plot(device_id: str, farmer_id: str, **kw) -> dict:
    return meta(device_id, **{
        "farmer_id": farmer_id, "name": "Garden 1", "commodity": "VANILLA", "variety": None,
        "area_ha": 0.5, "area_source": "GPS_BOUNDARY", "vine_count": 400, "planting_year": 2020,
        "latitude": -3.55, "longitude": 143.63, "gps_accuracy_m": 6.0,
        "boundary": [{"lat": -3.550, "lng": 143.630}, {"lat": -3.550, "lng": 143.631},
                     {"lat": -3.551, "lng": 143.631}, {"lat": -3.551, "lng": 143.630}],
        "notes": None, **kw,
    })


def purchase(device_id: str, farmer_id: str | None, **kw) -> dict:
    qty = kw.pop("quantity_kg", 10.0)
    price = kw.pop("price_per_kg_toea", 5_000)
    return meta(device_id, **{
        "seller_type": "FARMER", "farmer_id": farmer_id, "seller_name": "Mary Kaupa",
        "buyer_name": "Sepik Spice Ltd", "buyer_licence_no": "SB-123", "purchase_date": NOW_MS - 3_600_000,
        "commodity": "VANILLA", "form": "GREEN", "grade": "A", "quantity_kg": qty,
        "price_per_kg_toea": price, "total_toea": int(qty * price), "location_name": "Wewak market",
        "latitude": -3.58, "longitude": 143.65, "gps_accuracy_m": 10.0, "receipt_photo": None,
        "notes": None, **kw,
    })


def inspection(device_id: str, farmer_id: str | None, **kw) -> dict:
    return meta(device_id, **{
        "lot_code": "ESP-" + uuid.uuid4().hex[:6].upper(), "farmer_id": farmer_id, "purchase_id": None,
        "seller_name": "Mary Kaupa", "inspection_date": NOW_MS - 3_600_000, "commodity": "VANILLA",
        "form": "CURED", "weight_kg": 5.0, "bean_length_cm": 16.0, "colour": "DARK_BROWN_BLACK",
        "moisture_pct": 28.0, "split_pct": 5.0, "mould_present": False, "suggested_grade": "A",
        "grade": "A", "photos": [], "latitude": None, "longitude": None, "gps_accuracy_m": None,
        "notes": None, **kw,
    })


def visit(device_id: str, farmer_id: str | None, **kw) -> dict:
    return meta(device_id, **{
        "farmer_id": farmer_id, "plot_id": None, "visit_type": "FARM_VISIT", "visit_date": NOW_MS - 7_200_000,
        "topics": ["POLLINATION", "CURING"], "advice": "Hand-pollinate before 11am", "pests_observed": None,
        "group_name": None, "attendees_total": None, "attendees_female": None, "photos": [],
        "latitude": -3.55, "longitude": 143.63, "gps_accuracy_m": 8.0, "notes": None, **kw,
    })


def case(device_id: str, **kw) -> dict:
    return meta(device_id, **{
        "case_date": NOW_MS - 3_600_000, "case_type": "UNLICENSED_TRADING", "business_name": "Bush Buyer",
        "licence_no": None, "people_involved": "Two men with a ute", "commodity": "VANILLA", "quantity_kg": 40.0,
        "description": "Buying green vanilla at the roadside without a licence", "action_taken": None,
        "photos": [], "location_name": "Maprik road", "latitude": -3.63, "longitude": 143.05,
        "gps_accuracy_m": 9.0, **kw,
    })


def login_as(client: TestClient, email: str, password: str) -> None:
    client.post("/api/auth/logout")
    r = client.post("/api/auth/login", json={"email": email, "password": password})
    assert r.status_code == 200, r.text


def harvest(device_id: str, farmer_id: str, **kw) -> dict:
    return meta(device_id, **{
        "farmer_id": farmer_id, "plot_id": None, "harvest_date": NOW_MS - 7_200_000, "commodity": "VANILLA",
        "form": "GREEN", "quantity_kg": 12.5, "notes": None, **kw,
    })


def site_audit(device_id: str, **kw) -> dict:
    return meta(device_id, **{
        "audit_date": NOW_MS - 3_600_000, "business_name": "Sepik Spice Ltd", "licence_no": "SB-123",
        "stage": "STORAGE", "commodity": "VANILLA", "failed_checks": [], "outcome": "COMPLIANT",
        "findings": None, "corrective_action": None, "follow_up_date": None, "lot_codes": [], "case_id": None,
        "photos": [], "location_name": "Wewak store", "latitude": -3.58, "longitude": 143.65,
        "gps_accuracy_m": 8.0, **kw,
    })
