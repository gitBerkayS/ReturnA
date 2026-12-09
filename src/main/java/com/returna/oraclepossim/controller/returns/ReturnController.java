package com.returna.oraclepossim.controller.returns;

import com.returna.oraclepossim.dto.returns.AuthorizationRecoveryRequest;
import com.returna.oraclepossim.dto.returns.CreateReturnRequest;
import com.returna.oraclepossim.dto.returns.ReturnResponse;
import com.returna.oraclepossim.dto.returns.SelectTenderRequest;
import com.returna.oraclepossim.dto.returns.UpdateReturnRequest;
import com.returna.oraclepossim.dto.review.ManagerDecisionRequest;
import com.returna.oraclepossim.service.returns.AuthorizationRecoveryService;
import com.returna.oraclepossim.service.returns.ReturnService;
import com.returna.oraclepossim.service.returns.TenderService;
import com.returna.oraclepossim.service.review.ManagerReviewService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/v1/returns")
public class ReturnController {

    private final ReturnService returnService;
    private final TenderService tenderService;
    private final ManagerReviewService managerReviewService;
    private final AuthorizationRecoveryService authorizationRecovery;

    public ReturnController(ReturnService returnService, TenderService tenderService,
                            ManagerReviewService managerReviewService,
                            AuthorizationRecoveryService authorizationRecovery) {
        this.returnService = returnService;
        this.tenderService = tenderService;
        this.managerReviewService = managerReviewService;
        this.authorizationRecovery = authorizationRecovery;
    }

    @PostMapping
    public ResponseEntity<ReturnResponse> create(@RequestBody CreateReturnRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(returnService.create(request));
    }

    @GetMapping
    public List<ReturnResponse> list(@RequestParam(name = "status", required = false) String status) {
        return returnService.listHeld(status);
    }

    @GetMapping("/{returnId}")
    public ReturnResponse get(@PathVariable Long returnId) {
        return returnService.get(returnId);
    }

    @PatchMapping("/{returnId}")
    public ReturnResponse update(@PathVariable Long returnId, @RequestBody UpdateReturnRequest request) {
        return returnService.associateCustomer(returnId, request);
    }

    @PostMapping("/{returnId}/cancel")
    public ResponseEntity<Void> cancel(@PathVariable Long returnId) {
        return ResponseEntity.status(HttpStatus.NOT_IMPLEMENTED).build();
    }

    @PutMapping("/{returnId}/tender")
    public ReturnResponse tender(@PathVariable Long returnId, @RequestBody SelectTenderRequest request) {
        return tenderService.selectTender(returnId, request);
    }

    @PostMapping("/{returnId}/complete")
    public ReturnResponse complete(@PathVariable Long returnId) {
        return tenderService.complete(returnId);
    }

    @PostMapping("/{returnId}/manager-decisions")
    public ReturnResponse managerDecision(@PathVariable Long returnId, @RequestBody ManagerDecisionRequest request) {
        return managerReviewService.decide(returnId, request);
    }

    @PostMapping("/{returnId}/authorization-recovery")
    public ReturnResponse recoverAuthorization(@PathVariable Long returnId,
                                               @RequestBody AuthorizationRecoveryRequest request) {
        return authorizationRecovery.recover(returnId, request);
    }

    @PostMapping("/evaluate")
    public ResponseEntity<Void> evaluate() {
        return ResponseEntity.status(HttpStatus.NOT_IMPLEMENTED).build();
    }
}
