# Confirmed Defect Register

**Run:** `QA_PLATFORM_20261230_085314`  
**Scope:** confirmed product/content findings only. Environment, approval, and release-control gaps are listed separately in [`blocker-register.md`](blocker-register.md).

| Defect ID | Severity | Component | Status | Summary |
|---|---|---|---|---|
| `ADMIN-DEF-001` | LOW | Admin | Confirmed; not retested | Short password input disables Save but does not expose clear invalid/error accessibility feedback. |
| `SBQA-API-20261230-001` | MEDIUM | Backend API contract artifact | Confirmed | Checked-in OpenAPI snapshot omits live routes/schemas and differs from the live document. This is a contract-artifact mismatch, not proof the live endpoints malfunction. |
| `WEB-CONT-001` | MEDIUM | Public Website | Confirmed | Homepage and Terms imply in-app ticket purchase/selection although current Player UI supports preview but not purchase. |

## ADMIN-DEF-001 — Short password lacks invalid/error accessibility feedback

- **Observed behavior:** a short value below the 8-character minimum disabled Save, but the input reported `aria-invalid=false` and helper feedback was not error-styled after blur.
- **Expected:** invalid short input is announced and presented as an error while Save remains disabled.
- **Impact:** assistive-technology and visual users may not understand why submission is unavailable.
- **Evidence:** `admin-qa/ADMIN_DEFECTS.md`; `admin-qa/ADMIN_QA_REPORT.md`; raw validation result is in protected ignored local storage. The blank-form screenshot is not evidence of the short-value state.
- **Limit:** no password change was submitted; this finding was not retested in the later blocked Admin attempt.

## SBQA-API-20261230-001 — Checked-in OpenAPI snapshot is stale

- **Observed behavior:** `GET /v3/api-docs` returned HTTP 200 on the verified loopback backend. The live document had 288 paths versus 244 in the checked-in snapshot, with 44 live-only paths. The report also records 317 live schemas versus 261 snapshot schemas and property/type/required-set differences among common schemas.
- **Expected:** checked-in API contract reflects the implemented API, or the documented discrepancy is resolved through the API contract owner workflow.
- **Impact:** clients and contract tests can miss or misrepresent current API surface.
- **Evidence:** `backend-qa/API_CONTRACT_REPORT.md` and `backend-qa/attempts/backend-api-readonly-01/API_CONTRACT_REPORT.md`.
- **Limit:** the mismatch does not establish that the additional live routes are incorrect. No snapshot edit was made in this QA run.

## WEB-CONT-001 — Website claims in-app ticket purchase is available

- **Observed behavior:** Terms says players buy a ticket inside the app; the homepage directs visitors to select a ticket. Product evidence says the current Player UI supports preview but not purchase.
- **Expected:** public copy distinguishes implemented server capability from currently available Player UI and does not promise an unavailable flow.
- **Impact:** prospective players may expect an in-app purchase feature that is not available in the tested UI.
- **Evidence:** `website-qa/attempts/website-regression-retest-02/WEBSITE_DEFECTS.md`, `WEBSITE_CONTENT_AND_LINK_REVIEW.md`, and the reviewable `evidence/terms-ticket-flow-390.png` / `evidence/home-mobile-390.png`.
- **Limit:** Terms remains a draft and legal approval is still required. No purchase, payment, timing, or payout behavior is inferred.

## Historical Website findings reviewed

The five distinct findings recorded in `QA_PLATFORM_20261230_070958/website-qa/WEBSITE_DEFECTS.md` were checked against later local evidence:

| Historical ID | Finding | Later evidence disposition |
|---|---|---|
| `WEB-DEF-01` | Availability copy overstated Android/iOS release state | Resolved in the later local behavior and retained availability configuration; subsequent Website tests passed. Production destinations/approval remain a blocker. |
| `WEB-DEF-02` | Manual win-claim wording conflicted with automatic evaluation | Corrected to automatic win evaluation and eligible prize credit under implemented rules; no timing/guarantee was added, and Terms approval remains. |
| `WEB-DEF-03` | Privacy and account-deletion wording conflicted | Corrected to consistent unavailable-state wording without inventing a support route, deletion outcome, or timeline. |
| `WEB-DEF-04` | Homepage heading outline skipped H2 | Corrected; later browser checks observed the PhonePreview heading as H2. |
| `WEB-DEF-05` | README advertised unsupported APK metadata variables | Documentation corrected to state that those metadata fields are not supported. |

These are historical IDs and were not repurposed. `WEB-CONT-001` is a separate current finding about ticket purchase, not a replacement for the earlier win-claim finding.

## Other observations

The Admin report noted three generic console-error events without retained/classified messages; they are not confirmed defects. No other confirmed Player, Gateway, financial, or live-endpoint defect was established by the executed evidence. Lack of test coverage is not recorded as a product defect.
