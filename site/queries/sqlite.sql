-- ERMaster2: the CREATE statements of a SQLite database, for https://retsb.github.io/ermaster2/#sql (it only reads)
WITH RECURSIVE statement AS (
    SELECT row_number() OVER (ORDER BY CASE type WHEN 'table' THEN 1 WHEN 'index' THEN 2 WHEN 'view' THEN 3 ELSE 4 END, tbl_name, name) AS id, sql
    FROM sqlite_master WHERE sql IS NOT NULL AND name NOT LIKE 'sqlite\_%' ESCAPE '\'
), line (id, n, line, rest) AS (
    -- one row per line
    SELECT id, 0, '', sql || char(10) || ';' || char(10) FROM statement
    UNION ALL
    SELECT id, n + 1, substr(rest, 1, instr(rest, char(10)) - 1), substr(rest, instr(rest, char(10)) + 1) FROM line WHERE rest <> ''
)
SELECT line AS "-- ERMaster2: SQLite" FROM (
    SELECT id, n, line FROM line WHERE n > 0 UNION ALL SELECT 1000000000, 0, '-- ERMaster2: end'
) ORDER BY id, n;
