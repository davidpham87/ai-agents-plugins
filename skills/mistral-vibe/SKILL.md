---
name: mistral-vibe
description: >-
  Delegate read-only research and bounded code execution to the Mistral Vibe
  CLI (`vibe -p`, defaulting to `mistral-5-flash`) to finish scoped tasks fast
  and save Gemini tokens. Activate whenever researching, investigating,
  exploring, tracing, locating, auditing, comparing, or summarizing files,
  modules, callers, diffs, logs, invariants, or docs; when implementing,
  editing, refactoring, fixing, or writing code and tests in bounded owned
  files; when asked for a scoped question, read-only check, second opinion, or
  worker delegation; or when the user mentions Vibe, Mistral Vibe, `vibe -p`,
  `mistral-5-flash`, or token-saving delegation. Skip for interactive browser
  UI tasks or already-loaded trivial context.
---

# Mistral Vibe CLI Delegation

Run scoped research or bounded code execution through the Mistral Vibe CLI
(`vibe -p`, defaulting to `mistral-5-flash` via `~/.vibe/config.toml`), then
audit the output, `git diff`, and tests before committing or reporting back.

## Preconditions

- Skip (never recurse) when `VIBE_SESSION` is set.
- Confirm `vibe` is on `PATH` (checked automatically by the runner script).
- Pick the narrowest mode that fits the task (read-only by default; use
  `edit` or `code` only when modifying files is intended).

## Runner Script

Use the zero-dependency Babashka helper [vibe_run.clj](./scripts/vibe_run.clj)
to build safe argv calls, guard recursion, enforce least-privilege tool lists,
and handle long prompts via a temp `--prompt-file`. Always pass
`--config /dev/null` to `bb` so it never triggers Maven fetches from a host
repo's `bb.edn`:

```bash
bb --config /dev/null skills/mistral-vibe/scripts/vibe_run.clj \
  --mode read \
  --workdir /path/to/repo \
  --prompt "Question: ... Scope: ... Constraints: ... Output: ..."
```

For bounded code writing:

```bash
bb --config /dev/null skills/mistral-vibe/scripts/vibe_run.clj \
  --mode code \
  --workdir /path/to/repo \
  --owned-files "src/foo.py,tests/test_foo.py" \
  --prompt "Task: ... Files: ... Acceptance: pytest tests/test_foo.py"
```

Add `--dry-run` to inspect the resolved `vibe` argv without calling the API.
Pipe long prompts (e.g., inlined `rg` or `git diff` output) over `stdin`, or
pass `--prompt-file <PATH>`.

## Modes

| Mode | Enabled tools (`vibe 3.2.8`) | Auto-approve | Thinking | Defaults | Use for |
| --- | --- | --- | --- | --- | --- |
| `read` | `read_file` | No | default | 6 turns, 120s | Targeted file reading and lookups |
| `audit` | `read_file` | No | `high` | 6 turns, 180s | Edge-case, bug, and invariant audits |
| `search` | `read_file`, `bash` | Yes | default | 8 turns, 150s | Bounded `rg`/`git diff`/`git log` searches |
| `web` | `read_file`, `web_search`, `web_fetch` | No | default | 8 turns, 180s | Repo + external docs/web research |
| `web-search` | `web_search`, `web_fetch` | No | default | 6 turns, 150s | Pure external web/docs research |
| `edit` | `read_file`, `edit`, `write_file` | Yes | `high` | 8 turns, 180s | Scoped file edits with no shell access |
| `code` | `read_file`, `edit`, `write_file`, `bash` | Yes | `high` | 12 turns, 300s | Implement/fix code and run selective tests |

> Do **not** pass `--enabled-tools grep`: in `vibe 3.2.8`, `grep` matches no
> tool and is ignored (searches run through `bash` in `search` mode, or by
> inlining `rg` output into the prompt for `read` / `audit` mode). All 7
> listed tool names (`read_file`, `bash`, `web_search`, `web_fetch`, `edit`,
> `write_file`) are verified against `vibe 3.2.8`.

### Optional Flags

- `--owned-files "a.py,b.py"`: injects an owned-file blast-radius header in
  `edit` / `code` modes and reminds Vibe not to run `git commit`.
- `--model <ALIAS>`: override `active_model` for this call (e.g.
  `mistral-5-flash`, `mistral-large-4`).
- `--thinking <LEVEL>`: override thinking level (`low`, `medium`, `high`,
  `max`).
- `--max-turns <N>` / `--time-limit <SEC>` / `--max-tokens <N>` /
  `--max-price <USD>`: tighten run budgets.
- `--output <FMT>`: `text` (default), `json`, or `streaming`.
- `--output-dir <DIR>`: write `export.json` (effective config, token usage,
  outcome) and session journal copy to `DIR`.

## Prompt Framing

### Research (`read`, `audit`, `search`, `web`, `web-search`)

```text
Question: <exact question to answer>
Scope: <exact files, dirs, symbols, or URLs to inspect>
Constraints: Read-only. Do not speculate; mark unknowns explicitly.
Output: Concise bullets citing exact file paths and line numbers.
```

### Code execution (`edit`, `code`)

```text
Task: <exact change to implement>
Owned files: <disjoint files Vibe may edit/create>
Acceptance: <selective test command or expected behavior>
Constraints: Minimal diff. Do not modify other files or commit.
```

## Direct CLI Fallback (without Babashka)

Research (read-only):

```bash
vibe --trust --output text \
  --enabled-tools read_file \
  --max-turns 6 --time-limit 120 \
  -p "Question: ... Scope: ... Output: cite file paths and line numbers."
```

Code execution (worker, disjoint owned files only):

```bash
vibe --trust --auto-approve --output text \
  --enabled-tools read_file --enabled-tools edit \
  --enabled-tools write_file --enabled-tools bash \
  --thinking high --max-turns 12 --time-limit 300 \
  -p "Task: ... Owned files: ... Acceptance: ... Do not commit."
```

## Exit Codes & Fallback

Do **not** retry-loop when `vibe` fails:

- `0`: completed — verify evidence before trusting or committing.
- `1` / `2` / `3`: CLI error, `VIBE_SESSION` guard conflict, or
  `--time-limit` reached. Record the exit code and stderr message.
- `127`: `vibe` is not installed or not on `PATH`.
- Fallback rule: when weekly Gemini quota is >= 50%, fall back to a native
  subagent or direct execution; when weekly quota is < 50% (Vibe-only mode),
  halt and report the blocker and exit code instead of switching to
  `gemini-helium-high`.

## Verification Checklist

- **All modes**: run with `--dry-run` first if unsure about flags or tool
  permissions.
- **Research modes**: verify key cited `path:line` facts and URLs directly
  before relying on conclusions or editing code.
- **Write modes (`edit`, `code`)**:
  1. Run `git status` and `git diff` — confirm only owned files changed.
  2. Run selective tests and code-limit checks (e.g.,
     `hooks/check_code_limits.py --check`) on modified `.py`/`.clj*` files.
  3. Commit on the worker branch (`subteam/<id>/work-vibe` or
     `subteam/<id>/work`) only after parent review passes.
