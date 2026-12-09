# Frontend integration contract

Base URL: `http://localhost:8080/api/v1`

## Connection

Host the POS on the same origin as this API, `http://localhost:8080`. The session cookie is sent automatically and page script can read `XSRF-TOKEN`. Do not turn CSRF off.

`GET /api/v1/auth/csrf` returns `204`, sets `XSRF-TOKEN`, and repeats the token in the `X-XSRF-TOKEN` response header. `POST /api/v1/auth/login` with `Content-Type: application/json`, the cookie, and header `X-XSRF-TOKEN` returns the employee and a new `JSESSIONID`. Send that session cookie on later calls. Send the current `X-XSRF-TOKEN` value on `POST`, `PUT`, `PATCH`, and `DELETE`. `POST /api/v1/auth/logout` invalidates the session. Manager routes still require role `MANAGER` after login. A cashier login does not become a manager because an event names one.

There is no open CORS policy. A separate development server works only when the process is started with `possim.cors.allowed-origins` set to that server's exact origin, for example `http://localhost:5173`. The browser must use credentialed requests. It reads the CSRF token from the `X-XSRF-TOKEN` response header, because it cannot read the API host's cookie. Any other origin is refused. A wildcard origin is rejected at startup.

POS event batches are [`POST /api/v1/pos-events`](pos-events.md). They record what the register reported. They do not open, price, tender, or settle a return.

This is the sequence a client follows, and the bodies it branches on. Field tables for each route stay in the linked pages. Shipped defaults are behaviour `shadow` and restrictions `off`. With those defaults the client does not receive `SCOPE_RESTRICTED`, and a behavioural score does not hold the return. Stop-loss holds still happen when a ceiling is crossed. The [demo profile](../configuration.md#demonstration-profile) turns both enforcement switches on against an isolated file database.

Session, CSRF, and login are in [Authentication](authentication.md).

## What a successful call is

`complete` and a manager decision return HTTP `200` for a settled refund, a denial, and a hold. Settlement is `status` `COMPLETED`. A hold is `status` `PENDING_MANAGER`. A denial is `status` `DENIED`. Do not treat HTTP `200` as money moved.

`POST /api/v1/returns` is `201` with `status` `IN_PROGRESS`. That return is not a refund.

## Cashier sequence

### Receipt return

1. `GET /api/v1/auth/csrf`, then `POST /api/v1/auth/login`. Keep the session cookie and send `X-XSRF-TOKEN` on every unsafe method.
2. `GET /api/v1/transactions?receiptNumber=...` (sale includes `customerId` when the sale had a purchaser). Load remaining qty from `GET /api/v1/customers/{customerId}/purchases` for that purchaser before offering lines. The returning customer may differ; do not use the returning customer's purchases for sale-line remainder. Open `POST /api/v1/returns` with `originalTransactionId`. The client does not send a price or a total. To name who is bringing the item back, `PATCH /api/v1/returns/{returnId}` with `returningCustomerId` while the return is still editable and has no reserved exposure.
3. Add, update, or remove items while `status` is `IN_PROGRESS` or `READY_FOR_TENDER`. The first item moves the return to `READY_FOR_TENDER`. Removing the last item moves it back to `IN_PROGRESS` and deletes the tender.
4. `PUT /api/v1/returns/{returnId}/tender` with `tenderType` `CASH`, `ORIGINAL_CARD`, or `STORE_CREDIT`. Do not send `amount`.
5. `POST /api/v1/returns/{returnId}/complete` with an empty body.
6. Branch on the [result](#reading-complete).

### Blind return

1. Authenticate as above.
2. `GET /api/v1/customers?query=...` and select an existing `customerId`. Customer create stays `501`.
3. Open `POST /api/v1/returns` with `returnBasis` `BLIND`, that `customerId`, and the workstation `storeId` and `registerId`. Do not send `originalTransactionId`.
4. Add items by product `sku`. The response carries `priceSource` `CATALOGUE_REFERENCE` and the server unit price. Do not send a price or a total. Do not send `originalSaleLineId`.
5. `PUT /api/v1/returns/{returnId}/tender` with `tenderType` `STORE_CREDIT` only.
6. `POST /api/v1/returns/{returnId}/complete`. Expect `PENDING_MANAGER` with `decision.governingReason` `BLIND_RETURN_REVIEW` when the route does not deny.
7. A different manager settles with `POST /api/v1/returns/{returnId}/manager-decisions`.

A `proof_type_selected` or `blind_return` POS event can be stored beside that workflow. It does not open the return, price a line, select a tender, or settle.

A return the client reads during `complete` can be `PENDING_AUTHORIZATION`. That status means the route has not been applied yet, or a later apply left it there. Call `complete` again. It is not a hold and it is not a settlement.

## Reading `complete`

| Result | What the client does |
| --- | --- |
| `200`, `status` `COMPLETED` | Refund settled. `decision.outcome` is `APPROVE` when a decision row was stored. |
| `200`, `status` `DENIED` | Not paid. The reservation is released. A route `DENY` stays a denial. |
| `200`, `status` `PENDING_MANAGER` | Hold. The reservation stays `RESERVED`. Show it as waiting for a manager. Read `decision` and `enforcement`. |
| `409` [`SCOPE_RESTRICTED`](#scope-restricted) | The operation did not run. Do not retry it until a manager changes that scope. |
| `409` [`STOP_LOSS`](errors.md#stop-loss) | This return is already held for exposure. The body includes `code` and `enforcement`. Open the manager queue. Do not call `complete` again. |
| `409`, Spring envelope, message `Return is waiting for manager review` | Already held, and the hold is not the stop-loss envelope. Same queue. No `code`. |
| `409`, body is only `message` | Optimistic lock. Load the return and retry the edit. |
| `500` with a [code](#operational-failures) | The return is still `PENDING_AUTHORIZATION` and the reservation stays `RESERVED`. `complete` can be retried. A manager can [recover](#abandoned-authorization) it instead. |

`decision` is the backend settlement outcome. `assessment` is the authorization route's own score. The `local` route leaves `assessment` null. A later manager decision does not change `assessment.decision`. `enforcement` is present when a ceiling stopped automatic settlement, and null when the hold is only behavioural or only the route. `decision.reviewPriority` is `HIGH` or `STANDARD` on a hold, and null otherwise.

Reason codes on `decision.reasonCodes` include `ROUTE_APPROVE`, `ROUTE_MANAGER_REVIEW`, `ROUTE_DENY`, `STOP_LOSS`, `EXPOSURE_WITHIN_LIMIT`, `BEHAVIOUR_NORMAL`, `BEHAVIOUR_ELEVATED`, `BEHAVIOUR_MANAGER_APPROVAL_RECOMMENDED`, `BEHAVIOUR_HIGH_PRIORITY_REVIEW`, `BEHAVIOUR_SHADOW`, `SCOPE_RESTRICTED`, `AUTHORIZATION_WITHIN_GRANT`, and `BLIND_RETURN_REVIEW`. `governingReason` is the one that set `outcome`. The others stay in the list. A blind return that is not route-denied always includes `BLIND_RETURN_REVIEW`, and a grant does not waive it.

In shadow mode `behaviourApplied` is false, the score fields are null, and `reasonCodes` contains `BEHAVIOUR_SHADOW`. The score is stored after settlement and is not on this object. In enforce mode, `MANAGER_APPROVAL_RECOMMENDED` and `HIGH_PRIORITY_REVIEW` hold the current return. `NORMAL` and `ELEVATED` do not.

## Manager holds

A hold is one return. It is not a restriction on the customer or the employee.

`GET /api/v1/returns?status=PENDING_MANAGER` lists holds for a `MANAGER`, sorted by `returnId`. Any other status filter is `400`.

`POST /api/v1/returns/{returnId}/manager-decisions` with `{ "decision": "APPROVE", "note": "..." }` or `DENY`. `note` is optional. Trimmed empty is stored as null. Longer than 1000 characters after trim is `400`.

| Decision | Effect |
| --- | --- |
| `APPROVE` | Settles this return only when items, tender, total, and quantity still pass, and every applicable scope is clear or covered by a live grant. Sets `COMPLETED`. Does not clear a restriction and does not raise a ceiling. |
| `DENY` | Sets `DENIED` and releases this return's reservation. Does not clear a restriction. Does not recheck quantity. |

The manager who opened the return cannot `APPROVE` it (`409`, `A manager cannot approve a return they opened`). That manager can `DENY` it. A second decision is `409`. Approving the hold is not [authorizing the scope](#authorization-grants). If a scope blocks the approval, the response is `409` `SCOPE_RESTRICTED`, the return stays `PENDING_MANAGER`, and the reservation stays `RESERVED`.

Messages for the other conflicts are in [Manager review](manager-review.md).

## Persistent restrictions

A restriction is one row for one customer or one employee. It survives a restart on a file database. A lower later score does not clear it. Login does not clear it. A missing customer does not restrict the employee.

While enforcement is off, none of these calls return `SCOPE_RESTRICTED`.

While enforcement is on, these calls return `409` when a relevant customer or employee is blocked: create, add, update, or remove an item, select a tender, associate or clear the returning customer, `complete` of a `READY_FOR_TENDER` return, a later `complete` of a `PENDING_MANAGER` return, and manager `APPROVE`. The customers checked are the purchaser copied onto the return, the returning customer when one is set, the sale's customer, and, on association, the proposed customer. Employees are the opener and the signed-in employee. The first hit is reported. Customers come before employees, and each group is ordered by ascending id. Reads, login, manager `DENY`, and the `501` stubs are not blocked. Clearing or replacing the returning customer does not skip a block on the customer who is already associated.

A live grant that still has remaining amount allows edits. Edits do not consume the grant. Settlement consumes each distinct applicable grant by the full refund total: the purchaser, the returning customer, and the employees involved. One person is consumed once. A hold or a denial does not consume.

### `SCOPE_RESTRICTED`

```json
{
  "status": 409,
  "code": "SCOPE_RESTRICTED",
  "message": "Manager approval is required before this operation can continue",
  "managerApprovalRequired": true,
  "retryable": false,
  "scope": "CUSTOMER",
  "state": "ACTIVE",
  "restrictionId": 9
}
```

`scope` is `CUSTOMER` or `EMPLOYEE`. `state` is `ACTIVE`, or `AUTHORIZED` when a grant exists but is expired, exhausted, or smaller than the refund. `restrictionId` is present for a manager and omitted for a cashier. Scores and exposure amounts are not in this body. `retryable` is false.

`complete` that is allowed to start and is then held is still HTTP `200` with `PENDING_MANAGER`. That includes a restriction created by the decision. The `409` above is the refusal that happens before the operation runs.

## Reading a scope

`GET /api/v1/restrictions?scope=CUSTOMER&subjectId=4` and `GET /api/v1/restrictions/{restrictionId}` require `MANAGER`. A cashier receives `403`. A missing or unknown scope is `400`.

No row:

```json
{
  "restricted": false,
  "scope": "CUSTOMER",
  "subjectId": 4,
  "managerApprovalRequired": false,
  "retryable": true,
  "canProceed": true
}
```

A row adds `restrictionId`, `state`, `reason`, `policyVersion`, `createdAt`, `cycle`, and `actionSequence`. `restricted` and `managerApprovalRequired` are true when the scope currently blocks. `canProceed` is true when there is no row, or when the grant is unexpired and still has some remaining amount. It does not mean a particular refund will settle. A refund larger than `remainingAmount` is still `SCOPE_RESTRICTED`.

`reason` is the current cycle: `BEHAVIOUR_MANAGER_THRESHOLD`, `BEHAVIOUR_HIGH_PRIORITY`, `STOP_LOSS`, or `BEHAVIOUR_AND_STOP_LOSS`. A live grant also returns `decision`, `authorizedAmount`, `remainingAmount`, `authorizedAt`, `expiresAt`, `authorizedBy`, and `justification`.

## Restriction cycles

`cycle` starts at 1. While the cycle is `ACTIVE`, a later qualification does not open a second row and does not advance the cycle. After the cycle is `AUTHORIZED`, a new reason the grant does not cover sets the same row back to `ACTIVE`, increments `cycle`, and clears the grant fields. The first-cycle evidence stays on the row. The client must read `cycle` again after that.

`actionSequence` starts at 0. A grant, a maintain, and each settlement that consumes the grant increment it by one. Reactivation changes `cycle` and clears the grant. It does not by itself increment `actionSequence`. Send the `actionSequence` from the latest read. After any `409` that says the cycle or the sequence is stale, read the scope again and send the new values.

## Authorization grants

`POST /api/v1/restrictions/{restrictionId}/decisions` requires `MANAGER` and CSRF. The signed-in manager is the authorizer. An employee id in the body is ignored. A manager cannot authorize their own employee restriction. A customer id that equals the manager's id is not that case.

```json
{
  "decision": "AUTHORIZE",
  "scope": "CUSTOMER",
  "subjectId": 4,
  "cycle": 1,
  "actionSequence": 0,
  "justification": "Known customer, one more refund",
  "authorizedAmount": 150.00
}
```

`AUTHORIZE` requires `authorizedAmount`, greater than zero and at most `possim.restriction.authorization-max-amount` (default `2000.00`). That cap is not added to either exposure ceiling. The server sets `authorizedAt` and `expiresAt` from `possim.restriction.authorization-ttl` (default 30 minutes). `MAINTAIN` rejects an amount, sets the state back to `ACTIVE`, and clears the grant fields. History is kept.

Justification is required, at most 1000 characters after trim. A value that trims to empty is `400` with `A justification is required`. A value that does not fit the stored event after JSON escaping is `400` with `Justification is too long to record`. The row is unchanged.

The decision locks that subject only. It does not settle a held return. After a successful grant, the cashier or a manager still has to `complete` or `APPROVE` the return. Settlement consumes the grant when the route is `APPROVE` and the grant covers the restriction reason and the refund total.

A grant covers:

| Grant reason | Covers |
| --- | --- |
| the same reason | itself |
| `BEHAVIOUR_AND_STOP_LOSS` | `STOP_LOSS`, `BEHAVIOUR_MANAGER_THRESHOLD`, `BEHAVIOUR_HIGH_PRIORITY` |
| `BEHAVIOUR_HIGH_PRIORITY` | `BEHAVIOUR_MANAGER_THRESHOLD` |

Stop-loss does not cover behaviour. A manager-line grant does not cover high priority or a combined reason. A grant does not cover a route `DENY`, a route `MANAGER_REVIEW`, another subject's row, or a transaction-level step-up that qualified no subject.

One live grant does not take a second amount. The same request that created the current grant can be retried and returns the current row. It does not add capacity. Any other decision while the grant is still usable is `409` with `This restriction cycle already has an authorization`. After the grant expires or the remaining amount is zero, a request that names the current `actionSequence` replaces the remaining amount on the same cycle. It does not add to the old amount. The request that created the exhausted grant does not create another one.

Conflict and validation bodies use `status`, `error`, `message`, and `path`. Messages include `Authorization decision is required`, `Authorization decision must be AUTHORIZE or MAINTAIN`, `Restriction scope, subject, and cycle are required`, `Restriction scope must be CUSTOMER or EMPLOYEE`, `The restriction action sequence is required`, `The restriction cycle is no longer current`, `The restriction has changed since this decision was read`, `The restriction does not match the requested scope`, `A manager cannot authorize their own employee restriction`, `Authorized amount is required`, `Authorized amount must be greater than zero`, `Authorized amount exceeds the per-cycle limit`, and `MAINTAIN does not grant an amount`. An unknown restriction is `404`.

## Abandoned authorization

`POST /api/v1/returns/{returnId}/authorization-recovery` requires `MANAGER` and CSRF. It applies only to `PENDING_AUTHORIZATION`.

```json
{ "justification": "The route did not return" }
```

The same 1000-character justification rule applies. A value that does not fit the activity evidence after JSON escaping is `400` with `Justification is too long to record`, and the reservation stays reserved.

Success is `200` and the return, now `CANCELLED`, with the reservation `RELEASED`. A second call on that cancelled return returns the same return and does not append another event.

| Status | Message |
| --- | --- |
| `409` | `A settled refund cannot be recovered` |
| `409` | `A denied return cannot be recovered` |
| `409` | `A held return is resolved by a manager decision` |
| `409` | `Return is not waiting on authorization` |

Recovery does not clear a restriction, does not settle a refund, and does not resolve `PENDING_MANAGER`. `POST /api/v1/returns/{returnId}/cancel` is still `501`. Use a manager `DENY` for a hold.

`status` `APPROVED` is on the enum and no route assigns it. `CANCELLED` is assigned only by this recovery.

## Operational failures

HTTP `500`. The body is the application envelope plus `code`. The message is fixed. The underlying exception text is not included.

| `code` | Message |
| --- | --- |
| `ROUTE_FAILED` | `Tender authorization is unavailable` |
| `BEHAVIOUR_EVALUATION_FAILED` | `Behavioural evaluation is unavailable` |
| `FINANCIAL_EVALUATION_FAILED` | `Financial evaluation is unavailable` |
| `DECISION_PERSISTENCE_FAILED` | `The refund decision could not be stored` |
| `RESTRICTION_PERSISTENCE_FAILED` | `The operational restriction could not be stored` |

An agent timeout, a `401` from the agent, or a return id or version the POS cannot correlate is not this table. Those hold the return with `200` and `PENDING_MANAGER`. See [Architecture](../architecture.md#agent-failure).

## Other statuses

Anonymous callers receive an empty `401`. Authenticated `400`, `403`, `404`, and `409` envelopes are in [Errors](errors.md). A `501` stub has an empty body. Authentication and CSRF are enforced before the stub.

Sale lookup requires an employee. The sale payload has receipt, store, register, lines, and the price paid. It does not include the customer, the employee, or the tender.

## Customer lookup

Customer lookup is a separate read. It does not create a customer, reserve quantity, or authorize a refund. Opening a return still uses the sale id, and the refund engine still checks the remaining quantity. To name who is bringing the item back, search, then `PATCH /api/v1/returns/{returnId}` with `{ "returningCustomerId": <customerId> }` or `null` to clear it. That call is specified in [Returns](returns.md#patch-apiv1returnsreturnid). It requires the employee session and a CSRF token. It is allowed only while the return is `IN_PROGRESS` or `READY_FOR_TENDER` and has no `RESERVED` exposure row. The response includes `originalPurchaserId` and `returningCustomerId`. The purchase stays on the original purchaser. Column tables and the attribution rules are in [Customers](customers.md).

Any authenticated employee may call these reads. A cashier and a manager receive the same fields. An anonymous caller receives an empty `401`. `POST /api/v1/customers` and `PATCH /api/v1/customers/{customerId}` stay empty `501` responses after authentication and CSRF. Fraud scores, manager notes, restriction state, and activity evidence are not in any of these bodies.

| Method and path | What the client receives |
| --- | --- |
| `GET /api/v1/customers` | A page of `customerId`, `name`, `email`, and `phone`. |
| `GET /api/v1/customers/{customerId}` | That same customer object. |
| `GET /api/v1/customers/{customerId}/purchases` | Completed sale lines and the quantities below. |
| `GET /api/v1/customers/{customerId}/transactions` | Sales and returns for that customer, including unfinished ones. |
| `GET /api/v1/customers/{customerId}/activity` | Server activity and client events linked to that customer's sales or returns. |

Search requires `query`. Trim it. A missing or blank query is `400` with message `query is required` and does not list every customer. A query longer than 255 characters is `400` with message `query is too long`. A match is a case-insensitive substring of `name` or `email`, a case-sensitive substring of `phone`, or an exact id when the whole query is a positive integer. `%` and `_` are literal. Nobody matching is `200` and an empty page. The query is not stored in an activity row, a POS event, or an application log, and the response does not echo it.

Search, purchases, transactions, and activity share one page. `page` defaults to `0`. `size` defaults to `20` and cannot exceed `50`. The body is `items`, `page`, `size`, and `total`. `total` is the matching count, not the length of `items`. A negative `page` is `400` with message `page must be zero or greater`. A `size` outside `1` to `50` is `400` with message `size must be between 1 and 50`.

Purchases accept an optional `sku`. The match is exact and case-sensitive. A blank `sku` returns every completed line. Each line has `transactionId`, `receiptNumber`, `businessDate`, `occurredAt`, `storeId`, `registerId`, `saleStatus`, `lineId`, `sku`, `description`, `quantity`, `actualUnitPrice`, `returnedQuantity`, `reservedQuantity`, `pendingQuantity`, `refundableQuantity`, and `returns`. `returnedQuantity` is quantity on `COMPLETED` returns. `reservedQuantity` is quantity on returns whose exposure row is `RESERVED`. `pendingQuantity` is quantity on returns that are not completed, denied, or cancelled and are not `RESERVED`. `refundableQuantity` is `quantity - returnedQuantity - reservedQuantity`. Pending quantity is shown and is not subtracted. `DENIED` and `CANCELLED` lines are listed and are not subtracted. Reading this page does not reserve quantity.

Transactions list `SALE` and `RETURN` rows whose `customer_id` is that customer. That column is the purchaser copied from the sale. A returning-customer association does not add the return to the other customer's list and does not remove it from the purchaser's list. Each row has `transactionId`, `type`, `status`, `receiptNumber`, `storeId`, `registerId`, `businessDate`, `occurredAt`, `settledAt`, `originalTransactionId`, and `items`. A line has `lineId`, `sku`, `description`, `quantity`, `actualUnitPrice`, and `originalSaleLineId`. The employee, the tender, and a refund total are absent.

Activity combines two sources, newest first. `source` `SERVER` with `authoritative` `true` is a row in `activity_events`. `source` `CLIENT` with `authoritative` `false` is a `pos_event` linked through a sale or return of this customer. A client `customerId` string in a payload is not a link, and the payload is not copied. Client `outcome`, `amount`, and `currency` are null. The other fields are `eventId`, `type`, `occurredAt`, `returnId`, and `saleId`. `total` counts every matching row. The route only pages the newest 200. A page that would pass that window is `400` with message `Activity results are limited to the most recent 200 events`.

An unknown numeric id is `404` with message `Customer {customerId} was not found`. A path that is not a positive integer is `404` with message `Customer was not found`. That message does not copy the path. The body is `status`, `error`, `message`, and `path`. A restricted customer can still be read. A later return for that customer is still refused while enforcement is on.
