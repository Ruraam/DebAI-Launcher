# Debup integration contract

Debup is an independent Bash package manager (Ruraam/debup). This
launcher is one consumer of its CLI. The contract has two forms:

- **Text (4.x, always available)**: `dbp -s`, `dbp -d -u`, `dbp -l`
  output parsed by `Apt.parseDebupSearch` / `parseDebupList` /
  `parseDebupDryUpgrade`, accepting both the decorated ≤4.2.2 lines
  and the clean 4.2.3 lines. The guest script `debup-updates`
  normalises both formats into TSV for the settings and drawer
  surfaces.
- **JSON (5.0, schema 1)**: `dbp --json search|info|list|update|stats`
  parsed by `DebupJson`. Search tries JSON first (once per package
  revision, then cached); any parse/schema failure falls back to the
  text path, so a stock 4.2.3 guest keeps full GUI search. See
  Ruraam/debup `docs/JSON-API.md` for the schema.

Guarantees both ways:

- The launcher never reads the GitHub token; `dbp` reads its own
  guest config exactly as in a terminal, authenticated or not.
- The launcher never reimplements Debup's search, selection or
  transaction logic in Kotlin/OWL; it renders what `dbp` returns and
  asks `dbp` to perform installs/removals (which re-run Debup's full
  validation and APT simulation guards).
- State formats are frozen across versions:
  `/etc/debup/sources.list`, token files, API cache directory.
- Contract tests: Debup's `tests/test_debup_json.sh` pins the shapes;
  this repo's `DebupJsonTest` parses fixtures captured from real
  schema-1 output. A schema-2 response is rejected here and must
  bump the Debup schema version deliberately (see
  Ruraam/debup `docs/COMPATIBILITY-MATRIX.md`).
