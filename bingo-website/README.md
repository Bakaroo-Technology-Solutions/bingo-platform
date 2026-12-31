# Sunset Bingo Website

This project is a separate static landing site for Sunset Bingo. It does not use React, a database, or backend APIs.
The output is a static Astro build in `dist/`.

## What this site covers

- Sunset Bingo introduction and platform release availability
- Download page with centrally managed Android and iOS release links
- Help/contact page with verified contact channels only
- Draft privacy notice based on implemented backend behavior
- Draft terms and game rules based on implemented backend behavior

## Local development

```bash
npm install
npm run dev
```

The DEV site listens on `http://localhost:5174`; it has no backend API
dependency. The port is strict. Guarded QA explicitly uses
`http://127.0.0.1:4321` and must not share DEV Admin or Website processes.

## Production build

```bash
PUBLIC_DEPLOY_ENVIRONMENT=prod PUBLIC_SITE_URL=https://bingo.bakaroo.com npm run build
```

The build output is written to `dist/`.

## Checks

```bash
npm run check
npm run validate:links
```

`npm run check` runs Astro's project checks. `npm run validate:links` validates the configured public URLs and
ensures missing links stay intentionally unavailable instead of becoming placeholders.
`npm test` checks release-availability copy, link gating, and the empty support-contact state.

## Configuration

Public configuration lives in `src/config/site.ts` and is driven by environment variables:

- `PUBLIC_DEPLOY_ENVIRONMENT` - `dev`, `qa`, or `prod`; defaults to `dev`. Production must be explicitly selected.
- `PUBLIC_SITE_URL` - canonical public site URL
- `PUBLIC_SITE_INDEXABLE` - set to `true` only after an approved public release
- `PUBLIC_ANDROID_AVAILABILITY` - set to `released` only after the Android destination is approved; otherwise the card stays unavailable
- `PUBLIC_ANDROID_URL` - verified Android release destination, required when availability is `released`
- `PUBLIC_IOS_AVAILABILITY` - set to `released` only after the iOS destination is approved; otherwise the card stays unavailable
- `PUBLIC_IOS_URL` - verified iOS release destination, required when availability is `released`
- `PUBLIC_SUPPORT_EMAIL` - support email address
- `PUBLIC_SUPPORT_TELEGRAM_URL` - optional Telegram link
- `PUBLIC_SUPPORT_WHATSAPP_URL` - optional WhatsApp link

Platform links are shown only when the corresponding availability is `released` and a valid destination is configured. Missing support contacts produce the same explicit unavailable state on Help and account deletion. The site does not provide APK version, size, release-date, or checksum metadata, and no configuration variables for those fields are supported.

## Indexing

Dev and QA deployments cannot enable indexing. To enable indexing for an approved public release, set
`PUBLIC_SITE_INDEXABLE=true` and provide the production `PUBLIC_SITE_URL` before building.

## Deployment fit

The generated `dist/` folder can fit the existing deployment approach as a static artifact. It can be served from the
same style of web host or nginx layer used for the other frontend outputs without adding a backend dependency.

## Public release readiness

Do not publish placeholders or mark unavailable platforms as released. Before
an approved public launch, resolve:

- Android/iOS release URLs and final store listing metadata, if those releases
  are approved.
- Verified support email and any approved Telegram/WhatsApp channels.
- Canonical production hostname, indexing decision, and whether a sitemap is
  required.
- Final privacy wording for retention, deletion requests, and any analytics or
  cookies that are actually implemented.
- Final terms/game wording for ticket purchase, draws, claims, payouts,
  licensing, and platform availability.

Keep the site non-indexable until the public release is approved. The generated
site uses visible unavailable states for missing configuration rather than
inventing data. See the [production deployment guide](../deployment/README.md).
