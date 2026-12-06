"""Fills an EMPTY database with made-up demo records so the dashboard can be shown before
real field data arrives. Every name is invented and every record is marked as demo data.

    python -m app.demo_seed            # refuses if any farmers already exist
    python -m app.demo_seed --remove   # deletes everything this script created

Never run it against the production database.
"""

import argparse
import random
import sys
import time
import uuid

import psycopg
from psycopg.rows import dict_row

from .config import load_settings
from .db import migrate
from .schemas import PushIn
from .sync import apply_push

DEMO_DEVICE = "demo-device-0000"
DEMO_OFFICERS = [("demo-officer-1", "Demo Officer One", "EXTENSION_OFFICER"),
                 ("demo-officer-2", "Demo Inspector Two", "QUALITY_INSPECTOR")]
# Approximate district centres (lat, lng).
DISTRICTS = {
    ("East Sepik", "Wewak"): (-3.58, 143.63), ("East Sepik", "Maprik"): (-3.63, 143.05),
    ("East Sepik", "Angoram"): (-4.06, 144.07), ("East Sepik", "Yangoru-Saussia"): (-3.65, 143.40),
    ("West Sepik", "Aitape-Lumi"): (-3.14, 142.35), ("West Sepik", "Nuku"): (-3.67, 142.48),
}
FIRST = ["Anna", "Ben", "Clara", "David", "Elsie", "Felix", "Grace", "Henry", "Ivy", "John", "Kila", "Lucy",
         "Mark", "Nancy", "Oscar", "Paula", "Rose", "Samuel", "Tina", "Victor"]
LAST = ["Apa", "Bina", "Doma", "Gari", "Kaupa", "Lami", "Mesa", "Nau", "Pora", "Sowi", "Tame", "Wani"]
BUYERS = [("Demo Spice Traders", "DEMO-001"), ("Demo Vanilla Exports", "DEMO-002"), ("Demo Sepik Buyers", "DEMO-003")]
# Green vanilla, toea per kg, by grade (invented).
GREEN_PRICE = {"A": 6_000, "B": 4_800, "C": 3_600, "D": 2_400, None: 3_000}


def _meta(now_ms: int, created_ms: int, officer: str) -> dict:
    return {"id": str(uuid.uuid4()), "created_by": officer, "device_id": DEMO_DEVICE, "created_at": created_ms,
            "updated_at": created_ms, "updated_by": officer, "version": 1, "deleted": False}


def build(seed: int = 7) -> dict:
    rnd = random.Random(seed)
    now = int(time.time() * 1000)
    day = 86_400_000
    farmers, plots, visits, harvests, purchases, inspections = [], [], [], [], [], []
    for n in range(120):
        (province, district), (lat, lng) = rnd.choice(list(DISTRICTS.items()))
        created = now - rnd.randint(30, 400) * day
        f = {**_meta(now, created, "demo-officer-1"),
             "full_name": f"{rnd.choice(FIRST)} {rnd.choice(LAST)} (demo)", "gender": rnd.choice(["FEMALE", "MALE"]),
             "birth_year": rnd.randint(1960, 2002), "province": province, "district": district, "llg": f"{district} Rural",
             "village": f"Demo village {n % 15 + 1}", "group_name": f"Demo group {n % 8 + 1}", "consent_given": True,
             "consent_at": created, "notes": "DEMO DATA"}
        farmers.append(f)
        plat, plng = lat + rnd.uniform(-0.15, 0.15), lng + rnd.uniform(-0.15, 0.15)
        boundary = []
        if rnd.random() < 0.4:
            s = 0.0008
            boundary = [{"lat": plat, "lng": plng}, {"lat": plat, "lng": plng + s},
                        {"lat": plat - s, "lng": plng + s}, {"lat": plat - s, "lng": plng}]
        plots.append({**_meta(now, created, "demo-officer-1"), "farmer_id": f["id"], "name": "Demo garden",
                      "commodity": "VANILLA", "area_ha": round(rnd.uniform(0.1, 1.5), 2),
                      "area_source": "GPS_BOUNDARY" if boundary else "ESTIMATED", "vine_count": rnd.randint(80, 900),
                      "planting_year": rnd.randint(2012, 2023), "latitude": plat, "longitude": plng,
                      "gps_accuracy_m": rnd.uniform(4, 25), "boundary": boundary, "notes": "DEMO DATA"})
        if rnd.random() < 0.7:
            visits.append({**_meta(now, created, "demo-officer-1"), "farmer_id": f["id"], "visit_type": "FARM_VISIT",
                           "visit_date": now - rnd.randint(1, 300) * day, "topics": ["POLLINATION", "CURING"],
                           "latitude": plat, "longitude": plng, "notes": "DEMO DATA"})
        for _ in range(rnd.randint(0, 4)):
            when = now - rnd.randint(1, 360) * day
            grade = rnd.choices(["A", "B", "C", "D", None], [3, 4, 3, 1, 1])[0]
            month_drift = 1 + 0.15 * ((now - when) / (360 * day))  # prices a little higher a year ago
            price = int(GREEN_PRICE[grade] * month_drift * rnd.uniform(0.85, 1.15))
            qty = round(rnd.uniform(2, 60), 1)
            buyer, licence = rnd.choice(BUYERS)
            purchases.append({**_meta(now, when, "demo-officer-1"), "seller_type": "FARMER", "farmer_id": f["id"],
                              "seller_name": f["full_name"], "buyer_name": buyer, "buyer_licence_no": licence,
                              "purchase_date": when, "commodity": "VANILLA", "form": "GREEN", "grade": grade,
                              "quantity_kg": qty, "price_per_kg_toea": price, "total_toea": round(qty * price),
                              "location_name": f["village"], "latitude": plat + rnd.uniform(-0.02, 0.02),
                              "longitude": plng + rnd.uniform(-0.02, 0.02), "notes": "DEMO DATA"})
            harvests.append({**_meta(now, when, "demo-officer-1"), "farmer_id": f["id"], "harvest_date": when - day,
                             "commodity": "VANILLA", "form": "GREEN", "quantity_kg": qty, "notes": "DEMO DATA"})
        if rnd.random() < 0.5:
            when = now - rnd.randint(1, 300) * day
            suggested = rnd.choices(["A", "B", "C", "D", "REJECT"], [3, 4, 3, 1, 1])[0]
            grade = suggested if rnd.random() < 0.85 else rnd.choice(["A", "B", "C", "D"])
            inspections.append({**_meta(now, when, "demo-officer-2"), "lot_code": f"DEMO-{n:04d}", "farmer_id": f["id"],
                                "seller_name": f["full_name"], "inspection_date": when, "commodity": "VANILLA",
                                "form": "CURED", "weight_kg": round(rnd.uniform(1, 20), 1),
                                "bean_length_cm": round(rnd.uniform(11, 20), 1), "colour": "DARK_BROWN_BLACK",
                                "moisture_pct": round(rnd.uniform(22, 38), 1), "split_pct": round(rnd.uniform(0, 20), 1),
                                "mould_present": suggested == "REJECT", "suggested_grade": suggested, "grade": grade,
                                "notes": "DEMO DATA"})
    officers = [{"id": i, "display_name": n, "role": r, "active": True} for i, n, r in DEMO_OFFICERS]
    return {"officers": officers, "farmers": farmers, "plots": plots, "visits": visits, "harvests": harvests,
            "purchases": purchases, "inspections": inspections}


def main(argv: list[str] | None = None) -> None:
    parser = argparse.ArgumentParser(prog="python -m app.demo_seed")
    parser.add_argument("--remove", action="store_true", help="delete the demo records")
    args = parser.parse_args(argv)
    settings = load_settings()
    migrate(settings.database_url)
    with psycopg.connect(settings.database_url, autocommit=True, row_factory=dict_row) as conn:
        if args.remove:
            with conn.transaction():
                for t in ("farmers", "plots", "visits", "harvests", "purchases", "inspection_lots"):
                    conn.execute(f"DELETE FROM {t} WHERE received_from = %s", (DEMO_DEVICE,))
                conn.execute("DELETE FROM officers WHERE device_id = %s", (DEMO_DEVICE,))
                conn.execute("DELETE FROM sync_conflicts WHERE device_id = %s", (DEMO_DEVICE,))
                conn.execute("DELETE FROM devices WHERE id = %s", (DEMO_DEVICE,))
            print("Demo data removed")
            return
        if conn.execute("SELECT 1 FROM farmers LIMIT 1").fetchone():
            sys.exit("Refusing: this database already has farmers. Demo data is for empty test databases only.")
        conn.execute(
            "INSERT INTO devices (id, label, token_hash) VALUES (%s, 'Demo data (not a real phone)', %s)"
            " ON CONFLICT (id) DO NOTHING",
            (DEMO_DEVICE, "demo-" + uuid.uuid4().hex),
        )
        out = apply_push(conn, PushIn.model_validate(build()), DEMO_DEVICE)
        print(f"Demo records stored: {len(out.accepted)}, rejected: {len(out.conflicts)}")


if __name__ == "__main__":
    main()
