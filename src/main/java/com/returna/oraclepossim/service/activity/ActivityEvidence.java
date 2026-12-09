package com.returna.oraclepossim.service.activity;

import java.util.List;
import java.util.Map;

public final class ActivityEvidence {

    private ActivityEvidence() {
    }

    public static String json(Map<String, ?> fields) {
        if (fields == null || fields.isEmpty()) {
            return null;
        }
        StringBuilder json = new StringBuilder("{");
        boolean wroteField = false;
        for (Map.Entry<String, ?> field : fields.entrySet()) {
            if (field.getValue() == null) {
                continue;
            }
            if (field.getValue() instanceof List<?> values && values.isEmpty()) {
                continue;
            }
            if (wroteField) {
                json.append(',');
            }
            wroteField = true;
            json.append('"').append(escape(field.getKey())).append("\":");
            append(json, field.getValue());
        }
        if (!wroteField) {
            return null;
        }
        json.append('}');
        return json.toString();
    }

    private static void append(StringBuilder json, Object value) {
        if (value instanceof Boolean || value instanceof Integer || value instanceof Long) {
            json.append(value);
            return;
        }
        if (value instanceof List<?> values) {
            json.append('[');
            boolean wroteValue = false;
            for (Object item : values) {
                if (item == null) {
                    continue;
                }
                if (wroteValue) {
                    json.append(',');
                }
                wroteValue = true;
                append(json, item);
            }
            json.append(']');
            return;
        }
        json.append('"').append(escape(String.valueOf(value))).append('"');
    }

    private static String escape(String value) {
        StringBuilder escaped = new StringBuilder(value.length());
        for (int i = 0; i < value.length(); i++) {
            char current = value.charAt(i);
            switch (current) {
                case '\\', '"' -> escaped.append('\\').append(current);
                case '\n' -> escaped.append("\\n");
                case '\r' -> escaped.append("\\r");
                case '\t' -> escaped.append("\\t");
                default -> {
                    if (current < 0x20) {
                        escaped.append(String.format("\\u%04x", (int) current));
                    } else {
                        escaped.append(current);
                    }
                }
            }
        }
        return escaped.toString();
    }
}
