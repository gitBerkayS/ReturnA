package com.returna.oraclepossim.service.posevent;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

final class PosEventCatalog {

    enum Kind {
        TOKEN, TEXT, ENUM, INT, BOOL, MONEY, MONEY_ANY, QTY, QTY_POS, DATE, NAMES, ITEMS, RELATED
    }

    enum Shape {
        OBJECT, CONTROL
    }

    record Field(String json, String column, Kind kind, boolean required, int max, Set<String> allowed,
                 String listName) {
    }

    record Spec(String name, Shape shape, List<Field> fields) {
    }

    private static final Map<String, Spec> SPECS = load();
    private static final Map<String, String> JSON_NAMES = jsonNames();

    private PosEventCatalog() {
    }

    static Spec spec(String name) {
        return SPECS.get(name);
    }

    static Set<String> eventNames() {
        return SPECS.keySet();
    }

    static Set<String> scalarColumns() {
        return JSON_NAMES.keySet();
    }

    static String jsonName(String column) {
        String name = JSON_NAMES.get(column);
        if (name == null) {
            throw new IllegalArgumentException("No catalog name for " + column);
        }
        return name;
    }

    private static Field token(String json, String column, int max) {
        return new Field(json, column, Kind.TOKEN, true, max, Set.of(), null);
    }

    private static Field tokenOpt(String json, String column, int max) {
        return new Field(json, column, Kind.TOKEN, false, max, Set.of(), null);
    }

    private static Field text(String json, String column, int max) {
        return new Field(json, column, Kind.TEXT, true, max, Set.of(), null);
    }

    private static Field textOpt(String json, String column, int max) {
        return new Field(json, column, Kind.TEXT, false, max, Set.of(), null);
    }

    private static Field oneOf(String json, String column, int max, String... allowed) {
        return new Field(json, column, Kind.ENUM, true, max, Set.of(allowed), null);
    }

    private static Field integer(String json, String column) {
        return new Field(json, column, Kind.INT, true, 0, Set.of(), null);
    }

    private static Field integerOpt(String json, String column) {
        return new Field(json, column, Kind.INT, false, 0, Set.of(), null);
    }

    private static Field bool(String json, String column) {
        return new Field(json, column, Kind.BOOL, true, 0, Set.of(), null);
    }

    private static Field money(String json, String column) {
        return new Field(json, column, Kind.MONEY, true, 0, Set.of(), null);
    }

    private static Field moneyOpt(String json, String column) {
        return new Field(json, column, Kind.MONEY, false, 0, Set.of(), null);
    }

    private static Field moneyAny(String json, String column) {
        return new Field(json, column, Kind.MONEY_ANY, true, 0, Set.of(), null);
    }

    private static Field qty(String json, String column) {
        return new Field(json, column, Kind.QTY, true, 0, Set.of(), null);
    }

    private static Field qtyOpt(String json, String column) {
        return new Field(json, column, Kind.QTY, false, 0, Set.of(), null);
    }

    private static Field qtyPos(String json, String column) {
        return new Field(json, column, Kind.QTY_POS, true, 0, Set.of(), null);
    }

    private static Field date(String json, String column, boolean required) {
        return new Field(json, column, Kind.DATE, required, 0, Set.of(), null);
    }

    private static Field names(String json, String listName) {
        return new Field(json, null, Kind.NAMES, true, 64, Set.of(), listName);
    }

    private static Field items() {
        return new Field("items", null, Kind.ITEMS, true, 0, Set.of(), null);
    }

    private static Field related() {
        return new Field("relatedTransactionIds", null, Kind.RELATED, true, 64, Set.of(), null);
    }

    private static void add(Map<String, Spec> specs, String name, Field... fields) {
        if (specs.put(name, new Spec(name, Shape.OBJECT, List.of(fields))) != null) {
            throw new IllegalStateException("Duplicate event " + name);
        }
    }

    private static Map<String, Spec> load() {
        Map<String, Spec> specs = new LinkedHashMap<>();
        add(specs, "return_started", token("returnPath", "return_path", 64));
        add(specs, "screen_transition",
                text("from", "screen_from", 64),
                text("to", "screen_to", 64));
        add(specs, "return_mode_exited", bool("returnLinesRemainInTransaction", "return_lines_remain_in_transaction"));
        add(specs, "transaction_cancelled",
                integer("cartLineCount", "cart_line_count"),
                integer("returnLineCount", "return_line_count"));
        add(specs, "return_session_ended",
                oneOf("status", "status", 32, "cancelled", "completed", "interrupted"),
                text("reason", "reason", 64));
        add(specs, "return_session_interrupted",
                oneOf("reason", "reason", 64,
                        "cashier_cancelled_transaction",
                        "simulation_restarted",
                        "page_closed_or_reloaded",
                        "previous_page_ended_without_close",
                        "new_return_started_before_previous_closed"));
        add(specs, "simulation_restarted", integer("cartLineCount", "cart_line_count"));
        add(specs, "event_history_exported", integer("exportedEventCount", "exported_event_count"));

        add(specs, "customer_search_submitted",
                names("criteriaFields", "criteria_fields"),
                text("country", "country", 64));
        add(specs, "customer_search_completed",
                names("criteriaFields", "criteria_fields"),
                text("country", "country", 64),
                integer("resultCount", "result_count"));
        add(specs, "customer_result_selected",
                token("customerId", "customer_id", 64),
                integer("resultIndex", "result_index"));
        add(specs, "customer_profile_viewed",
                token("customerId", "customer_id", 64),
                integer("activityCount", "activity_count"));
        add(specs, "customer_attached", token("customerId", "customer_id", 64));
        add(specs, "customer_created",
                token("customerId", "customer_id", 64),
                text("country", "country", 64),
                bool("createdFromReturnFlow", "created_from_return_flow"));
        add(specs, "customer_search_country_changed",
                text("before", "country_before", 64),
                text("after", "country_after", 64));

        add(specs, "proof_type_selected",
                oneOf("choice", "choice", 64, "receipt_or_other_proof", "blind_return"));
        add(specs, "sale_lookup_submitted",
                oneOf("lookupMethod", "lookup_method", 32,
                        "transaction_barcode", "ticket_details", "payment_card", "serial_number"),
                names("fieldsPresent", "fields_present"));
        add(specs, "sale_lookup_rejected",
                oneOf("lookupMethod", "lookup_method", 32,
                        "transaction_barcode", "ticket_details", "payment_card", "serial_number"),
                oneOf("reason", "reason", 64,
                        "partial_ticket_details", "invalid_card_lookup_input", "missing_lookup_criteria"));
        add(specs, "sale_lookup_completed",
                oneOf("lookupMethod", "lookup_method", 32,
                        "transaction_barcode", "ticket_details", "payment_card", "serial_number"),
                oneOf("result", "result", 32, "match", "no_match"),
                tokenOpt("receiptId", "receipt_id", 64),
                integerOpt("receiptAgeDays", "receipt_age_days"),
                integerOpt("eligibleLineCount", "eligible_line_count"));
        add(specs, "receipt_customer_mismatch",
                token("receiptId", "receipt_id", 64),
                token("attachedCustomerId", "attached_customer_id", 64));
        add(specs, "receipt_return_blocked",
                token("receiptId", "receipt_id", 64),
                oneOf("reason", "reason", 64, "all_lines_already_returned"));
        add(specs, "return_window_override_requested",
                token("receiptId", "receipt_id", 64),
                integer("receiptAgeDays", "receipt_age_days"),
                integer("windowDays", "window_days"));
        add(specs, "return_window_override_result",
                token("receiptId", "receipt_id", 64),
                oneOf("result", "result", 32, "approved", "rejected"),
                oneOf("verification", "verification", 32, "demo_pin"));

        add(specs, "product_scan_submitted",
                integer("queryLength", "query_length"),
                text("screen", "detail_screen", 64));
        add(specs, "product_lookup_completed",
                oneOf("result", "result", 32, "match", "no_match"),
                tokenOpt("itemId", "item_id", 64),
                qtyOpt("unitPrice", "unit_price"),
                integerOpt("queryLength", "query_length"));
        add(specs, "sale_line_added",
                token("itemId", "item_id", 64),
                qtyPos("quantity", "quantity"),
                qty("unitPrice", "unit_price"));
        add(specs, "purchase_history_match",
                token("itemId", "item_id", 64),
                token("customerId", "customer_id", 64));
        add(specs, "purchase_history_miss",
                token("itemId", "item_id", 64),
                token("customerId", "customer_id", 64),
                bool("confirmationRequired", "confirmation_required"));
        add(specs, "not_in_history_return_confirmed",
                token("itemId", "item_id", 64),
                bool("confirmed", "confirmed"));

        add(specs, "receipt_item_selection_changed",
                token("receiptId", "receipt_id", 64),
                token("itemId", "item_id", 64),
                bool("selected", "selected"));
        add(specs, "receipt_item_selected_by_id",
                token("receiptId", "receipt_id", 64),
                token("itemId", "item_id", 64));
        add(specs, "receipt_return_selection_mode",
                oneOf("mode", "mode", 32, "selected_lines", "all_eligible_lines"),
                integer("selectedLineCount", "selected_line_count"));
        add(specs, "receipt_quantity_validation_failed",
                token("receiptId", "receipt_id", 64),
                token("itemId", "item_id", 64),
                qtyPos("requestedQuantity", "requested_quantity"),
                qty("maximumEligible", "maximum_eligible"));
        add(specs, "receipt_return_quantities_confirmed",
                token("receiptId", "receipt_id", 64),
                items(),
                qty("totalQuantity", "total_quantity"));

        add(specs, "return_reason_option_selected", token("reasonCode", "reason_code", 64));
        add(specs, "return_reason_selected",
                token("reasonCode", "reason_code", 64),
                token("itemId", "item_id", 64),
                token("returnPath", "return_path", 64));
        add(specs, "return_comment_saved",
                token("itemId", "item_id", 64),
                bool("provided", "provided"),
                integer("characterCount", "character_count"),
                bool("commentTextCaptured", "comment_text_captured"));
        add(specs, "price_lookup_completed",
                token("itemId", "item_id", 64),
                token("result", "result", 32),
                qtyOpt("unitPrice", "unit_price"));
        add(specs, "price_override_rejected",
                token("itemId", "item_id", 64),
                oneOf("reason", "reason", 64, "non_positive_price"));
        add(specs, "price_override_applied",
                token("itemId", "item_id", 64),
                qty("beforeUnitPrice", "before_unit_price"),
                qty("afterUnitPrice", "after_unit_price"),
                moneyAny("changeAmount", "change_amount"),
                bool("justificationCaptured", "justification_captured"));
        add(specs, "return_line_added",
                token("itemId", "item_id", 64),
                qtyPos("quantity", "quantity"),
                qty("unitRefundPrice", "unit_refund_price"),
                tokenOpt("priceSource", "price_source", 64),
                tokenOpt("reasonCode", "reason_code", 64),
                tokenOpt("returnPath", "return_path", 64),
                tokenOpt("receiptId", "receipt_id", 64));

        add(specs, "tender_started",
                integer("returnLineCount", "return_line_count"),
                money("refundAmount", "refund_amount"));
        add(specs, "tender_option_selected", token("tenderType", "tender_type", 32));
        add(specs, "tender_authorization_result",
                token("tenderType", "tender_type", 32),
                oneOf("result", "result", 32, "simulated_failure"));
        add(specs, "cash_tender_validation_failed",
                oneOf("reason", "reason", 64, "amount_not_positive", "amount_below_total"),
                moneyOpt("amountEntered", "amount_entered"),
                moneyOpt("totalDue", "total_due"));
        add(specs, "cash_tender_amount_accepted",
                money("amount", "amount"),
                money("change", "cash_change"),
                money("refundAmount", "refund_amount"));
        add(specs, "receipt_method_selected", oneOf("method", "receipt_method", 16, "email", "print"));
        add(specs, "cash_drawer_opened", bool("simulated", "simulated"));
        add(specs, "transaction_completed",
                integer("returnLineCount", "return_line_count"),
                money("refundAmount", "refund_amount"),
                token("tenderType", "tender_type", 32));

        add(specs, "field_edited",
                token("field", "field_name", 64),
                integer("editNumberForField", "edit_number_for_field"),
                text("inputType", "input_type", 32),
                bool("valueRedacted", "value_redacted"),
                qtyOpt("before", "number_before"),
                qtyOpt("after", "number_after"),
                integerOpt("beforeLength", "length_before"),
                integerOpt("afterLength", "length_after"));
        add(specs, "selection_changed",
                token("field", "field_name", 64),
                textOpt("before", "value_before", 256),
                textOpt("after", "value_after", 256),
                bool("valueRedacted", "value_redacted"),
                integer("editNumberForField", "edit_number_for_field"));
        specs.put("ui_control_activated", new Spec("ui_control_activated", Shape.CONTROL, List.of()));
        add(specs, "ui_shortcut_activated",
                token("key", "ui_key", 32),
                token("action", "ui_action", 64));
        add(specs, "ui_keyboard_action",
                token("key", "ui_key", 32),
                oneOf("action", "ui_action", 64, "submit_active_screen"));

        add(specs, "item_keyed",
                token("itemId", "item_id", 64),
                qtyPos("quantity", "quantity"),
                qty("unitPrice", "unit_price"),
                oneOf("entryMethod", "detail_entry_method", 16, "keyed"),
                token("xstoreTable", "xstore_table", 64),
                token("poslogEntry", "poslog_entry", 32));
        add(specs, "item_scan",
                token("itemId", "item_id", 64),
                qtyPos("quantity", "quantity"),
                qty("unitPrice", "unit_price"),
                oneOf("entryMethod", "detail_entry_method", 16, "scan"),
                token("xstoreTable", "xstore_table", 64),
                token("poslogEntry", "poslog_entry", 32));
        add(specs, "line_void",
                token("itemId", "item_id", 64),
                qtyPos("quantity", "quantity"),
                money("originalAmount", "original_amount"),
                money("finalAmount", "final_amount"),
                token("reasonCode", "reason_code", 64),
                token("position", "position", 32),
                integer("lineSequence", "line_sequence"),
                token("xstoreColumn", "xstore_column", 128),
                token("rtlog", "rtlog", 64));
        add(specs, "quantity_change",
                token("itemId", "item_id", 64),
                qty("beforeQuantity", "quantity_before"),
                qty("afterQuantity", "quantity_after"),
                oneOf("direction", "direction", 16, "reduced", "increased"),
                qty("unitPrice", "unit_price"),
                money("originalAmount", "original_amount"),
                money("finalAmount", "final_amount"),
                token("xstoreTable", "xstore_table", 64));
        add(specs, "blind_return",
                token("returnPath", "return_path", 64),
                token("itemId", "item_id", 64),
                qtyPos("quantity", "quantity"),
                token("reasonCode", "reason_code", 64),
                money("originalAmount", "original_amount"),
                money("finalAmount", "final_amount"),
                tokenOpt("receiptId", "receipt_id", 64),
                tokenOpt("originalStoreId", "original_store_id", 32),
                tokenOpt("originalWorkstationId", "original_workstation_id", 32),
                date("originalBusinessDate", "original_business_date", false),
                integerOpt("originalTransSeq", "original_trans_seq"),
                token("xstoreColumn", "xstore_column", 128),
                token("rtlogItemStatus", "rtlog_item_status", 8));
        add(specs, "refund_tender_differs_from_original",
                token("returnPath", "return_path", 64),
                token("receiptId", "receipt_id", 64),
                token("originalStoreId", "original_store_id", 32),
                token("originalWorkstationId", "original_workstation_id", 32),
                date("originalBusinessDate", "original_business_date", true),
                integer("originalTransSeq", "original_trans_seq"),
                token("originalTenderType", "original_tender_type", 32),
                token("originalResaTenderGroup", "original_resa_tender_group", 16),
                token("refundTenderType", "refund_tender_type", 32),
                token("refundResaTenderGroup", "refund_resa_tender_group", 16),
                money("originalAmount", "original_amount"),
                money("finalAmount", "final_amount"),
                token("rtlog", "rtlog", 64));
        add(specs, "return_split_under_threshold",
                token("itemId", "item_id", 64),
                token("customerId", "customer_id", 64),
                money("refundAmount", "refund_amount"),
                money("managerApprovalThreshold", "manager_approval_threshold"),
                bool("underThreshold", "under_threshold"),
                integer("splitIndex", "split_index"),
                money("originalAmount", "original_amount"),
                money("finalAmount", "final_amount"),
                related());
        add(specs, "price_override",
                token("itemId", "item_id", 64),
                token("reasonCode", "reason_code", 64),
                money("originalAmount", "original_amount"),
                money("finalAmount", "final_amount"),
                moneyAny("changeAmount", "change_amount"),
                qty("beforeUnitPrice", "before_unit_price"),
                qty("afterUnitPrice", "after_unit_price"),
                token("xstoreTable", "xstore_table", 64),
                token("rtlog", "rtlog", 64));
        add(specs, "manual_discount_applied",
                token("itemId", "item_id", 64),
                token("reasonCode", "reason_code", 64),
                token("discountType", "discount_type", 32),
                money("originalAmount", "original_amount"),
                money("finalAmount", "final_amount"),
                moneyAny("changeAmount", "change_amount"),
                token("xstoreTable", "xstore_table", 64),
                token("rtlog", "rtlog", 64));
        add(specs, "post_void",
                token("voidedTransactionId", "voided_transaction_id", 64),
                integer("voidedTransSeq", "voided_trans_seq"),
                token("originalTenderType", "original_tender_type", 32),
                token("originalResaTenderGroup", "original_resa_tender_group", 16),
                money("originalAmount", "original_amount"),
                money("finalAmount", "final_amount"),
                oneOf("reasonCode", "reason_code", 64, "PV1", "PV2", "PV3"),
                integer("elapsedSecondsAfterComplete", "elapsed_seconds_after_complete"),
                token("xstoreTransTypCode", "xstore_trans_typ_code", 32),
                token("rtlog", "rtlog", 64));
        add(specs, "transaction_cancel_after_drawer",
                integer("cartLineCount", "cart_line_count"),
                integer("returnLineCount", "return_line_count"),
                money("originalAmount", "original_amount"),
                money("finalAmount", "final_amount"),
                bool("afterDrawerOpen", "after_drawer_open"),
                bool("afterReceiptPrintAttempt", "after_receipt_print_attempt"),
                token("reasonCode", "reason_code", 64),
                token("xstoreTransStatCode", "xstore_trans_stat_code", 32),
                token("rtlog", "rtlog", 64));
        add(specs, "no_sale_drawer_open",
                token("reasonCode", "reason_code", 64),
                bool("drawerOpened", "drawer_opened"),
                bool("simulated", "simulated"),
                token("xstoreTransTypCode", "xstore_trans_typ_code", 32),
                token("rtlog", "rtlog", 64));
        add(specs, "training_mode_enter",
                oneOf("mode", "mode", 32, "enter"),
                integer("storeLocalHour", "store_local_hour"),
                bool("peakWindow", "peak_window"),
                token("xstoreTransTypCode", "xstore_trans_typ_code", 32),
                token("rtlog", "rtlog", 64));
        add(specs, "paid_out",
                token("reasonCode", "reason_code", 64),
                money("amount", "amount"),
                money("authorizedAmount", "authorized_amount"),
                moneyAny("variance", "variance"),
                token("xstoreTransTypCode", "xstore_trans_typ_code", 32),
                token("rtlog", "rtlog", 64));
        add(specs, "safe_drop",
                token("reasonCode", "reason_code", 64),
                money("expectedAmount", "expected_amount"),
                money("declaredAmount", "declared_amount"),
                money("amount", "amount"),
                moneyAny("variance", "variance"),
                token("xstoreTransTypCode", "xstore_trans_typ_code", 32),
                token("rtlog", "rtlog", 64));
        add(specs, "till_reconcile",
                token("tenderType", "tender_type", 32),
                token("resaTenderGroup", "resa_tender_group", 16),
                money("expectedAmount", "expected_amount"),
                money("declaredAmount", "declared_amount"),
                moneyAny("variance", "variance"),
                token("xstoreTable", "xstore_table", 64),
                token("rtlog", "rtlog", 64));
        if (specs.size() != 70) {
            throw new IllegalStateException("Expected 70 POS events, found " + specs.size());
        }
        return Map.copyOf(specs);
    }

    private static Map<String, String> jsonNames() {
        Map<String, String> names = new LinkedHashMap<>();
        for (Spec spec : SPECS.values()) {
            for (Field field : spec.fields()) {
                if (field.column() == null) {
                    continue;
                }
                String existing = names.putIfAbsent(field.column(), field.json());
                if (existing != null && !existing.equals(field.json())) {
                    throw new IllegalStateException(field.column() + " maps to " + existing + " and " + field.json());
                }
            }
        }
        names.putIfAbsent("control_id", "controlId");
        names.putIfAbsent("control_label", "label");
        // ui_control_activated stores this column outside the field list. Without the name,
        // GET /api/v1/pos-events fails once that event has been stored.
        names.putIfAbsent("input_method", "inputMethod");
        return Map.copyOf(names);
    }
}
