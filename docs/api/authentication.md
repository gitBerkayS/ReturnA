# Authentication

The POS authenticates employees with a servlet session or with HTTP Basic. Authorization is separate: most routes allow any authenticated employee, and the two manager routes require role `MANAGER`.

Passwords are checked against the BCrypt hash on the employee record. The signed-in employee is the employee stored on a new return. The login request has no employee id field.

Roles in responses are `CASHIER` and `MANAGER`.

## Session

| Cookie | Role |
| --- | --- |
| `JSESSIONID` | Session id. `HttpOnly`. Path `/`. |
| `XSRF-TOKEN` | CSRF token. Not `HttpOnly`, so a browser script can read it. Path `/`. |

Send `JSESSIONID` on later requests. A response may set a new `XSRF-TOKEN`; keep the latest value.

`POST /api/v1/auth/login` calls `changeSessionId()` when a session already exists. Replace the stored session cookie with the `Set-Cookie` from the login response.

## CSRF

Cookie CSRF is enabled for the API. The repository uses the cookie value as the token (the request attribute name is cleared, so the header is not XOR-masked).

On `POST`, `PUT`, `PATCH`, and `DELETE`, send header `X-XSRF-TOKEN` equal to the current `XSRF-TOKEN` cookie, and send that cookie. `GET` does not require the header. `GET /api/v1/auth/csrf` is public, returns `204`, and sets `XSRF-TOKEN` when the cookie is absent. An anonymous `401` does not leave the cookie in place. Sale lookup requires an employee and is not the bootstrap.

CSRF is ignored for `/h2-console/**` only.

An unsafe call that fails the CSRF check after the employee is authenticated returns `403` with message `Forbidden`. The same call from an anonymous client returns an empty `401`, because the CSRF check runs before HTTP Basic authentication is applied. See [Errors](errors.md).

## HTTP Basic

`Authorization: Basic` is accepted for the same employee records. `GET /api/v1/auth/me` with valid Basic credentials returns the employee and does not require CSRF. Unsafe methods still require the CSRF cookie and header. Basic credentials without that header do not establish the user before the CSRF check, so the response is an empty `401`.

A `401` from the authentication entry point includes `WWW-Authenticate: Basic realm="Realm"`.

## `POST /api/v1/auth/login`

Authenticates the employee and stores the security context in the session.

Access: public. CSRF required.

### Request

| Field | Type | Required | Rule |
| --- | --- | --- | --- |
| `username` | string | yes | Non-blank. |
| `password` | string | yes | Non-blank. |

```json
{ "username": "cashier", "password": "dev-password" }
```

### Success

`200` with the employee.

```json
{ "employeeId": 1, "username": "cashier", "role": "CASHIER" }
```

`employeeId` is a database id. With only the dev seed loaded, `cashier` is `1` and `manager` is `2`.

### Errors

| Status | When | Body |
| --- | --- | --- |
| `401` | Anonymous caller, invalid username or password, or missing CSRF | Empty. `WWW-Authenticate: Basic realm="Realm"`. |
| `401` | Caller already has an authenticated session, and the username or password is wrong | [Error JSON](errors.md#application-errors). Message: `Invalid username or password`. |
| `400` | Caller already has an authenticated session, and username or password is missing or blank | Message: `Username and password are required`. |
| `400` | Anonymous caller, username or password missing or blank | Empty `401`. See [Errors](errors.md). |

## `GET /api/v1/auth/csrf`

Sets `XSRF-TOKEN` when the cookie is absent. Success: `204` with an empty body.

Access: public. CSRF not required. No employee is returned.

## `GET /api/v1/auth/me`

Returns the authenticated employee in the same shape as login.

Access: employee session or HTTP Basic. CSRF not required.

`401` when no employee is authenticated. An anonymous call has an empty body.

## `POST /api/v1/auth/logout`

Invalidates the session.

Access: employee. CSRF required. Success: `204` with an empty body.

A later call with the old session cookie is unauthenticated.
