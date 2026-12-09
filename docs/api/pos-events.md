# POS events

`POST /api/v1/pos-events` stores one batch of client-reported register events. The catalog is [Frontend events](frontend-events.md). The column layout is [Frontend event tables](frontend-event-schema.md).

A stored row is evidence that the register reported something. It is not a refund, a price, a manager approval, a restriction grant, or a behavioural score. The server does not assign fraud points from these events.

## Who can call it

| Method | Path | Access |
| --- | --- | --- |
| `POST` | `/api/v1/pos-events` | Any authenticated employee, plus CSRF |
| `GET` | `/api/v1/pos-events/{eventId}` | `MANAGER` |
| `GET` | `/api/v1/pos-events` | `MANAGER` |

Recording evidence is not a restricted operation. A cashier who is blocked from settling a return can still submit events. Those events do not clear the restriction.

An unauthenticated `POST` is `403` with an empty body, the same CSRF rejection as an unauthenticated login. A cashier `GET` is `403`. An anonymous `GET` is `401`.

## `POST /api/v1/pos-events`

```json
{
  "events": [
    {
      "event": "proof_type_selected",
      "eventId": "1042-3-20261208-441-7",
      "occurredAt": "2026-12-08T18:02:11.430Z",
      "sequence": 7,
      "returnSessionId": "rs-4",
      "returnSequence": 3,
      "transactionId": "1042-3-20261208-441",
      "operatorId": "2001",
      "approvingUserId": null,
      "actor": {
        "id": null,
        "role": "cashier",
        "identitySource": "demo-placeholder-not-authenticated"
      },
      "register": {
        "organizationId": "1",
        "storeId": "1042",
        "workstationId": "3",
        "businessDate": "2026-12-08",
        "tillId": "3",
        "transSeq": 441
      },
      "intent": {
        "action": "PROOF_TYPE_SELECTED",
        "entryMethod": "selected"
      },
      "screen": "proof-type",
      "source": "pos",
      "details": {
        "choice": "blind_return"
      },
      "persisted": true
    }
  ]
}
```

`returnId` and `saleId` may be added to an event. They are PosSim ids, not catalog fields.

Each object is one catalog envelope. The only fields this API adds to the catalog are optional `returnId` and `saleId`, both PosSim transaction ids. A batch holds 1 to 100 events. The batch is one transaction: a validation failure stores none of it.

`201` means at least one new row was stored. `200` means every event in the batch was an identical resend. The body is the same either way.

```json
{
  "evidence": "CLIENT_REPORTED",
  "events": [
    {
      "id": 1,
      "eventId": "1042-3-20261208-441-7",
      "event": "proof_type_selected",
      "receivedAt": "2026-12-09T13:41:17.100Z",
      "duplicate": false,
      "stored": true,
      "actor": {
        "employeeId": 2,
        "username": "cashier",
        "role": "CASHIER",
        "identitySource": "session"
      }
    }
  ]
}
```

`stored` means the server row exists. It is not the catalog's `persisted` flag. `duplicate` is true when this request matched a row already stored for the same session employee and the same payload. `receivedAt` is the server clock. `actor` is the signed-in employee. The response does not echo the payload.

## Envelope the server accepts

Required on every event: `event`, `eventId`, `occurredAt`, `sequence`, `operatorId`, `actor`, `register`, `intent`, `screen`, `source`, `details`, `persisted`.

`source` must be `pos`. `actor.role` must be `cashier`. `actor.identitySource` must be `demo-placeholder-not-authenticated`. `actor.id` must be null or absent. `intent.entryMethod` is `scan`, `keyed`, `selected`, or `shortcut`. `event` must be one of the 70 catalog names. Unknown properties are rejected. A batch that repeats an `eventId` is rejected.

`returnSessionId`, `returnSequence`, `transactionId`, and `approvingUserId` follow the catalog. `transactionId` is the register's string id. It is not a PosSim sale id.

`returnId` must be an existing return. `saleId` must be an existing completed sale. When both are sent, that return must already be linked to that sale. When only `returnId` is sent, the stored sale reference is the return's original sale. These ids are correlation. They do not change the return, the sale, or the customer.

The client `sequence` is stored as `event_sequence`. `sequence` is reserved by H2.

## What the server writes itself

| Stored value | Source |
| --- | --- |
| `actor_employee_id`, username, role | The session employee. Not `operatorId`, `approvingUserId`, or `actor`. |
| `received_at` | Server clock. |
| `evidence_source` | Always `CLIENT`. Retrieval says `CLIENT_REPORTED`. |
| `payload_sha256` | Canonical JSON of the accepted event. |
| `occurred_at` | The client's `occurredAt`. |
| `operator_id`, `approving_user_id`, `actor_role`, `actor_identity_source` | The client's claim, stored as a claim. |
| `client` `persisted` | The client's `persisted` flag, returned as `clientPersisted`. |

`operatorId` and `approvingUserId` are not looked up. An event that names a manager does not create a manager review, a restriction grant, or an authorization.

## Payload rules

Each event's `details` must match that event in the catalog. Closed lists are rejected when the value is outside the catalog. Money has scale 2. Quantities have scale 4. Counts are integral. Named-field names match `[A-Za-z][A-Za-z0-9_]{0,63}`.

The server checks the catalog's arithmetic where the catalog states it: a price change equals final minus original, a variance equals the two amounts the catalog names, `underThreshold` matches the refund and the threshold, a quantity direction matches the before and after values, and a confirmed total equals the sum of the item quantities.

Raw search text, barcodes, tickets, card numbers, serials, PIN values, comments, and price-override justifications are rejected. The catalog's boolean substitutes (`commentTextCaptured`, `justificationCaptured`, and the redacted `field_edited` path) are the accepted form.

## Duplicates

The same `eventId`, the same canonical payload, and the same session employee return the original id and `receivedAt` with `duplicate` true.

A different payload, or the same payload from a different signed-in employee, is `409` with message `Event {eventId} was already stored`. The response does not include the other employee.

## `GET /api/v1/pos-events/{eventId}`

A manager receives the stored envelope. A cashier receives `403`. An unknown id is `404`.

```json
{
  "id": 1,
  "eventId": "1042-3-20261208-441-7",
  "event": "proof_type_selected",
  "evidence": "CLIENT_REPORTED",
  "occurredAt": "2026-12-08T18:02:11.430Z",
  "receivedAt": "2026-12-09T13:41:17.100Z",
  "sequence": 7,
  "returnSessionId": "rs-4",
  "returnSequence": 3,
  "transactionId": "1042-3-20261208-441",
  "returnId": null,
  "saleId": null,
  "actor": {
    "employeeId": 2,
    "username": "cashier",
    "role": "CASHIER",
    "identitySource": "session"
  },
  "reported": {
    "operatorId": "2001",
    "approvingUserId": null,
    "actorRole": "cashier",
    "identitySource": "demo-placeholder-not-authenticated"
  },
  "register": {
    "organizationId": "1",
    "storeId": "1042",
    "workstationId": "3",
    "businessDate": "2026-12-08",
    "tillId": "3",
    "transSeq": 441
  },
  "intent": {
    "action": "PROOF_TYPE_SELECTED",
    "entryMethod": "selected"
  },
  "screen": "proof-type",
  "source": "pos",
  "clientPersisted": true,
  "details": {
    "choice": "blind_return"
  }
}
```

`actor` is the session employee. `reported` is the claim the register sent. `approvingUserId` in `reported` is not a manager decision.

## `GET /api/v1/pos-events`

A manager must send at least one of `returnId`, `saleId`, `returnSessionId`, or `transactionId`. `transactionId` filters the client register string, not the PosSim sale id. Combined filters are a conjunction. The response is at most 100 events, ordered by client sequence then storage id. `truncated` is true when more rows match.

```json
{ "events": [ ], "truncated": false }
```

## What this route does not do

It does not call return creation, tender, completion, price calculation, exposure reservation, restriction decisions, or manager review. It does not write an activity event. A later `complete` still prices the return from the original sale.
