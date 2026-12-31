# Release and Operations QA — Bounded Read-Only Review

- **Parent run:** `QA_PLATFORM_20261230_085314`
- **Attempt:** `release-ops-20261230-0931-01`
- **Review time:** 2026-12-30 (local repository and GitHub metadata review)
- **Expected source commit:** `5aff9836d25baf86acba3db2dd2fdfa7f50aec5`
- **Expected source fingerprint:** `0954919803CD3A029043FA1B110AC5C4BE2E3BC25F84AFE1D07EE3F3D7F586D7`
- **Disposition:** **NO-GO**

## Executive result

The local HEAD, upstream branch pointer, parent run manifest, and successful
PR CI runs identify the requested commit. The current worktree is not clean,
however, and is not an immutable release candidate. PR CI success is useful
commit-scoped evidence only: it does not establish a signed/reproducible
release artifact or certify the uncommitted worktree.

Current GitHub settings evidence confirms that required release controls are
not configured as required by `.github/BRANCH-AND-DEPLOYMENT-POLICY.md`:
the active promotion ruleset has no required reviewer, does not dismiss stale
reviews, does not require the latest-push approval, and requires only the
`Branch Promotion Policy` status. The `prod` Environment has no protection
rules or deployment-branch restriction. These are current observed
configuration gaps, not inferences from workflow YAML.

Physical-device acceptance, representative data-bearing restore, approved
and measured RTO/RPO, live production configuration, and exact signed artifact
provenance remain unverified. The authoritative dated release-readiness
decision (2026-12-26) remains **NO-GO** and none of its relevant open blockers
is resolved by this run.

No application environment was accessed, no workflow was triggered, no
deployment or recovery action was performed, and no secret values were read.
This was a bounded repository, GitHub Actions, GitHub ruleset/Environment
metadata, and existing-evidence review.

## Current-run identity and CI

| Check | Result | Evidence |
|---|---|---|
| Local commit identity | **PASS** | `HEAD` is the requested SHA; branch is `functional-review`, tracking `origin/functional-review`, with zero ahead/behind. |
| Remote branch identity | **PASS** | GitHub branch metadata reports `functional-review` at the same SHA and `protected: false`. This is a feature branch, not a protected promotion target. |
| Clean immutable candidate | **FAIL** | The worktree has 16 modified tracked files and 43 untracked paths, including work in progress and parent-run evidence. A clean candidate is not established. |
| Source fingerprint | **BLOCKED** | The parent `run-manifest.json` records the requested fingerprint, and the Mobile QA report says it matched the run manifest/preflight. This reviewer did not independently recompute the fingerprint for the current dirty tree; the recorded fingerprint cannot certify those working-tree edits. |
| Exact-commit PR CI | **PASS, LIMITED** | All listed Actions runs have head SHA `5aff9836d25baf86acba3db2dd2fdfa7f50aec5` and event `pull_request`. |
| Signed release artifact provenance | **BLOCKED** | The reviewed exact-commit CI is validation/debug CI, not evidence tying an exact signed production artifact and binary hash to this candidate. |

Successful checks for the exact commit:

- [PR Validation Pipeline — run 52760020439](https://github.com/Bakaroo-Technology-Solutions/bingo-platform/actions/runs/52760020439):
  backend compile/test/package, Admin install/lint/tests/build/Gateway browser
  E2E, website check/link/build, and repository OSV scan jobs all succeeded.
- [Bingo Payment Gateway Android CI — run 52760020562](https://github.com/Bakaroo-Technology-Solutions/bingo-platform/actions/runs/52760020562):
  debug variants, lint/unit tests, local-flavor emulator instrumentation, and
  Gateway OSV jobs succeeded. Emulator CI is not company-device acceptance.
- [Bingo Player Flutter CI — run 52760019993](https://github.com/Bakaroo-Technology-Solutions/bingo-platform/actions/runs/52760019993):
  Flutter 3.41.0 and 3.47.7 validation jobs succeeded.
- [Branch Promotion Policy — run 52760019969](https://github.com/Bakaroo-Technology-Solutions/bingo-platform/actions/runs/52760019969):
  the policy workflow check succeeded. This does not prove that repository
  rules require independent review or the component checks.

These are pull-request checks only. They are not a deployment, do not prove a
production Environment approval, and do not establish provenance for an
exact signed AAB, IPA, or company Gateway APK. The parent run manifest also
records the expected source fingerprint, but it does not add signed-artifact
provenance.

## Release and deployment gates

| Gate | Result | Current evidence and limitation |
|---|---|---|
| Promotion branch protection | **FAIL** | Read-only GitHub ruleset metadata shows active `Protected promotion branches` applies to `develop`, `release`, and `main`. It requires only `Branch Promotion Policy`; required approving review count is `0`, stale-review dismissal is `false`, latest-push approval is `false`, code-owner review is `false`, and required thread resolution is `false`. The required-check strictness is also false. |
| Production Environment | **FAIL** | GitHub Environment `prod` has an empty `protection_rules` list and `deployment_branch_policy: null`. This does not enforce an eligible independent reviewer, prevent self-review, or restrict deployments to `release`. |
| Test Environment restriction | **FAIL** | Environment `test` likewise has no protection rules or deployment-branch policy, so the intended `develop` restriction is not evidenced/configured in this metadata. |
| Required database policy configuration | **BLOCKED** | Names-only metadata for `prod`, `test`, repository variables, and repository secrets did not show `MYSQL_SSL_MODE` or `MYSQL_ALLOW_PUBLIC_KEY_RETRIEVAL`. The organization Actions variables endpoint returned HTTP 403 (admin-only), so inherited organization-level metadata could not be checked. Effective values are therefore **UNVERIFIED**; do not infer them from workflow YAML. |
| Mail configuration presence | **PARTIAL / BLOCKED** | Names-only metadata shows `APP_EMAIL_PROVIDER` and `APP_EMAIL_FROM` variables and the three Microsoft Graph secret names. Their values/provider selection were not read, so the effective provider pairing and live delivery configuration remain unverified. No secret values were accessed. |
| Production origins, TLS, CORS/WebSocket, database, scheduler, notifications | **BLOCKED** | No authorized live production configuration evidence was inspected. The 2026-12-26 release report also records these settings as not verified. |
| Promotion/deployment provenance | **BLOCKED** | No exact signed production artifact, binary digest, production promotion approval, or deployment evidence for this SHA was established in this review. No deployment was attempted. |

The inherited-ruleset query (`includes_parents=true`) returned only the
repository ruleset. Environment secret/variable checks were limited to names
and counts; values were neither requested nor exposed. A separate
`bingo-backend-production` Environment is present in GitHub metadata but has
no protection rules, variables, or secrets; this review does not infer that a
workflow uses it.

## Physical-device acceptance and recovery

### Device and artifact acceptance

- Current-run Mobile QA evidence is emulator-only (`emulator-5554`); its
  report marks physical-device and iOS coverage absent and records no
  authenticated Player app E2E pass.
- The current Gateway readiness attempt identifies `emulator-5556` and reports
  Gateway scope **BLOCKED**. It did not establish Gateway API connectivity;
  no approved SMS injection/candidate simulator or provider-settlement
  simulator was configured.
- The current run contains no company-owned/MDM-enrolled handset acceptance,
  authorized SIM assignment, managed `RECEIVE_SMS` grant, enrollment and
  heartbeat record, queue/reboot/offline recovery, background-restriction
  acceptance, or signed company Gateway APK hash.
- The authorized company-device checklist dated 2026-12-26 explicitly says
  its checks are **NOT RUN**; DEV-01 through DEV-25 (including managed
  installation, permission/SIM assignment, enrollment, SMS, offline queue,
  reboot, background policy, and APK upgrade) remain unaccepted.
- Successful local-flavor emulator instrumentation in CI is not evidence of
  carrier SMS delivery, MDM acceptance, a company device, or physical
  acceptance.

**Device gate: BLOCKED.** Do not represent emulator evidence as company-device
acceptance; do not clear a Gateway queue/key or use production signing material
to make a test pass.

### Backup, restore, rollback, and incident readiness

- The 2026-12-26 authoritative release-readiness report records a
  schema-level restore with zero user rows, but no representative
  data-bearing restore; deployed production Flyway state is unknown.
- No approved/measured RTO or RPO, data-bearing restore drill, production
  migration recovery rehearsal, incident exercise, or completed alert
  verification is evidenced for this run.
- Deployment documentation describes checksum-verified database dumps,
  migration preflight, health checks, and guarded application rollback. It
  also states database migrations are not automatically rolled back; a
  database restore requires a deliberate recovery decision after assessing
  writes since backup. Documented mechanisms are not proof of a successful
  representative restore or rollback-compatibility drill.
- This review performed no backup, restore, rollback, migration, or other
  recovery operation.

**Recovery gate: BLOCKED.** Require approved representative data-bearing
restore evidence, measured RTO/RPO reported separately, migration/recovery
compatibility review, and operator/owner approvals before a GO.

## Historical release evidence carried forward

The QA index identifies
[`platform-release-readiness-2026-12-26.md`](../../../../../platform-release-readiness-2026-12-26.md)
as the authoritative dated decision. It is a historical assessment of a
different source SHA (`785f6f21ef931e297684e869d391d2f80d36e3fc`), not current
candidate certification. It made an overall **NO-GO** and left open, among
other items, a clean immutable candidate, signed binary checksums, connected
financial/reconciliation workflows, security approvals, load/capacity
evidence, physical Player/Gateway acceptance, data-bearing restore and
measured RTO/RPO, production settings, and promotion protections.

That report also describes older successful CI for its then-assessed commit
and QA store uploads from a different `develop` commit. The upload digests
were provenance archive digests, not AAB/IPA binary hashes; those uploads do
not provide provenance for the current SHA. The 2026-12-26 physical-device
checklist remains all **NOT RUN**. No evidence reviewed here resolves those
open blockers. The present exact-SHA PR checks are current-run evidence, but
they do not supersede the historical NO-GO decision or turn it into a GO.

## Finding summary and release decision

1. **Confirmed release-control gap:** the current active ruleset does not
   enforce the required independent review, stale-review dismissal,
   latest-push approval, or component check contexts.
2. **Confirmed production gate gap:** `prod` has no Environment reviewer or
   deployment-branch restriction; `test` is also unrestricted in the
   metadata reviewed.
3. **Candidate integrity gap:** the requested commit is present on the
   feature branch, but the worktree is dirty and no exact signed release
   artifact/hash is evidenced.
4. **Operations acceptance remains blocked:** physical company-device,
   data-bearing restore, measured RTO/RPO, live production configuration, and
   production alert/incident evidence are absent or unverified.
5. **Current-run component coverage is incomplete:** the parent checkpoint
   remains `component-qa-in-progress`; current Mobile and Gateway evidence
   specifically does not demonstrate physical acceptance or connected
   Gateway operation.

**Recommendation: NO-GO.** No release or promotion should proceed until the
candidate is clean and immutable; required branch/Environment controls are
verified; effective production configuration is reviewed without exposing
secrets; exact signed artifact provenance is established; unresolved
functional/security/financial blockers are closed; and approved physical
device plus recovery evidence and owner sign-offs are recorded.

## Evidence references

- Parent run: `run-manifest.json`, `checkpoint.json`
- Current Mobile: `mobile-qa/MOBILE_QA_REPORT.md`,
  `mobile-qa/checkpoint.json`
- Current Gateway preflight:
  `attempts/gateway-local-preflight-20261230-0929/readiness.json`
- Current policy: `.github/instructions/qa-common.instructions.md`,
  `.github/BRANCH-AND-DEPLOYMENT-POLICY.md`
- Current dated release decision:
  `docs/qa/platform-release-readiness-2026-12-26.md`
- Physical-device checklist:
  `docs/qa/payment-gateway-physical-device-checklist-2026-12-26.md`
- Recovery procedures: `deployment/README.md`
