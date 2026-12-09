# Architecture

PosSim is the system of record. It stores sales and returns, reserves refund exposure, and writes the return status. The Returna agent is an optional stateless process. It scores one JSON context and stores nothing. The cashier client is not part of this repository. It calls the POS API.

The authorization route proposes a decision. It does not by itself set the return status. `RefundDecisionEngine` applies exposure ceilings and, when behaviour enforcement is `enforce`, the behavioural recommendation. Restrictions, when they are on, can hold the same return or block later work. That order is [Risk and decision engine](risk-engine.md). The sequences are [Workflows](workflows.md).

```text
complete
  → validate items, quantity, tender
  → commit PENDING_AUTHORIZATION and a RESERVED exposure row
  → route proposal: local | returna
  → decision engine: exposure, behaviour mode, then restrictions if enforce
    → APPROVE → COMPLETED
      DENY → DENIED
      MANAGER_REVIEW → PENDING_MANAGER
```

`POST /api/v1/returns/{returnId}/complete` has an empty body on every route. `TenderAuthorizationRouter` calls the route named by `possim.tender.authorization-route`. An assessment is stored only when the route returns one. The `local` route returns none.

`local` is the default. `returna` posts the return to the agent and uses the agent's decision as the route proposal. Any other name fails the call with `500` after the return may already be `PENDING_AUTHORIZATION`.

```mermaid
flowchart LR
    client[Cashier client]
    pos[PosSim]
    db[(H2)]
    agent[Returna agent]
    client -->|session and CSRF| pos
    pos --> db
    pos -->|only when the route is returna| agent
```

A selected tender is recorded before this call. The first database transaction reserves the refund amount and commits `PENDING_AUTHORIZATION`. Other returns treat a `RESERVED` claim as consuming the sale-line quantity. The route runs after that commit. A route `APPROVE` settles only when the reserved amount is inside both exposure ceilings and no enforced behavioural hold or uncovered restriction says otherwise. A route `APPROVE` over a ceiling becomes `PENDING_MANAGER` with governing reason `STOP_LOSS`. A route `DENY` stays a denial and releases the reservation. A route `MANAGER_REVIEW` keeps the reservation. The POS does not turn a route denial or a route manager review into an approval. A live scope grant can let a covered route `APPROVE` settle. A manager `APPROVE` settles that one held return without raising the ceiling. A manager `DENY` releases it. The opener cannot approve a return they opened.

Exposure changes lock the customer when the return has one, then the employee who opened the return, then the original sale, then the return. While persistent restrictions are off, item edits lock the sale and then the return, and they do not take the customer lock. While `possim.restriction.enforcement=enforce`, return creation, item edits, tender changes, completion, and manager decisions lock the customer, then the involved employees in ascending id order, then the sale, then the return. The return row is refreshed after the lock so the status check sees the committed row.

Persistent restrictions are off by default. When they are on, a qualifying decision can leave an active customer or employee row that later requests cannot settle past. A manager approval of one return does not clear that row. A separate manager decision can grant a bounded amount on that scope until it expires or is used up. Authorizing the scope locks the subject and does not settle the return. Recovering an abandoned authorization uses the full lock order. The trigger rules, the grant, and the `409` body are in [Restrictions](restrictions.md).

## Local route

`LocalTenderAuthorizationRoute` (`name()` is `local`) returns `APPROVE` for a context that still has lines, a positive `refundTotal`, and a tender type. The POS has already rejected a return that fails those checks, so a normal `complete` is approved. The result has no assessment, and [Risk assessment storage](#assessment-storage) skips it. `assessment` stays null.

## Returna route

`ReturnaTenderAuthorizationRoute` (`name()` is `returna`) `POST`s the authorization context to `{possim.returna.base-url}/api/v1/evaluate` with header `X-Returna-Token` set to `possim.returna.shared-secret`. The route does not start, and does not call the agent, when that secret is blank. The agent rejects a missing or different token with `401` before it scores. The POS treats that `401` like any other unusable response: the refund is held, not approved. The default base URL is `http://localhost:8081`. Connect timeout and read timeout both use `possim.returna.read-timeout` (default `2s`).

The agent does not read the POS database. The POS sends the return, the original sale time, prices, and a history snapshot.

### Request the POS sends

| Field | Description |
| --- | --- |
| `returnId`, `version` | Return id and optimistic-lock version. The cashier API does not expose `version`. |
| `originalTransactionId` | Linked sale id. |
| `saleOccurredAt`, `returnOccurredAt` | Sale instant and return instant. Seeded sales use `12:00:00Z` on the business date. |
| `customerId` | Customer id, or null when the sale has none. |
| `storeId` | Store copied from the sale. |
| `employeeUsername` | Employee who opened the return. |
| `refundTotal`, `currency` | Calculated total and `possim.currency`. |
| `tenderType` | Selected tender. |
| `lines` | One object per return item. |
| `history` | Snapshot below. |

Each line includes `returnLineId`, `originalSaleLineId`, `sku`, `quantity`, `actualUnitPrice`, `currentPrice`, `lineRefundAmount`, `reasonCode`, `condition`, and `returnRiskCategory`. `actualUnitPrice`, `currentPrice`, and `lineRefundAmount` are half-up to two decimal places. `currentPrice` is the product's current price. `returnRiskCategory` is `HIGH` or `NORMAL`; a missing category is sent as `NORMAL`.

### History snapshot

Built from `COMPLETED` returns only. The return being authorized is excluded. Sales are not counted.

| Field | POS rule |
| --- | --- |
| `customerCompletedReturnCount90d` | Completed returns for this customer whose `occurredAt` is inside the 90 days ending at the return instant, inclusive. Null timestamps are skipped. `0` when the sale has no customer. |
| `customerSameSkuReturnCount` | Completed returns for this customer, at any time, that share a SKU with this return. |
| `customerPriorRefundCount` | Count of completed returns for this customer. |
| `customerMedianRefund` | Median of those returns' refund totals. Even count: half-up average of the two middle values, then half-up to two decimal places. `null` when there are none, or when the sale has no customer. |
| `cashierCompletedReturnsToday` | Completed returns opened by this employee whose `occurredAt` falls on the return instant's local date in the JVM default time zone. |

## Decisions

The route decision is not the return status.

| Decision | Return `status` | `assessment.decision` |
| --- | --- | --- |
| `APPROVE` | `COMPLETED` | `APPROVE` when an assessment is stored |
| `DENY` | `DENIED` | `DENY` |
| `MANAGER_REVIEW` | `PENDING_MANAGER` | `MANAGER_REVIEW` |

The `local` route stores no assessment. A later manager decision does not change `assessment.decision`. See [Manager review](api/manager-review.md).

### Agent failure

The POS does not approve when the agent call cannot be correlated.

| Condition | Reason `code` |
| --- | --- |
| Connection or timeout failure, `401`, empty body, blank `decision`, a blank shared secret, or a `decision` that is not `APPROVE`, `DENY`, or `MANAGER_REVIEW` | `AGENT_UNAVAILABLE` |
| The POS context has no `returnId` or `version`, or the body echoes a different `returnId` or `version` | `STALE_DECISION` |

The stored assessment is `policyVersion` `unscored`, `score` `0`, `level` `MEDIUM`, `decision` `MANAGER_REVIEW`, and one reason with `points` `0`. Return `status` is `PENDING_MANAGER`.

If the decision is recognized, null `score` is stored as `0`, null `level` as `MEDIUM`, and null `policyVersion` as `unscored`. Reasons with a blank `code` are dropped. Null `points` become `0`. Null `detail` becomes an empty string.

If the return changes after the request is sent, `complete` responds `409` and does not apply the decision. See [complete](api/returns.md#post-apiv1returnsreturnidcomplete).

## Assessment storage

`RiskAssessmentStore` writes an assessment only when the authorization result has one. One row is kept per return and replaced on a later authorization. The `local` route never reaches this write.

## Returna agent

The agent is `returna-agent/`. It listens on port 8081 and exposes one route. It has no employee session and no database. Every request must present `X-Returna-Token`. A matching token is not a refund approval: the POS still applies exposure ceilings, enforced behaviour, and persistent restrictions after the response.

### `POST /api/v1/evaluate`

Scores the JSON body with `returna-policy-v1` and echoes `returnId` and `version`.

`returnId` and `version` are required. If either is missing or null, the response is `400` and the body does not include the exception message. See [Errors](api/errors.md#returna-agent).

Other fields are optional. Null or absent `lines` are treated as an empty list. The response fields match the [assessment](api/returns.md#assessment) plus the echoed ids:

| Field | Description |
| --- | --- |
| `returnId`, `version` | Copied from the request. |
| `score` | Sum of reason points, capped at 100. |
| `level` | `LOW` for 0–39, `MEDIUM` for 40–79, `HIGH` for 80–100. |
| `decision` | `APPROVE`, `MANAGER_REVIEW`, or `DENY` for those bands. |
| `policyVersion` | `returna-policy-v1`. |
| `reasons` | Rules that fired. A reason may contribute `0` points. |

```json
{
  "returnId": 4,
  "version": 2,
  "score": 50,
  "level": "MEDIUM",
  "decision": "MANAGER_REVIEW",
  "policyVersion": "returna-policy-v1",
  "reasons": [
    { "code": "HIGH_VALUE", "points": 15, "detail": "Refund total is at least 200" },
    { "code": "SHORT_WINDOW_OPENED", "points": 25, "detail": "An opened or used item is being returned within 7 days of the sale" },
    { "code": "HIGH_RISK_CATEGORY", "points": 10, "detail": "At least one item is in a high-risk category" },
    { "code": "INSUFFICIENT_HISTORY", "points": 0, "detail": "Fewer than 3 prior completed refunds, so the amount anomaly was not applied" }
  ]
}
```

That body is what the agent returns for a `299.99` refund of an `OPENED` `HIGH` line, one day after the sale, for a customer with no prior completed refunds. It is not the result of returning seeded receipt `100001` on an arbitrary date. The seven-day rule depends on the two instants.

### Policy `returna-policy-v1`

Points are fixed demo weights. They are not a measured fraud rate. The score is the sum of the rows that match, capped at 100.

| `code` | Points | Fires when |
| --- | --- | --- |
| `HIGH_VALUE` | 15 | `refundTotal` is at least 200. |
| `SHORT_WINDOW_OPENED` | 25 | `returnOccurredAt` is on or after `saleOccurredAt` and at most 7 days later, and a line has `condition` `OPENED` or `USED`. Missing instants, or a return instant before the sale, skip the rule. |
| `DAMAGED` | 10 | Any line has `condition` or `reasonCode` `DAMAGED`. One reason for the return. |
| `WRONG_ITEM` | 20 | Any line has `reasonCode` `WRONG_ITEM`. |
| `FREQUENT_RETURNS` | 25 | `customerId` is set, `history` is present, and `customerCompletedReturnCount90d` is at least 3. |
| `REPEAT_SKU` | 20 | `customerId` is set, `history` is present, and `customerSameSkuReturnCount` is at least 1. |
| `NO_CUSTOMER` | 10 | `customerId` is null. |
| `HIGH_RISK_CATEGORY` | 10 | Any line has `returnRiskCategory` `HIGH`. |
| `CASHIER_VELOCITY` | 10 | `history.cashierCompletedReturnsToday` is at least `returna.policy.cashier-returns-today` (default 5). |
| `INSUFFICIENT_HISTORY` | 0 | `customerId` is null, `history` is absent, or `customerPriorRefundCount` is less than 3. |
| `AMOUNT_ANOMALY` | 15 | The insufficient-history condition is false, and `refundTotal` is at least twice `customerMedianRefund`. Both amounts must be non-null. |

`INSUFFICIENT_HISTORY` and `AMOUNT_ANOMALY` are mutually exclusive. A sale with no customer receives both `NO_CUSTOMER` and `INSUFFICIENT_HISTORY`.

`POST /api/v1/returns/evaluate` on the POS is a stub and returns `501`. Scoring is only this agent route.
