package com.returna.oraclepossim.web.restriction;

import com.returna.oraclepossim.model.identity.Customer;
import com.returna.oraclepossim.model.identity.Employee;
import com.returna.oraclepossim.model.identity.EmployeeRole;
import com.returna.oraclepossim.model.restriction.RestrictionScope;
import com.returna.oraclepossim.model.transaction.TransactionStatus;
import com.returna.oraclepossim.repository.catalog.ProductRepository;
import com.returna.oraclepossim.repository.decision.RefundDecisionRepository;
import com.returna.oraclepossim.repository.identity.CustomerRepository;
import com.returna.oraclepossim.repository.identity.EmployeeRepository;
import com.returna.oraclepossim.repository.restriction.OperationalRestrictionRepository;
import com.returna.oraclepossim.repository.transaction.RetailTransactionRepository;
import com.returna.oraclepossim.service.decision.DecisionReasons;
import com.returna.oraclepossim.web.exposure.ReturnHarness;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Two elevated scopes step the recommendation up to a manager hold.
 * Neither subject's own score has reached the manager line, so neither scope is restricted.
 */
@SpringBootTest(properties = {
        "spring.profiles.active=test",
        "spring.datasource.url=jdbc:h2:mem:restriction-combined;DB_CLOSE_DELAY=-1",
        "possim.behaviour.enforcement=enforce",
        "possim.behaviour.elevated-at=8",
        "possim.behaviour.manager-at=40",
        "possim.restriction.enforcement=enforce",
        "possim.exposure.zone=UTC",
        "possim.tender.authorization-route=local"
})
@AutoConfigureMockMvc
class RestrictionCombinedTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private EmployeeRepository employees;

    @Autowired
    private CustomerRepository customers;

    @Autowired
    private ProductRepository products;

    @Autowired
    private RetailTransactionRepository transactions;

    @Autowired
    private OperationalRestrictionRepository restrictions;

    @Autowired
    private RefundDecisionRepository decisions;

    private ReturnHarness harness;

    @BeforeEach
    void setUp() {
        harness = new ReturnHarness(mockMvc, employees, customers, products, transactions);
    }

    @Test
    void aCombinedManagerRecommendationHoldsTheReturnWithoutRestrictingEitherSubject() throws Exception {
        Employee cashier = harness.employee(EmployeeRole.CASHIER);
        Customer customer = harness.customer();
        complete(cashier, customer, "10.00", "COMPLETED");
        complete(cashier, customer, "10.00", "COMPLETED");
        long held = complete(cashier, customer, "200.00", "PENDING_MANAGER");

        assertEquals(DecisionReasons.BEHAVIOUR_MANAGER_APPROVAL_RECOMMENDED,
                decisions.findByReturnTransactionId(held).orElseThrow().getGoverningReason());
        assertFalse(restrictions.findByScopeTypeAndSubjectId(RestrictionScope.CUSTOMER, customer.getId()).isPresent());
        assertFalse(restrictions.findByScopeTypeAndSubjectId(RestrictionScope.EMPLOYEE, cashier.getId()).isPresent());

        long later = complete(cashier, customer, "10.00", "COMPLETED");
        assertEquals(TransactionStatus.COMPLETED, transactions.findById(later).orElseThrow().getStatus());
        assertFalse(restrictions.findByScopeTypeAndSubjectId(RestrictionScope.CUSTOMER, customer.getId()).isPresent());
    }

    private long complete(Employee cashier, Customer customer, String price, String expected) throws Exception {
        long returnId = harness.ready(cashier, customer, price, "1", "mix-" + UUID.randomUUID()).returnId();
        mockMvc.perform(post("/api/v1/returns/" + returnId + "/complete")
                        .with(user(cashier.getUsername()).roles("CASHIER"))
                        .with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value(expected));
        return returnId;
    }
}
