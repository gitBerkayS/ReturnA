package com.returna.oraclepossim.service.posevent;

import com.returna.oraclepossim.model.posevent.PosEventDetail;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PosEventCatalogTest {

    @Test
    void everyDocumentedEventMapsOntoAStoredColumn() {
        assertEquals(70, PosEventCatalog.eventNames().size());
        for (String column : PosEventCatalog.scalarColumns()) {
            assertTrue(PosEventDetail.supports(column), column);
            assertFalse(PosEventCatalog.jsonName(column).isBlank(), column);
        }
    }
}
