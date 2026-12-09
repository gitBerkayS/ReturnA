package com.returna.oraclepossim.service.exposure;

import com.returna.oraclepossim.exception.returns.ReturnCompletionException;
import com.returna.oraclepossim.exception.returns.ReturnNotFoundException;
import com.returna.oraclepossim.model.identity.Customer;
import com.returna.oraclepossim.model.transaction.RetailTransaction;
import com.returna.oraclepossim.model.transaction.TransactionType;
import com.returna.oraclepossim.repository.identity.CustomerRepository;
import com.returna.oraclepossim.repository.identity.EmployeeRepository;
import com.returna.oraclepossim.repository.transaction.RetailTransactionRepository;
import jakarta.persistence.EntityManager;
import org.springframework.stereotype.Service;

import java.util.Objects;
import java.util.TreeSet;

/**
 * Lock order for every exposure mutation, settlement decision, and customer association:
 * every customer row that the operation will read or write, in ascending id order, then the
 * employees involved, in ascending id order, then the original sale when this return has one,
 * then the return. A blind return has no sale, so the sale lock is skipped and the return is
 * still last. Anonymous receipt returns skip the customer lock and are never gathered into one
 * customer bucket. A blind return always has a customer, and that customer is locked.
 *
 * <p>The purchaser copied onto the return, the sale's customer, and the returning customer are
 * locked together when they differ. A proposed returning customer is locked in that same pass.
 * While persistent restrictions are off, item edits keep the narrower order: sale, then the
 * return. A blind return has no sale, so that edit locks only the return. They do not take a
 * customer lock. Customer association always uses this full order.
 * While restrictions are enforced, item edits and return creation take this same subject order
 * before the sale, so a restriction write and a later edit cannot pass each other. Employees
 * are always locked by ascending id, which keeps a second employee (the actor, when that is
 * not the opener) from deadlocking with a settlement that locks only the opener. A scope
 * decision locks only that subject, in the same customer-then-employee order, and does not
 * lock the return. Recovery of an abandoned authorization locks the return with this full
 * order, so it cannot commit beside settlement of the same return.
 *
 * <p>The ids for the earlier locks come from an unlocked read. The return is locked last and
 * then refreshed. If the purchaser copy or the returning customer is no longer the id that
 * was locked, the operation stops before it reserves or decides. A lock query does not replace
 * an instance this persistence context already holds, and the status check has to see the
 * committed row.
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
     * is not the opener. Passing null locks only the opener. Additional customer ids, such as a
     * proposed returning customer, are locked with the purchaser and the current returning
     * customer, in ascending id order, before any employee.
     */
    public RetailTransaction lockReturn(Long returnId, Long actorEmployeeId, Long... additionalCustomerIds) {
        RetailTransaction preview = transactions.findById(returnId)
                .orElseThrow(() -> new ReturnNotFoundException(returnId));
        if (preview.getType() != TransactionType.RETURN) {
            throw new ReturnNotFoundException(returnId);
        }
        if (preview.getEmployee() == null || preview.getEmployee().getId() == null) {
            throw new ReturnCompletionException("Return has no employee");
        }
        boolean blind = preview.isBlind();
        if (!blind && (preview.getOriginalTransaction() == null || preview.getOriginalTransaction().getId() == null)) {
            throw new ReturnCompletionException("Return is not linked to an original sale");
        }
        Long purchaserId = customerId(preview.getCustomer());
        Long returningId = customerId(preview.getReturningCustomer());
        Long saleCustomerId = preview.getOriginalTransaction() == null
                ? null
                : customerId(preview.getOriginalTransaction().getCustomer());
        Long[] customerIds = new Long[(additionalCustomerIds == null ? 0 : additionalCustomerIds.length) + 3];
        customerIds[0] = purchaserId;
        customerIds[1] = returningId;
        customerIds[2] = saleCustomerId;
        if (additionalCustomerIds != null && additionalCustomerIds.length > 0) {
            System.arraycopy(additionalCustomerIds, 0, customerIds, 3, additionalCustomerIds.length);
        }
        lockCustomers(customerIds);
        lockEmployees(preview.getEmployee().getId(), actorEmployeeId);
        if (!blind) {
            transactions.findLockedById(preview.getOriginalTransaction().getId())
                    .orElseThrow(() -> new ReturnNotFoundException(returnId));
        }
        RetailTransaction locked = transactions.findLockedById(returnId)
                .orElseThrow(() -> new ReturnNotFoundException(returnId));
        entityManager.refresh(locked);
        if (locked.getType() != TransactionType.RETURN) {
            throw new ReturnNotFoundException(returnId);
        }
        Long purchaserNow = transactions.findCustomerId(returnId);
        Long returningNow = transactions.findReturningCustomerId(returnId);
        if (!Objects.equals(purchaserId, purchaserNow) || !Objects.equals(returningId, returningNow)) {
            throw new ReturnCompletionException(
                    "The return customer changed before this operation could continue");
        }
        return locked;
    }

    /** Customers in ascending id order, then the given employees in ascending id order. Does not lock a sale. */
    public void lockSubjects(Long customerId, Long... employeeIds) {
        lockCustomers(customerId);
        lockEmployees(employeeIds);
    }

    public void lockCustomers(Long... customerIds) {
        TreeSet<Long> ordered = new TreeSet<>();
        if (customerIds != null) {
            for (Long customerId : customerIds) {
                if (customerId != null) {
                    ordered.add(customerId);
                }
            }
        }
        for (Long customerId : ordered) {
            customers.findLockedById(customerId)
                    .orElseThrow(() -> new ReturnCompletionException("Return customer was not found"));
        }
    }

    private void lockEmployees(Long... employeeIds) {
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

    private static Long customerId(Customer customer) {
        return customer == null ? null : customer.getId();
    }
}
