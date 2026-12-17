# Player community features

The player app home opens Private Games, Daily Challenges and Leaderboard. The admin Community page shows aggregate activity and recent private rooms with reason-required entry moderation.

## Private games

An active player creates an invite-only game from an active public room template. Ticket price, patterns, prizes and ticket limits come from the existing room rules and are snapshotted by the existing session service. Hosts cannot edit these rules, manually draw numbers or approve wins.

Each host can have five unfinished rooms. Membership is capped at the smaller of the template capacity and 50. Scheduled starts must be within seven days. Invite codes are six-digit cryptographically random numbers, expire after 24 hours, and are stored only as SHA-256 hashes. Generating a new invite invalidates the previous code. Invite attempts are throttled per account. Invite codes are returned only by the invite generation endpoint, never by room listings or idempotency response storage.

Private rooms are excluded from public discovery. Membership is enforced on room/session reads, tickets, draw history, ticket issuance and WebSocket subscriptions. At least two distinct ticketed members are required for the host to start. Existing server draw scheduling controls play. Hosts can cancel only an open game with no tickets; funded cancellation remains an administrative support operation.

Private games always use selected-player access and never appear in public discovery. The host creates the game settings first, then searches for one or more players by phone number from the invitation manager. Lookup results include only active player accounts; invalid, unregistered, or self-owned numbers are reported as not found. The host can save selected players in an owner-scoped invite group, select multiple saved groups for one game, and reuse those groups for future games. Search requests are throttled per account.

Invited players see pending games only in their own Private Games list, where they can review the host and game settings and accept or decline. Acceptance adds the player as a member; only members can access the ordinary game details and ticket purchase routes. Hosts can view invited, accepted and declined statuses and add more invitees before the game starts, subject to the room capacity. A shared six-digit code does not bypass the selected-player allowlist.

Admin disabling closes new entry and ticket sales without reversing payouts or cancelling a funded game. Existing members retain access to their session. Private room display names may repeat; public room names remain unique.

## Daily challenges

Version 1 has three fixed rules:

| Challenge | Requirement | Points |
| --- | --- | --- |
| Finish a game | Participate in one completed public session | 20 |
| Explore rooms | Participate in completed sessions in two distinct public rooms | 30 |
| Verified Bingo | Receive an approved, validated win in a completed public session | 50 |

Only public sessions started and completed within the current business day qualify. Cancelled and private sessions do not qualify. Extra tickets never multiply progress. Progress is computed on the server from authoritative records. Claims are explicit, idempotent and transactionally unique per player/date/challenge. Points have no monetary value and do not write to wallets. Maximum earnings are 100 points per day. Claims must occur before the business day ends; a previously successful claim can still be replayed safely.

The business timezone defaults to `Africa/Addis_Ababa` through `app.business-timezone`. The API returns the business date, timezone and next reset instant. Rule changes should add a new version rather than reinterpret historical claims.

## Leaderboards

Daily, Monday-based weekly and all-time rankings use claimed challenge points. Period boundaries filter permanent claim records rather than deleting scores. Players opt in using a unique public alias and can opt out without losing points. Responses contain aliases, points and ranks; they do not expose account IDs, phone numbers or names. Disabled accounts are excluded. Equal scores share competition rank; stable alias ordering supports pagination. Page size is capped at 50. No client endpoint accepts arbitrary scores.

## Release and verification

Deploy the backend and apply the pending Flyway migrations, including
`V83__private_game_invitation_responses.sql`, before the updated Admin and Player
clients. Back up the production database through the normal deployment
process. Local tests do not authorize a production migration or deployment.

Current execution status belongs in the
[scenario matrix](qa/platform-e2e-scenario-matrix.md), not in this feature
guide. Historical test results do not certify the current release.

Design references: [Unity leaderboard features](https://docs.unity.com/en-us/leaderboards/features) and [period reset concepts](https://docs.unity.com/en-us/leaderboards/concepts/resets) inform period scoring; [UKGC RTS 7](https://www.gamblingcommission.gov.uk/standards/remote-gambling-and-software-technical-standards/rts-7-generation-of-random-outcomes) informs fixed rules during play. These references are design guidance, not certification or a statement of local regulatory compliance.

## Mobile action review — 2026-10-30

The home cards open their matching community screens. Requests use the shared authenticated Dio client and match `CommunityController` methods and routes.

| Control | Verified action |
| --- | --- |
| Create game | Save private game settings and open invitation management |
| Search registered players | Search one or comma-separated phone numbers; display matched accounts and explicitly identify invalid or unregistered numbers |
| Save selected players as a group / Select saved groups | Save owner-scoped reusable groups, select one or multiple groups, and send invitations to the private game |
| Share invite / Copy | Share or copy the generated six-digit invitation code; selected-player validation still applies |
| Pending game list row | Open invitation details; accept to join as a member or decline the invitation |
| Host invitation status / Manage invitations | Review invited, accepted and declined players; search and invite more players while the game is open |
| Game list row | Open that room's private details, or show the pending invitation response screen |
| Start game | POST the room's start endpoint; refresh state and hide controls once started |
| Cancel game | Require confirmation, POST cancellation, refresh state |
| Refresh / Try again | Fetch the corresponding list, room, challenge or leaderboard again |
| Claim points | POST the selected challenge code and server business date; preserve the idempotency key on retry; refresh server points |
| Ranking period / Previous / Next | Request the selected period/page; period changes reset page to zero |
| Public ranking profile / Save | PUT the edited alias and visibility; refresh rankings after success |
| Back in dialogs | Discard edits without mutation; pending submissions prevent system-back dismissal |

Fixed refresh callbacks that returned a Future from `setState`, stale action controls while refreshed data loads, empty create/join submission controls, missing template-load retry, and duplicate/prematurely dismissed pending actions. Pull-to-refresh is available on short lists and presents failures through the screen's retry UI. Host controls remain hidden for members, disabled rooms and non-open games; incomplete or already-claimed challenges cannot be claimed again through the UI.

Validation: Flutter analysis and the focused community interaction tests pass. The tests exercise the actual repository through an in-memory Dio HTTP adapter, asserting request methods, paths, payloads, query parameters and relevant idempotency headers. These checks do not claim physical-device testing or end-to-end validation against the deployed production backend.
