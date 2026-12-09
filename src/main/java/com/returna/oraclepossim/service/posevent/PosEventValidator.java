package com.returna.oraclepossim.service.posevent;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;
import com.returna.oraclepossim.exception.RequestValidationException;
import com.returna.oraclepossim.service.posevent.ParsedPosEvent.ConfirmedItem;
import com.returna.oraclepossim.service.posevent.ParsedPosEvent.NamedField;
import com.returna.oraclepossim.service.posevent.PosEventCatalog.Field;
import com.returna.oraclepossim.service.posevent.PosEventCatalog.Kind;
import com.returna.oraclepossim.service.posevent.PosEventCatalog.Shape;
import com.returna.oraclepossim.service.posevent.PosEventCatalog.Spec;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

@Component
class PosEventValidator {

    static final int MAX_BATCH = 100;

    private static final Set<String> ENVELOPE = Set.of(
            "event", "eventId", "occurredAt", "sequence", "returnSessionId", "returnSequence", "transactionId",
            "operatorId", "approvingUserId", "actor", "register", "intent", "screen", "source", "details",
            "persisted", "returnId", "saleId");
    private static final Set<String> ENTRY_METHODS = Set.of("scan", "keyed", "selected", "shortcut");
    private static final Set<String> REDACTED_FIELDS = Set.of(
            "customer_form", "comment", "PIN", "card", "serial", "ticket", "barcode");
    private static final Set<String> SENSITIVE = Set.of(
            "pin", "password", "barcode", "commenttext", "justification", "searchtext", "query", "cardnumber",
            "pan", "serialnumber", "ticketnumber", "rawvalue", "comment", "search", "card", "serial", "ticket",
            "overridepin", "justificationtext");
    private static final Pattern FIELD_NAME = Pattern.compile("[A-Za-z][A-Za-z0-9_]{0,63}");
    private static final JsonMapper CANONICAL = new JsonMapper();

    List<ParsedPosEvent> parseBatch(JsonNode body) {
        if (body == null || !body.isObject()) {
            throw new RequestValidationException("events is required");
        }
        rejectSensitive(body);
        Map<String, JsonNode> fields = objectFields(body, "body", Set.of("events"));
        JsonNode events = fields.get("events");
        if (events == null || events.isNull() || !events.isArray()) {
            throw new RequestValidationException("events is required");
        }
        if (events.isEmpty()) {
            throw new RequestValidationException("At least one event is required");
        }
        if (events.size() > MAX_BATCH) {
            throw new RequestValidationException("A batch can contain at most 100 events");
        }
        List<ParsedPosEvent> parsed = new ArrayList<>();
        Set<String> ids = new HashSet<>();
        for (JsonNode event : events) {
            ParsedPosEvent one = parse(event);
            if (!ids.add(one.eventId())) {
                throw new RequestValidationException("Event " + one.eventId() + " is repeated in this batch");
            }
            parsed.add(one);
        }
        return parsed;
    }

    ParsedPosEvent parse(JsonNode event) {
        if (event == null || !event.isObject()) {
            throw new RequestValidationException("Each event must be an object");
        }
        rejectSensitive(event);
        Map<String, JsonNode> body = objectFields(event, "event", ENVELOPE);
        String eventName = token(required(body, "event", "event"), "event", 64);
        Spec spec = PosEventCatalog.spec(eventName);
        if (spec == null) {
            throw new RequestValidationException("Event type is not supported");
        }
        String eventId = token(required(body, "eventId", "eventId"), "eventId", 128);
        Instant occurredAt = instant(required(body, "occurredAt", "occurredAt"), "occurredAt");
        long sequence = whole(required(body, "sequence", "sequence"), "sequence");
        String returnSessionId = optionalToken(body.get("returnSessionId"), "returnSessionId", 64);
        Integer returnSequence = optionalInt(body.get("returnSequence"), "returnSequence");
        String transactionId = optionalToken(body.get("transactionId"), "transactionId", 64);
        String operatorId = token(required(body, "operatorId", "operatorId"), "operatorId", 64);
        String approvingUserId = optionalToken(body.get("approvingUserId"), "approvingUserId", 64);
        ActorClaim actor = actor(required(body, "actor", "actor"));
        RegisterClaim register = register(required(body, "register", "register"));
        IntentClaim intent = intent(required(body, "intent", "intent"));
        String screen = text(required(body, "screen", "screen"), "screen", 64);
        String source = token(required(body, "source", "source"), "source", 16);
        if (!"pos".equals(source)) {
            throw new RequestValidationException("source is not an allowed value");
        }
        JsonNode detailsNode = required(body, "details", "details");
        if (!detailsNode.isObject()) {
            throw new RequestValidationException("details must be an object");
        }
        boolean clientPersisted = bool(required(body, "persisted", "persisted"), "persisted");
        Long returnId = optionalId(body.get("returnId"), "returnId");
        Long saleId = optionalId(body.get("saleId"), "saleId");

        Map<String, Object> columns = new LinkedHashMap<>();
        List<NamedField> namedFields = new ArrayList<>();
        List<ConfirmedItem> items = new ArrayList<>();
        List<String> related = new ArrayList<>();
        if (spec.shape() == Shape.CONTROL) {
            parseControl(detailsNode, columns);
        } else {
            parseDetails(spec, detailsNode, columns, namedFields, items, related);
        }
        applyRules(eventName, columns, items, intent.entryMethod(), transactionId, register.transSeq());

        return new ParsedPosEvent(
                eventName, eventId, occurredAt, sequence, returnSessionId, returnSequence, transactionId,
                operatorId, approvingUserId, actor.role(), actor.identitySource(),
                register.organizationId(), register.storeId(), register.workstationId(), register.businessDate(),
                register.tillId(), register.transSeq(), intent.action(), intent.entryMethod(), screen,
                clientPersisted, returnId, saleId, columns, List.copyOf(namedFields), List.copyOf(items),
                List.copyOf(related), sha256(canonical(event)));
    }

    private static void parseDetails(Spec spec, JsonNode details, Map<String, Object> columns,
                                     List<NamedField> namedFields, List<ConfirmedItem> items, List<String> related) {
        Map<String, JsonNode> present = objectFields(details, "details", jsonNames(spec));
        for (Field field : spec.fields()) {
            JsonNode node = present.get(field.json());
            if (node == null || node.isNull()) {
                if (field.required()) {
                    throw new RequestValidationException("details." + field.json() + " is required");
                }
                continue;
            }
            String path = "details." + field.json();
            switch (field.kind()) {
                case TOKEN -> columns.put(field.column(), token(node, path, field.max()));
                case TEXT -> columns.put(field.column(), text(node, path, field.max()));
                case ENUM -> columns.put(field.column(), enumValue(node, path, field.max(), field.allowed()));
                case INT -> columns.put(field.column(), integer(node, path));
                case BOOL -> columns.put(field.column(), bool(node, path));
                case MONEY -> columns.put(field.column(), money(node, path, false));
                case MONEY_ANY -> columns.put(field.column(), money(node, path, true));
                case QTY -> columns.put(field.column(), quantity(node, path, false));
                case QTY_POS -> columns.put(field.column(), quantity(node, path, true));
                case DATE -> columns.put(field.column(), date(node, path));
                case NAMES -> namedFields.addAll(names(node, path, field.listName()));
                case ITEMS -> items.addAll(items(node, path));
                case RELATED -> related.addAll(relatedIds(node, path));
            }
        }
    }

    private static void parseControl(JsonNode details, Map<String, Object> columns) {
        Map<String, JsonNode> present = objectFields(details, "details",
                Set.of("control", "inputMethod", "screen"));
        JsonNode control = required(present, "control", "details.control");
        if (!control.isObject()) {
            throw new RequestValidationException("details.control must be an object");
        }
        Map<String, JsonNode> controlFields = objectFields(control, "details.control", Set.of("controlId", "label"));
        columns.put("control_id", token(required(controlFields, "controlId", "details.control.controlId"),
                "details.control.controlId", 64));
        columns.put("control_label", text(required(controlFields, "label", "details.control.label"),
                "details.control.label", 128));
        columns.put("input_method", text(required(present, "inputMethod", "details.inputMethod"),
                "details.inputMethod", 32));
        columns.put("detail_screen", text(required(present, "screen", "details.screen"), "details.screen", 64));
    }

    private static void applyRules(String event, Map<String, Object> columns, List<ConfirmedItem> items,
                                   String entryMethod, String transactionId, Integer transSeq) {
        switch (event) {
            case "sale_lookup_completed" -> lookupResult(columns, "match",
                    List.of("receipt_id", "receipt_age_days", "eligible_line_count"),
                    Map.of("receipt_id", "receiptId", "receipt_age_days", "receiptAgeDays",
                            "eligible_line_count", "eligibleLineCount"));
            case "product_lookup_completed" -> productLookup(columns);
            case "cash_tender_validation_failed" -> cashTender(columns);
            case "field_edited" -> fieldEdited(columns);
            case "selection_changed" -> selectionChanged(columns);
            case "receipt_return_quantities_confirmed" -> quantities(columns, items);
            case "item_keyed", "item_scan" -> entryMatch(columns, entryMethod);
            case "quantity_change" -> direction(columns);
            case "return_split_under_threshold" -> split(columns);
            case "price_override", "manual_discount_applied" -> difference(columns, "change_amount", "changeAmount",
                    "final_amount", "original_amount", "finalAmount - originalAmount");
            case "paid_out" -> difference(columns, "variance", "variance", "amount", "authorized_amount",
                    "amount - authorizedAmount");
            case "safe_drop", "till_reconcile" -> difference(columns, "variance", "variance",
                    "declared_amount", "expected_amount", "declaredAmount - expectedAmount");
            case "return_comment_saved" -> mustBeFalse(columns, "comment_text_captured", "commentTextCaptured");
            case "price_override_applied" -> mustBeFalse(columns, "justification_captured", "justificationCaptured");
            case "cash_drawer_opened", "no_sale_drawer_open" -> mustBeTrue(columns, "simulated", "simulated");
            case "training_mode_enter" -> training(columns, transactionId, transSeq);
            default -> {
            }
        }
    }

    private static void lookupResult(Map<String, Object> columns, String full, List<String> keys,
                                     Map<String, String> jsonNames) {
        boolean match = full.equals(columns.get("result"));
        for (String key : keys) {
            boolean present = columns.containsKey(key);
            String json = jsonNames.get(key);
            if (match && !present) {
                throw new RequestValidationException("details." + json + " is required when result is match");
            }
            if (!match && present) {
                throw new RequestValidationException("details." + json + " is not accepted when result is no_match");
            }
        }
    }

    private static void productLookup(Map<String, Object> columns) {
        if ("match".equals(columns.get("result"))) {
            requireColumn(columns, "item_id", "itemId");
            requireColumn(columns, "unit_price", "unitPrice");
            rejectColumn(columns, "query_length", "queryLength");
        } else {
            requireColumn(columns, "query_length", "queryLength");
            rejectColumn(columns, "item_id", "itemId");
            rejectColumn(columns, "unit_price", "unitPrice");
        }
    }

    private static void cashTender(Map<String, Object> columns) {
        if ("amount_below_total".equals(columns.get("reason"))) {
            requireColumn(columns, "amount_entered", "amountEntered");
            requireColumn(columns, "total_due", "totalDue");
        } else {
            rejectColumn(columns, "amount_entered", "amountEntered");
            rejectColumn(columns, "total_due", "totalDue");
        }
    }

    private static void fieldEdited(Map<String, Object> columns) {
        boolean redacted = Boolean.TRUE.equals(columns.get("value_redacted"));
        String field = (String) columns.get("field_name");
        if (redacted) {
            if (!REDACTED_FIELDS.contains(field)) {
                throw new RequestValidationException("details.field is not an allowed redacted field");
            }
            rejectColumn(columns, "number_before", "before");
            rejectColumn(columns, "number_after", "after");
            requireColumn(columns, "length_before", "beforeLength");
            requireColumn(columns, "length_after", "afterLength");
        } else {
            if (REDACTED_FIELDS.contains(field)) {
                throw new RequestValidationException("details.valueRedacted must be true");
            }
            requireColumn(columns, "number_before", "before");
            requireColumn(columns, "number_after", "after");
            rejectColumn(columns, "length_before", "beforeLength");
            rejectColumn(columns, "length_after", "afterLength");
        }
    }

    private static void selectionChanged(Map<String, Object> columns) {
        if (Boolean.TRUE.equals(columns.get("value_redacted"))) {
            rejectColumn(columns, "value_before", "before");
            rejectColumn(columns, "value_after", "after");
        } else {
            requireColumn(columns, "value_before", "before");
            requireColumn(columns, "value_after", "after");
        }
    }

    private static void quantities(Map<String, Object> columns, List<ConfirmedItem> items) {
        BigDecimal total = BigDecimal.ZERO.setScale(4, RoundingMode.UNNECESSARY);
        for (ConfirmedItem item : items) {
            total = total.add(item.quantity());
        }
        if (total.compareTo((BigDecimal) columns.get("total_quantity")) != 0) {
            throw new RequestValidationException("details.totalQuantity must equal the sum of items");
        }
    }

    private static void entryMatch(Map<String, Object> columns, String entryMethod) {
        if (!entryMethod.equals(columns.get("detail_entry_method"))) {
            throw new RequestValidationException("intent.entryMethod must match details.entryMethod");
        }
    }

    private static void direction(Map<String, Object> columns) {
        int compare = ((BigDecimal) columns.get("quantity_after"))
                .compareTo((BigDecimal) columns.get("quantity_before"));
        String direction = (String) columns.get("direction");
        boolean matches = (compare < 0 && "reduced".equals(direction)) || (compare > 0 && "increased".equals(direction));
        if (!matches) {
            throw new RequestValidationException("details.direction does not match the quantities");
        }
    }

    private static void split(Map<String, Object> columns) {
        BigDecimal refund = (BigDecimal) columns.get("refund_amount");
        BigDecimal threshold = (BigDecimal) columns.get("manager_approval_threshold");
        if (threshold.signum() <= 0) {
            throw new RequestValidationException("details.managerApprovalThreshold must be greater than zero");
        }
        boolean under = refund.compareTo(threshold) < 0;
        if (under != Boolean.TRUE.equals(columns.get("under_threshold"))) {
            throw new RequestValidationException("details.underThreshold does not match the amounts");
        }
    }

    private static void difference(Map<String, Object> columns, String actualColumn, String json,
                                   String left, String right, String formula) {
        BigDecimal expected = ((BigDecimal) columns.get(left)).subtract((BigDecimal) columns.get(right))
                .setScale(2, RoundingMode.UNNECESSARY);
        if (((BigDecimal) columns.get(actualColumn)).compareTo(expected) != 0) {
            throw new RequestValidationException("details." + json + " must equal " + formula);
        }
    }

    private static void mustBeFalse(Map<String, Object> columns, String column, String json) {
        if (Boolean.TRUE.equals(columns.get(column))) {
            throw new RequestValidationException("details." + json + " must be false");
        }
    }

    private static void mustBeTrue(Map<String, Object> columns, String column, String json) {
        if (!Boolean.TRUE.equals(columns.get(column))) {
            throw new RequestValidationException("details." + json + " must be true");
        }
    }

    private static void training(Map<String, Object> columns, String transactionId, Integer transSeq) {
        int hour = (Integer) columns.get("store_local_hour");
        if (hour > 23) {
            throw new RequestValidationException("details.storeLocalHour must be from 0 through 23");
        }
        if (transactionId != null) {
            throw new RequestValidationException("transactionId must be null for training_mode_enter");
        }
        if (transSeq != null) {
            throw new RequestValidationException("register.transSeq must be null for training_mode_enter");
        }
    }

    private static void requireColumn(Map<String, Object> columns, String column, String json) {
        if (!columns.containsKey(column)) {
            throw new RequestValidationException("details." + json + " is required");
        }
    }

    private static void rejectColumn(Map<String, Object> columns, String column, String json) {
        if (columns.containsKey(column)) {
            throw new RequestValidationException("details." + json + " is not accepted");
        }
    }

    private static Set<String> jsonNames(Spec spec) {
        List<String> names = spec.fields().stream().map(Field::json).toList();
        return Set.copyOf(names);
    }

    private static ActorClaim actor(JsonNode node) {
        if (!node.isObject()) {
            throw new RequestValidationException("actor must be an object");
        }
        Map<String, JsonNode> fields = objectFields(node, "actor", Set.of("id", "role", "identitySource"));
        if (fields.containsKey("id") && !fields.get("id").isNull()) {
            throw new RequestValidationException("actor.id must be null");
        }
        String role = token(required(fields, "role", "actor.role"), "actor.role", 16);
        if (!"cashier".equals(role)) {
            throw new RequestValidationException("actor.role is not an allowed value");
        }
        String source = token(required(fields, "identitySource", "actor.identitySource"), "actor.identitySource", 64);
        if (!"demo-placeholder-not-authenticated".equals(source)) {
            throw new RequestValidationException("actor.identitySource is not an allowed value");
        }
        return new ActorClaim(role, source);
    }

    private static RegisterClaim register(JsonNode node) {
        if (!node.isObject()) {
            throw new RequestValidationException("register must be an object");
        }
        Map<String, JsonNode> fields = objectFields(node, "register", Set.of(
                "organizationId", "storeId", "workstationId", "businessDate", "tillId", "transSeq"));
        return new RegisterClaim(
                token(required(fields, "organizationId", "register.organizationId"), "register.organizationId", 32),
                token(required(fields, "storeId", "register.storeId"), "register.storeId", 32),
                token(required(fields, "workstationId", "register.workstationId"), "register.workstationId", 32),
                date(required(fields, "businessDate", "register.businessDate"), "register.businessDate"),
                token(required(fields, "tillId", "register.tillId"), "register.tillId", 32),
                optionalInt(fields.get("transSeq"), "register.transSeq"));
    }

    private static IntentClaim intent(JsonNode node) {
        if (!node.isObject()) {
            throw new RequestValidationException("intent must be an object");
        }
        Map<String, JsonNode> fields = objectFields(node, "intent", Set.of("action", "entryMethod"));
        String action = text(required(fields, "action", "intent.action"), "intent.action", 64);
        String entry = token(required(fields, "entryMethod", "intent.entryMethod"), "intent.entryMethod", 16);
        if (!ENTRY_METHODS.contains(entry)) {
            throw new RequestValidationException("intent.entryMethod is not an allowed value");
        }
        return new IntentClaim(action, entry);
    }

    private static List<NamedField> names(JsonNode node, String path, String listName) {
        if (!node.isArray()) {
            throw new RequestValidationException(path + " must be an array");
        }
        if (node.size() > 50) {
            throw new RequestValidationException(path + " has too many entries");
        }
        List<NamedField> fields = new ArrayList<>();
        List<String> seen = new ArrayList<>();
        int position = 1;
        for (JsonNode child : node) {
            String name = token(child, path, 64);
            if (!FIELD_NAME.matcher(name).matches()) {
                throw new RequestValidationException(path + " must name a field");
            }
            if (seen.contains(name)) {
                throw new RequestValidationException(path + " contains a duplicate");
            }
            seen.add(name);
            fields.add(new NamedField(listName, position++, name));
        }
        return fields;
    }

    private static List<ConfirmedItem> items(JsonNode node, String path) {
        if (!node.isArray() || node.isEmpty()) {
            throw new RequestValidationException(path + " must list at least one item");
        }
        if (node.size() > 50) {
            throw new RequestValidationException(path + " has too many entries");
        }
        List<ConfirmedItem> items = new ArrayList<>();
        int position = 1;
        for (JsonNode child : node) {
            if (!child.isObject()) {
                throw new RequestValidationException(path + " entries must be objects");
            }
            Map<String, JsonNode> fields = objectFields(child, path, Set.of("itemId", "quantity"));
            items.add(new ConfirmedItem(
                    position++,
                    token(required(fields, "itemId", path + ".itemId"), path + ".itemId", 64),
                    quantity(required(fields, "quantity", path + ".quantity"), path + ".quantity", true)));
        }
        return items;
    }

    private static List<String> relatedIds(JsonNode node, String path) {
        if (!node.isArray() || node.isEmpty()) {
            throw new RequestValidationException(path + " must list at least one transaction");
        }
        if (node.size() > 50) {
            throw new RequestValidationException(path + " has too many entries");
        }
        List<String> ids = new ArrayList<>();
        for (JsonNode child : node) {
            ids.add(token(child, path, 64));
        }
        return ids;
    }

    private static Map<String, JsonNode> objectFields(JsonNode node, String path, Set<String> allowed) {
        Map<String, JsonNode> values = new LinkedHashMap<>();
        for (String name : node.propertyNames()) {
            if (!allowed.contains(name)) {
                throw new RequestValidationException(path + "." + name + " is not accepted");
            }
            values.put(name, node.get(name));
        }
        return values;
    }

    private static JsonNode required(Map<String, JsonNode> fields, String name, String path) {
        JsonNode node = fields.get(name);
        if (node == null || node.isNull()) {
            throw new RequestValidationException(path + " is required");
        }
        return node;
    }

    private static String token(JsonNode node, String path, int max) {
        String value = text(node, path, max);
        if (containsWhitespace(value)) {
            throw new RequestValidationException(path + " must not contain whitespace");
        }
        return value;
    }

    private static String optionalToken(JsonNode node, String path, int max) {
        if (node == null || node.isNull()) {
            return null;
        }
        return token(node, path, max);
    }

    private static String text(JsonNode node, String path, int max) {
        if (!node.isTextual()) {
            throw new RequestValidationException(path + " must be a string");
        }
        String value = node.asText();
        if (value.isBlank()) {
            throw new RequestValidationException(path + " is required");
        }
        if (value.length() > max) {
            throw new RequestValidationException(path + " is too long");
        }
        for (int i = 0; i < value.length(); i++) {
            if (Character.isISOControl(value.charAt(i))) {
                throw new RequestValidationException(path + " contains an unsupported character");
            }
        }
        return value;
    }

    private static String enumValue(JsonNode node, String path, int max, Set<String> allowed) {
        String value = token(node, path, max);
        if (!allowed.contains(value)) {
            throw new RequestValidationException(path + " is not an allowed value");
        }
        return value;
    }

    private static int integer(JsonNode node, String path) {
        long value = whole(node, path);
        if (value > Integer.MAX_VALUE) {
            throw new RequestValidationException(path + " is too large");
        }
        return (int) value;
    }

    private static Integer optionalInt(JsonNode node, String path) {
        if (node == null || node.isNull()) {
            return null;
        }
        return integer(node, path);
    }

    private static long whole(JsonNode node, String path) {
        if (!node.isNumber()) {
            throw new RequestValidationException(path + " must be a number");
        }
        BigDecimal value = node.decimalValue();
        if (value.stripTrailingZeros().scale() > 0 || value.signum() < 0) {
            throw new RequestValidationException(path + " must be a whole number");
        }
        if (value.compareTo(BigDecimal.valueOf(Long.MAX_VALUE)) > 0) {
            throw new RequestValidationException(path + " is too large");
        }
        return value.longValue();
    }

    private static boolean bool(JsonNode node, String path) {
        if (!node.isBoolean()) {
            throw new RequestValidationException(path + " must be a boolean");
        }
        return node.booleanValue();
    }

    private static BigDecimal money(JsonNode node, String path, boolean negativeAllowed) {
        BigDecimal value = decimal(node, path, 2);
        if (!negativeAllowed && value.signum() < 0) {
            throw new RequestValidationException(path + " cannot be negative");
        }
        return value;
    }

    private static BigDecimal quantity(JsonNode node, String path, boolean positive) {
        BigDecimal value = decimal(node, path, 4);
        if (positive && value.signum() <= 0) {
            throw new RequestValidationException(path + " must be greater than zero");
        }
        if (!positive && value.signum() < 0) {
            throw new RequestValidationException(path + " cannot be negative");
        }
        return value;
    }

    private static BigDecimal decimal(JsonNode node, String path, int scale) {
        if (!node.isNumber()) {
            throw new RequestValidationException(path + " must be a number");
        }
        try {
            return node.decimalValue().setScale(scale, RoundingMode.UNNECESSARY);
        } catch (ArithmeticException ex) {
            throw new RequestValidationException(path + " has too many decimal places");
        }
    }

    private static LocalDate date(JsonNode node, String path) {
        if (!node.isTextual()) {
            throw new RequestValidationException(path + " must be a date");
        }
        try {
            LocalDate date = LocalDate.parse(node.asText());
            if (!date.toString().equals(node.asText())) {
                throw new RequestValidationException(path + " must be a date");
            }
            return date;
        } catch (DateTimeParseException ex) {
            throw new RequestValidationException(path + " must be a date");
        }
    }

    private static Instant instant(JsonNode node, String path) {
        if (!node.isTextual()) {
            throw new RequestValidationException(path + " must be a UTC timestamp");
        }
        try {
            return Instant.parse(node.asText());
        } catch (DateTimeParseException ex) {
            throw new RequestValidationException(path + " must be a UTC timestamp");
        }
    }

    private static Long optionalId(JsonNode node, String path) {
        if (node == null || node.isNull()) {
            return null;
        }
        long value = whole(node, path);
        if (value == 0) {
            throw new RequestValidationException(path + " must be greater than zero");
        }
        return value;
    }

    private static void rejectSensitive(JsonNode node) {
        if (node == null || node.isNull()) {
            return;
        }
        if (node.isObject()) {
            for (String name : node.propertyNames()) {
                if (SENSITIVE.contains(name.toLowerCase(Locale.ROOT))) {
                    throw new RequestValidationException("Sensitive values are not accepted");
                }
                rejectSensitive(node.get(name));
            }
        } else if (node.isArray()) {
            node.forEach(PosEventValidator::rejectSensitive);
        }
    }

    private static boolean containsWhitespace(String value) {
        for (int i = 0; i < value.length(); i++) {
            if (Character.isWhitespace(value.charAt(i))) {
                return true;
            }
        }
        return false;
    }

    private static String canonical(JsonNode event) {
        try {
            return CANONICAL.writeValueAsString(normalize(event));
        } catch (JacksonException ex) {
            throw new RequestValidationException("Event could not be read");
        }
    }

    private static JsonNode normalize(JsonNode node) {
        if (node == null || node.isNull()) {
            return JsonNodeFactory.instance.nullNode();
        }
        if (node.isObject()) {
            ObjectNode sorted = JsonNodeFactory.instance.objectNode();
            List<String> names = new ArrayList<>(node.propertyNames());
            names.sort(String::compareTo);
            for (String name : names) {
                sorted.set(name, normalize(node.get(name)));
            }
            return sorted;
        }
        if (node.isArray()) {
            ArrayNode copy = JsonNodeFactory.instance.arrayNode();
            node.forEach(child -> copy.add(normalize(child)));
            return copy;
        }
        if (node.isNumber()) {
            BigDecimal stripped = node.decimalValue().stripTrailingZeros();
            if (stripped.scale() < 0) {
                stripped = stripped.setScale(0);
            }
            return JsonNodeFactory.instance.numberNode(new BigDecimal(stripped.toPlainString()));
        }
        return node;
    }

    private static String sha256(String canonical) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(canonical.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 is not available", ex);
        }
    }

    private record ActorClaim(String role, String identitySource) {
    }

    private record RegisterClaim(String organizationId, String storeId, String workstationId, LocalDate businessDate,
                                 String tillId, Integer transSeq) {
    }

    private record IntentClaim(String action, String entryMethod) {
    }
}
