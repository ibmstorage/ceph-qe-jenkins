# Copilot Instructions — ceph-qe-jenkins

Jenkins configuration-as-code for the IBM Storage Ceph QE lab: Job DSL (`jobs/`), pipeline Jenkinsfiles (`jobs/pipelines/`), a Jenkins shared library (`vars/`, `src/main/groovy/cephJobLib/`), and YAML test-suite metadata (`metadata/`).

Before reviewing, generating, or approving changes, read these documents:

1. **[docs/code-review.md](../docs/code-review.md)** — the shared review checklist for this repository (human and AI reviewers alike). Apply it to every change.
2. **[CONTRIBUTING.md](../CONTRIBUTING.md)** — commit message format (Conventional Commits + DCO `Signed-off-by`), pre-commit setup, and per-area conventions.
3. **[docs/architecture.md](../docs/architecture.md)** — pipeline patterns, shared library, manifest repo, and how the scalability pipeline deviates from the parallel template.
4. **[docs/scripts.md](../docs/scripts.md)** — what each script in `scripts/` does and which shared step calls it.
5. **[CLAUDE.md](../CLAUDE.md)** — the equivalent guidance used by Claude Code; kept in sync with the documents above.

Key rules (enforced by hooks/CI, full list in the code-review guide):

- Never commit directly to `main`; Conventional Commits with `Signed-off-by:` on every commit.
- Use `def` for all Groovy variables; bind per-suite closure fields before the parallel stage map.
- Test suites are metadata-driven — add suites via `metadata/<release>/<fg>.yaml`, validate with `python3 scripts/validate_metadata.py`.
- Keep `docs/architecture.md`, `docs/scripts.md`, and `CLAUDE.md` in sync with any structural change, in the same commit.
