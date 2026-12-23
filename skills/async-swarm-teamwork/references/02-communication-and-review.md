# Communication Protocols and Review Gates

This reference specifies message board etiquette, structured signaling tags,
selective testing procedures, and the multi-family Pro Ultimate Review Gate.

## 1. Message Board Communication Etiquette

The shared message board is broadcast to all swarm members. Every post consumes
context tokens across every agent that reads it. Careless chatter stalls swarms
and exhausts token budgets.

### Non-Negotiable Rules
1. **Targeted Doorbell Mentions**:
   - Always address the exact agent whose action is required (`@sw-review`).
   - Mentioning an agent wakes it from `swarm_wait`. Never tag peers who do not
     need to act on the message.
2. **Strict Prohibition on `@all`**:
   - Never post `@all` for status updates, routine handoffs, or check-ins.
   - Reserve `@all` solely for project-wide blockers or global state shifts.
3. **Reference by Sequence Number (`#<seq>`)**:
   - Reference prior messages using their sequence number (e.g., "per #14").
   - Do not quote or re-post large message blocks.
4. **No Empty Greetings or Acknowledgments**:
   - Never post "hello", "ready", "understood", or "working on it".
   - Every post must deliver a concrete state change, question, or result.

## 2. Structured Signaling Protocol

All agent handoffs utilize standardized uppercase tags:

- `[READY <sha>]` or `[READY <sha> nrepl:<port>]` (Worker -> Reviewer):
  Payload: `<sha> [nrepl:<port>] <files>`. Increment committed and optional
  active nREPL port broadcast for rapid interactive audit.
- `[PASS <sha>]` (Reviewer -> Worker):
  Payload: `<sha> <summary>`. Commit verified and passed all checks.
- `[FIX <sha>]` (Reviewer -> Worker):
  Payload: `<sha> <details>`. Commit rejected; fixes required.
- `[BLOCK <sha>]` (Reviewer -> Worker):
  Payload: `<sha> <reason>`. Critical issue blocking progression.
- `[done]` (Any -> Swarm/Coordinator):
  Payload: `<summary>`. Final task completion signal.

### Lifecycle of an Increment
```text
Worker (Helium High / Vibe Flash-High)      Reviewer (Neon High)
     |                                        |
     |--- [READY <sha> nrepl:<port>] -------->|  (Wakes & runs selective tests)
     |                                        |  (Evaluates forms over nREPL)
     | (authors next feature on work branch)  |--- [PASS <sha>] ------> Audited
     |                                        |
     |                                        |--or--
     |                                        |
     |<- [FIX <sha>] -------------------------|  (Queues amendment)
```

## 3. Selective Testing and Reviewer Audit Criteria

### Selective Test Execution Policy
Running full test suites or cold-boot runners on every single commit creates
severe development bottlenecks.
- **Fast Iteration**: Enforce selective test runs during incremental authoring:
  - In Clojure: evaluate single `deftest`, `defspec`, or schema checks over
    nREPL (`clj-nrepl-eval -p <port> "(run-test specific-var)"`).
  - In Python: execute targeted test paths (e.g., `pytest path::test_fn`).
- **Review Gates**: Full test suites, extensive property iterations (e.g.,
  1000+ generative runs), and `agy plugin validate . --strict` are reserved for
  pre-merge sign-off and the Ultimate Review Gate.

### Non-Breaking Design & Consumer Contract Testing
Systems must evolve strictly via accretion (Rich Hickey's *Spec-ulation*):
- **Provide More, Require Less**: Never mutate, remove, or tighten existing
  schema keys or consumer contracts; add optional keys or new dispatches.
- **Contract Tests**: Require targeted consumer/subscriber contract tests
  asserting that legacy subscribers and downstream consumers process evolved
  producer payloads without errors.

### Reviewer Audit Checklist
When reviewing an increment at `<sha>`, the Auditor evaluates:
1. **Line Length & Formatting**: Every line must be $\le 80$ characters.
2. **Functional Idioms**: Plain maps/data structures, pure functions,
   multimethods, schema à la carte, semantic naming.
3. **Property-Based Testing**: Non-trivial modules must include generative
   property tests (`hypothesis` or `test.check`/`malli`).
4. **Interactive REPL Verification**: Validate pure functions and schemas over
   the shared subteam nREPL port when applicable.
5. **Non-Breaking Evolution**: Verify changes evolve via accretion and pass
   consumer/subscriber contract tests.
6. **Simplicity Score Gate**: Compute and report Rich Hickey Simplicity Score
   checking state/time, data/behavior, I/O/logic, mechanism/policy, and module
   decoupling; flag complected code.
7. **Plugin Integrity**: Running `agy plugin validate . --strict` must pass
   without errors.
8. **Neon -> Vibe Delegation (`mistral-5-flash` high)**: When `vibe` is
   available and `VIBE_SESSION` is unset, `gemini-4-neon-high` always calls
   Vibe as its subagent to execute code and answer scoped research questions
   (Neon asks; Vibe answers and executes). For read-only research/audits,
   run `vibe -p ... --enabled-tools read_file --thinking high --max-turns 6
   --time-limit 120 --output text --trust` (never enabling `edit` or
   `write_file`; inline `rg`/`git diff` output as needed). Once weekly
   Gemini quota < 50%, do NOT use `gemini-helium-high` (Vibe-only mode).
   Treat Vibe output as advisory evidence and verify findings against real
   diffs and tests.

## 4. The Ultimate Review Gate

Prior to trunk integration or release, deliverables must pass through the
Ultimate Review Gate. This gate ensures verification across diverse reasoning
paradigms by engaging Pro-tier models from distinct provider families.

### The Rich Hickey Simplicity Score Gate
Both subteam reviewers and the multi-family Pro panel must calculate and
report an objective Simplicity Score (0-100) based on *Simple Made Easy*.

The score rates 5 un-complected architectural dimensions (0 to 20 points each,
totaling 0 to 100):
1. **State vs Time** (20 pts): Immutable values and epochal progression; no
   in-place mutation or hidden temporal coupling.
2. **Data vs Behavior** (20 pts): Plain transparent data structures (maps/sets);
   functions operate over data, avoiding class encapsulation braids.
3. **I/O vs Pure Logic** (20 pts): Side-effects and I/O isolated cleanly at
   the system boundaries; computation core consists of pure functions.
4. **Mechanism vs Policy** (20 pts): General-purpose mechanisms decoupled from
   specific domain policies, enabling open composition.
5. **Module Decoupling** (20 pts): Clean, acyclic module dependencies without
   back-channel or circular imports.

A minimum Simplicity Score of 80/100 with no zero scores in any dimension is
mandatory for passing the Ultimate Review Gate. Any braided or complected code
is returned with a `[FIX <sha>]` tag for un-braiding and simplification.

### Multi-Family Review Panel
A single model family may suffer from shared blind spots, hallucination
patterns, or stylistic biases. The panel brings together:
- **Google Gemini Family** (e.g., `gemini-4-carbon-medium` / Pro):
  Deep systemic context, tool integration, and schema verification.
- **Anthropic Claude Family** (e.g., `claude-opus-5.5`):
  Nuanced safety, formal logical reasoning, and refactoring rigor.
- **Open-Weights / GPT Family** (e.g., `gpt-oss-120b`):
  Independent algorithmic verification and adversarial invariant checks.

### Review Panel Execution Flow
1. **Branch Consolidation**: All passing increments on worker branches
   (`subteam/<id>/work`, `work-helium`, `work-vibe`) are squashed or rebased
   to a candidate branch.
2. **Parallel Dispatch**: The swarm coordinator spawns panel auditors across
   each model family to independently review the complete diff.
3. **Exhaustive Validation**: Run the complete, non-selective test suite and
   property generators across all modules.
4. **Synthesis & Quorum**:
   - Each model submits an audit verdict.
   - Any consensus discrepancy triggers an investigation.
   - All tests, property suites, and strict plugin validations must pass
     unanimously before merging to `main`.
