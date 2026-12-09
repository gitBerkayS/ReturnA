# Fake POS event catalog

This catalog describes the current HTML/JavaScript Fake POS. The structured recorder writes events to this browser's local storage and lets a user export them as JSON. It does **not** send events to RETURNA or a backend; no event-ingestion route is connected yet. The existing short “System activity” feed remains separate from this durable timeline.

## Event envelope

Every structured event includes:

- `eventId`, `occurredAt` (UTC), and a global `sequence`.
- `returnSessionId` and `returnSequence` when a return is active, plus the transaction ID.
- The active screen and `source: "fake-pos"`.
- A demo actor marker. The current POS shows a sample cashier name, but does not authenticate a real employee, so `actor.id` is empty and the identity source says it is a placeholder.
- `details` specific to the action.

The UI also records `ui_control_activated` for clicks on controls, `field_edited` for every browser input edit, and `selection_changed` for dropdown changes. Those events include the screen and field/control, edit count, and before/after values only for quantity, price, and cash amount fields. Customer form fields, comments, PINs, card data, receipt lookup identifiers, serial numbers, ticket details, and barcode input values are redacted; for text entry, only lengths are retained. Dynamic customer result names are not used as control labels.

Meaningful actions can therefore produce both a generic UI event and a specific business event. For example, selecting a return reason records the clicked control and a `return_reason_option_selected` event.

## Current structured business events

### Register sign-on and commissioned associate

- `sign_on_id_submitted` — employee ID was submitted; records the submitted demo employee ID and whether it was recognized.
- `sign_on_completed` — employee sign-on completed; records the employee ID.
- `sign_on_failed` — sign-on failed; records whether the employee ID or password stage failed and the failure reason. Password values and lengths are never recorded.
- `sign_on_cancelled` — sign-on was cancelled from the password or commissioned-associate flow; records the current sign-on stage.
- `commissioned_associate_selected` — the associate selected for the sale; records associate ID and name.

Before sign-on, \`actor.id\` is null and the identity source is \`demo-placeholder-not-authenticated\`. After sign-on, events use the signed-in employee ID and identity source \`demo-login-not-authenticated\`. The demo login is not real authentication.

### Return session and navigation

- `return_started` — cashier starts Return Item; opens a per-return event sequence.
- `screen_transition` — the UI moves from one register screen to another.
- `return_mode_exited` — cashier leaves return mode while retaining any return lines in the cart.
- `transaction_cancelled` — current transaction is cancelled; includes cart and return-line counts.
- `return_session_ended` — a return flow reaches a terminal outcome such as completed or cancelled.
- `return_session_interrupted` — a new return replaces an unfinished one, the page closes/reloads during a return, or the simulation restarts.
- `simulation_restarted` — sample data and in-memory transaction state are reset.
- `ui_shortcut_activated` — a register shortcut/function key is used, including the keyboard shortcut.
- `ui_keyboard_action` — Enter submits the active screen.

### Customer search and attachment

- `customer_search_submitted` — records which search field names were populated and country, never the raw search terms.
- `customer_search_completed` — records criteria field names, country, and result count.
- `customer_result_selected` — selected result index and sample customer ID.
- `customer_profile_viewed` — selected profile and activity count.
- `customer_attached` — customer attached to the transaction.
- `customer_created` — sample customer created from the form; customer content is not copied into the event.
- `customer_search_country_changed` — country changed and dependent address fields reset.

### Proof and original sale

- `proof_type_selected` — proof path chosen or blind return selected.
- `sale_lookup_submitted` — lookup method and populated field names, with submitted values excluded.
- `sale_lookup_rejected` — lookup could not run because required or valid fields were missing.
- `sale_lookup_completed` — match/no match; on a match, receipt reference, age in days, and eligible-line count.
- `receipt_customer_mismatch` — receipt customer differs from the attached customer.
- `receipt_return_blocked` — no eligible units remain on the receipt.
- `return_window_override_requested` — receipt exceeds the demo 30-day window and prompts for the separate POS override.
- `return_window_override_result` — demo PIN accepted/rejected. The PIN itself is never recorded.

### Blind-return product path

- `product_scan_submitted` — a scan/entry was submitted; records screen and input length, not the raw barcode or entry.
- `product_lookup_completed` — sample product matched or not; a match includes item ID and unit price.
- `sale_line_added` — a scanned product was added to a normal sale cart, for context around the current transaction.
- `purchase_history_match` / `purchase_history_miss` — sample customer history did or did not contain the item.
- `not_in_history_return_confirmed` — cashier chose to continue or stop when the item was absent from sample history.
- `price_lookup_completed` — sample lowest price returned for a blind return.

### Receipt item selection, reason, and price

- `receipt_item_selection_changed` — each receipt line toggle, including selected/unselected state.
- `receipt_item_selected_by_id` — line selected by scanning/typing its item ID.
- `receipt_return_selection_mode` — whether selected eligible lines or all eligible lines were requested, with line count.
- `field_edited` — every edit event in a quantity, price, cash, or other visible field; redaction rules above apply. Quantity field edit counts show how many edits were made before confirmation.
- `receipt_quantity_validation_failed` — requested quantity was outside the eligible range.
- `receipt_return_quantities_confirmed` — final quantities selected per receipt line and total unit count. This complements, rather than replaces, the per-edit events.
- `return_reason_option_selected` / `return_reason_selected` — highlighted reason and confirmed reason code. Codes match the backend: DEFECTIVE, CHANGED_MIND, WRONG_ITEM, DAMAGED.
- `return_comment_saved` — whether a comment was provided and its character count; comment text is not included in structured events.
- `price_override_applied` / `price_override_rejected` — override outcome, before/after unit price, change, and whether justification was captured. Free-text justification is not included.
- `return_line_added` — each line added to the cart with item, quantity, unit refund price, price source, reason where available, and receipt reference where applicable.

### Add Tenders and completion

- `tender_started` — Add Tenders pressed, return-line count, and refund amount. This is only the current simulator behavior; it does not call RETURNA yet.
- `tender_option_selected` — tender chosen.
- `tender_authorization_result` — simulated card-terminal result.
- `cash_tender_validation_failed` — invalid or insufficient cash amount.
- `cash_tender_amount_accepted` — accepted cash amount, change, and refund amount.
- `receipt_method_selected` — printed or email receipt choice.
- `cash_drawer_opened` — simulated drawer opening.
- `transaction_completed` — local commit and return count/refund/tender summary.

### Catalog v2 fraud events (added Dec 9, 2026)

These 16 events come from the v2 catalog ("more events.md"). Each one is a recorded event only. `approvingUserId` stays null except on markdowns over 25% (see below). Events recorded in training mode carry `trainingMode: true` in `details`. Till transactions (post void, no sale, paid out, deposit, reconcile) each take their own transaction number.

No new screen (recorded inside the existing flow):

- `item_scan` / `item_keyed`: an item is entered on the sale or return scan field. A fast burst of keys (under 35 ms per key) or a sample chip counts as a scan; anything slower counts as keyed. Details: itemId, quantity, unitPrice, entryMethod, lineType, xstoreTable, poslogEntry.
- `quantity_change`: the receipt return quantity is set lower than what is left on the receipt, or Change Quantity is used. Details: itemId, lineType, receiptId, beforeQuantity, afterQuantity, direction, unitPrice, originalAmount, finalAmount.
- `blind_return`: a return line is added without a receipt. Details: returnPath, itemId, customerId, quantity, reasonCode, originalAmount, finalAmount, the original-receipt fields as null, xstoreColumn, rtlogItemStatus.
- `price_override`: Price Override (F3) on a blind return (reasonCode null, since that screen asks for no reason), or Change Price under Change Item (with a reason). Details: itemId, lineType, quantity, reasonCode, originalAmount, finalAmount, changeAmount, beforeUnitPrice, afterUnitPrice.
- `refund_tender_differs_from_original`: a receipt refund goes to a different tender group than the receipt was paid with (for example a card sale refunded in cash). Details: receipt and original-transaction fields, original and refund tender and ReSA tender group, amounts.
- `return_split_under_threshold`: a refund to a customer is under the manager threshold, but together with that customer's earlier refunds today it reaches the threshold. Details: itemId, itemIds, customerId, refundAmount, managerApprovalThreshold, underThreshold, splitIndex, relatedTransactionIds, combinedRefundAmount. The threshold ($200) and the check are stubs in pos-api.js until the backend supplies them.

New screens on keys that did nothing before:

- `line_void`: Change Item (F4) > Void Item > reason. Details: itemId, lineType, receiptId, quantity, originalAmount, finalAmount 0, reasonCode, position before_tender, lineSequence.
- `manual_discount_applied`: Add Discount (F5) > Item or Transaction (Sale Items or Return Items when the cart has both) > Percent or Amount > value > reason. Works on return lines too; a discount on a return line lowers its refund. Details: itemId (null for a transaction discount), lineType, scope, itemIds, reasonCode, discountType manual, method, percent, originalAmount, finalAmount, changeAmount.
- `post_void`: Manage Tills (F10 on sign-on) or Register Options (F8 on the sale screen) > Till Options > Post Void > pick today's transaction > Yes > reason. Details: voidedTransactionId, voidedTransSeq, original tender and group, originalAmount, finalAmount 0, reasonCode, elapsedSecondsAfterComplete.
- `no_sale_drawer_open`: Till Options > No Sale > reason. Details: reasonCode, drawerOpened, simulated.
- `paid_out`: Till Options > Paid Out > reason > amount. Details: reasonCode, amount, authorizedAmount, variance.
- `safe_drop`: Till Maintenance > Mid-day Deposit > counted amount. Details: reasonCode PULL, tenderType, expectedAmount, declaredAmount, amount, variance.
- `till_reconcile`: Till Maintenance > Reconcile Till > counted amount. Details: tenderType, resaTenderGroup, expectedAmount, declaredAmount, variance.
- `training_mode_enter`: Enter Training Mode (F7 on sign-on) > Yes. transactionId is null. Details: mode, storeLocalHour, peakWindow. The register turns red, the status bar says TRAINING, the drawer does not open and receipts are marked TRAINING.
- `training_mode_exit` (POS-only, not in the v2 catalog): Exit Training Mode (F7 on sign-on) > Yes.

Reason codes for voids, price changes, discounts, post voids, no sale and paid outs are sample lists in pos-demo-data.js until the database has a reason table. Till cash, paid-out limits, tender groups and peak hours are stubs in pos-api.js.

### Added for fraud-cases.md (Dec 9, 2026)

- `item_condition_recorded`: Item Condition page right after Reason Code (New / Unopened, Opened, Damaged, Used: codes NEW, OPENED, DAMAGED, USED, matching the backend). One event per returned item. Details: itemId, condition, returnPath, receiptId, source. The condition is also on `return_line_added`. Not in catalog v2; maps to `return_item.item_condition`.
- `customer_attached` with `replacedCustomerId` and `changedDuringTransaction`, and `customer_removed`: Customer Options (F11) on the return scan and sale screens. Change Customer attaches a different customer to the same transaction, so a receipt can be looked up again under the new customer.
- `transaction_cancel_after_drawer`: Cancel (Esc) on the Cash Drawer screen, then Yes. Details: cartLineCount, returnLineCount, originalAmount, finalAmount 0, afterDrawerOpen, afterReceiptPrintAttempt, reasonCode CASHIER_CANCELLED, xstoreTransStatCode, rtlog. `transaction_cancelled` follows on the same transaction.
- `markdown_approval_requested` and `markdown_approval_result` (POS-only): a price more than 25% below the bought price needs a manager. This applies to Price Override (F3) on a return, Change Price under Change Item, and Add Discount. The manager login overlay greys out the register and blocks everything else. Cancel leaves the price unchanged. The approving manager's ID goes into `approvingUserId` on `price_override` and `manual_discount_applied` (null when no approval was needed). Bought price is the receipt price, the item's regular price for sale lines, or the lowest price on record for a blind return. Demo managers: 200 and 201, password demo1234.
- `return_split_under_threshold` now matches the case: same customer, same item, same store, within 30 minutes, each refund strictly under the $200 stand-in limit, and the pieces reach the limit. One event per flagged item.

This is the one exception to the rule that only high-risk returns need a manager.

### Event batches and the RETURNA evaluation (added Dec 9, 2026)

Counting starts when the page loads. Restart counts as a fresh boot. Every event carries `batchId` and `batchSequence`, which starts at 1 for each batch. When the cashier confirms the tender amount, either with Enter on the Tender screen or with a quick-amount key, the POS hands over every event since boot or since the last send, and the count goes back to 0. `cash_tender_amount_accepted` is the last event of the batch.

- The POS sends **one JSON file** (changed Dec 9 at the backend team's request). It has two sections side by side: `transaction` and `events`. `transaction` holds the lines, bought price, refund price, reason, condition, receipt, discounts, approvals, customer, operator, totals and tender. `events` holds every event since the last send. The top level carries schemaVersion, transactionId, returnSessionId, batchId, batchStartedAt, evaluate and eventCount. If the transaction has return lines, the file goes through `PosApi.submitReturnForAssessment(payload)` and the register waits for RETURNA's answer. The "Download last sent JSON" button saves the most recent file. An "Evaluating return" overlay blocks the register until RETURNA answers. There is no timeout, so it keeps waiting.
  - Low risk: the refund continues to the receipt and drawer.
  - High risk: the Security manager login appears. If a manager approves, the refund continues. Cancel goes back to the Tender screen.
- A sale-only transaction sends the same file, with `evaluate: false`, through `PosApi.sendTransactionPayload` and carries on without an evaluation.
- Until the backend API exists, a stand-in in pos-api.js answers after about two seconds. The "Demo RETURNA answer" switch at the top of the page picks Low, High or No answer. With No answer, the register waits until the switch changes.

Events:

- `register_booted`: the first event of each boot batch. Details: reason (`page_load` or `simulation_restarted`).
- `assessment_submitted`: details are batchId, eventCount, returnLineCount and refundAmount. It is the first event of the next batch.
- `assessment_completed`: details are batchId, assessmentId, riskLevel, riskScore, reasons and waitSeconds.
- `high_risk_approval_result`: details are assessmentId, batchId, riskScore, result (approved, rejected or cancelled), reason and managerId.
- `event_batch_sent`: a sale-only batch was sent. Details are batchId, eventCount and evaluated set to false.

The event panel shows the current batch and the size of the last batch sent. "Export all events" still exports the full stored log.

### Event history

- `event_history_exported` — user exports the structured history as JSON.
- `ui_control_activated` — pointer or keyboard activation of a button, field, dropdown, receipt line, sample shortcut, or other captured control.
- `selection_changed` — selected option in a dropdown, with personal or lookup values redacted.

## Mentioned earlier, but not events in today's Fake POS flow

These need actual functionality and a connected RETURNA/backend contract before the POS can truthfully record them:

- `assessment_error` and any timeout: by design the register keeps waiting for RETURNA.
- High-risk review events such as `manager_prompt_shown`, `manager_decision_submitted`, `manager_pin_verified`, and `manager_pin_rejected`. The existing PIN prompt is only the POS's out-of-window override, not RETURNA's high-risk manager review.
- Real tender processor authorization, refund failure, and backend retries.
- `backend_unavailable_policy_applied`, offline queueing/sync, and manager decision audit sync.
- A real authenticated cashier/manager ID, authoritative employee identity, server timestamp, and event delivery acknowledgment.

The current demo card terminal intentionally simulates an error. It has no RETURNA assessment lifecycle, no high-risk manager approval flow, and no online event upload yet.

## Connected mode (Dec 9)

The Mode switch at the top of the page has two settings, saved in the browser (`?mode=demo` or `?mode=connected` in the URL overrides it). **Demo** keeps every feature. **Connected to PosSim** switches off the features the PosSim backend does not support. Their code stays in place, their keys are greyed out, and pressing one explains why. Changing the mode restarts the simulation.

In connected mode the register calls PosSim (`possim-api.js`). Open it through `node pos/dev-server.js`, which serves the page and forwards `/api/` to PosSim on port 8080 (`POSSIM_URL` changes that), or from PosSim itself:

| Register step | PosSim call |
| --- | --- |
| Sign on | `POST /auth/login` with the PosSim user name and password (dev seed: `cashier` or `manager`, password `dev-password`) |
| Customer search | `GET /customers?query=` with the phone, else the first and last name, else the customer number |
| Select a customer | `GET /customers/{id}/purchases`, for the receipt shortcuts and already-returned quantities |
| Receipt lookup | `GET /transactions?receiptNumber=` with the barcode field, or the ticket ID filtered by store, register and date |
| First return line | `POST /returns` for that sale, then `POST /returns/{id}/items` per line with reason and condition, never a price |
| Void, change quantity | `DELETE` or `PATCH /returns/{id}/items/{itemId}` |
| Tender | `PUT /returns/{id}/tender` with `CASH`, `ORIGINAL_CARD` or `STORE_CREDIT`, then `POST /returns/{id}/complete` |
| Held for a manager | `POST /returns/{id}/manager-decisions` with `APPROVE` or `DENY`, using the manager's own credentials |
| Clear register | Clears the local transaction only. Open PosSim returns are left unchanged (`return_session_ended` status `interrupted`); PosSim cancel stays `501` |

The refund is PosSim's `refundTotal`: return lines carry no tax in connected mode. There is no 30-day window check, because PosSim has none. A return and a new sale cannot be tendered together.

### Events sent to PosSim (`possim-events.js`)

In connected mode each new event is also converted to PosSim's catalog envelope and posted to `POST /api/v1/pos-events` in the background. PosSim keeps them as an activity log only; risk comes from the return endpoints, so nothing waits for these sends and a failure never stops the register.

- **Which events.** Only the 70 events in PosSim's catalog (`PosEventCatalog.java`). The rest stay local: `sign_on_*`, `commissioned_associate_selected`, `customer_removed`, `item_condition_recorded`, `possim_return_opened`, `assessment_*`, `high_risk_approval_result`, `markdown_approval_requested`, `training_mode_exit`, `register_booted`, `event_batch_sent`. Events recorded before a PosSim sign on, and training transactions, also stay local.
- **Shape.** `details` keeps only the catalog fields, checked with the same rules as `PosEventValidator.java` (types, closed lists, decimal places, and the arithmetic checks). `actor` is always the catalog placeholder, because PosSim records the signed-in employee itself. `operatorId` is the PosSim employee id. `transactionId` is `104-1-<yyyymmdd>-<transaction number>`. `intent.action` is the event name in capitals. `returnId` is added once the PosSim return exists.
- **Field names.** Redacted `field_edited` events use PosSim's field names (`customer_form`, `comment`, `PIN`, `card`, `serial`, `ticket`, `barcode`). Password fields and other redacted fields are not sent.
- **Sending.** Events are queued in localStorage (`fake-pos.possim-outbox.v1`) and sent 1.5 seconds after the last one, up to 100 per batch. Each event is sent only on the session of the employee who was signed on when it happened. A 400 or 409 rejects a whole batch, so the batch is split until the rejected event is found. That event is dropped and noted in the log; the rest are stored. Network errors and 5xx retry with backoff, up to 2 minutes apart.
- **Session changes.** Before a sign off or restart, the queue is sent first (waiting at most 2 seconds). While the manager's credentials are on the session for a decision, sending pauses. If PosSim then signs the session out, the queued events wait for the cashier's next sign on.

`PossimEvents.status()` in the browser console shows the queue, sent and rejected counts, and why each skipped event was skipped.

These events also fill in `itemId` on `return_reason_selected` and `return_comment_saved` for receipt returns (one event per selected line, in both modes). They also add `xstoreTable` to `quantity_change` and `xstoreColumn` and `rtlog` to `line_void` on PosSim return lines.

New local events in connected mode: `possim_return_opened` (`returnId`, `receiptId`) and `assessment_failed` (`returnId`, `httpStatus`, `code`, `returnStatus`). `assessment_submitted` and `assessment_completed` carry `backend: "possim"`, the `returnId`, and PosSim's status, outcome, governing reason and reason codes instead of a risk score.

Off in connected mode:

- Register Options (F8 on the sale screen) and Manage Tills (F10 on sign-on): post void, no sale, paid out, mid-day deposit, reconcile till.
- Training mode (F7 on sign-on).
- Blind returns: No on the proof question, Return Item (F3) and the scan field on the return screen.
- Price Override (F3) on a blind return, and Change Price on return lines (Change Price on sale lines still works).
- Discounts on return lines (discounts on sale lines still work).
- Receipt lookup by card number or serial number.
- New customer (F2 on the search results).
- Cancel (Esc) on the Cash Drawer screen when the transaction has return lines.
- Return lines from a second receipt in the same transaction.

So in connected mode these events are not produced: `post_void`, `no_sale_drawer_open`, `paid_out`, `safe_drop`, `till_reconcile`, `training_mode_enter`, `training_mode_exit`, `blind_return`, `price_override` and `manual_discount_applied` on return lines, `customer_created`, `transaction_cancel_after_drawer` on returns, and `sale_lookup_submitted` with the `payment_card` or `serial_number` method.

## Backend code lists (Dec 9)

Reasons, item conditions and tenders use the backend's values. Reasons: DEFECTIVE, CHANGED_MIND, WRONG_ITEM, DAMAGED. Conditions: NEW, OPENED, DAMAGED, USED. Tenders: Cash, Original Card, Store Credit, sent as CASH, ORIGINAL_CARD, STORE_CREDIT in `tenderType` on tender events and in the payload. Only Cash completes in this simulation; Original Card shows the simulated card-terminal error and Store Credit is not wired up.
