-- Spice Board central database, schema 2 (Phase 3).
--
--   * photos uploaded from phones, in resumable chunks
--   * pulling farmers, plots and the licence register down to phones, by area
--   * buyer / exporter register with licences (plan module 6)
--   * monthly export returns with documents and exporter accounts (plan module 7)
--   * compliance cases reported from the field (plan module 8)
--   * an audit log of every change Board staff make in the dashboard

-- ---------------------------------------------------------------- pull cursors
--
-- Every field row records the transaction that last wrote it. A phone pulls rows in
-- (server_xid, id) order and keeps the last pair as its cursor. Only rows written by
-- transactions older than every transaction still running are handed out (see pull.py),
-- so a slow upload that commits late can never be skipped.

ALTER TABLE farmers         ADD COLUMN server_xid xid8 NOT NULL DEFAULT pg_current_xact_id();
ALTER TABLE plots           ADD COLUMN server_xid xid8 NOT NULL DEFAULT pg_current_xact_id();
ALTER TABLE visits          ADD COLUMN server_xid xid8 NOT NULL DEFAULT pg_current_xact_id();
ALTER TABLE harvests        ADD COLUMN server_xid xid8 NOT NULL DEFAULT pg_current_xact_id();
ALTER TABLE purchases       ADD COLUMN server_xid xid8 NOT NULL DEFAULT pg_current_xact_id();
ALTER TABLE inspection_lots ADD COLUMN server_xid xid8 NOT NULL DEFAULT pg_current_xact_id();
CREATE INDEX farmers_pull_idx ON farmers (server_xid, id);
CREATE INDEX plots_pull_idx ON plots (server_xid, id);

-- Which provinces/districts a phone receives farmers and plots for. Empty = none.
-- [{"province": "East Sepik", "district": "Wewak"}, {"province": "West Sepik", "district": null}]
-- areas_rev changes with every edit so phones start their pull again from the beginning.
ALTER TABLE devices ADD COLUMN areas jsonb NOT NULL DEFAULT '[]';
ALTER TABLE devices ADD COLUMN areas_rev int NOT NULL DEFAULT 0;
ALTER TABLE devices ADD COLUMN last_pull_at timestamptz;

-- ---------------------------------------------------------------- photos

CREATE TABLE photos (
    name            text PRIMARY KEY,          -- the phone's file name, <uuid>.jpg
    device_id       text NOT NULL,
    size_bytes      int NOT NULL CHECK (size_bytes > 0),
    sha256          text NOT NULL,
    received_bytes  int NOT NULL DEFAULT 0,
    complete        boolean NOT NULL DEFAULT false,
    started_at      timestamptz NOT NULL DEFAULT now(),
    completed_at    timestamptz
);

-- ---------------------------------------------------------------- staff roles

-- REGISTRY: Board staff who keep the register and review returns, without phone/staff admin.
-- EXPORTER: a licensed exporter's own login; sees and submits only its business's returns.
ALTER TABLE staff_users DROP CONSTRAINT staff_users_role_check;
ALTER TABLE staff_users ADD CONSTRAINT staff_users_role_check
    CHECK (role IN ('ADMIN', 'REGISTRY', 'VIEWER', 'EXPORTER'));

-- ---------------------------------------------------------------- register

CREATE TABLE businesses (
    id            uuid PRIMARY KEY,
    name          text NOT NULL,
    kinds         text[] NOT NULL DEFAULT '{}',   -- BUYER, PROCESSOR, EXPORTER
    ipa_no        text,                            -- Investment Promotion Authority registration
    tin           text,                            -- IRC tax number
    contact_name  text,
    phone         text,
    email         text,
    province      text,
    district      text,
    address       text,
    notes         text,
    active        boolean NOT NULL DEFAULT true,
    created_at    timestamptz NOT NULL DEFAULT now(),
    created_by    uuid REFERENCES staff_users (id),
    updated_at    timestamptz NOT NULL DEFAULT now(),
    updated_by    uuid REFERENCES staff_users (id)
);
CREATE UNIQUE INDEX businesses_name_idx ON businesses (lower(name));

ALTER TABLE staff_users ADD COLUMN business_id uuid REFERENCES businesses (id);
ALTER TABLE staff_users ADD CONSTRAINT staff_users_exporter_business
    CHECK ((role = 'EXPORTER') = (business_id IS NOT NULL));

CREATE TABLE licences (
    id            uuid PRIMARY KEY,
    business_id   uuid NOT NULL REFERENCES businesses (id),
    licence_type  text NOT NULL CHECK (licence_type IN ('BUYER', 'PROCESSOR', 'EXPORTER')),
    licence_no    text,                            -- set when issued
    commodities   text[] NOT NULL DEFAULT '{}',    -- empty = all spices
    status        text NOT NULL CHECK (status IN ('APPLIED', 'ACTIVE', 'SUSPENDED', 'REVOKED', 'REJECTED')),
    applied_on    date,
    issued_on     date,
    expires_on    date,
    fee_toea      bigint CHECK (fee_toea >= 0),    -- what was charged; the Board sets fees
    fee_paid_on   date,
    receipt_no    text,
    renews_id     uuid REFERENCES licences (id),
    status_note   text,
    notes         text,
    created_at    timestamptz NOT NULL DEFAULT now(),
    created_by    uuid REFERENCES staff_users (id),
    updated_at    timestamptz NOT NULL DEFAULT now(),
    updated_by    uuid REFERENCES staff_users (id),
    CHECK (status = 'APPLIED' OR status = 'REJECTED' OR
           (licence_no IS NOT NULL AND issued_on IS NOT NULL AND expires_on IS NOT NULL)),
    CHECK (expires_on IS NULL OR issued_on IS NULL OR expires_on >= issued_on)
);
CREATE UNIQUE INDEX licences_no_idx ON licences (upper(licence_no)) WHERE licence_no IS NOT NULL;
CREATE INDEX licences_business_idx ON licences (business_id);
CREATE INDEX licences_expiry_idx ON licences (expires_on) WHERE status = 'ACTIVE';

-- ---------------------------------------------------------------- export returns

CREATE TABLE export_returns (
    id            uuid PRIMARY KEY,
    business_id   uuid NOT NULL REFERENCES businesses (id),
    period        date NOT NULL CHECK (extract(day FROM period) = 1),   -- first day of the month
    status        text NOT NULL DEFAULT 'DRAFT' CHECK (status IN ('DRAFT', 'SUBMITTED', 'ACCEPTED', 'QUERIED')),
    nil_return    boolean NOT NULL DEFAULT false,
    submitted_at  timestamptz,
    submitted_by  uuid REFERENCES staff_users (id),
    reviewed_at   timestamptz,
    reviewed_by   uuid REFERENCES staff_users (id),
    review_note   text,
    created_at    timestamptz NOT NULL DEFAULT now(),
    created_by    uuid REFERENCES staff_users (id),
    updated_at    timestamptz NOT NULL DEFAULT now(),
    UNIQUE (business_id, period)
);
CREATE INDEX export_returns_period_idx ON export_returns (period);

-- One row per shipment, mirroring the monthly return the Board already asks for.
CREATE TABLE export_consignments (
    id                  uuid PRIMARY KEY,
    return_id           uuid NOT NULL REFERENCES export_returns (id) ON DELETE CASCADE,
    line_no             int NOT NULL,           -- order as entered
    ship_date           date NOT NULL,
    commodity           text NOT NULL,
    form                text NOT NULL,
    grade               text,
    quantity_kg         double precision NOT NULL CHECK (quantity_kg > 0),
    fob_value_toea      bigint CHECK (fob_value_toea >= 0),
    destination_country text NOT NULL,
    invoice_no          text NOT NULL,
    phyto_cert_no       text,
    transport_doc_no    text,     -- airway bill or bill of lading
    origin_cert_no      text,
    lot_codes           text[] NOT NULL DEFAULT '{}',   -- inspection lots shipped
    notes               text
);
CREATE INDEX export_consignments_return_idx ON export_consignments (return_id);
CREATE INDEX export_consignments_lots_idx ON export_consignments USING gin (lot_codes);

CREATE TABLE return_documents (
    id            uuid PRIMARY KEY,
    return_id     uuid NOT NULL REFERENCES export_returns (id) ON DELETE CASCADE,
    kind          text NOT NULL CHECK (kind IN ('INVOICE', 'PHYTO', 'TRANSPORT', 'ORIGIN', 'OTHER')),
    filename      text NOT NULL,
    content_type  text NOT NULL,
    size_bytes    int NOT NULL,
    sha256        text NOT NULL,
    stored_name   text NOT NULL UNIQUE,
    uploaded_at   timestamptz NOT NULL DEFAULT now(),
    uploaded_by   uuid REFERENCES staff_users (id)
);

-- ---------------------------------------------------------------- compliance cases

-- Field record, same rules as the Phase 1 tables (made on a phone, versioned, synced).
CREATE TABLE compliance_cases (
    id              text PRIMARY KEY,
    case_date       timestamptz NOT NULL,
    case_type       text NOT NULL,
    business_name   text,
    licence_no      text,
    people_involved text,
    commodity       text,
    quantity_kg     double precision,
    description     text NOT NULL,
    action_taken    text,
    photos          text[] NOT NULL DEFAULT '{}',
    location_name   text,
    latitude        double precision,
    longitude       double precision,
    gps_accuracy_m  real,
    created_by      text NOT NULL,
    device_id       text NOT NULL,
    created_at      timestamptz NOT NULL,
    updated_at      timestamptz NOT NULL,
    updated_by      text NOT NULL,
    version         int NOT NULL,
    deleted         boolean NOT NULL DEFAULT false,
    received_at     timestamptz NOT NULL DEFAULT now(),
    received_from   text NOT NULL,
    server_xid      xid8 NOT NULL DEFAULT pg_current_xact_id(),
    geom geometry (Point, 4326) GENERATED ALWAYS AS (
        CASE WHEN latitude IS NOT NULL AND longitude IS NOT NULL
             THEN ST_SetSRID(ST_MakePoint(longitude, latitude), 4326) END) STORED
);
CREATE INDEX compliance_cases_date_idx ON compliance_cases (case_date);

-- The Board's follow-up lives in its own table, so a phone re-uploading the report never
-- overwrites what the office decided.
CREATE TABLE case_reviews (
    case_id     text PRIMARY KEY,
    status      text NOT NULL CHECK (status IN ('OPEN', 'INVESTIGATING', 'ACTION_TAKEN', 'CLOSED')),
    assigned_to text,
    note        text,
    updated_at  timestamptz NOT NULL DEFAULT now(),
    updated_by  uuid REFERENCES staff_users (id)
);

-- ---------------------------------------------------------------- audit log

CREATE TABLE audit_log (
    id         bigserial PRIMARY KEY,
    at         timestamptz NOT NULL DEFAULT now(),
    staff_id   uuid REFERENCES staff_users (id),
    action     text NOT NULL,
    entity     text NOT NULL,
    entity_id  text NOT NULL,
    detail     jsonb NOT NULL DEFAULT '{}'
);
CREATE INDEX audit_log_entity_idx ON audit_log (entity, entity_id);
