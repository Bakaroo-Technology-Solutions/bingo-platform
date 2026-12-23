# Data Architecture & Persistence Layer

The backend owns the platform's relational business data in MySQL, with Hibernate/JPA entities and Flyway-managed schema evolution. The internal Android payment gateway has a separate, local Room database for encrypted queued evidence; it does not own financial records.

## Database Configuration

| Service/Module | DB Type | Profile | Driver | Connection | Migration Tool |
|---|---|---|---|---|---|
| Bingo backend | MySQL 8 | Default and dev | MySQL Connector/J | Local MySQL schema; UTC JDBC timestamps | Flyway; Hibernate validates the schema |
| Bingo backend | MySQL 8 | QA | MySQL Connector/J | Configured isolated QA schema | Flyway; validation enabled and clean disabled |
| Bingo backend | MySQL 8 | Production | MySQL Connector/J | Environment-configured host and schema with verified TLS identity | Flyway; validation enabled and clean disabled |
| Bingo backend | MySQL 8 | Performance test | MySQL Connector/J | Guarded disposable performance schema | Flyway disabled; schema must be prepared separately and Hibernate validates it |
| Payment gateway Android app | SQLite | Android app | Android SQLite driver through Room | Private app database on device | Room schema version 1; no upgrade migration is currently defined |
| Player and Admin web clients | None | All | None | Access backend APIs; no direct database connection | None |

The backend uses HikariCP through Spring Boot defaults. Flyway migrations are authoritative; Hibernate does not create or update tables. Development bootstrap data is programmatic and opt-in; no general `data.sql` seed file was found.

## Data Ownership per Service

| Service | Tables Owned | ORM Framework | Caching | Notes |
|---|---|---|---|---|
| Bingo backend - user and authentication | `users`, authentication attempt state, activation and reset records | Hibernate/JPA | None detected | User identity and account state are shared by backend domains |
| Bingo backend - wallet and payments | `wallets`, `wallet_transactions`, `deposit_claims`, `deposit_receiving_bank_accounts`, transfers, withdrawal requests, payment gateway tables, financial journals | Hibernate/JPA plus Flyway SQL | None detected | Financial posting and idempotency remain backend-owned |
| Bingo backend - game | Rooms, sessions, tickets, draws, claims, prize entitlements | Hibernate/JPA | None detected | Game and prize records share the backend MySQL schema |
| Bingo backend - audit and support | Audit log, support tickets, messages and internal notes | Hibernate/JPA | None detected | Audit and support records are persisted in the same schema |
| Bingo backend - notifications and reporting | Notification events, inbox, preferences, delivery attempts, report definitions and executions | Hibernate/JPA | None detected | Scheduled processing is in-process Spring Boot work |
| Payment gateway Android | Local `payment_events` queue | Room | None | AES-GCM encrypted event payloads; local records are not a financial ledger |
| Player and Admin clients | No owned tables | None | No persistent client cache identified here | Read and mutate data through backend APIs |

## Entity Model

<!-- mermaid-checked: every attribute is `<type> <name> [<key>] ["<description>"]` with at most one of PK/FK/UK, no \n in descriptions, no {} in descriptions, every relationship label is double-quoted -->
```mermaid
erDiagram
    User ||--|| Wallet : "owns"
    User ||--o{ DepositClaim : "submits"
    DepositReceivingBankAccount ||--o{ DepositClaim : "receives"
    Wallet ||--o{ WalletTransaction : "records"
    DepositReceivingBankAccount ||--o{ PaymentGatewayDevice : "configures"
    PaymentGatewayDevice ||--o{ IncomingPaymentEvent : "reports"
    DepositReceivingBankAccount ||--o{ IncomingPaymentEvent : "receives"
    DepositClaim ||--o{ DepositPaymentMatch : "has candidates"
    IncomingPaymentEvent ||--o{ DepositPaymentMatch : "matches candidate"
    DepositClaim ||--o| DepositPaymentMatchSelection : "has selected event"
    IncomingPaymentEvent ||--o| DepositPaymentMatchSelection : "selected for claim"
    User ||--o{ AuditLogEntry : "performs"
    BingoRoom ||--o{ GameSession : "schedules"
    GameSession ||--o{ Ticket : "contains"
    User ||--o{ Ticket : "owns"
    Ticket ||--o{ WinClaim : "supports"

    User {
        long id PK
        string displayName
        string normalizedPhone
        string email
    }
    Wallet {
        long id PK
        long ownerId FK
        decimal availableBalance
        decimal promotionalBalance
    }
    DepositReceivingBankAccount {
        long id PK
        string currency
        string status
    }
    DepositClaim {
        long id PK
        long playerId FK
        long receivingBankAccountId FK
        decimal submittedCashAmount
        string normalizedTelebirrReference UK
        string status
    }
    WalletTransaction {
        long id PK
        long walletId FK
        string operationId UK
        decimal amount
        string transactionType
    }
    PaymentGatewayDevice {
        long id PK
        string deviceIdentifier UK
        long receivingBankAccountId FK
        string status
        string credentialFingerprint UK
    }
    IncomingPaymentEvent {
        long id PK
        string eventIdentifier UK
        long gatewayDeviceId FK
        long receivingBankAccountId FK
        string normalizedTransactionReference
        string verificationStatus
        string messageFingerprint
    }
    DepositPaymentMatch {
        long id PK
        long depositClaimId FK
        long paymentEventId FK
        string matchingResult
    }
    DepositPaymentMatchSelection {
        long depositClaimId PK "also FK to DepositClaim"
        long paymentEventId FK
        long selectedByUserId FK
    }
    AuditLogEntry {
        long id PK
        long actorUserId FK
        string operationId UK
        string action
        datetime createdAt
    }
    BingoRoom {
        long id PK
        string name
    }
    GameSession {
        long id PK
        long roomId FK
        datetime scheduledStartAt
        string state
    }
    Ticket {
        long id PK
        long sessionId FK
        long ownerId FK
    }
    WinClaim {
        long id PK
        long ticketId FK
        string status
    }
```

JPA entities are under `bingo-backend/src/main/java/com/bakaroo/bingo/backend/feature/`; the gateway schema is introduced in Flyway migrations V116 and V117. Several gateway relationships are enforced by SQL foreign keys while the current JPA entities expose scalar IDs rather than object associations. Financial services use Spring transaction boundaries; entities generally map database timestamps as `Instant`.

## Key Repository Methods

| Service | Repository | Notable Methods | Purpose |
|---|---|---|---|
| Wallet and payments | `DepositClaimRepository` | `findByPlayerId`, `searchAdminDeposits`, `searchPendingAdminDeposits`, `findByNormalizedTelebirrReference`, `findByIdForUpdate` | Player/admin pagination, reference lookup and row locking |
| Wallet and payments | `WalletTransactionRepository` | `findByOwnerId`, `sumSignupRewardQualifyingCredits`, `sumEtbDepositCreditsPostedInCampaignWindow`, `findByReferenceTypeAndReferenceIdOrderByCreatedAtAscIdAsc` | Wallet history, financial aggregation and reference-linked transaction lookup |
| Wallet and payments | `WalletRepository` | Owner lookup and balance aggregates | Wallet reads and financial service access |
| Game | `GameSessionRepository` | Session-window and batch session queries | Session scheduling and administrative/game aggregation |
| Game | `TicketRepository` | Grouped ticket counts by session IDs and owner IDs | Bulk aggregation without per-session or per-player queries |
| Game | `WinClaimRepository` | Claim search and claim/session lookups | Claim review and session-scoped operations |
| User and authentication | `UserRepository` | Phone and role lookups, account state updates, token-hash lookup | Authentication and user lifecycle queries |
| Audit | `AuditLogRepository` | Chronological and filtered audit queries | Audit review and reporting |

Standard CRUD methods inherited from `JpaRepository` are omitted. The new gateway entities do not yet have dedicated Spring Data repositories or ingestion controllers.

## Caching Strategy

No Spring Cache, Redis, Caffeine, Hibernate second-level cache, or JCache usage was identified in the backend source. Data is read from MySQL through repositories; transient in-process state is used for work coordination, not as an authoritative financial cache. The Android app uses Room as a durable offline queue, not a shared cache.

## Data Ownership Boundaries

The Spring Boot backend is a modular monolith with one shared MySQL schema. Domain packages own their entities and repositories, while user identity, audit, wallet and game records are joined through database relationships and backend services. The web clients call backend APIs and do not access MySQL directly. The Android gateway stores a separate device-local queue and is expected to submit untrusted evidence to backend-owned payment event tables; SMS parsing and matching do not authorize a wallet credit.

### Data Classification & Sensitivity

| Entity | Sensitive Fields | Classification (PII/PHI/PCI/None) | Controls in Place |
|---|---|---|---|
| `User` | Display name, phone, email, password and token hashes | PII | Role-scoped backend access and hashed authentication secrets; database-at-rest encryption is not established by application configuration |
| `DepositClaim` | Player ID, payment reference, amount and review metadata | PII and financial | Access through authorized backend workflows; payment references are unique and audit-oriented |
| `Wallet`, `WalletTransaction` | Balances, amounts, operation and reference metadata | Financial | Server-side transactions, idempotency and ledger controls; no payment card data detected |
| `IncomingPaymentEvent` | Provider reference, amount, device and expiring keyed payer-phone fingerprint | PII and financial | Raw SMS and plaintext phone are not persisted; payer fingerprint key identifier and expiry are stored |
| `PaymentGatewayDevice` | Device identifier and credential fingerprint | Operational security data | Credential secrets are not stored in the entity; revocation metadata is persisted |
| `AuditLogEntry` | Actor, action, reason and metadata | PII and audit | Actor-linked, operation-id unique audit records; metadata must not contain secrets |
| Android `PaymentEvent` | Encrypted structured payment evidence and keyed fingerprint | PII and financial | AES-GCM payload encryption, Android Keystore HMAC, masked UI references, no raw SMS retention, delivered history pruned after 30 days |
| Game and support entities | Player identity, support message content and game activity | PII | Backend role and ownership checks; application-level encryption at rest was not identified |

No PHI or payment-card data was detected in the reviewed entity model. Database transport uses configured TLS in production; storage-level encryption depends on the database host and is not proven by this application configuration.
