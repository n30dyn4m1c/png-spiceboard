"""Read-only figures for the Board's management dashboard.

Filters, all optional:
  province   farmers' province. Purchases, harvests and inspections are matched through their
             farmer, so a purchase from an unregistered seller has no province and drops out
             when a province is chosen.
  commodity  e.g. VANILLA
  days       only records dated within the last N days (by visit/harvest/purchase/inspection
             date; farmer and plot totals are all-time, with "new in period" alongside)
Soft-deleted records are always left out.
"""

import csv
import io
from typing import Literal

from fastapi import APIRouter, Query
from fastapi.responses import StreamingResponse

from .auth import Conn, Staff
from .schemas import Commodity, ProductForm

router = APIRouter(prefix="/api/dashboard")
export_router = APIRouter(prefix="/api/export")


class _Where:
    """Builds a parameterised WHERE clause."""

    def __init__(self, base: str = "TRUE"):
        self.parts = [base]
        self.params: list = []

    def add(self, sql: str, *params) -> "_Where":
        self.parts.append(sql)
        self.params.extend(params)
        return self

    @property
    def sql(self) -> str:
        return " AND ".join(self.parts)


def _filters(alias: str, date_col: str | None, province, commodity, days, farmer_alias: str | None = "f"):
    w = _Where(f"NOT {alias}.deleted")
    if province:
        w.add(f"{farmer_alias}.province = %s", province)
    if commodity:
        w.add(f"{alias}.commodity = %s", commodity)
    if days and date_col:
        w.add(f"{alias}.{date_col} >= now() - make_interval(days => %s)", days)
    return w


Province = Query(default=None, max_length=200)
CommodityQ = Query(default=None)
Days = Query(default=None, ge=1, le=3660)


@router.get("/filters")
def filters(_: Staff, conn: Conn) -> dict:
    provinces = [r["province"] for r in conn.execute(
        "SELECT DISTINCT province FROM farmers WHERE NOT deleted ORDER BY province").fetchall()]
    commodities = [r["commodity"] for r in conn.execute(
        "SELECT commodity FROM plots WHERE NOT deleted UNION SELECT commodity FROM purchases WHERE NOT deleted"
        " UNION SELECT commodity FROM inspection_lots WHERE NOT deleted ORDER BY 1").fetchall()]
    return {"provinces": provinces, "commodities": commodities}


@router.get("/summary")
def summary(_: Staff, conn: Conn, province: str | None = Province,
            commodity: Commodity | None = CommodityQ, days: int | None = Days) -> dict:
    fw = _Where("NOT f.deleted")
    if province:
        fw.add("f.province = %s", province)
    new_clause = "f.created_at >= now() - make_interval(days => %s)" if days else "TRUE"
    farmers = conn.execute(
        "SELECT count(*) AS total,"
        " count(*) FILTER (WHERE gender = 'FEMALE') AS female,"
        " count(*) FILTER (WHERE gender = 'MALE') AS male,"
        f" count(*) FILTER (WHERE {new_clause}) AS new_in_period"
        f" FROM farmers f WHERE {fw.sql}",
        ([days] if days else []) + fw.params,
    ).fetchone()

    pw = _filters("p", None, province, commodity, None)
    plots = conn.execute(
        "SELECT count(*) AS total, coalesce(sum(p.area_ha), 0) AS area_ha,"
        " coalesce(sum(p.vine_count), 0) AS vines,"
        " count(*) FILTER (WHERE p.geom IS NOT NULL) AS with_gps,"
        " count(*) FILTER (WHERE p.boundary_geom IS NOT NULL) AS with_boundary"
        f" FROM plots p LEFT JOIN farmers f ON f.id = p.farmer_id WHERE {pw.sql}",
        pw.params,
    ).fetchone()

    vw = _Where("NOT v.deleted")
    if province:
        vw.add("f.province = %s", province)
    if days:
        vw.add("v.visit_date >= now() - make_interval(days => %s)", days)
    visits = conn.execute(
        "SELECT count(*) FILTER (WHERE v.visit_type = 'FARM_VISIT') AS farm_visits,"
        " count(*) FILTER (WHERE v.visit_type = 'GROUP_TRAINING') AS trainings,"
        " coalesce(sum(v.attendees_total), 0) AS attendees,"
        " coalesce(sum(v.attendees_female), 0) AS attendees_female"
        f" FROM visits v LEFT JOIN farmers f ON f.id = v.farmer_id WHERE {vw.sql}",
        vw.params,
    ).fetchone()

    hw = _filters("h", "harvest_date", province, commodity, days)
    harvests = conn.execute(
        f"SELECT count(*) AS total, coalesce(sum(h.quantity_kg), 0) AS kg"
        f" FROM harvests h LEFT JOIN farmers f ON f.id = h.farmer_id WHERE {hw.sql}",
        hw.params,
    ).fetchone()

    uw = _filters("pu", "purchase_date", province, commodity, days)
    purchases = conn.execute(
        "SELECT count(*) AS total, coalesce(sum(pu.quantity_kg), 0) AS kg,"
        " coalesce(sum(pu.total_toea), 0)::bigint AS value_toea,"
        " CASE WHEN sum(pu.quantity_kg) > 0 THEN sum(pu.total_toea) / sum(pu.quantity_kg) END AS avg_price_toea_per_kg,"
        " count(DISTINCT pu.buyer_name) AS buyers"
        f" FROM purchases pu LEFT JOIN farmers f ON f.id = pu.farmer_id WHERE {uw.sql}",
        uw.params,
    ).fetchone()

    iw = _filters("i", "inspection_date", province, commodity, days)
    inspections = conn.execute(
        "SELECT count(*) AS total, coalesce(sum(i.weight_kg), 0) AS kg,"
        " count(*) FILTER (WHERE i.grade = 'REJECT') AS rejected,"
        " count(*) FILTER (WHERE i.suggested_grade IS NOT NULL AND i.grade <> i.suggested_grade) AS overridden"
        f" FROM inspection_lots i LEFT JOIN farmers f ON f.id = i.farmer_id WHERE {iw.sql}",
        iw.params,
    ).fetchone()

    sync = conn.execute(
        "SELECT (SELECT count(*) FROM devices WHERE revoked_at IS NULL) AS devices,"
        " (SELECT max(last_seen_at) FROM devices) AS last_upload,"
        " (SELECT count(*) FROM sync_conflicts WHERE resolved_at IS NULL) AS open_conflicts,"
        " (SELECT count(*) FROM officers WHERE active) AS officers,"
        " (SELECT count(*) FROM photos WHERE complete) AS photos"
    ).fetchone()

    today = "(now() AT TIME ZONE 'Pacific/Port_Moresby')::date"
    register = conn.execute(
        "SELECT (SELECT count(*) FROM businesses WHERE active) AS businesses,"
        f" (SELECT count(*) FROM licences WHERE status = 'ACTIVE' AND expires_on >= {today}) AS active_licences,"
        f" (SELECT count(*) FROM licences WHERE status = 'ACTIVE' AND expires_on BETWEEN {today} AND {today} + 60)"
        " AS expiring_60_days,"
        " (SELECT count(*) FROM licences WHERE status = 'APPLIED') AS applications,"
        " (SELECT count(*) FROM compliance_cases c LEFT JOIN case_reviews r ON r.case_id = c.id"
        "   WHERE NOT c.deleted AND coalesce(r.status, 'OPEN') <> 'CLOSED') AS open_cases"
    ).fetchone()

    return {"farmers": farmers, "plots": plots, "visits": visits, "harvests": harvests,
            "purchases": purchases, "inspections": inspections, "sync": sync, "register": register}


@router.get("/prices")
def prices(_: Staff, conn: Conn, commodity: Commodity = "VANILLA", form: ProductForm | None = None,
           province: str | None = Province, days: int | None = Query(default=365, ge=1, le=3660)) -> dict:
    """Monthly farm-gate price per kg, weighted by quantity, one series per grade."""
    w = _filters("pu", "purchase_date", province, commodity, days)
    if form:
        w.add("pu.form = %s", form)
    rows = conn.execute(
        "SELECT to_char(date_trunc('month', pu.purchase_date AT TIME ZONE 'Pacific/Port_Moresby'), 'YYYY-MM') AS month,"
        " coalesce(pu.grade, 'UNGRADED') AS grade,"
        " sum(pu.total_toea) / nullif(sum(pu.quantity_kg), 0) AS price_toea_per_kg,"
        " sum(pu.quantity_kg) AS kg, count(*) AS purchases"
        f" FROM purchases pu LEFT JOIN farmers f ON f.id = pu.farmer_id WHERE {w.sql}"
        " GROUP BY 1, 2 ORDER BY 1, 2",
        w.params,
    ).fetchall()
    return {"commodity": commodity, "form": form, "rows": rows}


@router.get("/grades")
def grades(_: Staff, conn: Conn, province: str | None = Province,
           commodity: Commodity | None = CommodityQ, days: int | None = Days) -> dict:
    w = _filters("i", "inspection_date", province, commodity, days)
    rows = conn.execute(
        "SELECT i.grade, count(*) AS lots, coalesce(sum(i.weight_kg), 0) AS kg,"
        " avg(i.moisture_pct) AS avg_moisture_pct, avg(i.bean_length_cm) AS avg_length_cm,"
        " count(*) FILTER (WHERE i.suggested_grade IS NOT NULL AND i.grade <> i.suggested_grade) AS overridden"
        f" FROM inspection_lots i LEFT JOIN farmers f ON f.id = i.farmer_id WHERE {w.sql}"
        " GROUP BY i.grade ORDER BY CASE i.grade WHEN 'A' THEN 1 WHEN 'B' THEN 2 WHEN 'C' THEN 3"
        " WHEN 'D' THEN 4 ELSE 5 END",
        w.params,
    ).fetchall()
    return {"rows": rows}


@router.get("/districts")
def districts(_: Staff, conn: Conn, province: str | None = Province,
              commodity: Commodity | None = CommodityQ, days: int | None = Days) -> dict:
    """One row per province/district where farmers are registered."""
    params: list = []
    farmer_where = "NOT f.deleted"
    if province:
        farmer_where += " AND f.province = %s"
        params.append(province)

    def sub(alias: str, date_col: str | None) -> tuple[str, list]:
        cond, p = [f"NOT {alias}.deleted"], []
        if commodity:
            cond.append(f"{alias}.commodity = %s")
            p.append(commodity)
        if days and date_col:
            cond.append(f"{alias}.{date_col} >= now() - make_interval(days => %s)")
            p.append(days)
        return " AND ".join(cond), p

    plot_c, plot_p = sub("p", None)
    pur_c, pur_p = sub("pu", "purchase_date")
    ins_c, ins_p = sub("i", "inspection_date")
    sql = f"""
        WITH fa AS (SELECT f.id, f.province, f.district, f.gender FROM farmers f WHERE {farmer_where})
        SELECT fa.province, fa.district,
               count(DISTINCT fa.id) AS farmers,
               count(DISTINCT fa.id) FILTER (WHERE fa.gender = 'FEMALE') AS female_farmers,
               (SELECT count(*) FROM plots p JOIN fa x ON x.id = p.farmer_id
                 WHERE x.province = fa.province AND x.district = fa.district AND {plot_c}) AS plots,
               (SELECT coalesce(sum(p.area_ha), 0) FROM plots p JOIN fa x ON x.id = p.farmer_id
                 WHERE x.province = fa.province AND x.district = fa.district AND {plot_c}) AS area_ha,
               (SELECT coalesce(sum(pu.quantity_kg), 0) FROM purchases pu JOIN fa x ON x.id = pu.farmer_id
                 WHERE x.province = fa.province AND x.district = fa.district AND {pur_c}) AS purchased_kg,
               (SELECT coalesce(sum(pu.total_toea), 0)::bigint FROM purchases pu JOIN fa x ON x.id = pu.farmer_id
                 WHERE x.province = fa.province AND x.district = fa.district AND {pur_c}) AS purchased_toea,
               (SELECT count(*) FROM inspection_lots i JOIN fa x ON x.id = i.farmer_id
                 WHERE x.province = fa.province AND x.district = fa.district AND {ins_c}) AS inspections
        FROM fa GROUP BY fa.province, fa.district ORDER BY fa.province, fa.district
    """
    rows = conn.execute(sql, params + plot_p + plot_p + pur_p + pur_p + ins_p).fetchall()
    return {"rows": rows}


@router.get("/map")
def map_layers(_: Staff, conn: Conn, province: str | None = Province,
               commodity: Commodity | None = CommodityQ, days: int | None = Days) -> dict:
    """GeoJSON for the map: plot pins (with boundary where walked) and purchase points."""
    pw = _filters("p", None, province, commodity, None)
    plots = conn.execute(
        "SELECT p.id, p.name, p.commodity, p.area_ha, p.vine_count, f.full_name AS farmer, f.village, f.district,"
        " ST_AsGeoJSON(p.geom)::json AS point, ST_AsGeoJSON(p.boundary_geom)::json AS boundary"
        f" FROM plots p LEFT JOIN farmers f ON f.id = p.farmer_id WHERE {pw.sql} AND p.geom IS NOT NULL"
        " LIMIT 5000",
        pw.params,
    ).fetchall()
    uw = _filters("pu", "purchase_date", province, commodity, days)
    purchases = conn.execute(
        "SELECT pu.id, pu.buyer_name, pu.seller_name, pu.commodity, pu.form, pu.grade, pu.quantity_kg,"
        " pu.price_per_kg_toea, pu.purchase_date, pu.location_name, ST_AsGeoJSON(pu.geom)::json AS point"
        f" FROM purchases pu LEFT JOIN farmers f ON f.id = pu.farmer_id WHERE {uw.sql} AND pu.geom IS NOT NULL"
        " ORDER BY pu.purchase_date DESC LIMIT 5000",
        uw.params,
    ).fetchall()

    def feature(row: dict, layer: str) -> dict:
        props = {k: v for k, v in row.items() if k not in ("point", "boundary")}
        props["layer"] = layer
        return {"type": "Feature", "geometry": row["point"], "properties": props}

    features = [feature(r, "plot") for r in plots] + [feature(r, "purchase") for r in purchases]
    boundaries = [
        {"type": "Feature", "geometry": r["boundary"], "properties": {"id": r["id"], "name": r["name"], "layer": "boundary"}}
        for r in plots if r["boundary"]
    ]
    return {"type": "FeatureCollection", "features": boundaries + features}


@router.get("/recent-purchases")
def recent_purchases(_: Staff, conn: Conn, province: str | None = Province,
                     commodity: Commodity | None = CommodityQ, days: int | None = Days,
                     limit: int = Query(default=25, ge=1, le=200)) -> dict:
    w = _filters("pu", "purchase_date", province, commodity, days)
    rows = conn.execute(
        "SELECT pu.purchase_date, pu.buyer_name, pu.buyer_licence_no, pu.seller_name, pu.commodity, pu.form,"
        " pu.grade, pu.quantity_kg, pu.price_per_kg_toea, pu.total_toea, pu.location_name,"
        " coalesce(o.display_name, pu.created_by) AS officer,"
        " CASE WHEN EXISTS (SELECT 1 FROM photos ph WHERE ph.name = pu.receipt_photo AND ph.complete)"
        "  THEN pu.receipt_photo END AS receipt_photo"
        f" FROM purchases pu LEFT JOIN farmers f ON f.id = pu.farmer_id"
        f" LEFT JOIN officers o ON o.id = pu.created_by WHERE {w.sql}"
        " ORDER BY pu.purchase_date DESC LIMIT %s",
        w.params + [limit],
    ).fetchall()
    return {"rows": rows}


@router.get("/recent-inspections")
def recent_inspections(_: Staff, conn: Conn, province: str | None = Province,
                       commodity: Commodity | None = CommodityQ, days: int | None = Days,
                       limit: int = Query(default=25, ge=1, le=200)) -> dict:
    """Latest lots with the photos that have reached the server (others are still on the phone)."""
    w = _filters("i", "inspection_date", province, commodity, days)
    rows = conn.execute(
        "SELECT i.inspection_date, i.lot_code, i.seller_name, i.commodity, i.form, i.weight_kg, i.moisture_pct,"
        " i.bean_length_cm, i.suggested_grade, i.grade, coalesce(o.display_name, i.created_by) AS officer,"
        " coalesce((SELECT array_agg(ph.name ORDER BY ph.name) FROM photos ph"
        "   WHERE ph.complete AND ph.name = ANY (i.photos)), '{}') AS photos,"
        " cardinality(i.photos) AS photos_taken"
        f" FROM inspection_lots i LEFT JOIN farmers f ON f.id = i.farmer_id"
        f" LEFT JOIN officers o ON o.id = i.created_by WHERE {w.sql}"
        " ORDER BY i.inspection_date DESC LIMIT %s",
        w.params + [limit],
    ).fetchall()
    return {"rows": rows}


# ------------------------------------------------------------------ CSV export

_EXPORTS: dict[str, str] = {
    "farmers": "SELECT id, full_name, gender, birth_year, age_band, phone, province, district, llg, village,"
               " group_name, consent_given, consent_at, notes, created_by, device_id, created_at, updated_at,"
               " version FROM farmers WHERE NOT deleted ORDER BY created_at",
    "plots": "SELECT id, farmer_id, name, commodity, variety, area_ha, area_source, vine_count, planting_year,"
             " latitude, longitude, gps_accuracy_m, ST_AsText(boundary_geom) AS boundary_wkt, notes, created_by,"
             " created_at, updated_at, version FROM plots WHERE NOT deleted ORDER BY created_at",
    "visits": "SELECT id, farmer_id, plot_id, visit_type, visit_date, array_to_string(topics, '|') AS topics,"
              " advice, pests_observed, group_name, attendees_total, attendees_female, latitude, longitude,"
              " notes, created_by, created_at, version FROM visits WHERE NOT deleted ORDER BY visit_date",
    "harvests": "SELECT id, farmer_id, plot_id, harvest_date, commodity, form, quantity_kg, notes, created_by,"
                " created_at, version FROM harvests WHERE NOT deleted ORDER BY harvest_date",
    "purchases": "SELECT id, seller_type, farmer_id, seller_name, buyer_name, buyer_licence_no, purchase_date,"
                 " commodity, form, grade, quantity_kg, price_per_kg_toea / 100.0 AS price_per_kg_kina,"
                 " total_toea / 100.0 AS total_kina, location_name, latitude, longitude, notes, created_by,"
                 " created_at, version FROM purchases WHERE NOT deleted ORDER BY purchase_date",
    "inspections": "SELECT id, lot_code, farmer_id, purchase_id, seller_name, inspection_date, commodity, form,"
                   " weight_kg, bean_length_cm, colour, moisture_pct, split_pct, foreign_matter_pct, defects_pct,"
                   " mould_present, suggested_grade,"
                   " grade, latitude, longitude, notes, created_by, created_at, version"
                   " FROM inspection_lots WHERE NOT deleted ORDER BY inspection_date",
    "cases": "SELECT c.id, c.case_date, c.case_type, c.business_name, c.licence_no, c.people_involved, c.commodity,"
             " c.quantity_kg, c.description, c.action_taken, c.location_name, c.latitude, c.longitude,"
             " coalesce(r.status, 'OPEN') AS status, r.assigned_to, r.note AS review_note, c.created_by,"
             " c.created_at, c.version FROM compliance_cases c LEFT JOIN case_reviews r ON r.case_id = c.id"
             " WHERE NOT c.deleted ORDER BY c.case_date",
}


def _csv_safe(value):
    """Stops a cell like '=HYPERLINK(...)' typed into the app from running as a formula in Excel."""
    if isinstance(value, str) and value[:1] in ("=", "+", "-", "@", "\t", "\r"):
        return "'" + value
    return value


@export_router.get("/{name}.csv")
def export_csv(name: Literal["farmers", "plots", "visits", "harvests", "purchases", "inspections", "cases"],
               _: Staff, conn: Conn) -> StreamingResponse:
    cur = conn.execute(_EXPORTS[name])
    columns = [d.name for d in cur.description]
    rows = cur.fetchall()

    def generate():
        buf = io.StringIO()
        writer = csv.writer(buf)
        buf.write("﻿")  # so Excel opens UTF-8 names correctly
        writer.writerow(columns)
        for row in rows:
            writer.writerow([_csv_safe(row[c]) for c in columns])
            if buf.tell() > 64_000:
                yield buf.getvalue()
                buf.seek(0)
                buf.truncate()
        yield buf.getvalue()

    return StreamingResponse(
        generate(), media_type="text/csv; charset=utf-8",
        headers={"Content-Disposition": f'attachment; filename="spiceboard-{name}.csv"'},
    )
