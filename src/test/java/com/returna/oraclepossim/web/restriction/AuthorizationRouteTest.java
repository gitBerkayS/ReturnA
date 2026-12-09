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
import com.returna.oraclepossim.repository.exposure.ExposureReservationRepository;
import com.returna.oraclepossim.repository.identity.CustomerRepository;
import com.returna.oraclepossim.repository.identity.EmployeeRepository;
import com.returna.oraclepossim.repository.restriction.OperationalRestrictionRepository;
import com.returna.oraclepossim.repository.transaction.RetailTransactionRepository;
import com.returna.oraclepossim.web.exposure.ReturnHarness;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "spring.profiles.active=test",
        "spring.datasource.url=jdbc:h2:mem:restriction-grant-route;DB_CLOSE_DELAY=-1",
        "possim.behaviour.enforcement=shadow",
        "possim.restriction.enforcement=enforce",
        "possim.exposure.zone=UTC",
        "possim.tender.authorization-route=grant-route"
})
@AutoConfigureMockMvc
@Import(AuthorizationRouteTest.Route.class)
class AuthorizationRouteTest {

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
    private ExposureReservationRepository reservations;

    private ReturnHarness harness;

    @BeforeEach
    void setUp() {
        harness = new ReturnHarness(mockMvc, employees, customers, products, transactions);
    }

    @Test
    void aGrantDoesNotOverrideARouteDenialOrARouteReview() throws Exception {
        Employee cashier = harness.employee(EmployeeRole.CASHIER);
        Employee manager = harness.employee(EmployeeRole.MANAGER);
        Customer customer = harness.customer();
        long held = finish(cashier, customer, "1500.00", "SEED-1500", "PENDING_MANAGER");
        var row = restrictions.findByScopeTypeAndSubjectId(RestrictionScope.CUSTOMER, customer.getId()).orElseThrow();
        mockMvc.perform(post("/api/v1/restrictions/" + row.getId() + "/decisions")
                        .with(user(manager.getUsername()).roles("MANAGER"))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"decision":"AUTHORIZE","scope":"CUSTOMER","subjectId":%d,"cycle":1,"actionSequence":0,"justification":"Bounded","authorizedAmount":500.00}
                                """.formatted(customer.getId())))
                .andExpect(status().isOk());

        long denied = finish(cashier, customer, "100.00", "DENY-SKU", "DENIED");
        long review = finish(cashier, customer, "100.00", "REVIEW-SKU", "PENDING_MANAGER");
        assertEquals(TransactionStatus.PENDING_MANAGER, transactions.findById(held).orElseThrow().getStatus());
        assertEquals(ReservationState.RELEASED, reservations.findByReturnTransactionId(denied).orElseThrow().getState());
        assertEquals(ReservationState.RESERVED, reservations.findByReturnTransactionId(review).orElseThrow().getState());
        assertEquals(0, restrictions.findByScopeTypeAndSubjectId(RestrictionScope.CUSTOMER, customer.getId())
                .orElseThrow().getRemainingAmount().compareTo(new BigDecimal("500.00")));
    }

    private long finish(Employee cashier, Customer customer, String price, String sku, String expected) throws Exception {
        long returnId = harness.ready(cashier, customer, price, "1", sku).returnId();
        mockMvc.perform(post("/api/v1/returns/" + returnId + "/complete")
                        .with(user(cashier.getUsername()).roles("CASHIER"))
                        .with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value(expected));
        return returnId;
    }

    static class Route {
        @Bean
        TenderAuthorizationRoute grantRoute() {
            return new TenderAuthorizationRoute() {
                @Override
                public String name() {
                    return "grant-route";
                }

                @Override
                public AuthorizationResult authorize(ReturnAuthorizationContext context) {
                    String sku = context.lines().get(0).sku();
                    if ("DENY-SKU".equals(sku)) {
                        return new AuthorizationResult(AuthorizationDecision.DENY, "Denied by test route");
                    }
                    if ("REVIEW-SKU".equals(sku)) {
                        return new AuthorizationResult(AuthorizationDecision.MANAGER_REVIEW, "Review");
                    }
                    return new AuthorizationResult(AuthorizationDecision.APPROVE, "Approved");
                }
            };
        }
    }
}
