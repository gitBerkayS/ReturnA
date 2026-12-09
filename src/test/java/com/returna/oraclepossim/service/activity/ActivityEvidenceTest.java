package com.returna.oraclepossim.service.activity;

import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class ActivityEvidenceTest {

    @Test
    void jsonOmitsNullsAndEscapesText() {
        Map<String, Object> fields = new LinkedHashMap<>();
        fields.put("sku", "A\"B\\C");
        fields.put("lineId", 4L);
        fields.put("skipped", null);
        fields.put("reasonCodes", List.of("AGENT_UNAVAILABLE"));
        fields.put("tenderCleared", true);

        assertEquals(
                "{\"sku\":\"A\\\"B\\\\C\",\"lineId\":4,\"reasonCodes\":[\"AGENT_UNAVAILABLE\"],\"tenderCleared\":true}",
                ActivityEvidence.json(fields));
        assertNull(ActivityEvidence.json(Map.of()));
    }
}
