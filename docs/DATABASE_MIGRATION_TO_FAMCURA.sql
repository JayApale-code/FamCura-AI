-- =============================================================================
-- FamCura AI — Safe, Non-Destructive Database Migration (carevault_db -> famcura_db)
-- =============================================================================
-- IMPORTANT:
--   * This script does NOT drop, truncate, or modify `carevault_db`.
--   * Do NOT switch DB_URL to `famcura_db` until Step 4 confirms matching row counts.
--   * Always keep a backup file until you have verified the running application.
-- =============================================================================

-- STEP 1: Create the new target database (utf8mb4 preserves names & international text)
CREATE DATABASE IF NOT EXISTS famcura_db
  CHARACTER SET utf8mb4
  COLLATE utf8mb4_unicode_ci;

-- STEP 2 (Run in PowerShell — recommended because mysqldump preserves all FKs,
--         indexes, constraints, triggers, and AUTO_INCREMENT sequences):
--
--   1. Back up and dump the existing database:
--      mysqldump -u root -p --single-transaction --routines --triggers carevault_db > carevault_db_backup.sql
--
--   2. Import into the newly created `famcura_db`:
--      Get-Content carevault_db_backup.sql | mysql -u root -p famcura_db
--
--   (Or via cmd.exe:)
--      mysql -u root -p famcura_db < carevault_db_backup.sql

-- STEP 3: Verify table list and row counts match exactly between both databases
SELECT 'users' AS table_name,
       (SELECT COUNT(*) FROM carevault_db.users) AS carevault_count,
       (SELECT COUNT(*) FROM famcura_db.users) AS famcura_count
UNION ALL
SELECT 'refresh_tokens',
       (SELECT COUNT(*) FROM carevault_db.refresh_tokens),
       (SELECT COUNT(*) FROM famcura_db.refresh_tokens)
UNION ALL
SELECT 'family_members',
       (SELECT COUNT(*) FROM carevault_db.family_members),
       (SELECT COUNT(*) FROM famcura_db.family_members)
UNION ALL
SELECT 'user_settings',
       (SELECT COUNT(*) FROM carevault_db.user_settings),
       (SELECT COUNT(*) FROM famcura_db.user_settings);

-- STEP 4: Switch your local config / OS environment variable
--   Update DB_URL in `application-local.properties` (or OS env var):
--     DB_URL=jdbc:mysql://localhost:3306/famcura_db
--
--   Restart the backend and verify:
--     1. GET http://localhost:8080/api/v1/health
--     2. Sign in with an existing account
--     3. Confirm existing family members and user settings appear normally
--
-- STEP 5 (Optional, manual only — after full verification):
--   Keep `carevault_db` as a read-only backup for a safe rollback window.
--   Only drop `carevault_db` manually if and when you are 100% sure you no longer need it.
