# Website Defects — Retest Attempt

**Run:** `QA_PLATFORM_20261230_085314`  
**Attempt:** `website-regression-retest-02`  
**Source:** `5aff9836d25baf86acba3db2dd2f2dfa7f50aec5` / `0954919803CD3A029043FA1B110AC5C4BE2E3BC25F84AFE1D07EE3F3D7F586D7`

## WEB-CONT-001 — Website claims in-app ticket purchase is available

- **Severity:** MEDIUM
- **Component:** Public Website content
- **Status:** Confirmed in local rendered copy; public release remains blocked
- **Business impact:** A prospective player may expect to purchase a ticket in the Player app, while current product documentation says the Player UI supports preview but not purchase. This would misstate available functionality if published.
- **Reproduction:**
  1. Open `http://127.0.0.1:4321/terms/`.
  2. Read “Implemented game flow”: “Players join an available session and buy a ticket inside the app.”
  3. Open `http://127.0.0.1:4321/`; the “Get your ticket” step directs the user to select a ticket.
  4. Compare with `docs/qa/master-business-domain-inventory.md` D15 and `docs/qa/platform-e2e-scenario-matrix.md` GAME-04, which state the Player UI previews but does not purchase.
- **Expected:** Public copy does not describe purchase through the Player UI as currently available unless Product confirms the capability or the supported UI is delivered and verified.
- **Actual:** Present-tense instructions describe in-app ticket purchase/selection.
- **Evidence:** `evidence/terms-ticket-flow-390.png`; `evidence/home-mobile-390.png`; current product references above.
- **Suspected cause:** The public copy tracks the server-side purchase capability rather than the current Player UI availability. This is a hypothesis, not a confirmed implementation root cause.
- **Recommended remediation:** Product/Legal review and approve accurate copy or defer publishing the purchase statement until the supported Player purchase UI exists. Do not alter the Website during this independent retest.

## Other observations

- No additional confirmed functional, routing, or responsive defect was observed in the bounded routes/viewports.
- The browser emitted a 404 for the deliberately requested unknown route and an implicit `/favicon.ico` request on non-HTML/error content. The configured `/favicon.svg` returned 200. These observations were not classified as application defects.
- Policy approval gaps (draft Terms/Privacy, production links/store listings, support contacts, deposit/withdrawal/provider rules) are listed in `WEBSITE_CONTENT_AND_LINK_REVIEW.md`; they are blockers, not additional confirmed code defects.
