# Frontend events

**Status: event catalog.** [POS events](pos-events.md) stores a batch of these events as client-reported evidence. A stored event is not an activity event and does not decide a refund.

Catalog version `2`. Tables and columns are in [Frontend event tables](frontend-event-schema.md).

## What to send when the cashier presses Tender

Collect the business events for the current return in the order they happened. Pressing **Add Tenders** records `tender_started` and sends the first batch to the POS backend. At that instant the cashier may still have to choose a refund method. Include the choice once it is known. Oracle documents both steps in its register workflow. [Return transactions](https://docs.oracle.com/en/industries/retail/retail-xstore-point-of-service/25.0/rpxug/return-transactions.htm) · [Processing tenders](https://docs.oracle.com/en/industries/retail/retail-xstore-point-of-service/25.0/rpxug/processing-tenders.htm)

The event names below belong to PosSim. **Recorded data** means Oracle documents corresponding fields in its Sales Audit export. **Register action** means Oracle documents what the cashier or register does.

| What happened | Events to send when they occur | Oracle evidence |
| --- | --- | --- |
| Cashier started a return | `return_started`. Carry the return session, register, transaction and operator identifiers on the events that follow. | Register action. Store, workstation, transaction, cashier and time also have recorded counterparts. [Returns](https://docs.oracle.com/en/industries/retail/retail-xstore-point-of-service/25.0/rpxug/return-transactions.htm) · [Sales Audit mapping](https://docs.oracle.com/cd/F13595_01/xocs/pdf/192/html/xstore_merch_impl/ap_mappings.htm) |
| Cashier looked for proof of purchase | `proof_type_selected`, `sale_lookup_submitted`, `sale_lookup_completed`. Preserve each attempt, its method, match outcome and matched receipt reference. Distinguish no receipt from a receipt that could not be verified. | Register actions. A verified return line can also carry the original transaction reference in the export. [Returns](https://docs.oracle.com/en/industries/retail/retail-xstore-point-of-service/25.0/rpxug/return-transactions.htm) · [Sales Audit mapping](https://docs.oracle.com/cd/F13595_01/xocs/pdf/192/html/xstore_merch_impl/ap_mappings.htm) |
| Customer purchase history was used | `customer_attached`, `purchase_history_match`, `purchase_history_miss`, `not_in_history_return_confirmed`. Include the item, customer reference and actual outcome when available. | Register actions for stores configured to use purchase history. [Customer purchase history and blind returns](https://docs.oracle.com/en/industries/retail/retail-xstore-point-of-service/25.0/rpxmo/return-transactions.htm) |
| Cashier chose items, quantities and a reason | `product_scan_submitted`, `product_lookup_completed`, `receipt_item_selection_changed`, `receipt_return_quantities_confirmed`, `return_reason_selected`, `return_line_added`. Include repeated changes, item and line references where available, quantity, refund price and reason code. | Selection and scanning are register actions. Item, quantity, unit price, return status and reason are recorded data. [Returns](https://docs.oracle.com/en/industries/retail/retail-xstore-point-of-service/25.0/rpxug/return-transactions.htm) · [Sales Audit mapping](https://docs.oracle.com/cd/F13595_01/xocs/pdf/192/html/xstore_merch_impl/ap_mappings.htm) |
| A line was changed or removed | Send confirmed quantity changes, `price_override_applied`, `line_void`, and `manual_discount_applied`. Identify the affected line and the change. | Recorded item, void and price-adjustment data. The sequence of edits is additional evidence collected by PosSim. [Sales Audit mapping](https://docs.oracle.com/en/industries/retail/retail-merchandising-foundation-cloud/24.0.101.0/rxmfc/appendix-xstore-sales-audit-mapping-details.htm) |
| A store rule required approval | Send the rule, request, and outcome: `return_window_override_requested` and `return_window_override_result`. Record the approving employee when the approval is verified. | Configurable register action. Oracle gives a maximum blind-return amount as one example. Verification on the time-window prompt is `demo_pin`. [Blind return approval](https://docs.oracle.com/en/industries/retail/retail-xstore-point-of-service/21.0/rpxug/non-merchandise-items-blind-return.htm) |
| Cashier entered tendering or changed the refund method | `tender_started` closes each batch. Include any preceding `tender_option_selected` for this attempt, even if the cashier changed their mind. Include the displayed refund amount and line count. | Add Tenders, original tender selection and choosing another tender are register actions. Tender type and amount also appear in the export. [Processing tenders](https://docs.oracle.com/en/industries/retail/retail-xstore-point-of-service/25.0/rpxug/processing-tenders.htm) · [Sales Audit mapping](https://docs.oracle.com/cd/F13595_01/xocs/pdf/192/html/xstore_merch_impl/ap_mappings.htm) |

**First press and later presses.** Send the events from return start through the first press, inclusive. If the cashier goes back, send events after the last batch the backend acknowledged through the next press. A network retry resends the same event IDs. The backend combines the batches in sequence for that return. A changed line, amount or tender requires a fresh decision before money is released. Keep raw card numbers, PINs, barcode inputs, customer search text and comments out of every batch.

**Decision and audit.** While waiting, the cashier cannot finish this refund. The backend checks the cashier’s session and the stored return, runs Returna, and enforces the result. Approval allows tendering to continue, review locks the refund for a manager, and denial stops it. Store the return ID, attempt, event IDs, server time, score, reasons, policy version and decision together. Append the actual tender outcome, cancellation or manager decision when it happens.

## What an Xstore administrator can read

Start in **Back Office → Reporting → Journal → Electronic Journal** to find a transaction and inspect its receipt. In Xstore Office, the role needs the relevant report privilege. For exported fields, use the Sales Audit mapping only if that integration is deployed. These sources describe different products and releases. [Electronic Journal][ej] · [Xstore Office report privileges][priv] · [Sales Audit mapping][audit]

Use the PosSim event name to find its Oracle counterpart below. **Record** identifies a readable business record. **Outcome only** means an administrator can verify the resulting value. **Workflow only** means Oracle describes the action, but the cited guide does not establish a stored event for it. **Derived** requires comparing records. **Unverified** means no official source reviewed establishes the event.

| PosSim events | What an administrator can verify | Official Oracle reference |
| --- | --- | --- |
| `return_started`, `return_mode_exited` | **Workflow only.** Entering and leaving Return mode are register actions. A journal transaction is insufficient to timestamp either button press. | [Return transactions][ret] |
| `transaction_completed`, `transaction_cancelled`, `return_session_ended` | **Record** for a completed or cancelled transaction. Search by transaction and status. **Outcome only** for a PosSim return session, which can end separately from the sale. | [Electronic Journal][ej] · [Transaction Cancel Detail Report privilege][priv] |
| `customer_created`, `customer_attached` | **Outcome only.** Customer Maintenance shows the saved customer. The Sales Audit customer mapping describes the customer on a transaction where supplied. Neither establishes when the cashier created or attached the customer during the return. | [Customer Maintenance][cust] · [Sales Audit customer mapping][audit] |
| `customer_search_submitted`, `customer_search_completed`, `customer_result_selected`, `customer_profile_viewed`, `customer_search_country_changed` | **Workflow only** for lookup and profile access. No verified admin record of search attempts, result counts, row positions, profile views or country edits. | [Customer Maintenance][cust] |
| `proof_type_selected`, `sale_lookup_submitted`, `sale_lookup_completed`, `sale_lookup_rejected` | **Workflow only** for the attempt, method and failure. **Outcome only** for a successful verified return with a recorded original transaction reference. | [Return transactions][ret] · [Sales Audit item mapping][audit] |
| `receipt_customer_mismatch`, `receipt_return_blocked`, `receipt_quantity_validation_failed` | **Unverified** as stored warnings. Actual original and returned lines can be inspected. A recorded quantity does not recover the rejected quantity or prove a warning appeared. | [Return transactions][ret] · [Electronic Journal][ej] |
| `return_window_override_requested`, `return_window_override_result` | **Unverified** for this specific rule, request, outcome and approving employee. Xstore Office Cloud 26.1.301 documents access to replicated security activity data through RDS. The release note does not identify these particular prompts or fields. | [Security activity replication][sec] |
| `product_scan_submitted`, `product_lookup_completed`, `item_scan`, `item_keyed` | **Workflow only** for scanning or entering an item. A posted item line proves the item was recorded. A scan-versus-key distinction for each merchandise line and a history of unsuccessful scans require deployment-specific evidence. | [Return transactions][ret] · [Sales Audit item mapping][audit] |
| `purchase_history_match`, `purchase_history_miss`, `not_in_history_return_confirmed` | **Workflow only.** Oracle describes purchase-history lookup and the cashier confirmation when an item is missing. A persisted record of each prompt and answer was not verified. | [Returns using customer purchase history][hist] |
| `receipt_item_selection_changed`, `receipt_item_selected_by_id`, `receipt_return_selection_mode`, `receipt_return_quantities_confirmed`, `quantity_change` | **Outcome only.** The recorded lines and quantities can be read. Checkbox changes, select-all, earlier quantities and the confirmation gesture require separate evidence. | [Return transactions][ret] · [Sales Audit item mapping][audit] |
| `sale_line_added`, `return_line_added`, `return_reason_selected`, `return_reason_option_selected`, `price_lookup_completed` | **Record** for the posted line, item, quantity, price and mapped return reason. **Outcome only** for a reason selection or lookup. The record does not timestamp a highlighted option or each price search. | [Sales Audit item mapping][audit] · [Electronic Journal][ej] |
| `return_comment_saved`, `price_override_rejected` | **Unverified** as readable events with the catalog’s character count or rejected amount. The override report documents applied price changes. | [Return workflow][ret] · [Price Override Report][price] |
| `price_override_applied`, `price_override`, `manual_discount_applied` | **Record.** For register sales the Price Override Report lists the item, employee grouping, prices and reason. For discounts inspect the Sales Audit discount line and its type. Confirm the report covers the transaction type before using it for returns. | [Price Override Report][price] · [Sales Audit discount mapping][audit] |
| `line_void`, `post_void` | **Record.** Use the Line Void Report for a removed line and the journal or Post Void Report for a reversal of a transaction. Check export rules before inferring line-level detail from a post-void header. | [Line Void Report](https://docs.oracle.com/en/industries/retail/retail-xstore-point-of-service/21.0/rpsug/line-void-report.htm) · [Electronic Journal][ej] · [Sales Audit void mapping][audit] |
| `blind_return` | **Workflow and outcome.** Inspect the return and original-sale reference when available. An absent reference alone is insufficient to tell whether the customer lacked a receipt or presented one the register could not verify. | [Blind and unverified returns][hist] · [Sales Audit item mapping][audit] |
| `tender_started`, `tender_option_selected`, `cash_tender_amount_accepted` | **Workflow only** for Add Tenders, intermediate choices and acceptance clicks. **Record** for the tender type and amount actually posted. | [Processing tenders][tender] · [Sales Audit tender mapping][audit] |
| `tender_authorization_result`, `cash_tender_validation_failed`, `receipt_method_selected` | **Workflow only** for payment decisions and receipt choices. A posted tender may include authorization details. These sources do not establish a retained record of every decline, invalid cash entry or receipt-choice click. | [Processing tenders][tender] · [Sales Audit tender mapping][audit] |
| `refund_tender_differs_from_original`, `return_split_under_threshold` | **Derived.** Compare linked sale and refund tender records for the first signal. For the second, group candidate returns and apply the store threshold. The resulting pattern does not establish deliberate splitting. | [Sales Audit transaction, item and tender mappings][audit] |
| `cash_drawer_opened`, `no_sale_drawer_open`, `transaction_cancel_after_drawer` | **Record** for a no-sale transaction and for cancellation. The No Sale Report is a place to check drawer activity of that type. The sources do not establish a sensor log of every physical opening or a drawer-before-cancel sequence. | [Electronic Journal][ej] · [No Sale and cancellation reports][priv] |
| `training_mode_enter` | **Record.** The Sales Audit transaction mapping identifies entry to training mode. A peak-hour flag is calculated from store hours. | [Sales Audit transaction types][audit] |
| `paid_out`, `safe_drop`, `till_reconcile` | **Record.** Inspect the pay-out, mid-day deposit or till pickup, and reconcile records respectively. For reconciliation the mapping identifies totals per counted tender. Any comparison with an expected or authorized amount also needs that separate amount. | [Sales Audit tender-control mappings][audit] |
| `return_session_interrupted`, `simulation_restarted`, `event_history_exported`, `screen_transition`, `field_edited`, `selection_changed`, `ui_control_activated`, `ui_shortcut_activated`, `ui_keyboard_action` | **Unverified.** These are PosSim observations. The documented journal shows transaction details. No Oracle admin source reviewed establishes this browser, keyboard or screen history. | [Scope of the Electronic Journal][ej] |

[ej]: https://docs.oracle.com/en/industries/retail/retail-xstore-point-of-service/25.0/rpxmg/electronic-journal.htm
[priv]: https://docs.oracle.com/en/industries/retail/retail-xstore/25.0/rxbug/roles-users-and-security-access.htm
[audit]: https://docs.oracle.com/en/industries/retail/retail-merchandising-foundation-cloud/24.0.101.0/rxmfc/appendix-xstore-sales-audit-mapping-details.htm
[ret]: https://docs.oracle.com/en/industries/retail/retail-xstore-point-of-service/25.0/rpxug/return-transactions.htm
[hist]: https://docs.oracle.com/en/industries/retail/retail-xstore-point-of-service/25.0/rpxmo/return-transactions.htm
[tender]: https://docs.oracle.com/en/industries/retail/retail-xstore-point-of-service/25.0/rpxug/processing-tenders.htm
[cust]: https://docs.oracle.com/en/industries/retail/retail-xstore-point-of-service/25.0/rpxmg/customer-maintenance1.htm
[sec]: https://docs.oracle.com/en/industries/retail/retail-xstore-cloud/26.1.301.0/xocrr/c_feature_summary.htm
[price]: https://docs.oracle.com/en/industries/retail/retail-xstore-point-of-service/21.0/rpsug/price-override-report.htm

## Three parts of this catalog

| Part | Contents |
| --- | --- |
| [Events](#events) | Event names and their `details`. |
| [Controls that only record activation](#controls-that-only-record-activation) | Activating the control records `ui_control_activated`. The control does not finish a business operation. |
| [Fraud signals](#fraud-signals) | Fraud-signal events and their `details`. |

`register`, `intent`, `operatorId`, and `approvingUserId` are envelope fields. The event tables list `details` only.

## Envelope

Every event in this catalog uses this object. `details` is the only part that changes by event, except where an event sets an envelope field to null.

| Field | Value |
| --- | --- |
| `event` | Event name from this catalog. |
| `eventId` | Unique event identifier. Format is not specified. |
| `occurredAt` | Client time, UTC. |
| `sequence` | Global event sequence number. |
| `returnSessionId` | Active return session identifier, or null. |
| `returnSequence` | Sequence within the return session, or null. |
| `transactionId` | Current transaction identifier, or null when the action has no transaction number. `training_mode_enter` is the specified null case. |
| `operatorId` | POS employee id of the cashier. Returna groups events by this id. |
| `approvingUserId` | POS employee id of the manager who approved an override on this event, or null when this event has no override. |
| `actor.id` | Null. |
| `actor.role` | `cashier`. |
| `actor.identitySource` | `demo-placeholder-not-authenticated`. |
| `register.organizationId` | Compared with Xstore `ORGANIZATION_ID`. |
| `register.storeId` | Compared with Xstore `RTL_LOC_ID`. |
| `register.workstationId` | Compared with Xstore `WKSTN_ID`. |
| `register.businessDate` | `yyyy-MM-dd`. Compared with Xstore `BUSINESS_DATE`. |
| `register.tillId` | Till attached to the register. |
| `register.transSeq` | Compared with Xstore `TRANS_SEQ`, or null before a transaction number exists. |
| `intent.action` | Action the cashier selected. Allowed values are not listed. |
| `intent.entryMethod` | `scan`, `keyed`, `selected`, or `shortcut`. |
| `screen` | POS screen identifier. Allowed values are not listed. |
| `source` | `pos`. |
| `details` | Event-specific object. |
| `persisted` | Whether the write succeeded. |

`operatorId` and `approvingUserId` are the employee ids used for comparison. `actor.id` stays null. The session is not a directory login.

`sequence` numbers recorded events in order. `occurredAt` is the client timestamp of the event. This catalog does not define a tie-break if they disagree.

Scan versus key entry is `intent.entryMethod` `scan` or `keyed`. `product_scan_submitted` and `sale_line_added` have no `entryMethod` in `details`. `item_scan` and `item_keyed` set `entryMethod` on both `intent` and `details`.

Earlier events are reconstructed from `sequence`, `occurredAt`, `screen`, and the history. There is no `previousEventId`. The event has no server timestamp and no field that records a backend acknowledgement.

## Example

Valid payload for an event. Identifier strings, `intent.action`, `screen`, and the register numbers are examples. They are not required formats. `choice` is an allowed `proof_type_selected` value. `source`, `actor.role`, and `actor.identitySource` are the specified values.

```json
{
  "event": "proof_type_selected",
  "eventId": "evt-1042-3-000012",
  "occurredAt": "2026-12-08T18:02:11.430Z",
  "sequence": 12,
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
```

Later JSON blocks are fragments. A fragment shows `details` and any envelope field that the event changes. It is not a wire payload. Build the wire payload from the [envelope](#envelope).

## Withheld

| Absent | Meaning |
| --- | --- |
| Directory user id | `actor.id` is null. Comparison uses `operatorId`. |
| Directory manager id | Comparison uses `approvingUserId`, which is null when the event has no override. |
| `previousEventId` | Not a field. |
| Backend acknowledgement | Not a field. |
| Server timestamp | `occurredAt` is the client time. |
| Raw sensitive values | See [Privacy](#privacy). |

## Privacy

| Events | Withheld |
| --- | --- |
| `customer_search_submitted`, `customer_search_completed` | The search values. `criteriaFields` names the fields that were filled. |
| `customer_created` | Customer form contents. |
| `sale_lookup_submitted` | Raw barcode, ticket, card, and serial values. `fieldsPresent` names the fields that were filled. |
| `return_window_override_result` | The PIN. `verification` is `demo_pin`. |
| `product_scan_submitted` | Raw barcode or item input. `queryLength` is sent instead. |
| `item_scan`, `item_keyed` | The raw barcode and the keyed item text are not fields. `item_scan` follows the same withholding as `product_scan_submitted`. |
| `field_edited` | Values for `customer_form`, `comment`, `PIN`, `card`, `serial`, `ticket`, and `barcode`. Those edits send `beforeLength` and `afterLength`. |
| `return_comment_saved` | Comment text. `commentTextCaptured` is `false`. `characterCount` and `provided` are sent. |
| `price_override_applied`, `price_override` | Free-text justification. On `price_override_applied`, `justificationCaptured` is `false`. |
| `selection_changed` | A sensitive selection may be null. |

## Events

`When` is stated only where this catalog gives the trigger. `Not specified` means the catalog does not name the trigger.

### Return session

| Event | When | `details` | Allowed values |
| --- | --- | --- | --- |
| `return_started` | Starts a return session. | `returnPath` | `returnPath` begins as not-yet-selected. The literal for that initial value is not given. |
| `screen_transition` | Screen change. | `from`, `to` | |
| `return_mode_exited` | Leaving return mode. | `returnLinesRemainInTransaction` | |
| `transaction_cancelled` | Not specified. | `cartLineCount`, `returnLineCount` | |
| `return_session_ended` | Not specified. | `status`, `reason` | `status`: `cancelled`, `completed`, `interrupted`. |
| `return_session_interrupted` | The `reason` is the recorded cause. | `reason` | `cashier_cancelled_transaction`, `simulation_restarted`, `page_closed_or_reloaded`, `previous_page_ended_without_close`, `new_return_started_before_previous_closed`. |
| `simulation_restarted` | Not specified. | `cartLineCount` | |
| `event_history_exported` | Not specified. | `exportedEventCount` | |

### Customer

| Event | When | `details` |
| --- | --- | --- |
| `customer_search_submitted` | Not specified. | `criteriaFields`, `country` |
| `customer_search_completed` | Not specified. | `criteriaFields`, `country`, `resultCount` |
| `customer_result_selected` | Not specified. | `customerId`, `resultIndex` |
| `customer_profile_viewed` | Not specified. | `customerId`, `activityCount` |
| `customer_attached` | Not specified. | `customerId` |
| `customer_created` | Not specified. | `customerId`, `country`, `createdFromReturnFlow` |
| `customer_search_country_changed` | Not specified. | `before`, `after` |

Search values and customer form contents are withheld. See [Privacy](#privacy).

### Sale lookup and receipt

| Event | When | `details` | Allowed values |
| --- | --- | --- | --- |
| `proof_type_selected` | Not specified. | `choice` | `receipt_or_other_proof`, `blind_return`. |
| `sale_lookup_submitted` | Not specified. | `lookupMethod`, `fieldsPresent` | `lookupMethod`: `transaction_barcode`, `ticket_details`, `payment_card`, `serial_number`. |
| `sale_lookup_rejected` | Lookup rejected for `reason`. | `lookupMethod`, `reason` | `reason`: `partial_ticket_details`, `invalid_card_lookup_input`, `missing_lookup_criteria`. |
| `sale_lookup_completed` | Lookup finished. | Depends on `result`. | `result`: `match`, `no_match`. |
| `receipt_customer_mismatch` | Not specified. | `receiptId`, `attachedCustomerId` | |
| `receipt_return_blocked` | Blocked for `reason`. | `receiptId`, `reason` | `reason`: `all_lines_already_returned`. |
| `return_window_override_requested` | Not specified. | `receiptId`, `receiptAgeDays`, `windowDays` | |
| `return_window_override_result` | Result of the override check. | `receiptId`, `result`, `verification` | `result`: `approved`, `rejected`. `verification`: `demo_pin`. |

Raw lookup values and the PIN are withheld. See [Privacy](#privacy).

Fragment. `sale_lookup_completed` when `result` is `match`:

```json
{
  "event": "sale_lookup_completed",
  "details": {
    "lookupMethod": "transaction_barcode",
    "result": "match",
    "receiptId": "1042-2-20261201-411",
    "receiptAgeDays": 7,
    "eligibleLineCount": 2
  }
}
```

Fragment. `sale_lookup_completed` when `result` is `no_match`. `receiptId`, `receiptAgeDays`, and `eligibleLineCount` are not in this shape.

```json
{
  "event": "sale_lookup_completed",
  "details": {
    "lookupMethod": "transaction_barcode",
    "result": "no_match"
  }
}
```

`lookupMethod` in both fragments is an example of an allowed method. `receiptId`, `receiptAgeDays`, and `eligibleLineCount` are examples.

### Item lookup and history

| Event | When | `details` | Allowed values |
| --- | --- | --- | --- |
| `product_scan_submitted` | Not specified. | `queryLength`, `screen` | No `entryMethod`. `details.screen` is separate from the envelope `screen`. |
| `product_lookup_completed` | Lookup finished. | Depends on `result`. | `result`: `match`, `no_match`. |
| `sale_line_added` | Not specified. | `itemId`, `quantity`, `unitPrice` | No `entryMethod`. |
| `purchase_history_match` | Not specified. | `itemId`, `customerId` | |
| `purchase_history_miss` | Not specified. | `itemId`, `customerId`, `confirmationRequired` | |
| `not_in_history_return_confirmed` | Records the confirmation value, including `false`. | `itemId`, `confirmed` | `confirmed`: `true`, `false`. |

The raw scan or item input is withheld. See [Privacy](#privacy).

Fragment. `product_lookup_completed` when `result` is `match`:

```json
{
  "event": "product_lookup_completed",
  "details": {
    "result": "match",
    "itemId": "100459821",
    "unitPrice": 45.0
  }
}
```

Fragment. `product_lookup_completed` when `result` is `no_match`. `itemId` and `unitPrice` are not in this shape.

```json
{
  "event": "product_lookup_completed",
  "details": {
    "result": "no_match",
    "queryLength": 12
  }
}
```

`itemId`, `unitPrice`, and `queryLength` are examples.

### Receipt selection

| Event | When | `details` | Allowed values |
| --- | --- | --- | --- |
| `receipt_item_selection_changed` | Selection or deselection. | `receiptId`, `itemId`, `selected` | |
| `receipt_item_selected_by_id` | Not specified. | `receiptId`, `itemId` | |
| `receipt_return_selection_mode` | Not specified. | `mode`, `selectedLineCount` | `mode`: `selected_lines`, `all_eligible_lines`. |
| `receipt_quantity_validation_failed` | Quantity validation failed. | `receiptId`, `itemId`, `requestedQuantity`, `maximumEligible` | |
| `receipt_return_quantities_confirmed` | Not specified. | `receiptId`, `items`, `totalQuantity` | Each `items` entry has `itemId` and `quantity`. |

### Reason, price, and return line

| Event | When | `details` | Allowed values |
| --- | --- | --- | --- |
| `return_reason_option_selected` | Not specified. | `reasonCode` | |
| `return_reason_selected` | Not specified. | `reasonCode`, `itemId`, `returnPath` | |
| `return_comment_saved` | Not specified. | `itemId`, `provided`, `characterCount`, `commentTextCaptured` | `commentTextCaptured` is `false`. |
| `price_lookup_completed` | Not specified. | `itemId`, `result`, `unitPrice` | Allowed `result` values are not listed. |
| `price_override_rejected` | Rejected for `reason`. | `itemId`, `reason` | `reason`: `non_positive_price`. |
| `price_override_applied` | Not specified. | `itemId`, `beforeUnitPrice`, `afterUnitPrice`, `changeAmount`, `justificationCaptured` | `justificationCaptured` is `false`. No `reasonCode` in `details`. |
| `return_line_added` | Not specified. | `itemId`, `quantity`, `unitRefundPrice`, `priceSource`, `reasonCode`, `returnPath`, `receiptId` | `receiptId` applies to receipt returns. `reasonCode` and `returnPath` apply to blind returns as appropriate. |

Comment text and price-override justification are withheld. See [Privacy](#privacy).

`return_line_added` does not say whether a field that does not apply is null or omitted.

### Tender and completion

| Event | When | `details` | Allowed values |
| --- | --- | --- | --- |
| `tender_started` | Not specified. | `returnLineCount`, `refundAmount` | |
| `tender_option_selected` | On selection. | `tenderType` | |
| `tender_authorization_result` | Records `result`. | `tenderType`, `result` | The only specified `result` is `simulated_failure`. |
| `cash_tender_validation_failed` | Validation failed for `reason`. | `reason`, `amountEntered`, `totalDue` | `reason`: `amount_not_positive`, `amount_below_total`. `amountEntered` and `totalDue` apply to `amount_below_total`. |
| `cash_tender_amount_accepted` | Not specified. | `amount`, `change`, `refundAmount` | |
| `receipt_method_selected` | Not specified. | `method` | `email`, `print`. |
| `cash_drawer_opened` | Records the open. | `simulated` | `simulated` is `true`. |
| `transaction_completed` | Not specified. | `returnLineCount`, `refundAmount`, `tenderType` | |

`cash_tender_validation_failed` does not say whether `amountEntered` and `totalDue` are null or omitted when `reason` is `amount_not_positive`.

### Fields, selections, and controls

| Event | When | `details` | Allowed values |
| --- | --- | --- | --- |
| `field_edited` | An edit of `field`. | See the fragments below. | |
| `selection_changed` | The selection changed. | `field`, `before`, `after`, `valueRedacted`, `editNumberForField` | A sensitive value may be null. |
| `ui_control_activated` | Activation of a button, customer row, receipt line, reason option, tender option, country option, or sample shortcut. | `control.controlId`, `control.label`, `inputMethod`, `screen` | `details.screen` is separate from the envelope `screen`. Allowed `inputMethod` values are not listed. |
| `ui_shortcut_activated` | Shortcut. | `key`, `action` | |
| `ui_keyboard_action` | Keyboard action. | `key`, `action` | `action`: `submit_active_screen`. |

`field_edited` always includes `field`, `editNumberForField`, `inputType`, and `valueRedacted`. Allowed `inputType` values are not listed.

Fragment. Numeric `field_edited` adds `before` and `after`:

```json
{
  "event": "field_edited",
  "details": {
    "field": "quantity",
    "editNumberForField": 2,
    "inputType": "numeric",
    "valueRedacted": false,
    "before": 1,
    "after": 3
  }
}
```

Fragment. Redacted `field_edited` adds `beforeLength` and `afterLength` instead of the text. Redacted `field` values are `customer_form`, `comment`, `PIN`, `card`, `serial`, `ticket`, and `barcode`.

```json
{
  "event": "field_edited",
  "details": {
    "field": "comment",
    "editNumberForField": 1,
    "inputType": "text",
    "valueRedacted": true,
    "beforeLength": 0,
    "afterLength": 12
  }
}
```

`inputType`, lengths, and the numeric before/after values in those fragments are examples. `field` `comment` is one of the redacted names.

## Controls that only record activation

Activation records `ui_control_activated` and does not complete a business operation.

- Help
- Sell Non-Merch
- Extended Transaction
- Register Options
- Find Item
- Customer Options
- Resume Transaction
- Edit Customer
- Change Item
- Add Discount
- Return Non-Merch
- Item Lookup

## Comparison with Xstore

Returna compares ingested events with Xstore. Sample ids in this document are not store configuration.

Join keys on the event:

| Event field | Compared with |
| --- | --- |
| `register.organizationId`, `register.storeId`, `register.workstationId`, `register.businessDate`, `register.transSeq` | `TRN_TRANS` primary key. The same store, register, business date, and transaction number on POSLog and on RTLOG `THEAD`. |
| `register.tillId` | Till on `TSN_TNDR_CONTROL_TRANS`. |
| `operatorId` | Cashier on the electronic journal and on RTLOG `THEAD`. |
| `approvingUserId` | Overriding employee on a security activity and on a price or tender override. |
| `intent.action` | Action id bound in `ActionConfig.xml` to a chain in `OpChainConfig.xml`. |
| `intent.entryMethod` | `scan` or `keyed` on `item_scan` and `item_keyed`. Returna counts those two events for one `transactionId`. No ratio threshold is defined. |
| `occurredAt` | Client time. `TRN_TRANS` has its own begin and end timestamps. |

The same approving user on many `price_override` and `manual_discount_applied` events for one `operatorId` is the collusion comparison. No count threshold is defined. Collusion is not its own event.

### Record names

| Name | What this catalog means |
| --- | --- |
| `TRN_LINEITM` | `TRN_TRANS_LINEITM` |
| `TRN_LINEITM_MOD` | `TRSL_RETAIL_PRICE_MOD` |
| `TSN_TNDR_CONTROL` | `TSN_TNDR_CONTROL_TRANS` |
| `JOURNAL_DATA` | Receipt-level journal replay. Register descriptions name the local POSLog CLOB `TRN_POSLOG_DATA`. |
| `details.xstoreTable`, `details.xstoreColumn`, `details.xstoreTransTypCode`, `details.poslogEntry`, `details.rtlog` | Labels on the event. `details.rtlog` values such as `excluded_from_net_titem` and `THEAD_PVOID` are not RTLOG record types. |

### Database records

`TRN_TRANS` is one header per auditable register event. Primary key: `ORGANIZATION_ID`, `RTL_LOC_ID`, `BUSINESS_DATE`, `WKSTN_ID`, `TRANS_SEQ`.

| Column | Role in the comparison |
| --- | --- |
| `TRANS_TYPCODE` | `RETAIL_SALE`, `POST_VOID`, `NO_SALE`, `TENDER_CONTROL`, `TILL_CONTROL`, `TRAINING_MODE_ENTRY`, `SESSION_CONTROL`. |
| `TRANS_STATCODE` | `COMPLETE`, `IN_PROGRESS`, `CANCEL`, `SUSPEND`. |
| `POST_VOID_FLAG` | The sale was reversed after completion. |
| `BEGIN_DATETIME`, `END_DATETIME` | Register timestamps, distinct from `occurredAt`. |
| `SUBTOTAL`, `TAXTOTAL`, `TOTAL` | Basket amounts. |

A return stays `TRANS_TYPCODE` `RETAIL_SALE`. The return is on the line.

`TRN_TRANS_LINEITM` is the line parent. The line key adds `RTRANS_LINEITM_SEQ`. `TRSL_SALE_LINEITM` adds `ITEM_ID`, `QUANTITY`, `UNIT_PRICE`, `EXTENDED_AMT`, `RETURN_FLAG`, and `RETURN_TYPCODE`.

| Return | Line |
| --- | --- |
| Verified | `RETURN_FLAG` `1`. Original sale key: `ORIG_RTL_LOC_ID`, `ORIG_BUSINESS_DATE`, `ORIG_WKSTN_ID`, `ORIG_TRANS_SEQ`. |
| Blind | `RETURN_TYPCODE` `BLIND` or `UNVERIFIED`. The original sale key is empty. |

`TRSL_RETAIL_PRICE_MOD` is one row per discount, deal, coupon, or manual override on `RTRANS_LINEITM_SEQ`, with `REASON_CODE`, `DEAL_ID`, and the modifier amount. A voided modifier is mapped to a zero discount reference in RTLOG. RTLOG `TDISC` is this row.

`TSN_TNDR_CONTROL_TRANS` holds tender-control and till-accountability amounts: till count, reconcile, paid-in, paid-out, loan, and safe drop or mid-day pickup. The header `TRANS_TYPCODE` is `TENDER_CONTROL` or `TILL_CONTROL`. Over or short is the expected tender total compared with the declared count.

### POSLog and the electronic journal

Registers replicate transactions to Xcenter. Xcenter broadcasts that POSLog. The register does not write the RTLOG file.

The electronic journal searches replicated transactions by store, register, ticket, cashier, type, status, business date, tender, and total. Post-void journal detail includes the original store, register, and business date. Retail-sale detail includes item, discount, price, extended price, tender, and totals as rung.

Oracle documents how POSLog fields map to the Sales Audit export. For readable evidence of a particular action, use the [administrator event table](#what-an-xstore-administrator-can-read) and the store’s release and configuration. [Sales Audit mapping][audit]

### Security activity

Xstore Office Cloud 26.1.301 documents replication of the Xcenter security activity log to RDS. Coverage of individual register prompts, failed checks and approving employee IDs requires verification for the installation. [Oracle release notes][sec]

The comparison fields for an override are `operatorId`, `approvingUserId`, `intent.action`, and `register`.

### ReSA RTLOG

Two broadcast paths are documented for Sales Audit:

| Path | Output |
| --- | --- |
| ReSA flat file | RTLOG. Mapping file `RTLogMappingConfig.xml`. Layout file `RTLogFormatConfig.xml`. |
| ReSA REST | JSON of the transaction, from Xstore 21. A YAML mapping can change the JSON. |

RTLOG is fixed-width. Amounts use four implied decimal places. Record order and parent:

| Record | Parent | Contents used in comparison |
| --- | --- | --- |
| `FHEAD` | File | File create time, store, business date. |
| `THEAD` | File | Register, transaction number, cashier, timestamp, transaction type, status, reason. |
| `TITEM` | `THEAD` | Item, quantity, unit retail, item status. Verified returns repeat the original store, date, register, and transaction. |
| `TDISC` | `TITEM` | Promotion id, discount type, markdown amount. |
| `TTAX` | `TITEM` | Tax code and amount. `TGTAX` is header-level tax when tax is not stored per item. |
| `TTEND` | `THEAD` | Tender group, tender id, amount, token, auth code. |
| `TTAIL` | `THEAD` | Count of detail lines. |
| `FTAIL` | File | Count of body lines. |

Item status values from the Sales Audit mapping appendix: `S` sale, `R` return, `V` void.

Xstore type to ReSA type, from that appendix:

| Xstore | ReSA type | Subtype |
| --- | --- | --- |
| `RETAIL_SALE` complete | `SALE` | `SALE` |
| `RETAIL_SALE` cancel | `VOID` | `CANCEL` |
| `POST_VOID` | `PVOID` | `VOID` |
| `NO_SALE` | `NOSALE` | `NOSALE` |
| `TRAINING_MODE_ENTRY` | `OTHER` | `NTRAIN` |
| `TENDER_CONTROL` till reconcile | `CLOSE` and `TOTAL` | `CTILL` and `CTILLT` |
| `TENDER_CONTROL` paid out | `PAIDOU` | `POTILL` |
| `TENDER_CONTROL` mid-day deposit or pickup | `PULL` | `PUTILL` |

Line export is three different cases. They are not the same rule.

| Case | What the mapping describes |
| --- | --- |
| Suspended, cancelled, or post-void transaction | The line item is not exported. |
| Line removed during the basket | `VOID_FLAG` remains on `TRN_TRANS_LINEITM`. The broadcaster omits voided lines from net RTLOG totals. `line_void` with `position` `before_tender` uses the label `excluded_from_net_titem` for this case. |
| Voided line exported on a completed sale or return | A second `TITEM` with status `V` is written beside the original `S` or `R`. ReSA nets that pair to zero. |

`THEAD` for `POST_VOID` carries the original transaction number and register. That header mapping does not turn the missing post-void lines into the net-zero pair.

Out-of-box reason codes cited from the same appendix: post-void `PV1` cashier error, `PV2` supervisor discretion, `PV3` customer satisfaction. No-sale codes `NS1`–`NS5` include making change and petty cash; the sample below uses `NS1` for making change. Paid-out codes `PO1`–`PO5` include supplies, delivery, and postage. Retailers add price-override and discount codes to the Xstore reason set. ReSA remaps that set into its own reason types. `PRICE_MATCH` and `EMPLOYEE` in the fragments below are examples, not codes from that table.

Tender groups cited from the appendix and used as sample values: cash `CASH` / `1000`, Visa credit `CCARD` / `3000`, gift certificate and merchandise credit `VOUCH`. The samples are not a store's tender configuration.

Training sales are kept out of financial totals. The `TRAINING_MODE_ENTRY` header can still be mapped.

## Fraud signals

Each fragment is the `details` object plus envelope fields that differ from a routine sale event. `approvingUserId` stays null unless the fragment sets it. Example ids are examples.

### Sweethearting and scan avoidance

`item_keyed` and `item_scan` are the scan/keyed pair. Returna counts them per `transactionId`. `line_void` is the before-tender case in the RTLOG line-export table, separate from the net-zero `TITEM` pair. `quantity_change` records a quantity edit; `direction` `reduced` is the case called out for comparison.

Fragment. `item_keyed`:

```json
{
  "event": "item_keyed",
  "intent": { "action": "ITEM_KEYED", "entryMethod": "keyed" },
  "details": {
    "itemId": "100459821",
    "quantity": 1,
    "unitPrice": 45.0,
    "entryMethod": "keyed",
    "xstoreTable": "TRSL_SALE_LINEITM",
    "poslogEntry": "keyed"
  }
}
```

Fragment. `item_scan` changes the entry fields. The other `item_keyed` details stay.

```json
{
  "event": "item_scan",
  "intent": { "action": "ITEM_SCAN", "entryMethod": "scan" },
  "details": {
    "entryMethod": "scan",
    "poslogEntry": "scan"
  }
}
```

Fragment. `line_void`. `position` `before_tender` is the specified case. `rtlog` here is the label for "omitted from net RTLOG totals," not the paired `S`/`V` export.

```json
{
  "event": "line_void",
  "intent": { "action": "LINE_VOID", "entryMethod": "selected" },
  "details": {
    "itemId": "100459821",
    "quantity": 1,
    "originalAmount": 45.0,
    "finalAmount": 0.0,
    "reasonCode": "CASHIER_ERROR",
    "position": "before_tender",
    "lineSequence": 2,
    "xstoreColumn": "TRN_TRANS_LINEITM.VOID_FLAG",
    "rtlog": "excluded_from_net_titem"
  }
}
```

`reasonCode` `CASHIER_ERROR` is an example. Allowed `position` values other than `before_tender` are not listed.

Fragment. `quantity_change`. `direction` is `reduced` or `increased`. The amounts in the fragment match quantity `3` then `1` at unit price `45.0`.

```json
{
  "event": "quantity_change",
  "intent": { "action": "QUANTITY_CHANGE", "entryMethod": "keyed" },
  "details": {
    "itemId": "100459821",
    "beforeQuantity": 3,
    "afterQuantity": 1,
    "direction": "reduced",
    "unitPrice": 45.0,
    "originalAmount": 135.0,
    "finalAmount": 45.0,
    "xstoreTable": "TRSL_SALE_LINEITM"
  }
}
```

### Blind returns and refund fraud

Fragment. `blind_return`. The original sale key is null. `rtlogItemStatus` `R` is the return item status from the appendix, not a record type.

```json
{
  "event": "blind_return",
  "returnSessionId": "rs-18",
  "returnSequence": 4,
  "intent": { "action": "BLIND_RETURN", "entryMethod": "keyed" },
  "details": {
    "returnPath": "blind_return",
    "itemId": "100459821",
    "quantity": 1,
    "reasonCode": "CHANGED_MIND",
    "originalAmount": 45.0,
    "finalAmount": 45.0,
    "receiptId": null,
    "originalStoreId": null,
    "originalWorkstationId": null,
    "originalBusinessDate": null,
    "originalTransSeq": null,
    "xstoreColumn": "TRSL_SALE_LINEITM.RETURN_TYPCODE",
    "rtlogItemStatus": "R"
  }
}
```

`reasonCode` `CHANGED_MIND` is an example.

Fragment. `refund_tender_differs_from_original`. The sample is original tender group `CCARD` and refund tender group `CASH`. A gift-card sample uses refund group `VOUCH`, which is the appendix group for gift certificate and merchandise credit.

```json
{
  "event": "refund_tender_differs_from_original",
  "returnSessionId": "rs-19",
  "returnSequence": 9,
  "intent": { "action": "REFUND_TENDER_SELECTED", "entryMethod": "selected" },
  "details": {
    "returnPath": "receipt",
    "receiptId": "1042-2-20261201-411",
    "originalStoreId": "1042",
    "originalWorkstationId": "2",
    "originalBusinessDate": "2026-12-01",
    "originalTransSeq": 411,
    "originalTenderType": "credit",
    "originalResaTenderGroup": "CCARD",
    "refundTenderType": "cash",
    "refundResaTenderGroup": "CASH",
    "originalAmount": 45.0,
    "finalAmount": 45.0,
    "rtlog": "TTEND"
  }
}
```

`rtlog` `TTEND` names the RTLOG tender record. The original sale key fields are examples.

Fragment. `return_split_under_threshold`. `approvingUserId` is null. Each piece in the sample stayed under `managerApprovalThreshold`, so no manager approved it. `relatedTransactionIds` includes this event's transaction id.

```json
{
  "event": "return_split_under_threshold",
  "approvingUserId": null,
  "returnSessionId": "rs-21",
  "returnSequence": 6,
  "transactionId": "1042-3-20261208-446",
  "intent": { "action": "RETURN_COMPLETED", "entryMethod": "selected" },
  "details": {
    "itemId": "100459821",
    "customerId": "C-18",
    "refundAmount": 49.0,
    "managerApprovalThreshold": 50.0,
    "underThreshold": true,
    "splitIndex": 2,
    "relatedTransactionIds": [
      "1042-3-20261208-444",
      "1042-3-20261208-446"
    ],
    "originalAmount": 49.0,
    "finalAmount": 49.0
  }
}
```

The threshold, amounts, and ids are examples. `underThreshold` is `true` when `refundAmount` is below `managerApprovalThreshold`.

### Discount and price override

`changeAmount` is `finalAmount - originalAmount`. The free-text justification is withheld. `reasonCode` is a code.

Fragment. `price_override`:

```json
{
  "event": "price_override",
  "approvingUserId": "9001",
  "intent": { "action": "PRICE_OVERRIDE", "entryMethod": "keyed" },
  "details": {
    "itemId": "100459821",
    "reasonCode": "PRICE_MATCH",
    "originalAmount": 45.0,
    "finalAmount": 19.99,
    "changeAmount": -25.01,
    "beforeUnitPrice": 45.0,
    "afterUnitPrice": 19.99,
    "xstoreTable": "TRSL_RETAIL_PRICE_MOD",
    "rtlog": "TDISC"
  }
}
```

`19.99 - 45.0 = -25.01`. `approvingUserId` and `reasonCode` are examples. `rtlog` `TDISC` names the RTLOG discount record.

Fragment. `manual_discount_applied`. Deal-engine promotions on `TRSL_RETAIL_PRICE_MOD` use `DEAL_ID`. This event is the cashier-entered discount.

```json
{
  "event": "manual_discount_applied",
  "approvingUserId": "9001",
  "intent": { "action": "MANUAL_DISCOUNT_APPLIED", "entryMethod": "selected" },
  "details": {
    "itemId": "100459821",
    "reasonCode": "EMPLOYEE",
    "discountType": "manual",
    "originalAmount": 45.0,
    "finalAmount": 22.5,
    "changeAmount": -22.5,
    "xstoreTable": "TRSL_RETAIL_PRICE_MOD",
    "rtlog": "TDISC"
  }
}
```

### Transaction manipulation and skimming

Fragment. `post_void`. `reasonCode` is `PV1`, `PV2`, or `PV3`. Lines of a post-void transaction are in the "not exported" row above. `elapsedSecondsAfterComplete` in the fragment is an example, not a required gap.

```json
{
  "event": "post_void",
  "approvingUserId": "9001",
  "transactionId": "1042-3-20261208-452",
  "register": { "transSeq": 452 },
  "intent": { "action": "POST_VOID", "entryMethod": "selected" },
  "details": {
    "voidedTransactionId": "1042-3-20261208-430",
    "voidedTransSeq": 430,
    "originalTenderType": "cash",
    "originalResaTenderGroup": "CASH",
    "originalAmount": 86.4,
    "finalAmount": 0.0,
    "reasonCode": "PV1",
    "elapsedSecondsAfterComplete": 40,
    "xstoreTransTypCode": "POST_VOID",
    "rtlog": "THEAD_PVOID"
  }
}
```

`THEAD_PVOID` is a label for ReSA type `PVOID` / subtype `VOID` on `THEAD`.

Fragment. `transaction_cancel_after_drawer`. Item lines for a cancelled transaction are not exported.

```json
{
  "event": "transaction_cancel_after_drawer",
  "intent": { "action": "TRANSACTION_CANCEL", "entryMethod": "selected" },
  "details": {
    "cartLineCount": 4,
    "returnLineCount": 0,
    "originalAmount": 180.0,
    "finalAmount": 0.0,
    "afterDrawerOpen": true,
    "afterReceiptPrintAttempt": false,
    "reasonCode": "CASHIER_CANCELLED",
    "xstoreTransStatCode": "CANCEL",
    "rtlog": "header_only_void_cancel"
  }
}
```

`header_only_void_cancel` is a label for the appendix mapping of a cancelled `RETAIL_SALE` to ReSA `VOID` / `CANCEL` without exported item lines. Counts, amount, flags, and `reasonCode` in the fragment are examples. The catalog does not say the event is emitted only when a drawer has opened.

Fragment. `no_sale_drawer_open`. `simulated` is `true`. Sample `reasonCode` is `NS1`.

```json
{
  "event": "no_sale_drawer_open",
  "approvingUserId": "9001",
  "intent": { "action": "NO_SALE_DRAWER_OPEN", "entryMethod": "selected" },
  "details": {
    "reasonCode": "NS1",
    "drawerOpened": true,
    "simulated": true,
    "xstoreTransTypCode": "NO_SALE",
    "rtlog": "THEAD_NOSALE"
  }
}
```

`THEAD_NOSALE` is a label for ReSA `NOSALE` / `NOSALE`.

Fragment. `training_mode_enter`. Envelope `transactionId` and `register.transSeq` are null until a training transaction is numbered. `storeLocalHour` is the store's local hour. `peakWindow` is `true` when that hour falls in the store's configured peak. The peak hours are not listed here. No timezone field is on the event, so `storeLocalHour` is not derived from `occurredAt` by this catalog.

```json
{
  "event": "training_mode_enter",
  "transactionId": null,
  "approvingUserId": "9001",
  "register": { "transSeq": null },
  "intent": { "action": "TRAINING_MODE_ENTER", "entryMethod": "selected" },
  "details": {
    "mode": "enter",
    "storeLocalHour": 14,
    "peakWindow": true,
    "xstoreTransTypCode": "TRAINING_MODE_ENTRY",
    "rtlog": "THEAD_NTRAIN"
  }
}
```

`storeLocalHour` `14` and `peakWindow` `true` are examples. `THEAD_NTRAIN` is a label for ReSA type `OTHER` / subtype `NTRAIN`. `mode` `enter` is the specified value in this catalog.

### Till and cash variances

`variance` on `till_reconcile` and `safe_drop` is `declaredAmount - expectedAmount`. `variance` on `paid_out` is `amount - authorizedAmount`. These fragments are separate examples. They are not one register timeline.

Fragment. `paid_out`:

```json
{
  "event": "paid_out",
  "approvingUserId": "9001",
  "intent": { "action": "PAID_OUT", "entryMethod": "keyed" },
  "details": {
    "reasonCode": "PO1",
    "amount": 200.0,
    "authorizedAmount": 50.0,
    "variance": 150.0,
    "xstoreTransTypCode": "TENDER_CONTROL",
    "rtlog": "THEAD_PAIDOU"
  }
}
```

`THEAD_PAIDOU` is a label for ReSA `PAIDOU` / `POTILL`. `200.0 - 50.0 = 150.0`.

Fragment. `safe_drop`. This is the mid-day deposit or till pickup, ReSA `PULL` / `PUTILL`.

```json
{
  "event": "safe_drop",
  "intent": { "action": "SAFE_DROP", "entryMethod": "keyed" },
  "details": {
    "reasonCode": "PULL",
    "expectedAmount": 800.0,
    "declaredAmount": 500.0,
    "amount": 500.0,
    "variance": -300.0,
    "xstoreTransTypCode": "TENDER_CONTROL",
    "rtlog": "THEAD_PULL"
  }
}
```

`500.0 - 800.0 = -300.0`. `reasonCode` `PULL` is an example.

Fragment. `till_reconcile`. ReSA writes `CLOSE` / `CTILL` and `TOTAL` / `CTILLT` per counted tender.

```json
{
  "event": "till_reconcile",
  "approvingUserId": "9001",
  "intent": { "action": "TILL_RECONCILE", "entryMethod": "keyed" },
  "details": {
    "tenderType": "cash",
    "resaTenderGroup": "CASH",
    "expectedAmount": 500.0,
    "declaredAmount": 460.0,
    "variance": -40.0,
    "xstoreTable": "TSN_TNDR_CONTROL_TRANS",
    "rtlog": "THEAD_CTILL"
  }
}
```

`460.0 - 500.0 = -40.0`. `THEAD_CTILL` is a label for that reconcile mapping, not a record type.

## Open questions

| Topic | What to confirm |
| --- | --- |
| Scan versus keyed on item events | Which `intent.entryMethod` applies to `product_scan_submitted` and `sale_line_added`. Those events have no `entryMethod` in `details`. |
| `intent.action` | Allowed values. |
| Screen | Allowed `screen` values. Whether `details.screen` on `product_scan_submitted` and `ui_control_activated` may differ from the envelope `screen`. |
| `return_line_added` | Whether `receiptId`, `reasonCode`, and `returnPath` are null or omitted when the note says they do not apply. The initial `returnPath` literal on `return_started`. |
| `cash_tender_validation_failed` | Whether `amountEntered` and `totalDue` are null or omitted when `reason` is `amount_not_positive`. |
| `price_lookup_completed` | Allowed `result` values, and whether `unitPrice` is present for every result. |
| `field_edited` and `ui_control_activated` | Allowed `inputType` and `inputMethod` values. |
| `line_void` | A `position` and `rtlog` value for a void that RTLOG exports as an `S`/`V` or `R`/`V` pair. The specified sample is only `before_tender` / `excluded_from_net_titem`. |
| `training_mode_enter` | Peak hours for `peakWindow`. |
| `return_split_under_threshold` | Whether the event is emitted at completion of each piece. `intent.action` `RETURN_COMPLETED` in the fragment is an example. |
| `transaction_cancel_after_drawer` | Whether both `afterDrawerOpen` and `afterReceiptPrintAttempt` are always sent, and whether the event is emitted when both are `false`. |
