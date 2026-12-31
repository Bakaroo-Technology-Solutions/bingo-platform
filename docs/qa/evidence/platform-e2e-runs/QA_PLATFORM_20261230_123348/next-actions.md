# Next Actions

The order below is intentional. Do not resume state-changing tests while the
first safety gate remains open.

1. **Backend/QA owner: resolve `QA-SCHED-AUDIT-001`.** Attribute the 1,358-row
   audit delta, inventory all effective scheduled job loops, and prove
   run-bound isolation plus an acceptable audit boundary. Do not infer
   attribution from timing alone.
2. **Player/Backend owner: determine interrupted auth state without changing
   it.** Once the safety gate is cleared, use a read-only supported check to
   establish whether `player-ui-03` reached login/session replacement/logout.
   Do not retry an auth action before the after-state is known.
3. **Restore runtime evidence by component.**
   - Player: tie the installed local build to the source artifact and capture
     actual REST and WebSocket destination/connection evidence.
   - Gateway: produce the supported run-specific evidence handoff and pass the
     guarded preflight; then establish a synthetic enrollment and authenticated
     application-level connectivity without external providers.
   - Admin: obtain approved role-specific synthetic access and an approved
     room fixture before guarded scheduling UI tests.
4. **Reconcile the API contract.** Review the live OpenAPI diff, including the
   added paths, changed operations, `claimWindowSeconds`, and server section.
   Preserve the checked-in snapshot and equality assertion until an approved
   source change and current contract test are available.
5. **Keep the Maven lane isolated.** Preserve the V18 schema and follow its
   documented procedure. No migration/reset/repair or Maven test without
   explicit approval. Do not let this lane block ready non-Maven tests.
6. **Keep financial operations blocked.** Obtain Finance/Accounting, Product,
   Security, Operations, and DBA approvals plus isolated trusted fixtures and
   independent reconciliation before positive posting. Obtain an approved
   synthetic candidate-SMS simulator for no-credit behavior; never use real
   providers.
7. **Fix and retest `WEB-DEF-06`.** Keep public Website content non-indexable
   until Product/Legal/Support/Operations approve legal, prize, age, support,
   store, canonical, and indexing decisions.
8. **Run performance only after prerequisites exist.** Require the separate
   disposable local load environment, run-specific schema and restricted
   account, workload ramp/abort thresholds, monitoring, cleanup, and complete
   invariant guard. No load was issued in this run.
9. **Complete production-release gates.** Follow the release-operations report
   for exact-candidate CI/provenance, repository and Environment protection,
   physical-device acceptance, representative restore, measured RTO/RPO/SLO,
   and recorded approvals. Do not merge, push, promote, or deploy as part of
   this QA continuation.

## Resume boundary

Preserve the current run evidence, the backend identity, the interrupted Player
attempt record, the ignored Player harness, and the untouched Maven schema.
Reassess readiness after the owner supplies new evidence; do not treat this
report as authorization to restart services, alter credentials, create
fixtures, mutate databases, or post financial transactions.
