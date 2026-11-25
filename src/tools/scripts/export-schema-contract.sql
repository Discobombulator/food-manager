\set
ON_ERROR_STOP on
-- Run only against a fresh database migrated from reviewed source migrations.
-- Exporting a drifted production schema would incorrectly approve that drift.
SELECT jsonb_pretty(jsonb_object_agg(table_name, columns))
FROM (SELECT c.relname                                   AS table_name,
             jsonb_object_agg(a.attname, jsonb_build_object(
                     'type', format_type(a.atttypid, a.atttypmod),
                     'required', a.attnotnull,
                     'generated', a.attgenerated::text)) AS columns
      FROM pg_class c
               JOIN pg_namespace n ON n.oid = c.relnamespace
               JOIN pg_attribute a ON a.attrelid = c.oid
      WHERE n.nspname = current_schema()
        AND c.relkind = 'r'
        AND c.relname NOT IN ('flyway_schema_history', 'databasechangelog', 'databasechangeloglock')
        AND a.attnum > 0
        AND NOT a.attisdropped
      GROUP BY c.relname) contract;
