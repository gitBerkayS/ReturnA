package com.returna.oraclepossim.web.restriction;

import com.returna.oraclepossim.model.exposure.ReservationState;
import com.returna.oraclepossim.model.identity.Customer;
import com.returna.oraclepossim.model.identity.Employee;
import com.returna.oraclepossim.model.identity.EmployeeRole;
import com.returna.oraclepossim.model.restriction.OperationalRestriction;
import com.returna.oraclepossim.model.restriction.RestrictionScope;
import com.returna.oraclepossim.model.transaction.TransactionStatus;
import com.returna.oraclepossim.repository.catalog.ProductRepository;
import com.returna.oraclepossim.repository.exposure.ExposureReservationRepository;
import com.returna.oraclepossim.repository.identity.CustomerRepository;
import com.returna.oraclepossim.repository.identity.EmployeeRepository;
import com.returna.oraclepossim.repository.restriction.OperationalRestrictionRepository;
import com.returna.oraclepossim.repository.transaction.RetailTransactionRepository;
import com.returna.oraclepossim.service.restriction.RestrictionReasons;
import com.returna.oraclepossim.web.exposure.ReturnHarness;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Behaviour stays in shadow. A shadow score must not restrict anyone. A retained stop-loss does.
 */
@SpringBootTest(properties = {
        "spring.profiles.active=test",
        "spring.datasource.url=jdbc:h2:mem:restriction-financial;DB_CLOSE_DELAY=-1",
        "possim.behaviour.enforcement=shadow",
        "possim.restriction.enforcement=enforce",
        "possim.exposure.zone=UTC",
        "possim.tender.authorization-route=local"
})
@AutoConfigureMockMvc
class RestrictionFinancialTest {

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
    private PlatformTransactionManager transactionManager;

    @Autowired
    private OperationalRestrictionRepository restrictions;

    @Autowired
    private ExposureReservationRepository reservations;

    private ReturnHarness harness;

    @BeforeEach
    void setUp() {
        harness = new ReturnHarness(mockMvc, employees, customers, products, transactions);
    }

    @Test
    void aShadowScoreDoesNotRestrictAndASmallReturnStillSettles() throws Exception {
        Employee cashier = harness.employee(EmployeeRole.CASHIER);
        Customer customer = harness.customer();
        long returnId = complete(cashier, customer, "12.50", "COMPLETED");

        assertEquals(TransactionStatus.COMPLETED, transactions.findById(returnId).orElseThrow().getStatus());
        assertFalse(restrictions.findByScopeTypeAndSubjectId(RestrictionScope.CUSTOMER, customer.getId()).isPresent());
        assertFalse(restrictions.findByScopeTypeAndSubjectId(RestrictionScope.EMPLOYEE, cashier.getId()).isPresent());
    }

    @Test
    void aCustomerStopLossRestrictsThatCustomerOnly() throws Exception {
        Employee cashier = harness.employee(EmployeeRole.CASHIER);
        Employee other = harness.employee(EmployeeRole.CASHIER);
        Customer restricted = harness.customer();
        Customer free = harness.customer();
        long held = complete(cashier, restricted, "1500.00", "PENDING_MANAGER");

        OperationalRestriction row = restrictions.findByScopeTypeAndSubjectId(
                RestrictionScope.CUSTOMER, restricted.getId()).orElseThrow();
        assertEquals(RestrictionReasons.STOP_LOSS, row.getReason());
        assertTrue(row.isExposureExceeded());
        assertEquals(null, row.getBehaviourScore());
        assertEquals(null, row.getBehaviourPolicyVersion());
        assertFalse(restrictions.findByScopeTypeAndSubjectId(RestrictionScope.EMPLOYEE, cashier.getId()).isPresent());
        assertEquals(ReservationState.RESERVED, reservations.findByReturnTransactionId(held).orElseThrow().getState());

        complete(cashier, free, "12.50", "COMPLETED");
        long saleId = new TransactionTemplate(transactionManager).execute(status ->
                transactions.findById(held).orElseThrow().getOriginalTransaction().getId());
        mockMvc.perform(post("/api/v1/returns")
                        .with(user(other.getUsername()).roles("CASHIER"))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"originalTransactionId\":" + saleId + "}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.scope").value("CUSTOMER"))
                .andExpect(jsonPath("$.code").value("SCOPE_RESTRICTED"));
    }

    @Test
    void anAnonymousStopLossRestrictsTheEmployee() throws Exception {
        Employee cashier = harness.employee(EmployeeRole.CASHIER);
        Employee other = harness.employee(EmployeeRole.CASHIER);
        Customer customer = harness.customer();
        ReturnHarness.ReadyReturn pending = harness.ready(cashier, customer, "12.50", "1", sku());
        complete(cashier, null, "2500.00", "PENDING_MANAGER");

        assertEquals(RestrictionReasons.STOP_LOSS, restrictions.findByScopeTypeAndSubjectId(
                RestrictionScope.EMPLOYEE, cashier.getId()).orElseThrow().getReason());
        complete(other, harness.customer(), "12.50", "COMPLETED");
        mockMvc.perform(post("/api/v1/returns/" + pending.returnId() + "/complete")
                        .with(user(cashier.getUsername()).roles("CASHIER"))
                        .with(csrf()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.scope").value("EMPLOYEE"));
        assertEquals(TransactionStatus.READY_FOR_TENDER,
                transactions.findById(pending.returnId()).orElseThrow().getStatus());
    }

    private long complete(Employee cashier, Customer customer, String price, String expected) throws Exception {
        long returnId = harness.ready(cashier, customer, price, "1", sku()).returnId();
        mockMvc.perform(post("/api/v1/returns/" + returnId + "/complete")
                        .with(user(cashier.getUsername()).roles("CASHIER"))
                        .with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value(expected));
        return returnId;
    }

    private static String sku() {
        return "fin-" + UUID.randomUUID();
    }
}
