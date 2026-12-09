# Errors

Branch on the HTTP status. Application messages are English text for display and logs. They are not stable error codes, except where a message is the only way to tell two `409` results apart.

## Anonymous callers

`GET /api/v1/transactions` and `GET /api/v1/transactions/{id}` are permitted without a session. Every other route requires an authenticated employee.

Application errors are rendered by a forward to `/error`. That path is not public. An anonymous caller therefore does not receive the application status or the JSON body. The authentication entry point answers instead:

- Status `401`
- Empty body
- `WWW-Authenticate: Basic realm="Realm"`

This covers invalid login, a missing CSRF token on an anonymous unsafe request, a failed public sale lookup, and an unknown path. The statuses in the endpoint pages (`400`, `404`, `409`) are what an authenticated caller receives.

A successful public sale lookup is `200` for an anonymous caller. Only the failure path is replaced.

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
| `404` | Sale or return id is unknown, or the path has no handler (`No static resource ...`). |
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

## Optimistic locking

Returns use a numeric `@Version`. A conflicting update is `409` with a one-field body, not the envelope above:

```json
{ "message": "The return was updated by another request. Load it again and retry." }
```

## Returna agent

`POST /api/v1/evaluate` on port 8081 does not set `spring.web.error.include-message`. A request missing `returnId` or `version` is `400` and the JSON has `timestamp`, `status`, `error`, and `path`. The exception text `returnId and version are required` is not included. The agent has no authentication filter, so this `400` is not replaced by `401`.
