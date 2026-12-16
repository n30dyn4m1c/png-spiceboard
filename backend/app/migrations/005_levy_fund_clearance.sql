-- Phase 4 slice 3: export levy, Spice Stabilization Fund and export clearance.
--
--   * levy_rates: the Board's export levy and stabilization levy, per commodity and optionally
--     per grade, per kilogram or as a percentage of FOB value, with effective dates. Replaces the
--     LEVY_ENABLED / LEVY_RATE_TOEA_PER_KG environment variables. No rates are seeded: until the
--     Board enters some, no levy is shown anywhere (the old default).
--   * stabilization_accounts: one ring-fenced account per regulated spice, with its price band
--     (levy trigger, bounty floor, bounty share and cap). fund_transactions is the ledger; an
--     account's balance is the sum of its own rows only.
--   * market_prices: the Board's monthly reference price per spice, which decides whether the
--     market is favourable (stabilization levy collected) or depressed (grower bounties paid).
--   * grower_bounties: bounty claims, assessed -> approved -> paid from the spice's own account.
--   * export_clearances (+ lines, payments): pre-shipment clearance. A shipment is cleared only
--     when the exporter holds an export licence and both levies are paid; an unpaid
--     stabilization levy makes it a prohibited export under the Customs Act 1951.
--   * FINANCE (levies, fund, clearances) and CUSTOMS (verify clearances only) roles.

-- ---------------------------------------------------------------- roles

ALTER TABLE staff_users DROP CONSTRAINT staff_users_role_check;
ALTER TABLE staff_users ADD CONSTRAINT staff_users_role_check
    CHECK (role IN ('ADMIN', 'REGISTRY', 'INSPECTOR', 'FINANCE', 'VIEWER', 'EXPORTER', 'OPERATOR', 'CUSTOMS'));

-- ---------------------------------------------------------------- levy rates

CREATE TABLE levy_rates (
    id              uuid PRIMARY KEY,
    kind            text NOT NULL CHECK (kind IN ('EXPORT', 'STABILIZATION')),
    commodity       text NOT NULL REFERENCES commodities (code),
    grade           text CHECK (grade IS NULL OR grade ~ '^[A-Z0-9_]{1,16}$'),   -- NULL = every grade
    basis           text NOT NULL CHECK (basis IN ('PER_KG', 'PCT_FOB')),
    rate            numeric(12, 4) NOT NULL CHECK (rate >= 0),   -- toea per kg, or percent of FOB
    effective_from  date NOT NULL,
    effective_to    date CHECK (effective_to IS NULL OR effective_to >= effective_from),
    note            text,
    updated_at      timestamptz NOT NULL DEFAULT now(),
    updated_by      uuid REFERENCES staff_users (id)
);
CREATE UNIQUE INDEX levy_rates_key ON levy_rates (kind, commodity, coalesce(grade, ''), effective_from);
CREATE INDEX levy_rates_lookup ON levy_rates (commodity, kind);

-- ---------------------------------------------------------------- stabilization fund

CREATE TABLE stabilization_accounts (
    commodity                  text PRIMARY KEY REFERENCES commodities (code),
    active                     boolean NOT NULL DEFAULT true,
    -- Market price (toea/kg) at or above which the stabilization levy is collected.
    levy_trigger_toea_per_kg   bigint CHECK (levy_trigger_toea_per_kg >= 0),
    -- Market price below which growers may claim a bounty.
    bounty_floor_toea_per_kg   bigint CHECK (bounty_floor_toea_per_kg >= 0),
    -- Share of the gap between floor and market price paid as bounty, and a cap per kg.
    bounty_share_pct           numeric(5, 2) NOT NULL DEFAULT 50 CHECK (bounty_share_pct BETWEEN 0 AND 100),
    bounty_cap_toea_per_kg     bigint CHECK (bounty_cap_toea_per_kg >= 0),
    updated_at                 timestamptz NOT NULL DEFAULT now(),
    updated_by                 uuid REFERENCES staff_users (id)
);
INSERT INTO stabilization_accounts (commodity) SELECT code FROM commodities WHERE regulated;

CREATE TABLE market_prices (
    commodity          text NOT NULL REFERENCES commodities (code),
    period             date NOT NULL CHECK (extract(day FROM period) = 1),
    price_toea_per_kg  bigint NOT NULL CHECK (price_toea_per_kg >= 0),
    source             text,
    updated_at         timestamptz NOT NULL DEFAULT now(),
    updated_by         uuid REFERENCES staff_users (id),
    PRIMARY KEY (commodity, period)
);

CREATE TABLE fund_transactions (
    id           uuid PRIMARY KEY,
    commodity    text NOT NULL REFERENCES stabilization_accounts (commodity),
    kind         text NOT NULL CHECK (kind IN ('LEVY', 'BOUNTY', 'ADJUSTMENT')),
    amount_toea  bigint NOT NULL CHECK (amount_toea <> 0),   -- positive in, negative out
    ref_type     text,
    ref_id       uuid,
    note         text,
    created_at   timestamptz NOT NULL DEFAULT now(),
    created_by   uuid REFERENCES staff_users (id)
);
CREATE INDEX fund_transactions_commodity_idx ON fund_transactions (commodity, created_at);

CREATE TABLE grower_bounties (
    id                    uuid PRIMARY KEY,
    commodity             text NOT NULL REFERENCES stabilization_accounts (commodity),
    period                date NOT NULL CHECK (extract(day FROM period) = 1),
    farmer_id             text REFERENCES farmers (id),
    grower_name           text NOT NULL,
    quantity_kg           double precision NOT NULL CHECK (quantity_kg > 0),
    market_price_toea     bigint NOT NULL,
    floor_toea            bigint NOT NULL,
    rate_toea_per_kg      bigint NOT NULL CHECK (rate_toea_per_kg > 0),
    amount_toea           bigint NOT NULL CHECK (amount_toea > 0),
    status                text NOT NULL DEFAULT 'ASSESSED' CHECK (status IN ('ASSESSED', 'APPROVED', 'PAID', 'REJECTED')),
    note                  text,
    payment_ref           text,
    assessed_at           timestamptz NOT NULL DEFAULT now(),
    assessed_by           uuid REFERENCES staff_users (id),
    approved_at           timestamptz,
    approved_by           uuid REFERENCES staff_users (id),
    paid_at               timestamptz,
    paid_by               uuid REFERENCES staff_users (id)
);
CREATE INDEX grower_bounties_status_idx ON grower_bounties (status, commodity);

-- ---------------------------------------------------------------- export clearance

CREATE SEQUENCE export_clearance_no_seq;

CREATE TABLE export_clearances (
    id                    uuid PRIMARY KEY,
    business_id           uuid NOT NULL REFERENCES businesses (id),
    licence_no            text,                 -- the export licence relied on, at application
    destination_country   text NOT NULL,
    ship_date             date NOT NULL,
    invoice_no            text NOT NULL,
    stored_status         text NOT NULL DEFAULT 'APPLIED' CHECK (stored_status IN ('APPLIED', 'ISSUED', 'CANCELLED')),
    export_levy_toea      bigint NOT NULL DEFAULT 0 CHECK (export_levy_toea >= 0),
    stabilization_levy_toea bigint NOT NULL DEFAULT 0 CHECK (stabilization_levy_toea >= 0),
    assessment            jsonb NOT NULL DEFAULT '{}',   -- rates and prices used, per line
    clearance_no          text UNIQUE,
    issued_at             timestamptz,
    issued_by             uuid REFERENCES staff_users (id),
    cancel_note           text,
    created_at            timestamptz NOT NULL DEFAULT now(),
    created_by            uuid REFERENCES staff_users (id)
);
CREATE INDEX export_clearances_business_idx ON export_clearances (business_id, created_at);

CREATE TABLE export_clearance_lines (
    clearance_id     uuid NOT NULL REFERENCES export_clearances (id) ON DELETE CASCADE,
    line_no          int NOT NULL,
    commodity        text NOT NULL REFERENCES commodities (code),
    grade            text,
    quantity_kg      double precision NOT NULL CHECK (quantity_kg > 0),
    fob_value_toea   bigint CHECK (fob_value_toea >= 0),
    lot_codes        text[] NOT NULL DEFAULT '{}',
    export_levy_toea bigint NOT NULL DEFAULT 0,
    stabilization_levy_toea bigint NOT NULL DEFAULT 0,
    PRIMARY KEY (clearance_id, line_no)
);

CREATE TABLE levy_payments (
    id            uuid PRIMARY KEY,
    clearance_id  uuid NOT NULL REFERENCES export_clearances (id),
    kind          text NOT NULL CHECK (kind IN ('EXPORT', 'STABILIZATION')),
    amount_toea   bigint NOT NULL CHECK (amount_toea > 0),
    receipt_no    text NOT NULL,
    paid_on       date NOT NULL,
    recorded_at   timestamptz NOT NULL DEFAULT now(),
    recorded_by   uuid REFERENCES staff_users (id),
    UNIQUE (clearance_id, kind)                   -- each levy is paid in full, once
);
