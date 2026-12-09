# POS API

Base URL: `http://localhost:8080/api/v1`

The POS API covers employee sessions, completed-sale lookup, the return workflow, manager review, scope restrictions, and authorization recovery. The client sequence, including holds, grants, cycles, and machine-readable errors, is the [frontend integration contract](frontend-integration.md). Refund scoring is not part of this API. It runs in the [Returna agent](../architecture.md#returna-agent) when `possim.tender.authorization-route=returna`.

## Conventions

Requests and responses use JSON. Send `Content-Type: application/json` on requests that have a body.

| Topic | Rule |
| --- | --- |
| Authentication | Session cookie or HTTP Basic. See [Authentication](authentication.md). |
| CSRF | `POST`, `PUT`, `PATCH`, and `DELETE` require the `X-XSRF-TOKEN` header. |
| Identifiers | JSON numbers. The server assigns them. |
| Dates | `businessDate` is `yyyy-MM-dd`. Timestamps are ISO-8601 instants. |
| Currency | `possim.currency`, default `CAD`, on every return as `currency`. |
| Sale amounts | Sale-line `quantity` and `actualUnitPrice` are stored as `decimal(19,4)` and serialized at that scale (`1.0000`, `299.9900`). |
| Return amounts | `refundTotal`, return-item `actualUnitPrice`, `lineRefundAmount`, and tender `amount` are half-up to two decimal places. Return `quantity` uses the same `decimal(19,4)` column; a later read serializes it at scale 4 (`0.5000`). |
| Client prices | The client does not send a unit price or a refund total. `actualUnitPrice`, `refundTotal`, and tender `amount` on input are rejected with `400`. |

`actualUnitPrice` on a return item is the unit price paid on the original sale line. It is not the product's current price.

Enum values are case-sensitive. `reasonCode`, `condition`, and manager `decision` are trimmed before they are matched. `tenderType` is deserialized as an enum and is not trimmed.

## Calling the API

Every route except `POST /api/v1/auth/login` and `GET /api/v1/auth/csrf` requires an authenticated employee. Unsafe methods also require CSRF. An anonymous call does not receive the application error body; see [Errors](errors.md).

```bash
POS=http://localhost:8080/api/v1
COOKIES=$(mktemp)
curl -fsS -c "$COOKIES" -o /dev/null "$POS/auth/csrf"
TOKEN=$(awk '$6 == "XSRF-TOKEN" { print $7 }' "$COOKIES")
curl -fsS -b "$COOKIES" -c "$COOKIES" \
  -H "Content-Type: application/json" \
  -H "X-XSRF-TOKEN: $TOKEN" \
  -d '{"username":"cashier","password":"dev-password"}' \
  "$POS/auth/login"
```

Use the `JSESSIONID` from the login response on later calls. Read `XSRF-TOKEN` from the cookie jar again after any response that sets it.

## Implemented routes

| Method | Path | Access | Description |
| --- | --- | --- | --- |
| `GET` | `/api/v1/auth/csrf` | Public | [Set the CSRF cookie](authentication.md#get-apiv1authcsrf) |
| `POST` | `/api/v1/auth/login` | Public, CSRF | [Open a session](authentication.md#post-apiv1authlogin) |
| `GET` | `/api/v1/auth/me` | Employee | [Current employee](authentication.md#get-apiv1authme) |
| `POST` | `/api/v1/auth/logout` | Employee, CSRF | [End the session](authentication.md#post-apiv1authlogout) |
| `GET` | `/api/v1/transactions` | Employee | [Search completed sales by receipt](transactions.md#get-apiv1transactions) |
| `GET` | `/api/v1/transactions/{id}` | Employee | [Get one completed sale](transactions.md#get-apiv1transactionsid) |
| `POST` | `/api/v1/returns` | Employee, CSRF | [Open a return](returns.md#post-apiv1returns) |
| `GET` | `/api/v1/returns/{returnId}` | Employee | [Get a return](returns.md#get-apiv1returnsreturnid) |
| `POST` | `/api/v1/returns/{returnId}/items` | Employee, CSRF | [Add a return item](returns.md#post-apiv1returnsreturniditems) |
| `GET` | `/api/v1/returns/{returnId}/items` | Employee | [List return items](returns.md#get-apiv1returnsreturniditems) |
| `PATCH` | `/api/v1/returns/{returnId}/items/{returnItemId}` | Employee, CSRF | [Update a return item](returns.md#patch-apiv1returnsreturniditemsreturnitemid) |
| `DELETE` | `/api/v1/returns/{returnId}/items/{returnItemId}` | Employee, CSRF | [Remove a return item](returns.md#delete-apiv1returnsreturniditemsreturnitemid) |
| `PUT` | `/api/v1/returns/{returnId}/tender` | Employee, CSRF | [Select a refund tender](returns.md#put-apiv1returnsreturnidtender) |
| `POST` | `/api/v1/returns/{returnId}/complete` | Employee, CSRF | [Authorize the return](returns.md#post-apiv1returnsreturnidcomplete) |
| `GET` | `/api/v1/returns?status=PENDING_MANAGER` | `MANAGER` | [List held returns](manager-review.md#get-apiv1returns) |
| `POST` | `/api/v1/returns/{returnId}/manager-decisions` | `MANAGER`, CSRF | [Resolve a held return](manager-review.md#post-apiv1returnsreturnidmanager-decisions) |
| `POST` | `/api/v1/returns/{returnId}/authorization-recovery` | `MANAGER`, CSRF | [Recover an abandoned authorization](../restrictions.md#abandoned-authorization) |
| `GET` | `/api/v1/restrictions` | `MANAGER` | [Read one scope](../restrictions.md#api) |
| `GET` | `/api/v1/restrictions/{restrictionId}` | `MANAGER` | [Read one restriction](../restrictions.md#api) |
| `POST` | `/api/v1/restrictions/{restrictionId}/decisions` | `MANAGER`, CSRF | [Authorize or maintain a scope](../restrictions.md#authorization-endpoint) |
| `POST` | `/api/v1/pos-events` | Employee, CSRF | [Store a batch of POS events](pos-events.md) |
| `GET` | `/api/v1/pos-events/{eventId}` | `MANAGER` | [Read one stored POS event](pos-events.md) |
| `GET` | `/api/v1/pos-events` | `MANAGER` | [List stored POS events](pos-events.md) |

Employee means any authenticated `CASHIER` or `MANAGER`.

## Unimplemented routes

These handlers exist and respond with an empty `501` after authentication succeeds. Unsafe methods still require a valid CSRF token; otherwise the caller gets [the usual auth failure](errors.md) and never reaches `501`.

| Method | Path | Access |
| --- | --- | --- |
| `GET` | `/api/v1/health` | Employee |
| `GET` | `/api/v1/customers` | Employee |
| `GET` | `/api/v1/customers/{customerId}` | Employee |
| `POST` | `/api/v1/customers` | Employee, CSRF |
| `PATCH` | `/api/v1/customers/{customerId}` | Employee, CSRF |
| `GET` | `/api/v1/customers/{customerId}/activity` | Employee |
| `GET` | `/api/v1/customers/{customerId}/transactions` | Employee |
| `GET` | `/api/v1/customers/{customerId}/purchases` | Employee |
| `PATCH` | `/api/v1/returns/{returnId}` | Employee, CSRF |
| `POST` | `/api/v1/returns/{returnId}/cancel` | Employee, CSRF |
| `POST` | `/api/v1/returns/evaluate` | Employee, CSRF |
| `GET` | `/api/v1/returns/{returnId}/items/{returnItemId}/price-limits` | Employee |

`GET /api/v1/customers` accepts an optional `query` parameter. `GET /api/v1/customers/{customerId}/purchases` accepts an optional `sku` parameter. Neither is read. `{customerId}` is a string. No request body is read.

The authorization route is [configuration](../configuration.md), not a request field.

## Frontend events

[Frontend events](frontend-events.md) is the catalog of cashier events and the Xstore comparison for those events. [Frontend event tables](frontend-event-schema.md) is the column layout for those events. [POS events](pos-events.md) is the ingestion API. A stored event is client-reported evidence. It does not settle a refund, change a price, or grant an approval.

## Connection

The supported browser connection is same-origin with the API at `http://localhost:8080`. Session cookies and the readable `XSRF-TOKEN` cookie then work without CORS. A separate development server is allowed only when `possim.cors.allowed-origins` lists its exact origin. The sequence is in [Authentication](authentication.md) and [Frontend integration](frontend-integration.md#connection).

## Routes that are not registered

`GET /api/v1/transactions/{id}/items` and `GET /api/v1/transactions/{id}/items/{lineId}` have no handler. Purchased lines are included on the [sale](transactions.md#sale-object). An authenticated request for an unknown path returns `404` with message `No static resource ...`. An anonymous request returns an empty `401`.
