package com.returna.oraclepossim.service.exposure;

import com.returna.oraclepossim.exception.returns.ReturnCompletionException;
import com.returna.oraclepossim.exception.returns.ReturnNotFoundException;
import com.returna.oraclepossim.model.transaction.RetailTransaction;
import com.returna.oraclepossim.model.transaction.TransactionType;
import com.returna.oraclepossim.repository.identity.CustomerRepository;
import com.returna.oraclepossim.repository.identity.EmployeeRepository;
import com.returna.oraclepossim.repository.transaction.RetailTransactionRepository;
import jakarta.persistence.EntityManager;
import org.springframework.stereotype.Service;

/**
 * Lock order for every exposure mutation and settlement decision:
 * customer (when the return has one), then the employee who opened the return,
 * then the original sale, then the return. Anonymous returns skip the customer lock
 * and are never gathered into one customer bucket. Item edits lock the sale and then
 * the return; they must not take a customer lock.
 *
 * <p>The ids for the earlier locks come from an unlocked read. The return is locked
 * last and then refreshed. A lock query does not replace an instance this persistence
 * context already holds, and the status check has to see the committed row.
 */
@Service
public class FinancialLockOrder {

    private final RetailTransactionRepository transactions;
    private final CustomerRepository customers;
    private final EmployeeRepository employees;
    private final EntityManager entityManager;

    public FinancialLockOrder(RetailTransactionRepository transactions, CustomerRepository customers,
                              EmployeeRepository employees, EntityManager entityManager) {
        this.transactions = transactions;
        this.customers = customers;
        this.employees = employees;
        this.entityManager = entityManager;
    }

    public RetailTransaction lockReturn(Long returnId) {
        RetailTransaction preview = transactions.findById(returnId)
                .orElseThrow(() -> new ReturnNotFoundException(returnId));
        if (preview.getType() != TransactionType.RETURN) {
            throw new ReturnNotFoundException(returnId);
        }
        if (preview.getOriginalTransaction() == null || preview.getOriginalTransaction().getId() == null) {
            throw new ReturnCompletionException("Return is not linked to an original sale");
        }
        if (preview.getEmployee() == null || preview.getEmployee().getId() == null) {
            throw new ReturnCompletionException("Return has no employee");
        }
        Long customerId = preview.getCustomer() == null ? null : preview.getCustomer().getId();
        if (customerId != null) {
            customers.findLockedById(customerId)
                    .orElseThrow(() -> new ReturnCompletionException("Return customer was not found"));
        }
        employees.findLockedById(preview.getEmployee().getId())
                .orElseThrow(() -> new ReturnCompletionException("Return employee was not found"));
        transactions.findLockedById(preview.getOriginalTransaction().getId())
                .orElseThrow(() -> new ReturnNotFoundException(returnId));
        RetailTransaction locked = transactions.findLockedById(returnId)
                .orElseThrow(() -> new ReturnNotFoundException(returnId));
        entityManager.refresh(locked);
        if (locked.getType() != TransactionType.RETURN) {
            throw new ReturnNotFoundException(returnId);
        }
        return locked;
    }
}
