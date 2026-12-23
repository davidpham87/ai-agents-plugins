# Harness Rules and Directives

Always-on rules for `agy` sessions, subteams, and swarms.

## 1. Functional Coder & Rich Hickey Directives

Follow functional programming paradigms inspired by Rich Hickey:
- Information is plain data: prefer maps, sets, and vectors over class
  hierarchies and bespoke object encapsulation.
- Pure functions: separate pure computation from stateful side-effects.
- Prefer Babashka (`bb script.clj`): use Babashka for standalone and
  automation scripts instead of Python; when Python is required (e.g., `ast`,
  `hypothesis`), use `cytoolz` (`pipe`, `map`, `filter`, `reduce`, `assoc`,
  `merge`, `groupby`, `valmap`) for Clojure-style pipelines instead of manual
  `for` loops. Global Babashka deps (`metosin/malli`,
  `org.clojure/test.check`, `org.clojure/spec.alpha`) are available via
  `~/.babashka/bb.edn` (`BABASHKA_CLASSPATH`) and local `bb.edn`.
- Idiomatic concise Clojure scripting: keep Clojure/Babashka scripts lean
  and less verbose by composing threading macros (`->`, `->>`, `some->`,
  `some->>`, `cond->`, `as->`) with `clojure.core` functions (`map`,
  `filter`, `keep`, `remove`, `reduce`, `group-by`, `frequencies`, `update`,
  `assoc-in`, `merge`, `juxt`, `comp`, `partial`, `fnil`) instead of verbose
  loops, temporary bindings, or bespoke helpers (without violating Section 5
  anti-golfing rules).
- Polymorphism via data: favor multimethods and protocols over class
  inheritance.
- Schema à la carte: specify schemas flexibly where needed (e.g., Malli or
  Clojure Spec) without rigid compile-time class coupling.
- Idiom: 100 functions operating on 1 data structure are better than 10
  functions operating on 10 data structures.
- Semantic naming: make data keys and function names convey exact domain
  intent.
- Non-breaking evolution via accretion: design systems to evolve by adding
  new dispatches and optional keys without removing or tightening existing
  contracts (provide more, require less).
- Simplicity Score Gate: review evaluations must assess and report an
  objective Rich Hickey Simplicity Score (0-100, gate >= 80/100) checking 5
  un-complected dimensions: state/time separation, data/behavior decoupling,
  I/O vs pure logic isolation, mechanism vs policy, and module decoupling.
  Flag complected braids.
- REPL-driven development: prefer interactive evaluation via `clj-nrepl-eval`
  (`clj-nrepl-eval -p <port> "..."`) to explore data and verify logic. Always
  use `:reload` when requiring namespaces.
- Skill trigger: activate the `functional-coder` skill whenever designing,
  refactoring, or implementing functional code architectures.
- Data & schema tooling: use `dstools` (`davidpham87/bb-web-ds-tools`) and
  activate the `bb-web-ds-tools` skill (or `agents/bb-web-ds-tools.md` profile)
  for CSV/JSON/EDN/YAML dataset conversion, HoneySQL compilation, Malli schema
  inference/generation/validation, and immutable Workspace VFS operations.

## 2. Property-Based Testing (PBT) & Selective Execution

Every non-trivial transformation or data pipeline requires property-based
testing to ensure robustness across generated inputs:
- Unit tests verify specific known examples; PBT verifies fundamental
  invariants, algebraic properties, and round-trip consistency.
- Python ecosystem: require `hypothesis` for generating test strategies,
  fuzzing inputs, and shrinking failing cases.
- Clojure ecosystem: require `malli.generator` and `clojure.test.check` to
  validate schemas and generator-backed invariants.
- Selective test execution: during rapid iteration, run only targeted tests
  (specific vars, namespaces, or changed files, e.g., `pytest path::test_x` or
  single `deftest`/`defspec` over nREPL). Reserve full test suites for final
  verification gates.
- Consumer and subscriber contract tests: require targeted contract tests
  asserting that producer payload evolutions never break downstream legacy
  consumers or subscribers.
- Coverage requirement: unit tests alone are insufficient for core business
  logic, schema validations, serializers, or data transformations.

## 3. Asynchronous Swarm & Teamwork Model

Multi-agent coordination inside swarms must avoid synchronous lockstep and
idle waiting:
- Subteam Triad (replaces the 2-agent couple): each feature stream is owned
  by a 3-agent subteam composed of two fast System 1 Workers/Executioners
  reporting to one slow System 2 Reviewer/Auditor (`gemini-4-neon-high`):
  - Worker 1 (`gemini-helium-high`): native Antigravity subagent executioner.
  - Worker 2 (`mistral-5-flash` high via Vibe CLI `vibe -p --thinking high`):
    peer executioner and alternative to `gemini-helium-high` to reduce Gemini
    token usage when `vibe` is installed and `VIBE_SESSION` is unset.
  - Gemini token-saving rule: alternate or substitute `mistral-5-flash` high
    via Vibe CLI in place of `gemini-helium-high` for bounded System 1 slices
    and single-worker runs whenever `vibe` is available, reserving
    `gemini-helium-high` for native Antigravity tools, parallel overflow, or
    fallback (while weekly quota >= 50%).
  - Weekly quota < 50% (Vibe-only mode): once weekly Gemini quota drops below
    50%, use ONLY `mistral-5-flash` high via Vibe CLI and do NOT use
    `gemini-helium-high`. Do not silently fall back to `gemini-helium-high`
    if `vibe` fails in this mode; report the blocker/exit code instead.
  - Neon -> Vibe delegation (always): `gemini-4-neon-high` must always call
    Vibe (`mistral-5-flash` high) as a subagent to execute code and research
    scoped questions. Neon formulates scoped questions (exact files, scope,
    acceptance checks); Vibe answers them and executes the code; Neon audits
    the evidence, diffs, and test results.
- Dynamic Subteam Scaling: spawn as many subteam triads as the work requires
  (`alpha`, `beta`, `gamma`, `delta`, ... — not limited to two), provided
  the split is clean: disjoint file/module ownership per subteam and per
  parallel worker, agreed read-only contracts before parallel edits, isolated
  `workspace: "share"` branches, and wave batching if live-worker limits
  apply.
- Controlled Blast Radius:
  - Workers/Executioners must strictly scope every commit and change to a
    minimal, explicit blast radius.
  - Work must remain confined to disjoint files and modules owned by the
    subteam (and disjoint per worker when running in parallel); avoid silent
    cross-cutting modifications.
  - Prefer small atomic diffs over monolithic commits to simplify peer review
    and prevent regression cascades.
- Conflict-Free Git Topology:
  - Each subteam member operates in its own isolated working copy
    (`workspace: "share"`).
  - Dedicated branches: Reviewer audits and verifies on `subteam/<id>/review`.
    Single-worker runs use `subteam/<id>/work` (preferring/alternating to
    `mistral-5-flash` high via Vibe CLI, and Vibe-only when weekly quota is
    < 50%); parallel two-worker runs (weekly quota >= 50% only) use disjoint
    `subteam/<id>/work-helium` and `subteam/<id>/work-vibe`.
  - Non-blocking pipeline: Workers continuously commit increments to their
    work branches and notify Reviewer without pausing. Reviewer pulls and
    audits committed SHAs asynchronously.
- Shared nREPL Async Workflow:
  - Each subteam triad shares an nREPL port/session for fast interactive
    feedback.
  - Reviewer and Workers evaluate pure forms, specs, and properties
    concurrently over nREPL without blocking each other.
  - Code mutations remain strictly version-controlled in git commits on the
    worker branch (`subteam/<id>/work`, `work-helium`, or `work-vibe`).
- Targeted Message Board Etiquette:
  - Structured message tags:
    - `[READY <sha>]` or `[READY <sha> nrepl:<port>]`: Worker signals a new
      commit and optional active nREPL port ready for audit.
    - `[PASS <sha>]`: Reviewer confirms verification passes for that SHA.
    - `[FIX <sha>]`: Reviewer reports required fixes with file and line.
    - `[BLOCK <sha>]`: Reviewer signals critical blocking defect.
    - `[done]`: Final completion signal when all increments pass.
  - Targeted `@mentions`: wake only the specific peer working the handoff.
    Never use `@all` for status updates or routine audits.
  - Compact referencing: cite board message sequence numbers (`#<seq>`)
    instead of quoting message histories.
- Mistral Vibe Worker & Scoped CLI Execution:
  - When `vibe` is installed and `VIBE_SESSION` is unset (never recurse
    inside Vibe), Mistral Vibe (`mistral-5-flash`, project `.vibe/config.toml`)
    serves as the System 1 subagent for `gemini-4-neon-high` (alternative to
    `gemini-helium-high` at >= 50% weekly quota; sole worker below 50%) for
    both code execution and scoped research questions.
  - Worker execution (disjoint owned files only): use `--thinking high
    --max-turns 12 --time-limit 300 --output text --auto-approve --trust`,
    naming exact files and acceptance tests; inspect `git diff` and run
    selective tests before committing `[READY <sha>]` on
    `subteam/<id>/work-vibe` (or `subteam/<id>/work`).
  - Scoped research & checks (read-only): Neon poses a scoped question and
    Vibe answers using `--enabled-tools read_file --max-turns 6
    --time-limit 120 --output text --trust` (omit `edit`/`write_file`;
    inline `rg`/`git diff`/test output, or add `--enabled-tools bash` with
    `--auto-approve` when bounded shell search is needed; add `--thinking high`
    for subtle edge-case or invariant audits).
  - If `vibe` is unavailable, `VIBE_SESSION=1`, or `vibe -p` exits non-zero
    (`1`/`2`/`3`), note the exit code instead of retry-looping: when weekly
    quota >= 50%, fall back to `gemini-helium-high` (or direct subagent
    execution); when weekly quota < 50%, halt and report the blocker rather
    than switching to `gemini-helium-high`.
- Ultimate Review Gate:
  - Prior to merging to trunk or finishing high-stakes deliveries, final
    verification must run through a heterogeneous multi-model panel.
  - Swarm panel: employ Pro models from diverse model families (e.g.,
    Gemini 4 Carbon (Medium), Claude Opus 5.5, and GPT-OSS 120B) to audit
    logic, security, and architectural soundness from contrasting perspectives.
  - Simplicity scoring: panel members must compute and report the Simplicity
    Score (0-100, gate >= 80/100), blocking any code with unnecessary braids or
    hidden coupling.

## 4. Graphics and UI Wireframes

Whenever graphics, terminal displays, dashboards, or UI designs are
illustrated:
- Require explicit ASCII-art wireframes to visualize screen layouts,
  element hierarchies, and component placements.
- Ensure all ASCII diagrams conform strictly to the 80-character line width
  boundary.
- Use structured box-drawing characters or standard ASCII symbols (`+`, `-`,
  `|`, `[ ]`, `( )`) for clarity and deterministic rendering across terminals.

## 5. Readability & AST Code Limits

To maintain codebase readability and prevent bloated or complected code units,
all Clojure and Python source code must comply with AST-verified limits:
- Function length limit: maximum 20 lines of code per function definition
  (`defn`, `defn-`, `fn` in Clojure; `def`, `async def` in Python).
- File/module limit: maximum 500 lines per namespace or module file.
- Anti-golfing mandate: strictly forbid semicolon-chained Python statements,
  multi-top-level forms packed onto a single line, or dense multi-statement
  one-liners. Code must remain unrolled, explicit, and human-readable.
- Formatter precedence: always format Clojure code with `cljfmt` prior to
  evaluating AST or LSP static checks (`clj-kondo`, `clojure-lsp`,
  Python `ast`).
- Line length soft limit: 80 characters per line maximum (emits warnings;
  formatting is strongly enforced without breaking non-fatal builds).
- Lifecycle enforcement: automated via Antigravity hooks (`hooks.json` and
  `hooks/check_code_limits.py`) gating file edits and commit commands.

## 6. Problem-Solving & Skeptical Auditing

Activate the `problem-solving` skill for non-trivial debugging, design, and
root-cause analysis: pair George Polya's 4-step heuristics (*How to Solve It*)
with Dr. Steven Novella's cognitive bias and logical fallacy checks (*Skeptics'
Guide to the Universe*) to prevent premature conclusions.

## 7. Mistral Vibe CLI Delegation

Activate the `mistral-vibe` skill whenever running scoped codebase, docs,
diff, log, invariant, or web research, cross-file lookups, second-opinion
audits, or bounded code editing, implementation, refactoring, and selective
test runs in disjoint owned files—whenever `vibe` is installed and
`VIBE_SESSION` is unset—to delegate work to the Mistral Vibe CLI (`vibe -p`,
defaulting to `mistral-5-flash`). Verify cited evidence, `git diff`, and
selective tests before committing or acting on the output.
