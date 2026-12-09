# Risk and decision engine

The POS decides whether a refund settles. The authorization route proposes `APPROVE`, `DENY`, or `MANAGER_REVIEW`. `RefundDecisionEngine` combines that proposal with exposure and, when behaviour enforcement is `enforce`, a behavioural recommendation. Persistent restrictions, when they are on, can hold the same return or block later work. A score is not a finding of fraud. A manager approval is not a finding that the activity was legitimate.

Shipped defaults do not use the score or the restriction rows. Behaviour is `shadow`. Restrictions are `off`. Exposure ceilings still apply on every route.

Source: `RefundDecisionEngine`, `RefundDecisionService`, `BehaviourMath`, `BehaviourPolicy`, `ExposureService`, `RestrictionPolicyEngine`.

## Lifecycle

`POST /api/v1/returns/{returnId}/complete` does this. The route call sits between two database transactions. See [Workflows](workflows.md).

1. Validate the basket, reserve the refund, and commit `PENDING_AUTHORIZATION`.
2. Ask the selected route for a proposal. The default `local` route proposes `APPROVE` and stores no assessment. The `returna` route proposes whatever `returna-policy-v1` returns, or a hold if the call cannot be correlated. The agent policy is [Architecture](architecture.md#policy-returna-policy-v1). It is not this behavioural policy.
3. In the second transaction, project exposure. When behaviour is `enforce`, score the candidate and store a `behavioural_evaluations` row in that same transaction. `RefundDecisionEngine.decide` produces a verdict. If restrictions are `enforce`, `RestrictionPolicyEngine` and `AuthorizationOverride` may tighten or, for a covered grant, allow settlement.
4. `DENY` releases the reservation and sets `DENIED`. `MANAGER_REVIEW` keeps the reservation and sets `PENDING_MANAGER`. `APPROVE` settles and sets `COMPLETED`.
5. When behaviour is `shadow`, the score is computed after that transaction commits. `BehaviourShadowService` opens its own transaction, takes the financial lock order, and stores the evaluation. A failure is logged and discarded. The score is not an input to the verdict. The stored shadow score can include the return that just completed, so it can differ from the score an enforced decision would have seen for the same attempt.

A behavioural score never denies a refund by itself. Only a route `DENY` produces `DENIED`.

## Operating modes

| `possim.behaviour.enforcement` | `possim.restriction.enforcement` | What changes a settlement |
| --- | --- | --- |
| `shadow` (default) | `off` (default) | Route proposal and the two exposure ceilings. The score is stored afterwards. |
| `enforce` | `off` | The same, plus a manager hold when the recommendation is `MANAGER_APPROVAL_RECOMMENDED` or `HIGH_PRIORITY_REVIEW`. No restriction row. |
| `shadow` | `enforce` | Ceilings, and a financial restriction for the subject that exceeded its own ceiling, unless the route denied. A shadow score does not create a behavioural restriction. Startup on in-memory H2 is refused unless the ephemeral opt-in is set. |
| `enforce` | `enforce` | Behavioural holds, behavioural restrictions, and financial restrictions. The `demo` profile is this combination on a separate file database. |

Any other value of either switch prevents startup. `DeploymentGuard` also refuses `enforce` on a URL that starts with `jdbc:h2:mem:` unless `possim.durability.allow-ephemeral-enforcement` is true. The test profile sets that flag. The packaged application does not.

## Behaviour policy `returna-behaviour-v1.1`

`BehaviourMath` recomputes every evaluation from the attempts visible at that instant. A previous score is not an input. Points are not added across the transaction, customer, and employee scopes. Each scope is banded on its own score.

The numbers below are the field defaults on `BehaviourPolicy`. `application.properties` sets only `possim.behaviour.policy-version` and `possim.behaviour.enforcement`. Spring will bind `possim.behaviour.*` if an operator sets them. Nothing in startup checks that the policy version was bumped when a number changed. The class comment treats a number change as a policy change that should ship with a new version. These weights are simulator settings. They are not measured fraud rates.

`returna-behaviour-v1.1` keeps the earlier weights and withdraws a four-point bonus that used to follow a manager approval. An approval is not treated as evidence that the earlier activity was fraudulent.

### What counts as an attempt

`BehaviourFactsAssembler` loads returns for the sale's customer, when there is one, and returns opened by the employee who opened the current return. Anonymous sales are not pooled into one customer.

| Status | Included | Evidence time |
| --- | --- | --- |
| Current return, still `PENDING_AUTHORIZATION` | Yes, as `CANDIDATE` | The evaluation instant |
| `COMPLETED` | Yes | `AUTHORIZATION_DECIDED` when that activity row exists, otherwise `occurredAt` |
| `PENDING_MANAGER` | Yes | Same as completed |
| `DENIED` | Yes | `MANAGER_DECIDED` with outcome `DENIED` when that row exists, otherwise the authorization instant, otherwise `occurredAt` |
| Another return still `PENDING_AUTHORIZATION` | No | It is scored on its own turn, after this decision commits |
| `IN_PROGRESS`, `READY_FOR_TENDER`, `CANCELLED`, `APPROVED` | No | |

Attempts at or before the evaluation instant are kept. A missing evidence instant drops the attempt, except the current candidate, which uses the evaluation instant. Future instants are left in the future and then excluded.

Settled-or-held, for the indicators that say so, means `COMPLETED`, `PENDING_MANAGER`, or the current `CANDIDATE`.

### How points are awarded

For one indicator, the qualifying attempts that remain after any ordinary allowance are ordered by evidence time, then return id. Occurrence `i` (1-based) contributes `min(occurrenceMax, base + increment * (i - 1))`. Each family then keeps at most its cap, cutting the latest contributions first. A customer or employee score is `min(scopeCap, sum of that scope's included points)`. `scopeCap` defaults to 100. Transaction points stay on the transaction scope and use the transaction family cap. They are not added to either subject.

Correlation indicators fire on a return that already contributed to two named families. Their points do not grow with repetition (`increment` is 0).

### Transaction indicators

Applied once to the current attempt. Family `TRANSACTION`, cap 30 (`transactionCap`). Because the cap is 30, the transaction scope alone cannot reach the manager line of 40.

| Code | Default points | Fires when |
| --- | --- | --- |
| `TX_HIGH_VALUE` | 8 | Refund total ≥ `highValueAmount` (200) |
| `TX_SHORT_WINDOW_OPENED` | 8 | A line is `OPENED` or `USED`, both instants are present, the return instant is not before the sale, and the gap is at most `shortWindowDays` (7) |
| `TX_WRONG_ITEM` | 6 | Any line reason is `WRONG_ITEM` |
| `TX_DAMAGED` | 4 | Any line condition or reason is `DAMAGED` |
| `TX_HIGH_RISK_CATEGORY` | 4 | Any line's product is `HIGH` |
| `TX_NO_CUSTOMER` | 4 | The sale has no customer. The point stays on the transaction. It is not copied onto the employee. |

The six codes sum to 34 before the cap, so a basket that hits all of them stores included transaction points of 30.

### Customer indicators

Skipped entirely when the sale has no customer. History and amount anomalies use a rolling window of `historyWindowDays` (90), both ends inclusive, on the evidence time.

| Code | Family | Cap | Defaults | Fires when |
| --- | --- | --- | --- | --- |
| `FREQUENT_RETURN` | `HISTORY` | 40 | allowance 2, base 8, increment 6, max 24 | Settled-or-held returns in the history window, after the first `frequentAllowance` returns |
| `REPEAT_SKU` | `HISTORY` | 40 | base 8, increment 6, max 20 | A later settled-or-held return in that window shares a SKU with an earlier one in the same ordered window |
| `AMOUNT_ANOMALY` | `VALUE` | 20 | base 10, increment 8, max 18, prior minimum 3, multiple 2 | The candidate is settled-or-held inside the history window, at least 3 earlier completed refunds exist for the customer, and the amount is ≥ twice their median. The median uses every earlier completed refund, not only those inside 90 days. Even count: half-up mean of the two middle values, then half-up to two decimals. |
| `SPLIT_SEQUENCE` | `SEQUENCE` | 48 | base 24, increment 16, max 40, piece below 200, sum 200, detection 30 minutes, lifetime 7 days | Settled-or-held amounts that are positive and strictly under 200. Walking forward, a candidate claims the unconsumed pieces in the 30 minutes ending at its evidence time, inclusive. If that sum is ≥ 200, the candidate is an occurrence and those pieces are consumed. Occurrences older than 7 days are dropped. |
| `DENIED_RETRY` | `ATTEMPT` | 48 | base 12, increment 12, max 24, window 7 days | A later attempt follows an earlier `DENIED` return for the same customer, and the later evidence time is within 7 days after the denial and inside the window ending at evaluation |
| `CORRELATED_HISTORY_VALUE` | `CORRELATION` | 16 | 10 | A return contributed to both `HISTORY` and `VALUE` |
| `CORRELATED_HISTORY_SEQUENCE` | `CORRELATION` | 16 | 8 | A return contributed to both `HISTORY` and `SEQUENCE` |

`FREQUENT_RETURN` and `REPEAT_SKU` share the history family cap, so they are reduced together.

### Employee indicators

Attributed to the employee who opened the return.

| Code | Family | Cap | Defaults | Fires when |
| --- | --- | --- | --- | --- |
| `TENDER_DIVERGENCE` | `TENDER` | 48 | base 12, increment 8, max 24, window 7 days | Settled-or-held, sale tender `ORIGINAL_CARD`, refund tender `CASH` or `STORE_CREDIT`, evidence time inside the rolling 7 days |
| `CASHIER_VELOCITY` | `VELOCITY` | 12 | allowance 4, base 4, increment 2, max 8 | `COMPLETED` returns whose evidence time falls on the evaluation instant's calendar day in `possim.exposure.zone` (JVM default when the property is empty). The day starts inclusive and the next midnight is exclusive. The first `velocityAllowance` completions do not score. |
| `DENIED_RETRY` | `ATTEMPT` | 48 | same as the customer retry | Only when the current sale has no customer. A later anonymous return follows a denial of the same original sale. |
| `CORRELATED_TENDER_VELOCITY` | `CORRELATION` | 16 | 16 | A return contributed to both `TENDER` and `VELOCITY` |

The employee-day used here is the exposure zone. The agent's `cashierCompletedReturnsToday` is a different count: completed returns by open time (`occurredAt`) on the JVM-default local date. The two disagree when the zone is set, and they can disagree when a return is opened and authorized on different days.

### Bands and the recommendation

Each scope score is banded on its own. Defaults: `elevatedAt` 20, `managerAt` 40, `highPriorityAt` 70.

| Score | Band |
| --- | --- |
| 0–19 | `NORMAL` |
| 20–39 | `ELEVATED` |
| 40–69 | `MANAGER_APPROVAL_RECOMMENDED` |
| 70–100 | `HIGH_PRIORITY_REVIEW` |

The recommendation is the highest band among the scopes that exist. A missing customer has no customer band. Two further steps apply, and they do not add points:

- Two or more scopes at least `ELEVATED`, while the highest band is only `ELEVATED`, become `MANAGER_APPROVAL_RECOMMENDED`.
- Two or more scopes at least `MANAGER_APPROVAL_RECOMMENDED`, while the highest is that band, become `HIGH_PRIORITY_REVIEW`.

A single elevated transaction stays elevated. Its cap is below the manager line, and it is not added to a subject score. Two elevated scopes that step the return up to a manager recommendation do not by themselves restrict either subject. A restriction uses the subject's own score. See [Restrictions](restrictions.md).

The evaluation stores both the raw sum and the included score, the policy version, the thresholds, the zone id, and one `behavioural_contributions` row per awarded occurrence.

## Exposure `returna-exposure-v1`

Ceilings are simulator defaults. An amount equal to the limit may settle. A greater projected amount holds the return.

| Subject | Default limit | Window | What is summed |
| --- | --- | --- | --- |
| Customer, when the sale has one | `1000.00` | Rolling 24 hours ending at the evaluation instant, both ends inclusive | Eligible `SETTLED` amounts whose `settledAt` is inside the window, plus `RESERVED` amounts claimed before this reservation, plus this refund once |
| Employee who opened the return | `2000.00` | Calendar day of the evaluation instant in `possim.exposure.zone` | The same rule. The start is inclusive and the next midnight is exclusive. |

Currency is `possim.currency` (default `CAD`). A reservation whose currency does not match the configured currency fails the evaluation. There is no conversion.

A `SETTLED` row with a null `settledAt` is outside every window. The service does not substitute `occurredAt`. A `RELEASED` row contributes nothing. A `RESERVED` row stays in the sum after its claim time leaves the window, because it can still settle. `DENIED`, `IN_PROGRESS`, and `READY_FOR_TENDER` have no open reservation unless a `RESERVED` row is still attached.

The reservation is claimed in the prepare transaction, before the route runs, under the customer-then-employee-then-sale-then-return lock order. A retry of the same return reuses the row. Two concurrent prepares on different returns of the same subject cannot both read the unused capacity: the second waits on the subject lock and then sees the first reservation. Later reservations are not added into an earlier claim, so two in-flight refunds do not each count the other and then both refuse.

A route `APPROVE` over either ceiling becomes `PENDING_MANAGER` with governing reason `STOP_LOSS`. The reservation stays `RESERVED`. `financial_enforcements` stores one snapshot per return. A later manager `APPROVE` settles that return and does not delete the snapshot and does not raise the ceiling. The settled amount then counts toward later exposure.

`ExposureService` has no expiry for an unresolved reservation. A return left in `PENDING_AUTHORIZATION` keeps the claim until `complete` is retried, a quantity check releases it, the route or the engine denies it, or a manager recovers it. The class comment still says there is no cancel operation. Authorization recovery is the implemented release for `PENDING_AUTHORIZATION`. It does not expire a hold by age.

## Decision precedence

`RefundDecisionEngine.decide` always records three reason codes: the route outcome (`ROUTE_APPROVE`, `ROUTE_MANAGER_REVIEW`, or `ROUTE_DENY`), either `STOP_LOSS` or `EXPOSURE_WITHIN_LIMIT`, and one behaviour code.

Behaviour codes: `BEHAVIOUR_SHADOW` in shadow mode; otherwise `BEHAVIOUR_NORMAL`, `BEHAVIOUR_ELEVATED`, `BEHAVIOUR_MANAGER_APPROVAL_RECOMMENDED`, or `BEHAVIOUR_HIGH_PRIORITY_REVIEW`.

The first matching rule wins. The other codes stay on the row.

| Order | Condition | Outcome | Governing reason |
| --- | --- | --- | --- |
| 1 | Route is `DENY` | `DENY` | `ROUTE_DENY` |
| 2 | Route is `MANAGER_REVIEW` | `MANAGER_REVIEW` | `ROUTE_MANAGER_REVIEW` |
| 3 | Projected exposure exceeds a ceiling | `MANAGER_REVIEW` | `STOP_LOSS`. Priority is `HIGH` when enforced behaviour is also `HIGH_PRIORITY_REVIEW`, otherwise `STANDARD`. |
| 4 | Behaviour is `enforce` and the recommendation is `HIGH_PRIORITY_REVIEW` | `MANAGER_REVIEW` | `BEHAVIOUR_HIGH_PRIORITY_REVIEW`, priority `HIGH` |
| 5 | Behaviour is `enforce` and the recommendation is `MANAGER_APPROVAL_RECOMMENDED` | `MANAGER_REVIEW` | `BEHAVIOUR_MANAGER_APPROVAL_RECOMMENDED`, priority `STANDARD` |
| 6 | Otherwise | `APPROVE` | `ROUTE_APPROVE` |

Shadow mode never takes rules 4 or 5. An elevated score in either mode does not hold the return.

When restrictions are `enforce`, `RefundDecisionService` runs after this verdict:

- A route denial stays a denial. A behavioural qualification on that decision can still be recorded.
- An `APPROVE` that would settle, while an existing restriction blocks the amount or this decision is about to create or reactivate one, becomes `MANAGER_REVIEW` with governing reason `SCOPE_RESTRICTED`.
- An existing hold keeps its governing reason and gains `SCOPE_RESTRICTED` when the row itself blocks.
- A live grant can turn a route `APPROVE` that the engine would hold for a covered stop-loss or behavioural reason back into `APPROVE`, governing reason `AUTHORIZATION_WITHIN_GRANT`. The original codes stay. A grant does not cover a route `DENY` or a route `MANAGER_REVIEW`. Coverage rules are in [Restrictions](restrictions.md#what-a-grant-may-override).

The refund decision row copies the scores, limits, windows, policy versions, and reason list. A later configuration change does not rewrite it. Manager approval does not delete it. Hibernate cascades a delete of the return onto the decision and the behavioural evaluation. The API does not delete a settled return.

## What this engine does not do

- It does not read stored POS events. [POS events](api/pos-events.md) keeps the [catalog](api/frontend-events.md) as client-reported evidence. A stored event is not a score input.
- It does not score denied or in-progress baskets as customer history except through `DENIED_RETRY`.
- It does not treat the sale's store or register as the workstation that performed the return. Both are copied from the sale.
- It does not run `returna-policy-v1`. That policy runs only in the agent, and only when the route is `returna`. Its points and its deny-at-80 rule are a route proposal. This engine can tighten that proposal. It does not let the agent override a ceiling, an enforced behavioural hold, or an active restriction.
- The design in [Fraud risk engine design](fraud-risk-engine.md) describes a different policy, `returna-policy-v2`, and a different scope state machine. Those sections are not this implementation.
