package com.returna.oraclepossim.controller.posevent;

import tools.jackson.databind.JsonNode;
import com.returna.oraclepossim.dto.posevent.PosEventBatchResponse;
import com.returna.oraclepossim.dto.posevent.PosEventListResponse;
import com.returna.oraclepossim.dto.posevent.PosEventView;
import com.returna.oraclepossim.service.posevent.PosEventService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/pos-events")
public class PosEventController {

    private final PosEventService events;

    public PosEventController(PosEventService events) {
        this.events = events;
    }

    @PostMapping
    public ResponseEntity<PosEventBatchResponse> ingest(@RequestBody JsonNode body) {
        PosEventBatchResponse response = events.ingest(body);
        HttpStatus status = events.anyCreated(response) ? HttpStatus.CREATED : HttpStatus.OK;
        return ResponseEntity.status(status).body(response);
    }

    @GetMapping
    public PosEventListResponse list(@RequestParam(name = "returnId", required = false) Long returnId,
                                     @RequestParam(name = "saleId", required = false) Long saleId,
                                     @RequestParam(name = "returnSessionId", required = false) String returnSessionId,
                                     @RequestParam(name = "transactionId", required = false) String transactionId) {
        return events.list(returnId, saleId, returnSessionId, transactionId);
    }

    @GetMapping("/{eventId}")
    public PosEventView get(@PathVariable String eventId) {
        return events.get(eventId);
    }
}
