# Pure Library API, VFS & LLM Tools Reference

Verified against `src/bb_web_ds_tools/` (`ce1e5d8`). All namespaces below run
on Babashka and JVM Clojure (and `.cljc` modules run on ClojureScript too).

## Dependency Tiers

| Namespace | Ext | Required Deps in Babashka |
| --- | --- | --- |
| `bb-web-ds-tools.impl.datasets` | `.cljc` | None (zero deps) |
| `bb-web-ds-tools.impl.io` | `.clj` | None (built into `bb`) |
| `bb-web-ds-tools.domain.formats` | `.cljc` | None (zero deps) |
| `bb-web-ds-tools.components.honeysql` | `.cljc` | `honeysql` (`sci` built-in) |
| `bb-web-ds-tools.components.malli` | `.cljc` | `malli`, `test.check` (`cheshire` built-in) |
| `bb-web-ds-tools.vfs.schema` | `.cljc` | `malli` |
| `bb-web-ds-tools.vfs.core` | `.cljc` | `malli` |
| `bb-web-ds-tools.llm.tools` | `.cljc` | `malli` |
| `bb-web-ds-tools.llm.core` | `.cljc` | `malli` (`cheshire` built-in) |

## 1. Datasets & I/O

### `bb-web-ds-tools.impl.datasets`

- `(all-columns rows)` -> ordered vector of all distinct keys across sparse
  row maps (preserves first-seen order via transducer).
- `(detect-structure data)` -> `:row-maps`, `:columnar`, `:rows`, or
  `:unknown`.
- `(transform data input-struct output-struct)` -> multimethod converting
  between `:row-maps`, `:columnar`, and `:rows`. `:default` returns `data`.
  Uses single-pass transient builders for `[:row-maps :columnar]`.

### `bb-web-ds-tools.impl.io`

- `(parse-string format text)` -> multimethod for `:csv`, `:json`, `:edn`,
  `:yaml`. Extend with `defmethod` to add formats without modifying source.
- `(write-string format data)` -> multimethod for `:csv`, `:json`, `:edn`,
  `:yaml`. CSV handles columnar maps, row-arrays, and sparse row-maps cleanly.

## 2. Declarative Format Registry

### `bb-web-ds-tools.domain.formats`

Single source of truth for formats, extensions, MIME types, Monaco language IDs,
and runtime dispatch:

- Data vars: `formats`, `structure-labels`, `extension->format`,
  `dataset-import-formats`, `dataset-export-formats`, `runtimes`.
- Lookup helpers: `format-spec`, `label`, `mime-type`, `monaco-language`,
  `supported-structures`, `default-structure`.
- Path helpers: `file-extension`, `format-from-filename`, `mime-from-filename`,
  `monaco-language-from-filename`, `default-file-path`.
- Runtime helpers: `runtime-spec`, `runtime-from-format`,
  `runtime-from-filename`, `runtime-from-monaco-lang`,
  `resolve-buffer-runtime`.

## 3. HoneySQL & Malli Wrappers vs Raw Libraries

### `bb-web-ds-tools.components.honeysql`

- `(convert-to-sql input-text)` -> `{:success true :output sql}` or
  `{:success false :error msg}`. Evaluates string via SCI and formats inline.
- **Direct raw alternative** (when you already hold a Clojure map):
  `(honey.sql/format {:select [:*] :from [:users]} {:inline true})`.

### `bb-web-ds-tools.components.malli`

Return-map convention: `{:success true ...}` or `{:success false :error ...}`
(or `:result` with `m/explain` on validation failure).

- `(detect-and-parse text)` -> parses EDN first, falls back to JSON, else `nil`.
- `(infer-schema data)` / `(infer-schema data max-enum-values opts)`:
  Defaults `max-enum-values` to `200`, `:sample-size` to `500` (evenly spaced
  deterministic sampling when input exceeds limit). Refines string enums and
  numeric/date/time `{:min :max}` bounds. Returns `{:success true :schema s}`.
- `(parse-schema-and-generate schema-text)` -> parses EDN schema string.
- `(generate-data schema samples format)` -> `format` in `:edn`, `:json`.
  Returns `{:success true :output str :data val}`.
- `(validate-data schema data)` -> returns `{:success true :result "..."}` or
  `{:success false :result explain-map}`.
- `(transform-to-json-schema schema)` -> `{:success true :json-schema str}`.
- Utilities: `read-edn`, `parse-json`, `generate-json`, `pretty-print-str`,
  `parse-int`, `compare-time`, `save-dataset-data`.
- **Direct raw alternatives**: `malli.provider/provide`,
  `malli.generator/generate`, `malli.core/validate`, `malli.core/explain`,
  `malli.json-schema/transform`.

## 4. Pure Immutable Workspace VFS

### `bb-web-ds-tools.vfs.core` & `bb-web-ds-tools.vfs.schema`

Value-oriented, workspace-isolated VFS with explicit time/ID injection
(`{:now ms :id-fn f}`) and structured result maps:

- Success: `{:ok new-vfs}` or `{:ok new-vfs :result val}` (reads return
  `{:ok val}`).
- Failure: `{:error {:error/type kw :error/message str :error/data map}}`.
- Predicates: `ok?`, `error?`.
- Workspaces: `create-vfs`, `create-starter-vfs`, `list-workspaces`,
  `get-workspace`, `active-workspace-id`, `create-workspace`,
  `switch-workspace`, `rename-workspace`, `delete-workspace`.
- Files & dirs: `mkdir`, `write-file`, `read-file`, `stat`, `list-dir`,
  `delete-entry`, `move-entry`, `copy-entry` (supports cross-workspace copy via
  `:from-workspace-id` / `:to-workspace-id`).
- Path helpers: `normalize-path`, `split-path`, `parent-path`, `file-name`,
  `ancestor-paths`, `descendant-path?`, `direct-child?`.
- Derived views: `tree`, `search-files`, `workspace-stats`,
  `export-workspace`, `import-workspace` (validated via `vfs.schema/Workspace`).
- Open Malli schemas (`vfs.schema`): `attribute-registry`, `registry`,
  `FileEntry`, `Workspace`, `VFS`, `valid-vfs?`, `explain-vfs`.

## 5. Declarative LLM Tool Registry

### `bb-web-ds-tools.llm.tools` & `bb-web-ds-tools.llm.core`

7 Malli-backed front-end tools in `tool-list` / `tool-registry`:
`vfs_list`, `vfs_read`, `vfs_write_data`, `code_write`, `plot_vega_lite`,
`malli_infer`, `honeysql_compile`.

- `(get-tool id-or-name)` -> accepts `"vfs_read"`, `:vfs_read`, `:vfs/read`,
  or `"vfs/read"`.
- `(normalize-args schema args)` -> decodes string keys via Malli without
  corrupting nested user data (e.g., Vega-Lite field names).
- `(validate-tool-call tool-name args)` -> `{:valid? true :tool t :args a}`
  or `{:valid? false :error humanized :tool-name name}`.
- `(tool->json-schema tool-id-or-def)` -> JSON Schema via `malli.json-schema`.
- `(render-tools-prompt {:keys [preferred-lang tools]})` -> compact prompt text.
- `(recommended-path-for-lang lang slug)` -> `/analysis/*.clj`,
  `/experiments/*.py`, `/scripts/*.R`.
- `llm.core` helpers: `parse-json-safe`, `generate-json`,
  `generate-json-compact`.

## Property-Based Testing Targets

When building on `bb-web-ds-tools`, test invariants with `malli.generator` and
`clojure.test.check`:

- **Dataset round-trips**: `transform` `:row-maps -> :columnar -> :row-maps`
  preserves row count and key union across sparse maps.
- **VFS isolation**: mutations in workspace A never alter
  `(vfs/workspace-files vfs ws-b)`.
- **VFS snapshots**: `export-workspace` -> `import-workspace` preserves tree
  contents and passes `vfs.schema/valid-vfs?`.
- **Path normalization**: `normalize-path` is idempotent and never escapes `/`.
