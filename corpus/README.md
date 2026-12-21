# Test corpus

Models the tests run through: import, reference DDL, saving and loading, images, automatic layout and the database
tests of every dialect (`TestCorpus` in the test fixtures of `core/erm-import`).

## `erm/`: anonymized ERMaster models

Twenty real-world ERMaster models (PostgreSQL, 260 tables), with the DDL ERMaster generated for most of them (`.sql`,
the reference for `ReferenceSqlTest` and `ReferenceDdlTest`) and the differences these tests expect
(`known-differences-*.tsv` in this folder: some reference files are older than their models; maintained here).

**Keep as they are.** The files in `erm/` stand for what the old ERMaster wrote. They were made once (2026-12-21)
from real models by an anonymizer that is gone since: every word in names, comments, notes, SQL fragments, file
names and the reference DDL was replaced by a made-up word of the same length and case, the same word
always by the same one, so names inside view queries, checks and the reference DDL still match. SQL vocabulary,
types, the critical keywords of the dialects and single letters stayed; so did types, keys, relationships, indexes,
layout and every ERMaster setting. The model names therefore mean nothing (`datol.erm`, `datol2.erm` … are versions of
one model). Before the originals were removed, a test checked that no original word was left and that every model
had the same structure as its original. Every test runs on this folder alone, on any machine.

## `showcase/`: about every feature

`showcase.erm2` uses about every feature of the model for PostgreSQL: column types (with pgvector, ranges, arrays,
network and geometric types), identity and serial keys, defaults, collations, column, table and free-text
constraints (also an exclusion constraint), deferrable and `NULLS NOT DISTINCT` unique constraints, composite and
self-referencing foreign keys with every action, foreign keys to unique columns, every index method with expressions,
operator classes, `INCLUDE`, `WHERE` and storage options, schemas, views and materialized views, comments, quoted and
non-ASCII names, notes, note connections, categories, colors, cardinalities, bend points and fixed anchors.

`showcase.sql` is the PostgreSQL DDL it was imported from; `PostgresDdlImportTest` checks that both still give the same
DDL. Maintained by hand (in the app or as text): when the model gains a feature, add it to both.
