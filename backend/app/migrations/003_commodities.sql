-- Spice Board central database, schema 3: configurable regulated commodities.
--
-- The Spice Industry Act 1989 (as amended) names the spices the Board regulates. The list is
-- kept here as data, not as code, so the Board can add a spice, rename one or stop regulating
-- it without a new app release. Phones receive this table in every pull (see pull.py).
--
-- Codes are permanent: phones store them in their own database. Never change a code; add a new
-- row and set the old one inactive instead.

CREATE TABLE commodities (
    code        text PRIMARY KEY CHECK (code ~ '^[A-Z][A-Z0-9_]{1,31}$'),
    name        text NOT NULL,
    name_tpi    text,
    -- The Act's three groups, plus OTHER for anything not regulated.
    category    text NOT NULL CHECK (category IN ('POD_SEED', 'ROOT_BARK', 'FRUIT_BUD_LEAF', 'OTHER')),
    includes    text,                                   -- e.g. 'paprika, pimento, tabasco'
    regulated   boolean NOT NULL DEFAULT true,          -- licences, levies and the fund apply
    active      boolean NOT NULL DEFAULT true,          -- offered in phone and dashboard pickers
    -- Which grading the phone suggests: VANILLA (bean length, colour, splits) or GENERIC
    -- (moisture, foreign matter, defects against grade_rules).
    grading     text NOT NULL DEFAULT 'GENERIC' CHECK (grading IN ('VANILLA', 'GENERIC')),
    sort_order  int NOT NULL DEFAULT 100,
    updated_at  timestamptz NOT NULL DEFAULT now(),
    updated_by  uuid REFERENCES staff_users (id)
);

-- The eleven regulated categories. Codes already used by phones (VANILLA, CARDAMOM, NUTMEG,
-- CINNAMON, PEPPER, CHILLI, TURMERIC, GINGER, OTHER) keep their meaning.
INSERT INTO commodities (code, name, name_tpi, category, includes, regulated, grading, sort_order) VALUES
    ('VANILLA',  'Vanilla',              'Vanila',           'POD_SEED',       NULL,                         true,  'VANILLA', 10),
    ('CARDAMOM', 'Cardamom',             'Kadamom',          'POD_SEED',       NULL,                         true,  'GENERIC', 20),
    ('NUTMEG',   'Nutmeg and mace',      'Natmek na mes',    'POD_SEED',       'mace',                       true,  'GENERIC', 30),
    ('ANNATTO',  'Annatto',              'Anato',            'POD_SEED',       NULL,                         true,  'GENERIC', 40),
    ('GINGER',   'Ginger',               'Kawawar',          'ROOT_BARK',      NULL,                         true,  'GENERIC', 50),
    ('TURMERIC', 'Turmeric',             'Yelo kawawar',     'ROOT_BARK',      NULL,                         true,  'GENERIC', 60),
    ('CINNAMON', 'Cinnamon',             'Sinamon',          'ROOT_BARK',      NULL,                         true,  'GENERIC', 70),
    ('PEPPER',   'Black pepper',         'Blak pepa',        'FRUIT_BUD_LEAF', NULL,                         true,  'GENERIC', 80),
    ('CLOVES',   'Cloves',               'Klov',             'FRUIT_BUD_LEAF', NULL,                         true,  'GENERIC', 90),
    ('MINT',     'Mint',                 'Min',              'FRUIT_BUD_LEAF', NULL,                         true,  'GENERIC', 100),
    ('CHILLI',   'Chillies',             'Lombo',            'FRUIT_BUD_LEAF', 'paprika, pimento, tabasco',  true,  'GENERIC', 110),
    ('OTHER',    'Other',                'Narapela',         'OTHER',          NULL,                         false, 'GENERIC', 999);

-- Grade limits for the GENERIC grading. A lot gets the best grade whose every limit it meets;
-- a lot that meets none is D unless mould or a hard limit makes it a reject (on the phone).
-- PLACEHOLDERS modelled on common export practice (ISO and ASTA ranges), NOT the Board's
-- standard: replace them in the dashboard once the Board confirms its grading standard.
CREATE TABLE grade_rules (
    commodity               text NOT NULL REFERENCES commodities (code),
    grade                   text NOT NULL CHECK (grade IN ('A', 'B', 'C')),
    max_moisture_pct        double precision CHECK (max_moisture_pct BETWEEN 0 AND 100),
    max_foreign_matter_pct  double precision CHECK (max_foreign_matter_pct BETWEEN 0 AND 100),
    max_defects_pct         double precision CHECK (max_defects_pct BETWEEN 0 AND 100),
    updated_at              timestamptz NOT NULL DEFAULT now(),
    updated_by              uuid REFERENCES staff_users (id),
    PRIMARY KEY (commodity, grade)
);

INSERT INTO grade_rules (commodity, grade, max_moisture_pct, max_foreign_matter_pct, max_defects_pct)
SELECT c.code, g.grade, g.moist + c.moist_adj, g.fm, g.defects
FROM (VALUES ('CARDAMOM', 1.0), ('NUTMEG', 0.0), ('ANNATTO', 0.0), ('GINGER', 1.0), ('TURMERIC', 0.0),
             ('CINNAMON', 2.0), ('PEPPER', 1.0), ('CLOVES', 1.0), ('MINT', 1.0), ('CHILLI', 1.0))
     AS c (code, moist_adj),
     (VALUES ('A', 11.0, 0.5, 2.0), ('B', 12.0, 1.0, 5.0), ('C', 13.0, 2.0, 10.0)) AS g (grade, moist, fm, defects);

-- Generic grading needs two measurements the vanilla form did not take.
ALTER TABLE inspection_lots ADD COLUMN foreign_matter_pct double precision;
ALTER TABLE inspection_lots ADD COLUMN defects_pct double precision;
