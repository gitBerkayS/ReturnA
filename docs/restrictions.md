# Persistent restrictions

Policy version `returna-restriction-v1`. Enforcement is off by default. A signed-in manager can grant a bounded resumption for one scope. The session does not clear the row. The grant does not erase the score, the exposure, or the first-cycle evidence, and it does not raise a configured ceiling.

A restriction is one row for one customer or one employee. It is not a hold on a single return. A held return stays `PENDING_MANAGER` with its reservation `RESERVED` until a manager approves or denies that return. Authorizing the scope does not settle it. A lower later score and an expired exposure window do not clear the row. After a grant, a later qualification the grant does not cover opens the next cycle on the same row and the scope blocks again.

## What is restricted

Only `CUSTOMER` and `EMPLOYEE`. The sale's store and register are copied onto the return and are not restriction subjects. There is no store-wide or global restriction.

A subject is restricted only for its own signal.

| Condition | Current return | Future operations | Subject |
| --- | --- | --- | --- |
| Route `DENY` | `DENIED`. Reservation `RELEASED`. | None from the denial itself. | None |
| Route `MANAGER_REVIEW` alone | `PENDING_MANAGER`. Reservation `RESERVED`. | None. A manager `APPROVE` can still settle this return. | None |
| Customer score `>= managerAt`, behaviour and restrictions both `enforce` | Held when the recommendation says so. The denial stays a denial. | Customer scope blocked. | That customer. Reason `BEHAVIOUR_HIGH_PRIORITY` when the customer's own score is `>= highPriorityAt`, otherwise `BEHAVIOUR_MANAGER_THRESHOLD`. |
| Employee score `>= managerAt`, same modes | Same. | Employee scope blocked. Another employee is not blocked by this row. | That employee. Same reason rule, from the employee's own score. |
| Both subjects independently at `managerAt` | The return recommendation may step up to high priority. | Both scopes blocked. | Each subject, using that subject's own score for the reason. A subject that is only elevated is not restricted. |
| Two elevated scopes that step the return up to a manager hold | This return is held. | None. | None. The transaction score is not a subject. |
| Customer ceiling exceeded and the route is not `DENY` | `PENDING_MANAGER`, `STOP_LOSS`, reservation `RESERVED`. | That customer blocked. | Customer. Reason `STOP_LOSS`. |
| Employee ceiling exceeded and the route is not `DENY` | Same, for the employee ceiling. | That employee blocked. | Employee. Reason `STOP_LOSS`. |
| The same subject is both at `managerAt` and over its own ceiling, and the route is not `DENY` | Held. Governing reason stays the decision engine's reason. | That subject blocked. | Reason `BEHAVIOUR_AND_STOP_LOSS`. |
| Ceiling exceeded and the route is `DENY` | `DENIED`. Reservation `RELEASED`. | No financial restriction. A behavioural qualification on that same decision is still recorded. | Financial: none. Behavioural: the subject whose own score reached `managerAt`. |
| Validation failure, operational failure, HTTP retry, missing customer | No restriction from that fact. | None. | A missing customer skips the customer scope and does not restrict the employee for the absence. |
| Behavioural shadow recommendation | Score is stored after settlement and is not an authorization input. | No behavioural restriction, even when restriction enforcement is on. | Stop-loss can still restrict the subject whose ceiling was exceeded. |
| An active restriction already exists, or a grant is expired, exhausted, or too small | An `APPROVE` that would otherwise settle becomes `PENDING_MANAGER` with governing reason `SCOPE_RESTRICTED`. A denial stays a denial. An existing hold keeps its governing reason and adds `SCOPE_RESTRICTED` when the row itself blocks. | The existing row is not replaced by a second row. | The subject that already has the row. |
| A live grant covers the restriction reason and the refund amount, and the route is `APPROVE` | The return can settle. Governing reason `AUTHORIZATION_WITHIN_GRANT`. The original reason codes stay. The grant's remaining amount is reduced by the refund total. | Later refunds can settle only while the grant is unexpired and the remaining amount covers them. | That scope only. The other scope is unchanged. |

`managerAt` and `highPriorityAt` are the behavioural policy's own thresholds (defaults 40 and 70). This policy does not add a score and does not change the weights. Repeated manager reviews are not a second counter. Repeated activity is already inside the behavioural score.

The first qualifying decision creates the row and cycle 1. While that cycle is `ACTIVE`, a later qualification does not rewrite it and does not append another `CREATED` event. After the cycle is `AUTHORIZED`, a new reason the grant does not cover increments the cycle, sets the state back to `ACTIVE`, and appends `REACTIVATED`. The first-cycle reason, score, exposure snapshot, and `CREATED` event stay.

## Configuration

| `possim.behaviour.enforcement` | `possim.restriction.enforcement` | Effect |
| --- | --- | --- |
| `shadow` | `off` | Current behaviour. Scores after settlement. No restriction rows. |
| `enforce` | `off` | The current return can be held. No restriction rows. A manager can still approve that return. |
| `shadow` | `enforce` | Financial restrictions only. Shadow recommendations do not create behavioural restrictions. |
| `enforce` | `enforce` | Behavioural and financial restrictions, under the table above. |

Any other restriction value prevents startup. A blank policy version does the same. `shadow` together with restriction `enforce` is valid. Do not enable `enforce` by editing a threshold. Bump `possim.restriction.policy-version` when the trigger rules change. The version and the thresholds used are stored on the row.

## Stored row

`operational_restrictions` has one row per `(scope_type, subject_id)`. States are `ACTIVE` and `AUTHORIZED`. Expiry and a zero remaining amount stay `AUTHORIZED` and block until a new decision or a reactivation. Columns keep the first-cycle reason, the triggering return, the refund decision, the subject's behavioural score and band, the exposure snapshot, the currency, the behaviour, exposure, and restriction policy versions, `manager_at`, `high_priority_at`, and `created_at`. Those evidence columns are not overwritten. Mutable columns are the cycle (starting at 1), the current reason, the action sequence, and the live grant: authorized amount, remaining amount, authorized-at, expires-at, decision, justification, and authorizing employee.

`restriction_events` is append-only: `CREATED`, `REACTIVATED`, `AUTHORIZED`, `MAINTAINED`, `CONSUMED`. Activity dedup keys include the cycle or the action sequence so a later cycle does not collide with the first:

- `restriction:{SCOPE}:{subjectId}:cycle:{cycle}` for activation and reactivation
- `restriction:{SCOPE}:{subjectId}:cycle:{cycle}:grant:{sequence}` for a grant
- `restriction:{SCOPE}:{subjectId}:cycle:{cycle}:maintain:{sequence}` for maintain
- `restriction:{SCOPE}:{subjectId}:cycle:{cycle}:seq:{sequence}:return:{returnId}` for consumption

Those activity types are not behavioural evidence. A grant does not reset the behavioural score. Settled amounts still count as exposure.

The row survives a restart on the durable database. It is not deleted when the score falls or the window ends.

## Enforcement

Checks run in the services that mutate or settle a return, including a direct service call. HTTP filters are not the check.

Blocked while a relevant scope is `ACTIVE`, or `AUTHORIZED` but expired, exhausted, or smaller than the refund, when enforcement is on:

- `POST /api/v1/returns` when the sale's customer or the authenticated employee is restricted.
- Add, update, and remove a return item.
- `PUT /api/v1/returns/{returnId}/tender`.
- `complete` of a `READY_FOR_TENDER` return, before a reservation is claimed.
- A later `complete` of a `PENDING_MANAGER` return. The body is `SCOPE_RESTRICTED` rather than the generic waiting-for-manager or stop-loss body.
- Manager `APPROVE`. The return stays `PENDING_MANAGER` and the reservation stays `RESERVED`.
- Associating, replacing, or clearing the returning customer. The return's association stays as it was.

The check uses the purchaser copied onto the return, the returning customer when one is set, the sale's customer, and the proposed returning customer when the call is an association. It also uses the employee who opened the return and the authenticated actor. Customers are checked in ascending id, then employees in ascending id. Another employee cannot finish a restricted customer's return or a restricted employee's open return. Removing the returning customer does not drop that customer from the check. These checks run for the life of the return: item edits, tender selection, association, `complete`, and manager `APPROVE`. An expired grant and a grant with too little remaining amount block. Settlement consumes every distinct live grant that permitted it, including the returning customer's, by the refund total. A customer who is both purchaser and returning customer is consumed once. A hold, a denial, and a `complete` that stops before settlement do not consume. Exposure is still reserved and settled on the purchaser copy only.

Still allowed:

- Login, logout, and `GET /api/v1/auth/me`.
- Public sale lookup.
- Reading a return, its items, and the manager's held-return list.
- Manager `DENY`, which releases that return's reservation and does not clear an unrelated restriction.
- Opening, editing, and tendering a return while every applicable grant is unexpired and still has remaining amount. Those edits do not consume a grant. Settlement consumes each distinct applicable grant.
- `complete` of a `READY_FOR_TENDER` return whose total is within every applicable live grant, and whose route `APPROVE` is not held by an uncovered condition.
- `GET /api/v1/restrictions` for a manager.
- Stubs that return `501`. They do not mutate, and they are not restriction checks.

A `complete` that is already `PENDING_AUTHORIZATION` is not rejected in the prepare step. The route is allowed to finish. Apply settles only when the version still matches, the status is still `PENDING_AUTHORIZATION`, and every applicable restriction is covered by a live grant. Otherwise it holds the return and the reservation stays `RESERVED`. A return recovered to `CANCELLED` is not settled by a late route response. A manager `DENY` releases a held return. It does not cancel a settled refund.

If the restriction insert fails, the decision transaction rolls back. The return stays `PENDING_AUTHORIZATION`, the reservation stays `RESERVED`, and neither the decision nor the restriction is committed. A later `complete` can retry. The failure is recorded as `RESTRICTION_PERSISTENCE_FAILED`.

## Lock order

While enforcement is off, settlement still locks every relevant customer, the opener, the sale, and the return. Item edits lock the sale and then the return. Customer association uses the full order even when enforcement is off, so it cannot deadlock with settlement.

While enforcement is on, creation, item edits, tender changes, `complete`, customer association, and manager decisions lock every relevant customer in ascending id, then every involved employee id in ascending order (opener and actor), then the sale, then the return. Relevant customers are the purchaser copied onto the return, the sale's customer, the returning customer, and a proposed returning customer. The restriction row is written inside the settlement transaction that already holds those locks. A scope decision locks only that subject and does not lock the return. Recovery of an abandoned authorization uses the full order, so it cannot commit beside settlement. The unique key on `(scope_type, subject_id)` is the backstop. A unique violation rolls the decision back. It is not caught and ignored.

The customer ids are read before those locks. After the return lock, the return is refreshed. If the purchaser copy or the returning customer is no longer that id, the call stops with `409` and message `The return customer changed before this operation could continue`. It does not reserve or decide against the stale identity.

## API

A blocked mutation is `409`. The body is not the Spring error envelope:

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

`scope` is `CUSTOMER` or `EMPLOYEE`. The first hit is reported, customer before employees. `state` is `ACTIVE`, or `AUTHORIZED` when a grant exists but cannot cover the operation. `restrictionId` is present for a manager and omitted for a cashier. Scores, exposure amounts, evidence, and other subjects are not in this body. `retryable` is false. Calling the same operation again does not clear the row.

A `complete` that is allowed to finish and is then held is still HTTP `200`. The return `status` is `PENDING_MANAGER`. That includes a restriction created by the decision and a restriction that appeared while the route was in progress. Do not treat HTTP `200` as settlement. Settlement is `status` `COMPLETED`.

`GET /api/v1/restrictions?scope=CUSTOMER&subjectId=4` requires `MANAGER`. A cashier receives `403`. A missing or unknown scope is `400`. A scope with no active row:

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

A row adds `restrictionId`, `state`, `reason`, `policyVersion`, `createdAt`, and `cycle`. `reason` is the current cycle. `restricted` and `managerApprovalRequired` are true when the scope currently blocks. `canProceed` is true when there is no row, or when the grant is unexpired and still has some remaining amount. It says the scope can accept further work. It does not say that a particular refund amount will settle; a refund larger than the remaining amount is still `SCOPE_RESTRICTED`. A row also returns `actionSequence`. A live grant returns `decision`, `authorizedAmount`, `remainingAmount`, `authorizedAt`, `expiresAt`, `authorizedBy`, and `justification`. The reason is one of `BEHAVIOUR_MANAGER_THRESHOLD`, `BEHAVIOUR_HIGH_PRIORITY`, `STOP_LOSS`, and `BEHAVIOUR_AND_STOP_LOSS`. The response does not include scores or exposure amounts. A cashier receives `403` on `GET /api/v1/restrictions/{restrictionId}` as well.

## What a grant may override

A grant is one amount, one scope, one cycle, and one expiry (`possim.restriction.authorization-ttl`, default 30 minutes). The server writes `authorizedAt` and `expiresAt`. The amount cannot exceed `possim.restriction.authorization-max-amount` (default `2000.00`). That cap is not added to either exposure ceiling.

While the grant is live, a route `APPROVE` whose only hold is a covered restriction condition can settle, and the remaining amount decreases by the full refund total. Covered means:

- the same reason covers itself
- `BEHAVIOUR_AND_STOP_LOSS` covers `STOP_LOSS`, `BEHAVIOUR_MANAGER_THRESHOLD`, and `BEHAVIOUR_HIGH_PRIORITY`
- `BEHAVIOUR_HIGH_PRIORITY` covers `BEHAVIOUR_MANAGER_THRESHOLD`

Stop-loss does not cover behaviour. A manager-line grant does not cover high priority or a combined reason. A grant does not cover a route `DENY` or a route `MANAGER_REVIEW`. It does not cover a transaction-level step-up that qualified no subject. It does not cover another customer's or employee's row. Quantity, tender, a positive total, terminal statuses, currency, and the rule that the opener cannot approve their own return stay mandatory.

One live grant does not accept another amount. A request that names the current action sequence while the grant is still usable is `409` with message `This restriction cycle already has an authorization`. After expiry, or after the remaining amount is zero, a request that names the current action sequence replaces the remaining amount on the same cycle. It does not add to the old amount. Each replacement is a new `AUTHORIZED` event. A retry of the request that created the current grant does not add capacity, and after the grant is exhausted or expired that same request does not create another one. `MAINTAIN` sets the state back to `ACTIVE`, clears the grant fields, and does not delete history. A `MAINTAIN` that names an older action sequence does not clear a newer grant.

## Authorization endpoint

`POST /api/v1/restrictions/{restrictionId}/decisions` requires `MANAGER` and CSRF. The body names the decision, the scope, the subject, the cycle, the `actionSequence` from the restriction read, a justification of at most 1000 characters after trimming, and `authorizedAmount` for `AUTHORIZE`. Trimming removes characters at or below U+0020, so a value that trims to empty is `400` with `A justification is required`. `MAINTAIN` rejects an amount. The justification must also fit in the 4000-character restriction event after JSON escaping. Control characters inside the text expand to six characters each. A value that does not fit is `400` with message `Justification is too long to record`, and the row is unchanged.

The signed-in session is the existing authentication. There is no second factor in this application. The service loads the employee from that session, checks the manager role again, and ignores any employee id in the body. A session by itself does not change the row.

A manager cannot authorize their own employee restriction. A customer id that happens to equal the manager's id is not that case. The request cycle must be the current cycle. The decision locks only that subject, in the same customer-then-employee order as other financial work, and does not lock the return, so it cannot settle one.

A conflict or validation failure is JSON with `status`, `error`, `message`, and `path`. Messages include `A justification is required`, `The restriction action sequence is required`, `The restriction cycle is no longer current`, `The restriction has changed since this decision was read`, `The restriction does not match the requested scope`, `A manager cannot authorize their own employee restriction`, `This restriction cycle already has an authorization`, `Authorized amount is required`, and `Authorized amount exceeds the per-cycle limit`. An unknown restriction is `404`.

## Abandoned authorization

`POST /api/v1/returns/{returnId}/authorization-recovery` requires `MANAGER` and CSRF. The justification has the same 1000-character limit after trimming. A value that trims to empty is `400` with `A justification is required`. After JSON escaping it must fit the 2000-character activity evidence column; otherwise the response is `400` with `Justification is too long to record` and the reservation stays reserved. It applies only to `PENDING_AUTHORIZATION`. It sets that return to `CANCELLED`, releases its reservation, and appends one `AUTHORIZATION_RECOVERED` activity event with dedup key `return:{id}:authorization-recovery`. A second call on an already cancelled return returns the same return and does not append another event.

It does not cancel `COMPLETED`, `DENIED`, or `PENDING_MANAGER`. Those are `409`: `A settled refund cannot be recovered`, `A denied return cannot be recovered`, and `A held return is resolved by a manager decision`. Any other status is `409` with `Return is not waiting on authorization`. Recovery does not clear a restriction and does not release a reservation because it is old. `POST /api/v1/returns/{returnId}/cancel` remains `501`.

Recovery and settlement both lock the return through the full financial lock order. One of them commits. A recovered return is `CANCELLED` with the reservation `RELEASED`. A settled return is `COMPLETED` with the reservation `SETTLED`. The late operation does not produce the other pair.
