# Code Review Guide

This document is the shared review checklist for `ibmstorage/ceph-qe-jenkins`. It is written for **both human reviewers and AI coding agents** (Claude Code, GitHub Copilot, Cursor, etc.) so that automated and manual reviews apply the same bar. Agentic tools should load this document before reviewing, generating, or approving changes to this repository.

Companion references: [architecture overview](architecture.md) · [scripts reference](scripts.md) · [CONTRIBUTING.md](../CONTRIBUTING.md) · [CLAUDE.md](../CLAUDE.md)

---

## Ground rules for AI agents

1. **Never commit directly to `main`.** Work on a feature branch; CI and pre-commit hooks block direct pushes.
2. **Every commit must satisfy the message format** — Conventional Commits type prefix, subject ≤ 72 chars, blank line before body, `Signed-off-by:` trailer (DCO). Verify with `scripts/check_commit_msg.sh`.
3. **Never introduce secrets.** Credentials are referenced by Jenkins credential ID or read from the `/secrets/` mount; no keys, tokens, or passwords belong in git.
4. **Run the local checks before proposing a change:**
   ```bash
   python3 scripts/validate_metadata.py        # if metadata/ changed
   ruff check scripts/ && ruff format --check scripts/   # if scripts/*.py changed
   pre-commit run                              # changed files only
   ```
5. **Keep docs in sync in the same change:** new/changed pipeline, shared-library step (`vars/`), credential, external system, or script → update the relevant table in [docs/architecture.md](architecture.md), [docs/scripts.md](scripts.md), and [CLAUDE.md](../CLAUDE.md) within the same commit/PR.

---

## Review checklist by change type

### Jenkinsfiles (`jobs/pipelines/*/Jenkinsfile`)

- [ ] Starts with `@Library("ceph-qe-libs@main") _`.
- [ ] **All variables declared with `def`** — implicit globals cause race conditions in parallel stages (Groovy CPS serialisation).
- [ ] Per-suite closure fields are **bound before** the parallel stage map is built (late-binding bug).
- [ ] `options { … }` includes a `timeout()` block and `buildDiscarder` (CI test pipelines: `numToKeepStr: "30"`, `daysToKeepStr: "90"`; minimum for any pipeline: `numToKeepStr: "10"`).
- [ ] Correct agent label: `agents` (IBM Cloud CI) · `agents-aws` (AWS CI) · `infra` (sync/maintenance) · `agents-interop` (ODF/FDF interop).
- [ ] `git push` / external commands wrapped in try-catch; the build fails explicitly on push failure; `retry(3)` on network operations.
- [ ] `cleanupCluster()` runs in a `finally` block so resources are destroyed on failure.
- [ ] `post { always }` calls `publishTestResults(…)`.
- [ ] **Scalability pipeline exception:** `jobs/pipelines/scalability_ci/Jenkinsfile` executes suites **sequentially** on purpose (cloud resource quota). Do not "fix" the `catchError` loop into `parallel()`.

### Job DSL (`jobs/*.groovy`)

- [ ] Job definition added/updated here **and** the seed job re-run after merge — jobs are never created manually in the Jenkins UI.
- [ ] Parameter choices are validated against what the Jenkinsfile actually consumes (typos silently break parameterised builds).

### Shared library steps (`vars/*.groovy`)

- [ ] Entry point is `def call(Map parameters)`; mandatory parameters validated at the top by throwing `RuntimeException` (not `error()`).
- [ ] No hardcoded configuration values — constants belong in `src/main/groovy/cephJobLib/*Configs.groovy`.
- [ ] Keep the leading comment block documentation in sync with the step's actual parameters.

### Metadata (`metadata/<release>/<fg>.yaml`)

- [ ] `python3 scripts/validate_metadata.py <changed-files>` passes.
- [ ] Suite `name` unique within its job key (duplicates silently overwrite each other in the stage map).
- [ ] `suite:` and `global-conf:` are non-empty paths relative to the cephci repo, and reference **this release's** directories (no `conf/squid/` inside `tentacle/`).
- [ ] `build` ∈ {`rh`, `ibm`, `upstream`}; `platform` ∈ {`rhel-8`, `rhel-9`, `rhel-10`}; cloud keys ∈ {`ibmc`, `aws`}.
- [ ] `inventory` (where used, e.g. `scalability.yaml`) is cloud-keyed with platform sub-keys; entries exist for every platform the suite declares.

### Python scripts (`scripts/*.py`)

- [ ] Ruff lint and format clean.
- [ ] CLI interface changes are backward-compatible or **all callers updated in the same change** — `vars/` steps invoke these scripts by command line; a changed flag breaks pipelines at runtime, not at build time.
- [ ] Machine-readable output (e.g. `fetchTestSuites.py` JSON, `fdf-catalog.sh`/`ocs-build.sh` pull specs) stays on **stdout**; diagnostics only on **stderr**.
- [ ] Fail loudly with a clear message and non-zero exit on invalid input (see `fetchTestSuites.py`'s version-parse handling).

### Documentation (`docs/`, `CLAUDE.md`, `README.md`)

- [ ] Claims verified against the code/pipeline the doc describes — stale docs are treated as bugs.
- [ ] New pipeline/step/script/credential/external system reflected in the relevant tables (see Ground rules #5).
- [ ] File-path references are valid relative links.

---

## Commit message types quick reference

| Type | Use for |
|---|---|
| `feat` | New test suite, pipeline, or job definition |
| `fix` | Bug fix in a pipeline, shared-library step, or metadata file |
| `docs` | Documentation-only changes |
| `refactor` | Code change, no bug fix or feature |
| `chore` | Build tooling, dependency updates, CI config |
| `test` | Test scripts inside `scripts/` |
| `ci` | Jenkins job definitions or Jenkinsfiles |
| `style` | Formatting/whitespace only |
| `revert` | Reverting a prior commit |

Full rules and DCO workflow: [CONTRIBUTING.md](../CONTRIBUTING.md).
