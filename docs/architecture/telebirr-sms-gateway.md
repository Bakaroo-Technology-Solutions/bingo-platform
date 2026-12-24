# Telebirr SMS gateway architecture

**Status:** Partial local implementation. The working tree contains forward-only gateway schema work through V149, backend device enrollment/authentication/event-ingestion APIs, exact candidate matching with durable recovery for either arrival order, an Android gateway client, and an Admin management console. Admins can view metrics, devices, events, provider settings, the provider catalog, open exceptions, and the existing deposit review queue; provider-setting changes are audited. Independently trusted payment verification is not implemented. No SMS-driven verification, approval, or wallet credit exists. Migration apply status is unknown. SMS remains untrusted evidence.

## Gateway heartbeat and health policy

The Android app uses an independent WorkManager heartbeat/configuration worker. It is queued on app resume, enrollment/configuration actions, and validated network reconnection while the app process is alive; a persistent periodic request runs every 15 minutes with a 5-minute flex window. Event-upload retries have a separate work chain and cannot hold the heartbeat worker. WorkManager execution is inexact and may be delayed by Doze, connectivity constraints, or device-vendor background restrictions; this is not a real-time liveness guarantee. No foreground service is enabled, so Admin status reflects eventual connectivity rather than continuous monitoring.

The backend health-policy defaults are Online through 45 minutes, Stale from 45 minutes through 2 hours, Offline after 2 hours, Extended offline after 6 hours, and payment upload stalled after 2 hours with queued events. An active Admin can change validated timing values from Gateway Settings; updates are versioned and audited. Dashboards, device rows, and the health monitor use the same policy. SMS permission availability and payment-upload stall are separate indicators from heartbeat connectivity.

## Checkout review and current boundaries

Reviewed branch `functional-review` and the current working tree. No applicable `AGENTS.md` file was found. Gateway-related migration, entity, service, controller, test, Android, and architecture files are untracked in this checkout; they are local work, not committed or released. Their presence does not establish that V116-V119 has been applied to any database. Earlier migrations were not rewritten.

Relevant existing code is under `bingo-backend/.../feature/wallet`:

- `WalletController` and `WalletService.submitDeposit` accept an idempotent player deposit request containing an optional receiving-account ID, amount, currency, Telebirr reference, and optional payer phone. Only an expiring server-keyed HMAC fingerprint is persisted for the phone.
- `DepositClaim` stores `receivingBankAccountId` and a globally unique `normalized_telebirr_reference`. `TelebirrReferenceNormalizer` removes non-alphanumeric characters and uppercases the remainder. This rule must be reused for compatibility, but it is not a provider/account-scoped identity.
- `DepositBankAccountService` supports multiple receiving accounts, stores account numbers encrypted, and exposes masked values in staff responses. Deposits can have no receiving-account binding; existing remediation is an audited Admin action.
- `DepositFinancialService` has verification attempts, statement-entry reconciliation, approval submission, rejection, and Admin confirmation. Confirmation uses the existing wallet, transaction, balanced journal and `FinancialLedgerService` paths, records audit, grants eligible signup rewards, and enqueues existing notifications in the transaction.
- The established approval control is maker/checker: active Support or Admin may submit, while a different active Admin confirms. A verification endpoint exists, but confirmation does not require `DepositClaim.verifiedAt` or a successful verification attempt. Typed-reference verification compares staff input with the player's submitted reference; it is not independent proof of settlement. Confirmation records the maker as journal verifier and sets `player_reference_match=true`. This is a material control gap to resolve before automating approval or credit.
- The current `PaymentProvider` interface supplies configured payment instructions only. It is not an ingestion, matching, or verification adapter.
- The `bingo-payment-gateway` Android app receives SMS, encrypts structured event payloads in Room, and queues WorkManager uploads. It enrolls using an Admin-issued one-time invitation and signs requests with a P-256 Android Keystore key. Parser v2 accepts only recognized incoming payment descriptions from the configured sender `127`, extracts the transfer amount/reference/sender phone/time, and does not require balance or receipt-link text. Masked payer numbers remain masked through ingestion and are compared only for visible-digit consistency. Backend enrollment, signature validation, heartbeat/configuration sync, event ingestion, exact candidate matching with durable recovery, Admin device lifecycle/configuration APIs, Admin-only event/metrics queries, and audited exception disposition/retry APIs are implemented locally. Trusted verification remains unimplemented. These changes have not been released or physically validated.
- Existing `IdempotencyService`, `AuditLogService`, `FinancialLedgerService`, `NotificationEventService`, Spring scheduling, Admin deposit APIs, and receiving-account configuration should be reused. Do not create a parallel wallet, ledger, notification, or approval system.

Current schema evidence includes the unique deposit reference in V2, receiving-account binding in V60, and verification/statement evidence and separation-of-duties schema in later migrations. Any future schema work must be a new forward-only Flyway migration; historical deposits and financial records must not be backfilled or reinterpreted automatically.

### Local database foundation and limits

The working tree contains V116-V122 migrations and entities for devices, events, candidate matches, selections, exceptions, and competing deposit claims. V116 creates the evidence/matching foundation and constrains SMS to `UNVERIFIED` with settlement `UNKNOWN`. V117 hardens candidate cardinality, evidence retention, verification, and duplicate wallet-credit integrity. V118 adds hashed, short-lived, single-use enrollment invitations; P-256 public-key credentials; request nonce and rate windows; device health fields; and an append-only audit table protected from update/delete by database triggers. V119 adds a transactional matching outbox and schedules pre-existing unmatched events for recovery. V120 adds expiring payer-phone fingerprints, direction-aware matching, payment/reversal reference uniqueness, and durable competing-claim records. V121 adds deposit verification modes and the audited automation pause. V122 binds a requested display name to new enrollment invitations while keeping legacy invitations usable. Admin APIs expose overview metrics, searchable/sortable event pages, device audit history, exception disposition, and matching retry. These APIs do not call wallet/approval services. Trusted-provider adapters remain absent; no deployed database Flyway history was inspected.

### Admin management console

The Admin-only `/payment-gateways/*` section contains overview, devices, received/unmatched payments, verification exceptions, reconciliation, and settings views. Metrics come from backend records, including durable equivalent-duplicate and conflicting-delivery totals. Only a masked payer projection is retained for staff display; transaction references are masked, and event matching, event verification, and deposit posting are shown as separate states. Reconciliation links into the existing deposit approval process rather than creating another settlement path.

Enrollment invitations bind the provider, receiving account, and requested device display name. The enrollment token is only returned to the Admin once, and the enrolled device must use the assigned name. Credential rotation remains device-initiated; no Admin remote rotation endpoint exists. Admins can enable/disable Telebirr SMS processing and update the audited exact sender allowlist from provider settings; V128 seeds sender `127`, currency `ETB`, timezone `Africa/Addis_Ababa`, and parser v1. V129 upgrades the supported parser to v2 and adds masked-phone evidence. Signed device heartbeats synchronize settings to enrolled devices. The sender ID is only a local filter and is not proof of settlement. Automatic matching, heartbeat timeout, retry policy, reconciliation schedule, and exception thresholds remain backend/deployment-managed or unavailable in the Admin UI. `AUTOMATIC_VERIFIED` remains unavailable until independently trusted verification and explicit policy authorization are integrated.

### Provider catalog and receiving-account binding

The Admin payment-gateway API exposes a backend-owned provider catalog at
`GET /api/v1/admin/payment-gateway/providers`. The catalog currently lists
Telebirr only; gateway enrollment, event ingestion, and Player deposits remain
provider-specific capabilities and are not implied for unimplemented providers.
The Admin settings page shows those capabilities and current eligibility, while
gateway registration filters receiving accounts by the persisted provider code.
Migration V149 adds that code to receiving accounts and binds existing Telebirr
accounts forward-only. Unknown account names are not treated as implemented
providers, and an enrollment is rejected unless the selected account is bound
to the requested implemented provider. Adding another catalog entry requires
its parser/ingestion and deposit-processing paths to be implemented and tested
first; catalog visibility alone must not authorize evidence verification or
wallet credit.

### Provider and parser compatibility

V135 stores an immutable provider-configuration history and records the captured provider-configuration version on each gateway event. Event assignment version, parser version, and provider-configuration version are retained with the original queued payload; retries must not recapture or rewrite those values. Heartbeat responses carry the supported/deprecated parser lists, provider configuration version, and the device's known parser version. Android applies assignment and provider settings as one encrypted snapshot and rejects a response whose version is older than its stored version or whose fields changed without a version increment. Existing device authentication and revocation checks still run before event idempotency lookup.

| Parser version | State | Backend handling |
|---|---|---|
| `telebirr-incoming-template-v1` | Deprecated, compatibility supported | Accept structurally valid queued events while listed; do not use for new Android releases. |
| `telebirr-incoming-template-v2` | Deprecated, compatibility supported | Accept structurally valid queued events while listed; do not use for new Android releases. |
| `telebirr-incoming-template-v3` | Current | Preferred parser for new gateway releases. |
| Any unlisted version | Unsupported | Return a suspended `UNSUPPORTED_PARSER_VERSION` outcome so the event remains recoverable; never treat it as verified. |

Staged upgrade procedure: upgrade the backend first while leaving the Admin default parser at the existing version; upgrade devices in groups, letting each device report its parser version and retaining its queued event snapshots; then move the default parser for devices that have not reported a parser version after Admin confirms the rollout. The Admin setting controls the fallback parser only; new devices report their installed parser independently. Deprecation procedure: release the replacement parser first; keep old parsers supported while enrolled devices and durable queues drain; use the Admin compatibility view and event/device version telemetry to establish that no old-version queue remains; then remove the version only in a reviewed backend release with an announced recovery window. A removal must not delete local events. Re-enabling a provider resumes temporarily suspended uploads. A provider-ingestion pause suspends new uncommitted events, while an authenticated retry of an already committed event ID is still acknowledged idempotently before mutable setting checks. SMS-only evidence remains unverified in every version.

Telebirr timestamps are fixed to `Africa/Addis_Ababa` (UTC+03:00) in the backend and Flutter parser. Admin cannot independently change the timezone. A future timezone change requires a coordinated parser/configuration release and must not reinterpret stored event timestamps. Sender `127` remains the V128 default and is configurable through the audited exact allowlist.

### Reversal SMS limitation

The production Android registry has an explicit `ReversalMessageParser` extension point, but has no enabled Telebirr reversal parser because no sanitized actual reversal/refund samples or verified provider semantics have been supplied. A message from configured sender `127` containing suspected reversal/refund language is never passed to the incoming-payment parser and never queued as a deposit payment. The gateway increments a bounded local diagnostic counter and sends that count in its next authenticated heartbeat; Spring Boot raises a deduplicated `UNSUPPORTED_REVERSAL_MESSAGES` Admin operational alert. No message body or personal data is included.

Existing backend event handling supports synthetic/authorized reversal events as a separate `event_kind`, keeps reversal identity distinct from payment identity, records `PAYMENT_REVERSED` exceptions for both arrival orders, and prevents a pending SMS-assisted deposit from posting while an accepted reversal is present. A reversal after a wallet credit only produces an exception/reconciliation finding; there is no automatic ledger rewrite or wallet debit. The current same-account/same-reference correlation is provisional and must not be treated as confirmed Telebirr behavior until the provider format and reference semantics are reviewed. Before enabling a parser, obtain sanitized examples for each reversal/refund type, confirm whether the message reference identifies the original transaction or the reversal, and confirm amount, direction, timing, partial refund, and duplicate-delivery semantics with the business/provider.

### Automatic approval readiness

The official [Telebirr `queryOrder` guide](https://developer.ethiotelecom.et/docs/H5%20C2B%20Web%20Payment%20Integration%20Quick%20Guide/queryOrder) describes querying a merchant order using `merch_order_id`, an identifier generated by the merchant. Sunset Bingo's current flow accepts direct transfers to an assigned receiving account and receives a provider transaction reference by SMS; it does not create that merchant order. The documented query therefore does not establish that the current SMS references can be authoritatively verified. Do not query or scrape receipt URLs from messages.

The normalized provider-report import is an Admin-submitted data path, not a provider-authenticated verification integration. Its audit trail alone is insufficient to enable automatic wallet credit. Keep automatic approval unavailable until Telebirr confirms a supported lookup/report mechanism for this transfer flow, its source authenticity and reference mapping are established, and the business explicitly authorizes limits, reversal handling, and automated posting controls.

The model binds each device to one receiving account, which supports the current singular association requirement; register separate devices for separate accounts. Event provider/account/reference/kind uniqueness permits a payment and its corresponding reversal while rejecting duplicate events of the same kind at the database boundary. V117 changes candidate cardinality without converting any SMS match to a verified payment. The `verification_evidence_reference` column on a candidate row must not imply trust. A journal's optional event link is accepted only when a corresponding selected association exists; neither that selection nor SMS evidence establishes settlement. Do not alter V116; if it has been applied anywhere, V117 is the forward-only correction.

## Executive design

Use the existing local Android prototype as a design input, not as an approved production implementation. The target app is company-managed, receives only relevant payment notices, parses locally, encrypts a durable retry queue, and forwards minimal canonical events to the existing Spring Boot backend over authenticated TLS with device-scoped request authentication. The backend persists idempotently and matches in either arrival order. A match is a **candidate relationship**, not payment verification. It must not change deposit status, create a successful verification attempt, approve a deposit, or credit a wallet.

Keep `PaymentProvider` for customer-facing instructions. Add separate provider-neutral contracts for event sources, parsing, matching, and trusted confirmation. The first event source is `TELEBIRR_SMS_UNTRUSTED`; a future independently authenticated API or settlement feed can have a distinct source type. Never infer payment trust from a sender ID, SMS wording, device credential/signature, parser result, or successful match. The Ethiopian Telecom developer portal documents H5 B2B merchant order creation and a notify URL, but that is not evidence of an inquiry/settlement API for the existing player-to-company account-transfer flow. Provider contract, callback authentication, settlement finality, and reversal semantics remain unverified and require confirmation with Telebirr.

<!-- mermaid-checked: no \n, no em-dash/en-dash, no {} in labels, subgraphs are id["label"], arrows are -->|"label"|, all subgraphs closed by end, ids unique -->
```mermaid
flowchart TD
    subgraph Clients["Client applications"]
        Player["Player app"]
        Gateway["Managed Android gateway"]
        Admin["Admin portal"]
    end
    subgraph Backend["Existing Spring Boot and proposed adapters"]
        DepositApi["Existing deposit API"]
        EventApi["Proposed device event API"]
        Matcher["Proposed deposit matcher"]
        Verify["Existing verification and trusted adapter"]
        Approval["Existing maker checker approval"]
        Wallet["Existing wallet and ledger"]
    end
    subgraph Data["MySQL records"]
        Claims[("Deposit claims")]
        Accounts[("Receiving accounts")]
        Inbox[("Untrusted SMS event inbox")]
        Matches[("Match candidates")]
        Attempts[("Verification attempts")]
    end
    subgraph Providers["External payment sources"]
        Sms["Telebirr SMS"]
        Trusted["Future trusted provider source"]
    end

    Player -->|"submits deposit"| DepositApi
    DepositApi -->|"creates pending claim"| Claims
    DepositApi -->|"reads account choice"| Accounts
    Sms -->|"untrusted notice"| Gateway
    Gateway -->|"device authenticated batch"| EventApi
    EventApi -->|"stores event only"| Inbox
    Claims -->|"candidate input"| Matcher
    Inbox -->|"candidate input"| Matcher
    Matcher -->|"stores nonfinancial relationship"| Matches
    Matches -->|"shows evidence and exceptions"| Admin
    Trusted -->|"independent confirmation"| Verify
    Admin -->|"manual review action"| Verify
    Verify -->|"records evidence and actor"| Attempts
    Verify -->|"approved evidence only"| Approval
    Approval -->|"existing transactional credit path"| Wallet
```

### Trust boundary

An SMS can be spoofed, delayed, duplicated, reformatted, replayed, or generated by a compromised phone/app. A device key proves only that an enrolled device sent a payload; it does not prove Telebirr sent the SMS or that a transaction settled. SMS-derived data may help staff find a request, but only independently trusted confirmation can authorize a future automated financial action.

Acceptable independent confirmation requires an authenticated provider source or independently obtained and reconciled settlement statement, with account ownership, final settlement state, provider transaction ID, amount, currency, timestamp, reversal/correction handling, and replay protection. The public [Ethiopian Telecom H5 B2B Web Payment documentation](https://developer.ethiotelecom.et/docs/H5%20B2B%20Web%20Payment%20Integration/Introduction) describes merchant order creation and a notify URL. It does not establish that a provider API can verify arbitrary transfers to the existing company account, or that a callback alone is authoritative. Until the provider confirms a suitable contract, preserve human review and the existing maker/checker control.

## Components and responsibilities

| Boundary | Responsibility | Must not do |
|---|---|---|
| Gateway device management | Enroll/revoke company devices; bind provider and one or more receiving accounts; manage public-key/certificate fingerprints, parser/app versions, heartbeat, health, and audit. Admin-only. | Accept player/admin JWTs as device credentials or display full account/phone data unnecessarily. |
| SMS collection (`bingo-payment-gateway`) | Filter configured sender/template combinations; create stable local event IDs; parse on device; store and retry until server acknowledgement; expose queue health. | Read/upload unrelated personal SMS, treat sender ID as authentication, or approve deposits. |
| Payment event ingestion (Spring Boot) | Authenticate device, validate signature/nonce/time bounds and account assignment, rate-limit, persist idempotently, return per-event acknowledgements. | Trust device-provided parser outcome as payment truth or call wallet/ledger services. |
| Payment parsing | Versioned provider-specific parser maps recognized formats to a provider-neutral event. Unknown/ambiguous formats are quarantined. Keep synthetic fixtures in tests. | Log/store complete message bodies or silently reinterpret unknown formats. |
| Deposit matching | Match events and claims arriving in either order. Apply deterministic exact reference/account/amount/currency checks and optional payer/time checks; emit candidate or exception status. | Mark funds verified, mutate deposit status, or initiate a financial posting. |
| Payment verification | Record how authoritative evidence was obtained, its source/account/reference/amount/status, and reviewer or trusted-provider identity. Reuse the deposit verification/audit model where safe, extending it rather than introducing duplicate workflow. | Convert an SMS-only match into successful verification. |
| Wallet credit | Keep existing wallet transaction and ledger posting paths as the only monetary effects. Any automated trigger requires an approved policy and independently trusted final confirmation. | Create a second gateway-specific wallet-credit implementation. |
| Financial reconciliation | Compare provider settlement evidence, matched events, deposit journals, ledger, and wallet transactions. Exceptions remain visible and actionable. | Auto-adjust historical balances or conceal unmatched/reversed payments. |
| Exception management | Use the existing Admin deposit experience and authorization model to view candidate matches, mismatch reasons, gateway health, and evidence provenance; keep audit history. | Add a separate monitoring application or expose payer PII to unauthorized staff. |

### Component relationships

The diagram distinguishes existing deposit and accounting services from proposed gateway components. The matcher has no dependency on wallet-credit services; the only credit path remains the existing deposit approval implementation.

<!-- mermaid-checked: no \n, no em-dash/en-dash, no {} in labels, subgraphs are id["label"], arrows are -->|"label"|, all subgraphs closed by end, ids unique -->
```mermaid
flowchart LR
    subgraph Edge["Client and provider edge"]
        cPlayer["Player app"]
        cGateway["Android gateway prototype"]
        cAdmin["Admin portal"]
        cSms["Telebirr SMS"]
        cProvider["Future provider confirmation"]
    end
    subgraph Services["Spring Boot services"]
        cDeposit["Existing deposit service"]
        cDeviceApi["Proposed device API"]
        cParser["Provider parser adapter"]
        cMatcher["Proposed matcher"]
        cVerifier["Existing verification plus trusted adapter"]
        cApproval["Existing maker checker approval"]
        cWallet["Existing wallet and ledger"]
    end
    subgraph Stores["MySQL persistence"]
        cClaims["Deposit claims"]
        cAccounts["Receiving accounts"]
        cEvents["Untrusted events"]
        cCandidates["Match candidates"]
        cAttempts["Verification attempts"]
    end

    cPlayer -->|"submits request"| cDeposit
    cDeposit -->|"persists"| cClaims
    cDeposit -->|"reads"| cAccounts
    cSms -->|"untrusted input"| cGateway
    cGateway -->|"authenticated event batch"| cDeviceApi
    cDeviceApi -->|"append only"| cEvents
    cClaims -->|"candidate input"| cMatcher
    cEvents -->|"candidate input"| cMatcher
    cMatcher -->|"nonfinancial result"| cCandidates
    cCandidates -->|"review evidence"| cAdmin
    cAdmin -->|"existing review action"| cVerifier
    cProvider -.->|"independent evidence"| cVerifier
    cVerifier -->|"records provenance"| cAttempts
    cVerifier -->|"eligible request only"| cApproval
    cApproval -->|"existing transaction"| cWallet
```

## Event and sequence diagrams

### SMS intake and acknowledgement

<!-- mermaid-checked: every participant uses `participant Id as "Label"`, no \n in aliases/messages/notes, every alt/opt/loop closed by end, no `:` inside any alias -->
```mermaid
sequenceDiagram
    participant SMS as "Telebirr SMS"
    participant App as "Managed Android gateway"
    participant Parser as "Local parser"
    participant Queue as "Encrypted local queue"
    participant API as "Spring Boot device API"
    participant Auth as "Device authentication"
    participant Inbox as "MySQL event inbox"

    SMS->>App: Deliver one message
    App->>Parser: Parse bounded recognized format
    alt Unknown or ambiguous format
        Parser-->>App: Return sanitized quarantine code
    else Recognized payment-like format
        Parser-->>App: Return canonical untrusted event
        App->>Queue: Persist encrypted event and stable event ID
        App->>API: Upload bounded batch over TLS
        API->>Auth: Check key, nonce, status, and device scope
        Auth-->>API: Active device and account binding
        API->>Inbox: Insert or resolve event ID
        alt New event ID
            Inbox-->>API: Commit event
        else Duplicate event ID with same payload
            Inbox-->>API: Return existing durable event
        else Event ID reused with different payload
            Inbox-->>API: Reject replay conflict
        end
        API-->>App: Return per-event durable acknowledgements
        App->>Queue: Remove only acknowledged events
    end
```

### Matching, including either arrival order

<!-- mermaid-checked: every participant uses `participant Id as "Label"`, no \n in aliases/messages/notes, every alt/opt/loop closed by end, no `:` inside any alias -->
```mermaid
sequenceDiagram
    participant Player as "Player app"
    participant Deposit as "Existing deposit API"
    participant Gateway as "Gateway event API"
    participant Matcher as "Spring matcher"
    participant DB as "MySQL deposits and events"
    participant Admin as "Authorized staff"
    participant Verify as "Trusted verification boundary"
    participant Maker as "Support or Admin maker"
    participant Checker as "Different active Admin"
    participant Wallet as "Existing wallet and ledger"

    Player->>Deposit: Submit amount, currency, reference, optional account
    Deposit->>DB: Save idempotent pending claim
    Gateway->>DB: Persist untrusted event with server account scope
    Matcher->>DB: Read bounded unmatched event and claim pages
    Matcher->>DB: Compare provider, account, reference, amount, and currency
    alt One exact candidate
        Matcher->>DB: Store candidate without changing claim state
        Matcher-->>Admin: Show candidate and evidence provenance
    else Missing, ambiguous, or conflicting candidate
        Matcher->>DB: Store exception and all candidate links
        Matcher-->>Admin: Show exception for manual investigation
    end
    Note over Matcher,Verify: A match never creates successful verification or a wallet posting
    Admin->>Verify: Obtain independent provider evidence or use approved manual evidence
    Verify->>DB: Record evidence source, result, actor, and UTC time
    Maker->>DB: Submit existing deposit approval
    Checker->>DB: Confirm as a different active Admin
    DB->>Wallet: Existing transactional wallet and ledger posting
```

### Proposed matching behavior

Matching should be deterministic and reversible because it has no financial effect:

1. Require provider, configured receiving-account identity, canonical transaction reference, amount, and currency. Require an exact one-to-one candidate in v1.
2. Use the existing Telebirr canonicalizer for the player claim reference for backward compatibility. Store provider/account scope separately; do not assume references are globally unique across providers or accounts.
3. Compare amount and currency exactly using `BigDecimal`/ETB scale rules. Reference match with amount mismatch is an exception, never a credit.
4. When supplied by the player and extracted by a configured parser, normalize payer phone and compare server-keyed HMAC fingerprints. Never store a plain hash or raw phone. Fingerprints include a key ID and expiry; a mismatch is an exception, not proof of fraud or settlement failure.
5. If a request has no bound receiving account, multiple candidates exist, a duplicate reference conflicts, or payer/amount differs, leave unmatched and route to manual review. Do not guess.
6. Store payment occurred time, device received time, and server received time separately as UTC instants. Device clock is untrusted. Delayed events remain eligible for manual review; age alone must not silently reject valid funds.

## Proposed data model

All persisted instants use UTC. The following is the target logical model after V116 and V117. Exact retention duration, indexes, and audit history still require operational and owner confirmation.

Android event delivery uses durable Room states `QUEUED`, `RETRYING`, `DELIVERED`, `TEMPORARILY_BLOCKED`, `REVIEW_REQUIRED`, and `PERMANENTLY_INVALID`. WorkManager retries only transient network/5xx/429 failures; configuration and credential failures remain blocked until configuration is restored. A valid backend acknowledgement is required before an event is marked delivered. Unreadable or structurally invalid events are quarantined with safe diagnostic codes and do not stop later events in the batch. Authorized retry actions only change queue state; they never rewrite the encrypted event payload. Local retention deletes only durably acknowledged `DELIVERED` events after 30 days; queued, blocked, review-required, and permanently invalid events are retained for explicit operational disposition.

Gateway parser compatibility is negotiated per device. The backend currently accepts incoming parser event versions v1, v2, and v3; v1 and v2 are deprecated but remain accepted for recovery. v3 is the preferred implementation and supports the inline transaction-reference layout. A gateway reports its parser version at heartbeat; older gateways without that field are served their last reported or last accepted parser version where known. Provider configuration version and assignment version are captured in each queued event and are never recomputed during retry. Existing event-ID retries are authenticated and resolved before mutable provider pause/version checks. New parser versions are deployed by first adding backend support, then rolling out devices, and only later deprecating an old version after Admin confirms no active devices report it and no queued/review events remain. Event-ID idempotency remains available after a parser version is deprecated.

The Telebirr SMS timestamp is interpreted in `Africa/Addis_Ababa` by both Android and Flutter. Admin cannot change this timezone independently; a different timezone requires a coordinated client parser release. The timestamp is converted to UTC at capture and stored with the parser/configuration versions, so later settings changes cannot reinterpret historical events.

| Entity | Important fields and constraints |
|---|---|
| `payment_gateway_devices` | Keep opaque identity, provider, status, app version, heartbeat, enrollment/revocation actor and time, and credential key ID/fingerprint. Store no private key, bearer secret, or raw SMS. Enroll and revoke through an audited Admin flow. |
| Device/account binding | V116 stores one required receiving-account FK and provider directly on each device. Register separate devices for separate account scopes. The server derives account scope from the authenticated device record, never from an event body supplied by the handset. |
| `payment_gateway_events` | Immutable ingestion evidence: globally unique event ID, enrolled device/provider/account scope, parser version, provider and normalized references, exact decimal amount/currency, separate provider/SMS/backend UTC times, and independent ingestion/parsing/matching/verification/settlement states. SMS is constrained to `UNVERIFIED` with settlement `UNKNOWN`. Store no raw SMS or plaintext payer phone. Optional phone HMAC fingerprints require a key ID and explicit expiry; message fingerprints must be HMACs of canonical minimal event data. Provider/account/normalized-reference uniqueness rejects a duplicate transaction reference. |
| `deposit_payment_matches` | Candidate edges between events and claims; multiple candidates per event or claim preserve ambiguity. Keep result/failure reason, time and evidence reference. A separate `deposit_payment_match_selections` row uniquely selects at most one eligible exact/manual association per claim and event, with actor/system, reason, and UTC timestamp. Financial journal event links require a selection; selection is not payment verification. |
| Existing `deposit_verification_attempts` | Extend the existing record with method, evidence reference, verification time, and responsible system, retaining existing evidence source and authorized reviewer. An event-linked `MATCHED` attempt is rejected; independent provider/manual verification can be recorded without linking the SMS event. |
| `payment_gateway_exceptions` | Sanitized exception code, event and optional claim links, lifecycle, resolver actor/time, and append-only resolution history. Avoid free-form SMS text, credentials, or raw payer phone. |
| Existing deposit journal and wallet transactions | Preserve existing balanced journal and operation/type uniqueness. A journal event link must reference a selected claim/event pair. A generated unique key prevents a second `DEPOSIT_CREDIT` for the same `DEPOSIT_CLAIM` even under a different operation ID. Neither constraint authorizes credit; existing approval/verification policy remains authoritative. |
| Existing `deposit_claims` | Preserve existing status and financial history. The claim request accepts an optional payer phone but stores only its keyed fingerprint with mandatory expiry. Payment-event payer data follows the same fingerprint/expiry pattern. The existing nullable receiving-account ID must route to exception handling rather than inferred account selection. |

### Proposed payment data relationships

The diagram shows the database boundary: event rows remain unverified, multiple match candidates are allowed, selected matches are one-to-one, and any journal event link must reference a selected association. Verification attempts reuse the existing table; SMS-linked attempts cannot have a successful `MATCHED` outcome. Wallet transaction claim references remain polymorphic, but the generated unique key enforces one deposit credit for a claim.

<!-- mermaid-checked: every attribute is `<type> <name> [<key>] ["<description>"]` with at most one of PK/FK/UK, no \n in descriptions, no {} in descriptions, every relationship label is double-quoted -->
```mermaid
erDiagram
    ReceivingAccount ||--o{ GatewayDevice : "scopes"
    ReceivingAccount ||--o{ SmsPaymentEvent : "scopes"
    GatewayDevice ||--o{ SmsPaymentEvent : "submits"
    SmsPaymentEvent ||--o{ MatchCandidate : "candidate evidence"
    DepositClaim ||--o{ MatchCandidate : "candidate evidence"
    MatchCandidate ||--o| MatchSelection : "may be selected"
    DepositClaim ||--o| MatchSelection : "selected once"
    SmsPaymentEvent ||--o| MatchSelection : "selected once"
    DepositClaim ||--o{ VerificationAttempt : "has attempts"
    SmsPaymentEvent o|--o{ VerificationAttempt : "optional untrusted link"
    SmsPaymentEvent ||--o{ PaymentException : "raises"
    DepositClaim o|--o{ PaymentException : "may concern"
    DepositClaim ||--o{ DepositClaimConflict : "contested reference"
    SmsPaymentEvent ||--o| MatchingOutbox : "processing work"
    DepositClaim ||--o| DepositJournal : "posts once"
    MatchSelection o|--o| DepositJournal : "supports association"
    DepositJournal ||--o{ JournalLine : "contains"
    DepositClaim ||--o| WalletTransaction : "deposit credit once"

    ReceivingAccount {
        int id PK
        string currency
        string maskedNumber
    }
    GatewayDevice {
        int id PK
        string deviceIdentifier UK
        int receivingAccountId FK
        string provider
        string status
    }
    SmsPaymentEvent {
        int id PK
        string eventIdentifier UK
        int gatewayDeviceId FK
        int receivingAccountId FK
        string normalizedReference
        string eventKind
        string transactionDirection
        decimal amount
        string currency
        string payerPhoneFingerprint
        string verificationStatus
    }
    DepositClaim {
        int id PK
        int playerId FK
        int receivingAccountId FK
        string normalizedReference UK
        decimal submittedAmount
        string payerPhoneFingerprint
        string status
    }
    DepositClaimConflict {
        int id PK
        int existingDepositClaimId FK
        int competingPlayerId FK
        int receivingAccountId FK
        string normalizedReference
        string status
    }
    MatchCandidate {
        int id PK
        int paymentEventId FK
        int depositClaimId FK
        string matchingResult
        string failureReason
    }
    MatchSelection {
        int depositClaimId PK
        int paymentEventId UK
        string matchingResult
        int selectedByUserId FK
        string selectedBySystem
        string selectionReason
    }
    VerificationAttempt {
        int id PK
        int depositClaimId FK
        int paymentEventId FK
        int reviewerUserId FK
        string evidenceSource
        string outcome
    }
    PaymentException {
        int id PK
        int paymentEventId FK
        int depositClaimId FK
        int resolvedByUserId FK
        string exceptionCode
        string status
    }
    MatchingOutbox {
        int id PK
        int paymentEventId FK
        string status
        int attemptCount
        string lastErrorCode
    }
    DepositJournal {
        int id PK
        int depositClaimId FK
        int paymentEventId FK
        string postingReference UK
        string currency
    }
    JournalLine {
        int id PK
        int journalId FK
        string accountCode FK
        decimal debitAmount
        decimal creditAmount
    }
    WalletTransaction {
        int id PK
        string operationId
        int depositClaimReferenceId
        decimal amount
        string currency
    }
```

Before adding uniqueness, establish Telebirr reference scope and collision behavior. Existing `deposit_claims.normalized_telebirr_reference` is globally unique. Changing that existing business rule to provider/account-scoped uniqueness may require a separately approved policy and forward-only migration; do not silently change it as part of gateway ingestion.

## Implemented gateway API contracts

Endpoints live in the existing Spring Boot application. Device credentials are P-256 public keys registered through an Admin invitation and are a distinct `ROLE_PAYMENT_GATEWAY` principal; the gateway filter rejects bearer Authorization headers and applies only to the gateway device routes. Other player/Admin endpoints do not authenticate this principal. Signed requests bind method, encoded path, timestamp, nonce, key ID, and the SHA-256 digest of the exact request body. The server enforces five-minute clock skew, one-time nonces, a 64 KiB request-body cap, 50-event batches, 60 device requests per minute, and 10 enrollment attempts per minute per source-IP fingerprint. Replaced keys have a five-minute recovery overlap; device suspension/revocation immediately blocks both current and previous keys.

### Device operations

- `POST /api/v1/admin/payment-gateway/enrollments` — Admin-only; creates a ten-minute invitation for an active Telebirr receiving account and either an authorized subscription ID or explicit single-SIM authorization. Returns the random enrollment token only at creation; only its SHA-256 hash is stored.
- `POST /api/v1/payment-gateway/enrollments` — accepts invitation token, device label/app version and a P-256 X.509 public key. Under a row lock, consumes the invitation once and returns the server device ID/key fingerprint and assignment version/SIM scope; no private key is uploaded or returned.
- `GET /api/v1/admin/payment-gateway/devices` — Admin-only inventory with separate authorization/credential status and heartbeat-derived online/offline health.
- `GET|POST /api/v1/admin/payment-gateway/provider-settings` — Admin-only provider configuration read/update. Updates require the current `expectedConfigurationVersion`, a reason, and a compare-and-set version increment; sender allowlist changes, enablement, parser default, and prior/new values are audited. The supported currency/timezone are fixed to ETB and `Africa/Addis_Ababa`. `MANUAL` and `SMS_ASSISTED` are exposed as supported modes; `AUTOMATIC_VERIFIED` remains unavailable. Ingestion continues to accept supported legacy parser payloads only to recover events captured before a gateway upgrade.
- `GET|POST /api/v1/admin/payment-gateway/health-settings` — Admin-only runtime health and matching policy. Updates use `expectedConfigurationVersion`, require a reason, enforce ordered stale/offline/extended-offline timings and bounded retry/alert values, and audit prior/new values. These settings do not control financial approval. Android's 15-minute WorkManager heartbeat is best-effort; it is not a guaranteed execution interval.
- `GET /api/v1/admin/scheduled-processes` — existing scheduler management surface; the gateway settings page displays the effective daily reconciliation interval, process status, and last successful run from this source. The reconciliation cadence remains backend-managed because the existing scheduler has no safe runtime interval-update contract.

### Trusted Telebirr verification blocker

The current deposit workflow accepts transfers made directly by a player to a company Telebirr receiving account. The official developer portal's `payment/v1/merchant/queryOrder` API is keyed by a merchant-generated `merch_order_id`; the documented flow creates that ID in the merchant's own `createOrder`/pre-order transaction before the customer pays. This does not establish support for querying arbitrary P2P transfer references captured from SMS. The portal also documents signed merchant callbacks for those merchant orders, but those callback fields do not make an unrelated direct transfer part of that order flow.

The official materials reviewed do not provide an authorized machine-to-machine contract for the public `transactioninfo.ethiotelecom.et/receipt/{reference}` page. A human-readable receipt URL or third-party parser is not accepted as authoritative integration evidence. No provider adapter is configured, and `AUTOMATIC_VERIFIED` remains unavailable; SMS ingestion/matching and the existing authorized manual statement-verification process remain separate.

Before implementation, obtain from Ethio Telecom through an authorized merchant integration channel:

1. Written confirmation whether this company account and direct customer-to-company transfers are eligible for automated verification, or whether the business must migrate to a merchant-initiated C2B collection product.
2. For the supported product, the official sandbox and production API/feed specification that can look up a payment by its provider transaction reference (or deliver an authoritative transaction feed), including account/short-code scoping and pagination/replay behavior.
3. The authenticated transport and response contract: credential issuance/rotation/revocation, request signing, provider response signature/certificate validation, source IP restrictions, rate limits, idempotency, and error/retry semantics.
4. Authoritative fields and semantics for transaction reference, exact recipient account identity, amount, ETB currency, payer identity evidence, provider transaction time, settled/final state, pending/failed states, reversals/refunds, and dispute/finality windows.
5. A statement on whether the receipt service is licensed and supported for backend automated verification, with a stable documented machine schema and authentication/availability contract if applicable. A public browser page by itself is insufficient.
6. Merchant onboarding approval, eligible business scope, required business/license/TIN and account documentation, product subscription, merchant short code/app ID, sandbox access, and a secure channel for production credentials. Never place credentials in source control or this document.
7. Synthetic sandbox examples covering settled, pending, failed, wrong-recipient, wrong-amount, duplicate, reversed, and unavailable results, plus the provider's expected notification/query reconciliation procedure.
8. Separate business-owner/finance approval for automatic wallet credit, including amount/velocity limits, exception routing, emergency pause ownership, system-actor attribution, and whether existing maker/checker separation requirements may be changed. Provider API access alone does not authorize automatic financial posting.

Until these items are supplied and validated in sandbox, no provider adapter or real-money automatic approval can be enabled.
- `POST /api/v1/admin/payment-gateway/devices/{deviceId}/suspend|activate|revoke` — Admin-only lifecycle controls. Device changes and enrollment/rotation write immutable V118 audit rows.
- `POST /api/v1/admin/payment-gateway/devices/{deviceId}/assignment` — Admin-only account/SIM reassignment with a required reason. Assignment history is versioned and audited; old events remain bound to their historical account.
- `POST /api/v1/payment-gateway/devices/{deviceId}/heartbeat` — signed app version, pending queue count, connectivity, SMS permission, and last client sync; response includes the current assignment and current provider configuration. Backend receipt time is authoritative for heartbeat age.
- `POST /api/v1/payment-gateway/devices/{deviceId}/events` and `.../events:batch` — individually signed events or a bounded batch. Provider/account scope is derived from the authenticated device's assignment history, not caller-supplied account data. Each event binds an assignment version, SIM subscription ID when exposed by Android, and SMS-received time; mismatched SIMs or out-of-window versions are rejected. Batch responses include one `ACCEPTED`, `DUPLICATE`, `REJECTED`, `CONFLICT`, or `RETRY` result per item; only durable accepts/identical retries appear in `durablyAcceptedEventIds`.
- `POST /api/v1/payment-gateway/devices/{deviceId}/credential:rotate` — current-key-signed P-256 key rotation. The old key is kept only for a five-minute recovery period to retry a lost rotation response.

The immutable gateway audit table stores actor/system IDs and credential fingerprints, but no raw invitation token, private key, or SMS text. Provider setting changes use the existing Admin audit log; values are structured identifiers, not credentials. The app obtains the SMS originating address from Android message metadata, requires an exact alphanumeric allowlist match, and never derives it from the SMS body or phone-normalizes the shortcode. Only the recognized incoming-payment template is queued; outgoing transfers, OTPs, failures, balance notices, promotional and unsupported messages are ignored. Suspected reversal/refund messages are diagnosed and alerted without parsing or queueing until validated samples and provider semantics exist. The request signing key is protected by Android Keystore; hardware-backed storage and hardware attestation are not guaranteed on every compatible device. MDM custody/attestation and physical-device behavior remain operational requirements.

### Implemented event request

```json
{
  "events": [{
    "eventId": "uuid",
    "messageFingerprint": "64-character-HMAC",
    "source": "TELEBIRR_SMS_UNTRUSTED",
    "verificationStatus": "UNVERIFIED",
    "eventKind": "PAYMENT",
    "providerTransactionReference": "provider-reference",
    "normalizedTransactionReference": "PROVIDER-REFERENCE",
    "amount": "250.00",
    "currency": "ETB",
    "providerTransactionTimestamp": "UTC-instant-or-null",
    "smsReceivedTimestamp": "UTC-instant",
    "deviceCapturedTimestamp": "UTC-instant-or-null",
    "parserVersion": "telebirr-sms-v1",
    "assignmentVersion": 1,
    "deviceSubscriptionId": 7
  }]
}
```

The backend validates the client-declared source and `UNVERIFIED` status, derives provider/account scope and server receipt time from the authenticated active device, and fixes ingestion/matching/settlement states. It treats all parser output as untrusted. Do not send raw SMS, player/deposit IDs, or an instruction to approve/credit. The client sends an extracted payer phone only in the signed HTTPS event request; the backend normalizes it and persists only a keyed fingerprint with expiry.

The device signature belongs in authenticated headers over a canonical request digest; it is not evidence that the payment itself is genuine. Same event ID and same stored evidence returns the original durable acknowledgement. Same event ID with different evidence and distinct events reusing a provider reference receive per-event conflict results. Event acceptance and its V119 matching-outbox row commit atomically. Matching is triggered after either event or deposit commits, and a scheduled recovery job retries failed matching work after restart. A match creates untrusted evidence only and cannot verify, approve, or settle a deposit. Payer phone is neither logged nor stored in plaintext.

### Trusted provider confirmation

Provider confirmation is a separate adapter and trust boundary. If Telebirr supports a server-to-server inquiry, the backend calls it using server-held credentials and records the authenticated response. If it supports callbacks, expose a provider-specific callback route only after verifying the documented signature, event ID, delivery/retry rules, finality status, account, and reversal behavior; where necessary, query the provider before treating the callback as final. Never reuse the Android event endpoint for trusted callbacks, and never let the handset supply a trusted settlement state.

### Admin review operations

- Existing deposit search/detail should show matching candidates, mismatch reasons, trust level, account binding, event time/ingest time, and source provenance, with masked references/phone.
- The existing Admin event history API is server-paginated and supports provider, matching, verification, parser, date, and sort filters. Its projection exposes parser state, provider/SMS/backend timestamps, a masked payer number, and receiving-account identity without returning raw SMS or payer fingerprints.
- Deposit detail evidence compares the player's submitted reference, amount, currency, payer profile, receiving account, and optional transaction time against the gateway event. It also reports field-level validation results and the persisted `MANUAL` or `SMS_PASTE` submission method. Transaction references follow the existing authorization-dependent masking rules.
- Proposed resolution API: `POST /api/v1/admin/payment-gateway/events/{eventId}/review` with an idempotency key and constrained action/reason. Resolving a match only associates evidence; it must not call wallet or ledger services.
- Device invitation creation, listing, activation, suspension, revocation and server-side audit are implemented under `/api/v1/admin/payment-gateway/**` and require `ADMIN`. An Admin-only endpoint lists masked open exception cases; resolving exceptions and staff verification remain unimplemented. Exact event-to-deposit candidate matching and durable retry are implemented. Existing deposit verification and maker/checker approval remain authoritative.
- New deposit claims persist `submissionMethod` (`MANUAL` or `SMS_PASTE`); omitted legacy requests default to `MANUAL`. Edited parsed values are submitted as `MANUAL`, and pasted SMS remains a player claim rather than trusted payment evidence.
- Never expose raw event content, payer fingerprints, or credentials.

## Exception and failure handling

| Condition | Required behavior |
|---|---|
| SMS before deposit | Persist event as unmatched; match when a later claim arrives. Retention window is a business/legal decision. |
| Deposit before SMS | Leave pending; event arrival triggers or is picked up by bounded Spring scheduled matching. |
| Duplicate message/retry | Device event UUID returns the original ACK. A second event with same provider/account/reference becomes duplicate/conflict evidence, not another match or credit. |
| Duplicate transaction reference | Quarantine and expose all candidate claims/events; never choose newest/first silently. |
| Wrong amount/currency | `AMOUNT_MISMATCH`/`CURRENCY_MISMATCH`; preserve manual review, no credit. |
| Wrong payer phone | Record a payer mismatch and route it to review; phone is corroborating data, not sole proof. |
| Multiple receiving accounts | Device/account assignment is server-managed; claim account must match. Missing/unbound/ambiguous account is manual exception. |
| Offline device | Encrypted durable Room/SQLite queue, bounded storage, exponential backoff with jitter, durable ACK semantics, heartbeat staleness alert. Do not silently drop or overwrite unacknowledged events. |
| Delayed message | Keep event and original/received/server timestamps; do not treat age as proof or automatic expiry. Route stale items for operator assessment. |
| Reversal/correction | Parse as a separate immutable event linked to original reference. Quarantine for authoritative confirmation and manual case handling. Never automatically debit a player's wallet or rewrite a prior journal. |
| Device compromise/loss | Revoke certificate/key and account bindings, quarantine events since last trusted checkpoint, alert authorized staff, preserve logs, rotate credentials, inspect provider statements, replace/wipe managed device. |
| Unknown SMS format | Persist minimal quarantined parse metadata and digest; no guessed amount/reference, no repeat log storm. Alert parser operations with aggregate rate-limited metrics. |

## Security, privacy, audit, and operations

- Company-owned, MDM-managed Android device; dedicated phone/SIM; screen lock, encryption, OS patch policy, app signing, managed distribution, remote wipe, and no personal SMS use. Restrict SMS permissions to the minimum Android role/permission model supported by the selected OS/distribution. Confirm Google Play policy or use approved private managed distribution.
- Filter by a reviewed allowlist but treat sender address as untrusted data. Parse known templates locally, validate strict lengths/amount/reference formats, retain parser version, and fail closed on ambiguity.
- Generate a hardware-backed Android Keystore signing key where supported. Provision/revoke per-device certificates; keep no reusable shared API secret in source, APK resources, or logs. TLS protects transport; signatures, nonce/timestamp checks and durable event IDs provide replay controls, not payment authenticity.
- Use dedicated gateway service identity, DB least privilege, account-scoped authorization, event size/rate limits, certificate rotation/revocation, and monitoring for stale devices, repeated parse failures, duplicates, and queue growth.
- Minimize data: do not forward whole SMS; never log phone numbers, complete references, SMS bodies, credentials, tokens, or account numbers. Mask references/phones in UI. Encrypt any retained sensitive value and define access/retention/deletion with the data owner.
- Append-only event and resolution history; audit actor, device, account binding, parser version, match decisions, manual resolutions, and trusted verification source. Preserve UTC instants; render through existing Ethiopian/local calendar and timezone conventions.
- Reuse Admin System Health/Scheduled Processes and existing notification services for rate-limited authorized-staff alerts. Spring Boot scheduled work should be bounded, indexed, short-transaction, checkpointable, and safe across retries; never put long parsing or network calls inside financial DB transactions.

## Implemented Spring Boot recovery and reconciliation

- `PaymentGatewayMatchingRecoveryJob` polls the durable matching outbox with a configurable delay. `app.payment-gateway.reconciliation-batch-size` bounds each pass to 1–100 events. A database lease prevents overlapping runs across backend instances; each event is processed in its own transaction and retry state is persisted with backoff.
- `PaymentGatewayDailyReconciliationJob` snapshots the previous UTC business day. Authorized administrators can run matching recovery and a selected-day report through the existing admin API. Processing runs persist trigger, outcome, timestamps, failure counts, backlog size/age, and error code; failed individual events produce a degraded/failed run instead of a false successful status.
- Official provider evidence is accepted only through the authorized normalized report import API. The reconciliation report compares that evidence with gateway events, claims, match records, trusted verification attempts, wallet credits, and ledger postings. SMS totals remain separately labeled evidence and are not represented as bank balances. Discrepancies are findings only; the job never credits a wallet or edits historical ledger entries.
- Daily report `categories` expose counts and decimal amounts for received, matched, verified, completed, unmatched, pending-verification, exception, reversal, and discrepancy activity. The discrepancy amount sums finding measures, which can overlap; it is not a net exposure or balance.
- Deduplicated health alerts cover missing/extended heartbeat, device-reported and backend processing queues, stalled delivery where a device reports pending events without recent successful delivery, parser failures, aged matching backlog, and terminal matching failures. Thresholds are configurable with `APP_PAYMENT_GATEWAY_*` settings and open alerts resolve when the persisted signal clears.
- Migrations V123 and V127 store run/lease state and extend supported alert types. Provider statements use the V123 normalized schema; no undocumented provider file format or arbitrary SMS receipt URL is consumed.

## Gaps and risks found in the current checkout

1. **Payer phone is absent** from the current player deposit request and `DepositClaim`; product description and implementation differ. Decide whether to collect it and establish privacy/retention controls.
2. **Verification is not enforced at credit time.** The current `/verify` endpoint records an attempt, but the `approve`/`confirmApproval` route does not require a successful verification record. A Support/Admin maker can submit the player-provided matching reference and a different Admin can confirm credit without that gate. Treat this as a high-priority financial-control defect; fix and regression-test it before enabling matching-based operations. No code was changed here.
3. **Typed reference verification is not independent evidence.** It compares staff input to the player's submitted normalized reference. A matching SMS also cannot close this proof gap.
4. **Provider parsing is disabled pending verified samples.** The Android app has provider-neutral parser/classifier interfaces and synthetic-only tests, but no production Telebirr parser is registered. Obtain approved, sanitized templates before implementing and enabling a provider parser; the current `PaymentProvider` only returns payment instructions. Independent trusted-verification adapters remain unimplemented.
5. **Existing reference uniqueness is global and Telebirr-specific.** Provider/account scope and normalization collision policy need an explicit migration design.
6. **Receiving-account binding may be null** for legacy claims and is nullable in the player request. These need an exception route rather than heuristic matching.
7. **Gateway APIs and client remain local, unverified work.** This checkout now contains invitation enrollment, device-key authentication, heartbeat/event ingestion, Admin lifecycle APIs, and client request signing. V119 clean/upgrade migrations and MySQL-backed API tests have not run here; staff exception review and trusted payment confirmation are still absent. The parser and timezone behavior still require approved sanitized provider fixtures and operational review.
8. **Telebirr authoritative API/settlement capability is unknown.** SMS must not be promoted to trusted evidence if no API or reconciled statement integration is available.
9. Android permission/distribution behavior, parser localization/format drift, phone personal-data rules, reversal handling, retention, monitoring ownership and production account/device operations require decisions.

## Business-owner decisions required before financial automation

Do not infer answers in code. Obtain approval for:

1. Whether automated wallet credit may bypass the current Support/Admin maker plus distinct Admin checker flow; if not, retain human checker approval even after provider confirmation.
2. What evidence qualifies as authoritative and final for a Telebirr payment; provider API/statement sources, settlement/finality states, reversals and correction windows.
3. Whether a successful independent verification must be mandatory before any manual maker/checker credit, and required separation between verifier, maker, checker, statement recorder and player.
4. Whether payer phone may be collected/stored and how long; whether HMAC-only matching is sufficient.
5. Exact matching policy for exact/partial/over/combined/split payments, fees, currency conversion, duplicate references across accounts, late SMS after rejected/cancelled claims and claims without account binding.
6. One-to-one transaction-to-deposit rule and what staff can do for ambiguous events.
7. Unmatched-event retention, audit retention, SMS/device event retention, data-subject requests and security incident handling.
8. Reversal treatment: dispute/hold, future withdrawal controls, recovery of spent credits, and who can authorize any debit/adjustment.
9. Receiving-account enrollment, device custody, shift handover, on-call escalation, acceptable offline duration, and operational SLA.
10. Whether Android app distribution is managed Play/private enterprise or another owner-approved channel, and supported Android/MDM baseline.

## Implementation phases

### Phase 0 — policy and control gap

- Confirm the decisions above and authoritative Telebirr source availability.
- Resolve the documented credit-gate gap: `confirmApproval` currently does not require successful independent verification. The owner must approve the required evidence and whether it is mandatory for every manual approval before changing that control. Once approved, implement it as a separate financial-control change and test direct API bypass, verifier/maker/checker separation, rejected claims, retries, and rollback without changing the existing maker/checker rule.
- Define data classification, retention, threat model, device incident runbook and acceptance metrics.

### Phase 1 — provider-neutral contracts and persistence

- Keep existing instruction provider. Add `PaymentEventSource`/provider adapter, `PaymentEventParser`, `PaymentEventAuthenticator`, `DepositPaymentMatcher`, `PaymentVerificationProvider`, and `DepositCreditApplicationService` boundaries within existing wallet packages; start with Telebirr only.
- Add forward-only tables for devices, device-account bindings, immutable events and match history. Add only the minimal approved claim payer-phone token if owner-approved. Use scoped uniqueness and indexes sized for event polling; no historical financial rewriting.
- Add device-scoped API contracts, OpenAPI, DTO validation and Admin APIs. Ensure event ingest and match services have no dependency on wallet-credit APIs.

### Phase 2 — backend ingestion and matcher in shadow/evidence-only mode

- Authenticate, rate-limit, validate, deduplicate and persist events; ingest never creates deposit verification or financial records.
- Match pending deposits and new events in both arrival orders with bounded Spring scheduler work and indexed lookups. Preserve immutable candidates/exceptions and idempotent outcomes.
- Add Admin drill-down to existing deposit review and System Health. Alert on revoked/quiet devices, oldest unmatched event, duplicate-reference conflicts and unknown parser rates.

### Phase 3 — Android gateway

- Create `bingo-payment-gateway` using the repository's Android conventions if available; otherwise use a small dedicated Android module, not a service. Implement allowlisted parsing, hardware-backed device signing, encrypted local queue, retry/ack, heartbeat, app update and revoke behavior.
- Do not ship production credentials in the APK. Use synthetic SMS fixtures only; test duplicate broadcasts, offline/restart, queue-full, device clock skew, parser drift and key revocation.

### Phase 4 — controlled pilot

- Pilot one test receiving account/device in shadow mode, compare candidate matches with independently obtained provider records, measure false match/miss rates, delayed-event lag and device uptime. Do not credit wallets from pilot SMS evidence.
- Run support training and incident drills, including compromise and reversal. Expand accounts only after operational and privacy acceptance.

### Phase 5 — optional trusted confirmation and automation

- Implement a distinct authenticated Telebirr API/settlement adapter only if the provider offers it and legal/security review approves it. Validate finality, account, amount, currency, transaction ID, idempotency and reversals independently.
- Require explicit owner approval to change maker/checker behavior. If approved, invoke the existing wallet/ledger posting path through a shared transactional credit service, with unique source reference, row locks, outbox, audit and kill switch. SMS alone remains ineligible. Keep exception/manual handling permanently available.

## Acceptance criteria

- SMS event ingestion and matching have **zero** side effects on deposit status, `deposit_verification_attempts`, wallet balances, wallet transactions, financial ledger, rewards or player approval notifications.
- Device signature/authentication, account scope, certificate revocation, nonce/replay control, batch limits, schema validation and access logs are tested; device credentials cannot call player/Admin APIs.
- Every event is idempotent across duplicate SMS, repeated batches, network timeout after persistence, device restart and backend restart. Same reference with differing amount/account/provider becomes a visible conflict.
- Both arrival orders match; exact amount/currency/account/reference succeeds as a candidate; amount/phone/account mismatch, null account, duplicate, delayed, malformed and reversal events remain nonfinancial exceptions.
- Raw SMS and unmasked phone/reference never appear in server logs, normal Admin responses, analytics or push notifications. Retention and deletion are tested.
- Parser tests use synthetic provider-format fixtures with versioning and unknown-format behavior; no personal or production SMS is used.
- Matching scale tests prove bounded query counts and no interference with live game scheduling; every query is indexed and paginated.
- Existing deposit maker/checker and manual exception flows remain backward-compatible. After owner approval of the evidence gate, direct API tests prove no credit occurs without that approved evidence and no same-actor maker/checker bypass exists. Until then, preserve current behavior and do not enable gateway-based credit.
- With a future trusted provider source, test invalid signatures, replay, wrong account/amount/currency, pending/reversed transactions, duplicate callbacks, DB rollback and concurrent confirmation against real MySQL. Assert one wallet transaction, one balanced ledger posting, correct audit, and no duplicate reward/notification effects.
- Migration clean-install and representative upgrade tests pass without modifying historical financial data. OpenAPI/Admin client contracts, English/Amharic/Tigrinya messages, UTC persistence, local display, dashboards and operator runbooks are updated.
- Device loss/revocation, offline recovery, queue exhaustion, backup/restore, alert delivery and rollback are demonstrated in isolated QA before rollout.

## Deliverables and release boundary

V116-V119 add persistence/security structures, and the current working tree adds enrollment, device authentication, heartbeat, per-event ingestion, durable matching recovery, and Android signing. None of these local changes has been committed, migrated against the approved isolated MySQL database, deployed, or physically tested. Candidate matching never performs independent payment verification, financial operations, or approval. Continue only after migration/integration gates and device operations are verified; preserve the requirement for independent provider/statement confirmation before any future automated financial action.

## PG-02 remediation update — 2026-12-21

The local `confirmApproval` path now requires the latest attempt to be a successful exact statement-backed verification for the same claim, assigned receiving account, normalized reference, amount and currency, with settled status and no accepted reversal. Player-reference-only attempts and SMS matches cannot satisfy this control. The verifier must remain active and authorized; the statement recorder, verifier and final Admin checker must be distinct. The journal records the evidence attempt and actual recorder, verifier, approval maker and final approver. SMS reservations remain supporting evidence only.

The existing Support/Admin maker plus distinct Admin checker workflow is retained. `AUTOMATIC_VERIFIED` confirmation remains unavailable; enabling automatic real-money approval still requires explicit business authorization and trusted provider verification. Migration V132 adds new journal provenance and constraints while leaving historical journal values and balances unchanged. Approved records that are not attested under the new evidence policy are exposed by the Admin-only read-only `/api/v1/admin/deposits/verification-discrepancies` report for review.

Before production use, the business owner must confirm that the existing `BANK_STATEMENT_RECONCILIATION` procedure means an authorized staff member independently checked a trusted provider statement or portal, and approve its settlement/reversal review window. The current application records the statement entry and staff attestation; it does not itself connect to a Telebirr provider API or authenticate an official statement file. Historical discrepancy rows must be reviewed manually; this implementation does not amend prior journals or wallet balances.

### PG-09 validation contract

All three applications use ASCII `251` plus nine digits as the canonical Ethiopian mobile representation; local `09…`/`07…`, `9…`/`7…`, `+251…`, and `00251…` inputs normalize to that form. The Telebirr SMS sender short code `127` is an origin identifier and is never passed through mobile-number normalization.

A masked mobile must begin with an Ethiopian mobile prefix (`2517` or `2519`), contain a bounded run of supported mask glyphs, and end with 2–6 visible digits. The visible digits must leave at least one hidden position within the 12-digit canonical number. We do not infer hidden digits or assume the number of mask glyphs equals the count of hidden digits. Masked consistency remains supporting evidence, not complete payer identity verification.

Payment references remain opaque. Shared canonicalization trims, uppercases and removes non-ASCII-alphanumeric characters; references are limited to 120 input characters. Positive amounts use exact decimal syntax, at most 17 integer digits and 2 fractional digits (`DECIMAL(19,2)`). Provider local timestamps are parsed strictly in `Africa/Addis_Ababa` (UTC+03:00) and stored as UTC instants.

The gateway now distinguishes the provider transaction instant, SMS service timestamp, device capture instant and backend receipt instant. Legacy queued events can omit device capture time; newly captured events carry it. These timestamps are operational metadata and do not independently establish settlement.

`Africa/Addis_Ababa` is the configured contract based on the supplied expected timezone. This workspace has no authorized actual provider statement/device record with which to independently verify that assumption; business operations should confirm it against a sanitized, authoritative record before relying on timestamp comparisons for disputes.
