---
name: gemini-notebook
description: >-
  Babashka CLI and pure client for Google Gemini Notebook (formerly
  NotebookLM) via the official remote MCP server
  (https://notebook.googleapis.com/mcp) and REST resumable UploadSource API
  (https://notebook.googleapis.com/upload/v1). Supports creating, listing,
  and renaming notebooks, ingesting URLs/YouTube/text/Markdown, and
  uploading files up to 4 MiB via MCP or 200 MiB via REST resumable upload.
file_names:
  - scripts/gemini_notebook.clj
  - scripts/gemini_notebook_rest.clj
  - scripts/test_gemini_notebook.clj
---

# Gemini Notebook Helper Skill

Use the zero-dependency Babashka scripts under `scripts/` to interact with
Google's official Gemini Notebook API (Public Preview).

## Capabilities and Current Limits

- **MCP tools (`scripts/gemini_notebook.clj`)**: `list_notebooks`,
  `get_notebook`, `create_notebook`, `update_notebook`, `list_sources`,
  `get_source`, `create_source` (web URL, YouTube, plain text, Markdown),
  and `upload_source` (base64, `<= 4 MiB`).
- **REST resumable upload (`upload-rest`)**: two-step streaming upload via
  `scripts/gemini_notebook_rest.clj` for supported files up to `200 MiB`.
  Step 2 intentionally omits the `Authorization` header per Google docs.
- **Public Preview limits**: personal Google Accounts only (Workspace
  accounts return `403 WORKSPACE_ACCOUNT_NOT_SUPPORTED`). The account must
  have signed in to `https://notebook.google.com` at least once. API keys
  are rejected. Querying/asking a notebook, deleting notebooks/sources,
  Drive URL sources, and artifact generation remain on Google's roadmap.

## Local Authentication Setup

Print exact local commands (`notebook.googleapis.com` requires user
confirmation before enabling on a GCP project):

```sh
bb skills/gemini-notebook/scripts/gemini_notebook.clj \
  setup-cmds YOUR_PROJECT_ID
```

Note: `gcloud auth application-default print-access-token` tokens expire
after 1 hour. In remote sandboxes without interactive OAuth, use
`--dry-run` to inspect redacted requests safely.

## Common Commands

```sh
GN=skills/gemini-notebook/scripts/gemini_notebook.clj
bb "$GN" tools --dry-run
bb "$GN" list --project YOUR_PROJECT_ID
bb "$GN" create "Research Notes"
bb "$GN" rename NB_ID "Updated Title"
bb "$GN" add-url NB_ID "Docs" "https://ai.google.dev/gemini-api/docs"
bb "$GN" add-text NB_ID "Notes" ./notes.md
bb "$GN" upload NB_ID ./small.pdf
bb "$GN" upload-rest NB_ID ./large.pdf --dry-run
bb "$GN" mcp-config --project YOUR_PROJECT_ID
```

## Verification

Run unit, open-map contract, and `clojure.test.check` PBT tests:

```sh
bb -cp skills/gemini-notebook/scripts -e \
  "(require 'test-gemini-notebook '[clojure.test :as t]) \
   (let [r (t/run-tests 'test-gemini-notebook)] \
     (when (or (pos? (:fail r)) (pos? (:error r))) (System/exit 1)))"
```
