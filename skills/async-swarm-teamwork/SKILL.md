---
name: async-swarm-teamwork
description: >-
  Runbook and patterns for asynchronous, conflict-free multi-agent swarms.
  Covers executioner-reviewer subteams, git share pipelines, shared nREPL
  sessions, selective testing, board etiquette, benchmarking async vs sync
  throughput, and multi-family Pro review gates.
---

# Async Swarm Teamwork Skill

This skill defines the operational runbook and collaboration patterns for
high-throughput, asynchronous agent swarms in Antigravity (`agy`).

## When to Activate

Activate this skill whenever:
- Designing or spinning up a multi-agent swarm with specialized roles.
- Coordinating subteam triads (2 Workers + 1 Reviewer/Auditor).
- Establishing conflict-free Git workflows across parallel workspaces.
- Running non-blocking commit-and-audit verification loops.
- Sharing interactive nREPL evaluation ports across subteam agents.
- Enforcing selective test execution during iterative fast development.
- Calculating Rich Hickey Simplicity Scores to prevent complected braids.
- Benchmarking asynchronous vs synchronous swarm performance.
- Conducting an Ultimate Review Gate using heterogeneous Pro model families.

## Architecture Overview

```text
+---------------------------------------------------------------------+
|                          Coordinator Swarm                          |
+---------------------------------------------------------------------+
        |                                         |
        v                                         v
+---------------------------------+ +---------------------------------+
| Subteam Alpha (Triad)           | | Subteam Beta (Triad)            |
| - Worker 1 (Helium High, Sys 1) | | - Worker 1 (Helium High, Sys 1) |
|   subteam/alpha/work-helium     | |   subteam/beta/work-helium      |
| - Worker 2 (Vibe Flash-Hi, S1)  | | - Worker 2 (Vibe Flash-Hi, S1)  |
|   mistral-5-flash --thinking hi | |   mistral-5-flash --thinking hi |
|   subteam/alpha/work-vibe       | |   subteam/beta/work-vibe        |
|   both commit [READY <sha>]     | |   both commit [READY <sha>]     |
| - Reviewer (Neon High, Sys 2)   | | - Reviewer (Neon High, Sys 2)   |
|   branch: subteam/alpha/review  | |   branch: subteam/beta/review   |
|   audits [PASS|FIX <sha>]       | |   audits [PASS|FIX <sha>]       |
| - Shared subteam nREPL port     | | - Shared subteam nREPL port     |
|   evaluates pure forms async    | |   evaluates pure forms async    |
+---------------------------------+ +---------------------------------+
        |                                         |
        +--------------------+--------------------+
                             v
+---------------------------------------------------------------------+
|                        Ultimate Review Gate                         |
|          Multi-family Pro Panel: Gemini 4 Carbon (Medium),          |
|                  Claude Opus 5.5, and GPT-OSS 120B                  |
+---------------------------------------------------------------------+
```

### 1. Subteam Triads (2 Workers + 1 Reviewer)
- **Worker 1 / Executioner — System 1 / Fast** (`gemini-helium-high`):
  Native Antigravity subagent author. Generates implementations, property
  tests, and granular git commits.
- **Worker 2 / Executioner — System 1 / Fast** (`mistral-5-flash` high):
  Mistral Vibe CLI (`vibe -p --thinking high`) peer worker reporting to the
  `gemini-4-neon-high` reviewer when `vibe` is installed and `VIBE_SESSION`
  is unset.
- **Reviewer / Auditor — System 2 / Slow** (`gemini-4-neon-high`): Deep
  code and schema auditor. Inspects commits from both workers, tests
  properties, and enforces rules.

### 2. Isolated Git Topologies & Shared nREPL Workflows
- Every subteam agent operates in a dedicated working copy
  (`workspace: "share"`), preventing uncommitted collisions.
- Clear branching conventions keep authoring and review decoupled:
  `subteam/<id>/review` for the Reviewer; `subteam/<id>/work` for
  single-worker runs, or disjoint `subteam/<id>/work-helium` and
  `subteam/<id>/work-vibe` when both workers execute concurrently.
- Subteams share a persistent nREPL port/session (`clj-nrepl-eval`) for pure
  form evaluation, schema checking, and REPL-driven development without
  blocking each other.

### 3. Non-Blocking Commit Pipeline & Selective Test Execution
- Each Worker scopes changes to a minimal, explicit blast radius (disjoint
  files per worker, atomic diffs) and commits without blocking.
- Each Worker immediately posts `@<reviewer> [READY <sha> nrepl:<port>]`.
- Changes evolve via accretion (provide more, require less) and enforce
  downstream compatibility via consumer/subscriber contract tests.
- Selective test runs (targeted vars, namespaces, or changed test files) are
  enforced during fast iteration; full-suite execution is reserved for gates.
- The Reviewer audits each SHA asynchronously.

### 4. Mistral Vibe Worker & Scoped CLI Execution (`mistral-5-flash` high)
- When `vibe` is installed and `VIBE_SESSION` is unset, Mistral Vibe serves
  as Worker 2 alongside `gemini-helium-high` for `gemini-4-neon-high`:
  - **Worker execution (disjoint owned files)**: `--thinking high
    --max-turns 12 --time-limit 300 --output text --auto-approve --trust`,
    then verify `git diff` and selective tests before committing.
  - **Checks (read-only)**: `--enabled-tools read_file --max-turns 6
    --time-limit 120 --output text --trust` (inline `rg`/`git diff` output;
    add `--thinking high` for subtle edge-case or invariant audits).
- Never recurse when `VIBE_SESSION=1`; fall back to `gemini-helium-high` (or
  direct execution) on missing `vibe` or exit `1`/`2`/`3`.

### 5. Board Etiquette & Targeted Signaling
- Direct `@mentions` only: wake only the intended recipient.
- Standard protocol tags: `[READY <sha> nrepl:<port>]`, `[PASS <sha>]`,
  `[FIX <sha>]`, `[BLOCK <sha>]`, and `[done]`.
- No `@all` noise for routine status; cite `#<seq>` for message history.

## Detailed Runbooks & References

- Subteams, git shares, nREPL workflow, and conflict resolution:
  See [01-async-subteams-and-git.md](
  ./references/01-async-subteams-and-git.md).
- Messaging protocol, selective tests, Simplicity Gate, and Pro review:
  See [02-communication-and-review.md](
  ./references/02-communication-and-review.md).
- Benchmarking throughput & latency (async pipelined vs synchronous lockstep):
  See the benchmarking harness script:
  [benchmark_async_vs_sync.py](./scripts/benchmark_async_vs_sync.py)
  and the benchmark evaluation report:
  [benchmark-report.md](./references/benchmark-report.md).

## Operational Checklist

1. [ ] Spawn subteam triads (Helium High + Vibe Flash-High + Neon High)
       with `workspace: "share"` and disjoint file ownership.
2. [ ] Check out isolated branches (`work-helium`, `work-vibe`, `review`).
3. [ ] Initialize shared subteam nREPL session if developing Clojure code.
4. [ ] Author code following Rich Hickey functional directives and PBT.
5. [ ] Execute selective tests during rapid inner loop iteration.
6. [ ] Make granular commits and broadcast `[READY <sha>]` to reviewer.
7. [ ] Triage reviewer feedback (`[FIX <sha>]`) and apply amendments.
8. [ ] Audit Simplicity Score (state/time, data/logic, decoupling >= 80/100).
9. [ ] Convene heterogeneous multi-model Pro panel for the Ultimate Review.
10. [ ] Validate full test suites and plugin (`agy plugin validate . --strict`).
