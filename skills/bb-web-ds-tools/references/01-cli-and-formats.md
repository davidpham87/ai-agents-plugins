# CLI & Format Reference

Verified against `src/dstools.clj` and `src/bb_web_ds_tools/cli/*.clj` in
`davidpham87/bb-web-ds-tools` (`ce1e5d8`).

## Wrapper Execution & Fast Path

`~/.local/bin/dstools` preserves the caller's working directory so relative
`-i`/`-o` paths resolve normally:

- `dstools data ...` runs `bb -cp "$DSTOOLS_HOME/src" -m
  bb-web-ds-tools.cli.datasets ...` (zero external Maven dependencies; uses
  Babashka's built-in `data.csv`, `data.json`, `clj-yaml`, `babashka.fs`, and
  `babashka.cli`).
- All other commands (`sql`, `schema`, help) run `bb --config "$DSTOOLS_CFG"
  --deps-root "$DSTOOLS_HOME" -m dstools ...`, avoiding `bb-web-ds-tools`'s
  `quickblog` dependency.

Note: `bb -cp` overrides `bb.edn`; use `--config <file> --deps-root <dir>`
when invoking Maven-backed subcommands directly.

## 1. Datasets (`dstools data convert`)

Namespace: `bb-web-ds-tools.cli.datasets`

| Flag | Alias | Default | Values / Notes |
| --- | --- | --- | --- |
| `--format <fmt>` | `-f` | inferred from `-i` | `csv`, `json`, `edn`, `yaml` |
| `--to <fmt>` | `-t` | `json` | `csv`, `json`, `edn`, `yaml` |
| `--input-struct <s>` | `-S` | auto-detected | `row-maps`, `columnar`, `rows` |
| `--output-struct <s>` | `-s` | same as input | `row-maps`, `columnar`, `rows` |
| `--file <file>` | `-i` | stdin | Input file path |
| `--out <file>` | `-o` | inferred / stdout | Infers extension if `-i` given |
| `--debug` | `-d` | `false` | Boolean; prints stack trace |

### Behavior & Caveats

- **Output inference**: When `-i data.csv -t json` is given without `-o`,
  writes `data.json` alongside `data.csv` via `fs/strip-ext`. When reading
  stdin without `-o`, writes to stdout.
- **Format inference**: Maps `.yml` and `.yaml` to `yaml`. Other extensions
  (including `.md`, `.tsv`, `.txt`) are rejected with an error; pass `-f`.
- **Markdown gap**: `wiki/cli_tools.md` mentions Markdown output, but
  `supported-cli-formats` in `cli/datasets.clj` is strictly
  `#{:csv :json :edn :yaml}`.
- **Structure detection (`impl/detect-structure`)**:
  - Sequential whose first item is a map -> `:row-maps`
  - Map -> `:columnar`
  - Sequential whose first item is sequential -> `:rows`
  - Otherwise -> `:unknown` (passed through unchanged by `:default` method)
- **JSON -> CSV headers**: `io/parse-string :json` uses `:key-fn keyword`, so
  writing parsed JSON directly to CSV emits keyword headers (`:a,:b`).
- **CSV types**: `io/parse-string :csv` returns string keys and string values
  (`{"id" "1", "name" "Alice"}`). Coerce numeric/boolean columns explicitly
  before Malli validation or numeric aggregation.
- **YAML**: Emits via `clj-yaml.core/generate-string` and parses via
  `clj-yaml.core/parse-string`.

## 2. HoneySQL (`dstools sql convert`)

Namespace: `bb-web-ds-tools.cli.honeysql`

| Flag | Alias | Default | Values / Notes |
| --- | --- | --- | --- |
| `--file <file>` | `-i` | stdin | EDN/Clojure file evaluating to a map |
| `--out <file>` | `-o` | `<stem>.sql` / stdout | Infers `.sql` if `-i` given |

### Behavior & Caveats

- Evaluates input text via `sci.core/eval-string` with an empty `sci/init {}`
  context (safe sandbox for dynamic Clojure data expressions).
- Last evaluated value **must** be a map; otherwise exits `1` with stderr error.
- Formats with `(honey.sql/format input-data {:inline true})`: parameters are
  inlined into a single SQL string rather than returned as `?` placeholders.

## 3. Malli (`dstools schema <subcommand>`)

Namespace: `bb-web-ds-tools.cli.malli`

### `schema infer`

| Flag | Alias | Default | Notes |
| --- | --- | --- | --- |
| `--max-enum <int>` | `-e` | `10` | Max distinct strings for enum inference |
| `--file <file>` | `-i` | stdin | EDN or JSON dataset input |

Outputs pretty-printed Malli schema to stdout. Refines strings into `[:enum ...]`
only when distinct count `<= max-enum`, `<= 15%` of total values, and max
string length `< 60`. Adds `{:min lo :max hi}` on numeric/date/time leaves.

### `schema generate`

| Flag | Alias | Default | Notes |
| --- | --- | --- | --- |
| `--samples <int>` | `-s` | `1` | `1` emits single value; `>1` emits vector |
| `--format <fmt>` | `-f` | `edn` | `edn` or `json` |
| `--file <file>` | `-i` | stdin | Malli schema EDN file |

### `schema validate`

| Flag | Alias | Default | Notes |
| --- | --- | --- | --- |
| `--schema <file>` | `-s` | required | Malli schema EDN file |
| `--file <file>` | `-i` | stdin | EDN or JSON data input |

Prints validation success message on exit `0`, or `Validation Failed:` with
`malli.core/explain` data to stderr on exit `1`.

## Error & Exit Code Contract

- Every CLI handler returns `{:ok? true}` or `{:ok? false :error msg}`.
- `-main` exits with code `1` when `:ok?` is `false` or an exception escapes.
- Errors are always printed to stderr.
