# Workflows

The return status machine and the restriction state machine are different rows. A customer can be restricted while one of their returns is `COMPLETED` and another is still `READY_FOR_TENDER`.

`TransactionStatus.APPROVED` is on the enum and no service assigns it. `CANCELLED` is assigned only by manager recovery of `PENDING_AUTHORIZATION`.

## Return status

```mermaid
stateDiagram-v2
    [*] --> IN_PROGRESS: POST /returns receipt or blind
    IN_PROGRESS --> READY_FOR_TENDER: first item added
    READY_FOR_TENDER --> IN_PROGRESS: last item removed
    READY_FOR_TENDER --> PENDING_AUTHORIZATION: complete prepares
    PENDING_AUTHORIZATION --> COMPLETED: verdict APPROVE
    PENDING_AUTHORIZATION --> DENIED: verdict DENY
    PENDING_AUTHORIZATION --> PENDING_MANAGER: verdict MANAGER_REVIEW
    PENDING_AUTHORIZATION --> READY_FOR_TENDER: quantity no longer returnable
    PENDING_AUTHORIZATION --> CANCELLED: manager recovery
    PENDING_MANAGER --> COMPLETED: manager APPROVE
    PENDING_MANAGER --> DENIED: manager DENY
```

Item edits and returning-customer association are allowed in `IN_PROGRESS` and `READY_FOR_TENDER`. Association also requires that this return has no `RESERVED` exposure row. On a blind return the customer is fixed at create. Tender selection is allowed only in `READY_FOR_TENDER`. A blind return accepts only `STORE_CREDIT`. `complete` is accepted from `READY_FOR_TENDER` and, as a retry, from `PENDING_AUTHORIZATION`. A blind return that is not route-denied is held for manager review. `POST /api/v1/returns/{returnId}/cancel` exists and returns `501`. It is not the recovery path.

A later `complete` of `PENDING_MANAGER` does not run the route. `RestrictionGuard` runs first. If a restriction blocks the amount, the response is `409` with `code` `SCOPE_RESTRICTED`. If the scope does not block and a stop-loss snapshot exists, the response is `409` with `code` `STOP_LOSS`. Otherwise the response is `409` with message `Return is waiting for manager review`.

Removing the last item returns the return to `IN_PROGRESS` and clears the tender. Adding the first item moves `IN_PROGRESS` to `READY_FOR_TENDER`. The exact transitions are in `ReturnService`.

## Authorization

```mermaid
sequenceDiagram
    participant Cashier
    participant POS
    participant DB
    participant Route

    Cashier->>POS: POST /returns/{id}/complete
    POS->>DB: lock, validate, reserve, status PENDING_AUTHORIZATION
    DB-->>POS: commit
    POS->>Route: local approve, or POST agent /api/v1/evaluate
    Route-->>POS: APPROVE, DENY, or MANAGER_REVIEW
    POS->>DB: lock again, version must match
    alt quantity no longer available
        POS->>DB: release reservation, READY_FOR_TENDER
        POS-->>Cashier: 409
    else version or status changed
        POS-->>Cashier: 409, status unchanged
    else decision applies
        POS->>DB: decision, status, reservation, optional restriction
        DB-->>POS: commit
        opt behaviour is shadow
            POS->>DB: new transaction, store score
        end
        POS-->>Cashier: 200 and the return status
    end
```

HTTP 200 does not mean the refund was paid. Settlement is `status` `COMPLETED`. A hold is 200 with `PENDING_MANAGER`. A route failure that throws before a decision exists is 500, and the return stays `PENDING_AUTHORIZATION` with the reservation `RESERVED`.

The agent call uses `possim.returna.read-timeout` (default 2s) as both the connect timeout and the read timeout. The POS does not retry the HTTP call inside one `complete`. Calling `complete` again while the return is still `PENDING_AUTHORIZATION` calls the route again. There is no idempotency key. The return lock and the version check serialize application for that one return. Two returns are serialized only when they share a customer, an employee, or a sale.

A matching agent `APPROVE` is still only a route proposal. Exposure, enforced behaviour, and restrictions run afterwards.

## Manager review

A manager lists `GET /api/v1/returns?status=PENDING_MANAGER` and posts `POST /api/v1/returns/{returnId}/manager-decisions` with `APPROVE` or `DENY`. The note is optional. Characters at or below U+0020 are trimmed. A note that trims to empty is stored as null. More than 1000 characters after trim is 400.

```mermaid
sequenceDiagram
    participant Manager
    participant POS
    participant DB

    Manager->>POS: POST /returns/{id}/manager-decisions
    POS->>DB: lock, require PENDING_MANAGER, require no existing review
    alt APPROVE and the manager opened the return
        POS-->>Manager: 409, status unchanged
    else APPROVE and a restriction blocks the amount
        POS-->>Manager: 409 SCOPE_RESTRICTED, reservation stays RESERVED
    else APPROVE
        POS->>DB: quantity check, settle reservation, COMPLETED, one manager_reviews row
        POS-->>Manager: 200 COMPLETED
    else DENY
        POS->>DB: release reservation, DENIED, one manager_reviews row
        POS-->>Manager: 200 DENIED
    end
```

The opener cannot `APPROVE` a return they opened. The opener can `DENY` it. The check is the employee id on the return, not a second password. Approving one return does not clear a restriction, does not raise a ceiling, and does not change `assessment.decision` or the refund decision's governing reason. The approval settles that reserved amount. The settled amount counts toward later exposure.

A second decision on the same return is 409. Two managers are serialized by the return lock and by the unique manager-review row.

There is no timeout that settles or cancels a `PENDING_MANAGER` return.

## Restrictions

Enforcement off stores nothing and blocks nothing. The diagram is the enforced policy `returna-restriction-v1`.

```mermaid
stateDiagram-v2
    [*] --> ACTIVE: first qualifying decision, cycle 1
    ACTIVE --> ACTIVE: later qualification does not rewrite the row
    ACTIVE --> AUTHORIZED: AUTHORIZE grant
    AUTHORIZED --> AUTHORIZED: settlement consumes remaining amount
    AUTHORIZED --> ACTIVE: MAINTAIN, or a new reason the grant does not cover reactivates the cycle
    AUTHORIZED --> AUTHORIZED: expired or zero remaining still blocks until a new decision
```

A grant is one amount, one scope, one cycle, and one expiry. The server writes `authorizedAt` and `expiresAt` from `possim.restriction.authorization-ttl` (default 30 minutes). The amount cannot exceed `possim.restriction.authorization-max-amount` (default 2000.00). That cap is not added to either exposure ceiling.

Authorizing the scope locks the subject and does not settle a held return. A manager cannot authorize their own employee restriction. A customer id that happens to equal the manager's employee id is not that case.

While a relevant scope blocks, the POS refuses return creation, item edits, tender changes, returning-customer association, `complete` of a `READY_FOR_TENDER` return, a later `complete` of `PENDING_MANAGER`, and manager `APPROVE`. The customers are the purchaser, the current returning customer, the sale's customer, and a proposed returning customer. Login, reads, manager `DENY`, and the `501` stubs stay available. The `409` body is in [Restrictions](restrictions.md#api).

A `complete` that is already `PENDING_AUTHORIZATION` is not rejected in prepare. Apply settles only when the version matches, the status is still `PENDING_AUTHORIZATION`, and every applicable restriction is covered by a live grant.

## Authorization recovery

`POST /api/v1/returns/{returnId}/authorization-recovery` is for a return left in `PENDING_AUTHORIZATION` after the route never came back. It requires `MANAGER` and a justification. It sets `CANCELLED`, releases the reservation, and appends one `AUTHORIZATION_RECOVERED` activity event with dedup key `return:{id}:authorization-recovery`.

A second call on an already cancelled return returns that return and does not append another event. `COMPLETED`, `DENIED`, and `PENDING_MANAGER` are 409. Any other status is 409 with `Return is not waiting on authorization`. Recovery does not clear a restriction and does not settle a refund.

Recovery and settlement both take the full financial lock order. One of them commits. A recovered return is `CANCELLED` with the reservation `RELEASED`. A settled return is `COMPLETED` with the reservation `SETTLED`.

## Audit

Activity rows are written in the same transaction as the change they describe, except an operational failure that is recorded after the failed transaction rolls back. Dedup keys make a retried recovery or a retried restriction action collide instead of inserting a second history row.

| Event | When |
| --- | --- |
| `RETURN_OPENED`, line added, updated, removed, `RETURN_TENDER_SELECTED` | The corresponding edit |
| `RETURN_CUSTOMER_ASSOCIATED` | The returning customer actually changed. No row when the id is unchanged. Not a scoring input. |
| `AUTHORIZATION_ATTEMPTED` | Prepare commits `PENDING_AUTHORIZATION` |
| `AUTHORIZATION_DECIDED` | Apply commits a verdict |
| `AUTHORIZATION_REJECTED` | Stale version or quantity failure |
| `AUTHORIZATION_FAILED` | Route or operational failure recorded beside the rollback |
| `MANAGER_DECIDED` | The one manager review |
| `RESTRICTION_ACTIVATED`, `RESTRICTION_AUTHORIZED`, `RESTRICTION_MAINTAINED`, `RESTRICTION_CONSUMED` | Restriction lifecycle. Not behavioural points. |
| `AUTHORIZATION_RECOVERED` | Recovery of `PENDING_AUTHORIZATION` |

Behavioural scoring reads `AUTHORIZATION_DECIDED`, `MANAGER_DECIDED`, and `RETURN_TENDER_SELECTED` as supporting evidence. Window time for a completed or held return is the authorization decision, not a later manager approval. A manager denial moves the evidence time to that denial so `DENIED_RETRY` can see it.

There is no separate audit log file and no tamper-evident store. The rows live in the same H2 database as the returns.
