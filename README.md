# PosSim

PosSim is a small retail POS backend used by the Returna project. It records sales and verified returns, then refunds them through a replaceable tender-authorization route. The local route is enough to run the POS before the Returna Agent is installed.

## Run

Java 21 and the Maven wrapper are required.

```bash
export JAVA_HOME="/Library/Java/JavaVirtualMachines/temurin-21.jdk/Contents/Home"
export PATH="$JAVA_HOME/bin:$PATH"
./mvnw spring-boot:run
```

The `dev` profile is active by default. The database is in-memory H2, so sample data is loaded on startup and disappears when the process stops. Seeding checks natural keys and does not insert a second copy of the same employee, product, customer, or receipt while that database is alive.

Tests:

```bash
./mvnw test
```

## Development accounts

These accounts exist only in the `dev` profile.

| Username | Password | Role |
| --- | --- | --- |
| cashier | dev-password | CASHIER |
| manager | dev-password | MANAGER |

## Calling the API

`GET /api/v1/transactions` and `GET /api/v1/transactions/{id}` are public. Other requests require a logged-in employee.

CSRF is enabled. A `GET` sets the `XSRF-TOKEN` cookie. Send that value back as the `X-XSRF-TOKEN` header on `POST`, `PUT`, `PATCH`, and `DELETE`, along with the session cookie.

```bash
curl -c /tmp/possim.cookies http://localhost:8080/api/v1/transactions/1
TOKEN=$(awk '$6 == "XSRF-TOKEN" { print $7 }' /tmp/possim.cookies)
curl -b /tmp/possim.cookies -c /tmp/possim.cookies \
  -H "X-XSRF-TOKEN: $TOKEN" \
  -H "Content-Type: application/json" \
  -d '{"username":"cashier","password":"dev-password"}' \
  http://localhost:8080/api/v1/auth/login
```

Read `XSRF-TOKEN` from the cookie jar again after login, because the session id changes. Then create the return, add an item, choose a tender, and complete it. The request and response shapes are in `docs/api.md`.

Sample completed receipts are `100001`, `100002`, and `100003` at store `001`, register `02`, on `2026-10-27`.

## Tender authorization

`possim.tender.authorization-route` selects the route. The shipped value is `local`.

`LocalTenderAuthorizationRoute` approves a return after the POS has validated the items, quantity, and tender. `TenderService` depends on `TenderAuthorizationRoute`, not on a Returna client. A later `ReturnaTenderAuthorizationRoute` with `name()` equal to `returna` can call the Returna Agent and return `APPROVE`, `MANAGER_REVIEW`, or `DENY`. Setting the property to `returna` switches the route without a frontend change.

`APPROVE` stores the return as `COMPLETED`. `DENY` stores `DENIED` and does not consume the purchased quantity. `MANAGER_REVIEW` stores `PENDING_MANAGER`. Manager decisions and the Returna Agent are not part of this iteration.
