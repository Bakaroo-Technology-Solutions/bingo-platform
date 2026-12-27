# Project Topology

Scope: `scoped` at `D:\GitHub\bingo-platform`, following `project-profile.yaml`'s primary modernization scope (staff authorization, admin UI, ledger-grant persistence, tests, and localization). G1 and G3 are `in-scope`; G2 and G4 are `context-only`.

## Project Scale
- **Effective LOC**: 175,867 (Java: 79,176; JavaScript/TypeScript: 46,615; Dart: 46,115; Kotlin: 3,961)
- **Module count**: 5
- **Dependency density**: 0 / 5 = 0.00
- **Language mix**: Java 45.0%; JavaScript/TypeScript 26.5%; Dart 26.2%; Kotlin 2.3%

## Profile Reconciliation
- The profile's **191,098 LOC** is its tracked-source **nonblank-line** recon (`project.notes`). A read-only recount found 1,237 tracked files across the four declared language families and 191,103 nonblank lines. The five-line difference matches exactly the five nonblank tracked `.d.ts` lines (which the extractor skips), but the profile's exclusion rules are not stated, so this is a numeric match rather than verified filter provenance. Applying the extractor's leading-`//` comment-line rule to that same tracked set and excluding `.d.ts` yields 190,722 LOC. L1 reports **175,867 effective LOC**, leaving **14,855 LOC not reconciled by comment filtering alone** (15,231 between the profile and L1 totals). The supplied L1 summary does not provide a per-file accounting for that residual, so it must not be attributed to `bingo-app` or described as fully explained.
- The profile lists six top-level application directories, but `bingo-app` currently has **0 tracked files** (`git ls-files -- bingo-app`) and **0 filesystem files** in this checkout. Its empty `build`, `lib`, and `windows` directories do not form a source-bearing L1 module. Therefore the five L1 modules and L3's complete 5/5 group coverage remain the applicable source-module count; do not invent a sixth group for `bingo-app`.
- Scope is partial per `project-profile.yaml`'s modernization note: the backend and admin groups are in-scope; the player, payment-gateway, and public-website groups remain context-only.

## Module Groups

| Group | Modules | Affinity Rationale (cite edges) | Effective LOC | Scope | Flag |
|-------|---------|----------------------------------|---------------|-------|------|
| G1 | `bingo-backend` | Independent WCC, layer 0; 0 internal edges and 0 external/cross-group edges | 79,110 | in-scope | — |
| G2 | `bingo_player` (`bingo-player`) | Independent WCC, layer 0; 0 internal edges and 0 external/cross-group edges | 46,444 | context-only | — |
| G3 | `bingo-admin` | Independent WCC, layer 0; 0 internal edges and 0 external/cross-group edges | 45,403 | in-scope | — |
| G4 | `app` (`bingo-payment-gateway/app`), `bingo-website` | Same-layer isolated modules grouped together; 0 internal edges and 0 external/cross-group edges | 3,855 | context-only | L1 marked both modules small |

## Cross-group Dependencies
- None detected by L1; 0 cross-group edges.

## Critical Path
- None: the extracted graph has one DAG layer and no dependency edges.

## Upstream Artifacts Consumed
- `.github/modernize/rearchitecture/artifacts/project-profile.yaml` — used for project structure, supported languages, modernization scope, and the recon LOC definition.

## Evidence Mapping
- `project-profile.yaml#project.languages` → L1 extraction and language LOC breakdown for Java, JavaScript/TypeScript, Dart, and Kotlin above.
- `project-profile.yaml#project.loc` and `project.notes` → the 191,098 nonblank tracked-source LOC figure; a read-only recount reaches 191,103 across 1,237 tracked files, matching the five-line difference to `.d.ts` LOC without asserting the profile's filter. Comment filtering reduces the same set to 190,722, leaving a 14,855 LOC residual against L1 that the supplied L1 summary does not account for.
- `project-profile.yaml#project.structure.bingo-app` and `progress_sync.total_modules` → six directory-level applications; current checkout evidence (`git ls-files -- bingo-app` = zero paths; recursive filesystem file count = zero) explains why only five source-bearing L1 modules are grouped.
- `project-profile.yaml#project.notes` → scoped modernization intent; G1/G3 are in-scope and G2/G4 are context-only.
- `project-topology.md#Provenance/L3 Validation` → consumer acceptance: complete 5/5 coverage, zero SCC-integrity violations, and zero group cycles.

## Provenance

### L1 Extract (decompose.py output summary)
- Detected languages: `java,javascript,dart,kotlin`.
- Coverage: 174,812 / 175,867 LOC (99%, as printed by L1).
- Modules: 5; edges: 0; SCCs: 5 (0 non-trivial); DAG layers: 1 (all modules in layer 0).
- WCCs: 5 singleton components. `app` and `bingo-website` are below 5% of total LOC; the other three components are non-trivial.
- Hub-ratio: 0.00; maximum SCC size: 1; no mega-SCC.
- L1 flags: `app` and `bingo-website` small; no oversized modules.
- Auto-generated directory sniff: no marker-confirmed directories.
- Reconciliation: the profile/L1 total delta is 15,231. Current tracked-source recount and comment filtering explain 376 lines of that delta (plus the profile's five `.d.ts` exclusion); the remaining 14,855 is not explained by the supplied L1 summary. `bingo-app` has no tracked or present files in the inspected checkout and therefore does not explain the residual or constitute a sixth source module.
- The decomposition skill's script does not natively accept Dart or Kotlin. Its language extensions and extraction entry points for `.dart` / `.kt`, Dart package roots, and separate root-level JavaScript package manifests were extended in memory for this run; the existing L1 graph analysis and L3 validator were retained. No repository source or configuration was edited.
- Effective `--exclude` patterns (caller list ∪ directory-shaped `.gitignore` entries ∪ baseline):
  `.DS_Store,.android-agent,.android-session,.astro,.build,.cache,.codex-localdata,.coverage,.cxx,.dart_tool,.env.local,.externalNativeBuild,.git,.gradle,.gradle-local,.gradle-user,.hg,.idea,.kotlin,.local-appdata,.m2-repository,.mvn,.mypy_cache,.next,.nuxt,.nyc_output,.parcel-cache,.playwright-mcp,.pub,.pub-cache,.pytest_cache,.svn,.symlinks,.tmp,.tox,.turbo,.venv,.vs,.vscode,DerivedData,Pods,TestResults,Thumbs.db,__pycache__,artifacts,bin,bingo-admin/coverage,bingo-admin/test-results,bingo-backend/logs,bingo-player/build,bingo-player/test-results,blob-report,bower_components,build,coverage,deployment/mobile/artifacts,deployment/mobile/signing,dist,env,htmlcov,key.properties,local.properties,node_modules,obj,out,packages,playwright-report,publish,target,test-results,vendor,venv,xcuserdata`

### L2 Grouping Decisions
- Path: **Path B — DAG-like**. Signals: hub-ratio 0.00, depth 1, maximum SCC size 1, five singleton WCCs, and no edges.
- WCC prefilter: the three larger singleton components remain independent group families. The two small isolated modules are grouped together as same-layer peers. All resulting groups are within the L1 ideal group LOC of 87,406.
- Domain overrides: none.
- Implicit dependencies: L1 reported no cross-module static/build/package edges or implicit dependency candidates. Runtime service/API interactions, if any, are outside this source-module graph.
- Adapter feasibility: not applicable; no mega-SCC or feedback edges.

### L3 Validation (verbatim)
```text
=== Grouping Validation ===
Groups: 4  Modules covered: 5/5

Group                 Mods        LOC   Int  Cross  Cohesion
G1                       1     79,110     0      0     0.000
G2                       1     46,444     0      0     0.000
G3                       1     45,403     0      0     0.000
G4                       2      3,855     0      0     0.000

=== Group Quality Scores ===
Outlier ratio  = 1.72    (max=79,110 / median=45,924; statistical outliers: none)
SCC integrity  = 0 violation(s)   (non-trivial module-SCCs split across groups)
Group cycles   = 0   (non-trivial group-level SCCs)
Coverage       = complete (0 missing, 0 unknown, 0 duplicate)
```

### Path Classification + Band Judgment
```text
Path: B: DAG-like (hub-ratio=0.00, depth=1, max SCC=1, 5 singleton WCCs, 0 edges; each non-trivial component is independently DAG-like)

Band per dimension (per topology-thresholds.md → Path B):
- Outlier ratio  = 1.72 → OK
- SCC integrity  = 0 → OK
- Group cycles   = 0 → OK
- Coverage       = complete → OK

Decision: All dimensions are OK; submit.
```
