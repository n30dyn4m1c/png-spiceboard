-- Spice Board central database, schema 1.
--
-- Field tables mirror the phone's Room tables one-to-one, so a record can be traced from
-- the phone to the dashboard without renaming. Differences from the phone:
--   * times are timestamptz (the phone sends epoch milliseconds, UTC)
--   * every point gets a PostGIS geometry, generated from latitude/longitude
--   * plots also get a boundary polygon when 3 or more corners were walked
--   * received_at / received_from record when and from which phone the copy arrived
-- There are no FOREIGN KEY constraints between field tables, for the same reason as on the
-- phone: records from different phones arrive in any order.

CREATE EXTENSION IF NOT EXISTS postgis;

-- ---------------------------------------------------------------- people and devices

CREATE TABLE staff_users (
    id            uuid PRIMARY KEY,
    email         text NOT NULL UNIQUE,
    display_name  text NOT NULL,
    password_hash text NOT NULL,
    role          text NOT NULL CHECK (role IN ('ADMIN', 'VIEWER')),
    active        boolean NOT NULL DEFAULT true,
    created_at    timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE staff_sessions (
    token_hash  text PRIMARY KEY,
    user_id     uuid NOT NULL REFERENCES staff_users (id) ON DELETE CASCADE,
    created_at  timestamptz NOT NULL DEFAULT now(),
    expires_at  timestamptz NOT NULL
);

-- A phone is enrolled once with a single-use code from the dashboard, and from then on
-- uploads with its own long random token. Revoking a lost phone stops its uploads.
CREATE TABLE devices (
    id            text PRIMARY KEY,           -- the phone's random install ID
    label         text NOT NULL,
    token_hash    text NOT NULL UNIQUE,
    enrolled_at   timestamptz NOT NULL DEFAULT now(),
    enrolled_by   uuid REFERENCES staff_users (id),
    last_seen_at  timestamptz,
    revoked_at    timestamptz
);

CREATE TABLE enrollment_codes (
    code_hash   text PRIMARY KEY,
    label       text NOT NULL,
    created_by  uuid REFERENCES staff_users (id),
    created_at  timestamptz NOT NULL DEFAULT now(),
    expires_at  timestamptz NOT NULL,
    used_at     timestamptz,
    device_id   text REFERENCES devices (id)
);

-- Officers are created on the phones (offline PIN login). The phone sends their name and
-- role with each upload so the dashboard can say who collected what. PINs never leave it.
CREATE TABLE officers (
    id            text PRIMARY KEY,
    display_name  text NOT NULL,
    role          text NOT NULL,
    active        boolean NOT NULL,
    device_id     text NOT NULL,
    updated_at    timestamptz NOT NULL DEFAULT now()
);

-- ---------------------------------------------------------------- field records

CREATE TABLE farmers (
    id            text PRIMARY KEY,
    full_name     text NOT NULL,
    gender        text NOT NULL,
    birth_year    int,
    age_band      text,
    phone         text,
    province      text NOT NULL,
    district      text NOT NULL,
    llg           text NOT NULL,
    village       text NOT NULL,
    group_name    text,
    photo         text,
    consent_given boolean NOT NULL,
    consent_at    timestamptz,
    notes         text,
    created_by    text NOT NULL,
    device_id     text NOT NULL,
    created_at    timestamptz NOT NULL,
    updated_at    timestamptz NOT NULL,
    updated_by    text NOT NULL,
    version       int NOT NULL,
    deleted       boolean NOT NULL DEFAULT false,
    received_at   timestamptz NOT NULL DEFAULT now(),
    received_from text NOT NULL
);
CREATE INDEX farmers_area_idx ON farmers (province, district);

CREATE TABLE plots (
    id             text PRIMARY KEY,
    farmer_id      text NOT NULL,
    name           text NOT NULL,
    commodity      text NOT NULL,
    variety        text,
    area_ha        double precision,
    area_source    text,
    vine_count     int,
    planting_year  int,
    latitude       double precision,
    longitude      double precision,
    gps_accuracy_m real,
    boundary       jsonb NOT NULL DEFAULT '[]',
    boundary_geom  geometry (Polygon, 4326),
    notes          text,
    created_by     text NOT NULL,
    device_id      text NOT NULL,
    created_at     timestamptz NOT NULL,
    updated_at     timestamptz NOT NULL,
    updated_by     text NOT NULL,
    version        int NOT NULL,
    deleted        boolean NOT NULL DEFAULT false,
    received_at    timestamptz NOT NULL DEFAULT now(),
    received_from  text NOT NULL,
    geom geometry (Point, 4326) GENERATED ALWAYS AS (
        CASE WHEN latitude IS NOT NULL AND longitude IS NOT NULL
             THEN ST_SetSRID(ST_MakePoint(longitude, latitude), 4326) END) STORED
);
CREATE INDEX plots_farmer_idx ON plots (farmer_id);
CREATE INDEX plots_geom_idx ON plots USING gist (geom);

CREATE TABLE visits (
    id               text PRIMARY KEY,
    farmer_id        text,
    plot_id          text,
    visit_type       text NOT NULL,
    visit_date       timestamptz NOT NULL,
    topics           text[] NOT NULL DEFAULT '{}',
    advice           text,
    pests_observed   text,
    group_name       text,
    attendees_total  int,
    attendees_female int,
    photos           text[] NOT NULL DEFAULT '{}',
    latitude         double precision,
    longitude        double precision,
    gps_accuracy_m   real,
    notes            text,
    created_by       text NOT NULL,
    device_id        text NOT NULL,
    created_at       timestamptz NOT NULL,
    updated_at       timestamptz NOT NULL,
    updated_by       text NOT NULL,
    version          int NOT NULL,
    deleted          boolean NOT NULL DEFAULT false,
    received_at      timestamptz NOT NULL DEFAULT now(),
    received_from    text NOT NULL,
    geom geometry (Point, 4326) GENERATED ALWAYS AS (
        CASE WHEN latitude IS NOT NULL AND longitude IS NOT NULL
             THEN ST_SetSRID(ST_MakePoint(longitude, latitude), 4326) END) STORED
);
CREATE INDEX visits_date_idx ON visits (visit_date);

CREATE TABLE harvests (
    id            text PRIMARY KEY,
    farmer_id     text NOT NULL,
    plot_id       text,
    harvest_date  timestamptz NOT NULL,
    commodity     text NOT NULL,
    form          text NOT NULL,
    quantity_kg   double precision NOT NULL,
    notes         text,
    created_by    text NOT NULL,
    device_id     text NOT NULL,
    created_at    timestamptz NOT NULL,
    updated_at    timestamptz NOT NULL,
    updated_by    text NOT NULL,
    version       int NOT NULL,
    deleted       boolean NOT NULL DEFAULT false,
    received_at   timestamptz NOT NULL DEFAULT now(),
    received_from text NOT NULL
);
CREATE INDEX harvests_date_idx ON harvests (harvest_date);

CREATE TABLE purchases (
    id                text PRIMARY KEY,
    seller_type       text NOT NULL,
    farmer_id         text,
    seller_name       text NOT NULL,
    buyer_name        text NOT NULL,
    buyer_licence_no  text,
    purchase_date     timestamptz NOT NULL,
    commodity         text NOT NULL,
    form              text NOT NULL,
    grade             text,
    quantity_kg       double precision NOT NULL,
    price_per_kg_toea bigint NOT NULL,
    total_toea        bigint NOT NULL,
    location_name     text,
    latitude          double precision,
    longitude         double precision,
    gps_accuracy_m    real,
    receipt_photo     text,
    notes             text,
    created_by        text NOT NULL,
    device_id         text NOT NULL,
    created_at        timestamptz NOT NULL,
    updated_at        timestamptz NOT NULL,
    updated_by        text NOT NULL,
    version           int NOT NULL,
    deleted           boolean NOT NULL DEFAULT false,
    received_at       timestamptz NOT NULL DEFAULT now(),
    received_from     text NOT NULL,
    geom geometry (Point, 4326) GENERATED ALWAYS AS (
        CASE WHEN latitude IS NOT NULL AND longitude IS NOT NULL
             THEN ST_SetSRID(ST_MakePoint(longitude, latitude), 4326) END) STORED
);
CREATE INDEX purchases_date_idx ON purchases (purchase_date);
CREATE INDEX purchases_commodity_idx ON purchases (commodity, form);

CREATE TABLE inspection_lots (
    id               text PRIMARY KEY,
    lot_code         text NOT NULL UNIQUE,
    farmer_id        text,
    purchase_id      text,
    seller_name      text,
    inspection_date  timestamptz NOT NULL,
    commodity        text NOT NULL,
    form             text NOT NULL,
    weight_kg        double precision,
    bean_length_cm   double precision,
    colour           text,
    moisture_pct     double precision,
    split_pct        double precision,
    mould_present    boolean NOT NULL,
    suggested_grade  text,
    grade            text NOT NULL,
    photos           text[] NOT NULL DEFAULT '{}',
    latitude         double precision,
    longitude        double precision,
    gps_accuracy_m   real,
    notes            text,
    created_by       text NOT NULL,
    device_id        text NOT NULL,
    created_at       timestamptz NOT NULL,
    updated_at       timestamptz NOT NULL,
    updated_by       text NOT NULL,
    version          int NOT NULL,
    deleted          boolean NOT NULL DEFAULT false,
    received_at      timestamptz NOT NULL DEFAULT now(),
    received_from    text NOT NULL,
    geom geometry (Point, 4326) GENERATED ALWAYS AS (
        CASE WHEN latitude IS NOT NULL AND longitude IS NOT NULL
             THEN ST_SetSRID(ST_MakePoint(longitude, latitude), 4326) END) STORED
);
CREATE INDEX inspections_date_idx ON inspection_lots (inspection_date);

-- ---------------------------------------------------------------- sync conflicts

-- When an upload cannot be applied (an older or competing version, or invalid data), the
-- server keeps its own copy and parks the incoming one here for a person to review.
CREATE TABLE sync_conflicts (
    id               bigserial PRIMARY KEY,
    table_name       text NOT NULL,
    record_id        text NOT NULL,
    kind             text NOT NULL CHECK (kind IN ('STALE_VERSION', 'COMPETING_EDIT', 'INVALID')),
    detail           text NOT NULL,
    incoming_version int,
    stored_version   int,
    incoming         jsonb NOT NULL,
    device_id        text NOT NULL,
    received_at      timestamptz NOT NULL DEFAULT now(),
    resolved_at      timestamptz,
    resolved_by      uuid REFERENCES staff_users (id),
    resolution       text CHECK (resolution IN ('KEPT_SERVER', 'APPLIED_INCOMING'))
);
CREATE INDEX sync_conflicts_open_idx ON sync_conflicts (received_at) WHERE resolved_at IS NULL;
