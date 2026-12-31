# Game administration and production operations policy

## Game mutation authorization

The Admin game API requires an authenticated staff identity and the
operation-specific effective permission at the controller and service
boundaries. Staff permissions are derived from active `user_staff_roles`;
legacy `ADMIN` and `SUPPORT` role authorities are not runtime authorization
fallbacks. `CUSTOMER_SUPPORT` has scoped viewing/support permissions, not
session creation, editing, starting, or cancellation permissions. Existing
state-transition checks, row locks, funding checks, and cancellation/refund
behavior remain in the game service. Scheduled operations use internal
service paths without an HTTP principal and are governed by the global and
per-job scheduling controls; the guarded QA `local-functional` lane also has a
fail-closed scheduler safety guard.

Private-game host operations keep their existing Player authorization and business-state checks. Scheduled room cadence continues to create future sessions through its internal repository path.

## API documentation

Springdoc API schema and Swagger UI remain enabled by default for local developer use. The `prod` profile disables both endpoints (`springdoc.api-docs.enabled=false` and `springdoc.swagger-ui.enabled=false`). Production ingress should not publish these paths as alternate static files.

## Actuator

Only `/actuator/health` is exposed over HTTP, for deployment health probes. It is publicly reachable but returns only overall status: component names and details are hidden. Environment, beans, configuration properties, and other diagnostic endpoints are not exposed over HTTP in production. Operational diagnostics should use the platform's authenticated logs/metrics facilities rather than enabling broad Actuator exposure.

## HTTP and WebSocket

REST routes use stateless JWT authentication and role matchers. The `/ws` HTTP route permits the WebSocket handshake; that does not grant application access. STOMP `CONNECT` requires a valid bearer token with current token-version and active Player-session checks. `SUBSCRIBE` is limited to the supported session destinations and session access is checked against the caller's role and private-game membership. Client origins remain constrained by the configured WebSocket allowed-origin list.
