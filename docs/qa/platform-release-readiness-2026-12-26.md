# Sunset Bingo Platform Release Readiness

**Generated:** 2026-12-26  
**Decision:** **NO-GO**  
**Repository / branch:** `Bakaroo-Technology-Solutions/bingo-platform` / `functional-review`

## Executive decision

Do not approve production release. The current checkout is not an immutable
release candidate, mandatory business and security approvals are absent, and
connected financial, performance, physical-device, and recovery acceptance
remains incomplete. No production deployment, merge, or release promotion was
performed for this assessment. No production secrets or financial data were
accessed.

The five application components have successful CI evidence for source commit
`785f6f21ef931e297684e869d391d2f80d36e3fc`, but the local worktree contains
uncommitted and untracked content, and the separate working-tree integration
reports include failures. A later `develop` commit has successful QA mobile
store-upload runs, but those artifacts point to test services and are not a
production release candidate.

## Release-candidate identity

| Item | Evidence / result |
|---|---|
| Assessed source baseline | `functional-review` HEAD `785f6f21ef931e297684e869d391d2f80d36e3fc` |
| Immutable release candidate | **Not established.** No tag points at HEAD. The checkout had 108 tracked files changed and 71,381 untracked paths at inspection, including generated/build/cache content. |
| Current `develop` mobile upload source | `4f168a6b40bb490f5e675f2546ba3660ec97cbf3`; distinct from the assessed HEAD and from the dirty local worktree. |
| Database migration source level | Current migration rehearsal validated/applied through V169. Deployed production Flyway history was not inspected; its actual version is **unknown**. |
| Component versions | See the table below. Versions are source/build metadata, not proof that all components form one release. |
| Build checksums | The available GitHub artifacts are provenance JSONs, not the AAB/IPA binaries. Their archive digests are recorded below; binary checksums were not captured. |

### Component and toolchain versions

| Component | Source version / build metadata | Toolchain evidence |
|---|---|---|
| `bingo-backend` | Maven `0.0.1-SNAPSHOT` | Java 25 in backend CI; production database profile uses Flyway, Hibernate `validate`, TLS identity verification, and disables deposit/adjustment simulation. |
| `bingo-admin` | `0.1.0` | Node `22.23.4` from `.node-version`; package supports Node `>=22.13.0 <23`. |
| `bingo-player` | `0.1.2+24` in `pubspec.yaml`; QA store uploads used app version `0.1.2`, Android build 115 and iOS build 110 | Flutter 3.47.7 for store builds; CI also checks Flutter 3.41.0. Player Android min SDK 24 / target SDK 36. |
| `bingo-payment-gateway` | `0.1.0`, version code 1 | Android SDK 36; Kotlin 2.4.0; Gradle 9.3.1; Android Gradle Plugin 9.1.1; gateway CI uses Java 17. |
| `bingo-website` | No application version declared in `package.json` | Node `22.23.4` from `.node-version`. |
| Player Android toolchain | — | Kotlin 2.4.0; Gradle 9.3.1; Android Gradle Plugin 9.1.0. |
| Player iOS toolchain | — | CI uses an `xcode-27` runner and Flutter 3.47.7; the exact Xcode/SDK build number was not retained in the reviewed evidence. |

### Mobile store-upload evidence (QA only)

Both completed runs checked out `develop` commit
`4f168a6b40bb490f5e675f2546ba3660ec97cbf3` and targeted
`https://api.test.bingo.bakaroo.com`:

| Platform | Workflow result | Provenance | Limitation |
|---|---|---|---|
| Android | Run [52006403962](https://github.com/Bakaroo-Technology-Solutions/bingo-platform/actions/runs/52006403962) succeeded; signed AAB uploaded to Google Play internal testing. | Version `0.1.2`, build 115, package `test.com.bakaroo.bingo_app`. Provenance artifact digest: `sha256:d42924e5699bffb2470cd956917d2ca87d4e34df4a578f246a150ece0168dd72`. | The production APK job was skipped. The digest is for the provenance artifact archive, not the AAB. |
| iOS | Run [52006403953](https://github.com/Bakaroo-Technology-Solutions/bingo-platform/actions/runs/52006403953) succeeded; signed IPA uploaded to TestFlight. | Version `0.1.2`, build 110, bundle `test.com.bakaroo.bingo.bingoApp`. Provenance artifact digest: `sha256:0f72ee411540161abed5aafd7f5917156fd4a0347e515d547392f725e2bee20d`. | TestFlight upload is not physical-device acceptance or App Store production approval. The digest is for the provenance artifact archive, not the IPA. |

No production Android promotion or App Store submission run was found. The
Payment Gateway CI builds and tests debug variants; no signed private company
Gateway APK or checksum was available. No MDM installation/upgrade or company
gateway handset acceptance is evidenced.

## CI/CD validation

GitHub Actions reported the following successful pull-request checks for
`785f6f21ef931e297684e869d391d2f80d36e3fc` on 2026-12-26:

| Workflow | Result and scope |
|---|---|
| [PR Validation Pipeline — run 52002224287](https://github.com/Bakaroo-Technology-Solutions/bingo-platform/actions/runs/52002224287) | **PASS.** Backend compile/test/package and OpenAPI checks; Admin install, audit, lint, tests, typecheck/build and isolated Gateway browser test; website check/link validation/build; OSV dependency scan. |
| [Bingo Payment Gateway Android CI — run 52002224251](https://github.com/Bakaroo-Technology-Solutions/bingo-platform/actions/runs/52002224251) | **PASS.** Four debug variants, lint/unit tests, local-flavor emulator instrumentation and OSV scan. |
| [Bingo Player Flutter CI — run 52002223938](https://github.com/Bakaroo-Technology-Solutions/bingo-platform/actions/runs/52002223938) | **PASS.** CI matrix passed on Flutter 3.41.0 and 3.47.7. |
| [Branch Promotion Policy — run 52002223832](https://github.com/Bakaroo-Technology-Solutions/bingo-platform/actions/runs/52002223832) | **PASS.** Branch-flow rule test passed for the PR. |
| [Validate application deployment — run 52002223893](https://github.com/Bakaroo-Technology-Solutions/bingo-platform/actions/runs/52002223893) | **PASS.** Deployment scripts and rendered Nginx configuration validation passed. |

These are commit-scoped CI results, not certification of the dirty local
worktree or live production configuration. The full Admin browser workflow is
manual-dispatch only; no full authenticated Admin-to-live-API browser result
was found.

The latest `Build and Deploy Bingo` run for `develop` commit
`4f168a6b40bb490f5e675f2546ba3660ec97cbf3` ([run
52006404346](https://github.com/Bakaroo-Technology-Solutions/bingo-platform/actions/runs/52006404346))
**failed before deployment** at “Validate deployment configuration”:
the test environment had a nonempty `ADMIN_BOOTSTRAP_EMAILS` setting while
production bootstrap was disabled. The failure did not expose the setting
value; no deployment followed.

The repository ruleset “Protected promotion branches” is active, but its
required approving review count is zero and its only required status check is
“Branch Promotion Policy”; the full component CI workflows are not required
by that ruleset. The `prod` GitHub Environment reports no protection rules.
Organization-level rules could not be enumerated with the available
permissions and remain unverified. The deploy workflow can deploy on a push
to `release`; manual production dispatch requires confirmation, but the
environment currently provides no reviewer gate in the inspected settings.

## Five-component readiness

| Component | Readiness | Evidence and remaining gap |
|---|---|---|
| Admin | **NO-GO** | Commit CI and local unit/lint/build checks pass. The 2026-12-26 local full browser run failed: 11 passed, 52 failed, 9 skipped, 4 did not run because no approved API/credentials were available. An earlier same-day Gateway route-denial assertion failed; the later Gateway-specific acceptance run reported 6/6 passing against mocked APIs. Authenticated API-route authorization E2E remains unverified. |
| Backend | **NO-GO** | Commit CI passed. The 2026-12-26 dirty-worktree `mvn verify` failed (876 run, 622 passed, 254 errors). The connected `AuthSecurityIntegrationTest` also failed 2 of 30 JSON-path assertions. Focused security tests passed 69/69, and `StaffRbacMigrationIntegrationTest` passed through V169, but these do not erase the failed suite or prove production operation. |
| Player | **NO-GO for integrated acceptance** | Flutter analysis and 468 unit/widget tests passed; one mocked device journey passed. Test-environment Android internal and iOS TestFlight uploads succeeded on the different `develop` commit above. Real API purchase/settlement/claim journeys, physical-device acceptance, signed production package installation/upgrade, and approved production listing are not evidenced. |
| Payment Gateway | **NO-GO for operational/payment acceptance** | CI and local evidence include 252 unit tests and six emulator instrumentation tests. No signed private company APK, company handset/SIM, live enrollment/SMS ingestion, isolated SMS-to-wallet flow, independent payment verification, or financial reconciliation was performed. |
| Website | **NO-GO for public release content** | Website CI/build/link checks and local rendering passed. Terms and Privacy remain explicitly marked drafts. Public claim wording says players submit claims, while current game processing includes automatic claim evaluation; deposit/withdrawal policy and supported-provider disclosures are absent. Support contact availability and production link configuration were not verified. |

## Release acceptance evidence

| Gate | Result | Evidence / boundary |
|---|---|---|
| Exact release candidate and reproducible artifacts | **BLOCKED** | Dirty worktree; no tag; binary checksums not captured. |
| CI at source baseline | **PASS, LIMITED** | The five PR workflows above passed on the commit SHA. Does not cover connected runtime, current worktree edits, or production settings. |
| Connected end-to-end lifecycle | **NOT VERIFIED** | No single isolated run covered Admin, Backend, MySQL, Player, Gateway, wallet/ledger, and notification delivery. |
| Financial correctness and reconciliation | **PARTIAL / NO-GO** | Focused synthetic MySQL financial group passed 216/216; a final game integration rerun passed 62/62. No complete deposit-to-withdrawal/prize lifecycle or historical production reconciliation was run. Automatic deposit credit remains unavailable without an approved independent verifier; SMS matching is not settlement proof. |
| Performance and capacity | **BLOCKED / UNMEASURED** | 100, 250, 500, and 1,000-player stages each executed 0 requests and were blocked before target access. No latency percentiles, throughput, error rate, resource samples, graphs, or measured supported capacity exist. |
| Draw, claims, and game lifecycle | **PARTIAL** | Source and focused tests cover secure authoritative draw handling and automatic claim processing, but no full connected multi-game live run, scheduler timing acceptance, or production capacity result was produced. |
| Notification delivery | **NO-GO** | Focused backend notification tests passed. The adjacent MySQL producer batch had 127 passes, 12 failures, 36 errors. No authorized Firebase send, physical device receipt, or full Admin notification operations journey was run. |
| Authorization and security | **NO-GO** | Current source inventory covers 248 Admin controller methods and relevant non-controller/WebSocket/scheduled entry points. Staff MFA is absent; finance audit-scope approval is pending; two auth integration assertions fail; independent security testing and complete runtime negative authorization remain open. |
| Migration and data recovery | **PARTIAL / NO-GO** | Disposable MySQL validated/applied migrations through V169. The separate backup/restore evidence was schema-level with zero user rows; representative data-bearing restore, production migration history, and approved RTO/RPO were not verified. |
| Production configuration | **PARTIAL / UNVERIFIED** | Source requires production MySQL `VERIFY_IDENTITY`, disables simulation, and deployment validation checks HTTPS origins, CORS/WebSocket origins and key settings. Live database TLS, origins, proxy, SMTP, Firebase, secrets, pool/scheduler limits and store configuration were not inspected. |
| Monitoring and incident response | **PARTIAL / NO-GO** | Deployment docs describe health checks, pre-deploy TLS-verified database dumps with SHA-256 verification, guarded application rollback, host sampling and CloudWatch log/memory/disk collection. No production alert thresholds, tested financial/game alarms, completed recovery drill, measured RTO/RPO or incident exercise was evidenced. |
| Public terms, policies and launch approvals | **BLOCKED** | Terms/Privacy remain drafts; business, legal, finance, security, operations and launch approvals are not evidenced. |
| Physical client acceptance | **BLOCKED** | No physical Player device, iOS device, or company payment Gateway handset acceptance record was found. |

## Security findings

| # | Severity | File | Lines | Vulnerability | Confidence |
|---|----------|------|-------|---------------|------------|
| 1 | 🟠 HIGH | [AdminAuthService.java](../../bingo-backend/src/main/java/com/bakaroo/bingo/backend/feature/auth/service/AdminAuthService.java) | 48-76 | Interactive staff login issues a bearer JWT after password verification without the required second factor. | 9/10 |
| 2 | 🟡 MEDIUM | [StaffRoleTemplate.java](../../bingo-backend/src/main/java/com/bakaroo/bingo/backend/feature/auth/permission/StaffRoleTemplate.java) | 27-36 | `FINANCE_MANAGER` receives broad `ADMIN_AUDIT_VIEW`; business-owner approval for this cross-domain visibility is unresolved. | 8/10 |
| 3 | ⚪ LOW | [authentication-review.md](../../docs/security/authentication-review.md) | 32-35 | An idle established STOMP socket is not actively closed on token expiry/version change; protected outbound messages are rechecked and suppressed. | 9/10 |

No direct-ledger authorization bypass was identified in the reviewed inventory.
The inventory is not proof of a negative runtime test for every endpoint.
Security and migration test evidence is in the
[security readiness report](../security/security-authorization-migration-readiness-2026-12-27.md)
and [endpoint-permission inventory](../security/authorization-endpoint-inventory-2026-12-26.md).
The security report is dated 2026-12-27 while this assessment and its cited
source runs are dated 2026-12-26; it is retained unmodified and the date
discrepancy should be resolved through an explicit correction note.

## Website and documentation review

- The homepage and draft Terms describe a player submitting a claim. This
  conflicts with the automatic claim evaluation behavior covered by current
  backend documentation. Product/Legal must approve corrected language before
  publishing; this assessment does not change the draft.
- Terms/Privacy correctly retain draft indicators. Neither page is approved
  public operating policy. The Privacy draft says no deletion workflow is
  published, while the separate account-deletion page describes an email
  request and data-retention outcome; Legal/Privacy must reconcile those
  statements.
- Public content does not establish approved deposit verification, automatic
  deposit-credit conditions, withdrawal rules, supported payment providers,
  or approved prize/payout terms. CBE Birr and M-PESA are registered but have
  no integrated adapters; Telebirr is the only implemented provider catalog
  entry. No public page should imply unsupported providers or real-money
  settlement.
- Help/account-deletion pages depend on configured support contacts; the
  actual public configuration and response process were not verified.
- Historical documents remain unchanged. Examples requiring follow-up
  labeling or correction include:
  - `docs/qa/qa-blockers-and-approvals.md` (2026-11-13 snapshot; V22/V26/V40
    references do not describe the current V169 source rehearsal).
  - The earlier 2026-12-23 functional-acceptance findings were superseded by
    the later 2026-12-26 component results and this release decision; their
    results are not current certification.
  - `docs/engineering/REPORTING_ARCHITECTURE.md` and
    `docs/architecture/notification-admin.md`, which still describe legacy
    `ADMIN`/`SUPPORT` authorization language.

The superseded 2026-10-22 readiness report and checklist were removed from the
active tree under the later repository-owner cleanup decision; their original
committed versions remain recoverable through Git history. Their results were
not promoted into this decision or rewritten as current evidence. This dated
report remains the latest retained release decision and is not certification
for a later source baseline.

## Outstanding release blockers

**P0:** None confirmed in the evidence reviewed.  
**P1 — release blockers:**

1. Establish a clean, immutable release candidate and rerun evidence on that
   exact source and artifact set.
2. Resolve and independently test staff MFA; obtain the Finance decision on
   audit scope; investigate the two failing auth assertions; complete
   independent security review and runtime negative authorization coverage.
3. Execute connected synthetic Player/Admin/Gateway/backend financial
   workflows and full wallet-to-ledger reconciliation. Keep automatic deposit
   credit disabled until the trusted verification adapter and policy are
   approved and tested.
4. Approve measurable resource/correctness thresholds, then run the guarded
   load stages in order through 1,000 players. No capacity claim is currently
   supportable.
5. Complete physical Player and company Gateway acceptance; retain signed
   release artifacts and binary checksums; verify install/upgrade and actual
   notification delivery.
6. Rehearse a data-bearing backup/restore and migration recovery, determine
   deployed Flyway state, and approve RPO/RTO and incident procedures.
7. Fix the test environment bootstrap configuration and rerun deployment
   validation. Add appropriate mandatory reviewer/status-check protections
   to production promotion; verify any organization-level policy.
8. Obtain approved Terms, Privacy, payment, withdrawal, prize, support and
   account-deletion language before public release.
9. Verify live production configuration and operational alerts without
   exposing secrets or using production as a test target.

**P2 — documentation and evidence hygiene:**

1. Mark stale QA/security documents with their tested commit and historical
   date; reconcile legacy role names, claim behavior and migration-version
   references without rewriting old results.
2. Record artifact SHA-256 values for the actual distributed AAB/IPA/Gateway
   APK and retain a common release manifest tying all five components to one
   candidate.
3. Capture physical-device, localization, notification and operational
   recovery evidence with redacted provenance.

## Final checklist and disposition

- [ ] One immutable release-candidate commit and all five component versions
- [x] PR CI checks pass for the assessed source commit
- [ ] All tests pass on the exact clean release candidate
- [ ] Connected end-to-end product lifecycle accepted
- [ ] Financial journal/wallet reconciliation accepted
- [ ] 1,000-player performance gates pass with measured results
- [ ] V169 upgrade and data-bearing backup/restore accepted
- [ ] Security findings resolved/approved and negative authorization verified
- [ ] Production monitoring, alerting, RTO/RPO and incident recovery rehearsed
- [ ] Physical Player, iOS (if in scope), and company Gateway acceptance
- [ ] Firebase delivery and notification lifecycle accepted on authorized devices
- [ ] Public operating terms and launch approvals approved
- [ ] Production promotion approval and signed artifact checksums recorded

**Overall release decision: NO-GO.** A passing build or PR CI run is
insufficient while the listed P1 acceptance gates remain open. Do not promote
or deploy to production based on this evidence.

## Evidence references

- [Final five-component functional testing — 2026-12-26](./platform-final-functional-testing-2026-12-26.md)
- [Performance and concurrency assessment — 2026-12-26](../engineering/performance-assessment-2026-12-26.md)
- [Financial integrity review — 2026-12-26](./financial-integrity-review-2026-12-26.md)
- [Payment Gateway acceptance — 2026-12-26](./payment-gateway-acceptance-2026-12-26.md)
- [Authorized company-device checklist](./payment-gateway-physical-device-checklist-2026-12-26.md)
- [Notification production readiness — 2026-12-26](../architecture/notification-production-readiness-2026-12-26.md)
- [Production deployment and recovery guide](../../deployment/README.md)
