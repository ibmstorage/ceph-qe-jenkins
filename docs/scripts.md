# Scripts Reference

Helper scripts in [`scripts/`](../scripts/) support the Jenkins pipelines and local developer workflow. Most are invoked by shared-library steps in [`vars/`](../vars/) rather than called directly by Jenkinsfiles; the table below maps each script to its caller.

| Script | Language | Called by | Purpose |
|---|---|---|---|
| [`check_commit_msg.sh`](../scripts/check_commit_msg.sh) | Bash | pre-commit `commit-msg` hook | Enforce Conventional Commits + DCO sign-off |
| [`validate_metadata.py`](../scripts/validate_metadata.py) | Python | pre-commit `validate-metadata` hook; manual | Validate test-suite metadata YAML |
| [`fetchTestSuites.py`](../scripts/fetchTestSuites.py) | Python | `fetchTestSuites` shared step | Select suites from metadata for a pipeline run |
| [`updateResultsDir.py`](../scripts/updateResultsDir.py) | Python | `publishTestResults` shared step | Build the Report Portal payload directory |
| [`xunit2gsheet.py`](../scripts/xunit2gsheet.py) | Python | `publishTestResults` shared step | Publish xunit results to Google Sheets |
| [`fdf-catalog.sh`](../scripts/fdf-catalog.sh) | Bash | `resolveFdfCatalog` shared step | Resolve the latest IBM FDF catalog index image |
| [`ocs-build.sh`](../scripts/ocs-build.sh) | Bash | `resolveOdfDevCatalog` shared step | Resolve the Konflux ODF catalog index image |
| [`patch-ceph-interop-config.py`](../scripts/patch-ceph-interop-config.py) | Python | `updateCephInteropConfig` shared step | Patch ceph-interop `configuration.yaml` per build |

Python dependencies for the scripts are pinned in [`requirements.txt`](../requirements.txt) (`docopt`, `gspread`, `google-api-python-client`, …). Ruff lint/format is enforced on `scripts/*.py` by pre-commit.

---

## check_commit_msg.sh

Commit message format checker, called by the pre-commit `commit-msg` hook with the path to the commit message file as its sole argument. Enforces the rules described in [CONTRIBUTING.md](../CONTRIBUTING.md#commit-message-format): non-empty subject ≤ 72 characters, blank second line, Conventional Commits type prefix (`feat|fix|docs|refactor|chore|test|ci|style|revert`), and at least one `Signed-off-by: Name <email>` trailer. Exits non-zero on any violation.

```bash
scripts/check_commit_msg.sh <path-to-commit-msg-file>
```

## validate_metadata.py

Validates metadata YAML files under `metadata/`. Checks YAML syntax, recognised job keys, required suite fields (`suite`, `global-conf`), allowed `build`/`platform`/`cloud`/`vm-size` values, cross-release path leaks (e.g. `conf/squid/` inside `tentacle/` metadata), and duplicate suite names within a job section. Exit code 0 = pass, 1 = errors found; warnings never fail the check.

```bash
python3 scripts/validate_metadata.py                          # all files under metadata/
python3 scripts/validate_metadata.py metadata/tentacle/rbd.yaml   # specific files
python3 scripts/validate_metadata.py --warn-only metadata/    # audit mode, always exit 0
```

## fetchTestSuites.py

Reads `metadata/<release>/<fg>.yaml` and emits a JSON structure of suites to run, filtered by platform, build version, build type, cloud, and tags. This is the engine behind the metadata-driven suite selection described in the [architecture overview](architecture.md#shared-pipeline-pattern) — Jenkinsfiles never hardcode suites.

```bash
python3 scripts/fetchTestSuites.py \
    --build <ceph-version> \     # e.g. 9.2
    --fg <fg> \                  # feature group / metadata file name
    --job <job-key> \            # job key: top-level YAML key (bvt, sanity, …) or a component key (cephadm_agent, nfs, rgw)
    --platform <rhel-version> \  # rhel-8 | rhel-9 | rhel-10
    --cloud <cloud> \            # ibmc | aws
    [--build-type <rh|ibm>] \    # optional build-type filter
    [--tag <tag>]... \           # optional tag filter (repeatable)
    [--output <file>]            # optional output file; default: JSON on stdout
```

Resolution order for per-suite values: suite-level entries first, then the job-level `metadata` block (`globalConf`, `inventory`, `custom_config`) as fallback. `inventory` and `vm-size` are cloud-keyed maps (with platform sub-keys for inventory). If `--build` is not a valid numeric version when a suite declares `version` filtering, the script exits 1.

## updateResultsDir.py

Builds the Report Portal payload directory (`results/`, `attachments/`, `summary.json`) from the test logs directory and its `xunit.xml`. Called by `publishTestResults` in the pipeline `post` block.

```bash
python3 scripts/updateResultsDir.py \
    --logs <logs-dir> \
    --results-dir <rp-payload-dir> \
    [--results-summary <summary-path>] \
    [--backup <backup-dir>]
```

## xunit2gsheet.py

Parses `xunit.xml` files from the logs directory and updates a Google Sheet with four worksheets: *Properties* (run metadata), *Summary* (per-suite pass/fail counts), *Test Case Status*, and *Test Case Timings*. Authenticates with a Google service account (credentials JSON must be shared with the target sheet).

```bash
python3 scripts/xunit2gsheet.py \
    --version <ceph-version> \        # e.g. 19.2.0-190
    --resultdir <logs-dir> \
    --gsheet <sheet-name> \
    --service-account <credentials.json>
```

## fdf-catalog.sh

Resolves the latest IBM FDF (IBM Fusion Data Foundation) catalog index image for an OCP/ODF minor version, used by the FDF Interop pipeline. Lists tags on `preprod.icr.io/cpopen/isf-data-foundation-catalog` via skopeo and picks the newest by image `Created` time (a plain version sort wrongly prefers stale `v{minor}.999-N` tags). Diagnostics go to stderr; stdout is the machine-readable result.

```bash
scripts/fdf-catalog.sh <version>                     # pull spec on stdout
scripts/fdf-catalog.sh --authfile PATH <version>     # authenticate with a pull secret
scripts/fdf-catalog.sh --tag-only <version>          # tag name only
scripts/fdf-catalog.sh --json <version>              # {"tag":"...","pullSpec":"..."}
```

## ocs-build.sh

Resolves the Konflux ODF catalog index image for an OCS/ODF minor version, used by the ODF Interop pipeline. Default mode paginates Quay for `*.konflux` tags and returns the highest; `--stable` instead reads the digest of the `latest-stable-{minor}.X` rolling tag and matches it against a `*.konflux` tag (falling back to the highest with a warning). Diagnostics go to stderr; stdout is the clean result.

```bash
scripts/ocs-build.sh <version>                  # latest *.konflux (default)
scripts/ocs-build.sh --stable <version>         # match latest-stable digest
scripts/ocs-build.sh --tag-only <version>       # tag name only
scripts/ocs-build.sh --json [--stable] <version>
```

## patch-ceph-interop-config.py

Upserts Jenkins interop build profiles into a per-build `configuration.yaml` for the ceph-interop deployment. Reads the shipped base configuration, patches only the profile keys referenced by the deployment context for this build, and writes a new output file — the checked-out `configs/configuration.yaml` is never modified.

**IBM Cloud profile:** the infra profile (default `qe_eu`) is always rebuilt from `DEFAULT_IBM_QE_EU` in the script, then overlaid with job args (`ibm_region`, `vpc_name`, optional `resource_group`, worker `volume_profile`). A stale checkout value such as `resource_group: qe-infra` cannot win. Related VPC/COS/SSH assets must live under resource group `qe` for the interop Service ID.

```bash
python3 scripts/patch-ceph-interop-config.py \
    <base-configuration.yaml> <patch-args.json> <output-configuration.yaml>

# Unit tests (stdlib unittest; no extra deps):
python3 scripts/test_patch_ceph_interop_config.py
```
