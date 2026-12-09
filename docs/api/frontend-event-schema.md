# Frontend event tables

**Status: column layout for stored POS events.** [POS events](pos-events.md) writes these tables. The client field `sequence` is the column `event_sequence`. The server also stores `received_at`, `evidence_source` (`CLIENT`), `payload_sha256`, the session actor, and optional return and sale ids.

Tables for the events in [Frontend events](frontend-events.md). One `pos_event` row is one event. `event_id` is unique. A detail column is null when the event does not carry that field.

Quantities and unit prices are `decimal(19, 4)`. Money amounts are `decimal(19, 2)`.

List values are child rows:

| Table | Row |
| --- | --- |
| `pos_event_named_field` | One name from `criteriaFields` or `fieldsPresent`. |
| `pos_event_confirmed_item` | One entry in `items` on `receipt_return_quantities_confirmed`. |
| `pos_event_related_transaction` | One id in `relatedTransactionIds`. |

Raw search text, barcodes, tickets, card numbers, serials, the override PIN, comment text, and price-override justification have no column. The row stores the catalog substitutes: named fields, `query_length`, `verification`, `length_before`, `length_after`, `character_count`, `comment_text_captured`, and `justification_captured`.

## `pos_event`

### Envelope

These columns are on every row.

| Column | Type | Null | Catalog field |
| --- | --- | --- | --- |
| `id` | `bigint` identity | no | |
| `event_name` | `varchar(64)` | no | `event` |
| `event_id` | `varchar(128)` | no | `eventId` |
| `occurred_at` | `timestamp with time zone` | no | `occurredAt`. Client time, UTC. |
| `sequence` | `bigint` | no | `sequence` |
| `return_session_id` | `varchar(64)` | yes | `returnSessionId` |
| `return_sequence` | `integer` | yes | `returnSequence` |
| `transaction_id` | `varchar(64)` | yes | `transactionId`. Null on `training_mode_enter` until a training transaction is numbered. |
| `operator_id` | `varchar(64)` | no | `operatorId` |
| `approving_user_id` | `varchar(64)` | yes | `approvingUserId`. Null when the event has no override. |
| `actor_role` | `varchar(16)` | no | `actor.role`. Value `cashier`. |
| `actor_identity_source` | `varchar(64)` | no | `actor.identitySource`. Value `demo-placeholder-not-authenticated`. |
| `register_organization_id` | `varchar(32)` | no | `register.organizationId` |
| `register_store_id` | `varchar(32)` | no | `register.storeId` |
| `register_workstation_id` | `varchar(32)` | no | `register.workstationId` |
| `register_business_date` | `date` | no | `register.businessDate` |
| `register_till_id` | `varchar(32)` | no | `register.tillId` |
| `register_trans_seq` | `integer` | yes | `register.transSeq`. Null before a transaction number exists. |
| `intent_action` | `varchar(64)` | no | `intent.action` |
| `intent_entry_method` | `varchar(16)` | no | `intent.entryMethod`. `scan`, `keyed`, `selected`, or `shortcut`. |
| `screen` | `varchar(64)` | no | `screen` |
| `source` | `varchar(16)` | no | `source`. Value `pos`. |
| `persisted` | `boolean` | no | `persisted` |

`event_name` is one of the event names in the sections below.

### Keys

| Key | Columns |
| --- | --- |
| Primary | `id` |
| Unique | `event_id` |
| Index | `operator_id`, `occurred_at` |
| Index | `approving_user_id`, `occurred_at` |
| Index | `return_session_id`, `return_sequence` |
| Index | `transaction_id`, `sequence` |
| Index | `register_organization_id`, `register_store_id`, `register_workstation_id`, `register_business_date`, `register_trans_seq` |
| Index | `event_name`, `occurred_at` |

### Detail columns

| Column | Type | Catalog field |
| --- | --- | --- |
| `activity_count` | `integer` | `activityCount` |
| `after_drawer_open` | `boolean` | `afterDrawerOpen` |
| `after_receipt_print_attempt` | `boolean` | `afterReceiptPrintAttempt` |
| `after_unit_price` | `decimal(19, 4)` | `afterUnitPrice` |
| `amount` | `decimal(19, 2)` | `amount` |
| `amount_entered` | `decimal(19, 2)` | `amountEntered` |
| `attached_customer_id` | `varchar(64)` | `attachedCustomerId` |
| `authorized_amount` | `decimal(19, 2)` | `authorizedAmount` |
| `before_unit_price` | `decimal(19, 4)` | `beforeUnitPrice` |
| `cart_line_count` | `integer` | `cartLineCount` |
| `cash_change` | `decimal(19, 2)` | `change` |
| `change_amount` | `decimal(19, 2)` | `changeAmount` |
| `character_count` | `integer` | `characterCount` |
| `choice` | `varchar(64)` | `choice` |
| `comment_text_captured` | `boolean` | `commentTextCaptured` |
| `confirmation_required` | `boolean` | `confirmationRequired` |
| `confirmed` | `boolean` | `confirmed` |
| `control_id` | `varchar(64)` | `control.controlId` |
| `control_label` | `varchar(128)` | `control.label` |
| `country` | `varchar(64)` | `country` |
| `country_after` | `varchar(64)` | `after` on `customer_search_country_changed` |
| `country_before` | `varchar(64)` | `before` on `customer_search_country_changed` |
| `created_from_return_flow` | `boolean` | `createdFromReturnFlow` |
| `customer_id` | `varchar(64)` | `customerId` |
| `declared_amount` | `decimal(19, 2)` | `declaredAmount` |
| `detail_entry_method` | `varchar(16)` | `details.entryMethod` |
| `detail_screen` | `varchar(64)` | `details.screen` |
| `direction` | `varchar(16)` | `direction` |
| `discount_type` | `varchar(32)` | `discountType` |
| `drawer_opened` | `boolean` | `drawerOpened` |
| `edit_number_for_field` | `integer` | `editNumberForField` |
| `elapsed_seconds_after_complete` | `integer` | `elapsedSecondsAfterComplete` |
| `eligible_line_count` | `integer` | `eligibleLineCount` |
| `expected_amount` | `decimal(19, 2)` | `expectedAmount` |
| `exported_event_count` | `integer` | `exportedEventCount` |
| `field_name` | `varchar(64)` | `field` |
| `final_amount` | `decimal(19, 2)` | `finalAmount` |
| `input_method` | `varchar(32)` | `inputMethod` |
| `input_type` | `varchar(32)` | `inputType` |
| `item_id` | `varchar(64)` | `itemId` |
| `justification_captured` | `boolean` | `justificationCaptured` |
| `length_after` | `integer` | `afterLength` |
| `length_before` | `integer` | `beforeLength` |
| `line_sequence` | `integer` | `lineSequence` |
| `lookup_method` | `varchar(32)` | `lookupMethod` |
| `manager_approval_threshold` | `decimal(19, 2)` | `managerApprovalThreshold` |
| `maximum_eligible` | `decimal(19, 4)` | `maximumEligible` |
| `mode` | `varchar(32)` | `mode` |
| `number_after` | `decimal(19, 4)` | `after` on numeric `field_edited` |
| `number_before` | `decimal(19, 4)` | `before` on numeric `field_edited` |
| `original_amount` | `decimal(19, 2)` | `originalAmount` |
| `original_business_date` | `date` | `originalBusinessDate` |
| `original_resa_tender_group` | `varchar(16)` | `originalResaTenderGroup` |
| `original_store_id` | `varchar(32)` | `originalStoreId` |
| `original_tender_type` | `varchar(32)` | `originalTenderType` |
| `original_trans_seq` | `integer` | `originalTransSeq` |
| `original_workstation_id` | `varchar(32)` | `originalWorkstationId` |
| `peak_window` | `boolean` | `peakWindow` |
| `position` | `varchar(32)` | `position` |
| `poslog_entry` | `varchar(32)` | `poslogEntry` |
| `price_source` | `varchar(64)` | `priceSource` |
| `provided` | `boolean` | `provided` |
| `quantity` | `decimal(19, 4)` | `quantity` |
| `quantity_after` | `decimal(19, 4)` | `afterQuantity` |
| `quantity_before` | `decimal(19, 4)` | `beforeQuantity` |
| `query_length` | `integer` | `queryLength` |
| `reason` | `varchar(64)` | `reason` |
| `reason_code` | `varchar(64)` | `reasonCode` |
| `receipt_age_days` | `integer` | `receiptAgeDays` |
| `receipt_id` | `varchar(64)` | `receiptId` |
| `receipt_method` | `varchar(16)` | `method` |
| `refund_amount` | `decimal(19, 2)` | `refundAmount` |
| `refund_resa_tender_group` | `varchar(16)` | `refundResaTenderGroup` |
| `refund_tender_type` | `varchar(32)` | `refundTenderType` |
| `requested_quantity` | `decimal(19, 4)` | `requestedQuantity` |
| `resa_tender_group` | `varchar(16)` | `resaTenderGroup` |
| `result` | `varchar(32)` | `result` |
| `result_count` | `integer` | `resultCount` |
| `result_index` | `integer` | `resultIndex` |
| `return_line_count` | `integer` | `returnLineCount` |
| `return_lines_remain_in_transaction` | `boolean` | `returnLinesRemainInTransaction` |
| `return_path` | `varchar(64)` | `returnPath` |
| `rtlog` | `varchar(64)` | `rtlog` |
| `rtlog_item_status` | `varchar(8)` | `rtlogItemStatus` |
| `screen_from` | `varchar(64)` | `from` |
| `screen_to` | `varchar(64)` | `to` |
| `selected` | `boolean` | `selected` |
| `selected_line_count` | `integer` | `selectedLineCount` |
| `simulated` | `boolean` | `simulated` |
| `split_index` | `integer` | `splitIndex` |
| `status` | `varchar(32)` | `status` |
| `store_local_hour` | `integer` | `storeLocalHour` |
| `tender_type` | `varchar(32)` | `tenderType` |
| `total_due` | `decimal(19, 2)` | `totalDue` |
| `total_quantity` | `decimal(19, 4)` | `totalQuantity` |
| `ui_action` | `varchar(64)` | `action` on `ui_shortcut_activated` and `ui_keyboard_action` |
| `ui_key` | `varchar(32)` | `key` |
| `under_threshold` | `boolean` | `underThreshold` |
| `unit_price` | `decimal(19, 4)` | `unitPrice` |
| `unit_refund_price` | `decimal(19, 4)` | `unitRefundPrice` |
| `value_after` | `varchar(256)` | `after` on `selection_changed` |
| `value_before` | `varchar(256)` | `before` on `selection_changed` |
| `value_redacted` | `boolean` | `valueRedacted` |
| `variance` | `decimal(19, 2)` | `variance` |
| `verification` | `varchar(32)` | `verification` |
| `voided_trans_seq` | `integer` | `voidedTransSeq` |
| `voided_transaction_id` | `varchar(64)` | `voidedTransactionId` |
| `window_days` | `integer` | `windowDays` |
| `xstore_column` | `varchar(128)` | `xstoreColumn` |
| `xstore_table` | `varchar(64)` | `xstoreTable` |
| `xstore_trans_stat_code` | `varchar(32)` | `xstoreTransStatCode` |
| `xstore_trans_typ_code` | `varchar(32)` | `xstoreTransTypCode` |

## Columns each event fills

Envelope columns are on every row. This list is the detail columns and child rows.

### Return session

| Event | Columns |
| --- | --- |
| `return_started` | `return_path` |
| `screen_transition` | `screen_from`, `screen_to` |
| `return_mode_exited` | `return_lines_remain_in_transaction` |
| `transaction_cancelled` | `cart_line_count`, `return_line_count` |
| `return_session_ended` | `status`, `reason` |
| `return_session_interrupted` | `reason` |
| `simulation_restarted` | `cart_line_count` |
| `event_history_exported` | `exported_event_count` |

### Customer

| Event | Columns |
| --- | --- |
| `customer_search_submitted` | `country`, `pos_event_named_field` (`criteria_fields`) |
| `customer_search_completed` | `country`, `result_count`, `pos_event_named_field` (`criteria_fields`) |
| `customer_result_selected` | `customer_id`, `result_index` |
| `customer_profile_viewed` | `customer_id`, `activity_count` |
| `customer_attached` | `customer_id` |
| `customer_created` | `customer_id`, `country`, `created_from_return_flow` |
| `customer_search_country_changed` | `country_before`, `country_after` |

### Sale lookup and receipt

| Event | Columns |
| --- | --- |
| `proof_type_selected` | `choice` |
| `sale_lookup_submitted` | `lookup_method`, `pos_event_named_field` (`fields_present`) |
| `sale_lookup_rejected` | `lookup_method`, `reason` |
| `sale_lookup_completed` | `lookup_method`, `result`, `receipt_id`, `receipt_age_days`, `eligible_line_count` |
| `receipt_customer_mismatch` | `receipt_id`, `attached_customer_id` |
| `receipt_return_blocked` | `receipt_id`, `reason` |
| `return_window_override_requested` | `receipt_id`, `receipt_age_days`, `window_days` |
| `return_window_override_result` | `receipt_id`, `result`, `verification` |

On `sale_lookup_completed`, `receipt_id`, `receipt_age_days`, and `eligible_line_count` are filled when `result` is `match`.

### Item lookup and history

| Event | Columns |
| --- | --- |
| `product_scan_submitted` | `query_length`, `detail_screen` |
| `product_lookup_completed` | `result`, `item_id`, `unit_price`, `query_length` |
| `sale_line_added` | `item_id`, `quantity`, `unit_price` |
| `purchase_history_match` | `item_id`, `customer_id` |
| `purchase_history_miss` | `item_id`, `customer_id`, `confirmation_required` |
| `not_in_history_return_confirmed` | `item_id`, `confirmed` |

On `product_lookup_completed`, a `match` fills `item_id` and `unit_price`. A `no_match` fills `query_length`.

### Receipt selection

| Event | Columns |
| --- | --- |
| `receipt_item_selection_changed` | `receipt_id`, `item_id`, `selected` |
| `receipt_item_selected_by_id` | `receipt_id`, `item_id` |
| `receipt_return_selection_mode` | `mode`, `selected_line_count` |
| `receipt_quantity_validation_failed` | `receipt_id`, `item_id`, `requested_quantity`, `maximum_eligible` |
| `receipt_return_quantities_confirmed` | `receipt_id`, `total_quantity`, `pos_event_confirmed_item` |

### Reason, price, and return line

| Event | Columns |
| --- | --- |
| `return_reason_option_selected` | `reason_code` |
| `return_reason_selected` | `reason_code`, `item_id`, `return_path` |
| `return_comment_saved` | `item_id`, `provided`, `character_count`, `comment_text_captured` |
| `price_lookup_completed` | `item_id`, `result`, `unit_price` |
| `price_override_rejected` | `item_id`, `reason` |
| `price_override_applied` | `item_id`, `before_unit_price`, `after_unit_price`, `change_amount`, `justification_captured` |
| `return_line_added` | `item_id`, `quantity`, `unit_refund_price`, `price_source`, `reason_code`, `return_path`, `receipt_id` |

On `return_line_added`, `receipt_id` is filled for a receipt return. `reason_code` and `return_path` are filled for a blind return. A field the event does not carry is null.

### Tender and completion

| Event | Columns |
| --- | --- |
| `tender_started` | `return_line_count`, `refund_amount` |
| `tender_option_selected` | `tender_type` |
| `tender_authorization_result` | `tender_type`, `result` |
| `cash_tender_validation_failed` | `reason`, `amount_entered`, `total_due` |
| `cash_tender_amount_accepted` | `amount`, `cash_change`, `refund_amount` |
| `receipt_method_selected` | `receipt_method` |
| `cash_drawer_opened` | `simulated` |
| `transaction_completed` | `return_line_count`, `refund_amount`, `tender_type` |

On `cash_tender_validation_failed`, `amount_entered` and `total_due` are filled when `reason` is `amount_below_total`.

### Fields, selections, and controls

| Event | Columns |
| --- | --- |
| `field_edited` | `field_name`, `edit_number_for_field`, `input_type`, `value_redacted`, `number_before`, `number_after`, `length_before`, `length_after` |
| `selection_changed` | `field_name`, `value_before`, `value_after`, `value_redacted`, `edit_number_for_field` |
| `ui_control_activated` | `control_id`, `control_label`, `input_method`, `detail_screen` |
| `ui_shortcut_activated` | `ui_key`, `ui_action` |
| `ui_keyboard_action` | `ui_key`, `ui_action` |

A numeric `field_edited` fills `number_before` and `number_after`. A redacted `field_edited` fills `length_before` and `length_after`. A redacted `selection_changed` leaves `value_before` and `value_after` null.

### Fraud signals

| Event | Columns |
| --- | --- |
| `item_keyed` | `item_id`, `quantity`, `unit_price`, `detail_entry_method`, `xstore_table`, `poslog_entry` |
| `item_scan` | `item_id`, `quantity`, `unit_price`, `detail_entry_method`, `xstore_table`, `poslog_entry` |
| `line_void` | `item_id`, `quantity`, `original_amount`, `final_amount`, `reason_code`, `position`, `line_sequence`, `xstore_column`, `rtlog` |
| `quantity_change` | `item_id`, `quantity_before`, `quantity_after`, `direction`, `unit_price`, `original_amount`, `final_amount`, `xstore_table` |
| `blind_return` | `return_path`, `item_id`, `quantity`, `reason_code`, `original_amount`, `final_amount`, `receipt_id`, `original_store_id`, `original_workstation_id`, `original_business_date`, `original_trans_seq`, `xstore_column`, `rtlog_item_status` |
| `refund_tender_differs_from_original` | `return_path`, `receipt_id`, `original_store_id`, `original_workstation_id`, `original_business_date`, `original_trans_seq`, `original_tender_type`, `original_resa_tender_group`, `refund_tender_type`, `refund_resa_tender_group`, `original_amount`, `final_amount`, `rtlog` |
| `return_split_under_threshold` | `item_id`, `customer_id`, `refund_amount`, `manager_approval_threshold`, `under_threshold`, `split_index`, `original_amount`, `final_amount`, `pos_event_related_transaction` |
| `price_override` | `item_id`, `reason_code`, `original_amount`, `final_amount`, `change_amount`, `before_unit_price`, `after_unit_price`, `xstore_table`, `rtlog` |
| `manual_discount_applied` | `item_id`, `reason_code`, `discount_type`, `original_amount`, `final_amount`, `change_amount`, `xstore_table`, `rtlog` |
| `post_void` | `voided_transaction_id`, `voided_trans_seq`, `original_tender_type`, `original_resa_tender_group`, `original_amount`, `final_amount`, `reason_code`, `elapsed_seconds_after_complete`, `xstore_trans_typ_code`, `rtlog` |
| `transaction_cancel_after_drawer` | `cart_line_count`, `return_line_count`, `original_amount`, `final_amount`, `after_drawer_open`, `after_receipt_print_attempt`, `reason_code`, `xstore_trans_stat_code`, `rtlog` |
| `no_sale_drawer_open` | `reason_code`, `drawer_opened`, `simulated`, `xstore_trans_typ_code`, `rtlog` |
| `training_mode_enter` | `mode`, `store_local_hour`, `peak_window`, `xstore_trans_typ_code`, `rtlog` |
| `paid_out` | `reason_code`, `amount`, `authorized_amount`, `variance`, `xstore_trans_typ_code`, `rtlog` |
| `safe_drop` | `reason_code`, `expected_amount`, `declared_amount`, `amount`, `variance`, `xstore_trans_typ_code`, `rtlog` |
| `till_reconcile` | `tender_type`, `resa_tender_group`, `expected_amount`, `declared_amount`, `variance`, `xstore_table`, `rtlog` |

`item_keyed` and `item_scan` also set `intent_entry_method` to the same entry method as `detail_entry_method`.

## `pos_event_named_field`

| Column | Type | Null | Catalog field |
| --- | --- | --- | --- |
| `id` | `bigint` identity | no | |
| `pos_event_id` | `bigint` | no | Parent `pos_event.id` |
| `list_name` | `varchar(32)` | no | `criteria_fields` or `fields_present` |
| `position` | `integer` | no | Order in the list, starting at 1 |
| `field_name` | `varchar(64)` | no | One name from `criteriaFields` or `fieldsPresent` |

Unique on (`pos_event_id`, `list_name`, `position`).

## `pos_event_confirmed_item`

| Column | Type | Null | Catalog field |
| --- | --- | --- | --- |
| `id` | `bigint` identity | no | |
| `pos_event_id` | `bigint` | no | Parent `pos_event.id` |
| `position` | `integer` | no | Order in `items`, starting at 1 |
| `item_id` | `varchar(64)` | no | `items[].itemId` |
| `quantity` | `decimal(19, 4)` | no | `items[].quantity` |

Unique on (`pos_event_id`, `position`).

## `pos_event_related_transaction`

| Column | Type | Null | Catalog field |
| --- | --- | --- | --- |
| `id` | `bigint` identity | no | |
| `pos_event_id` | `bigint` | no | Parent `pos_event.id` |
| `position` | `integer` | no | Order in `relatedTransactionIds`, starting at 1 |
| `related_transaction_id` | `varchar(64)` | no | One id from `relatedTransactionIds` |

Unique on (`pos_event_id`, `position`).

