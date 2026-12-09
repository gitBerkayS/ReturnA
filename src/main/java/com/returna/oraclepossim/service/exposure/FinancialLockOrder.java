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

import java.util.TreeSet;

/**
 * Lock order for every exposure mutation and settlement decision:
 * customer (when the return has one), then the employees involved, in ascending id order,
 * then the original sale, then the return. Anonymous returns skip the customer lock
 * and are never gathered into one customer bucket.
 *
 * <p>While persistent restrictions are off, item edits keep the narrower order: sale, then
 * the return. They do not take a customer lock. While restrictions are enforced, item edits
 * and return creation take this same subject order before the sale, so a restriction write
 * and a later edit cannot pass each other. Employees are always locked by ascending id,
 * which keeps a second employee (the actor, when that is not the opener) from deadlocking
 * with a settlement that locks only the opener. A scope decision locks only that subject,
 * in the same customer-then-employee order, and does not lock the return. Recovery of an
 * abandoned authorization locks the return with this full order, so it cannot commit beside
 * settlement of the same return.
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
        return lockReturn(returnId, null);
    }

    /**
     * Same order as {@link #lockReturn(Long)}, and also the acting employee when that person
     * is not the opener. Passing null locks only the opener.
     */
    public RetailTransaction lockReturn(Long returnId, Long actorEmployeeId) {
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
        lockSubjects(customerId, preview.getEmployee().getId(), actorEmployeeId);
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

    /** Customer, then the given employees in ascending id order. Does not lock a sale. */
    public void lockSubjects(Long customerId, Long... employeeIds) {
        if (customerId != null) {
            customers.findLockedById(customerId)
                    .orElseThrow(() -> new ReturnCompletionException("Return customer was not found"));
        }
        TreeSet<Long> ordered = new TreeSet<>();
        if (employeeIds != null) {
            for (Long employeeId : employeeIds) {
                if (employeeId != null) {
                    ordered.add(employeeId);
                }
            }
        }
        for (Long employeeId : ordered) {
            employees.findLockedById(employeeId)
                    .orElseThrow(() -> new ReturnCompletionException("Return employee was not found"));
        }
    }
}
