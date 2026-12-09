package com.returna.oraclepossim.web.restriction;

import com.returna.oraclepossim.model.decision.RefundDecision;
import com.returna.oraclepossim.model.exposure.ReservationState;
import com.returna.oraclepossim.model.identity.Customer;
import com.returna.oraclepossim.model.identity.Employee;
import com.returna.oraclepossim.model.identity.EmployeeRole;
import com.returna.oraclepossim.model.restriction.OperationalRestriction;
import com.returna.oraclepossim.model.restriction.RestrictionScope;
import com.returna.oraclepossim.model.restriction.RestrictionState;
import com.returna.oraclepossim.model.transaction.TransactionStatus;
import com.returna.oraclepossim.repository.decision.RefundDecisionRepository;
import com.returna.oraclepossim.repository.exposure.ExposureReservationRepository;
import com.returna.oraclepossim.repository.identity.CustomerRepository;
import com.returna.oraclepossim.repository.identity.EmployeeRepository;
import com.returna.oraclepossim.repository.restriction.OperationalRestrictionRepository;
import com.returna.oraclepossim.repository.transaction.RetailTransactionRepository;
import com.returna.oraclepossim.service.exposure.ExposurePolicy;
import com.returna.oraclepossim.service.restriction.RestrictionReasons;
import com.returna.oraclepossim.web.exposure.ReturnHarness;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "spring.profiles.active=test",
        "spring.datasource.url=jdbc:h2:mem:restriction-grant-money;DB_CLOSE_DELAY=-1",
        "possim.behaviour.enforcement=shadow",
        "possim.restriction.enforcement=enforce",
        "possim.exposure.zone=UTC",
        "possim.tender.authorization-route=local"
})
@AutoConfigureMockMvc
class AuthorizationFinancialTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private EmployeeRepository employees;

    @Autowired
    private CustomerRepository customers;

    @Autowired
    private com.returna.oraclepossim.repository.catalog.ProductRepository products;

    @Autowired
    private RetailTransactionRepository transactions;

    @Autowired
    private OperationalRestrictionRepository restrictions;

    @Autowired
    private RefundDecisionRepository decisions;

    @Autowired
    private ExposureReservationRepository reservations;

    @Autowired
    private ExposurePolicy exposurePolicy;

    private ReturnHarness harness;

    @BeforeEach
    void setUp() {
        harness = new ReturnHarness(mockMvc, employees, customers, products, transactions);
    }

    @Test
    void aGrantSettlesAboveTheCeilingWithoutRaisingItAndDoesNotUnlockTheOtherScope() throws Exception {
        Employee cashier = harness.employee(EmployeeRole.CASHIER);
        Employee other = harness.employee(EmployeeRole.CASHIER);
        Employee manager = harness.employee(EmployeeRole.MANAGER);
        Customer customer = harness.customer();
        long held = complete(cashier, customer, "1500.00", "PENDING_MANAGER");
        complete(cashier, null, "2500.00", "PENDING_MANAGER");
        OperationalRestriction customerRow = restrictions.findByScopeTypeAndSubjectId(
                RestrictionScope.CUSTOMER, customer.getId()).orElseThrow();
        OperationalRestriction employeeRow = restrictions.findByScopeTypeAndSubjectId(
                RestrictionScope.EMPLOYEE, cashier.getId()).orElseThrow();
        assertEquals(RestrictionReasons.STOP_LOSS, customerRow.getReason());
        assertEquals(new BigDecimal("1000.00"), exposurePolicy.customerLimit());

        grant(manager, customerRow, "300.00");
        assertEquals(TransactionStatus.PENDING_MANAGER, transactions.findById(held).orElseThrow().getStatus());
        assertEquals(ReservationState.RESERVED, reservations.findByReturnTransactionId(held).orElseThrow().getState());

        long settled = complete(other, customer, "100.00", "COMPLETED");
        RefundDecision decision = decisions.findByReturnTransactionId(settled).orElseThrow();
        assertEquals("AUTHORIZATION_WITHIN_GRANT", decision.getGoverningReason());
        assertTrue(decision.getReasonCodes().contains("STOP_LOSS"));
        assertEquals(0, decision.getCustomerLimit().compareTo(new BigDecimal("1000.00")));
        assertEquals(Boolean.TRUE, decision.getCustomerExceeded());
        assertEquals(ReservationState.SETTLED, reservations.findByReturnTransactionId(settled).orElseThrow().getState());
        assertEquals(0, restrictions.findByScopeTypeAndSubjectId(RestrictionScope.CUSTOMER, customer.getId())
                .orElseThrow().getRemainingAmount().compareTo(new BigDecimal("200.00")));
        assertEquals(new BigDecimal("1000.00"), exposurePolicy.customerLimit());

        mockMvc.perform(post("/api/v1/returns/" + held + "/manager-decisions")
                        .with(user(manager.getUsername()).roles("MANAGER"))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"decision\":\"APPROVE\",\"note\":\"too large for the grant\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("SCOPE_RESTRICTED"));
        assertEquals(TransactionStatus.PENDING_MANAGER, transactions.findById(held).orElseThrow().getStatus());
        assertEquals(0, restrictions.findByScopeTypeAndSubjectId(RestrictionScope.CUSTOMER, customer.getId())
                .orElseThrow().getRemainingAmount().compareTo(new BigDecimal("200.00")));

        long employeeAttempt = harness.ready(other, harness.customer(), "12.50", "1", sku()).returnId();
        mockMvc.perform(post("/api/v1/returns/" + employeeAttempt + "/complete")
                        .with(user(cashier.getUsername()).roles("CASHIER"))
                        .with(csrf()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.scope").value("EMPLOYEE"))
                .andExpect(jsonPath("$.state").value("ACTIVE"));
        assertEquals(RestrictionState.ACTIVE, restrictions.findByScopeTypeAndSubjectId(
                RestrictionScope.EMPLOYEE, cashier.getId()).orElseThrow().getState());
        assertEquals(employeeRow.getId(), restrictions.findByScopeTypeAndSubjectId(
                RestrictionScope.EMPLOYEE, cashier.getId()).orElseThrow().getId());
    }

    @Test
    void bothGrantsAreConsumedTogetherAndADenialConsumesNeither() throws Exception {
        Employee cashier = harness.employee(EmployeeRole.CASHIER);
        Employee manager = harness.employee(EmployeeRole.MANAGER);
        Customer customer = harness.customer();
        long held = complete(cashier, customer, "1500.00", "PENDING_MANAGER");
        complete(cashier, null, "2500.00", "PENDING_MANAGER");
        grant(manager, restrictions.findByScopeTypeAndSubjectId(RestrictionScope.CUSTOMER, customer.getId()).orElseThrow(), "400.00");
        grant(manager, restrictions.findByScopeTypeAndSubjectId(RestrictionScope.EMPLOYEE, cashier.getId()).orElseThrow(), "400.00");

        mockMvc.perform(post("/api/v1/returns/" + held + "/manager-decisions")
                        .with(user(manager.getUsername()).roles("MANAGER"))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"decision\":\"DENY\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("DENIED"));
        assertEquals(ReservationState.RELEASED, reservations.findByReturnTransactionId(held).orElseThrow().getState());
        assertEquals(0, remaining(RestrictionScope.CUSTOMER, customer.getId()).compareTo(new BigDecimal("400.00")));
        assertEquals(0, remaining(RestrictionScope.EMPLOYEE, cashier.getId()).compareTo(new BigDecimal("400.00")));

        complete(cashier, customer, "100.00", "COMPLETED");
        assertEquals(0, remaining(RestrictionScope.CUSTOMER, customer.getId()).compareTo(new BigDecimal("300.00")));
        assertEquals(0, remaining(RestrictionScope.EMPLOYEE, cashier.getId()).compareTo(new BigDecimal("300.00")));

        long blocked = harness.ready(cashier, customer, "500.00", "1", sku()).returnId();
        mockMvc.perform(post("/api/v1/returns/" + blocked + "/complete")
                        .with(user(cashier.getUsername()).roles("CASHIER"))
                        .with(csrf()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("SCOPE_RESTRICTED"));
        assertEquals(0, remaining(RestrictionScope.CUSTOMER, customer.getId()).compareTo(new BigDecimal("300.00")));
        assertEquals(0, remaining(RestrictionScope.EMPLOYEE, cashier.getId()).compareTo(new BigDecimal("300.00")));
        assertTrue(reservations.findByReturnTransactionId(blocked).isEmpty());
    }

    private BigDecimal remaining(RestrictionScope scope, long subjectId) {
        return restrictions.findByScopeTypeAndSubjectId(scope, subjectId).orElseThrow().getRemainingAmount();
    }

    private void grant(Employee manager, OperationalRestriction row, String amount) throws Exception {
        mockMvc.perform(post("/api/v1/restrictions/" + row.getId() + "/decisions")
                        .with(user(manager.getUsername()).roles("MANAGER"))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"decision":"AUTHORIZE","scope":"%s","subjectId":%d,"cycle":%d,"actionSequence":%d,"justification":"Bounded refund","authorizedAmount":%s}
                                """.formatted(row.getScopeType().name(), row.getSubjectId(), row.getCycle(), row.getActionSequence(), amount)))
                .andExpect(status().isOk());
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
        return "money-" + UUID.randomUUID();
    }
}
