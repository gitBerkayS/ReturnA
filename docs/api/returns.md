# Returns

A return is a `RETURN` transaction identified by `returnId`. There are two bases:

| `returnBasis` | How it is opened | Customer | Price |
| --- | --- | --- | --- |
| `RECEIPT` | Linked to one completed `SALE` | Purchaser copied from the sale. A cashier may also set `returningCustomerId`. | Original sale-line `actualUnitPrice` (`priceSource` `ORIGINAL_PURCHASE`) |
| `BLIND` | No original sale. Purchase verification is `UNAVAILABLE`. | An existing customer is required at create. That customer is both `customer` and `returningCustomerId`. | Catalogue `currentPrice` snapshotted onto the line (`priceSource` `CATALOGUE_REFERENCE`) |

Omitting `returnBasis` on create is a receipt return. A client POS event such as `proof_type_selected` or `blind_return` does not open a return.

The client does not set `status`. Item edits are allowed only in `IN_PROGRESS` and `READY_FOR_TENDER`.

## Status

| `status` | Meaning |
| --- | --- |
| `IN_PROGRESS` | Opened, and no items are selected. |
| `READY_FOR_TENDER` | At least one item is selected. A tender may be selected. |
| `PENDING_AUTHORIZATION` | `complete` has committed and is waiting for the authorization route, or a later apply step rejected the decision and left this status in place. |
| `PENDING_MANAGER` | Held for the route, for stop-loss, for enforced behaviour, or for a scope the grant does not cover. The refund is not settled. |
| `DENIED` | The authorization decision or the manager decision was `DENY`. Purchased quantity is not consumed. |
| `COMPLETED` | The refund is settled. This return's quantities count against the sale for every other return. |

`APPROVE` is an authorization decision, not a return status. A manager `APPROVE` and a route `APPROVE` both store `COMPLETED`. The status enum also contains `APPROVED`, which no route assigns. `CANCELLED` is assigned only by [authorization recovery](frontend-integration.md#abandoned-authorization) of a `PENDING_AUTHORIZATION` return. `complete` rejects a return that is already `CANCELLED`.

A selected tender is not a settled refund. `tender` is present after `PUT .../tender` while `status` is still `READY_FOR_TENDER`. The refund is settled only when `status` becomes `COMPLETED`. On `DENIED` and `PENDING_MANAGER` the tender remains the selection made before authorization.

### Transitions

| From | Action | To |
| --- | --- | --- |
| — | `POST /api/v1/returns` | `IN_PROGRESS` |
| `IN_PROGRESS` | Add the first item | `READY_FOR_TENDER` |
| `READY_FOR_TENDER` | Remove the last item | `IN_PROGRESS`, and the tender is deleted |
| `READY_FOR_TENDER` | `PUT .../tender` | `READY_FOR_TENDER` with a selected tender |
| `READY_FOR_TENDER` | `complete`, route returns `APPROVE` | `COMPLETED` |
| `READY_FOR_TENDER` | `complete`, route returns `DENY` | `DENIED` |
| `READY_FOR_TENDER` | `complete`, route returns `MANAGER_REVIEW` | `PENDING_MANAGER` |
| `PENDING_AUTHORIZATION` | `complete` again | One of the three outcomes above |
| `PENDING_MANAGER` | Manager `APPROVE` | `COMPLETED` |
| `PENDING_MANAGER` | Manager `DENY` | `DENIED` |
| `PENDING_AUTHORIZATION` | Manager authorization recovery | `CANCELLED` |

`complete` sets `PENDING_AUTHORIZATION` and commits that status before it calls the route. A client that reads the return during the call can observe `PENDING_AUTHORIZATION`. If the return's version no longer matches when the decision comes back, the response is `409` and the stored status is left as it is, which can remain `PENDING_AUTHORIZATION`. Calling `complete` again is valid from that status.

If the final quantity check fails after the route responds, `status` is set back to `READY_FOR_TENDER` and the response is `409`.

## Refund amount

The server calculates every refund. A submitted `actualUnitPrice` or `refundTotal` on an item, or `amount` on a tender, is `400`:

`Refund amounts are calculated by the server and cannot be submitted by the client`

```text
lineRefundAmount = halfUp(quantity × stored unit price, 2)
refundTotal      = halfUp(sum of lineRefundAmount, 2)
```

On a receipt return the stored unit price is the original sale line's `actualUnitPrice`. On a blind return it is the catalogue `currentPrice` captured when the item was selected. That snapshot stays on the line after the catalogue changes. It is a reference price, not a verified purchase price.

The tender `amount` is set to `refundTotal` when the tender is selected and again when the return is settled. While items change, an existing tender's amount is updated to the new total. If the total is not positive, the tender is removed.

A blind return may only select `STORE_CREDIT`. `CASH` and `ORIGINAL_CARD` are `400`: `A blind return can only be refunded as store credit`.

## Quantity

`quantity` must be greater than zero. Fractional quantities are accepted (`0.5`). There is no integer check.

The remaining returnable quantity of a sale line is:

```text
purchased quantity
  − quantities of that line on this return
  − quantities of that line on other returns whose status is COMPLETED
  − quantities of that line on other returns with an exposure reservation in RESERVED
```

A `RESERVED` exposure row is written when `complete` claims the refund, including `PENDING_AUTHORIZATION` and `PENDING_MANAGER`. `DENIED`, `IN_PROGRESS`, and `READY_FOR_TENDER` do not reduce the remaining quantity unless a `RESERVED` row is still attached. `RELEASED` and `SETTLED` reservations do not add a second deduction: a settled refund is already a `COMPLETED` return. Two open returns can each select the same line before either is reserved. The second settlement fails once the first return is `COMPLETED` or still `RESERVED`.

A sale line can appear once on a given return. Change the quantity with `PATCH`. Adding it again is `409`: `This purchased item is already selected on the return`.

The sale line must belong to the original sale. A missing line is `400`, not `404`: `Sale line {id} was not found`. A line from another sale is `400`: `Sale line {id} is not part of the original sale`.

Quantity above the remaining amount is `400`: `Return quantity exceeds the remaining returnable quantity of {remaining}`. `{remaining}` is the plain decimal without trailing zeros.

`complete` and a manager `APPROVE` run this check again while the original sale and the return are locked. A blind return has no sale lock and no sale-line remainder. It rechecks the stored catalogue snapshot, the blind quantity and line limits, the refund total cap, and that the tender is `STORE_CREDIT`.

## Reason and condition

| Field | Values |
| --- | --- |
| `reasonCode` | `DEFECTIVE`, `CHANGED_MIND`, `WRONG_ITEM`, `DAMAGED` |
| `condition` | `NEW`, `OPENED`, `DAMAGED`, `USED` |

Values are trimmed and then matched exactly. Any other value is `400`.

## Return object

`GET`, `POST /api/v1/returns`, tender selection, `complete`, and a manager decision all return this object. Item routes return a [return item](#return-item), not this object.

| Field | Type | Description |
| --- | --- | --- |
| `returnId` | number | Return transaction id. |
| `originalTransactionId` | number or null | Linked sale id. Null on a blind return. |
| `originalPurchaserId` | number or null | Customer on the original sale. Null on a blind return and when a receipt sale has no customer. Not changed by `PATCH`. |
| `returningCustomerId` | number or null | Cashier-identified returning customer. On a blind return this is the required customer from create. |
| `type` | string | `RETURN`. |
| `status` | string | See [Status](#status). |
| `refundTotal` | number | Calculated total, two decimal places. `0.00` when there are no items. |
| `currency` | string | `possim.currency`. Default `CAD`. |
| `items` | array | [Return items](#return-item). |
| `tender` | object or null | Selected tender, if any. |
| `assessment` | object or null | Stored authorization-route assessment. Null until a route writes one. The `local` route does not write one. A stop-loss hold or a behavioural hold does not change this object. |
| `managerReview` | object or null | Present after a manager decision. See [Manager review](manager-review.md). |
| `enforcement` | object or null | Present when automatic settlement was stopped for financial exposure. Null on an ordinary approval and on a behavioural hold that is inside the exposure ceilings. |
| `decision` | object or null | Unified refund decision recorded when `complete` applies an authorization result. Null before that. See [Decision](#decision). |
| `returnBasis` | string | `RECEIPT` or `BLIND`. |
| `purchaseVerification` | string | `VERIFIED` on a receipt return. `UNAVAILABLE` on a blind return. Unavailable is not a fraud finding. |

### Return item

| Field | Type | Description |
| --- | --- | --- |
| `returnItemId` | number | Id for `PATCH` and `DELETE`. |
| `originalSaleLineId` | number or null | Linked sale line. Null on a blind line. |
| `sku` | string | Product SKU. |
| `description` | string | Product description. |
| `quantity` | number | Selected quantity. Scale 4 after the line is read back from the database. |
| `actualUnitPrice` | number | Unit price used for the refund, half-up to two decimal places. |
| `lineRefundAmount` | number | Line refund, half-up to two decimal places. |
| `reasonCode` | string | Stored reason. |
| `condition` | string | Stored condition. |
| `priceSource` | string or null | `ORIGINAL_PURCHASE` or `CATALOGUE_REFERENCE`. |

### Tender

| Field | Type | Description |
| --- | --- | --- |
| `tenderId` | number | Tender row id. |
| `tenderType` | string | `CASH`, `ORIGINAL_CARD`, or `STORE_CREDIT`. |
| `amount` | number | Current calculated refund. Settlement is `status` `COMPLETED`, not the presence of this object. |

### Assessment

Written when the authorization result includes an assessment. `decision` here is the route decision. It does not change when a manager later approves or denies the return. Read `status` and `managerReview` for that outcome.

| Field | Type | Description |
| --- | --- | --- |
| `score` | number | Integer score. The bundled policy caps it at 100. |
| `level` | string | `LOW`, `MEDIUM`, or `HIGH` for `returna-policy-v1`. Fallback holds use `MEDIUM`. |
| `decision` | string | `APPROVE`, `MANAGER_REVIEW`, or `DENY`. |
| `policyVersion` | string | `returna-policy-v1`, or `unscored` for a fallback hold. |
| `reasons` | array | `{ "code", "points", "detail" }`. |

### Decision

`decision` is the backend settlement outcome. It is separate from `assessment`, which stays the authorization route's own score. The client does not calculate this object.

| Field | Type | Description |
| --- | --- | --- |
| `outcome` | string | `APPROVE`, `MANAGER_REVIEW`, or `DENY`. |
| `governingReason` | string | The reason that determined `outcome`. Other applicable reasons are still listed. |
| `reasonCodes` | array | Every reason that was evaluated, including ones that did not govern. |
| `mode` | string | `SHADOW` or `ENFORCE`, the behavioural mode at decision time. |
| `behaviourApplied` | boolean | `true` when the behavioural recommendation was an input. `false` in shadow mode. |
| `behaviourRecommendation` | string or null | `NORMAL`, `ELEVATED`, `MANAGER_APPROVAL_RECOMMENDED`, or `HIGH_PRIORITY_REVIEW`. Null in shadow mode. |
| `transactionScore` | number or null | Capped transaction score. Null in shadow mode. |
| `customerScore` | number or null | Capped customer score. Null when the sale has no customer, and in shadow mode. |
| `employeeScore` | number or null | Capped employee score. Null in shadow mode. |
| `behaviourPolicyVersion` | string | Behaviour policy configured for this decision. |
| `exposurePolicyVersion` | string | Exposure policy copied from the projection. |
| `authorizationPolicyVersion` | string or null | Route assessment policy, when the route sent one. |
| `route` | string | Authorization route name. |
| `elevatedAt`, `managerAt`, `highPriorityAt` | number | Thresholds copied onto the decision. |
| `managerReviewRequired` | boolean | `true` when `outcome` is `MANAGER_REVIEW`. |
| `reviewPriority` | string or null | `STANDARD` or `HIGH` when a manager must review. Null otherwise. |
| `decidedAt` | string | ISO-8601 instant. |
| `currency` | string | Currency of the exposure snapshot. |
| `amount` | number | Refund amount used in the exposure projection. |
| `exposureExceeded` | boolean | `true` when a customer or employee ceiling was exceeded. |
| `exposureScopes` | array | Customer scope when the sale has a customer, then the employee scope. Same shape as `enforcement.scopes`. |

Reason codes: `ROUTE_APPROVE`, `ROUTE_MANAGER_REVIEW`, `ROUTE_DENY`, `STOP_LOSS`, `EXPOSURE_WITHIN_LIMIT`, `BEHAVIOUR_NORMAL`, `BEHAVIOUR_ELEVATED`, `BEHAVIOUR_MANAGER_APPROVAL_RECOMMENDED`, `BEHAVIOUR_HIGH_PRIORITY_REVIEW`, `BEHAVIOUR_SHADOW`, `SCOPE_RESTRICTED`, `AUTHORIZATION_WITHIN_GRANT`, `BLIND_RETURN_REVIEW`.

`BLIND_RETURN_REVIEW` is a business rule on every blind return that is not route-denied. A scope grant does not waive it. Precedence among holds is route manager review, then stop-loss, then enforced behavioural hold, then blind review.

A route `DENY` stays `DENY`. A behavioural recommendation does not deny a refund. `NORMAL` and `ELEVATED` do not block settlement. `MANAGER_APPROVAL_RECOMMENDED` and `HIGH_PRIORITY_REVIEW` hold the current return when `mode` is `ENFORCE`. `HIGH` sets `reviewPriority` to `HIGH`. Stop-loss also holds, and it does not turn a route denial into a hold. Shadow mode records `BEHAVIOUR_SHADOW` and does not use the score.

`SCOPE_RESTRICTED` is added when persistent restriction enforcement is on and an active customer or employee scope would otherwise let this return settle, or when this decision is about to create that scope and the route would have approved. A denial is not converted. The scope rules are in [Restrictions](../restrictions.md). With enforcement off, none of these routes return `409` `SCOPE_RESTRICTED`.

`POST /api/v1/returns` for seeded sale `1` (the three seed sales occupy ids 1–3 on an empty database):

```json
{
  "returnId": 4,
  "originalTransactionId": 1,
  "type": "RETURN",
  "status": "IN_PROGRESS",
  "refundTotal": 0.00,
  "currency": "CAD",
  "items": [],
  "tender": null,
  "assessment": null,
  "managerReview": null,
  "enforcement": null,
  "decision": null
}
```

After the `returna` route holds a return, `assessment` is populated and `status` is `PENDING_MANAGER`. Scoring rules and the fallback reason codes are in [Architecture](../architecture.md#decisions).

## `POST /api/v1/returns`

Opens an `IN_PROGRESS` return. The authenticated employee is stored on the return. Access: employee. CSRF required. Success: `201` and a [return object](#return-object).

### Receipt return

Omit `returnBasis`, or send `RECEIPT`. Copies the sale's store, register, business date, and purchaser.

| Field | Type | Required | Rule |
| --- | --- | --- | --- |
| `originalTransactionId` | number | yes | Id of a `COMPLETED` `SALE`. |
| `returnBasis` | string | no | `RECEIPT`, or omit. |
| `customerId` | number | no | Must be absent. |
| `storeId` | string | no | Must be absent. |
| `registerId` | string | no | Must be absent. |

```json
{ "originalTransactionId": 1 }
```

| Status | When | Message |
| --- | --- | --- |
| `400` | `originalTransactionId` is missing | `Original transaction id is required` |
| `400` | A blind-only field is present | `A receipt return is opened from the original sale` |
| `404` | No transaction has that id | `Transaction {id} was not found` |
| `409` | The transaction is not a sale | `A return cannot be created from another return` |
| `409` | The sale is not `COMPLETED` | `An incomplete sale cannot be returned` |
| `409` | Restriction enforcement is on and the sale's customer or the caller is restricted | [Scope restriction](errors.md#scope-restriction). The return is not created. |

### Blind return

Send `returnBasis` `BLIND`. Requires an existing customer. Does not create a sale, a purchaser, or a customer. Store and register are the workstation that opened the return. Business date is the exposure clock's current date.

| Field | Type | Required | Rule |
| --- | --- | --- | --- |
| `returnBasis` | string | yes | `BLIND`. |
| `customerId` | number | yes | Existing customer id. |
| `storeId` | string | yes | Non-blank, at most 32 characters. |
| `registerId` | string | yes | Non-blank, at most 32 characters. |
| `originalTransactionId` | number | no | Must be absent. |

```json
{
  "returnBasis": "BLIND",
  "customerId": 2,
  "storeId": "001",
  "registerId": "02"
}
```

| Status | When | Message |
| --- | --- | --- |
| `400` | `customerId` is missing | `An existing customer is required for a blind return` |
| `400` | `storeId` or `registerId` is missing | `Store id is required` / `Register id is required` |
| `400` | `originalTransactionId` is present | `A blind return cannot be linked to an original sale` |
| `400` | `returnBasis` is not `RECEIPT` or `BLIND` | `Return basis must be RECEIPT or BLIND` |
| `404` | No customer has that id | `Customer {id} was not found` |
| `409` | Restriction enforcement is on and the customer or the caller is restricted | [Scope restriction](errors.md#scope-restriction). The return is not created. |

## `GET /api/v1/returns/{returnId}`

Returns the current [return object](#return-object), including items, tender, `refundTotal`, `assessment`, and `managerReview`.

Access: employee. CSRF not required. Success: `200`.

`404` when the id is missing or is not a `RETURN`: `Return {returnId} was not found`.

The held-return list is a different route and requires `MANAGER`. See [Manager review](manager-review.md).

## `POST /api/v1/returns/{returnId}/items`

Adds one line. The first item moves `IN_PROGRESS` to `READY_FOR_TENDER`. Access: employee. CSRF required. Success: `201` and a [return item](#return-item).

### Receipt return item

| Field | Type | Required | Rule |
| --- | --- | --- | --- |
| `originalSaleLineId` | number | yes | Line on the original sale, not already selected on this return. |
| `quantity` | number | yes | Greater than zero and at most the [remaining quantity](#quantity). |
| `reasonCode` | string | yes | See [Reason and condition](#reason-and-condition). |
| `condition` | string | yes | See [Reason and condition](#reason-and-condition). |
| `sku` | string | no | Must be absent. |
| `actualUnitPrice` | number | no | Rejected when present. |
| `refundTotal` | number | no | Rejected when present. |

```json
{
  "originalSaleLineId": 1,
  "quantity": 1,
  "reasonCode": "DEFECTIVE",
  "condition": "OPENED"
}
```

### Blind return item

Selects a product from the catalogue. The server snapshots `currentPrice` onto the line as `CATALOGUE_REFERENCE`. Sale-line quantity rules do not apply. One product may appear once. Defaults: at most 2 units per line, 5 lines, and a `200.00` refund total (`possim.blind-return.*`). A zero or negative catalogue price is rejected.

| Field | Type | Required | Rule |
| --- | --- | --- | --- |
| `sku` | string | yes | Existing product SKU, at most 64 characters. |
| `quantity` | number | yes | Greater than zero and at most `possim.blind-return.max-line-quantity`. |
| `reasonCode` | string | yes | See [Reason and condition](#reason-and-condition). |
| `condition` | string | yes | See [Reason and condition](#reason-and-condition). |
| `originalSaleLineId` | number | no | Must be absent. |
| `actualUnitPrice` | number | no | Rejected when present. |
| `refundTotal` | number | no | Rejected when present. |

```json
{
  "sku": "BOTTLE-003",
  "quantity": 1,
  "reasonCode": "CHANGED_MIND",
  "condition": "NEW"
}
```

| Status | When |
| --- | --- |
| `400` | Missing line id or sku for that basis, unknown line or product, quantity or eligibility failure, unknown reason or condition, or a client price. |
| `404` | Return id is missing or is not a return. |
| `409` | The line or product is already on this return, or `status` is not editable. Message when not editable: `Return {returnId} can no longer be changed`. |
| `409` | Restriction enforcement is on and the return's customer, its opener, or the caller is restricted | [Scope restriction](errors.md#scope-restriction). The item is not added. |

The response that creates the line can echo the submitted quantity scale (`0.5`). A later `GET` serializes the persisted scale (`0.5000`).

## `GET /api/v1/returns/{returnId}/items`

Lists the return items.

Access: employee. CSRF not required. Success: `200` and a JSON array. Order is not specified.

`404` when the return does not exist.

## `PATCH /api/v1/returns/{returnId}/items/{returnItemId}`

Updates `quantity`, `reasonCode`, or `condition`. At least one must be present. Omitted text fields are left unchanged. A non-null `quantity` replaces the quantity. On a receipt return the unit price is refreshed from the original sale line. On a blind return the catalogue snapshot already on the line is kept. The line refund and, when a tender exists, the tender amount are recalculated.

Access: employee. CSRF required. Success: `200` and the return item.

| Field | Type | Required | Rule |
| --- | --- | --- | --- |
| `quantity` | number | no | When sent, greater than zero and within the remaining quantity, excluding this line. |
| `reasonCode` | string | no | When sent and not blank, a legal reason. |
| `condition` | string | no | When sent and not blank, a legal condition. |
| `actualUnitPrice` | number | no | Rejected when present. |
| `refundTotal` | number | no | Rejected when present. |

| Status | When | Message |
| --- | --- | --- |
| `400` | No quantity, reason, or condition | `Provide a quantity, reason, or condition to update` |
| `400` | The item is not on this return | `Return item {returnItemId} was not found` |
| `400` | Quantity or price rules fail | Same messages as add. |
| `404` | Return id is missing or is not a return | `Return {returnId} was not found` |
| `409` | `status` is not editable | `Return {returnId} can no longer be changed` |
| `409` | Restriction enforcement is on and the return's customer, its opener, or the caller is restricted | [Scope restriction](errors.md#scope-restriction) |

## `DELETE /api/v1/returns/{returnId}/items/{returnItemId}`

Removes the item. If it was the last item, the tender is deleted and `status` returns to `IN_PROGRESS`. Otherwise an existing tender amount is recalculated.

Access: employee. CSRF required. Success: `204` with an empty body.

| Status | When |
| --- | --- |
| `400` | The item is not on this return. |
| `404` | The return does not exist. |
| `409` | `status` is not editable. |
| `409` | Restriction enforcement is on and the return's customer, its opener, or the caller is restricted. [Scope restriction](errors.md#scope-restriction). |

## `PUT /api/v1/returns/{returnId}/tender`

Selects or replaces the single refund tender. The amount is `refundTotal`. One tender is kept; a repeated `PUT` updates that row's type and amount.

Access: employee. CSRF required. Success: `200` and the [return object](#return-object).

| Field | Type | Required | Rule |
| --- | --- | --- | --- |
| `tenderType` | string | yes | `CASH`, `ORIGINAL_CARD`, or `STORE_CREDIT`. |
| `amount` | number | no | Rejected when present. |

```json
{ "tenderType": "ORIGINAL_CARD" }
```

`status` must be `READY_FOR_TENDER`. Any other status is `409`: `Add items before selecting a refund tender`.

| Status | When | Message |
| --- | --- | --- |
| `400` | `tenderType` is null | `Tender type is required` |
| `400` | `tenderType` is not a known value | JSON parse error naming the three values |
| `400` | `amount` is present | Client price message under [Refund amount](#refund-amount) |
| `400` | Calculated total is not positive | `Refund total must be greater than zero` |
| `400` | Blind return and `tenderType` is not `STORE_CREDIT` | `A blind return can only be refunded as store credit` |
| `409` | Status is not `READY_FOR_TENDER`, or the return has no items | `Add items before selecting a refund tender`, or `Return has no items` |
| `409` | Restriction enforcement is on and the return's customer, its opener, or the caller is restricted | [Scope restriction](errors.md#scope-restriction). The tender is not changed. |

## `POST /api/v1/returns/{returnId}/complete`

Checks the items, the remaining quantity, and the selected tender, then applies the configured authorization route. There is no request body.

Access: employee. CSRF required.

Success is `200` and the return object for every decision, including deny and manager review. The outcome is `status`, not the HTTP status.

| Route decision | Exposure / policy | Stored `status` | Reservation | Refund settled |
| --- | --- | --- | --- | --- |
| `APPROVE` | At or under both ceilings, receipt return | `COMPLETED` | `SETTLED` | yes |
| `APPROVE` | Blind return (`BLIND_RETURN_REVIEW`) | `PENDING_MANAGER` | `RESERVED` | no |
| `APPROVE` | Over the customer or employee ceiling | `PENDING_MANAGER` | `RESERVED` | no |
| `DENY` | Any | `DENIED` | `RELEASED` | no |
| `MANAGER_REVIEW` | Any | `PENDING_MANAGER` | `RESERVED` | no |

`complete` writes the reservation in the transaction that sets `PENDING_AUTHORIZATION`, before the route is called. A retry of that attempt reuses the row. The POS applies the ceilings on every route. It can tighten `APPROVE` to a hold. It does not turn `DENY` or `MANAGER_REVIEW` into `COMPLETED`. A stop-loss hold adds `enforcement` and leaves `assessment` as the route wrote it. The `local` route still writes no assessment. The `returna` route stores `assessment`. If the agent cannot be used, or answers for a different return id or version, the POS stores `PENDING_MANAGER` with an `unscored` assessment. It does not approve. Details: [Architecture](../architecture.md#decisions).

`enforcement` when present:

| Field | Description |
| --- | --- |
| `code` | `STOP_LOSS`. |
| `policyVersion` | Exposure policy pinned when the reservation was claimed. Default `returna-exposure-v1`. |
| `evaluatedAt` | Instant used for the windows. |
| `currency` | `possim.currency`. |
| `amount` | This refund, counted once. |
| `retryable` | `false`. Calling `complete` again does not clear the hold. |
| `scopes` | `CUSTOMER` when the sale has a customer, then `EMPLOYEE`. Anonymous sales have only `EMPLOYEE`. |

Each scope has `type`, `id`, `exposure`, `limit`, `currency`, `exceeded`, `windowStart`, `windowEnd`, and `windowEndInclusive`. Customer windows include both ends. The employee window includes `windowStart` and excludes `windowEnd` (the next local midnight). `exposure` is the projected total that was compared with `limit`. An equal total is not `exceeded`.

Projected exposure is settled exposure inside the window, plus earlier unresolved reservations, plus this refund. Later reservations do not reduce an earlier claim. A settled row with no `settledAt` is omitted. Activity events are not summed.

`complete` is accepted from `READY_FOR_TENDER` and from `PENDING_AUTHORIZATION`.

| Status | When | Message |
| --- | --- | --- |
| `400` | A line fails validation before the route is called, or the total is not positive | Quantity or price message. `Refund total must be greater than zero`. |
| `404` | The id is missing or is not a return | `Return {returnId} was not found` |
| `409` | `IN_PROGRESS` | `Return is not ready to complete` |
| `409` | No tender | `Select a refund tender before completing the return` |
| `409` | No items | `Return has no items` |
| `409` | Already `COMPLETED` | `Return is already completed` |
| `409` | `DENIED` | `A denied return cannot be completed` |
| `409` | `PENDING_MANAGER` while restriction enforcement is on and the purchaser, the returning customer, the opener, or the caller is restricted | [Scope restriction](errors.md#scope-restriction). This is checked before the waiting-for-manager and stop-loss bodies. |
| `409` | `PENDING_MANAGER` without a stop-loss record | `Return is waiting for manager review` |
| `409` | `PENDING_MANAGER` after stop-loss | Same message, plus `code` `STOP_LOSS` and `enforcement`. See [Errors](errors.md#stop-loss). |
| `409` | `READY_FOR_TENDER` while restriction enforcement is on and the purchaser, the returning customer, the opener, or the caller is restricted | [Scope restriction](errors.md#scope-restriction). No reservation is claimed. |
| `409` | `CANCELLED` | `A cancelled return cannot be completed` |
| `409` | Not linked to a sale | `Return is not linked to an original sale` |
| `409` | The return changed while the route was in progress | `The return changed before the authorization decision could be applied` |
| `409` | The quantity check fails after the route responds | The quantity message. `status` is `READY_FOR_TENDER` again. |
| `409` | Optimistic lock | [One-field body](errors.md#optimistic-locking) |

An unrecognized `possim.tender.authorization-route` throws `IllegalStateException` before a decision is applied. The return can already be `PENDING_AUTHORIZATION`. An authenticated caller receives `500` with message `Tender authorization route '{name}' is not installed`.

`POST /api/v1/returns/{returnId}/cancel`, `POST /api/v1/returns/evaluate`, and price-limit lookup are stubs. See the [unimplemented routes](README.md#unimplemented-routes).

## `PATCH /api/v1/returns/{returnId}`

Associates, replaces, or clears the returning customer on a receipt-backed return. On a blind return the customer is fixed at create: sending the same id is `200`, and any other id or `null` is `400` with `The customer on a blind return is fixed when the return is opened`. It does not create a customer and does not edit a customer profile. `POST /api/v1/customers` and `PATCH /api/v1/customers/{customerId}` stay `501`.

Access: employee. CSRF required. An anonymous call that includes a CSRF token receives an empty `401`. A missing or mismatched CSRF token is `403` and does not change the return.

The id comes from [customer search](customers.md#get-apiv1customers). Send that result's `customerId`. A `customer_attached` or `customer_result_selected` POS event does not set this field. Those events stay client-reported evidence.

```json
{ "returningCustomerId": 7 }
```

`null` clears the association:

```json
{ "returningCustomerId": null }
```

The field must be present. An empty object is `400` with message `Provide a returning customer id, or null to clear it`. Unknown JSON fields are ignored. A non-numeric id is `400` from JSON parsing and does not change the return.

A submitted `actualUnitPrice` or `refundTotal` is `400` with the same message as an item edit: `Refund amounts are calculated by the server and cannot be submitted by the client`. The prices and the total stay as they were.

Success is `200` and the [return object](#return-object). Both identities are on that object.

```json
{
  "returnId": 8,
  "originalTransactionId": 7,
  "originalPurchaserId": 6,
  "returningCustomerId": 7,
  "type": "RETURN",
  "status": "IN_PROGRESS",
  "refundTotal": 0.00,
  "currency": "CAD",
  "items": [],
  "tender": null,
  "assessment": null,
  "managerReview": null,
  "enforcement": null,
  "decision": null
}
```

Sending the id that is already stored is `200` and does not append an activity row. Restriction checks still run, so a blocked customer is `409` rather than a silent success.

| Status | When | Message |
| --- | --- | --- |
| `400` | `returningCustomerId` is absent | `Provide a returning customer id, or null to clear it` |
| `400` | `actualUnitPrice` or `refundTotal` is present and not null | The client-price message above |
| `404` | The numeric customer id is not a customer | `Customer {id} was not found`. Checked before any lock. |
| `404` | The id is missing or is not a return | `Return {returnId} was not found` |
| `409` | Status is not `IN_PROGRESS` or `READY_FOR_TENDER` | `Return {returnId} can no longer be changed` |
| `409` | An exposure reservation for this return is `RESERVED` | Same message. A `RELEASED` reservation still allows the change. A selected tender does not, by itself, block it. |
| `409` | Restriction enforcement is on and the purchaser, the current returning customer, the proposed customer, the opener, or the caller is restricted | [Scope restriction](errors.md#scope-restriction). Customers are reported before employees, and customers are checked in ascending id. |
| `409` | The purchaser or the returning customer changed after this call read them and before it locked the return | `The return customer changed before this operation could continue` |

`PENDING_AUTHORIZATION`, `PENDING_MANAGER`, `COMPLETED`, `DENIED`, `CANCELLED`, and `APPROVED` are not editable. `APPROVED` is not assigned by a route. Clearing or replacing the returning customer does not skip a restriction on the customer who is already associated, on the purchaser, or on the proposed customer.

The call does not change the original sale id, the sale's customer, `customer_id` on the return, purchased quantities, original unit prices, the refund total, or which lines are eligible. A different returning customer is not treated as fraud. Gifts and returns made for someone else remain ordinary returns.

### What the two identities are used for

`originalPurchaserId` is the sale's customer. `customer_id` on the return is a copy of that purchaser, taken when the return is opened, and this `PATCH` does not write it.

Exposure, behavioural scoring, refund-decision `customerId`, purchase history, customer transactions, and the customer column on server activity stay on that purchaser copy. They are not moved to the returning customer and they are not counted twice.

A restriction on the purchaser, the returning customer, or the sale's customer is checked on item edits, tender selection, association, `complete`, and manager `APPROVE`. An expired or exhausted grant blocks those calls. A live grant with enough remaining amount lets the call continue. Settlement spends each distinct grant that was required, by the full refund total, in the same transaction as the settlement. The same customer is spent once when that person is both the purchaser and the returning customer. A denial, a hold, and a rejected `complete` do not spend capacity. The exposure reservation stays on the purchaser.

Customer purchases nest this return under the original sale because the return line points at the sale line. The returning customer's purchases, transactions, and activity do not gain the sale or the return. Server activity for the change is listed on the purchaser, because the activity row's customer is the purchaser copy. An anonymous sale has a null purchaser. Associating a returning customer does not create one, does not open a customer exposure scope, and does not change the `NO_CUSTOMER` behaviour fact. That return is not added to the returning customer's history.

A real change appends one `RETURN_CUSTOMER_ASSOCIATED` activity row in the same transaction as the column update. No row is written when the id did not change. The row has no dedup key. The actor is the authenticated employee. `occurredAt` is the server clock. The amount is the current refund total, not a delta. Outcome is `COMMITTED`. Evidence is:

```json
{"returnId":8,"saleId":7,"originalPurchaserId":6,"previousReturningCustomerId":null,"returningCustomerId":7}
```

`originalPurchaserId`, `previousReturningCustomerId`, and `returningCustomerId` are JSON null when there is no such customer. Scoring does not read this event type and does not add a weight for it.
