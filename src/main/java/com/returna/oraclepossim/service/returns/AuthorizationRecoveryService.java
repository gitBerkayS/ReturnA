package com.returna.oraclepossim.service.returns;

import com.returna.oraclepossim.dto.returns.AuthorizationRecoveryRequest;
import com.returna.oraclepossim.dto.returns.ReturnResponse;
import com.returna.oraclepossim.exception.RequestValidationException;
import com.returna.oraclepossim.exception.returns.ReturnCompletionException;
import com.returna.oraclepossim.model.activity.ActivityEventType;
import com.returna.oraclepossim.model.activity.ActivityOutcome;
import com.returna.oraclepossim.model.identity.Employee;
import com.returna.oraclepossim.model.identity.EmployeeRole;
import com.returna.oraclepossim.model.transaction.RetailTransaction;
import com.returna.oraclepossim.model.transaction.TransactionStatus;
import com.returna.oraclepossim.repository.transaction.RetailTransactionRepository;
import com.returna.oraclepossim.service.activity.ActivityEventDraft;
import com.returna.oraclepossim.service.activity.ActivityEventRecorder;
import com.returna.oraclepossim.service.activity.ActivityEvidence;
import com.returna.oraclepossim.service.exposure.ExposureService;
import com.returna.oraclepossim.service.exposure.FinancialLockOrder;
import com.returna.oraclepossim.service.identity.CurrentEmployee;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Resolves one return left in {@code PENDING_AUTHORIZATION} when the route never came back.
 * It uses the existing cancelled status for that return only. It does not cancel a held,
 * denied, or settled return, and it does not clear a restriction.
 */
@Service
public class AuthorizationRecoveryService {

    private final RetailTransactionRepository transactions;
    private final FinancialLockOrder locks;
    private final ExposureService exposure;
    private final ActivityEventRecorder events;
    private final CurrentEmployee currentEmployee;
    private final ReturnMapper mapper;

    public AuthorizationRecoveryService(RetailTransactionRepository transactions, FinancialLockOrder locks,
                                        ExposureService exposure, ActivityEventRecorder events,
                                        CurrentEmployee currentEmployee, ReturnMapper mapper) {
        this.transactions = transactions;
        this.locks = locks;
        this.exposure = exposure;
        this.events = events;
        this.currentEmployee = currentEmployee;
        this.mapper = mapper;
    }

    @Transactional
    public ReturnResponse recover(Long returnId, AuthorizationRecoveryRequest request) {
        Employee manager = currentEmployee.require();
        if (manager.getRole() != EmployeeRole.MANAGER) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "A manager must recover an abandoned authorization");
        }
        String justification = justification(request == null ? null : request.justification());
        RetailTransaction returnTx = locks.lockReturn(returnId, manager.getId());
        TransactionStatus status = returnTx.getStatus();
        if (status == TransactionStatus.CANCELLED) {
            return mapper.toResponse(returnTx);
        }
        if (status == TransactionStatus.COMPLETED) {
            throw new ReturnCompletionException("A settled refund cannot be recovered");
        }
        if (status == TransactionStatus.DENIED) {
            throw new ReturnCompletionException("A denied return cannot be recovered");
        }
        if (status == TransactionStatus.PENDING_MANAGER) {
            throw new ReturnCompletionException("A held return is resolved by a manager decision");
        }
        if (status != TransactionStatus.PENDING_AUTHORIZATION) {
            throw new ReturnCompletionException("Return is not waiting on authorization");
        }
        Map<String, Object> evidence = new LinkedHashMap<>();
        evidence.put("previousStatus", TransactionStatus.PENDING_AUTHORIZATION.name());
        evidence.put("status", TransactionStatus.CANCELLED.name());
        evidence.put("returnBasis", returnTx.getReturnBasis().name());
        evidence.put("purchaseVerification", returnTx.getPurchaseVerification().name());
        evidence.put("managerRole", manager.getRole().name());
        evidence.put("justification", justification);
        String recorded = ActivityEvidence.json(evidence);
        if (recorded.length() > 2000) {
            throw new RequestValidationException("Justification is too long to record");
        }
        exposure.release(returnTx);
        returnTx.setStatus(TransactionStatus.CANCELLED);
        transactions.save(returnTx);
        events.append(new ActivityEventDraft(
                ActivityEventType.AUTHORIZATION_RECOVERED,
                manager,
                returnTx,
                RefundCalculator.total(returnTx.getLines()),
                ActivityOutcome.COMMITTED,
                null,
                "return:" + returnId + ":authorization-recovery",
                recorded));
        return mapper.toResponse(transactions.save(returnTx));
    }

    private static String justification(String value) {
        if (value == null || value.isBlank()) {
            throw new RequestValidationException("A justification is required");
        }
        String trimmed = value.trim();
        if (trimmed.isEmpty()) {
            throw new RequestValidationException("A justification is required");
        }
        if (trimmed.length() > 1000) {
            throw new RequestValidationException("Justification must be 1000 characters or fewer");
        }
        return trimmed;
    }
}
