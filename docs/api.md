# POS Simulator — REST API Contracts

Base URL: `/api/v1`

Currency for refunds in this iteration: `CAD`.

Money fields are JSON numbers with two decimal places, calculated by the server. The client cannot submit a refund total or unit price.

## Implemented in this iteration

Employee login uses the employee table and BCrypt. The signed-in employee is the person recorded on a new return. A client-supplied employee id is not accepted.

Development accounts, loaded only by the `dev` profile:

| Username | Password | Role |
| --- | --- | --- |
| `cashier` | `dev-password` | `CASHIER` |
| `manager` | `dev-password` | `MANAGER` |

Session login requires a CSRF token. `GET` requests set an `XSRF-TOKEN` cookie. Later `POST`, `PUT`, `PATCH`, and `DELETE` requests must send that value in the `X-XSRF-TOKEN` header together with the session cookie. `GET /api/v1/transactions` and `GET /api/v1/transactions/{id}` stay public. Every other API call requires an authenticated employee.

Refund authorization is selected with `possim.tender.authorization-route`. The default `local` route approves a return that has already passed POS validation. A future installer can switch this property to `returna` without changing the cashier API. That route is not implemented yet.

### POST `/api/v1/auth/login`

```json
{ "username": "cashier", "password": "dev-password" }
```

`200` response:

```json
{ "employeeId": 1, "username": "cashier", "role": "CASHIER" }
```

Invalid credentials return `401`.

### GET `/api/v1/auth/me`

Returns the same employee object for the current session. `401` when nobody is signed in.

### POST `/api/v1/auth/logout`

Ends the session. `204` on success.

### POST `/api/v1/returns`

```json
{ "originalTransactionId": 1 }
```

Creates an `IN_PROGRESS` `RETURN` for a `COMPLETED` `SALE`. The return copies the sale's store, register, business date, and customer. `201` response:

```json
{
  "returnId": 2,
  "originalTransactionId": 1,
  "type": "RETURN",
  "status": "IN_PROGRESS",
  "refundTotal": 0.00,
  "currency": "CAD",
  "items": [],
  "tender": null
}
```

`404` when the sale does not exist. `409` when the original transaction is not a completed sale.

### GET `/api/v1/returns/{returnId}`

Returns the same return object, including the current items, tender, and recalculated `refundTotal`.

### POST `/api/v1/returns/{returnId}/items`

```json
{
  "originalSaleLineId": 1,
  "quantity": 1,
  "reasonCode": "DEFECTIVE",
  "condition": "OPENED"
}
```

Reasons: `DEFECTIVE`, `CHANGED_MIND`, `WRONG_ITEM`, `DAMAGED`.

Conditions: `NEW`, `OPENED`, `DAMAGED`, `USED`.

`201` response:

```json
{
  "returnItemId": 3,
  "originalSaleLineId": 1,
  "sku": "SONY-001",
  "description": "Sony Headphones",
  "quantity": 1,
  "actualUnitPrice": 299.99,
  "lineRefundAmount": 299.99,
  "reasonCode": "DEFECTIVE",
  "condition": "OPENED"
}
```

`actualUnitPrice` is the price paid on the original sale, not `Product.currentPrice`. The first item moves the return to `READY_FOR_TENDER`.

`400` for a missing line, a line from another sale, a quantity below 1, a quantity above the remaining returnable quantity, a bad reason or condition, or a client-supplied price. `409` when the item is already on this return or the return can no longer be edited.

### GET `/api/v1/returns/{returnId}/items`

Returns the array of return items.

### PATCH `/api/v1/returns/{returnId}/items/{returnItemId}`

Send any of `quantity`, `reasonCode`, and `condition`. The refund is recalculated. A submitted price is rejected with `400`.

### DELETE `/api/v1/returns/{returnId}/items/{returnItemId}`

`204`. Removing the last item clears the tender and returns the status to `IN_PROGRESS`.

### PUT `/api/v1/returns/{returnId}/tender`

```json
{ "tenderType": "ORIGINAL_CARD" }
```

`CASH`, `ORIGINAL_CARD`, or `STORE_CREDIT`. The amount is the calculated refund. A submitted amount is rejected. The return must already contain items.

### POST `/api/v1/returns/{returnId}/complete`

No body. The POS validates the items, quantity, and tender, then calls the configured authorization route.

| Decision | Stored status |
| --- | --- |
| `APPROVE` | `COMPLETED` |
| `DENY` | `DENIED` |
| `MANAGER_REVIEW` | `PENDING_MANAGER` |

Only `COMPLETED` returns consume purchased quantity. Completing an unfinished return, a return with no tender, a denied return, a return waiting for a manager, or the same return twice responds with `409`.

Editable statuses are `IN_PROGRESS` and `READY_FOR_TENDER`. The client cannot set the status directly.

### Development sales

The `dev` profile seeds these completed sales once. Restarting the in-memory database loads them again; existing receipt keys are not duplicated.

| Receipt | Store | Register | Date | Contents |
| --- | --- | --- | --- | --- |
| `100001` | `001` | `02` | `2026-10-27` | Sony Headphones, qty 1, paid `299.99` (current price `349.99`), cash |
| `100002` | `001` | `02` | `2026-10-27` | Running Shoes qty 2 at `89.99`, Water Bottle qty 3 at `12.50`, original card |
| `100003` | `001` | `02` | `2026-10-27` | Winter Jacket qty 2, paid `199.99` (current price `349.99`), store credit |

## 1. Authentication

| Method | Path | Description |
| --- | --- | --- |
| POST | `/api/v1/auth/login` | Authenticate employee and create session. Implemented. |
| GET | `/api/v1/auth/me` | Retrieve authenticated employee information and role. Implemented. |
| POST | `/api/v1/auth/logout` | End authenticated employee session. Implemented. |

## 2. Customer Management

Not implemented in this iteration. These paths still return `501`.

| Method | Path | Description |
| --- | --- | --- |
| GET | `/api/v1/customers?query={search}` | Search customers by supported identifiers. |
| GET | `/api/v1/customers/{customerId}` | Retrieve customer details. |
| POST | `/api/v1/customers` | Create a new customer. |
| PATCH | `/api/v1/customers/{customerId}` | Modify existing customer information. |
| GET | `/api/v1/customers/{customerId}/activity` | Retrieve customer activity history. |
| GET | `/api/v1/customers/{customerId}/transactions` | Retrieve customer purchase and return transactions. |
| GET | `/api/v1/customers/{customerId}/purchases?sku={sku}` | Search customer's purchase history for a product. |

## 3. Transaction / Receipt Lookup

| Method | Path | Description |
| --- | --- | --- |
| GET | `/api/v1/transactions?receiptNumber={receipt}` | Search for original transaction using receipt number. Implemented. Public. |
| GET | `/api/v1/transactions/{transactionId}` | Retrieve original transaction details. Implemented. Public. |
| GET | `/api/v1/transactions/{transactionId}/items` | Not implemented. |
| GET | `/api/v1/transactions/{transactionId}/items/{lineId}` | Not implemented. |

The transaction response includes the purchased lines. Use each line's `lineId` as `originalSaleLineId` when adding a return item.

## 4. Return Session Management

| Method | Path | Description |
| --- | --- | --- |
| POST | `/api/v1/returns` | Create a return for a completed sale. Implemented. |
| GET | `/api/v1/returns/{returnId}` | Retrieve return details, items, tender, and state. Implemented. |
| GET | `/api/v1/returns?status=IN_PROGRESS` | Not implemented (`501`). |
| PATCH | `/api/v1/returns/{returnId}` | Not implemented (`501`). Status cannot be set by the client. |
| POST | `/api/v1/returns/{returnId}/cancel` | Not implemented (`501`). |

## 5. Return Item Management

| Method | Path | Description |
| --- | --- | --- |
| POST | `/api/v1/returns/{returnId}/items` | Add a purchased item. Implemented. |
| GET | `/api/v1/returns/{returnId}/items` | List selected items. Implemented. |
| PATCH | `/api/v1/returns/{returnId}/items/{returnItemId}` | Change quantity, reason, or condition. Implemented. |
| DELETE | `/api/v1/returns/{returnId}/items/{returnItemId}` | Remove an item from an editable return. Implemented. |

## 6. Return Pricing

Refunds use the original `actualUnitPrice`. Manual price adjustment and price limits are deferred. `GET /api/v1/returns/{returnId}/items/{returnItemId}/price-limits` still returns `501`.

## 7. Refund Tender

| Method | Path | Description |
| --- | --- | --- |
| PUT | `/api/v1/returns/{returnId}/tender` | Select or replace the simulated refund tender. Implemented. |
| POST | `/api/v1/returns/{returnId}/complete` | Authorize and complete the refund. Implemented. |
| GET | `/api/v1/returns/{returnId}` | Read the authorization outcome on `status`. Implemented. |

## 8. Manager Review — Later Iteration

A route that returns `MANAGER_REVIEW` stores `PENDING_MANAGER`. The decision endpoint is not implemented yet.

| Method | Path | Description |
| --- | --- | --- |
| GET | `/api/v1/returns?status=PENDING_MANAGER` | Not implemented (`501`). |
| POST | `/api/v1/returns/{returnId}/manager-decisions` | Not implemented (`501`). |

## 9. Returna Agent — Separate Application, Later Iteration

`POST /api/v1/returns/evaluate` remains on the POS and returns `501`. The Returna Agent will be a separate application. The POS will call it through a future `ReturnaTenderAuthorizationRoute` that implements the same `TenderAuthorizationRoute` contract as `LocalTenderAuthorizationRoute`.

## 10. Installer / Configuration — Later Iteration

No public installer API. The installer will change `possim.tender.authorization-route` from `local` to `returna` and supply the agent address. Cashier requests stay the same.
