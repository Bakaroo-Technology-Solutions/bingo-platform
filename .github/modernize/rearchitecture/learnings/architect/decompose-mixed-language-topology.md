# Decompose Mixed-Language Topology

When a repository combines Dart/Kotlin with JavaScript/TypeScript, ensure every requested language participates in L1 extraction and the same L3 validation pass.

## What Happened
For bingo-platform task `project-topology`, the decomposition script did not natively accept Dart or Kotlin and did not discover root-level JS packages without a workspace manifest. An in-memory extension added `.dart`/`.kt` handling, Dart package discovery, and separate JS package discovery while retaining the script's graph analysis and validation. The resulting graph had five source modules, no edges, and passed L3 coverage and cycle invariants.

For the topology/profile reconciliation, the profile's 191,098 LOC was nonblank tracked-source LOC, while L1's 175,867 was effective code LOC. A tracked-source recount showed that comment filtering alone does not explain the 15,231 LOC gap; 14,855 LOC remains unaccounted for by the supplied L1 summary. The profile's six application directories were not six source modules: `bingo-app` had no tracked or filesystem files in the inspected checkout. The profile's partial modernization scope also required classifying only backend/admin groups in-scope.

## Takeaway
Do not silently omit unsupported requested languages or infer their topology from a profile. Extend the extraction path for the run and keep L1/L3 consistent. When reconciling profile and topology totals, compare LOC definitions and recount tracked source; do not assume metric semantics explain the entire delta without per-file evidence. Distinguish directory inventory from source-bearing modules, and derive `in-scope` versus `context-only` from the declared modernization scope.

## History
- 2026-12-26 (bingo-platform/project-topology): initial
- 2026-12-26 (bingo-platform/project-topology): documented LOC-definition and source-module reconciliation; aligned group scope to the profile.
