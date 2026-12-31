# WEB-DEF-06 Retest

## Result

**Resolved for the current source.** The Download page now exposes a level-two
section heading before its platform and preview level-three headings. The
heading is visually clipped but remains present in the accessibility tree, so
the visual design and responsive layout are unchanged.

## Run identity and boundary

- Parent run: `QA_PLATFORM_20261230_141448`
- Source commit: `9b6a939371cb86697db9dcfa72d13dedd3471d6e`
- Source fingerprint: `A71B3A372B1FC358BE63A96DF188B7669E98620D1A48A6C89503D6B3811ED76A`
- Browser origin: `http://127.0.0.1:4321`
- Execution: local Playwright MCP browser; no remote Website or external provider
  was contacted.

## Browser retest

At 320px, the Download page rendered one H1, the accessible H2 “Platform links
and app preview,” and H3 headings for Android, iPhone / iOS, and the app preview.
The heading audit found no skipped levels and no horizontal overflow. Both
platforms remained “Coming soon”; there were no store/download links or
external HTTP links. The canonical URL remained loopback and robots remained
`noindex,nofollow`.

At 1440×1000, the same heading order remained intact with no horizontal
overflow, store links, external HTTP links, or indexing change. A full-page
desktop screenshot and accessibility snapshot were captured.

The browser accessibility tree and 320px DOM audits also covered Home, Help,
Account deletion, Privacy, Terms, and Responsible Play. Each had one H1, no
heading-level gaps, and no horizontal overflow. Privacy and Terms retained
their draft notices. Help and Account deletion retained the unavailable-support
state with no configured contact links. The Account deletion route was opened
by activating its link from Help; the route and unavailable-contact notice
rendered successfully. Existing Download skip-link focus was visibly outlined
at 3px, and the mobile navigation menu and route links were operable by
keyboard.

The Download route's captured network list contained only requests to
`127.0.0.1`. Raw browser artifacts are in the local ignored
`test-results/qa-runs/QA_PLATFORM_20261230_141448/website-qa/` directory,
including the mobile and desktop heading audits, accessibility snapshots,
keyboard-focus records, network list, and desktop screenshot.

## Automated validation

Using repository-pinned Node.js 22.23.4:

- `npm test`: PASS, 9 tests.
- `npm run check`: PASS, zero errors, warnings, or hints.
- `npm run validate:links`: PASS; public URLs are valid or intentionally unavailable.
- `npm run build`: PASS; all 7 static pages built.

The initial check attempt selected host Node.js 22.22.0 for Astro child
processes and was rejected by Astro. Prepending the pinned toolchain to PATH
resolved that environment issue; all four commands then passed.

## Scope and limitations

The original finding in `QA_PLATFORM_20261230_123348` is retained unchanged as
historical evidence. This current-run retest resolves only WEB-DEF-06; it does
not approve public content, support contacts, store destinations, indexing,
or legal wording. No physical screen reader or native 200% zoom evaluation was
performed.
