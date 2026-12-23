# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## What this repo is

Jenkins configuration-as-code for the IBM Storage Ceph QE lab. It contains Job DSL definitions, pipeline Jenkinsfiles, a Jenkins shared library, and YAML test-suite metadata. There is no application to build or unit-test here — the "runtime" is a Jenkins controller whose jobs are generated from this repo, and whose test execution is delegated to the external `red-hat-storage/cephci` framework.

`docs/architecture.md` is the authoritative deep-dive; keep it in sync when changing structure (new pipeline, shared step, credential, or external system → update the relevant table there in the same commit).

Shared references for reviewers and AI tools:

- **`docs/code-review.md`** — the review checklist to apply before proposing or approving any change; also loaded via `.github/copilot-instructions.md` and `.cursor/rules/code-review.mdc` so every agentic IDE applies the same bar.
- **`docs/scripts.md`** — purpose, CLI, and calling shared-library step for every script in `scripts/`.

## Commands

```bash
# Validate test-suite metadata (required before committing metadata changes)
python3 scripts/validate_metadata.py metadata/<release>/     # a release dir
python3 scripts/validate_metadata.py metadata/tentacle/rbd.yaml  # or specific files

# Commit message format + DCO check (same checks as the pre-commit commit-msg hook)
scripts/check_commit_msg.sh <path-to-commit-msg-file>

# Lint/format Python helper scripts (ruff runs on scripts/*.py)
ruff check scripts/
ruff format --check scripts/

# Pre-commit (config lives in the submodule external/github.ibm.com/jenkins/.pre-commit-config.yaml)
pre-commit run                 # changed files only
pre-commit run --all-files
```

## Commit and PR rules (enforced by hooks and CI)

- Conventional Commits, subject ≤ 72 chars, body separated by a blank line: `<type>(<scope>): <description>` with types `feat|fix|docs|refactor|chore|test|ci|style|revert`.
- Every commit needs a `Signed-off-by:` trailer (DCO) — use `git commit --signoff`.
- Never commit directly to `main`; work on a feature branch, PR requires review, squash-merge preferred.

## Architecture

### The shared six-stage pipeline pattern

Every CI test pipeline (BVT, sanity, regression, upgrade, scalability, etc.) in `jobs/pipelines/<job>/Jenkinsfile` follows the same template:

```
Validate → generateJobConfigs(job: "…")
Setup    → setupCephCiRepo(…)          # clone cephci, create Python venv, inject creds
Fetch    → fetchTestSuites(…)          # reads metadata YAML via scripts/fetchTestSuites.py
Stages   → build { suiteName → closure } map (bind per-suite fields BEFORE the parallel map)
Execute  → parallel(testSuitesMap)     # each closure: execTestSuites() … finally cleanupCluster()
Post     → publishTestResults(…)       # Report Portal, Google Sheets, COS, email
```

**Exception — scalability pipeline** (`jobs/pipelines/scalability_ci/Jenkinsfile`, job `scalability/<release>-scale-testing`): the Execute stage runs suites **sequentially**, not via `parallel()` — scale clusters exceed the cloud resource quota when provisioned concurrently. Each suite runs under `catchError(buildResult: "FAILURE")`, so a failure doesn't stop the remaining suites. The `SCALE_COMPONENT` parameter is passed to `fetchTestSuites` as the job key, selecting one component section (`cephadm_agent`, `nfs`, `rgw`) of `metadata/<release>/scalability.yaml`; per-suite cloud→platform-keyed `inventory` in metadata overrides the default inventory, and `global-conf` falls back to the component-level `metadata.global-conf`.

Test suites are **metadata-driven, never hardcoded**: `fetchTestSuites()` runs `scripts/fetchTestSuites.py`, which reads `metadata/<release>/<fg>.yaml` and filters by platform, build type, cloud, and tags. Adding/removing a test suite is a metadata YAML change, not a Jenkinsfile change.

### The manifest repo as shared state

`ibmstorage/qe-ceph-manifest` is the state store between pipelines. `generateJobConfigs` reads build info from it at pipeline start; the `listener` and sync pipelines write new builds to it; `updateBvtResults`/`updateSanityResults` promote passing builds from `nightly` to `stable`. Access it through the `readFromManifest`/`writeToManifest`/`syncBuildInfoToGithubManifest` shared steps, not ad-hoc git commands.

### Job DSL / seed mechanism

Jobs are never created by hand. `jobs/seed.groovy` (freestyle `seed` job) runs Job DSL over every `jobs/*.groovy` file; each of those defines a `generate_jobs(data)` helper called once per Ceph release and then iterates `pipelineJob(name)` pointing at `jobs/pipelines/<name>/Jenkinsfile`. Consequences:

- Adding a new Ceph release = copy `metadata/<previous>/`, fix cross-release paths, add `generate_jobs(...)` calls in the relevant `jobs/*.groovy` files, validate, then re-run the seed job in Jenkins (see CONTRIBUTING.md "Adding a new Ceph release" for the full checklist).
- After merging changes to `jobs/*.groovy`, the seed job must be re-run to regenerate jobs.

### Shared library (`vars/` and `src/main/groovy/cephJobLib/`)

This repo *is* the `ceph-qe-libs@main` global shared library; every Jenkinsfile starts with `@Library("ceph-qe-libs@main") _`.

- `vars/<stepName>.groovy` exposes a callable step; entry point must be `def call(Map parameters)`.
- Validate mandatory params at the top of `call()` by throwing `RuntimeException` (not `error()`).
- Configuration constants (registry hosts, repo URLs, venv paths, project names) live in `src/main/groovy/cephJobLib/*Configs.groovy` — reference them instead of hardcoding values.

### Agent labels

`agents` (IBM Cloud CI), `agents-aws` (AWS CI), `infra` (sync/seed/maintenance), `agents-interop` (ODF/FDF interop). The controller runs zero executors; everything runs on these remote agents.

### External submodule

`external/github.ibm.com/jenkins` is the IBM-internal mirror holding `casc.yaml` (JCasC controller config, kept internal for SAML details) and the pre-commit config. The main repo has no `casc.yaml` at its root — don't try to "fix" that.

## Conventions that matter for correctness

- **Groovy late binding**: always use `def` for variables in Jenkinsfiles and `vars/` steps; implicit globals cause race conditions in parallel stages. Bind per-suite closure fields before building the parallel map.
- **Metadata rules** (validated by `scripts/validate_metadata.py`): suite `name` must be unique within a job-key; `suite:` and `global-conf:` are required paths relative to the cephci repo; `global-conf` must not reference a different release directory (no `conf/squid/` inside `tentacle/` metadata); allowed `build` values are `rh|ibm|upstream`, `platform` values `rhel-8|rhel-9|rhel-10`, cloud keys `ibmc|aws`.
- **Per-suite `custom-config`** in metadata is passed to `execTestSuites` as `--custom-config key=value` for that suite only (e.g. `enable-fips-mode: true`); metadata-driven CI jobs don't expose these as Jenkins parameters.
- **New pipeline checklist** (CONTRIBUTING.md): add a `timeout()` block, pick the right agent label, set `buildDiscarder` (≥ `numToKeepStr: "10"`; CI test pipelines use `30`/`90`), wrap `git push` in try-catch and fail the build on push failure, and add the Job DSL definition in `jobs/*.groovy`.
