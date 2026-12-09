# Customers

Customer lookup is a read. It does not create a customer, attach one to a return, reserve quantity, or authorize a refund. Search returns the `customerId` a cashier sends to [`PATCH /api/v1/returns/{returnId}`](returns.md#patch-apiv1returnsreturnid). `POST /api/v1/customers` and `PATCH /api/v1/customers/{customerId}` stay `501`.

An employee session or HTTP Basic is required. An anonymous caller receives an empty `401`. A cashier and a manager see the same fields. Fraud scores, manager notes, restriction state, and activity evidence are not included.

`{customerId}` in the path is the decimal id. A non-numeric value is `404` with message `Customer was not found`. The value is not copied into the message.

## Page

Search, purchases, transactions, and activity use the same page fields.

| Field | Type | Description |
| --- | --- | --- |
| `items` | array | The page. Empty when nothing matches. |
| `page` | number | Zero-based page. Omitted means `0`. |
| `size` | number | Page size. Omitted means `20`. |
| `total` | number | Matching rows, not just this page. |

| Status | When | Message |
| --- | --- | --- |
| `400` | `page` is negative | `page must be zero or greater` |
| `400` | `size` is below 1 or above 50 | `size must be between 1 and 50` |

## Customer object

Search and profile return this object. It is the customer row: `id`, `name`, `email`, and `phone`.

| Field | Type | Description |
| --- | --- | --- |
| `customerId` | number | Stable id. |
| `name` | string | Customer name. |
| `email` | string | Email, or null. |
| `phone` | string | Phone, or null. |

## `GET /api/v1/customers`

Searches customers. Access: employee.

| Query | Type | Required | Rule |
| --- | --- | --- | --- |
| `query` | string | yes | Trimmed. Blank is rejected. Longer than 255 characters is rejected. |
| `page` | number | no | See [Page](#page). |
| `size` | number | no | See [Page](#page). |

A match is a case-insensitive substring of `name` or `email`, a case-sensitive substring of `phone`, or an exact `customerId` when the whole query is a positive integer. `%` and `_` are literal characters. Results are ordered by `customerId` ascending.

The query is not written to `activity_events`, `pos_event`, or an application log. The response does not echo it back as its own field.

A missing or blank query is `400` with message `query is required`. It does not return every customer. A query that matches nobody is `200` and an empty page, not `404`. A query longer than 255 characters is `400` with message `query is too long`.

A short query can match many customers. Each response contains at most 50 of them.

## `GET /api/v1/customers/{customerId}`

Returns one [customer object](#customer-object). Access: employee.

| Status | When | Message |
| --- | --- | --- |
| `404` | No customer has that id | `Customer {customerId} was not found` |
| `404` | The path is not a positive integer | `Customer was not found` |

The body is `status`, `error`, `message`, and `path`. The non-numeric path is not copied into `message`.

## `GET /api/v1/customers/{customerId}/purchases`

Completed sale lines for that customer. Access: employee. The read does not reserve quantity and does not authorize a refund. `refundableQuantity` is the quantity a new return would still be allowed to take. It uses the same completed-return and reserved-quantity calculation as adding a return item.

A return that is not `COMPLETED`, `DENIED`, or `CANCELLED`, and has no `RESERVED` exposure row, is reported as `pendingQuantity`. That includes `IN_PROGRESS`, `READY_FOR_TENDER`, `PENDING_AUTHORIZATION`, `PENDING_MANAGER`, and `APPROVED`. It is not subtracted from `refundableQuantity`, because the refund engine does not subtract it either. `DENIED` and `CANCELLED` lines are listed and are not subtracted. A `RESERVED` line is subtracted.

Incomplete sales are omitted. A sale with no customer is omitted. Another customer's sales are omitted.

| Query | Type | Required | Rule |
| --- | --- | --- | --- |
| `sku` | string | no | Exact, case-sensitive product SKU. Blank or omitted means every completed line. |
| `page` | number | no | See [Page](#page). |
| `size` | number | no | See [Page](#page). |

Order is business date descending, sale id descending, line id ascending.

| Field | Type | Description |
| --- | --- | --- |
| `transactionId` | number | Completed sale id. This is `originalTransactionId` when opening a return. |
| `receiptNumber` | string | Receipt number. |
| `businessDate` | string | Sale business date, `yyyy-MM-dd`. |
| `occurredAt` | string | Sale timestamp. |
| `storeId` | string | Store on the sale. |
| `registerId` | string | Register on the sale. |
| `saleStatus` | string | `COMPLETED`. |
| `lineId` | number | Sale line id. This is `originalSaleLineId` when adding a return item. |
| `sku` | string | Product SKU. |
| `description` | string | Product description. |
| `quantity` | number | Purchased quantity, scale 4. |
| `actualUnitPrice` | number | Unit price paid, scale 4. Not the current catalog price. Blind returns do not appear here. |
| `returnedQuantity` | number | Quantity on `COMPLETED` returns for this line, scale 4. |
| `reservedQuantity` | number | Quantity on returns whose exposure row is `RESERVED`, scale 4. |
| `pendingQuantity` | number | Quantity on returns that are not completed, denied, or cancelled, and are not `RESERVED`, scale 4. |
| `refundableQuantity` | number | `quantity - returnedQuantity - reservedQuantity`, scale 4. |
| `returns` | array | Every return line for this sale line, ordered by return id. |

| Return field | Type | Description |
| --- | --- | --- |
| `returnId` | number | Return id. |
| `status` | string | Return status. |
| `quantity` | number | Quantity on that return line, scale 4. |
| `reserved` | boolean | The return's exposure row is `RESERVED`. |

A customer with no completed sales is `200` and an empty page. An unknown customer is `404`, same as the profile.

## `GET /api/v1/customers/{customerId}/transactions`

Sales and returns stored for that customer, including sales that are not completed and returns that are not settled. Access: employee. This is the transaction list. Refundable quantity is on [purchases](#get-apiv1customerscustomeridpurchases).

Order is `occurredAt` descending, then transaction id descending.

| Field | Type | Description |
| --- | --- | --- |
| `transactionId` | number | Sale or return id. |
| `type` | string | `SALE` or `RETURN`. |
| `status` | string | Transaction status. |
| `receiptNumber` | string | Receipt number. Null on a return. |
| `storeId` | string | Store. |
| `registerId` | string | Register. |
| `businessDate` | string | `yyyy-MM-dd`. |
| `occurredAt` | string | Sale time, or the time the return was opened. |
| `settledAt` | string | Set when a refund settles. Null on a sale and on an unsettled return. |
| `originalTransactionId` | number | The sale, for a return. Null on a sale. |
| `items` | array | Lines, ordered by line id. |

| Line field | Type | Description |
| --- | --- | --- |
| `lineId` | number | Line id. |
| `sku` | string | Product SKU. |
| `description` | string | Product description. |
| `quantity` | number | Line quantity, scale 4. |
| `actualUnitPrice` | number | Unit price on the line, scale 4. |
| `originalSaleLineId` | number | Sale line a return line refunds. Null on a sale line. |

The payload does not include the employee, the tender, or a refund total. Reading it does not change the transaction.

## `GET /api/v1/customers/{customerId}/activity`

Activity already stored for that customer. Access: employee. This route does not append a row.

Two sources are combined, newest `occurredAt` first. When the timestamps are equal, a server row comes before a client row. The last tie-break is `eventId`.

| `source` | `authoritative` | What it is |
| --- | --- | --- |
| `SERVER` | `true` | A row in `activity_events` whose customer is this customer. |
| `CLIENT` | `false` | A row in `pos_event` linked to a sale or return of this customer. |

A client event whose only connection is a `customerId` string in its payload is not included. The payload is not copied. Claimed amounts, search text, comments, and approval ids are not copied. `outcome`, `amount`, and `currency` are null on a client row. `saleId` on a client row is the linked sale, or the original sale of the linked return when that sale belongs to this customer.

Server rows do not include the evidence text. That text can hold a justification, a score, or a policy reason. Manager notes and restriction scores are not read by this route.

| Field | Type | Description |
| --- | --- | --- |
| `source` | string | `SERVER` or `CLIENT`. |
| `authoritative` | boolean | `true` only for a server row. |
| `eventId` | string | Activity event id, or the client event id. |
| `type` | string | Activity type, or the client event name. |
| `occurredAt` | string | When the row says it happened. |
| `outcome` | string | Server outcome. Null for a client row. |
| `returnId` | number | Linked return. On a client row, only when that return belongs to this customer. |
| `saleId` | number | Linked sale. On a client row, the linked sale or the original sale of the linked return, and only when that sale belongs to this customer. |
| `amount` | number | Server amount. Null for a client row. |
| `currency` | string | Server currency. Null for a client row. |

`total` counts every matching server row and every linked client row. The route only pages through the newest 200 of those rows. A request whose page would pass that window is `400` with message `Activity results are limited to the most recent 200 events`. Older rows stay in the tables they already live in.

## Purchase ownership and a returning customer

A sale belongs to `sale.customer`. Opening a return copies that purchaser onto the return's `customer_id`. `PATCH /api/v1/returns/{returnId}` can name a different returning customer in `returning_customer_id`. It does not move the sale, and it does not replace the purchaser copy.

| Read | Who it lists |
| --- | --- |
| `GET .../purchases` | Completed sale lines of this customer. A return line appears under that sale because it points at the sale line. The returning customer does not gain the purchase. |
| `GET .../transactions` | Sales and returns whose `customer_id` is this customer. That is the purchaser copy, not `returning_customer_id`. |
| `GET .../activity` | Server rows whose customer column is this customer, plus client events linked through those sales or returns. A `customerId` string in a POS payload is not a link. `RETURN_CUSTOMER_ASSOCIATED` is stored on the purchaser, so it shows here for the purchaser and not for the returning customer. An anonymous sale stores that event with a null customer, so it is on neither customer's activity. |

Exposure, behavioural history, and the refund decision's customer id use the purchaser copy. They are not copied onto the returning customer. A grant on the returning customer is still spent when a refund that needed it settles, and that spend is restriction capacity, not a second exposure row. Associating a customer with an anonymous sale does not create a purchaser and does not put the return on that customer's purchases or transactions.

## What these routes do not do

- They do not create or edit a customer.
- They do not attach a customer. Association is [`PATCH /api/v1/returns/{returnId}`](returns.md#patch-apiv1returnsreturnid), and only for an existing customer.
- They do not open a return, change a price, or apply a discount. A blind return is opened through [Returns](returns.md#blind-return) after an existing customer id is known.
- They do not clear a restriction. A restricted customer can be found, and a later return for that customer is still refused while enforcement is on.
- They do not decide wardrobing, a no-receipt return, or any other fraud case. The history is the sale and return rows. The decision remains the existing refund path.
