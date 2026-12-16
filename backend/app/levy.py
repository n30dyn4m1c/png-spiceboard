"""Levy and stabilization rules, shared by export returns, export clearances and the fund.

The phone has the same rules in domain/LevyCalculator.kt and domain/BountyEligibility.kt; keep
them in step. All money is integer toea; rates per kg are toea, percentage rates are percent of
the FOB value.

Export levy: every regulated spice pays the Board's EXPORT rate in force on the ship date, the
grade's own rate if there is one, else the commodity's all-grades rate. A regulated spice with
no rate cannot be cleared (the Board must set one, even 0).

Stabilization levy (Spice Stabilization Fund): collected in a favourable market, that is when
the commodity's latest monthly reference price is at or above its account's levy trigger (or
always, when the Board sets no trigger), at the STABILIZATION rate in force. It is credited to
that spice's own account only.

Grower bounty: paid from a spice's own account when its reference price for the month is below
the account's bounty floor: share% of the gap, capped per kg.
"""

from datetime import date
from decimal import ROUND_HALF_UP, Decimal


def month_start(d: date) -> date:
    return d.replace(day=1)


def rate_for(conn, kind: str, commodity: str, grade: str | None, on: date) -> dict | None:
    """The rate in force on `on`: the grade's own rate beats the all-grades rate; newest first."""
    return conn.execute(
        "SELECT id, kind, commodity, grade, basis, rate, effective_from, effective_to FROM levy_rates"
        " WHERE kind = %s AND commodity = %s AND effective_from <= %s"
        " AND (effective_to IS NULL OR effective_to >= %s) AND (grade IS NULL OR grade = %s)"
        " ORDER BY (grade IS NULL), effective_from DESC LIMIT 1",
        (kind, commodity, on, on, (grade or "").strip().upper() or None),
    ).fetchone()


def amount(rate: dict, quantity_kg: float, fob_value_toea: int | None) -> int | None:
    """Levy in toea for one line, or None when a percentage rate meets a line with no FOB value."""
    r = Decimal(str(rate["rate"]))
    if rate["basis"] == "PER_KG":
        v = r * Decimal(str(quantity_kg))
    else:
        if fob_value_toea is None:
            return None
        v = r * Decimal(fob_value_toea) / 100
    return int(v.quantize(Decimal(1), rounding=ROUND_HALF_UP))


def latest_price(conn, commodity: str, on: date) -> dict | None:
    """The newest monthly reference price at or before the month of `on`."""
    return conn.execute(
        "SELECT commodity, to_char(period, 'YYYY-MM') AS period, price_toea_per_kg FROM market_prices"
        " WHERE commodity = %s AND period <= %s ORDER BY period DESC LIMIT 1",
        (commodity, month_start(on)),
    ).fetchone()


def account(conn, commodity: str, *, lock: bool = False) -> dict | None:
    return conn.execute(
        "SELECT * FROM stabilization_accounts WHERE commodity = %s" + (" FOR UPDATE" if lock else ""),
        (commodity,),
    ).fetchone()


def balance(conn, commodity: str) -> int:
    """A ring-fenced balance: only this spice's own ledger rows count."""
    return conn.execute(
        "SELECT coalesce(sum(amount_toea), 0)::bigint AS b FROM fund_transactions WHERE commodity = %s", (commodity,)
    ).fetchone()["b"]


def market_favourable(acct: dict | None, price: dict | None) -> tuple[bool, str | None]:
    """Is the stabilization levy collected? (yes, None) or (no, reason)."""
    if acct is None:
        return False, "NO_ACCOUNT"
    if not acct["active"]:
        return False, "ACCOUNT_CLOSED"
    trigger = acct["levy_trigger_toea_per_kg"]
    if trigger is None:
        return True, None
    if price is None:
        return False, "NO_PRICE"
    if price["price_toea_per_kg"] < trigger:
        return False, "PRICE_BELOW_TRIGGER"
    return True, None


def bounty_rate(acct: dict | None, price_toea: int | None) -> tuple[int | None, str | None]:
    """Bounty in toea per kg for a month's reference price: (rate, None) or (None, reason)."""
    if acct is None:
        return None, "NO_ACCOUNT"
    if not acct["active"]:
        return None, "ACCOUNT_CLOSED"
    floor = acct["bounty_floor_toea_per_kg"]
    if floor is None:
        return None, "NO_FLOOR"
    if price_toea is None:
        return None, "NO_PRICE"
    if price_toea >= floor:
        return None, "PRICE_NOT_BELOW_FLOOR"
    rate = int(Decimal(floor - price_toea) * Decimal(str(acct["bounty_share_pct"])) / 100)
    cap = acct["bounty_cap_toea_per_kg"]
    if cap is not None:
        rate = min(rate, cap)
    if rate <= 0:
        return None, "PRICE_NOT_BELOW_FLOOR"
    return rate, None


def _regulated(conn, codes) -> set[str]:
    rows = conn.execute("SELECT code FROM commodities WHERE regulated AND code = ANY (%s)", (sorted(set(codes)),))
    return {r["code"] for r in rows.fetchall()}


def _rate_json(rate: dict | None) -> dict | None:
    if rate is None:
        return None
    return {"id": str(rate["id"]), "grade": rate["grade"], "basis": rate["basis"], "rate": float(rate["rate"]),
            "effective_from": rate["effective_from"].isoformat()}


def assess(conn, lines: list[dict], ship_date: date, *, stabilization: bool = True) -> dict:
    """Both levies for a shipment's lines (commodity, grade, quantity_kg, fob_value_toea).

    Returns {"lines": [...], "export_levy_toea", "stabilization_levy_toea", "problems": [...]}.
    A problem (missing rate, missing FOB value) means the shipment cannot be cleared yet.
    """
    regulated = _regulated(conn, [ln["commodity"] for ln in lines])
    out_lines, problems = [], []
    total_export = total_stab = 0
    for i, ln in enumerate(lines, start=1):
        c, qty, fob = ln["commodity"], ln["quantity_kg"], ln.get("fob_value_toea")
        entry = {"line_no": ln.get("line_no", i), "commodity": c, "grade": ln.get("grade"), "regulated": c in regulated,
                 "export": None, "stabilization": None, "export_levy_toea": 0, "stabilization_levy_toea": 0}
        if c in regulated:
            rate = rate_for(conn, "EXPORT", c, ln.get("grade"), ship_date)
            entry["export"] = _rate_json(rate)
            if rate is None:
                problems.append({"code": "RATE_MISSING", "line": entry["line_no"], "commodity": c,
                                 "message": f"No export levy rate set for {c} on {ship_date.isoformat()}"})
            else:
                a = amount(rate, qty, fob)
                if a is None:
                    problems.append({"code": "FOB_MISSING", "line": entry["line_no"], "commodity": c,
                                     "message": "The export levy is a % of FOB value: enter the FOB value"})
                else:
                    entry["export_levy_toea"] = a
            if stabilization:
                acct, price = account(conn, c), latest_price(conn, c, ship_date)
                ok, why = market_favourable(acct, price)
                srate = rate_for(conn, "STABILIZATION", c, ln.get("grade"), ship_date) if ok else None
                entry["stabilization"] = {"collected": ok and srate is not None, "reason": why or (None if srate else "NO_RATE"),
                                          "price": price, "rate": _rate_json(srate)}
                if ok and srate is not None:
                    a = amount(srate, qty, fob)
                    if a is None:
                        problems.append({"code": "FOB_MISSING", "line": entry["line_no"], "commodity": c,
                                         "message": "The stabilization levy is a % of FOB value: enter the FOB value"})
                    else:
                        entry["stabilization_levy_toea"] = a
        total_export += entry["export_levy_toea"]
        total_stab += entry["stabilization_levy_toea"]
        out_lines.append(entry)
    return {"lines": out_lines, "export_levy_toea": total_export, "stabilization_levy_toea": total_stab,
            "problems": problems}


def return_levy(conn, lines: list[dict]) -> dict | None:
    """Export levy due on an export return's consignments (each at its own ship date), or None
    while the Board has set no levy rates at all (the levy then stays out of the API)."""
    if not conn.execute("SELECT EXISTS (SELECT 1 FROM levy_rates WHERE kind = 'EXPORT') AS e").fetchone()["e"]:
        return None
    total, out, problems = 0, [], []
    for i, ln in enumerate(lines, start=1):
        ln = {**ln, "line_no": ln.get("line_no") or i}
        a = assess(conn, [ln], ln["ship_date"], stabilization=False)
        line = a["lines"][0]
        total += a["export_levy_toea"]
        out.append({"line_no": ln.get("line_no"), "commodity": ln["commodity"], "rate": line["export"],
                    "amount_toea": line["export_levy_toea"]})
        problems += a["problems"]
    return {"amount_toea": total, "lines": out, "problems": problems}
