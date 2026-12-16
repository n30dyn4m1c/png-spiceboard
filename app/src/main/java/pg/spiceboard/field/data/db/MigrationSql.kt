package pg.spiceboard.field.data.db

/**
 * The SQL of every schema migration, kept apart from Room so a plain JVM test
 * (MigrationSqlTest) can replay it on SQLite and compare the result with the schema Room
 * exports to app/schemas. Each CREATE statement must match Room's own for the entity: same
 * columns, types, NOT NULL and indexes. Never edit a step once released; add the next one.
 */
object MigrationSql {
    const val LATEST = 3

    /** Version 1 -> 2: Phase 3 tables (compliance cases, licence register copy, uploaded photos),
     *  reference data from the Board, and generic grading columns on inspections. */
    val V1_TO_V2: List<String> = listOf(
        "CREATE TABLE IF NOT EXISTS `compliance_cases` (`id` TEXT NOT NULL, `case_date` INTEGER NOT NULL, " +
            "`case_type` TEXT NOT NULL, `business_name` TEXT, `licence_no` TEXT, `people_involved` TEXT, " +
            "`commodity` TEXT, `quantity_kg` REAL, `description` TEXT NOT NULL, `action_taken` TEXT, " +
            "`photos` TEXT NOT NULL, `location_name` TEXT, `latitude` REAL, `longitude` REAL, `gps_accuracy_m` REAL, " +
            META_COLUMNS + ", PRIMARY KEY(`id`))",
        "CREATE INDEX IF NOT EXISTS `index_compliance_cases_sync_status` ON `compliance_cases` (`sync_status`)",
        "CREATE INDEX IF NOT EXISTS `index_compliance_cases_case_date` ON `compliance_cases` (`case_date`)",
        "CREATE TABLE IF NOT EXISTS `register_licences` (`licence_key` TEXT NOT NULL, `licence_no` TEXT NOT NULL, " +
            "`licence_type` TEXT NOT NULL, `status` TEXT NOT NULL, `commodities` TEXT NOT NULL, `issued_on` TEXT, " +
            "`expires_on` TEXT, `business_name` TEXT NOT NULL, `province` TEXT, `district` TEXT, PRIMARY KEY(`licence_key`))",
        "CREATE INDEX IF NOT EXISTS `index_register_licences_business_name` ON `register_licences` (`business_name`)",
        "CREATE TABLE IF NOT EXISTS `uploaded_photos` (`name` TEXT NOT NULL, `uploaded_at` INTEGER NOT NULL, PRIMARY KEY(`name`))",
        "CREATE TABLE IF NOT EXISTS `reference_data` (`kind` TEXT NOT NULL, `etag` TEXT NOT NULL, `body` TEXT NOT NULL, " +
            "`updated_at` INTEGER NOT NULL, PRIMARY KEY(`kind`))",
        "ALTER TABLE `inspection_lots` ADD COLUMN `foreign_matter_pct` REAL",
        "ALTER TABLE `inspection_lots` ADD COLUMN `defects_pct` REAL",
    )

    /** Version 2 -> 3: Spice Inspectors' site audits (statutory alignment, licensing slice). */
    val V2_TO_V3: List<String> = listOf(
        "CREATE TABLE IF NOT EXISTS `site_audits` (`id` TEXT NOT NULL, `audit_date` INTEGER NOT NULL, " +
            "`business_name` TEXT NOT NULL, `licence_no` TEXT, `stage` TEXT NOT NULL, `commodity` TEXT, " +
            "`failed_checks` TEXT NOT NULL, `outcome` TEXT NOT NULL, `findings` TEXT, `corrective_action` TEXT, " +
            "`follow_up_date` INTEGER, `lot_codes` TEXT NOT NULL, `case_id` TEXT, `photos` TEXT NOT NULL, " +
            "`location_name` TEXT, `latitude` REAL, `longitude` REAL, `gps_accuracy_m` REAL, " +
            META_COLUMNS + ", PRIMARY KEY(`id`))",
        "CREATE INDEX IF NOT EXISTS `index_site_audits_sync_status` ON `site_audits` (`sync_status`)",
        "CREATE INDEX IF NOT EXISTS `index_site_audits_audit_date` ON `site_audits` (`audit_date`)",
    )

    /** Steps by starting version: STEPS[1] takes a version 1 database to version 2. */
    val STEPS: Map<Int, List<String>> = mapOf(1 to V1_TO_V2, 2 to V2_TO_V3)

    /** RecordMeta's columns, as Room declares them for every field table. */
    private const val META_COLUMNS =
        "`created_by` TEXT NOT NULL, `device_id` TEXT NOT NULL, `created_at` INTEGER NOT NULL, " +
            "`updated_at` INTEGER NOT NULL, `updated_by` TEXT NOT NULL, `sync_status` TEXT NOT NULL, " +
            "`version` INTEGER NOT NULL, `synced_at` INTEGER, `deleted` INTEGER NOT NULL"
}
