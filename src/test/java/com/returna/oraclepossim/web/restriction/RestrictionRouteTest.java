package com.returna.oraclepossim.web.restriction;

import com.returna.oraclepossim.authorization.AuthorizationDecision;
import com.returna.oraclepossim.authorization.AuthorizationResult;
import com.returna.oraclepossim.authorization.ReturnAuthorizationContext;
import com.returna.oraclepossim.authorization.TenderAuthorizationRoute;
import com.returna.oraclepossim.model.exposure.ReservationState;
import com.returna.oraclepossim.model.identity.Customer;
import com.returna.oraclepossim.model.identity.Employee;
import com.returna.oraclepossim.model.identity.EmployeeRole;
import com.returna.oraclepossim.model.restriction.RestrictionScope;
import com.returna.oraclepossim.model.transaction.TransactionStatus;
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

import java.math.BigDecimal;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "spring.profiles.active=test",
        "spring.datasource.url=jdbc:h2:mem:restriction-route;DB_CLOSE_DELAY=-1",
        "possim.behaviour.enforcement=shadow",
        "possim.restriction.enforcement=enforce",
        "possim.exposure.zone=UTC",
        "possim.tender.authorization-route=restriction-route"
})
@AutoConfigureMockMvc
@Import(RestrictionRouteTest.Route.class)
class RestrictionRouteTest {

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

    private ReturnHarness harness;

    @BeforeEach
    void setUp() {
        harness = new ReturnHarness(mockMvc, employees, customers, products, transactions);
    }

    @Test
    void anOrdinaryManagerHoldDoesNotRestrictTheScopeAndCanStillBeApproved() throws Exception {
        Employee cashier = harness.employee(EmployeeRole.CASHIER);
        Employee manager = harness.employee(EmployeeRole.MANAGER);
        Customer customer = harness.customer();
        long held = complete(cashier, customer, "10.00", "HOLD", "PENDING_MANAGER");

        assertFalse(restrictions.findByScopeTypeAndSubjectId(RestrictionScope.CUSTOMER, customer.getId()).isPresent());
        assertFalse(restrictions.findByScopeTypeAndSubjectId(RestrictionScope.EMPLOYEE, cashier.getId()).isPresent());
        assertEquals(DecisionReasons.ROUTE_MANAGER_REVIEW, decisions.findByReturnTransactionId(held).orElseThrow().getGoverningReason());

        mockMvc.perform(post("/api/v1/returns/" + held + "/manager-decisions")
                        .with(user(manager.getUsername()).roles("MANAGER"))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"decision\":\"APPROVE\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("COMPLETED"));
        assertEquals(ReservationState.SETTLED, reservations.findByReturnTransactionId(held).orElseThrow().getState());
        assertFalse(restrictions.findByScopeTypeAndSubjectId(RestrictionScope.CUSTOMER, customer.getId()).isPresent());
    }

    @Test
    void aDeniedReturnThatAlsoCrossesTheCeilingDoesNotKeepAFinancialRestriction() throws Exception {
        Employee cashier = harness.employee(EmployeeRole.CASHIER);
        Customer customer = harness.customer();
        long denied = complete(cashier, customer, "1500.00", "deny", "DENIED");

        assertEquals(TransactionStatus.DENIED, transactions.findById(denied).orElseThrow().getStatus());
        assertEquals(ReservationState.RELEASED, reservations.findByReturnTransactionId(denied).orElseThrow().getState());
        assertEquals(AuthorizationDecision.DENY.name(), decisions.findByReturnTransactionId(denied).orElseThrow().getOutcome());
        assertFalse(restrictions.findByScopeTypeAndSubjectId(RestrictionScope.CUSTOMER, customer.getId()).isPresent());
        assertFalse(restrictions.findByScopeTypeAndSubjectId(RestrictionScope.EMPLOYEE, cashier.getId()).isPresent());
        complete(cashier, customer, "12.50", "later", "COMPLETED");
    }

    private long complete(Employee cashier, Customer customer, String price, String skuPrefix, String expected) throws Exception {
        long returnId = harness.ready(cashier, customer, price, "1", skuPrefix + "-" + UUID.randomUUID()).returnId();
        mockMvc.perform(post("/api/v1/returns/" + returnId + "/complete")
                        .with(user(cashier.getUsername()).roles("CASHIER"))
                        .with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value(expected));
        return returnId;
    }

    @TestConfiguration
    static class Route {
        @Bean
        TenderAuthorizationRoute restrictionRoute() {
            return new TenderAuthorizationRoute() {
                @Override
                public String name() {
                    return "restriction-route";
                }

                @Override
                public AuthorizationResult authorize(ReturnAuthorizationContext context) {
                    if (context.refundTotal().compareTo(new BigDecimal("1000")) >= 0) {
                        return new AuthorizationResult(AuthorizationDecision.DENY, "Denied");
                    }
                    if (context.lines().get(0).sku().startsWith("HOLD")) {
                        return new AuthorizationResult(AuthorizationDecision.MANAGER_REVIEW, "Review");
                    }
                    return new AuthorizationResult(AuthorizationDecision.APPROVE, "Approved");
                }
            };
        }
    }
}
