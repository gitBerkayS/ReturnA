# Errors

Branch on the HTTP status. Application messages are English text for display and logs. They are not stable error codes, except where a message is the only way to tell two `409` results apart.

## Anonymous callers

Every API route except `POST /api/v1/auth/login` and `GET /api/v1/auth/csrf` requires an authenticated employee. Sale lookup is included.

Application errors are rendered by a forward to `/error`. That path is not public. An anonymous caller therefore does not receive the application status or the JSON body. The authentication entry point answers instead:

- Status `401`
- Empty body
- `WWW-Authenticate: Basic realm="Realm"`

This covers invalid login, a missing CSRF token on an anonymous unsafe request, an anonymous sale lookup, and an unknown path. The statuses in the endpoint pages (`400`, `404`, `409`) are what an authenticated caller receives.

`GET /api/v1/auth/csrf` is public and returns `204`. It sets `XSRF-TOKEN` when the cookie is absent. An anonymous `401` does not.

## Application errors

When the caller is authenticated, `@ResponseStatus` exceptions and `ResponseStatusException` use Spring Boot's error JSON. `spring.web.error.include-message=always` includes `message`.

```json
{
  "timestamp": "2026-12-08T08:51:07.430Z",
  "status": 404,
  "error": "Not Found",
  "message": "Transaction 99999 was not found",
  "path": "/api/v1/transactions/99999"
}
```

| Status | Typical cause |
| --- | --- |
| `400` | Bean validation at the edge (missing required query parameter, unreadable JSON, unknown enum) or `RequestValidationException`. |
| `401` | Invalid credentials while a session is already authenticated. Message: `Invalid username or password`. |
| `403` | Authenticated, but the CSRF token is missing or does not match, or the role is not `MANAGER` on a manager route. `message` is `Forbidden` for both. |
| `404` | Sale, return, or customer id is unknown, or the path has no handler (`No static resource ...`). |
| `405` | Method does not match the handler. Message: `Method 'POST' is not supported.` |
| `409` | The sale or return is in the wrong state for the operation, or two requests update the same return. |
| `501` | The handler is a stub. Empty body. Authentication and CSRF are enforced first. |

Malformed JSON and an unknown `tenderType` are `400`. The tender message names the accepted values: `CASH`, `ORIGINAL_CARD`, `STORE_CREDIT`.

## Stop-loss

A later `complete` on a return already held for financial exposure is `409`. The message is the same sentence as any other held return. The body is not the Spring error envelope:

```json
{
  "status": 409,
  "message": "Return is waiting for manager review",
  "code": "STOP_LOSS",
  "enforcement": { "code": "STOP_LOSS" }
}
```

`enforcement` is the same object as on the return. A behavioural hold that did not cross a ceiling still uses the Spring error envelope and has no `code`.

## Scope restriction

A blocked create, item change, tender change, returning-customer association, completion, or manager `APPROVE` is `409` when persistent restriction enforcement is on and a relevant customer or employee is restricted. Association checks the purchaser, the current returning customer, the proposed customer, and the employees. The body is not the Spring error envelope. `restrictionId` is present for a manager and omitted for a cashier. Scores and exposure amounts are not included.

```json
{
  "status": 409,
  "code": "SCOPE_RESTRICTED",
  "message": "Manager approval is required before this operation can continue",
  "managerApprovalRequired": true,
  "retryable": false,
  "scope": "CUSTOMER",
  "state": "ACTIVE"
}
```

`state` can also be `AUTHORIZED` when a grant exists but is expired, exhausted, or smaller than the refund. Scores and exposure amounts are still omitted.

`complete` that is allowed to run and is then held is still `200`. The return `status` is `PENDING_MANAGER`. That is not a completed refund. The rules are in [Restrictions](../restrictions.md).

A manager authorization or recovery conflict (`ReturnCompletionException`), a validation failure (`RequestValidationException`), and an unknown customer (`CustomerNotFoundException`) return `status`, `error`, `message`, and `path`. `SCOPE_RESTRICTED` keeps the body above and is not this envelope. An unknown customer message is `Customer {id} was not found`, or `Customer was not found` when the path is not a positive integer. The non-numeric path is not copied into the message.

## Operational failures

A route that throws, and a behavioural, financial, decision, or restriction write that fails inside settlement, return `500`. The body is the application envelope plus `code`. The message is fixed. The route's own exception text is not included. The return stays `PENDING_AUTHORIZATION` and the reservation stays `RESERVED`. A later `complete` can retry it.

| `code` | Message |
| --- | --- |
| `ROUTE_FAILED` | `Tender authorization is unavailable` |
| `BEHAVIOUR_EVALUATION_FAILED` | `Behavioural evaluation is unavailable` |
| `FINANCIAL_EVALUATION_FAILED` | `Financial evaluation is unavailable` |
| `DECISION_PERSISTENCE_FAILED` | `The refund decision could not be stored` |
| `RESTRICTION_PERSISTENCE_FAILED` | `The operational restriction could not be stored` |

An agent timeout or a response that cannot be correlated is not this table. Those hold the return with `200` and `PENDING_MANAGER`. See [Architecture](../architecture.md#agent-failure).

## Optimistic locking

Returns use a numeric `@Version`. A conflicting update is `409` with a one-field body, not the envelope above:

```json
{ "message": "The return was updated by another request. Load it again and retry." }
```

## Returna agent

`POST /api/v1/evaluate` on port 8081 does not set `spring.web.error.include-message`. A request missing `returnId` or `version` is `400` and the JSON has `timestamp`, `status`, `error`, and `path`. The exception text `returnId and version are required` is not included. A request without `X-Returna-Token`, or with a different token, is `401` with an empty body and is not scored. A request that has the token and is missing `returnId` or `version` is `400`. The agent does not replace that `400` with an employee `401`.
