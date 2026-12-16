-- Spice Board central database, schema 4: configurable licence types and inspector site audits.
--
--   * licence types are data (name, what each permits, term, default fee), so the Board can
--     follow the 2025-2026 reforms without a code change
--   * site audits: Spice Inspectors' checks of production/drying, handling/grading, packing,
--     storage and transport, recorded on phones (a field table, same rules as the others)
--   * two more dashboard roles: INSPECTOR (chief inspector: reviews audits and cases) and
--     OPERATOR (a licensed buyer's or processor's own login, like EXPORTER)

-- ---------------------------------------------------------------- licence types

CREATE TABLE licence_types (
    code        text PRIMARY KEY CHECK (code ~ '^[A-Z][A-Z0-9_]{1,31}$'),
    name        text NOT NULL,
    name_tpi    text,
    -- What a licence of this type lets its holder do with regulated spices.
    permits     text[] NOT NULL CHECK (permits <@ ARRAY['TRADE', 'PROCESS', 'EXPORT']::text[] AND cardinality(permits) > 0),
    term_months int NOT NULL DEFAULT 12 CHECK (term_months BETWEEN 1 AND 120),
    -- Default fee offered when a licence is approved; NULL until the Board confirms its schedule.
    fee_toea    bigint CHECK (fee_toea >= 0),
    active      boolean NOT NULL DEFAULT true,
    sort_order  int NOT NULL DEFAULT 100,
    updated_at  timestamptz NOT NULL DEFAULT now(),
    updated_by  uuid REFERENCES staff_users (id)
);

INSERT INTO licence_types (code, name, name_tpi, permits, sort_order) VALUES
    ('BUYER',     'Buyer',     'Baia',          ARRAY['TRADE'],             10),
    ('PROCESSOR', 'Processor', 'Wokim spais',   ARRAY['PROCESS', 'TRADE'],  20),
    ('EXPORTER',  'Exporter',  'Salim ovasis',  ARRAY['EXPORT', 'TRADE'],   30);

ALTER TABLE licences DROP CONSTRAINT licences_licence_type_check;
ALTER TABLE licences ADD CONSTRAINT licences_licence_type_fkey
    FOREIGN KEY (licence_type) REFERENCES licence_types (code);

-- ---------------------------------------------------------------- roles

ALTER TABLE staff_users DROP CONSTRAINT staff_users_role_check;
ALTER TABLE staff_users ADD CONSTRAINT staff_users_role_check
    CHECK (role IN ('ADMIN', 'REGISTRY', 'INSPECTOR', 'VIEWER', 'EXPORTER', 'OPERATOR'));
ALTER TABLE staff_users DROP CONSTRAINT staff_users_exporter_business;
ALTER TABLE staff_users ADD CONSTRAINT staff_users_business_account
    CHECK ((role IN ('EXPORTER', 'OPERATOR')) = (business_id IS NOT NULL));

-- ---------------------------------------------------------------- site audits

-- Field record made on a phone. A NON_COMPLIANT audit also creates a compliance case on the
-- phone (case_id), so the finding reaches the enforcement queue even if nobody reads audits.
CREATE TABLE site_audits (
    id                 text PRIMARY KEY,
    audit_date         timestamptz NOT NULL,
    business_name      text NOT NULL,
    licence_no         text,
    stage              text NOT NULL,    -- PRODUCTION_DRYING, HANDLING_GRADING, PACKING, STORAGE, TRANSPORT
    commodity          text,
    failed_checks      text[] NOT NULL DEFAULT '{}',   -- AuditCheck codes (plain strings, like topics)
    outcome            text NOT NULL,    -- COMPLIANT, MINOR_ISSUES, NON_COMPLIANT
    findings           text,
    corrective_action  text,
    follow_up_date     timestamptz,
    lot_codes          text[] NOT NULL DEFAULT '{}',
    case_id            text,
    photos             text[] NOT NULL DEFAULT '{}',
    location_name      text,
    latitude           double precision,
    longitude          double precision,
    gps_accuracy_m     real,
    created_by         text NOT NULL,
    device_id          text NOT NULL,
    created_at         timestamptz NOT NULL,
    updated_at         timestamptz NOT NULL,
    updated_by         text NOT NULL,
    version            int NOT NULL,
    deleted            boolean NOT NULL DEFAULT false,
    received_at        timestamptz NOT NULL DEFAULT now(),
    received_from      text NOT NULL,
    server_xid         xid8 NOT NULL DEFAULT pg_current_xact_id(),
    geom geometry (Point, 4326) GENERATED ALWAYS AS (
        CASE WHEN latitude IS NOT NULL AND longitude IS NOT NULL
             THEN ST_SetSRID(ST_MakePoint(longitude, latitude), 4326) END) STORED
);
CREATE INDEX site_audits_date_idx ON site_audits (audit_date);
CREATE INDEX site_audits_licence_idx ON site_audits (upper(licence_no));
