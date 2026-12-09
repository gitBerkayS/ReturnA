# Fraud risk engine design

**Status: historical design, not the implemented engine.** The running policies are `returna-behaviour-v1.1`, `returna-exposure-v1`, and `returna-restriction-v1`, documented in [Risk and decision engine](risk-engine.md) and [Restrictions](restrictions.md). Sections below propose a `returna-policy-v2` and scope states that were not built. Several "response today" notes are stale: a manager cannot approve a return they opened, a `PENDING_MANAGER` reservation holds quantity, `CANCELLED` is assigned by authorization recovery, sale lookup requires an employee, and customer search plus purchase history are implemented reads. Where this file disagrees with the source or with the technical reference, those win. Disagreements are listed in [Limitations](limitations.md#documentation-discrepancies).

The later sections are the design for work that is not implemented. Section 1 was written as a description of the system and has not been kept in step with it. Exposure reservation, the two ceilings, reserved sale quantity, activity evidence, and `settled_at` are implemented. `returna-policy-v1` remains the live scorer. None of the provisional numbers below are measured fraud rates.

Labels used below:

- **Verified** — observed in the current POS or agent code and docs.
- **Assumption** — a reading that the code does not state outright.
- **Recommendation** — a proposed rule.
- **Unresolved** — a product or control choice this design does not close.

The engine's job is to limit loss and force an auditable manager decision when the evidence or the exposure crosses a line. A high score is not a finding of fraud. A manager approval is not a finding that the activity was legitimate. Both are decisions, and both stay on the record with the policy version that produced them.

## 1. Existing system and event analysis

### What the system is

**Verified.** PosSim is one Spring Boot service (port 8080, dev profile, in-memory H2 by default) plus an optional stateless agent (`returna-agent`, port 8081, no database). The agent requires `X-Returna-Token`. It has no employee session. The `durable` profile stores the POS database in `./data/possim`. The `demo` profile uses `./data/demo-possim` and turns behaviour and restriction enforcement on. Shipped defaults stay behaviour `shadow` and restrictions `off`. Sales are not created through the API. The dev loader inserts three completed sales. A return is a `RETURN` row linked to one `COMPLETED` `SALE`. Store, register, business date, and customer are copied from that sale at creation. `occurredAt` on the return is `Instant.now()` at creation, not at completion. `settledAt` is set when the refund settles.

Roles are `CASHIER` and `MANAGER`. Any authenticated employee may open and complete a return. Only `MANAGER` may list `PENDING_MANAGER` returns, post a manager decision, read or decide a restriction, or recover `PENDING_AUTHORIZATION`. The signed-in employee is stored on the return. The manager who opened the return cannot `APPROVE` it. That manager can `DENY` it. A manager cannot authorize their own employee restriction.

The client cannot submit a unit price, a refund total, or a tender amount. The refund is `halfUp(quantity × original sale line actualUnitPrice, 2)`. One tender is stored: `CASH`, `ORIGINAL_CARD`, or `STORE_CREDIT`. The type is whatever the client selects. The original sale's tender is on the sale row and is not copied into the agent request.

`possim.tender.authorization-route` chooses the route. The default `local` route returns `APPROVE` with no assessment whenever the return still has lines, a positive total, and a tender type. The `returna` route `POST`s the context to `/api/v1/evaluate`. Connect and read timeouts are both `possim.returna.read-timeout` (default 2s). Any other route name fails the call with 500 after the return may already be `PENDING_AUTHORIZATION`.

`POST /api/v1/returns/evaluate`, `POST` and `PATCH` customer routes, and return cancel are stubs and answer `501`. `PATCH /api/v1/returns/{returnId}` associates an existing returning customer and leaves the purchaser, the price, and the score inputs unchanged. Customer search, profile, purchases, transactions, and activity are reads. POS events are stored as client-reported evidence and do not settle a refund or associate a customer. There is no offline queue, no drawer, no till count, no post-void, and no processor integration.

### Lifecycle that can actually happen

| Step | Who | Persisted effect | Money moves |
| --- | --- | --- | --- |
| `POST /api/v1/auth/login` | Employee | Session. Failed anonymous login has an empty 401 and no stored counter. | No |
| `GET /api/v1/transactions` | Employee | None. Receipt lookup requires an employee. | No |
| `POST /api/v1/returns` | Employee | `IN_PROGRESS` return. Purchaser copied from the sale. Returning customer is null. | No |
| `PATCH /api/v1/returns/{returnId}` | Employee | Sets, replaces, or clears the returning customer while the return is editable and has no `RESERVED` exposure. The purchaser copy is unchanged. | No |
| Add, update, or remove an item | Employee | Allowed only in `IN_PROGRESS` and `READY_FOR_TENDER`. Quantity must be > 0 and within the remaining quantity. | No |
| `PUT .../tender` | Employee | Allowed only in `READY_FOR_TENDER`. Replaces the single tender type and sets the amount to the calculated total. | No |
| `POST .../complete` | Employee | See the sequence below. | Only on `APPROVE` |
| `POST .../manager-decisions` | Manager | `APPROVE` settles. `DENY` stores `DENIED`. One decision per return. Note optional, max 1000 characters. | Only on `APPROVE` |
| `POST .../authorization-recovery` | Manager | `PENDING_AUTHORIZATION` becomes `CANCELLED` and its reservation is released. | No |
| `POST .../restrictions/{id}/decisions` | Manager | Authorizes or maintains one scope. Does not settle a return. | No |

`complete` is two database transactions with the agent call between them. Exposure changes lock the customer when the return has one, then the employee who opened the return, then the original sale, then the return.

Persistent customer and employee restrictions are implemented and disabled by default. A bounded manager grant for one scope is part of that implementation and is described in [Restrictions](restrictions.md). The resume, claim, and `risk-restrictions` design later in this document is not that implementation and is not built.

1. Accept `READY_FOR_TENDER` or `PENDING_AUTHORIZATION`. Reject `COMPLETED`, `DENIED`, `PENDING_MANAGER`, `CANCELLED`, a missing tender, a non-positive total, or a quantity that is no longer returnable. Claim or reuse the exposure reservation, set `PENDING_AUTHORIZATION` when the status was `READY_FOR_TENDER`, flush, and build the context.
2. Call the route outside the transaction.
3. Lock again. Apply the decision only if the version still matches and the status is still `PENDING_AUTHORIZATION`. Re-check quantity. `DENY` releases the reservation and sets `DENIED`. `MANAGER_REVIEW` keeps the reservation and sets `PENDING_MANAGER`. `APPROVE` settles when the amount is inside both ceilings; otherwise it keeps the reservation, sets `PENDING_MANAGER`, and records `STOP_LOSS`. Then store the assessment, if the route returned one.

A quantity failure on the second check releases the reservation, sets the status back to `READY_FOR_TENDER`, does not store the assessment, and returns 409. A version mismatch leaves the status as it is, which can remain `PENDING_AUTHORIZATION`, and returns 409. `complete` may be called again from `PENDING_AUTHORIZATION`.

`APPROVED` exists on the status enum and no route assigns it. `CANCELLED` is assigned by authorization recovery of `PENDING_AUTHORIZATION`. The client sequence is [Frontend integration](api/frontend-integration.md).

Remaining quantity is purchased quantity, minus this return's lines, minus other `COMPLETED` returns, minus lines on other returns whose exposure reservation is `RESERVED`. `DENIED`, `IN_PROGRESS`, and `READY_FOR_TENDER` do not consume quantity unless a `RESERVED` row is still attached. Two open returns may select the same line before either is reserved. The second settlement fails once the first return is `COMPLETED` or still `RESERVED`.

### What the backend can see at `complete`

The agent context contains return id and version, original sale id, sale instant, return instant, customer id or null, store id, employee username, refund total, currency, tender type, and lines. Each line has return line id, original sale line id, SKU, quantity, paid unit price, current catalog price, line refund, reason (`DEFECTIVE`, `CHANGED_MIND`, `WRONG_ITEM`, `DAMAGED`), condition (`NEW`, `OPENED`, `DAMAGED`, `USED`), and `returnRiskCategory` (`HIGH` or `NORMAL`).

The history snapshot is built from other `COMPLETED` returns only:

| Field | Rule |
| --- | --- |
| `customerCompletedReturnCount90d` | Completed returns for this customer with `occurredAt` in the 90 days ending at the return instant, inclusive. `0` when the sale has no customer. Null instants are skipped. |
| `customerSameSkuReturnCount` | Completed returns for this customer, any age, that share a SKU with this return. |
| `customerPriorRefundCount` | Count of those completed returns. |
| `customerMedianRefund` | Median of their refund totals. Even count: half-up mean of the two middle values, then half-up to two decimals. Null when there are none or there is no customer. |
| `cashierCompletedReturnsToday` | Completed returns opened by this employee whose `occurredAt` falls on the return instant's local date in the JVM default zone. |

**Verified gaps in that snapshot.** Denied, held, and in-flight returns are invisible. The cashier day follows the return's open time, not the completion time, and it uses the server zone rather than a store zone. The return's business date is the sale's business date, so it is not a usable window. The acting register is not known: `registerId` was copied from the sale.

**Verified data on the sale that the context omits.** Original tender type and amount, receipt number, sale register, sale business date, employee id and role, and every non-completed return for this customer, employee, or sale.

### Live scoring rule

**Verified.** `returna-policy-v1` adds the points of each matching reason once and caps the sum at 100.

| Code | Points | Fires when |
| --- | --- | --- |
| `HIGH_VALUE` | 15 | Refund total ≥ 200 |
| `SHORT_WINDOW_OPENED` | 25 | Return instant is within 7 days after the sale, inclusive of the boundary, and a line is `OPENED` or `USED`. Missing instants, or a return instant before the sale, skip the rule. |
| `DAMAGED` | 10 | Any line condition or reason is `DAMAGED` |
| `WRONG_ITEM` | 20 | Any line reason is `WRONG_ITEM` |
| `FREQUENT_RETURNS` | 25 | Known customer and 90-day completed count ≥ 3 |
| `REPEAT_SKU` | 20 | Known customer and same-SKU completed count ≥ 1 |
| `NO_CUSTOMER` | 10 | Customer id is null |
| `HIGH_RISK_CATEGORY` | 10 | Any line category is `HIGH` |
| `CASHIER_VELOCITY` | 10 | Cashier completed-return count today ≥ `returna.policy.cashier-returns-today` (default 5) |
| `INSUFFICIENT_HISTORY` | 0 | No customer, no history, or fewer than 3 prior completed refunds |
| `AMOUNT_ANOMALY` | 15 | The insufficient-history condition is false, and the refund is ≥ twice the median |

`INSUFFICIENT_HISTORY` and `AMOUNT_ANOMALY` are mutually exclusive. A sale with no customer receives both `NO_CUSTOMER` and `INSUFFICIENT_HISTORY`.

| Score | Level | Route decision | Return status |
| --- | --- | --- | --- |
| 0–39 | `LOW` | `APPROVE` | `COMPLETED` |
| 40–79 | `MEDIUM` | `MANAGER_REVIEW` | `PENDING_MANAGER` |
| 80–100 | `HIGH` | `DENY` | `DENIED` |

An agent timeout, empty body, blank decision, or unknown decision stores policy `unscored`, score 0, level `MEDIUM`, decision `MANAGER_REVIEW`, reason `AGENT_UNAVAILABLE`. A missing id or a mismatched id or version uses reason `STALE_DECISION` and the same hold. The POS does not approve when it cannot correlate the call.

A later manager decision does not change `assessment.decision`. Quantity is still re-checked under the sale lock on manager `APPROVE`.

### How to classify an outcome

| Class | What it looks like here | Backend response today |
| --- | --- | --- |
| Business-rule violation | Client price, quantity above the remainder, return of a non-completed sale, missing tender, non-positive total, illegal reason or condition | 400 or 409 before a score is stored. Not fraud. |
| Suspicious behaviour | Several v1 reasons on one return; a refund tender that differs from the sale tender; a run of refunds | Point score, only on the `returna` route, only from completed-return history |
| Legitimate exception | Opened item inside a week, a damaged item, a wrong item, an anonymous sale, a high catalog price, a busy cashier | The same points as the suspicious case. v1 cannot tell them apart. |
| Security incident | Public receipt lookup, unauthenticated agent, manager approving a return they opened, CSRF failure | Authentication and CSRF exist. The other three are unhandled. They are not risk-score inputs. |
| Confirmed fraud | A disposition that the loss happened and who committed it | Not representable. `DENIED` is a decision. There is no case, recovery, or outcome label. |

### Controls and gaps

**Verified controls.** Session or HTTP Basic, CSRF on unsafe methods, role check on the two manager routes, server-side price calculation, sale-line linkage, the customer-employee-sale-return lock order, reserved sale quantity, the two exposure ceilings, optimistic `@Version` on the return, fail-closed hold when the agent cannot be correlated, one manager decision row per return.

**Verified gaps that matter to loss.**

- The score describes one attempt. Denied and held attempts never enter the next score. A cashier can open a new return for the same sale after a deny, and v1 scores it as a first look.
- Score ≥ 80 denies the refund with no manager path. Stacked ordinary reasons reach that line. See example B in section 6.
- The `local` route has no behaviour score. It is the default. A route `APPROVE` still stops at the exposure ceiling.
- The agent call requires `X-Returna-Token`. A caller who does not have `possim.returna.shared-secret` cannot submit a decision. A matching `APPROVE` is still the route decision: while behaviour is `shadow` and restrictions are `off`, an approval under both ceilings settles. It cannot override a ceiling, an enforced behavioural hold, or an active restriction.
- The default database is in-memory. Process exit drops assessments, holds, and reviews unless the `durable` profile is used. Starting with behaviour or restriction enforcement on that in-memory database is refused unless `possim.durability.allow-ephemeral-enforcement=true`.
- There is no idempotency key. A second `complete` while the first is still in `PENDING_AUTHORIZATION` calls the route again. The return lock and the version check serialize application for that one return. Two returns are serialized only when they share a customer, employee, or sale.
- A manager note may be absent. Characters at or below U+0020 are trimmed, and a note that trims to empty is stored as null. Manager authentication does not by itself clear a hold; the explicit decision does.
- `NO_CUSTOMER` is a fact about the original sale. Associating a returning customer does not give an anonymous sale a purchaser and does not change that fact. Charging it as cashier behaviour overstates what the cashier did.
- `currentPrice` is sent and is not the refund price. A higher shelf price cannot increase the refund through this API.
- `GET /api/v1/transactions` requires an employee. The sale payload still contains lines and the paid price for any authenticated employee who knows a receipt number or id. It does not contain the customer or the employee. A failed anonymous lookup is not stored.

**Assumption.** One organization, one currency (`possim.currency`, default `CAD`), and one tender line per return. Seed data matches that. The schema does not enforce a single tender in the database; the service keeps one.

## 2. Fraud scenario catalogue

Scenarios use only rows the POS can read. Each one can be a legitimate sequence. Detection confidence is therefore limited on purpose. Dollar figures are CAD. "Exposure" means the refund that would settle if the attempt is approved, not a measured loss.

Browser cases R1–R13 and planned cases P1–P13 in `docs/fraud-cases.md` are replay scripts for a stream this backend does not ingest. They are listed at the end of this section as out of reach. They are not detection rules for this design.

### S1. One high-value return of a recently opened high-risk item

- **Process.** Receipt-backed return, `complete`.
- **Evidence.** Refund ≥ 200, `OPENED` or `USED`, sale instant within 7 days, product `HIGH`. Seed shape: receipt `100001`, Sony headphones, 299.99, category `HIGH`.
- **Why it is suspicious.** The item is valuable, easy to resell, and already opened.
- **Legitimate explanation.** Ordinary remorse inside a normal return window. The backend has no return-window configuration, so "inside 7 days" is not a policy breach.
- **Repetition.** One completed return. v1 already sends this to a manager (15 + 25 + 10 = 50).
- **Exposure.** The line refund, here 299.99. It cannot exceed the price stored on the sale line.
- **Severity / confidence.** Medium severity, low confidence. Condition and category are cashier-entered or catalog data, not an inspection record.
- **Response today.** `returna`: `PENDING_MANAGER`. `local`: settle.
- **Limit.** No record of whether the item was inspected. A single occurrence should be explainable on the assessment and should not, by itself, lock the customer. **Recommendation.**

### S2. Repeat completed returns, including the same SKU

- **Process.** Several settled returns for one customer id.
- **Evidence.** `customerCompletedReturnCount90d ≥ 3` and `customerSameSkuReturnCount ≥ 1`.
- **Why it is suspicious.** The same person is bringing the same merchandise back.
- **Legitimate explanation.** Sizing, a recurring defect, or a household that shares one customer id. The schema has no household key.
- **Repetition.** The 90-day count includes both endpoints. Same-SKU has no time limit. Pending and denied returns do not count.
- **Exposure.** Each return settles independently. v1 adds 25 + 20 = 45 and holds the return that crosses the count, regardless of amount.
- **Severity / confidence.** Low severity at low amounts, low confidence.
- **Response today.** Manager hold on the `returna` route once both predicates are true.
- **Limit.** History and exposure use the sale's customer. The cashier can record a different returning customer. That association is stored and is not a scoring input, and it does not move the purchase. Creating a profile is still `501`. Collusion by inventing customers is not available here.

### S3. Refund large relative to this customer's own median

- **Process.** Settled history of at least three completed refunds, then a larger one.
- **Evidence.** Median present, current total ≥ 2 × median. v1 awards 15 points and does not hold unless other reasons add 25 more.
- **Legitimate explanation.** The earlier refunds were small accessories and this one is a jacket. Seed sales already span 12.50 to 299.99 for the same customer.
- **Repetition.** Median uses all completed refunds, any age, not the 90-day window.
- **Exposure.** The current refund. The rule does not look at the sum.
- **Severity / confidence.** Low. The threshold is a fixed multiple, not a fitted distribution.
- **Limit.** With fewer than three completed refunds the rule does not fire, and `INSUFFICIENT_HISTORY` adds 0. A customer can settle two large refunds with no amount anomaly.

### S4. Refund tender is not the original tender

- **Process.** Tender selection, then `complete`.
- **Evidence.** Sale `tender_lines.type` versus the return tender. Receipt `100002` was `ORIGINAL_CARD`. The return may select `CASH` or `STORE_CREDIT`. The agent is not told the sale tender.
- **Why it is suspicious.** Cash and store credit are easier to redirect than a credit back to the original instrument. `ORIGINAL_CARD` is a label, not a processor token. The POS never contacts a processor.
- **Legitimate explanation.** The store allows a different tender. Nothing in the backend encodes that policy.
- **Repetition.** One selection is weak. The same cashier doing it across many completed returns is the stronger pattern, and today it is not aggregated.
- **Exposure.** The whole refund, because the return has one tender.
- **Severity / confidence.** Medium for `CASH` against `ORIGINAL_CARD`, lower for `STORE_CREDIT`, moderate confidence that the types differ, low confidence that money was diverted.
- **Response today.** None. Any type is accepted.
- **Limit.** No card token, no destination, no split tender. Equality of type is the entire signal.

### S5. Several individually small refunds for one customer in a short time

- **Process.** Two or more `complete` calls on different returns.
- **Evidence.** Same `customer_id`, each refund total strictly under 200, sum of those totals at least 200, `occurredAt` values within 30 minutes. Statuses that represent a real attempt: `COMPLETED`, `PENDING_MANAGER`, `PENDING_AUTHORIZATION`.
- **Why it is suspicious.** Each return misses `HIGH_VALUE`. Together they reach the amount that one return would have flagged.
- **Legitimate explanation.** Two genuine purchases returned in one visit. Seed customer Ada has two sales.
- **Repetition.** The window is the detection condition. A single 199.99 refund is the ordinary value rule, not this one.
- **Exposure.** The sum. Concurrent completes on different sales do not lock each other. **Verified.**
- **Severity / confidence.** Medium, because the amount is real. Confidence stays moderate: the pattern matches ordinary same-day returns.
- **Response today.** Each return is scored alone. Two clean 150 refunds both settle on either route.
- **Limit.** No customer id means the pattern has no subject. Do not group anonymous sales into one bucket.

### S6. Cashier volume, then a divergent tender

- **Process.** Completed returns opened by one employee on one JVM-local date, plus S4 on the attempt being authorized.
- **Evidence.** `cashierCompletedReturnsToday ≥ 5`, and this attempt's tender differs from an `ORIGINAL_CARD` sale toward `CASH` or `STORE_CREDIT`.
- **Why it is suspicious.** Volume alone is a busy desk. Volume plus cash against a card sale is the employee-facing pattern this data can support.
- **Legitimate explanation.** A scheduled return desk, and a permitted tender change.
- **Repetition.** The count includes only `COMPLETED` returns, attributed by open time. Five bottle returns and five headphone returns look the same to v1, which adds 10 points either way.
- **Exposure.** Sum of that employee's completed and in-flight refunds for the local day. Not computed today.
- **Severity / confidence.** Medium when both predicates are true. Low when only the count is true.
- **Response today.** Plus 10 points for the count. No tender check. No employee lock. The employee can start another return immediately after a deny.
- **Limit.** No schedule, so "on shift" is "this server's local date". The register on the return is the sale's register.

### S7. Same purchased units claimed twice

- **Process.** Two returns, one original sale line.
- **Evidence.** `original_sale_line_id` shared. Statuses show which claim settled.
- **Why it is suspicious.** It is the duplicate-refund shape.
- **Legitimate explanation.** A double submit, or a second cashier who did not know a return was open.
- **Repetition.** The second `apply` fails the remaining-quantity check if the first is `COMPLETED`.
- **Exposure of a successful double settlement.** Zero under the current lock, for a single sale. **Verified.**
- **Severity / confidence.** The control worked. Do not award fraud points to the loser. A 409 is not a confession.
- **Gap.** The losing attempt is not stored. `PENDING_MANAGER` does not hold the units, so the race is "who is approved first", not "who asked first".
- **Response.** Keep the lock. **Recommendation:** reserve the held return's quantity so the other approval cannot take the units.

### S8. A denied or held return is reopened as a new return

- **Process.** Terminal `DENIED`, or a manager `DENY`, then `POST /returns` on the same sale.
- **Evidence.** Other `RETURN` rows with the same `original_transaction_id` and status `DENIED`, or a `manager_reviews.decision` of `DENY`, inside 7 days.
- **Why it is suspicious.** The first decision is being walked around by a new id.
- **Legitimate explanation.** The condition code was wrong and the cashier corrected it. A manager deny of a 200 refund followed by a 20 refund of a different line is a different fact.
- **Repetition.** v1 ignores every non-completed row, so the retry scores as if the deny never happened.
- **Exposure.** The new refund, if it settles. The denied amount is not a loss.
- **Severity / confidence.** Low on the first retry, higher on a second retry of a similar total. Confidence is limited because the reason codes are cashier-entered.
- **Response today.** The new return is a normal `complete`.

### S9. Manager settles a return they opened

- **Process.** `manager-decisions` when `return.employee_id` equals the caller.
- **Evidence.** Both ids are on the row at decision time.
- **Why it is a problem.** It is a missing separation of duties, not a statistical anomaly. One demo manager and one demo cashier hide it.
- **Legitimate explanation.** A manager working the register, then a second manager is unavailable. The seed data has exactly one manager.
- **Exposure.** The refund being approved.
- **Severity / confidence.** High as a control failure. It does not prove theft.
- **Response today.** Allowed. The role check passes.
- **Recommendation.** Reject the decision. Do not convert it into points.

### S10. The same manager repeatedly releases the same cashier or customer

- **Process.** Several `APPROVE` reviews by one manager for one employee or one customer.
- **Evidence.** `manager_reviews` joined to the return's employee and customer. The join is possible. Nothing reads it.
- **Legitimate explanation.** That manager is the only person on duty. **Verified** for the dev seed: one `MANAGER` account.
- **Exposure.** The sum of the approved refunds.
- **Severity / confidence.** The pattern is the right audit question and a weak accusation. Blocking the only manager would stop the store.
- **Recommendation.** Record it. Do not hard-stop when the directory contains fewer than two managers. **Unresolved** once a second manager exists: require the other manager for the next release. See section 6.

### S11. Agent outage or a mismatched decision

- **Process.** `complete` while the agent is down, slow, empty, or answering for another id or version.
- **Evidence.** Reason `AGENT_UNAVAILABLE` or `STALE_DECISION`, policy `unscored`, score 0.
- **Why it matters.** Fail-closed is correct. Treating the hold as behavioural risk is not. The score is 0 and the level is `MEDIUM`, so a later reader cannot tell a timeout from a medium-risk customer without reading the reason code.
- **Exposure.** The in-flight refund. It is not settled. It also is not reserved, so a second return can settle the same units while this one sits in `PENDING_MANAGER`.
- **Response today.** Hold. `complete` is then rejected with "waiting for manager review" until a person decides.
- **Recommendation.** Keep the hold. Store it as an operational reason with no behaviour points. Reserve the quantity for the duration of the hold.

### S12. Stacked ordinary reasons cross the deny line

- **Process.** One `complete` on the `returna` route.
- **Evidence.** Point sum ≥ 80. A concrete combination is in example B: anonymous sale, refund 200, opened within 7 days, `WRONG_ITEM`, category `HIGH`.
- **Why it is not confirmed fraud.** Every input is a reason code, a catalog flag, a missing customer on the sale, or an amount. Any one of them is common.
- **Legitimate explanation.** A full-price return of a defective high-risk item from a sale that never captured a customer.
- **Exposure.** The refund is refused. The false-deny is the loss of a legitimate refund, not a cash loss. That is still a bad control.
- **Response today.** `DENIED`, no manager path. `assessment.decision` stays `DENY`.
- **Recommendation.** Stop denying on score. Hold for a manager instead.

### S13. Configuration skips the scorer

- **Process.** `possim.tender.authorization-route=local`, the default.
- **Evidence.** `complete` returns `COMPLETED` and `assessment` null for every return that passes validation.
- **Why it matters.** Every scenario above is invisible, including a later restriction if the restriction is implemented only inside the agent.
- **Response.** **Recommendation:** exposure limits, quantity reservation, separation of duties, and an active scope restriction are applied in `TenderService.apply` for every route. The route may propose `APPROVE`. The POS may tighten that to a hold. The POS may not loosen a hold or a deny into an approval.

### What this backend cannot detect

Do not add rules for these until the missing record exists. Inventing the predicate would label guesses as evidence.

| Suspected activity | Missing record |
| --- | --- |
| Blind return after a failed receipt lookup (R1, R3, R9, R10, R12) | Every return requires a completed sale. There is no unverified tender path. |
| Receipt presented under a second customer (R7) | Customer is copied from the sale and cannot be changed. |
| Cross-register retry (R8) | The return stores the sale's register, not the register that performed the return. |
| Price raised above the amount paid (R5, P8) | Client prices are rejected. The refund uses the sale line. |
| Drawer opened, then a cancelled basket (R6, P6) | No drawer event and no cancel implementation. `CANCELLED` is unused. |
| Refund amount changed between tender press and completion (R13) | The server recomputes the amount. The client total is rejected. |
| Card refunded to a different instrument token (P10) | Tender type only. No token. |
| Used, non-defective goods (P11) | `USED` is a cashier-entered condition, not an inspection. |
| Refund after a stolen-tender purchase (P12) | No processor fraud flag. |
| Refund without merchandise intake (P13) | No receiving record. |
| Post-void, markdown collusion, till shortage, paid-out (P3–P7) | No sale-entry API, no void, no till. |
| Employee schedule or acting store | Not stored. Store id is copied from the sale. |

Search text, PINs, raw card numbers, and barcodes are withheld even in the browser catalog. They must not be added to the risk engine.

## 3. Risk and stop-loss matrix

Three different quantities:

| Quantity | Meaning | Unit |
| --- | --- | --- |
| Behaviour score | How much suspicious evidence this attempt shows, after family caps | Integer points, cap 100 |
| Financial exposure | Refunds that are settled or reserved for a subject inside a window, plus this attempt | Money in `possim.currency` |
| Stop-loss | The exposure a subject may carry before the next settlement is held | Money |

A hard security or business-rule violation is refused or held with no dependence on the score. Points are not added for it.

### Where each limit sits

| Subject | What is limited | Why this subject |
| --- | --- | --- |
| This return | Settlement of this basket | Already the hold scope. A single return cannot refund more than the sale line prices. |
| Original sale line | Quantity and refundable amount, including holds | Stops two approvals consuming one purchase. The sale lock already serializes this. |
| Customer, when `customer_id` is present | Exposure and repeated review | The only stable party on the buyer's side. Absent when the sale has no customer. Those attempts score `NO_CUSTOMER` on the transaction and accumulate on the employee only. |
| Employee who opened the return | Exposure, velocity, tender pattern, self-approval | The only stable party on the staff side. |
| Store | None in this design | The stored store is the sale's store. A store lock would stop every register because one copied id looked busy. |
| Register | None in this design | The stored register is the sale's register. Using it would attribute the return to the wrong workstation. |
| Global | None | A process-wide score hides which party to unlock. |

**Assumption.** Currency is a single configured code. Exposure is never converted. A change of `possim.currency` under an existing database would mix units. **Recommendation:** refuse to evaluate when the return currency differs from the currency stored on an open reservation.

### Provisional limits

These are starting values for a simulator whose largest seeded sale line is 299.99 and whose largest seeded sale is 399.98. They are **not** loss statistics. Changing them is a policy-version change, not a silent edit.

| Limit | Value | Window | What counts | What happens at the line |
| --- | --- | --- | --- | --- |
| Customer exposure | 1000.00 | Rolling 24 hours ending at the evaluation instant, server clock | `COMPLETED` refunds in the window, plus `PENDING_AUTHORIZATION` and `PENDING_MANAGER` reservations, plus this attempt if it is not already reserved. `DENIED`, `IN_PROGRESS`, and `READY_FOR_TENDER` count as zero. | Hold this return. Move the customer scope to `MANAGER_APPROVAL_REQUIRED`. |
| Employee exposure | 2000.00 | JVM-local calendar day of the evaluation instant | Same statuses, attributed to the employee on the return | Hold this return. Move the employee scope to `MANAGER_APPROVAL_REQUIRED`. |
| Split pattern | Sum ≥ 200.00 while each piece is < 200.00 | 30 minutes, both endpoints, by return `occurredAt` | Same pending and completed statuses, same customer, this attempt included, each total strictly under 200 | Hold this return. Do not lock the customer on the first occurrence. |
| Behaviour score | 40 holds, 25 records elevated, 80 does not deny | This attempt only | Family-capped points in section 4 | Hold the return. Leave the scope alone. |
| Repeated review | 2 review outcomes | 7 days | Returns for that customer or that employee whose stored decision was `MANAGER_REVIEW` for a behavioural, split, exposure, or employee-pattern reason. Operational agent holds do not count. | The second one also locks that scope. |

Why 1000 and 2000. A single legitimate headphone return is 299.99 and must fit under the customer ceiling with room for a second ordinary return. 1000 is about three such refunds in a day, or one jacket sale (399.98) twice, before a person has to look. 2000 lets one cashier settle a busy morning of ordinary refunds and still stops a day built from high-value cash refunds. Five returns, the live velocity count, is the wrong ceiling: five water bottles are 62.50 and five headphones are 1499.95. The count stays a score input. The money is the stop-loss.

Why pending counts. Otherwise two concurrent 600 refunds on different sales each see a zero balance and both settle at 1200. The reservation is written in the same transaction that takes the scope lock, before the decision is returned.

Why `IN_PROGRESS` does not count. An open basket is not a settlement attempt. Counting it would let a cashier exhaust a customer's limit by abandoning drafts. `complete` is the moment of reservation.

Why the split line is 200. That is the live `HIGH_VALUE` constant. The pattern exists to stop a sequence of refunds from staying under a flag a single refund of the same total would have raised. It is not a second copy of the 1000 ceiling. Two 150 refunds are under the ceiling and over the split line. Two 12.50 refunds are under both.

**Unresolved.** Whether 200, 1000, and 2000 should be store settings. Nothing in the schema stores a per-store policy. Until that exists they live in the versioned policy, next to the point weights.

### Hard violations

Refused regardless of score, route, or resume budget:

| Condition | Response |
| --- | --- |
| Client-supplied price or tender amount | 400, as today |
| Quantity above the remaining amount, counting reserved holds | 400 or 409, as today |
| Return not linked to a completed sale, empty basket, missing tender, non-positive total | 409, as today |
| `complete` or a second manager decision in a terminal or already-held status | 409, as today |
| Manager decision on a return this manager opened | **Recommendation:** 403, code `SEPARATION_OF_DUTIES`. The hold stays. |
| Currency mismatch against an open reservation | **Recommendation:** 409, no settlement |

A lost quantity race is this table, not a point rule.

## 4. Anomaly weights and thresholds

**Recommendation.** Policy id `returna-policy-v2`. Weights are provisional. v1 weights stay in the agent until v2 is selected. Family caps stop one story, told by several reason codes, from buying a manager review alone.

| Code | Family | Points | Primary scope | Change from v1 | Fires when |
| --- | --- | --- | --- | --- | --- |
| `HIGH_VALUE` | `VALUE` | 10 | Transaction | Was 15 | Total ≥ 200 |
| `AMOUNT_ANOMALY` | `VALUE` | 15 | Customer | Same points | Same predicate as v1. If both value codes fire, keep this one and drop `HIGH_VALUE`. |
| `SHORT_WINDOW_OPENED` | `CONDITION` | 10 | Transaction | Was 25 | Same 7-day predicate |
| `DAMAGED` | `CONDITION` | 5 | Transaction | Was 10 | Same, once per return |
| `WRONG_ITEM` | `CONDITION` | 10 | Transaction | Was 20 | Same |
| `FREQUENT_RETURNS` | `HISTORY` | 15 | Customer | Was 25 | Same, ≥ 3 in 90 days |
| `REPEAT_SKU` | `HISTORY` | 15 | Customer | Was 20 | Same, ≥ 1 completed return sharing a SKU |
| `NO_CUSTOMER` | `IDENTITY` | 10 | Transaction | Same points. Not copied onto the employee ledger. | Sale has no customer |
| `HIGH_RISK_CATEGORY` | `ITEM` | 5 | Transaction | Was 10 | Any line `HIGH` |
| `CASHIER_VELOCITY` | `VELOCITY` | 10 | Employee | Same | Completed count today ≥ configured threshold, default 5 |
| `ATTEMPT_REPEAT` | `VELOCITY` | 15 | Customer if present, otherwise employee | New | ≥ 2 other returns in 7 days for the same sale or the same customer, status `DENIED` or manager decision `DENY` |
| `TENDER_DIVERGENCE` | `TENDER` | 20 | Employee | New. Needs the sale tender on the context. | Sale tender is `ORIGINAL_CARD` and the refund tender is `CASH` or `STORE_CREDIT` |
| `INSUFFICIENT_HISTORY` | None | 0 | None | Same | Explanatory. Never enters a sum. |

Family caps, applied after the value-code reduction:

| Family | Cap | Alone versus the hold line of 40 |
| --- | --- | --- |
| `VALUE` | 15 | Cannot hold |
| `CONDITION` | 25 | Cannot hold. Two or three condition codes sum, then the cap cuts them. |
| `HISTORY` | 25 | Cannot hold. Frequent plus repeat is 25, not 30. |
| `IDENTITY` | 10 | Cannot hold |
| `ITEM` | 5 | Cannot hold |
| `VELOCITY` | 25 | Cannot hold. Velocity plus attempt repeat is 25. |
| `TENDER` | 20 | Cannot hold |

The cap is the maximum contribution of that family. It is also the minimum of "zero" when the family did not fire. There is no negative weight.

Cross-family addition is how correlated signals accumulate. History 25 plus value 15 is 40. Tender 20 plus velocity 10 is 30 on the score, and the separate employee-pattern predicate in section 5 does the holding, so the points are not inflated to hide a rule.

`SPLIT_PATTERN`, `STOP_LOSS`, `EMPLOYEE_PATTERN`, `SCOPE_RESTRICTED`, `AGENT_UNAVAILABLE`, and `STALE_DECISION` are decision reasons. They contribute 0 points. Putting them into the sum would make a 10-point return look like a 40-point return and would make the score impossible to recompute from the basket.

### Bands

| Behaviour score | Assessment level | Settlement |
| --- | --- | --- |
| 0–24 | `LOW` | Approve, if no predicate below says hold |
| 25–39 | `ELEVATED` | Approve, and keep the reasons. The scope is not locked. |
| 40–79 | `MEDIUM` | Manager review of this return |
| 80–100 | `HIGH` | Manager review of this return, same as 40. Priority is the level, not a deny. |

**Recommendation that changes live behaviour.** v1 denies at 80. v2 does not. A deny remains a manager action or a hard-rule rejection. Ship this only after the shadow period in section 11. Until that switch, v1's deny stays.

`ELEVATED` is an assessment level. It is not a scope lock. A scope with no restriction row is `NORMAL`.

### Minimum and maximum

- A single code contributes at most its own points, once per attempt.
- A family contributes at most its cap.
- The stored behaviour score is `min(100, sum of family contributions)`.
- The raw sum is stored as well, so a future cap change can be understood. v1 did not keep the raw sum; v2 should.
- Operational and exposure reasons contribute 0.
- No code contributes a negative number. Risk falls by ageing out of a window, not by subtraction.

### What is intentionally not a weight

- The losing side of a quantity race.
- An agent timeout.
- A login failure. Anonymous failures are not stored against a user, and a cashier who mistypes a password is not a return-fraud subject.
- A difference between `currentPrice` and the paid price. The refund does not use the catalog price.
- Opening, editing, or abandoning a basket before `complete`.

## 5. Scoring algorithm

### Where the arithmetic runs

**Recommendation.** The agent remains a stateless function of one context and may continue to emit intrinsic reason codes. The POS is the system of record for the decision. In `apply`, inside the transaction that already locks the return and the original sale, the POS also locks the customer scope row and the employee scope row when those subjects exist, recomputes exposure, applies family caps, and writes the assessment, the reservation, and any scope transition together.

The POS may tighten the route's `APPROVE` into `MANAGER_REVIEW`. It must not loosen `MANAGER_REVIEW` or `DENY` into `APPROVE`. Removing score-deny is done by changing the policy the agent (or an in-process copy of it) uses, so a `DENY` that still arrives is honoured.

This does not add a service. The agent already exists and has nowhere to store a lock. Putting the ledger there would mean giving it a database and credentials it does not have.

**Recommendation for the trust boundary.** A hostile or confused agent that returns `APPROVE` and an empty reason list still passes through exposure, split, restriction, quantity, and separation-of-duties checks. It can still under-score a single return that sits under those limits. That residual is accepted until the policy function runs in-process and the HTTP response is only a cross-check. Disagreement between the two, if the cross-check is built, holds the return with `STALE_DECISION`. That cross-check is a later step, not a requirement for the ledger.

### Recompute, do not sum old points

On every attempt the predicates are evaluated from transaction rows, reservations, and restriction events as they are at that instant. The previous assessment explains the previous decision. Its points are not added again.

That is the accumulation model:

- Counts accumulate in the rows (completed refunds, denies, reservations).
- Exposure accumulates in reservations.
- Points are assigned fresh, once, from those facts.
- A fourth completed return does not add another 15 on top of the previous return's 15. `FREQUENT_RETURNS` either fires or it does not.

A decaying point ledger was considered and rejected for v2. It would record the same history twice, once as rows and once as points, and the two would drift. Exponential decay is harder to reconstruct and is not identified by any labeled outcome. Step expiry of the underlying rows is the decay. **Unresolved** only if shadow review later shows a predicate that counts are too coarse to express. The extension is another versioned predicate, still recomputed, still inside a family cap.

### Formula

Let `A` be the attempt. Evaluate each code in section 4 against `A` and the rows visible at evaluation time. Drop `HIGH_VALUE` when `AMOUNT_ANOMALY` also fired. Drop `INSUFFICIENT_HISTORY` from the sum.

For each family `f`:

```text
raw(f) = sum of points of codes in f that remain
points(f) = min(cap(f), raw(f))    if raw(f) > 0
points(f) = 0                      otherwise
```

```text
rawScore       = sum of points(f) over the seven families
behaviourScore = min(100, rawScore)
```

Exposure for a subject `s` that exists on `A`:

```text
E(s) = sum of reservation amounts for s
       in RESERVED or SETTLED
       whose effective time is inside the subject's window
     + amount(A), if A is not already reserved
```

`SETTLED` uses the return's completion time once that column exists; until then `occurredAt` is the only instant on the row, and it is the open time. **Verified limitation.** A return opened yesterday and completed today falls on yesterday for both the cashier count and, if we used `occurredAt`, the exposure day. **Recommendation:** write `settledAt` when status becomes `COMPLETED`, and use `settledAt` for exposure and for the cashier-day count. Keep `occurredAt` as the open time. The 90-day customer count can stay on `occurredAt` so that v1's definition remains reproducible for old rows; record which column the policy used.

Decision, in order. The first match wins. Later matches are still stored as reasons so the evidence is complete, and the winning code is `enforcement.code`.

```text
1. Hard violation                         → reject, no score
2. Scope is MANAGER_APPROVAL_REQUIRED
   or UNDER_REVIEW, and no resume budget
   covers amount(A)                       → MANAGER_REVIEW, SCOPE_RESTRICTED
3. E(customer) > 1000 or E(employee) > 2000 → MANAGER_REVIEW, STOP_LOSS
4. Split predicate is true                → MANAGER_REVIEW, SPLIT_PATTERN
5. Cashier count ≥ 5 and tender divergence → MANAGER_REVIEW, EMPLOYEE_PATTERN
6. Route is unusable or uncorrelated      → MANAGER_REVIEW, AGENT_UNAVAILABLE
                                              or STALE_DECISION
                                              behaviour points are not applied
7. behaviourScore ≥ 40                    → MANAGER_REVIEW, SCORE_THRESHOLD
8. Otherwise                              → APPROVE
```

Compare exposure with `>` so a total of exactly 1000.00 or exactly 2000.00 still settles. The split predicate uses `≥ 200` because that is the same boundary as `HIGH_VALUE`, which fires at "at least 200". The two boundaries are different on purpose and must be tested separately.

A resume budget covers step 2, step 3, and step 7 for the named scope, up to the remaining authorized amount, until `resume_until`. It does not cover a hard violation, step 4 on a different pattern, step 5, step 6, or a second scope that has no budget. An attempt larger than the remaining budget is held. The budget is not consumed by a held attempt. A settled covered attempt decrements the budget in the same transaction.

### Scope transitions

Written in that same transaction.

| From | When | To |
| --- | --- | --- |
| `NORMAL` (no row) | Steps 3 or 5, or this is the second review-class outcome for this subject in 7 days | `MANAGER_APPROVAL_REQUIRED` |
| `NORMAL` | Step 4 or step 7, first time in the window | Stay `NORMAL`. The return still goes to `PENDING_MANAGER`. |
| `NORMAL` | `APPROVE` with score ≥ 25 | Stay `NORMAL`. Level on the assessment is `ELEVATED`. |
| `MANAGER_APPROVAL_REQUIRED` | A manager claims it | `UNDER_REVIEW` |
| `UNDER_REVIEW` | Claim age exceeds 15 minutes, or the manager releases it | `MANAGER_APPROVAL_REQUIRED` |
| `UNDER_REVIEW` or `MANAGER_APPROVAL_REQUIRED` | Explicit `AUTHORIZE_RESUME` | `AUTHORIZED_TO_RESUME` |
| `AUTHORIZED_TO_RESUME` | `now ≥ resume_until`, or a later recompute finds the triggering predicate false and the budget is unused | Recompute to `NORMAL` or back to `MANAGER_APPROVAL_REQUIRED` |
| Any restricted state | The triggering predicate is now false | `NORMAL` |

Approving one return does not take a scope out of `MANAGER_APPROVAL_REQUIRED`. Denying one return does not either. The scope changes when the predicate expires or when a manager grants a resume.

`UNDER_REVIEW` still blocks settlement. The claim only stops a second manager from deciding the same restriction. **Unresolved** for the dev seed, which has one manager: the claim is optional in the first implementation slice. The state is part of the model so two managers cannot both resume the same scope. Claim expiry is provisional at 15 minutes.

### Reservation

| Outcome | Reservation |
| --- | --- |
| `APPROVE` | `SETTLED` for the recalculated total |
| `MANAGER_REVIEW`, including agent failure | `RESERVED` for the recalculated total, and the sale-line quantity is reserved the same way |
| `DENY`, manager `DENY`, or quantity failure before a hold is stored | `RELEASED` |
| Basket edit while `READY_FOR_TENDER` | No reservation yet |

A manager `APPROVE` converts `RESERVED` to `SETTLED` after the quantity check. If the quantity check fails, the reservation stays, the return stays `PENDING_MANAGER`, and the error is the existing quantity message. The manager can `DENY` to release it. There is no cancel API to release it any other way.

**Unresolved.** An agent outage therefore reserves every in-flight return until a person decides. That matches today's "do not approve" rule and adds a quantity hold so the outage cannot be raced. It will queue work during an outage. A timed automatic retry would be a new behaviour; this design does not add one, because `complete` on `PENDING_MANAGER` is already rejected.

### Idempotency and version pinning

`prepare` moves `READY_FOR_TENDER` to `PENDING_AUTHORIZATION` with a single compare-and-set on `(id, version, status)`. A second caller that finds an in-flight attempt for that version reuses it and may call the pure evaluation again. It does not insert a second attempt. `apply` updates only when status is `PENDING_AUTHORIZATION` and the version matches, and it writes the assessment in that transaction. One apply wins.

The policy version and the numeric caps are copied onto the attempt at `prepare`. `apply` uses that copy. A deploy in the middle of the agent call does not change the rules of an attempt that has already started.

### Why each mechanism is there

| Mechanism | Why it is in the design |
| --- | --- |
| Family cap | `OPENED`, `DAMAGED`, and `WRONG_ITEM` describe one merchandise story. v1 adds them in full and can deny a legitimate return. |
| Fresh recompute | The history predicates already are the memory. A second point balance would double-count them. |
| Step expiry | A 90-day count, a 7-day deny count, a 24-hour sum, and a local calendar day match the windows the code can explain. No fitted half-life exists. |
| Exposure separate from points | A pair of 600 refunds with score 0 is the loss case. Folding the money into the points hides which limit fired. |
| Pending reservation under a scope lock | The stop-loss is false if two transactions read the old total. |
| POS may only tighten | The enforcement point has to sit where the status is written. The frontend, the agent, and the `local` route are the wrong places. |
| No score-deny | Section 1's classes: a point total is suspicious behaviour, not confirmed fraud. |
| Resume is an explicit budget | A password, and a one-return approval, must not wipe the evidence or open the scope forever. |
| Append-only events | A later analyst needs the reasons, the caps, the exposure, and the version. Updates in place destroy that. |

### Risk decreases when

- A completed refund's `settledAt` leaves the 24-hour or local-day window.
- A denied attempt leaves the 7-day window, so `ATTEMPT_REPEAT` stops firing.
- A 90-day completed return leaves that window, so `FREQUENT_RETURNS` may stop firing. `REPEAT_SKU` does not age out. That matches v1 and is deliberate: "ever" is the live rule. **Unresolved** whether same-SKU should also be 90 days. Recommendation: leave it unbounded until a versioned change, and record the choice in the policy.
- A manager `DENY` releases exposure. The deny itself remains evidence for `ATTEMPT_REPEAT`.
- Items are removed before `complete`. Nothing has been stored, so the next attempt simply sees the smaller basket.
- A restriction predicate becomes false and the scope is recomputed to `NORMAL`.

### Risk does not decrease when

- A manager approves. The return becomes another completed refund. The next score can rise.
- The process restarts. State has to be in the same database as the return. Dev H2 forgets it; that is a deployment gap, not a decay rule.
- Someone lowers a threshold in configuration during an in-flight attempt. The attempt keeps the pinned version.
- The cashier opens a new return id for the same sale. The old decision remains visible to `ATTEMPT_REPEAT`.

## 6. Worked examples

All v2 figures use section 4 and section 5. v1 figures are the live policy. Amounts are CAD. "Hold" means return status `PENDING_MANAGER` and no settlement.

### A. One opened high-risk headphone return

Ada, receipt `100001`, `SONY-001`, quantity 1, paid 299.99, reason `CHANGED_MIND`, condition `OPENED`, one day after the sale, tender `CASH`. The sale tender is `CASH`. No prior completed returns. Cashier count 0.

| Policy | Arithmetic | Result |
| --- | --- | --- |
| v1 | 15 + 25 + 10 + 0 = 50 | Hold |
| v2 | `VALUE` 10 + `CONDITION` 10 + `ITEM` 5 = 25 | Approve, level `ELEVATED` |

Exposure 299.99 is under 1000. Scope stays `NORMAL`.

This is the main false-positive change. **Unresolved** if product owners want the first return of this shape to stay a manager review. Raising `SHORT_WINDOW_OPENED` back to 25 and `HIGH_VALUE` to 15 recreates the v1 hold (40) and should be a new policy version, not an edit of v2's meaning.

### B. Stack that v1 denies

A sale with no customer, total 200.00, condition `OPENED`, reason `WRONG_ITEM`, category `HIGH`, return instant inside 7 days, tender `CASH`. No such sale is seeded; the shape is allowed by the schema because customer is nullable.

| Policy | Arithmetic | Result |
| --- | --- | --- |
| v1 | 15 + 25 + 20 + 10 + 10 = 80 | `DENIED` |
| v2 | `VALUE` 10 + `CONDITION` min(25, 10 + 10) = 20 + `IDENTITY` 10 + `ITEM` 5 = 45 | Hold, `SCORE_THRESHOLD`, level `MEDIUM` |

No employee points are added for the missing customer. No scope lock: it is the first review.

### C. History alone

Known customer, three completed returns in 90 days, one sharing a SKU, this refund 40.00, no other codes.

| Policy | Arithmetic | Result |
| --- | --- | --- |
| v1 | 25 + 20 = 45 | Hold |
| v2 | `HISTORY` min(25, 15 + 15) = 25 | Approve, `ELEVATED` |

### D. History plus amount, landing on the line

Same history as C. Median of the three prior refunds is 40.00. This refund is 80.00. Same SKU still true. 80 is under 200, so `HIGH_VALUE` does not fire. `AMOUNT_ANOMALY` fires because 80 ≥ 80.

| Policy | Arithmetic | Result |
| --- | --- | --- |
| v1 | 15 + 25 + 20 = 60 | Hold |
| v2 | `VALUE` 15 + `HISTORY` 25 = 40 | Hold, `SCORE_THRESHOLD` |

At 79.99 the anomaly does not fire. v2 is then 25 and approves at `ELEVATED`. At exactly twice the median, v1 and v2 agree that a person should look, for different totals.

If the refund is also ≥ 200, `AMOUNT_ANOMALY` replaces `HIGH_VALUE`. The value family stays 15, not 25.

### E. Three events that accumulate

Customer known. Each basket is otherwise clean. Score of a single clean refund under 200 with no history is 0.

| Order | Attempt | Exposure after the rule | Decision | Scope |
| --- | --- | --- | --- | --- |
| 1 | 150 at t = 0 | 150 | Approve | `NORMAL` |
| 2 | 60 at t = 20 min | 210. Pieces 150 and 60 are each under 200 and the sum is over 200 inside 30 minutes. | Hold, `SPLIT_PATTERN` | `NORMAL` |
| 3 | Manager approves attempt 2 | Settled 210. Evidence kept. | Settled | `NORMAL` |
| 4 | Next day, another 150 + 60 pair, the 60 again trips the split | Second review-class outcome inside 7 days | Hold, `SPLIT_PATTERN`, and the customer scope locks | `MANAGER_APPROVAL_REQUIRED` |
| 5 | A further 20 refund, score 0 | Under the money ceiling, predicate of the lock still true | Hold, `SCOPE_RESTRICTED` | stays |

Twenty-five hours after the settled amounts, they leave `E(customer)`. The 7-day review count does not leave yet, so the scope stays restricted until those review outcomes age out or a manager grants a resume. The score of attempt 5 is still 0. The block reason is the scope, not a pretended point total.

### F. Two concurrent 600 refunds

Different sales, same customer, both totals 600, both scores 0, submitted together.

Without a shared lock both read exposure 0 and both settle. Combined settled exposure is 1200.

With the scope lock, the first transaction to commit settles 600. The second reads 1200, which is over 1000, holds, reserves 600, and sets the customer scope to `MANAGER_APPROVAL_REQUIRED`. A third refund of 10 is then `SCOPE_RESTRICTED`. Exactly 1000 would still have settled; 1000.01 holds.

The same-sale, same-line version of this race is older and stricter: the second settlement fails the quantity check and stores nothing. Do not add points for that 409.

### G. Employee pattern under the score line

Cashier completed-return count today is 5. This attempt refunds receipt `100002` (`ORIGINAL_CARD`) as `CASH`, total 89.99. No customer-history codes.

v2 score is `VELOCITY` 10 + `TENDER` 20 = 30, level `ELEVATED`. The decision is still a hold, code `EMPLOYEE_PATTERN`, and the employee scope locks. The points are not bumped to 40. A reader can see that the score alone would have approved.

Five completed bottle returns with no tender divergence stay at 10 points and approve. The count is not a stop-loss.

### H. Approval does not reset the next score

After D is approved, the customer has four completed returns. The next return still sees `FREQUENT_RETURNS` and `REPEAT_SKU`. The approval row is still there. If the next basket is otherwise clean and under the ceilings, v2 score is 25 and the return approves at `ELEVATED`. The previous approval did not whitelist the customer.

### I. Self-approval

The employee on the return is the manager who calls `manager-decisions`. The password is valid and the role is `MANAGER`. **Recommendation:** 403 `SEPARATION_OF_DUTIES`. Status stays `PENDING_MANAGER`. Reservation stays. No scope resume is created.

### J. Timeout while another return is racing

The agent does not answer. This return is held with `AGENT_UNAVAILABLE`, behaviour score unchanged, reservation written. A second return on the same sale line fails its quantity check because the reservation counts. A second return on a different sale sees the reserved amount in `E(customer)`. A timeout is not a behavioural reason and does not advance the "second review in 7 days" counter.

## 7. Risk-state transitions

```text
                    score ≥ 40 or first split
                 ┌──────────────────────────────┐
                 │  return → PENDING_MANAGER    │
                 │  scope stays NORMAL          │
                 └──────────────────────────────┘

NORMAL
  │  stop-loss, employee pattern,
  │  or second review-class outcome in 7 days
  ▼
MANAGER_APPROVAL_REQUIRED ────── claim ──────► UNDER_REVIEW
  ▲                                                │
  │ claim released or older than 15 min           │
  └────────────────────────────────────────────────┘
  │
  │  explicit AUTHORIZE_RESUME
  │  (note, amount, expiry; not implied by approving a return)
  ▼
AUTHORIZED_TO_RESUME
  │  covered attempt: settle, decrease remaining budget, stay
  │  oversized attempt: hold that return, do not consume budget, stay
  │  expiry, or predicate now false: recompute
  ▼
NORMAL    or    MANAGER_APPROVAL_REQUIRED
```

`ELEVATED` does not appear in this diagram. It is the assessment level for scores 25–39 while the scope remains `NORMAL`.

Return status continues to use the existing machine. `IN_PROGRESS` and `READY_FOR_TENDER` are editable. `PENDING_AUTHORIZATION` is the in-flight attempt. `PENDING_MANAGER` is the held return. `COMPLETED` and `DENIED` are terminal for that return id. Scope state is a different row. A customer can be `MANAGER_APPROVAL_REQUIRED` while one of their returns is `COMPLETED` and the next one is still `READY_FOR_TENDER`. The next `complete` is what the restriction rejects as a settlement.

While a scope is `MANAGER_APPROVAL_REQUIRED`, `UNDER_REVIEW`, or `AUTHORIZED_TO_RESUME` with an insufficient budget:

- `complete` for that subject does not settle. The return becomes or remains `PENDING_MANAGER`, with `enforcement.code` set.
- Manager `APPROVE` of a held return still settles that one return, after quantity, tender, and separation-of-duties checks. It does not clear the scope.
- Item edit of a return that is not yet held stays allowed. Editing a held return stays forbidden, as today.
- Login, receipt lookup, `GET` of the return, and the manager queue stay available.
- The `local` route's `APPROVE` is tightened by the POS. It is not a bypass.
- A second in-flight `complete`, a retry, or a manager approval racing a cashier `complete` take the same locks. One of them observes the restriction or the reservation the other committed.

The frontend renders `status` and `enforcement`. It does not decide whether the refund may settle.

## 8. Enforcement and manager authorization

### Who may decide

**Verified today.** The caller needs role `MANAGER` and a valid CSRF token. The service checks the role again.

**Recommendation, added.**

- The caller must not be the employee on the return. This applies to a return decision and to a scope resume that names that employee's scope.
- A blank note is rejected when the decision approves a hold or grants a resume. `DENY` may omit the note. Maximum length stays 1000.
- The decision names its target. Approving return 4 does not mention a scope, and granting a resume does not settle a return.
- The manager's password is not re-checked at decision time beyond the existing session. **Unresolved:** step-up authentication. The current login has no step-up factor. This design does not invent one. The explicit decision, the note, and the audit row are the control that exists with the current accounts.
- Authentication alone changes nothing. Loading `GET /api/v1/returns?status=PENDING_MANAGER` does not claim and does not approve. **Recommendation:** a claim is a separate `POST` that moves the scope to `UNDER_REVIEW`.

### What an approval means

| Action | Return | Scope | Ledger |
| --- | --- | --- | --- |
| Approve this return | `COMPLETED`, tender amount set, quantity consumed | Unchanged | Reservation becomes `SETTLED`. Reasons and the manager row stay. |
| Deny this return | `DENIED`, quantity released | Unchanged | Reservation `RELEASED`. The deny counts for `ATTEMPT_REPEAT` for 7 days. |
| `AUTHORIZE_RESUME` | Unchanged | `AUTHORIZED_TO_RESUME` until expiry | A budget and an expiry are appended. Old contributions stay. |
| Do nothing | Stays `PENDING_MANAGER` | Stays restricted if it was | Reservation stays. There is no timeout that settles or cancels. |

A covered later `complete` still writes a full assessment. If its amount is within the remaining budget and its scope matches, steps 2, 3, and 7 are skipped. The settled amount reduces the budget. When the budget is exhausted, further attempts hold again even if the clock has not run out.

**Recommendation.** `expiresInMinutes` is required, greater than 0, and at most 480. `authorizedExposure` is required and greater than 0. Both are provisional caps.

Repeated resumes are visible because every grant is an event. S10 is the review of that list. With one manager in the directory, record a grant that follows two earlier grants for the same subject inside 7 days and do not block it. **Unresolved** with two or more managers: the third grant in that window must be a different manager. Implementing the block while only one manager exists would make the restriction permanent.

### Failure during the decision

| Failure | Result |
| --- | --- |
| Process dies after `prepare` and before `apply` | Status remains `PENDING_AUTHORIZATION`. A later `complete` resumes that attempt. No second reservation is written. |
| Process dies during `apply` | The transaction rolls back. Status, reservation, and scope move together or not at all. |
| Agent timeout | Hold, reserve, operational reason, no behaviour points. |
| Manager request dies before commit | No decision row. A retry is safe because a stored decision is unique per return. |
| Restart on in-memory H2 | All of the above is gone, including settled returns. **Verified.** Any environment that must keep a restriction across a restart needs a durable JDBC database. That is the existing database, not a new one. The dev profile does not meet the invariant. Tests can keep using H2. |
| Two managers decide one return | The unique manager-review row and the return lock produce one winner. The other receives the existing 409. |
| Two managers resume one scope | The scope row uses `@Version`. The second write conflicts. Only one `AUTHORIZED_TO_RESUME` event commits. |

A manager decision does not call the agent again. The basket cannot change while it is held, so the score at hold time is the score being approved. Exposure can have changed. `APPROVE` re-reads exposure and quantity under the locks. If the customer ceiling would be exceeded by settling, the approval still settles this return: a person is explicitly accepting this amount. The scope stays restricted so the next cashier attempt does not. The accepted amount is the `SETTLED` reservation and counts toward later exposure. This is "transaction-specific approval" rather than "the ceiling is raised".

## 9. API and database changes

Proposed. Existing success responses stay HTTP 200 for every authorization outcome, including a hold. Clients already branch on `status`. New fields are additive. English `message` strings stay unstable; `enforcement.code` is the stable contract.

### `complete` and `GET` return

Add `enforcement` on the return object. Null when the route approved and no restriction was consulted beyond the hard checks, which preserves the `local` happy path.

```json
{
  "status": "PENDING_MANAGER",
  "assessment": {
    "score": 40,
    "rawScore": 40,
    "level": "MEDIUM",
    "decision": "MANAGER_REVIEW",
    "routeDecision": "APPROVE",
    "policyVersion": "returna-policy-v2",
    "reasons": [
      { "code": "FREQUENT_RETURNS", "points": 15, "detail": "3 completed returns in 90 days" },
      { "code": "REPEAT_SKU", "points": 15, "detail": "A prior completed return shares a SKU" },
      { "code": "AMOUNT_ANOMALY", "points": 15, "detail": "Refund is at least twice the median prior refund" }
    ]
  },
  "enforcement": {
    "code": "SCORE_THRESHOLD",
    "policyVersion": "returna-policy-v2",
    "behaviourScore": 40,
    "behaviourLevel": "MEDIUM",
    "retryable": false,
    "scopes": [
      {
        "type": "CUSTOMER",
        "id": "1",
        "state": "NORMAL",
        "exposure": "80.00",
        "limit": "1000.00",
        "currency": "CAD",
        "restrictionId": null
      }
    ]
  }
}
```

`assessment.score` remains the behaviour score so existing readers do not start treating an exposure breach as a point total. `assessment.decision` remains the POS decision. `routeDecision` is new and nullable; old rows have none. `rawScore` is new.

`enforcement.code` is one of `SCORE_THRESHOLD`, `STOP_LOSS`, `SPLIT_PATTERN`, `EMPLOYEE_PATTERN`, `SCOPE_RESTRICTED`, `AGENT_UNAVAILABLE`, `STALE_DECISION`.

`retryable` is false for all of these. The cashier does not clear them by calling `complete` again. A `PENDING_AUTHORIZATION` leftover still accepts `complete`, as today; that retry is the correlation retry, not a bypass of a hold.

A held return's later `complete` stays 409 with the existing message. Add the same `enforcement` object to that error body so the client does not have to parse the sentence.

`SCOPE_RESTRICTED` on a return that was `READY_FOR_TENDER` is 200 and `PENDING_MANAGER`, not 403. The cashier is allowed to work. They are not allowed to settle.

### Manager decision

Existing body, with one validation change: `note` must be non-blank when `decision` is `APPROVE` and the return's assessment decision is `MANAGER_REVIEW` or the assessment is an operational hold. A missing note is 400, `NOTE_REQUIRED`.

Self-approval is 403:

```json
{
  "status": 403,
  "code": "SEPARATION_OF_DUTIES",
  "message": "The manager who opened the return cannot decide it"
}
```

`code` on an error is new. Existing errors keep their current bodies until each one is given a code. Do not break the optimistic-lock body, which is a one-field `message`.

### Scope resume

New route. Not a substitute for the return decision.

`POST /api/v1/risk-restrictions/{restrictionId}/decisions`

Role `MANAGER`, CSRF required.

```json
{
  "decision": "AUTHORIZE_RESUME",
  "note": "Customer verified at the desk for this shift",
  "authorizedExposure": "200.00",
  "expiresInMinutes": 480
}
```

`decision` is `AUTHORIZE_RESUME` or `MAINTAIN`. `MAINTAIN` records that a manager looked and left the restriction in place, with a note. It does not approve a return.

Success is 200 and the restriction:

```json
{
  "restrictionId": 9,
  "scopeType": "CUSTOMER",
  "scopeId": "1",
  "state": "AUTHORIZED_TO_RESUME",
  "policyVersion": "returna-policy-v2",
  "remainingExposure": "200.00",
  "currency": "CAD",
  "resumeUntil": "2026-12-09T06:00:00Z",
  "triggerCode": "STOP_LOSS"
}
```

Errors: unknown id 404, wrong role 403, self-scope 403 `SEPARATION_OF_DUTIES`, blank note 400 `NOTE_REQUIRED`, amount ≤ 0 or expiry outside 1–480 minutes 400, version conflict 409.

`GET /api/v1/risk-restrictions?state=MANAGER_APPROVAL_REQUIRED` lists open scopes for the manager queue. A cashier receives 403.

### Context sent to the agent

Add fields the POS already has, so a tender rule does not invent data:

| Field | Source |
| --- | --- |
| `originalTenderType` | The sale's single tender type, or null |
| `employeeId` | Employee id |
| `priorDeniedCount7d` | Denies for this customer, or for this sale when there is no customer, in 7 days |
| `reservedExposure` | Not sent as a number the agent enforces. The POS enforces exposure after the call. |

The agent may echo `TENDER_DIVERGENCE` and `ATTEMPT_REPEAT`. The POS recomputes them from its own rows before trusting the points, and it keeps the stricter set. Exposure never depends on the agent.

### Tables

All of these live in the POS database. No new database product.

`authorization_attempts`

| Column | Notes |
| --- | --- |
| `id` | Identity |
| `return_transaction_id`, `return_version` | The attempt |
| `policy_version` | Pinned at prepare |
| `state` | `IN_FLIGHT` or `APPLIED` |
| `started_at`, `applied_at` | |

One `IN_FLIGHT` row per return. A unique constraint enforces it.

`exposure_reservations`

| Column | Notes |
| --- | --- |
| `return_transaction_id` | Unique |
| `amount`, `currency` | Recalculated total at reserve time |
| `state` | `RESERVED`, `SETTLED`, `RELEASED` |
| `settled_at` | Null until settled. This is the new instant for exposure windows. |

Customer and employee totals are queries through the return's foreign keys. Amounts are not copied onto a balance column that can drift.

`risk_restrictions`

| Column | Notes |
| --- | --- |
| `scope_type` | `CUSTOMER` or `EMPLOYEE` |
| `scope_id` | Customer id or employee id |
| `state` | The four enforced states |
| `trigger_code`, `policy_version` | Why it opened |
| `remaining_exposure`, `currency`, `resume_until` | Null unless `AUTHORIZED_TO_RESUME` |
| `version` | Optimistic lock |

Unique `(scope_type, scope_id)`.

`risk_restriction_events` is append-only: restriction id, from state, to state, actor employee id, note, authorized exposure, resume until, policy version, created at. Nothing deletes these, including a later `NORMAL` transition.

`risk_assessments` gains nullable `raw_score` and `route_decision`. Existing rows remain valid. `risk_reasons` already stores code, points, and detail. Decision reasons with 0 points are stored there too, which the table already allows.

`retail_transactions` gains nullable `settled_at`. Set when status becomes `COMPLETED`.

Quantity reservation does not need a new table. The remaining-quantity query adds "lines on returns that have an exposure reservation in `RESERVED`" to the set of quantities that count. A released reservation drops back out.

### What stays as it is

Return status names, the manager-review uniqueness rule, price calculation, the sale lock, CSRF, and the two roles. The `local` route still returns `APPROVE` with a null assessment when no POS rule tightens it. v1 point values stay until the policy version changes.

## 10. Test cases

Specified here. Not added as code by this design.

### Unit

| Case | Expect |
| --- | --- |
| Each v1 code at its documented boundary | Unchanged for policy v1: 199.99 omits `HIGH_VALUE`; 200 includes it; 7 days includes `SHORT_WINDOW_OPENED`; 7 days plus one second omits it; median × 2 includes `AMOUNT_ANOMALY`; one cent under omits it. |
| Family reduction | `HIGH_VALUE` and `AMOUNT_ANOMALY` together contribute 15. Three condition codes contribute 25. Frequent plus repeat contributes 25. |
| Decision order | Score 45 and exposure 1000.01 produces `STOP_LOSS`, and the stored reasons still include the point codes. Score 10 and a split produces `SPLIT_PATTERN`. Score 80 produces `SCORE_THRESHOLD` and status `PENDING_MANAGER`, never `DENIED`, under v2. |
| v1 decision switch off | With policy pinned to v1, score 80 still denies. The test locks the current behaviour so the shadow period cannot drift. |
| Exposure set | `COMPLETED` and `RESERVED` count. `DENIED`, `IN_PROGRESS`, `READY_FOR_TENDER`, and `RELEASED` do not. Exactly 1000 approves. 1000.01 holds. |
| Split boundaries | 150 + 50 inside 30 minutes holds the second. 150 + 49.99 does not, by the sum. 200 + 50 is `HIGH_VALUE` on the first, not a split. At 30 minutes the second holds. At 30 minutes plus one second it does not. The same return id is not counted twice. No customer id does not join anonymous sales together. |
| Attempt repeat | Two denies in 7 days add 15. The third attempt's own open row is excluded. A deny at 7 days plus one second drops out. |
| Tender | `ORIGINAL_CARD` to `CASH` adds 20 and, with cashier count 5, the decision is `EMPLOYEE_PATTERN` while the score is 30. `CASH` to `CASH` adds 0. |
| Self-approval | 403 and no status change. A different manager's approval settles. |
| Note | Approve with a blank note is 400. Deny with a blank note is stored. |
| Resume | Amount equal to the remaining budget settles and leaves 0. One cent over holds and leaves the budget unchanged. A resume older than `resume_until` holds. A resume for the customer does not cover an employee restriction. |
| Pinned version | An attempt prepared under v2 and applied after the process has loaded v3 still stores v2. |
| Agent failure | No behaviour points, status held, reservation present, repeated-review counter unchanged. |
| Local route | A restricted customer is held even when the route returns `APPROVE` and a null assessment. An unrestricted return under the ceiling still completes with a null assessment. |
| No double count | A customer with a stored 40-point assessment and three completed returns scores 25 on the next clean return, not 65. |

### Integration

- Seeded receipt `100001` through the `returna` route under v1 still matches the documented 50-point hold when the condition and timing match example A. Under a v2 shadow flag the response decision stays the v1 decision, and the v2 score is stored beside it.
- Manager approval still does not rewrite `assessment.decision`.
- Manager approval still re-checks quantity.
- `complete` on `PENDING_MANAGER` is still 409.
- A second manager decision is still 409.
- Unauthenticated agent: the POS test stubs the HTTP body. An `APPROVE` with an empty reason list and an exposure of 1000.01 is stored as `STOP_LOSS`.

### Concurrency

| Case | Expect |
| --- | --- |
| Two completes, one remaining unit, one sale | One `COMPLETED`, one 409, settled quantity equal to the purchased quantity. |
| Two completes, two sales, one customer, 600 and 600 | One settled, one held, one customer restriction, settled amount 600, reserved amount 600. |
| Two applies of the same return version | One assessment, one status transition. |
| Manager `APPROVE` racing another return's `complete` on the same line | The reservation makes the loser fail the quantity check. |
| Two resume writes | One event, one version conflict. |

### Boundary and failure

- Fractional quantity `0.5` still prices with half-up and still counts in exposure.
- A return instant before the sale skips the short window, as v1 does.
- Missing history yields `INSUFFICIENT_HISTORY` with 0 points and does not throw.
- Database failure during `apply` rolls that transaction back. The return stays `PENDING_AUTHORIZATION` and the reservation claimed in `prepare` stays `RESERVED`.
- A retried `complete` from `PENDING_AUTHORIZATION` does not create a second in-flight attempt.
- Policy file changed between `prepare` and `apply` does not change the stored version.
- Restart is not asserted against in-memory H2 as a durability test. A durability test requires a database that survives the process, and the dev profile does not. Say so in the test name rather than skipping silently.

## 11. Calibration and false positives

There is no labeled fraud outcome in this database. A manager `APPROVE` is not proof the refund was genuine. A manager `DENY` is not proof it was fraud. Weights cannot be fitted.

**Recommendation.** Run v2 in shadow behind a flag. Persist `raw_score`, the v2 reasons, and the v2 decision the POS would have made. Keep returning the v1 decision. Do this until the disagreement list has been read. The flag default is off, and off means today's behaviour.

Review, per policy version:

| Observation | How to read it | How not to read it |
| --- | --- | --- |
| v1 hold, v2 approve (examples A and C) | Candidate false positive removed | Do not treat it as a missed fraud. There is no loss label. |
| v1 deny, v2 hold (example B) | A legitimate-looking stack that can now reach a person | Do not treat the old deny as a caught fraud. |
| v2 hold, v1 approve (split, exposure, employee pattern) | Loss control v1 does not have | Expect these on busy legitimate visits. They are the reason the first split does not lock the customer. |
| Manager approves a v2 hold | Weak sign the hold was costly | The manager may be clearing the queue. S10 watches the manager. |
| Manager denies a v2 hold | Weak sign the hold was useful | The manager may be applying a policy the score does not know. |

Do not change a weight because one demo day moved. A change is a new policy version, with the old version still able to rescore a stored attempt from its inputs. Store on each assessment the code list, the points before the cap, the points after the cap, the exposure numerator, the limit, and the window endpoints. Given the rows and the version, a reviewer can rebuild the decision without the original process.

The first calibration question is example A: should that headphone return stay a hold? That is a product decision about false positives, and it is listed as unresolved. The second is the size of the 30-minute split. Two real returns in one visit will trip it as soon as they sum to 200. If the shadow queue is mostly those, raise the sum in a new version or require three pieces. Do not raise it by editing v2 in place.

False negatives that this data cannot close are the whole of the "cannot detect" table in section 2. Calibration will not fix a missing intake record. Report them as coverage gaps, not as a low score.

## 12. Implementation roadmap

Each step leaves the store able to settle a clean return. Behaviour changes are called out. No frontend work, no new service, no model training.

Shipped from this list: exposure reservation and both ceilings (order 2), reserved sale quantity (order 3), `settled_at`, and the optional file-backed database. Not shipped: `raw_score`, `route_decision`, separation of duties, a required approval note, v2 policy, and scope rows.

| Order | Change | Behaviour change |
| --- | --- | --- |
| 1 | Pin `policy_version` on the attempt. Add nullable `route_decision`, `raw_score`, and `enforcement`. Write `settled_at` on completion. | None. Old clients ignore the new fields. |
| 2 | Exposure reservation and the two money ceilings inside `apply`, for every route, under customer and employee locks. Include `PENDING_MANAGER` and `PENDING_AUTHORIZATION`. | A second concurrent refund can be held. This is the first loss control worth shipping. A single seeded headphone return still settles on the `local` route. |
| 3 | Count `RESERVED` quantity in the remaining-quantity check. | A held return keeps its units until approval or deny. |
| 4 | Separation of duties and a required note on approval. | A manager can no longer approve a return they opened. Approving a hold without a note becomes 400. Demo tests must use the cashier account to open and the manager account to decide. |
| 5 | Pass `originalTenderType` and the 7-day deny count into the context. Compute split, tender, and attempt-repeat predicates in the POS. Shadow only. | Response decision unchanged. |
| 6 | Compute v2 family caps in shadow beside v1. | Response decision unchanged. |
| 7 | After the disagreement review, select v2 for the decision: no score-deny, hold at 40, honour split and employee-pattern predicates. | Examples A, B, and C change. Ship as an explicit policy-version selection, not a quiet edit of v1. |
| 8 | Scope rows, the state machine, and `POST /api/v1/risk-restrictions/{id}/decisions`. | A second review-class outcome, a stop-loss, or an employee pattern locks further settlement for that subject. One-return approval does not clear it. |
| 9 | Claim and `UNDER_REVIEW`, once a second manager account exists. | Two managers cannot both resume one scope. |
| 10 | Point the non-dev configuration at a JDBC database that survives restart. | Dev H2 behaviour for tests stays. A deployment that cares about a hold across a restart stops using `jdbc:h2:mem`. |

Out of scope until a real record exists: browser-event ingestion, blind returns, price overrides, drawer and till rules, offline scoring on the register, machine learning, and a third deployable service.

### Invariants the implementation has to keep

- A settlement, a reservation, an assessment, and a scope transition commit in one transaction or not at all.
- The POS is the only component that writes `COMPLETED`.
- The POS never turns a route `DENY` or `MANAGER_REVIEW` into `APPROVE`.
- Hard quantity and price rules run even when a resume budget is open.
- Every stored decision names the policy version whose numbers were used.
- Reason rows, restriction events, and manager reviews are not deleted when a later decision is more favourable.
- Anonymous sales are not pooled into one customer.
- The sale's register and store are not treated as the register and store that performed the return.

## Decisions left open

1. Whether example A stays an approval at score 25. Recommendation: yes, until shadow review.
2. Whether to retire v1's deny at 80 in the same release as the exposure lock, or only after shadow review. Recommendation: after shadow review. Ship the lock first.
3. Dual control of repeated resumes while the directory has one manager. Recommendation: audit only, until a second manager exists.
4. Whether a `PENDING_MANAGER` reservation should expire. Recommendation: no auto-cancel, because cancel is not implemented. The cost is a stuck reservation during an agent outage.
5. A store-level ceiling. Recommendation: do not add one with the data that exists.
6. Whether same-SKU history should be limited to 90 days. Recommendation: keep v1's unbounded count in v2 so the two policies differ only where this document says they differ.
7. Step-up authentication for managers. Recommendation: do not invent a factor the account model does not have.
8. Running the policy function in-process and treating HTTP as a cross-check. Recommendation: later, and only as a hardening of the trust boundary. It is not required to enforce exposure.
