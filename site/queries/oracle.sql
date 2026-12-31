-- ERMaster2: the CREATE statements of the current Oracle schema, for https://retsb.github.io/ermaster2/#sql (it only reads)
WITH here AS (
    SELECT SYS_CONTEXT('USERENV', 'CURRENT_SCHEMA') AS owner FROM dual
), object (part, name, sql) AS (
    SELECT 0, s.sequence_name, DBMS_METADATA.GET_DDL('SEQUENCE', s.sequence_name, s.sequence_owner)
    FROM all_sequences s JOIN here ON here.owner = s.sequence_owner WHERE s.sequence_name NOT LIKE 'ISEQ$$%'
    UNION ALL
    -- a key with an index of its own comes as three statements, without anything between them
    SELECT 1, t.table_name, REGEXP_REPLACE(DBMS_METADATA.GET_DDL('TABLE', t.table_name, t.owner), CHR(10) || ' *(CREATE (UNIQUE |BITMAP )?INDEX |ALTER TABLE )', CHR(10) || ';' || CHR(10) || '\1')
    FROM all_tables t JOIN here ON here.owner = t.owner
    WHERE t.nested = 'NO' AND t.secondary = 'N' AND t.dropped = 'NO' AND (t.iot_type IS NULL OR t.iot_type = 'IOT')
      AND NOT EXISTS (SELECT 1 FROM all_mviews m WHERE m.owner = t.owner AND m.mview_name = t.table_name)
      AND NOT EXISTS (SELECT 1 FROM all_mview_logs m WHERE m.log_owner = t.owner AND m.log_table = t.table_name)
    UNION ALL
    SELECT 2, i.index_name, DBMS_METADATA.GET_DDL('INDEX', i.index_name, i.owner)
    FROM all_indexes i JOIN here ON here.owner = i.owner
    JOIN all_tables t ON t.owner = i.table_owner AND t.table_name = i.table_name AND t.nested = 'NO' AND t.secondary = 'N' AND t.dropped = 'NO'
    WHERE i.index_type NOT IN ('LOB', 'IOT - TOP')
      AND NOT EXISTS (SELECT 1 FROM all_mviews m WHERE m.owner = i.table_owner AND m.mview_name = i.table_name)
      AND NOT EXISTS (SELECT 1 FROM all_constraints k WHERE k.owner = i.table_owner AND k.table_name = i.table_name AND k.index_name = i.index_name)
    UNION ALL
    SELECT 3, v.view_name, DBMS_METADATA.GET_DDL('VIEW', v.view_name, v.owner) FROM all_views v JOIN here ON here.owner = v.owner
    UNION ALL
    SELECT 4, m.mview_name, DBMS_METADATA.GET_DDL('MATERIALIZED_VIEW', m.mview_name, m.owner) FROM all_mviews m JOIN here ON here.owner = m.owner
    UNION ALL
    SELECT 5, c.table_name, TO_CLOB('COMMENT ON TABLE "' || c.owner || '"."' || c.table_name || '" IS ''') || REPLACE(c.comments, '''', '''''') || ''''
    FROM all_tab_comments c JOIN here ON here.owner = c.owner WHERE c.comments IS NOT NULL AND c.table_name NOT LIKE 'BIN$%'
      AND NOT EXISTS (SELECT 1 FROM all_mviews m WHERE m.owner = c.owner AND m.mview_name = c.table_name)
    UNION ALL
    SELECT 6, m.mview_name, TO_CLOB('COMMENT ON MATERIALIZED VIEW "' || m.owner || '"."' || m.mview_name || '" IS ''') || REPLACE(m.comments, '''', '''''') || ''''
    FROM all_mview_comments m JOIN here ON here.owner = m.owner WHERE m.comments IS NOT NULL
    UNION ALL
    SELECT 7, c.table_name, TO_CLOB('COMMENT ON COLUMN "' || c.owner || '"."' || c.table_name || '"."' || c.column_name || '" IS ''') || REPLACE(c.comments, '''', '''''') || ''''
    FROM all_col_comments c JOIN here ON here.owner = c.owner WHERE c.comments IS NOT NULL AND c.table_name NOT LIKE 'BIN$%'
), numbered AS (
    -- a line longer than a row can hold goes on in the next one, at a space where there is one
    SELECT /*+ MATERIALIZE */ ROWNUM AS id, part, name, REGEXP_REPLACE(REGEXP_REPLACE(sql, '([^' || CHR(10) || ']{900,1000}) ', '\1' || CHR(10)),
        '([^' || CHR(10) || ']{1200})([^' || CHR(10) || '])', '\1' || CHR(10) || '\2') || CHR(10) || ';' || CHR(10) AS sql FROM object
), line (id, part, name, sql, n, start_at, end_at) AS (
    -- one row per line: many tools cut off a CLOB
    SELECT id, part, name, sql, 1, 1, DBMS_LOB.INSTR(sql, CHR(10)) FROM numbered
    UNION ALL
    SELECT id, part, name, sql, n + 1, end_at + 1, DBMS_LOB.INSTR(sql, CHR(10), end_at + 1) FROM line WHERE end_at < DBMS_LOB.GETLENGTH(sql)
)
SELECT text AS "-- ERMaster2: Oracle" FROM (
    SELECT part, name, id, n, TO_CHAR(DBMS_LOB.SUBSTR(sql, end_at - start_at, start_at)) AS text FROM line
    UNION ALL
    SELECT 99, '', 0, 0, '-- ERMaster2: end' FROM dual
) ORDER BY part, name, id, n;
