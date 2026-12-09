# RETURNA Phase 8: security, reliability, and backend integrity

**Status: phase record.** The standing security description is [Security](security.md). The test count below is the count recorded at the end of this pass. It is not a later measurement. Re-run `./mvnw test` for the tree you have. See [Testing](testing.md).

Phase 8 is a hardening pass. It does not add fraud rules, change weights, ceilings, windows, or restriction triggers, and it does not turn enforcement on. Behaviour stays `shadow`. Restrictions stay `off`. Tender base stays `12`. Policy versions stay `returna-behaviour-v1.1`, `returna-exposure-v1`, and `returna-restriction-v1`.

The suite before these corrections was 276 tests, 0 failures. After them it is 284 tests, 0 failures, 0 errors, 0 skipped.

## What changed for callers

Anonymous `GET /api/v1/transactions` and `GET /api/v1/transactions/{id}` are no longer public. An employee session is required. A failed anonymous lookup is an empty `401` and does not reveal whether the sale exists. The sale payload is unchanged: receipt, store, register, lines, and paid price, and still no customer, employee, or tender.

CSRF for a browser client is `GET /api/v1/auth/csrf`. The response is `204` and sets `XSRF-TOKEN` (not `HttpOnly`). A later mutating request sends that value in `X-XSRF-TOKEN` and sends the cookie. An anonymous `401` does not leave the cookie; `sendError` can clear it. `POST /api/v1/auth/login` stays public and still requires the token.

The H2 console is no longer anonymous. It requires an employee session, stays limited to localhost (`web-allow-others=false`), and startup fails if that flag is true. CSRF stays ignored for `/h2-console/**` so the console UI can post. The JDBC password in `application.properties` is still `sa` / `possim`.

Operational failures that used to surface the thrown text now return `500` JSON with `status`, `error`, `code`, `message`, and `path`:

| Code | Message |
| --- | --- |
| `ROUTE_FAILED` | Tender authorization is unavailable |
| `BEHAVIOUR_EVALUATION_FAILED` | Behavioural evaluation is unavailable |
| `FINANCIAL_EVALUATION_FAILED` | Financial evaluation is unavailable |
| `DECISION_PERSISTENCE_FAILED` | The refund decision could not be stored |
| `RESTRICTION_PERSISTENCE_FAILED` | The operational restriction could not be stored |

The return stays `PENDING_AUTHORIZATION` or the reservation stays reserved, and a later attempt can still succeed. An agent timeout or a return-id or version mismatch is still `200` with `PENDING_MANAGER`, not this `500`.

A manager note is optional. It uses the same `String.trim()` as a justification: characters at or below U+0020 are removed, empty-after-trim is stored as null, and more than 1000 characters after trim is `400`. The note is not copied into activity evidence.

## Agent trust

`possim.tender.authorization-route=returna` requires `possim.returna.shared-secret`. Startup fails if that route is selected and the secret is blank. The POS sends `X-Returna-Token`. The agent refuses to start without `returna.shared-secret`, and a missing or wrong token is `401` with an empty body and is not scored. The POS treats that `401`, a timeout, a malformed body, an unknown decision, and a return-id or version mismatch as `AGENT_UNAVAILABLE` and holds. It does not approve.

A matching token is not a refund approval. `RefundDecisionEngine` still denies a route denial, and an agent `APPROVE` cannot pass an exposure ceiling, an enforced behavioural hold, or an active restriction. With the shipped shadow mode and restrictions off, an agent that has the secret and returns `APPROVE` under both ceilings can still settle. The local route is the default and does not use the secret.

No secret value is shipped. A local pair of processes uses the same secret on the command line.

## Durability

`DeploymentGuard` refuses to start when behaviour enforcement is `enforce` or restrictions are on, the datasource URL starts with `jdbc:h2:mem:`, and `possim.durability.allow-ephemeral-enforcement` is false. The dev profile stays in memory with both enforcements at their safe defaults, so it still starts. The opt-in is true only in `src/test/resources/application-test.properties`, which is not on the packaged classpath. A pilot that turns either enforcement on uses `application-durable.properties` (`jdbc:h2:file:./data/possim`).

## What was reviewed and left as it is

Settlement to `COMPLETED` still goes through `TenderService.complete` or `ManagerReviewService.decide` after the decision engine. Recovery cancels `PENDING_AUTHORIZATION` only. It does not settle, and it does not cancel a completed refund. A failed settlement does not consume grant capacity. The opener cannot approve their own review and cannot authorize their own employee restriction. Authentication does not clear a restriction.

Fresh manager re-authentication was not added. The authorization is the explicit decision, justification, scope, and cycle. A password field would be a new protocol.

Any authenticated employee can read any sale and any return in this single-store POS. Restriction status and manager decisions stay manager-only.

Repeated manager grants were not given a renewal cap or a fraud weight. A new qualifying reason reactivates the same restriction row and keeps the earlier cycle.

`OnDelete CASCADE` from a return to its refund decision and behavioural evaluation remains. The API does not delete a settled return. Deleting the parent row outside the API would delete that history.

`spring.web.error.include-message=always` remains for authenticated `ResponseStatusException` bodies. An unexpected exception that is not one of the five operational codes can still include its message for an authenticated caller. `spring.jpa.hibernate.ddl-auto=update` remains. There is no migration framework.

Cookies are not marked `Secure`. Set `server.servlet.session.cookie.secure` and serve the POS over TLS before any network that is not localhost. Forcing `Secure` would break the current HTTP demo.

## Demonstration configuration

Shipped defaults, enforcement unchanged:

- profile `dev` (in-memory) or `durable` if the rows should survive a restart
- `possim.tender.authorization-route=local`
- behaviour `shadow`, restrictions `off`
- do not set `web-allow-others`
- do not publish the H2 console off the machine

Reproducible enforcement demo, selected only by profile:

- `dev,demo`
- file `./data/demo-possim`, not the durable file and not `jdbc:h2:mem`
- behaviour `enforce`, restrictions `enforce`, exposure zone `UTC`
- the shipped `application.properties` values stay `shadow` and `off`

Controlled pilot that calls the agent:

- durable profile, or `demo` when the enforcement switches must be on
- the same non-repository secret on PosSim (`possim.returna.shared-secret`) and the agent (`returna.shared-secret`)
- turning either enforcement flag on against `jdbc:h2:mem:` will not start unless the ephemeral opt-in is set, and that opt-in drops rows on exit

This suite does not establish production fraud accuracy, production identity, or production storage. The Phase 7.1 figures stay synthetic.
