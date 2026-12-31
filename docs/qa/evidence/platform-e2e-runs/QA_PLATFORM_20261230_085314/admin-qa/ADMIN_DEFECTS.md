# Admin QA Defects

## ADMIN-DEF-001 — Short password lacks invalid/error accessibility feedback

- **Severity:** Low
- **Status:** Observed; no password change submitted
- **Area:** Change-password form validation/accessibility
- **Environment:** Local Admin `127.0.0.1:5174`, source commit `5aff9836d25baf86acba3db2dd2fdfa7f50aec5`, attempt `admin-ui-01`
- **Observed:** A short password value below the stated 8-character minimum disabled Save, but the input reported `aria-invalid=false` and helper feedback was not error-styled after blur. The value did not trigger a password mutation. Client-side checks accepted lengths 8 and 72 and rejected 73.
- **Expected:** Invalid short input should be announced as invalid and associated with perceivable error feedback, while Save remains disabled.
- **Impact:** A user relying on assistive technology or visual error cues may not understand why the form cannot be submitted.
- **Evidence:** `../../../../../../test-results/qa-runs/QA_PLATFORM_20261230_085314/admin-qa/admin-ui-01/admin-password-boundary-results.json`. Safe blank-form screenshot: `redacted-evidence/admin-password-form-blank-redacted.png`.
- **Screenshot limitation:** The captured redacted screenshot shows the blank form, not the short-value state. The raw screenshot has no entered value; a defect-state screenshot was not captured before the local Admin listener was stopped. Do not infer otherwise.
- **Retest:** Reproduce with a short synthetic value in a separately authorized local Admin run; verify `aria-invalid`, error association/announcement, blur behavior, and that no password request is sent. Do not reuse the value as a real credential.

No confirmed financial, provider, authorization bypass, or other business-data defect was established. Three generic console errors were counted but not retained/classified and are not reported as confirmed defects.
