# Security

This is the security posture of the current POS and agent. The Phase 8 change record is [Security review](security-review.md). It did not turn enforcement on and it did not add a fraud rule.

The application is a single-store simulator. It is not a production identity system, and it is not a production payment integration.

## Trust boundaries

```mermaid
flowchart LR
    browser[Cashier browser or HTTP client]
    pos[PosSim :8080]
    db[(H2 database)]
    agent[Returna agent :8081]
    browser -->|session or Basic, plus CSRF on writes| pos
    pos --> db
    pos -->|X-Returna-Token when the route is returna| agent
```

The browser is not trusted with prices, totals, or decisions. The agent is not trusted to settle a refund. The POS is the only component that writes `COMPLETED`. A matching agent token is not an approval. With behaviour `shadow` and restrictions `off`, an agent that has the shared secret and returns `APPROVE` under both ceilings can still settle, because that is the shipped route behaviour.

The agent has no employee session and no database. It does not read the POS.

## Employee and manager authentication

`EmployeeUserDetailsService` loads `employees` by username and builds a Spring Security user whose roles are the `EmployeeRole` name: `CASHIER` or `MANAGER`. Passwords are BCrypt hashes. In the `dev` profile, `DemoTransactionLoader` rewrites the hash for `cashier` and `manager` to `dev-password` on every startup. Those accounts are not created when `dev` is off.

Authentication is an HTTP session (`JSESSIONID`) or HTTP Basic. `POST /api/v1/auth/login` is public and still requires CSRF. `GET /api/v1/auth/csrf` is public, returns 204, and sets `XSRF-TOKEN`. The cookie is not `HttpOnly`, because the client must copy it into `X-XSRF-TOKEN`. Cookies are not marked `Secure`.

Logout is `POST /api/v1/auth/logout`.

There is no second factor and no step-up at decision time. A manager grant or a manager review is the existing session plus the explicit request. The service loads the employee from that session and ignores any employee id in the body.

Failed anonymous requests are an empty 401. They are not stored against a user. There is no login-failure counter.

## Authorization

| Caller | May |
| --- | --- |
| Anonymous | `GET /api/v1/auth/csrf`, `POST /api/v1/auth/login` with CSRF |
| Any authenticated employee | Sale lookup, customer lookup, return workflow, `GET` of a return |
| `MANAGER` | List `PENDING_MANAGER` returns, post a manager decision, read or decide a restriction, recover `PENDING_AUTHORIZATION` |

`SecurityConfig` enforces the manager matchers. The services check `EmployeeRole.MANAGER` again.

Additional rules that are not a role:

- The employee who opened a return cannot `APPROVE` it. That manager can `DENY` it.
- A manager cannot authorize their own employee restriction.
- A session does not clear a restriction and does not approve a held return.
- Any authenticated employee can read any sale, any return, and any customer. This is a single-store POS with no store scoping.
- Customer search does not store the query. Purchase history does not reserve quantity, authorize a refund, or clear a restriction. A restricted customer can still be found. The return path still refuses that customer while enforcement is on.

CSRF is required on `POST`, `PUT`, `PATCH`, and `DELETE`, except `/h2-console/**`. An anonymous or CSRF failure does not reach a `501` stub. The application error body is for authenticated failures. See [Errors](api/errors.md).

## Agent authentication

`possim.tender.authorization-route=returna` requires `possim.returna.shared-secret`. Startup fails if the route is `returna` and the secret is blank. The `local` route ignores the secret.

The POS sends the secret as `X-Returna-Token`. The agent refuses to start while `returna.shared-secret` is blank. `AgentTokenFilter` rejects a missing or different token with an empty 401 before scoring.

The POS treats that 401 like any other unusable response: the refund is held with `AGENT_UNAVAILABLE`, not approved. The same hold covers a timeout, an empty body, a blank decision, and a decision outside `APPROVE`, `DENY`, and `MANAGER_REVIEW`. A body that echoes a different `returnId` or `version` is held as `STALE_DECISION`.

The secret is not stored in the repository. A local pair of processes receives it on the command line. There is no rotation mechanism in the code.

## Replay

There is no nonce, timestamp, or request signature.

| Action | What a repeat does |
| --- | --- |
| Agent `POST /api/v1/evaluate` | A captured body with the same token is scored again. The POS will not apply it unless `returnId` and `version` still match a return that is still `PENDING_AUTHORIZATION`. |
| `complete` while `PENDING_AUTHORIZATION` | Calls the route again. The lock and the version check allow one apply to commit. |
| Manager decision | The second call finds the existing review and returns 409. |
| Restriction decision | The client must send the current `actionSequence` and cycle. A retry of the request that created the current grant does not add capacity. After the grant is exhausted or expired, that same request does not create another one. |
| Authorization recovery | The first call cancels. A second call on `CANCELLED` returns the return and does not append another activity row, because the dedup key already exists and the status short-circuit returns first. |

Activity `dedup_key` is unique. A second insert with the same key fails rather than doubling the history.

## Input validation

The client cannot submit a unit price, a refund total, or a tender amount. Those fields on input are 400. The refund is `halfUp(quantity × original sale line actualUnitPrice, 2)`. Quantity must be positive and within the remaining returnable quantity, which includes other returns that still hold a `RESERVED` claim.

Reason and condition are trimmed and matched to the enums. An unknown value is 400. Tender type is deserialized as an enum and is not trimmed.

Return creation requires a completed sale. Store, register, business date, and the purchaser are copied from that sale. `PATCH /api/v1/returns/{returnId}` can set or clear the returning customer. It cannot replace the purchaser, the sale, or the calculated refund.

Manager notes and justifications are trimmed with `String.trim()` (characters at or below U+0020). Empty after trim is rejected for a justification and stored as null for a manager note. Length limits are 1000 characters after trim, and the recorded JSON must fit the activity or restriction-event column. A value that does not fit is 400 and the row is unchanged.

## H2 console

The console is enabled at `/h2-console`. `web-allow-others` must stay false. Startup fails if it is true. The console also requires an employee session. CSRF is ignored for `/h2-console/**` so the console UI can post. The JDBC user in `application.properties` is `sa` / `possim`. Frame options are `sameOrigin` so the console can render.

Do not publish the console off the machine. Do not point it at a database that holds anything but local simulator data.

## Operational failures

These are 500 JSON bodies with a fixed `code` and `message`. The thrown text is not the message.

| Code | Message |
| --- | --- |
| `ROUTE_FAILED` | Tender authorization is unavailable |
| `BEHAVIOUR_EVALUATION_FAILED` | Behavioural evaluation is unavailable |
| `FINANCIAL_EVALUATION_FAILED` | Financial evaluation is unavailable |
| `DECISION_PERSISTENCE_FAILED` | The refund decision could not be stored |
| `RESTRICTION_PERSISTENCE_FAILED` | The operational restriction could not be stored |

An agent timeout or a mismatched id is not one of these. It is 200 with `PENDING_MANAGER`.

`spring.web.error.include-message=always` remains. An authenticated `ResponseStatusException` includes `message`. An unexpected exception that is not one of the five codes can still include its message for an authenticated caller.

## Current limitations

- Cookies are not `Secure`. Set `server.servlet.session.cookie.secure` and serve the POS over TLS before any network that is not localhost. Forcing `Secure` would break the current HTTP demo.
- Dev passwords are in the repository and are reset on every `dev` startup.
- The agent secret is a static shared header. There is no replay window on the agent itself.
- There is no store-level or register-level access control.
- There is no rate limit and no lockout.
- `ddl-auto=update` and the H2 console are development settings.
- Deleting a return row outside the API cascades to its refund decision and behavioural evaluation.
- The suite does not establish production fraud accuracy, production identity, or production storage.
