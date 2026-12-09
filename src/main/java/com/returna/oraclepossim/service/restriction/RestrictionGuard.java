package com.returna.oraclepossim.service.restriction;

import com.returna.oraclepossim.exception.restriction.ScopeRestrictedException;
import com.returna.oraclepossim.model.identity.Customer;
import com.returna.oraclepossim.model.identity.Employee;
import com.returna.oraclepossim.model.identity.EmployeeRole;
import com.returna.oraclepossim.model.restriction.OperationalRestriction;
import com.returna.oraclepossim.model.restriction.RestrictionScope;
import com.returna.oraclepossim.model.transaction.RetailTransaction;
import com.returna.oraclepossim.repository.restriction.OperationalRestrictionRepository;
import com.returna.oraclepossim.service.exposure.ExposureClock;
import com.returna.oraclepossim.service.returns.RefundCalculator;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeSet;

/**
 * Blocks risk-bearing work while a relevant scope is active. Callers hold the subject locks
 * before asking, in customer-then-employee order. Reads, authentication, and a manager denial
 * do not call this.
 */
@Service
public class RestrictionGuard {

    private final RestrictionPolicy policy;
    private final OperationalRestrictionRepository restrictions;
    private final ExposureClock clock;

    public RestrictionGuard(RestrictionPolicy policy, OperationalRestrictionRepository restrictions,
                            ExposureClock clock) {
        this.policy = policy;
        this.restrictions = restrictions;
        this.clock = clock;
    }

    public void assertClear(RetailTransaction returnTx, Employee actor) {
        assertClear(returnTx, actor, null);
    }

    /**
     * @param amount refund total when the operation would settle or reserve that amount.
     *               Null allows a non-settling edit while any remaining grant is still live.
     */
    public void assertClear(RetailTransaction returnTx, Employee actor, BigDecimal amount) {
        assertClear(returnTx, actor, amount, null);
    }

    /**
     * Also checks a customer who is not yet stored on the return, such as a proposed
     * returning customer. Customers are checked in ascending id order, then employees.
     */
    public void assertClear(RetailTransaction returnTx, Employee actor, BigDecimal amount, Long proposedCustomerId) {
        if (!policy.enabled() || returnTx == null) {
            return;
        }
        Long openerId = returnTx.getEmployee() == null ? null : returnTx.getEmployee().getId();
        Long actorId = actor == null ? null : actor.getId();
        throwIfRestricted(blocking(customerIds(returnTx, proposedCustomerId), openerId, actorId, amount), actor);
    }

    public void assertClear(Customer customer, Employee actor) {
        if (!policy.enabled()) {
            return;
        }
        Long customerId = customer == null ? null : customer.getId();
        Long actorId = actor == null ? null : actor.getId();
        throwIfRestricted(blocking(customerId, null, actorId, null), actor);
    }

    /** Purchaser, returning customer, sale customer, and an optional proposed id. Duplicates collapse. */
    static TreeSet<Long> customerIds(RetailTransaction returnTx, Long proposedCustomerId) {
        TreeSet<Long> customerIds = new TreeSet<>();
        addCustomer(customerIds, returnTx.getCustomer());
        addCustomer(customerIds, returnTx.getReturningCustomer());
        if (returnTx.getOriginalTransaction() != null) {
            addCustomer(customerIds, returnTx.getOriginalTransaction().getCustomer());
        }
        if (proposedCustomerId != null) {
            customerIds.add(proposedCustomerId);
        }
        return customerIds;
    }

    private static void addCustomer(TreeSet<Long> customerIds, Customer customer) {
        if (customer != null && customer.getId() != null) {
            customerIds.add(customer.getId());
        }
    }

    private List<OperationalRestriction> blocking(Long customerId, Long openerId, Long actorId, BigDecimal amount) {
        TreeSet<Long> customerIds = new TreeSet<>();
        if (customerId != null) {
            customerIds.add(customerId);
        }
        return blocking(customerIds, openerId, actorId, amount);
    }

    private List<OperationalRestriction> blocking(TreeSet<Long> customerIds, Long openerId, Long actorId,
                                                  BigDecimal amount) {
        List<OperationalRestriction> hits = new ArrayList<>();
        BigDecimal money = amount == null ? null : RefundCalculator.money(amount);
        if (customerIds != null) {
            for (Long customerId : customerIds) {
                blocking(RestrictionScope.CUSTOMER, customerId, money).ifPresent(hits::add);
            }
        }
        TreeSet<Long> employeeIds = new TreeSet<>();
        if (openerId != null) {
            employeeIds.add(openerId);
        }
        if (actorId != null) {
            employeeIds.add(actorId);
        }
        for (Long employeeId : employeeIds) {
            blocking(RestrictionScope.EMPLOYEE, employeeId, money).ifPresent(hits::add);
        }
        return hits;
    }

    private java.util.Optional<OperationalRestriction> blocking(RestrictionScope scope, Long subjectId,
                                                                BigDecimal amount) {
        return restrictions.findByScopeTypeAndSubjectId(scope, subjectId)
                .filter(row -> row.blocks(clock.instant(), amount));
    }

    private static void throwIfRestricted(List<OperationalRestriction> hits, Employee actor) {
        if (hits.isEmpty()) {
            return;
        }
        boolean manager = actor != null && actor.getRole() == EmployeeRole.MANAGER;
        throw new ScopeRestrictedException(hits.get(0), manager);
    }
}
