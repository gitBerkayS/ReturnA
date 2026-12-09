# Transactions

Sale lookup returns completed sales. Read a return with its return id under [Returns](returns.md).

An employee session or HTTP Basic is required. An anonymous caller receives an empty `401` and does not learn whether the sale exists. See [Errors](errors.md#anonymous-callers).

Each sale line's `lineId` is the `originalSaleLineId` to send when [adding a return item](returns.md#post-apiv1returnsreturniditems).

## Sale object

| Field | Type | Description |
| --- | --- | --- |
| `transactionId` | number | Sale id. Send as `originalTransactionId` when opening a return. |
| `receiptNumber` | string | Receipt number. Uniqueness is receipt + store + register + business date, so a search can return more than one sale. |
| `type` | string | `SALE`. |
| `status` | string | `COMPLETED`. |
| `storeId` | string | Store that recorded the sale. |
| `registerId` | string | Register that recorded the sale. |
| `businessDate` | string | Business date, `yyyy-MM-dd`. |
| `items` | array | Purchased lines. |
| `customerId` | number or null | Original purchaser on the sale when one was recorded. Remaining refundable quantity for these lines is read from that customer's [purchases](customers.md#get-apiv1customerscustomeridpurchases), not from a different returning customer. |

| Line field | Type | Description |
| --- | --- | --- |
| `lineId` | number | Sale line id. |
| `sku` | string | Product SKU. |
| `description` | string | Product description. |
| `quantity` | number | Purchased quantity, scale 4. |
| `actualUnitPrice` | number | Unit price paid on this line, scale 4. Not the product's current price. |

The sale payload does not include refundable quantities, the employee, the sale tender, or the current product price. Use `customerId` with purchases for remaining qty. Employee and tender stay on the sale record and are sent to the Returna agent when a return is authorized. See [Architecture](../architecture.md).

Seeded receipt `100001` on an empty database:

```json
{
  "transactionId": 1,
  "receiptNumber": "100001",
  "type": "SALE",
  "status": "COMPLETED",
  "storeId": "001",
  "registerId": "02",
  "businessDate": "2026-10-27",
  "customerId": 1,
  "items": [
    {
      "lineId": 1,
      "sku": "SONY-001",
      "description": "Sony Headphones",
      "quantity": 1.0000,
      "actualUnitPrice": 299.9900
    }
  ]
}
```

## `GET /api/v1/transactions`

Searches completed sales by receipt number.

Access: employee. CSRF not required.

| Query | Type | Required | Rule |
| --- | --- | --- | --- |
| `receiptNumber` | string | yes | Must be present and not blank. |

Success: `200` and an array of [sale objects](#sale-object). The array order is not defined. No match is `404`.

| Status | When | Message |
| --- | --- | --- |
| `400` | `receiptNumber` is omitted | `Required parameter 'receiptNumber' is not present.` |
| `400` | `receiptNumber` is blank or whitespace | `receiptNumber is required` |
| `404` | No transaction has that receipt number | `No transaction found for receipt {receiptNumber}` |
| `409` | Transactions exist, and none is a completed sale | `Receipt {receiptNumber} does not match a completed sale` |

## `GET /api/v1/transactions/{id}`

Returns one completed sale.

Access: employee. CSRF not required.

| Path | Type | Description |
| --- | --- | --- |
| `id` | number | `transactionId`. |

Success: `200` and one sale object.

| Status | When | Message |
| --- | --- | --- |
| `404` | No transaction has that id | `Transaction {id} was not found` |
| `409` | The id exists and is not a completed sale, including a return | `Transaction {id} is not a completed sale` |
