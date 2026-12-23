# Asynchronous Subteams and Git Architecture

This guide details the topology, branching strategy, shared nREPL workflow,
and non-blocking Git mechanisms that enable high-velocity multi-agent swarms.

## 1. Rationale for Subteam Triads

Complex software engineering tasks stall when a single agent alternates
between authoring code and self-critiquing, or when multiple agents attempt
to modify identical files simultaneously.

To optimize token efficiency, parallelism, and wall-clock latency, agents
form 3-agent System 1 (fast) + System 2 (slow) subteam triads:
- **Worker 1 / Executioner — System 1 / Fast** (`gemini-helium-high`):
  Native Antigravity subagent optimized for rapid generation, refactoring,
  and test writing (used only while weekly Gemini quota >= 50%). Authors
  focused increments and atomic Git commits.
- **Worker 2 / Executioner — System 1 / Fast** (`mistral-5-flash` high):
  Mistral Vibe CLI worker (`vibe -p --thinking high`) acting as an
  alternative to `gemini-helium-high` — and the **sole** System 1 worker
  once weekly Gemini quota < 50% — for the `gemini-4-neon-high` reviewer
  when `vibe` is installed and `VIBE_SESSION` is unset.
- **Reviewer / Auditor — System 2 / Slow** (`gemini-4-neon-high`):
  Optimized for deep architectural reasoning, edge-case detection, and
  property verification. Always calls Vibe as a subagent to execute code or
  research scoped questions (Neon asks; Vibe answers and executes), then
  audits committed SHAs without interrupting authoring.

This triad pairs two interchangeable low-latency workers (Vibe-only below
50% weekly quota) with deliberate scrutiny, reducing Gemini token burn
while preventing cognitive drift and costly synchronous bottlenecks.

## 2. Git Share Topology (`workspace: "share"`)

Never allow parallel agents to operate within a shared working directory
(`workspace: "inherit"`). Doing so causes:
- Interleaved uncommitted edits that break build harnesses.
- Index locking collisions during simultaneous Git commands.
- Lost updates and race conditions during file overwrites.

### The Share Mechanism
When spawning agents with `workspace: "share"`, Antigravity provisions an
isolated Git worktree sharing the same underlying Git repository object
store (`.git` database). This gives each agent:
1. An independent working tree on disk.
2. An isolated Git index (staging area) and `HEAD`.
3. Instantaneous local visibility of committed Git objects and branches.

## 3. Branching Strategy & Lifecycle

Each subteam adopts a standardized branch convention:
- `subteam/<id>/work`: Branch for single-worker runs (prefer/alternate to
  `mistral-5-flash` high via Vibe CLI; Vibe-only when weekly quota < 50%).
- `subteam/<id>/work-helium`: Worker 1 (`gemini-helium-high`) branch when
  both workers execute concurrently (weekly quota >= 50% only).
- `subteam/<id>/work-vibe`: Worker 2 (`mistral-5-flash` high via Vibe CLI)
  branch when both workers execute concurrently.
- `subteam/<id>/review`: Branch where the Reviewer verifies or experiments.

### Worker / Executioner Lifecycle (`gemini-helium-high` & Vibe CLI)
1. Create and switch to the assigned worker branch (`subteam/<id>/work`,
   `work-helium`, or `work-vibe`) from the agreed baseline branch.
2. Implement an incremental unit of functionality or test coverage inside
   owned disjoint files. To reduce Gemini token usage, use Vibe CLI
   (`mistral-5-flash` high) alternatively to `gemini-helium-high` for
   bounded slices or single-worker runs — and **exclusively** once weekly
   Gemini quota < 50% — when `vibe` is installed and `VIBE_SESSION` is
   unset:
   ```sh
   vibe -p "<task, exact owned files, acceptance check>" \
     --thinking high --max-turns 12 --time-limit 300 \
     --output text --auto-approve --trust
   ```
   Reserve `gemini-helium-high` for native Antigravity tools, parallel
   overflow, or fallback only while weekly quota >= 50%. If `vibe` is
   unavailable, `VIBE_SESSION=1`, or exits non-zero (`1`/`2`/`3`), note the
   exit code instead of retry-looping: fall back to `gemini-helium-high`
   only when weekly quota >= 50%; below 50%, stop and report the blocker.
3. Inspect `git diff` and validate locally with selective tests and linters.
4. Create an atomic Git commit:
   ```sh
   git commit -m "feat(module): implement data transformation"
   ```
5. Extract the commit SHA (`git rev-parse HEAD`).
6. Post `@<reviewer> [READY <sha> nrepl:<port>] <files>` to the board.
7. Immediately proceed to the next unit of work without blocking.

### Reviewer Lifecycle (`gemini-4-neon-high`)
1. Maintain or update `subteam/<id>/review` pointing to the Worker's
   latest announced SHA:
   ```sh
   git checkout -B subteam/<id>/review <sha>
   ```
2. Inspect diffs against the prior verified commit:
   ```sh
   git diff <last-pass-sha> <sha>
   ```
3. Run selective property checks or evaluate expressions over nREPL.
4. Always delegate scoped research questions and code execution checks to
   Vibe (when `vibe` is installed and `VIBE_SESSION` is unset). Neon asks
   the scoped question; Vibe answers it read-only (no write tools):
   ```sh
   vibe -p "<scoped question + diff summary>" \
     --enabled-tools read_file \
     --max-turns 6 --time-limit 120 --output text --trust
   ```
   (Use `--thinking high` for subtle edge-case or invariant audits; for
   code execution, pass owned files with `--auto-approve --trust`. Fall
   back to direct review only when weekly quota >= 50% or report blocker
   when weekly quota < 50%.)
5. Validate plugin integrity when modifying plugins:
   ```sh
   agy plugin validate . --strict
   ```
6. If valid, post `@<worker> [PASS <sha>]`.
7. If defects or style violations exist, post `@<worker> [FIX <sha>]`
   identifying exact file paths, line numbers, and required corrections.

## 4. Shared nREPL Async Workflow

To achieve instant feedback loops without waiting for file writes or slow
process initialization, Clojure subteams adopt a shared nREPL workflow:

### Discovery and Connection
- The subteam identifies active nREPL ports using:
  ```sh
  clj-nrepl-eval --discover-ports
  ```
- Workers include the port in handoff messages:
  `[READY <sha> nrepl:<port>]`.

### Concurrent Interactive Evaluation
- Both Workers and the Reviewer connect to the shared nREPL session via:
  ```sh
  clj-nrepl-eval -p <port> "<clojure-code>"
  ```
- Pure functions, malli schemas, and generative property checks are
  evaluated interactively and concurrently over nREPL without contention.
- Because functions and schemas are pure data and pure logic, concurrent
  queries never block each other.
- All persistent source code modifications remain strictly isolated to Git
  commits on the worker branch (`work`, `work-helium`, or `work-vibe`),
  preventing workspace corruption.

## 5. Conflict Avoidance & Blast Radius Management

To guarantee zero merge conflicts and smooth multi-subteam parallelism:
- **Controlled Blast Radius**:
  - Workers must scope every commit to a minimal, explicit blast radius.
  - Modifications must stay confined to disjoint files and modules owned by
    the subteam and assigned worker; never introduce silent cross-cutting
    edits.
  - Small, atomic diffs ensure reviewer comprehension and rapid turnaround.
- **Dynamic Subteam Scaling**: Spin up as many subteam triads as the task
  warrants (`alpha`, `beta`, `gamma`, `delta`, ... — not capped at two),
  provided the partition is clean: disjoint file ownership per subteam and
  per worker, shared contracts frozen before parallel edits, isolated
  `workspace: "share"` worktrees, and wave batching if live-worker limits
  apply.
- **Strict File Ownership**: Subteams (and Worker 1 vs Worker 2 inside a
  triad) must be assigned disjoint sets of files. For example, `alpha` owns
  `rules/`, `beta` owns `skills/foo/`, `gamma` owns `skills/bar/`, and
  `delta` owns `tests/`.
- **Read-Only Peer References**: If Subteam A needs functionality written by
  Subteam B, it imports or references the agreed contract without editing
  Subteam B's files.
- **Atomic Squashing & Rebase**: When a subteam completes all increments, its
  feature branch is rebased cleanly on top of the main trunk prior to final
  integration.

## 6. Non-Blocking vs Synchronous Throughput

In traditional synchronous workflows, an author must pause and wait for code
review before starting subsequent tasks. If review takes $T_{rev}$ and authoring
takes $T_{auth}$, sequential turnaround time for $N$ tasks scales as:
$$T_{sync} = N \times (T_{auth} + T_{rev})$$

Under the non-blocking pipeline pattern, the Executioner continues authoring
step $k+1$ while the Reviewer verifies step $k$:
$$T_{async} \approx \max(N \times T_{auth}, N \times T_{rev}) + T_{latency}$$

For empirical measurements and mathematical modeling comparing synchronous
ping-pong to pipelined asynchronous subteams:
- Benchmark execution script:
  [benchmark_async_vs_sync.py](../scripts/benchmark_async_vs_sync.py)
- Full benchmark report and data:
  [benchmark-report.md](./benchmark-report.md)
