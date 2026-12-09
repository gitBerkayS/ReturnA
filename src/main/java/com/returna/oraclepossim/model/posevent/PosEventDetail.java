package com.returna.oraclepossim.model.posevent;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

@Embeddable
public class PosEventDetail {

    @Column(name = "activity_count", updatable = false)
    private Integer activityCount;

    @Column(name = "after_drawer_open", updatable = false)
    private Boolean afterDrawerOpen;

    @Column(name = "after_receipt_print_attempt", updatable = false)
    private Boolean afterReceiptPrintAttempt;

    @Column(name = "after_unit_price", precision = 19, scale = 4, updatable = false)
    private BigDecimal afterUnitPrice;

    @Column(name = "amount", precision = 19, scale = 2, updatable = false)
    private BigDecimal amount;

    @Column(name = "amount_entered", precision = 19, scale = 2, updatable = false)
    private BigDecimal amountEntered;

    @Column(name = "attached_customer_id", length = 64, updatable = false)
    private String attachedCustomerId;

    @Column(name = "authorized_amount", precision = 19, scale = 2, updatable = false)
    private BigDecimal authorizedAmount;

    @Column(name = "before_unit_price", precision = 19, scale = 4, updatable = false)
    private BigDecimal beforeUnitPrice;

    @Column(name = "cart_line_count", updatable = false)
    private Integer cartLineCount;

    @Column(name = "cash_change", precision = 19, scale = 2, updatable = false)
    private BigDecimal cashChange;

    @Column(name = "change_amount", precision = 19, scale = 2, updatable = false)
    private BigDecimal changeAmount;

    @Column(name = "character_count", updatable = false)
    private Integer characterCount;

    @Column(name = "choice", length = 64, updatable = false)
    private String choice;

    @Column(name = "comment_text_captured", updatable = false)
    private Boolean commentTextCaptured;

    @Column(name = "confirmation_required", updatable = false)
    private Boolean confirmationRequired;

    @Column(name = "confirmed", updatable = false)
    private Boolean confirmed;

    @Column(name = "control_id", length = 64, updatable = false)
    private String controlId;

    @Column(name = "control_label", length = 128, updatable = false)
    private String controlLabel;

    @Column(name = "country", length = 64, updatable = false)
    private String country;

    @Column(name = "country_after", length = 64, updatable = false)
    private String countryAfter;

    @Column(name = "country_before", length = 64, updatable = false)
    private String countryBefore;

    @Column(name = "created_from_return_flow", updatable = false)
    private Boolean createdFromReturnFlow;

    @Column(name = "customer_id", length = 64, updatable = false)
    private String customerId;

    @Column(name = "declared_amount", precision = 19, scale = 2, updatable = false)
    private BigDecimal declaredAmount;

    @Column(name = "detail_entry_method", length = 16, updatable = false)
    private String detailEntryMethod;

    @Column(name = "detail_screen", length = 64, updatable = false)
    private String detailScreen;

    @Column(name = "direction", length = 16, updatable = false)
    private String direction;

    @Column(name = "discount_type", length = 32, updatable = false)
    private String discountType;

    @Column(name = "drawer_opened", updatable = false)
    private Boolean drawerOpened;

    @Column(name = "edit_number_for_field", updatable = false)
    private Integer editNumberForField;

    @Column(name = "elapsed_seconds_after_complete", updatable = false)
    private Integer elapsedSecondsAfterComplete;

    @Column(name = "eligible_line_count", updatable = false)
    private Integer eligibleLineCount;

    @Column(name = "expected_amount", precision = 19, scale = 2, updatable = false)
    private BigDecimal expectedAmount;

    @Column(name = "exported_event_count", updatable = false)
    private Integer exportedEventCount;

    @Column(name = "field_name", length = 64, updatable = false)
    private String fieldName;

    @Column(name = "final_amount", precision = 19, scale = 2, updatable = false)
    private BigDecimal finalAmount;

    @Column(name = "input_method", length = 32, updatable = false)
    private String inputMethod;

    @Column(name = "input_type", length = 32, updatable = false)
    private String inputType;

    @Column(name = "item_id", length = 64, updatable = false)
    private String itemId;

    @Column(name = "justification_captured", updatable = false)
    private Boolean justificationCaptured;

    @Column(name = "length_after", updatable = false)
    private Integer lengthAfter;

    @Column(name = "length_before", updatable = false)
    private Integer lengthBefore;

    @Column(name = "line_sequence", updatable = false)
    private Integer lineSequence;

    @Column(name = "lookup_method", length = 32, updatable = false)
    private String lookupMethod;

    @Column(name = "manager_approval_threshold", precision = 19, scale = 2, updatable = false)
    private BigDecimal managerApprovalThreshold;

    @Column(name = "maximum_eligible", precision = 19, scale = 4, updatable = false)
    private BigDecimal maximumEligible;

    @Column(name = "mode", length = 32, updatable = false)
    private String mode;

    @Column(name = "number_after", precision = 19, scale = 4, updatable = false)
    private BigDecimal numberAfter;

    @Column(name = "number_before", precision = 19, scale = 4, updatable = false)
    private BigDecimal numberBefore;

    @Column(name = "original_amount", precision = 19, scale = 2, updatable = false)
    private BigDecimal originalAmount;

    @Column(name = "original_business_date", updatable = false)
    private LocalDate originalBusinessDate;

    @Column(name = "original_resa_tender_group", length = 16, updatable = false)
    private String originalResaTenderGroup;

    @Column(name = "original_store_id", length = 32, updatable = false)
    private String originalStoreId;

    @Column(name = "original_tender_type", length = 32, updatable = false)
    private String originalTenderType;

    @Column(name = "original_trans_seq", updatable = false)
    private Integer originalTransSeq;

    @Column(name = "original_workstation_id", length = 32, updatable = false)
    private String originalWorkstationId;

    @Column(name = "peak_window", updatable = false)
    private Boolean peakWindow;

    @Column(name = "position", length = 32, updatable = false)
    private String linePosition;

    @Column(name = "poslog_entry", length = 32, updatable = false)
    private String poslogEntry;

    @Column(name = "price_source", length = 64, updatable = false)
    private String priceSource;

    @Column(name = "provided", updatable = false)
    private Boolean provided;

    @Column(name = "quantity", precision = 19, scale = 4, updatable = false)
    private BigDecimal quantity;

    @Column(name = "quantity_after", precision = 19, scale = 4, updatable = false)
    private BigDecimal quantityAfter;

    @Column(name = "quantity_before", precision = 19, scale = 4, updatable = false)
    private BigDecimal quantityBefore;

    @Column(name = "query_length", updatable = false)
    private Integer queryLength;

    @Column(name = "reason", length = 64, updatable = false)
    private String reason;

    @Column(name = "reason_code", length = 64, updatable = false)
    private String reasonCode;

    @Column(name = "receipt_age_days", updatable = false)
    private Integer receiptAgeDays;

    @Column(name = "receipt_id", length = 64, updatable = false)
    private String receiptId;

    @Column(name = "receipt_method", length = 16, updatable = false)
    private String receiptMethod;

    @Column(name = "refund_amount", precision = 19, scale = 2, updatable = false)
    private BigDecimal refundAmount;

    @Column(name = "refund_resa_tender_group", length = 16, updatable = false)
    private String refundResaTenderGroup;

    @Column(name = "refund_tender_type", length = 32, updatable = false)
    private String refundTenderType;

    @Column(name = "requested_quantity", precision = 19, scale = 4, updatable = false)
    private BigDecimal requestedQuantity;

    @Column(name = "resa_tender_group", length = 16, updatable = false)
    private String resaTenderGroup;

    @Column(name = "result", length = 32, updatable = false)
    private String result;

    @Column(name = "result_count", updatable = false)
    private Integer resultCount;

    @Column(name = "result_index", updatable = false)
    private Integer resultIndex;

    @Column(name = "return_line_count", updatable = false)
    private Integer returnLineCount;

    @Column(name = "return_lines_remain_in_transaction", updatable = false)
    private Boolean returnLinesRemainInTransaction;

    @Column(name = "return_path", length = 64, updatable = false)
    private String returnPath;

    @Column(name = "rtlog", length = 64, updatable = false)
    private String rtlog;

    @Column(name = "rtlog_item_status", length = 8, updatable = false)
    private String rtlogItemStatus;

    @Column(name = "screen_from", length = 64, updatable = false)
    private String screenFrom;

    @Column(name = "screen_to", length = 64, updatable = false)
    private String screenTo;

    @Column(name = "selected", updatable = false)
    private Boolean selected;

    @Column(name = "selected_line_count", updatable = false)
    private Integer selectedLineCount;

    @Column(name = "simulated", updatable = false)
    private Boolean simulated;

    @Column(name = "split_index", updatable = false)
    private Integer splitIndex;

    @Column(name = "status", length = 32, updatable = false)
    private String status;

    @Column(name = "store_local_hour", updatable = false)
    private Integer storeLocalHour;

    @Column(name = "tender_type", length = 32, updatable = false)
    private String tenderType;

    @Column(name = "total_due", precision = 19, scale = 2, updatable = false)
    private BigDecimal totalDue;

    @Column(name = "total_quantity", precision = 19, scale = 4, updatable = false)
    private BigDecimal totalQuantity;

    @Column(name = "ui_action", length = 64, updatable = false)
    private String uiAction;

    @Column(name = "ui_key", length = 32, updatable = false)
    private String uiKey;

    @Column(name = "under_threshold", updatable = false)
    private Boolean underThreshold;

    @Column(name = "unit_price", precision = 19, scale = 4, updatable = false)
    private BigDecimal unitPrice;

    @Column(name = "unit_refund_price", precision = 19, scale = 4, updatable = false)
    private BigDecimal unitRefundPrice;

    @Column(name = "value_after", length = 256, updatable = false)
    private String valueAfter;

    @Column(name = "value_before", length = 256, updatable = false)
    private String valueBefore;

    @Column(name = "value_redacted", updatable = false)
    private Boolean valueRedacted;

    @Column(name = "variance", precision = 19, scale = 2, updatable = false)
    private BigDecimal variance;

    @Column(name = "verification", length = 32, updatable = false)
    private String verification;

    @Column(name = "voided_trans_seq", updatable = false)
    private Integer voidedTransSeq;

    @Column(name = "voided_transaction_id", length = 64, updatable = false)
    private String voidedTransactionId;

    @Column(name = "window_days", updatable = false)
    private Integer windowDays;

    @Column(name = "xstore_column", length = 128, updatable = false)
    private String xstoreColumn;

    @Column(name = "xstore_table", length = 64, updatable = false)
    private String xstoreTable;

    @Column(name = "xstore_trans_stat_code", length = 32, updatable = false)
    private String xstoreTransStatCode;

    @Column(name = "xstore_trans_typ_code", length = 32, updatable = false)
    private String xstoreTransTypCode;

    public void put(String column, Object value) {
        switch (column) {
            case "activity_count" -> activityCount = (Integer) value;
            case "after_drawer_open" -> afterDrawerOpen = (Boolean) value;
            case "after_receipt_print_attempt" -> afterReceiptPrintAttempt = (Boolean) value;
            case "after_unit_price" -> afterUnitPrice = (BigDecimal) value;
            case "amount" -> amount = (BigDecimal) value;
            case "amount_entered" -> amountEntered = (BigDecimal) value;
            case "attached_customer_id" -> attachedCustomerId = (String) value;
            case "authorized_amount" -> authorizedAmount = (BigDecimal) value;
            case "before_unit_price" -> beforeUnitPrice = (BigDecimal) value;
            case "cart_line_count" -> cartLineCount = (Integer) value;
            case "cash_change" -> cashChange = (BigDecimal) value;
            case "change_amount" -> changeAmount = (BigDecimal) value;
            case "character_count" -> characterCount = (Integer) value;
            case "choice" -> choice = (String) value;
            case "comment_text_captured" -> commentTextCaptured = (Boolean) value;
            case "confirmation_required" -> confirmationRequired = (Boolean) value;
            case "confirmed" -> confirmed = (Boolean) value;
            case "control_id" -> controlId = (String) value;
            case "control_label" -> controlLabel = (String) value;
            case "country" -> country = (String) value;
            case "country_after" -> countryAfter = (String) value;
            case "country_before" -> countryBefore = (String) value;
            case "created_from_return_flow" -> createdFromReturnFlow = (Boolean) value;
            case "customer_id" -> customerId = (String) value;
            case "declared_amount" -> declaredAmount = (BigDecimal) value;
            case "detail_entry_method" -> detailEntryMethod = (String) value;
            case "detail_screen" -> detailScreen = (String) value;
            case "direction" -> direction = (String) value;
            case "discount_type" -> discountType = (String) value;
            case "drawer_opened" -> drawerOpened = (Boolean) value;
            case "edit_number_for_field" -> editNumberForField = (Integer) value;
            case "elapsed_seconds_after_complete" -> elapsedSecondsAfterComplete = (Integer) value;
            case "eligible_line_count" -> eligibleLineCount = (Integer) value;
            case "expected_amount" -> expectedAmount = (BigDecimal) value;
            case "exported_event_count" -> exportedEventCount = (Integer) value;
            case "field_name" -> fieldName = (String) value;
            case "final_amount" -> finalAmount = (BigDecimal) value;
            case "input_method" -> inputMethod = (String) value;
            case "input_type" -> inputType = (String) value;
            case "item_id" -> itemId = (String) value;
            case "justification_captured" -> justificationCaptured = (Boolean) value;
            case "length_after" -> lengthAfter = (Integer) value;
            case "length_before" -> lengthBefore = (Integer) value;
            case "line_sequence" -> lineSequence = (Integer) value;
            case "lookup_method" -> lookupMethod = (String) value;
            case "manager_approval_threshold" -> managerApprovalThreshold = (BigDecimal) value;
            case "maximum_eligible" -> maximumEligible = (BigDecimal) value;
            case "mode" -> mode = (String) value;
            case "number_after" -> numberAfter = (BigDecimal) value;
            case "number_before" -> numberBefore = (BigDecimal) value;
            case "original_amount" -> originalAmount = (BigDecimal) value;
            case "original_business_date" -> originalBusinessDate = (LocalDate) value;
            case "original_resa_tender_group" -> originalResaTenderGroup = (String) value;
            case "original_store_id" -> originalStoreId = (String) value;
            case "original_tender_type" -> originalTenderType = (String) value;
            case "original_trans_seq" -> originalTransSeq = (Integer) value;
            case "original_workstation_id" -> originalWorkstationId = (String) value;
            case "peak_window" -> peakWindow = (Boolean) value;
            case "position" -> linePosition = (String) value;
            case "poslog_entry" -> poslogEntry = (String) value;
            case "price_source" -> priceSource = (String) value;
            case "provided" -> provided = (Boolean) value;
            case "quantity" -> quantity = (BigDecimal) value;
            case "quantity_after" -> quantityAfter = (BigDecimal) value;
            case "quantity_before" -> quantityBefore = (BigDecimal) value;
            case "query_length" -> queryLength = (Integer) value;
            case "reason" -> reason = (String) value;
            case "reason_code" -> reasonCode = (String) value;
            case "receipt_age_days" -> receiptAgeDays = (Integer) value;
            case "receipt_id" -> receiptId = (String) value;
            case "receipt_method" -> receiptMethod = (String) value;
            case "refund_amount" -> refundAmount = (BigDecimal) value;
            case "refund_resa_tender_group" -> refundResaTenderGroup = (String) value;
            case "refund_tender_type" -> refundTenderType = (String) value;
            case "requested_quantity" -> requestedQuantity = (BigDecimal) value;
            case "resa_tender_group" -> resaTenderGroup = (String) value;
            case "result" -> result = (String) value;
            case "result_count" -> resultCount = (Integer) value;
            case "result_index" -> resultIndex = (Integer) value;
            case "return_line_count" -> returnLineCount = (Integer) value;
            case "return_lines_remain_in_transaction" -> returnLinesRemainInTransaction = (Boolean) value;
            case "return_path" -> returnPath = (String) value;
            case "rtlog" -> rtlog = (String) value;
            case "rtlog_item_status" -> rtlogItemStatus = (String) value;
            case "screen_from" -> screenFrom = (String) value;
            case "screen_to" -> screenTo = (String) value;
            case "selected" -> selected = (Boolean) value;
            case "selected_line_count" -> selectedLineCount = (Integer) value;
            case "simulated" -> simulated = (Boolean) value;
            case "split_index" -> splitIndex = (Integer) value;
            case "status" -> status = (String) value;
            case "store_local_hour" -> storeLocalHour = (Integer) value;
            case "tender_type" -> tenderType = (String) value;
            case "total_due" -> totalDue = (BigDecimal) value;
            case "total_quantity" -> totalQuantity = (BigDecimal) value;
            case "ui_action" -> uiAction = (String) value;
            case "ui_key" -> uiKey = (String) value;
            case "under_threshold" -> underThreshold = (Boolean) value;
            case "unit_price" -> unitPrice = (BigDecimal) value;
            case "unit_refund_price" -> unitRefundPrice = (BigDecimal) value;
            case "value_after" -> valueAfter = (String) value;
            case "value_before" -> valueBefore = (String) value;
            case "value_redacted" -> valueRedacted = (Boolean) value;
            case "variance" -> variance = (BigDecimal) value;
            case "verification" -> verification = (String) value;
            case "voided_trans_seq" -> voidedTransSeq = (Integer) value;
            case "voided_transaction_id" -> voidedTransactionId = (String) value;
            case "window_days" -> windowDays = (Integer) value;
            case "xstore_column" -> xstoreColumn = (String) value;
            case "xstore_table" -> xstoreTable = (String) value;
            case "xstore_trans_stat_code" -> xstoreTransStatCode = (String) value;
            case "xstore_trans_typ_code" -> xstoreTransTypCode = (String) value;
            default -> throw new IllegalArgumentException("Unknown POS event column " + column);
        }
    }

    public Map<String, Object> columns() {
        Map<String, Object> values = new LinkedHashMap<>();
        if (activityCount != null) {
            values.put("activity_count", activityCount);
        }
        if (afterDrawerOpen != null) {
            values.put("after_drawer_open", afterDrawerOpen);
        }
        if (afterReceiptPrintAttempt != null) {
            values.put("after_receipt_print_attempt", afterReceiptPrintAttempt);
        }
        if (afterUnitPrice != null) {
            values.put("after_unit_price", afterUnitPrice);
        }
        if (amount != null) {
            values.put("amount", amount);
        }
        if (amountEntered != null) {
            values.put("amount_entered", amountEntered);
        }
        if (attachedCustomerId != null) {
            values.put("attached_customer_id", attachedCustomerId);
        }
        if (authorizedAmount != null) {
            values.put("authorized_amount", authorizedAmount);
        }
        if (beforeUnitPrice != null) {
            values.put("before_unit_price", beforeUnitPrice);
        }
        if (cartLineCount != null) {
            values.put("cart_line_count", cartLineCount);
        }
        if (cashChange != null) {
            values.put("cash_change", cashChange);
        }
        if (changeAmount != null) {
            values.put("change_amount", changeAmount);
        }
        if (characterCount != null) {
            values.put("character_count", characterCount);
        }
        if (choice != null) {
            values.put("choice", choice);
        }
        if (commentTextCaptured != null) {
            values.put("comment_text_captured", commentTextCaptured);
        }
        if (confirmationRequired != null) {
            values.put("confirmation_required", confirmationRequired);
        }
        if (confirmed != null) {
            values.put("confirmed", confirmed);
        }
        if (controlId != null) {
            values.put("control_id", controlId);
        }
        if (controlLabel != null) {
            values.put("control_label", controlLabel);
        }
        if (country != null) {
            values.put("country", country);
        }
        if (countryAfter != null) {
            values.put("country_after", countryAfter);
        }
        if (countryBefore != null) {
            values.put("country_before", countryBefore);
        }
        if (createdFromReturnFlow != null) {
            values.put("created_from_return_flow", createdFromReturnFlow);
        }
        if (customerId != null) {
            values.put("customer_id", customerId);
        }
        if (declaredAmount != null) {
            values.put("declared_amount", declaredAmount);
        }
        if (detailEntryMethod != null) {
            values.put("detail_entry_method", detailEntryMethod);
        }
        if (detailScreen != null) {
            values.put("detail_screen", detailScreen);
        }
        if (direction != null) {
            values.put("direction", direction);
        }
        if (discountType != null) {
            values.put("discount_type", discountType);
        }
        if (drawerOpened != null) {
            values.put("drawer_opened", drawerOpened);
        }
        if (editNumberForField != null) {
            values.put("edit_number_for_field", editNumberForField);
        }
        if (elapsedSecondsAfterComplete != null) {
            values.put("elapsed_seconds_after_complete", elapsedSecondsAfterComplete);
        }
        if (eligibleLineCount != null) {
            values.put("eligible_line_count", eligibleLineCount);
        }
        if (expectedAmount != null) {
            values.put("expected_amount", expectedAmount);
        }
        if (exportedEventCount != null) {
            values.put("exported_event_count", exportedEventCount);
        }
        if (fieldName != null) {
            values.put("field_name", fieldName);
        }
        if (finalAmount != null) {
            values.put("final_amount", finalAmount);
        }
        if (inputMethod != null) {
            values.put("input_method", inputMethod);
        }
        if (inputType != null) {
            values.put("input_type", inputType);
        }
        if (itemId != null) {
            values.put("item_id", itemId);
        }
        if (justificationCaptured != null) {
            values.put("justification_captured", justificationCaptured);
        }
        if (lengthAfter != null) {
            values.put("length_after", lengthAfter);
        }
        if (lengthBefore != null) {
            values.put("length_before", lengthBefore);
        }
        if (lineSequence != null) {
            values.put("line_sequence", lineSequence);
        }
        if (lookupMethod != null) {
            values.put("lookup_method", lookupMethod);
        }
        if (managerApprovalThreshold != null) {
            values.put("manager_approval_threshold", managerApprovalThreshold);
        }
        if (maximumEligible != null) {
            values.put("maximum_eligible", maximumEligible);
        }
        if (mode != null) {
            values.put("mode", mode);
        }
        if (numberAfter != null) {
            values.put("number_after", numberAfter);
        }
        if (numberBefore != null) {
            values.put("number_before", numberBefore);
        }
        if (originalAmount != null) {
            values.put("original_amount", originalAmount);
        }
        if (originalBusinessDate != null) {
            values.put("original_business_date", originalBusinessDate);
        }
        if (originalResaTenderGroup != null) {
            values.put("original_resa_tender_group", originalResaTenderGroup);
        }
        if (originalStoreId != null) {
            values.put("original_store_id", originalStoreId);
        }
        if (originalTenderType != null) {
            values.put("original_tender_type", originalTenderType);
        }
        if (originalTransSeq != null) {
            values.put("original_trans_seq", originalTransSeq);
        }
        if (originalWorkstationId != null) {
            values.put("original_workstation_id", originalWorkstationId);
        }
        if (peakWindow != null) {
            values.put("peak_window", peakWindow);
        }
        if (linePosition != null) {
            values.put("position", linePosition);
        }
        if (poslogEntry != null) {
            values.put("poslog_entry", poslogEntry);
        }
        if (priceSource != null) {
            values.put("price_source", priceSource);
        }
        if (provided != null) {
            values.put("provided", provided);
        }
        if (quantity != null) {
            values.put("quantity", quantity);
        }
        if (quantityAfter != null) {
            values.put("quantity_after", quantityAfter);
        }
        if (quantityBefore != null) {
            values.put("quantity_before", quantityBefore);
        }
        if (queryLength != null) {
            values.put("query_length", queryLength);
        }
        if (reason != null) {
            values.put("reason", reason);
        }
        if (reasonCode != null) {
            values.put("reason_code", reasonCode);
        }
        if (receiptAgeDays != null) {
            values.put("receipt_age_days", receiptAgeDays);
        }
        if (receiptId != null) {
            values.put("receipt_id", receiptId);
        }
        if (receiptMethod != null) {
            values.put("receipt_method", receiptMethod);
        }
        if (refundAmount != null) {
            values.put("refund_amount", refundAmount);
        }
        if (refundResaTenderGroup != null) {
            values.put("refund_resa_tender_group", refundResaTenderGroup);
        }
        if (refundTenderType != null) {
            values.put("refund_tender_type", refundTenderType);
        }
        if (requestedQuantity != null) {
            values.put("requested_quantity", requestedQuantity);
        }
        if (resaTenderGroup != null) {
            values.put("resa_tender_group", resaTenderGroup);
        }
        if (result != null) {
            values.put("result", result);
        }
        if (resultCount != null) {
            values.put("result_count", resultCount);
        }
        if (resultIndex != null) {
            values.put("result_index", resultIndex);
        }
        if (returnLineCount != null) {
            values.put("return_line_count", returnLineCount);
        }
        if (returnLinesRemainInTransaction != null) {
            values.put("return_lines_remain_in_transaction", returnLinesRemainInTransaction);
        }
        if (returnPath != null) {
            values.put("return_path", returnPath);
        }
        if (rtlog != null) {
            values.put("rtlog", rtlog);
        }
        if (rtlogItemStatus != null) {
            values.put("rtlog_item_status", rtlogItemStatus);
        }
        if (screenFrom != null) {
            values.put("screen_from", screenFrom);
        }
        if (screenTo != null) {
            values.put("screen_to", screenTo);
        }
        if (selected != null) {
            values.put("selected", selected);
        }
        if (selectedLineCount != null) {
            values.put("selected_line_count", selectedLineCount);
        }
        if (simulated != null) {
            values.put("simulated", simulated);
        }
        if (splitIndex != null) {
            values.put("split_index", splitIndex);
        }
        if (status != null) {
            values.put("status", status);
        }
        if (storeLocalHour != null) {
            values.put("store_local_hour", storeLocalHour);
        }
        if (tenderType != null) {
            values.put("tender_type", tenderType);
        }
        if (totalDue != null) {
            values.put("total_due", totalDue);
        }
        if (totalQuantity != null) {
            values.put("total_quantity", totalQuantity);
        }
        if (uiAction != null) {
            values.put("ui_action", uiAction);
        }
        if (uiKey != null) {
            values.put("ui_key", uiKey);
        }
        if (underThreshold != null) {
            values.put("under_threshold", underThreshold);
        }
        if (unitPrice != null) {
            values.put("unit_price", unitPrice);
        }
        if (unitRefundPrice != null) {
            values.put("unit_refund_price", unitRefundPrice);
        }
        if (valueAfter != null) {
            values.put("value_after", valueAfter);
        }
        if (valueBefore != null) {
            values.put("value_before", valueBefore);
        }
        if (valueRedacted != null) {
            values.put("value_redacted", valueRedacted);
        }
        if (variance != null) {
            values.put("variance", variance);
        }
        if (verification != null) {
            values.put("verification", verification);
        }
        if (voidedTransSeq != null) {
            values.put("voided_trans_seq", voidedTransSeq);
        }
        if (voidedTransactionId != null) {
            values.put("voided_transaction_id", voidedTransactionId);
        }
        if (windowDays != null) {
            values.put("window_days", windowDays);
        }
        if (xstoreColumn != null) {
            values.put("xstore_column", xstoreColumn);
        }
        if (xstoreTable != null) {
            values.put("xstore_table", xstoreTable);
        }
        if (xstoreTransStatCode != null) {
            values.put("xstore_trans_stat_code", xstoreTransStatCode);
        }
        if (xstoreTransTypCode != null) {
            values.put("xstore_trans_typ_code", xstoreTransTypCode);
        }
        return values;
    }

    public static boolean supports(String column) {
        return COLUMNS.contains(column);
    }

    private static final Set<String> COLUMNS = Set.of(
            "activity_count",
            "after_drawer_open",
            "after_receipt_print_attempt",
            "after_unit_price",
            "amount",
            "amount_entered",
            "attached_customer_id",
            "authorized_amount",
            "before_unit_price",
            "cart_line_count",
            "cash_change",
            "change_amount",
            "character_count",
            "choice",
            "comment_text_captured",
            "confirmation_required",
            "confirmed",
            "control_id",
            "control_label",
            "country",
            "country_after",
            "country_before",
            "created_from_return_flow",
            "customer_id",
            "declared_amount",
            "detail_entry_method",
            "detail_screen",
            "direction",
            "discount_type",
            "drawer_opened",
            "edit_number_for_field",
            "elapsed_seconds_after_complete",
            "eligible_line_count",
            "expected_amount",
            "exported_event_count",
            "field_name",
            "final_amount",
            "input_method",
            "input_type",
            "item_id",
            "justification_captured",
            "length_after",
            "length_before",
            "line_sequence",
            "lookup_method",
            "manager_approval_threshold",
            "maximum_eligible",
            "mode",
            "number_after",
            "number_before",
            "original_amount",
            "original_business_date",
            "original_resa_tender_group",
            "original_store_id",
            "original_tender_type",
            "original_trans_seq",
            "original_workstation_id",
            "peak_window",
            "position",
            "poslog_entry",
            "price_source",
            "provided",
            "quantity",
            "quantity_after",
            "quantity_before",
            "query_length",
            "reason",
            "reason_code",
            "receipt_age_days",
            "receipt_id",
            "receipt_method",
            "refund_amount",
            "refund_resa_tender_group",
            "refund_tender_type",
            "requested_quantity",
            "resa_tender_group",
            "result",
            "result_count",
            "result_index",
            "return_line_count",
            "return_lines_remain_in_transaction",
            "return_path",
            "rtlog",
            "rtlog_item_status",
            "screen_from",
            "screen_to",
            "selected",
            "selected_line_count",
            "simulated",
            "split_index",
            "status",
            "store_local_hour",
            "tender_type",
            "total_due",
            "total_quantity",
            "ui_action",
            "ui_key",
            "under_threshold",
            "unit_price",
            "unit_refund_price",
            "value_after",
            "value_before",
            "value_redacted",
            "variance",
            "verification",
            "voided_trans_seq",
            "voided_transaction_id",
            "window_days",
            "xstore_column",
            "xstore_table",
            "xstore_trans_stat_code",
            "xstore_trans_typ_code"
    );
}
