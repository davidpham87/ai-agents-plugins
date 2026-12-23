---
name: bb-web-ds-tools
description: >-
  Uses davidpham87/bb-web-ds-tools via the Babashka `dstools` CLI and its
  pure .clj/.cljc library namespaces for tabular dataset conversion
  (CSV/JSON/EDN/YAML, row-maps/columnar/rows), HoneySQL compilation, Malli
  schema inference/generation/validation/JSON Schema export, declarative
  format registries, immutable workspace VFS operations, and LLM tool schemas.
  Use whenever converting datasets, compiling HoneySQL maps, working with
  Malli schemas, manipulating VFS workspaces, or invoking `dstools`.
---

# bb-web-ds-tools

Use `davidpham87/bb-web-ds-tools` both as a Babashka CLI (`dstools`) and as
a set of pure, cross-platform Clojure/ClojureScript namespaces.

## Architecture Overview

```text
+-------------------------------------------------------------------------+
|                    davidpham87/bb-web-ds-tools                          |
+-------------------------------------------------------------------------+
|  CLI Entrypoint: ~/.local/bin/dstools (src/dstools.clj)                 |
|    +-- dstools data   convert  (zero Maven deps; fast-path -cp src)     |
|    +-- dstools sql    convert  (uses honeysql via minimal bb.edn)       |
|    +-- dstools schema infer | generate | validate (uses malli/test.chk) |
+-------------------------------------------------------------------------+
|  Pure Reusable Namespaces (src/bb_web_ds_tools/...)                     |
|    +-- impl.datasets       (all-columns, detect-structure, transform)   |
|    +-- impl.io             (parse-string, write-string multimethods)    |
|    +-- domain.formats      (formats, runtimes, path/MIME/lang helpers)  |
|    +-- components.malli    (infer, generate, validate, json-schema)     |
|    +-- components.honeysql (convert-to-sql via SCI + inline formatting) |
|    +-- vfs.core / schema   (pure immutable workspace VFS + Malli spec)  |
|    +-- llm.tools / core    (7 declarative Malli tools + JSON helpers)   |
+-------------------------------------------------------------------------+
```

## Setup & Health Check

Environment setup (`.agents/environment.json`) installs:
- Checkout: `$DSTOOLS_HOME` (default `~/.local/share/bb-web-ds-tools`)
- Minimal config: `$DSTOOLS_CFG`
  (default `~/.local/share/bb-web-ds-tools.bb.edn` — omits `quickblog`)
- Wrapper: `$DSTOOLS_BIN` (default `~/.local/bin/dstools`, preserves caller CWD)

Run the health check before debugging tooling issues:

```bash
bb -cp "" skills/bb-web-ds-tools/scripts/dstools_check.clj
bb -cp "" skills/bb-web-ds-tools/scripts/dstools_check.clj --full
```

> Do NOT add `davidpham87/bb-web-ds-tools` directly as a `:git/url` dep in
> `bb.edn` — its `deps.edn` pulls in `shadow-cljs`, `re-frame`, `reagent`, and
> `cider-nrepl`. Add `$DSTOOLS_HOME/src` via `-cp` or `:paths` alongside only
> the needed Maven deps (`metosin/malli`, `com.github.seancorfield/honeysql`,
> `org.clojure/test.check`).

## Quick-Start CLI Commands

```bash
# Convert JSON row-maps to EDN columnar (fast path, zero Maven deps)
dstools data convert -f json -t edn -s columnar -i data.json -o out.edn

# Convert CSV stdin to YAML stdout
cat data.csv | dstools data convert -f csv -t yaml

# Compile HoneySQL EDN map to SQL string
dstools sql convert -i query.edn -o query.sql

# Infer, generate, and validate Malli schemas
dstools schema infer -i data.json --max-enum 10 > schema.edn
dstools schema generate -i schema.edn --samples 5 --format json
dstools schema validate -s schema.edn -i data.json
```

## Quick-Start Library Usage (Babashka)

```clojure
;; Zero-dep namespaces (run with: bb -cp "$DSTOOLS_HOME/src" script.clj)
(require '[bb-web-ds-tools.impl.datasets :as ds]
         '[bb-web-ds-tools.impl.io :as io]
         '[bb-web-ds-tools.domain.formats :as fmt])

(->> "id,name\n1,Alice\n2,Bob"
     (io/parse-string :csv)
     (#(ds/transform % :row-maps :columnar))
     (io/write-string :json))
```

## Key Source-Verified Caveats

- `dstools data convert` supports `:csv`, `:json`, `:edn`, `:yaml` only
  (Markdown is in `domain.formats` for the web UI, not the CLI).
- `io/parse-string :json` keywordizes keys; converting JSON straight to CSV
  emits keyword-prefixed headers (`:a,:b`).
- `io/parse-string :csv` keeps all cell values as strings.
- `dstools sql convert` evaluates input via SCI and calls `honey.sql/format`
  with `{:inline true}` (no bind params).
- `schema infer` defaults `--max-enum` to `10` in the CLI vs `200` in
  `components.malli/infer-schema`.
- Prefer raw `honey.sql/format` and `malli.*` when inputs are already Clojure
  data (skip the SCI/string wrapper layer).

## Progressive Discovery & Related Assets

- [CLI & Format Reference](references/01-cli-and-formats.md):
  Exact flags, aliases, defaults, exit codes, and stdin/stdout behavior.
- [Library API, VFS & LLM Tools](references/02-library-api-and-vfs.md):
  Pure `.clj`/`.cljc` signatures, return maps, raw-lib comparison, and PBT.
- [Health Check Script](scripts/dstools_check.clj):
  Babashka smoke test for install paths, fast path, and `--full` Maven checks.
- [Specialist Agent Profile](../../agents/bb-web-ds-tools.md):
  Reusable subagent prompt for data, schema, SQL, and VFS tasks.
