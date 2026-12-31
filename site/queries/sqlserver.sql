-- ERMaster2: the CREATE statements of a SQL Server database, for https://retsb.github.io/ermaster2/#sql (it only reads)
WITH obj AS (
    SELECT o.object_id, o.type, QUOTENAME(s.name) + '.' + QUOTENAME(o.name) AS name, s.name AS schema_name, o.name AS object_name
    FROM sys.objects o JOIN sys.schemas s ON s.schema_id = o.schema_id WHERE o.type IN ('U', 'V') AND o.is_ms_shipped = 0
), item AS (
    -- the lines inside CREATE TABLE, the catalog has collations of its own
    SELECT c.object_id, 1 AS part, c.column_id AS n, (CAST(QUOTENAME(c.name) + ' ' AS nvarchar(max)) + CASE WHEN c.is_computed = 1
        THEN 'AS ' + ISNULL(cc.definition, '(NULL)') + CASE WHEN cc.is_persisted = 1 THEN ' PERSISTED' + CASE WHEN c.is_nullable = 0 THEN ' NOT NULL' ELSE '' END ELSE '' END
        ELSE CASE WHEN t.name IS NULL THEN ISNULL(TYPE_NAME(c.system_type_id), 'sql_variant') WHEN t.is_user_defined = 1 THEN QUOTENAME(SCHEMA_NAME(t.schema_id)) + '.' + QUOTENAME(t.name)
                ELSE t.name + CASE
                    WHEN t.name IN ('varchar', 'char', 'varbinary', 'binary') THEN '(' + IIF(c.max_length = -1, 'max', CAST(c.max_length AS varchar(10))) + ')'
                    WHEN t.name IN ('nvarchar', 'nchar') THEN '(' + IIF(c.max_length = -1, 'max', CAST(c.max_length / 2 AS varchar(10))) + ')'
                    WHEN t.name IN ('decimal', 'numeric') THEN '(' + CAST(c.precision AS varchar(10)) + ',' + CAST(c.scale AS varchar(10)) + ')'
                    WHEN t.name IN ('datetime2', 'time', 'datetimeoffset') THEN '(' + CAST(c.scale AS varchar(10)) + ')'
                    WHEN t.name = 'float' THEN '(' + CAST(c.precision AS varchar(10)) + ')'
                    WHEN t.name = 'vector' THEN '(' + CAST((c.max_length - 8) / 4 AS varchar(10)) + ')'
                    ELSE '' END END
            + CASE WHEN c.collation_name <> CAST(DATABASEPROPERTYEX(DB_NAME(), 'Collation') AS nvarchar(128)) THEN ' COLLATE ' + c.collation_name ELSE '' END
            + ISNULL(' IDENTITY(' + CAST(ic.seed_value AS varchar(40)) + ',' + CAST(ic.increment_value AS varchar(40)) + ')', '')
            + CASE WHEN c.is_nullable = 1 THEN ' NULL' ELSE ' NOT NULL' END + ISNULL(' DEFAULT ' + d.definition, '') END) COLLATE DATABASE_DEFAULT AS line
    FROM sys.columns c LEFT JOIN sys.types t ON t.user_type_id = c.user_type_id JOIN sys.tables o ON o.object_id = c.object_id
    LEFT JOIN sys.default_constraints d ON d.object_id = c.default_object_id
    LEFT JOIN sys.computed_columns cc ON cc.object_id = c.object_id AND cc.column_id = c.column_id
    LEFT JOIN sys.identity_columns ic ON ic.object_id = c.object_id AND ic.column_id = c.column_id
    UNION ALL
    SELECT k.parent_object_id, IIF(k.type = 'PK', 2, 3), k.object_id, (IIF(k.is_system_named = 1, '', 'CONSTRAINT ' + QUOTENAME(k.name) + ' ')
        + IIF(k.type = 'PK', 'PRIMARY KEY ', 'UNIQUE ') + i.type_desc + ' ('
        + (SELECT STRING_AGG(CAST(QUOTENAME(COL_NAME(x.object_id, x.column_id)) + IIF(x.is_descending_key = 1, ' DESC', '') AS nvarchar(max)), ', ') WITHIN GROUP (ORDER BY x.key_ordinal)
           FROM sys.index_columns x WHERE x.object_id = i.object_id AND x.index_id = i.index_id AND x.key_ordinal > 0) + ')') COLLATE DATABASE_DEFAULT
    FROM sys.key_constraints k JOIN sys.indexes i ON i.object_id = k.parent_object_id AND i.index_id = k.unique_index_id
    UNION ALL
    SELECT parent_object_id, 4, object_id, (IIF(is_system_named = 1, '', 'CONSTRAINT ' + QUOTENAME(name) + ' ') + 'CHECK ' + definition) COLLATE DATABASE_DEFAULT FROM sys.check_constraints
    UNION ALL
    SELECT f.parent_object_id, 5, f.object_id, (IIF(f.is_system_named = 1, '', 'CONSTRAINT ' + QUOTENAME(f.name) + ' ') + 'FOREIGN KEY ('
        + (SELECT STRING_AGG(CAST(QUOTENAME(COL_NAME(x.parent_object_id, x.parent_column_id)) AS nvarchar(max)), ', ') WITHIN GROUP (ORDER BY x.constraint_column_id)
           FROM sys.foreign_key_columns x WHERE x.constraint_object_id = f.object_id)
        + ') REFERENCES ' + p.name + ' ('
        + (SELECT STRING_AGG(CAST(QUOTENAME(COL_NAME(x.referenced_object_id, x.referenced_column_id)) AS nvarchar(max)), ', ') WITHIN GROUP (ORDER BY x.constraint_column_id)
           FROM sys.foreign_key_columns x WHERE x.constraint_object_id = f.object_id)
        + ')' + IIF(f.delete_referential_action = 0, '', ' ON DELETE ' + REPLACE(f.delete_referential_action_desc, '_', ' '))
        + IIF(f.update_referential_action = 0, '', ' ON UPDATE ' + REPLACE(f.update_referential_action_desc, '_', ' '))) COLLATE DATABASE_DEFAULT
    FROM sys.foreign_keys f JOIN obj p ON p.object_id = f.referenced_object_id
), statement AS (
    SELECT 1 AS part, name AS sort, 0 AS n, CAST('CREATE SCHEMA ' + QUOTENAME(name) + ';' AS nvarchar(max)) AS sql
    FROM sys.schemas s WHERE name <> 'dbo' AND EXISTS (SELECT 1 FROM obj WHERE obj.schema_name = s.name)
    UNION ALL
    SELECT 2, QUOTENAME(SCHEMA_NAME(t.schema_id)) + '.' + QUOTENAME(t.name), 0, 'CREATE TYPE ' + QUOTENAME(SCHEMA_NAME(t.schema_id)) + '.' + QUOTENAME(t.name) + ' FROM ' + b.name + CASE
            WHEN b.name IN ('varchar', 'char', 'varbinary', 'binary') THEN '(' + IIF(t.max_length = -1, 'max', CAST(t.max_length AS varchar(10))) + ')'
            WHEN b.name IN ('nvarchar', 'nchar') THEN '(' + IIF(t.max_length = -1, 'max', CAST(t.max_length / 2 AS varchar(10))) + ')'
            WHEN b.name IN ('decimal', 'numeric') THEN '(' + CAST(t.precision AS varchar(10)) + ',' + CAST(t.scale AS varchar(10)) + ')'
            WHEN b.name IN ('datetime2', 'time', 'datetimeoffset') THEN '(' + CAST(t.scale AS varchar(10)) + ')'
            ELSE '' END + CASE WHEN t.is_nullable = 1 THEN ' NULL;' ELSE ' NOT NULL;' END
    FROM sys.types t JOIN sys.types b ON b.user_type_id = t.system_type_id WHERE t.is_user_defined = 1 AND t.is_table_type = 0 AND t.is_assembly_type = 0
    UNION ALL
    SELECT 2, QUOTENAME(SCHEMA_NAME(q.schema_id)) + '.' + QUOTENAME(q.name), 1, 'CREATE SEQUENCE ' + QUOTENAME(SCHEMA_NAME(q.schema_id)) + '.' + QUOTENAME(q.name) + ' AS ' + t.name
        + IIF(t.name IN ('decimal', 'numeric'), '(' + CAST(q.precision AS varchar(10)) + ',0)', '') + ' START WITH ' + CAST(q.start_value AS varchar(40)) + ' INCREMENT BY ' + CAST(q.increment AS varchar(40))
        + ' MINVALUE ' + CAST(q.minimum_value AS varchar(40)) + ' MAXVALUE ' + CAST(q.maximum_value AS varchar(40)) + IIF(q.is_cycling = 1, ' CYCLE;', ';')
    FROM sys.sequences q JOIN sys.types t ON t.user_type_id = q.user_type_id
    UNION ALL
    SELECT 3, o.name, 0, 'CREATE TABLE ' + o.name + ' (' + NCHAR(10)
        + (SELECT STRING_AGG(CAST('    ' AS nvarchar(max)) + i.line, ',' + NCHAR(10)) WITHIN GROUP (ORDER BY i.part, i.n) FROM item i WHERE i.object_id = o.object_id) + NCHAR(10) + ');'
    FROM obj o WHERE o.type = 'U'
    UNION ALL
    -- the kinds the diagram does not show (columnstore, XML, spatial) as well: the import names them
    SELECT 4, o.name + QUOTENAME(i.name), 0, 'CREATE ' + IIF(i.is_unique = 1, 'UNIQUE ', '') + i.type_desc + ' INDEX ' + QUOTENAME(i.name) + ' ON ' + o.name
        + ISNULL(' (' + (SELECT STRING_AGG(CAST(QUOTENAME(COL_NAME(x.object_id, x.column_id)) + IIF(x.is_descending_key = 1, ' DESC', '') AS nvarchar(max)), ', ')
                         WITHIN GROUP (ORDER BY x.key_ordinal, x.index_column_id)
                         FROM sys.index_columns x WHERE x.object_id = i.object_id AND x.index_id = i.index_id AND x.is_included_column = 0 AND (x.key_ordinal > 0 OR i.type > 2)) + ')', '')
        + ISNULL(' INCLUDE (' + (SELECT STRING_AGG(CAST(QUOTENAME(COL_NAME(x.object_id, x.column_id)) AS nvarchar(max)), ', ') WITHIN GROUP (ORDER BY x.index_column_id)
                                 FROM sys.index_columns x WHERE x.object_id = i.object_id AND x.index_id = i.index_id AND x.is_included_column = 1 AND i.type = 2) + ')', '')
        + ISNULL(' WHERE ' + i.filter_definition, '')
        + ISNULL(' WITH (' + NULLIF(CONCAT_WS(', ', IIF(i.fill_factor IN (0, 100), NULL, 'FILLFACTOR = ' + CAST(i.fill_factor AS varchar(3))), IIF(i.is_padded = 1, 'PAD_INDEX = ON', NULL),
            IIF(i.ignore_dup_key = 1, 'IGNORE_DUP_KEY = ON', NULL), IIF(i.allow_row_locks = 0, 'ALLOW_ROW_LOCKS = OFF', NULL), IIF(i.allow_page_locks = 0, 'ALLOW_PAGE_LOCKS = OFF', NULL),
            (SELECT TOP 1 'DATA_COMPRESSION = ' + p.data_compression_desc FROM sys.partitions p
             WHERE p.object_id = i.object_id AND p.index_id = i.index_id AND p.data_compression_desc IN ('ROW', 'PAGE'))), '') + ')', '') + ';'
    FROM sys.indexes i JOIN obj o ON o.object_id = i.object_id WHERE i.type > 0 AND i.is_primary_key = 0 AND i.is_unique_constraint = 0
    UNION ALL
    SELECT 5, o.name, 0, m.definition + NCHAR(10) + 'GO' FROM sys.sql_modules m JOIN obj o ON o.object_id = m.object_id WHERE o.type = 'V' AND m.definition IS NOT NULL
    UNION ALL
    SELECT 6, o.name, e.class * 100000 + e.minor_id, 'EXEC sp_addextendedproperty N''MS_Description'', N''' + REPLACE(CAST(e.value AS nvarchar(max)), '''', '''''')
        + ''', N''SCHEMA'', N''' + REPLACE(o.schema_name, '''', '''''') + IIF(o.type = 'V', ''', N''VIEW'', N''', ''', N''TABLE'', N''') + REPLACE(o.object_name, '''', '''''') + ''''
        + CASE WHEN e.class = 7 THEN ', N''INDEX'', N''' + REPLACE(i.name, '''', '''''') + ''''
               WHEN e.minor_id > 0 THEN ', N''COLUMN'', N''' + REPLACE(COL_NAME(e.major_id, e.minor_id), '''', '''''') + '''' ELSE '' END + ';'
    FROM sys.extended_properties e JOIN obj o ON o.object_id = e.major_id LEFT JOIN sys.indexes i ON e.class = 7 AND i.object_id = e.major_id AND i.index_id = e.minor_id
    WHERE e.name = 'MS_Description' AND e.class IN (1, 7)
    UNION ALL
    -- without the right to see them, definitions are empty and types missing
    SELECT 98, '', 0, '-- ERMaster2: hidden VIEW DEFINITION' WHERE ISNULL(HAS_PERMS_BY_NAME(DB_NAME(), 'DATABASE', 'VIEW DEFINITION'), 0) = 0
    UNION ALL
    SELECT 98, name, 0, '-- ERMaster2: hidden ' + name FROM obj WHERE type = 'V' AND OBJECT_DEFINITION(object_id) IS NULL
    UNION ALL
    SELECT 99, '', 0, '-- ERMaster2: end'
)
-- one row per line, OPENJSON numbers them
SELECT l.value AS [-- ERMaster2: SQL Server]
FROM statement CROSS APPLY OPENJSON('["' + REPLACE(STRING_ESCAPE(REPLACE(REPLACE(sql COLLATE DATABASE_DEFAULT, NCHAR(13) + NCHAR(10), NCHAR(10)), NCHAR(10), NCHAR(1)), 'json'), '\u0001', '","') + '"]') l
ORDER BY part, sort, n, CAST(l.[key] AS int);
