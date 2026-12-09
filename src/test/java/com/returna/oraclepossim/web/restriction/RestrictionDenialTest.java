package com.returna.oraclepossim.web.restriction;

import com.returna.oraclepossim.authorization.AuthorizationDecision;
import com.returna.oraclepossim.authorization.AuthorizationResult;
import com.returna.oraclepossim.authorization.ReturnAuthorizationContext;
import com.returna.oraclepossim.authorization.TenderAuthorizationRoute;
import com.returna.oraclepossim.model.exposure.ReservationState;
import com.returna.oraclepossim.model.identity.Customer;
import com.returna.oraclepossim.model.identity.Employee;
import com.returna.oraclepossim.model.identity.EmployeeRole;
import com.returna.oraclepossim.model.restriction.OperationalRestriction;
import com.returna.oraclepossim.model.restriction.RestrictionScope;
import com.returna.oraclepossim.repository.catalog.ProductRepository;
import com.returna.oraclepossim.repository.decision.RefundDecisionRepository;
import com.returna.oraclepossim.repository.exposure.ExposureReservationRepository;
import com.returna.oraclepossim.repository.identity.CustomerRepository;
import com.returna.oraclepossim.repository.identity.EmployeeRepository;
import com.returna.oraclepossim.repository.restriction.OperationalRestrictionRepository;
import com.returna.oraclepossim.repository.transaction.RetailTransactionRepository;
import com.returna.oraclepossim.service.decision.DecisionReasons;
import com.returna.oraclepossim.service.restriction.RestrictionReasons;
import com.returna.oraclepossim.web.exposure.ReturnHarness;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "spring.profiles.active=test",
        "spring.datasource.url=jdbc:h2:mem:restriction-denial;DB_CLOSE_DELAY=-1",
        "possim.behaviour.enforcement=enforce",
        "possim.behaviour.manager-at=8",
        "possim.restriction.enforcement=enforce",
        "possim.exposure.zone=UTC",
        "possim.tender.authorization-route=restriction-denial"
})
@AutoConfigureMockMvc
@Import(RestrictionDenialTest.Route.class)
class RestrictionDenialTest {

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
    private ExposureReservationRepository reservations;

    @Autowired
    private RefundDecisionRepository decisions;

    @Autowired
    private PlatformTransactionManager transactionManager;

    private ReturnHarness harness;

    @BeforeEach
    void setUp() {
        harness = new ReturnHarness(mockMvc, employees, customers, products, transactions);
    }

    @Test
    void aDenialStillRestrictsAQualifyingSubjectAndDoesNotBecomeAnApproval() throws Exception {
        Employee cashier = harness.employee(EmployeeRole.CASHIER);
        Customer customer = harness.customer();
        complete(cashier, customer, "10.00", "COMPLETED");
        complete(cashier, customer, "10.00", "COMPLETED");
        long denied = complete(cashier, customer, "1500.00", "DENIED");

        assertEquals(AuthorizationDecision.DENY.name(), decisions.findByReturnTransactionId(denied).orElseThrow().getOutcome());
        assertEquals(DecisionReasons.ROUTE_DENY, decisions.findByReturnTransactionId(denied).orElseThrow().getGoverningReason());
        assertEquals(ReservationState.RELEASED, reservations.findByReturnTransactionId(denied).orElseThrow().getState());
        OperationalRestriction restriction = restrictions.findByScopeTypeAndSubjectId(
                RestrictionScope.CUSTOMER, customer.getId()).orElseThrow();
        assertEquals(RestrictionReasons.BEHAVIOUR_MANAGER_THRESHOLD, restriction.getReason());
        assertTrue(restriction.isExposureExceeded());
        assertFalse(restrictions.findByScopeTypeAndSubjectId(RestrictionScope.EMPLOYEE, cashier.getId()).isPresent());

        mockMvc.perform(post("/api/v1/returns")
                        .with(user(cashier.getUsername()).roles("CASHIER"))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"originalTransactionId\":" + saleId(denied) + "}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("SCOPE_RESTRICTED"))
                .andExpect(jsonPath("$.scope").value("CUSTOMER"));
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

    private long saleId(long returnId) {
        return new TransactionTemplate(transactionManager).execute(status ->
                transactions.findById(returnId).orElseThrow().getOriginalTransaction().getId());
    }

    private static String sku() {
        return "deny-" + UUID.randomUUID();
    }

    @TestConfiguration
    static class Route {
        @Bean
        TenderAuthorizationRoute restrictionDenialRoute() {
            return new TenderAuthorizationRoute() {
                @Override
                public String name() {
                    return "restriction-denial";
                }

                @Override
                public AuthorizationResult authorize(ReturnAuthorizationContext context) {
                    if (context.refundTotal().compareTo(new BigDecimal("100")) >= 0) {
                        return new AuthorizationResult(AuthorizationDecision.DENY, "Denied");
                    }
                    return new AuthorizationResult(AuthorizationDecision.APPROVE, "Approved");
                }
            };
        }
    }
}
