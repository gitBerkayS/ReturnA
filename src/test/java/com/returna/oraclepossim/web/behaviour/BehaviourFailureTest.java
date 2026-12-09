package com.returna.oraclepossim.web.behaviour;

import com.returna.oraclepossim.authorization.AuthorizationResult;
import com.returna.oraclepossim.authorization.ReturnAuthorizationContext;
import com.returna.oraclepossim.authorization.TenderAuthorizationRoute;
import com.returna.oraclepossim.model.identity.Employee;
import com.returna.oraclepossim.model.identity.EmployeeRole;
import com.returna.oraclepossim.model.transaction.TransactionStatus;
import com.returna.oraclepossim.repository.behaviour.BehaviourEvaluationRepository;
import com.returna.oraclepossim.repository.catalog.ProductRepository;
import com.returna.oraclepossim.repository.identity.CustomerRepository;
import com.returna.oraclepossim.repository.identity.EmployeeRepository;
import com.returna.oraclepossim.repository.transaction.RetailTransactionRepository;
import com.returna.oraclepossim.service.returns.TenderService;
import com.returna.oraclepossim.web.exposure.ReturnHarness;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest(properties = {
        "spring.profiles.active=test",
        "spring.datasource.url=jdbc:h2:mem:behaviour-fail;DB_CLOSE_DELAY=-1",
        "possim.tender.authorization-route=behaviour-fail"
})
@AutoConfigureMockMvc
@Import(BehaviourFailureTest.Route.class)
class BehaviourFailureTest {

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
    private BehaviourEvaluationRepository evaluations;

    @Autowired
    private TenderService tenderService;

    private ReturnHarness harness;

    @BeforeEach
    void setUp() {
        harness = new ReturnHarness(mockMvc, employees, customers, products, transactions);
    }

    @Test
    void anAuthorizationFailureAddsNoBehaviouralPoints() throws Exception {
        Employee cashier = harness.employee(EmployeeRole.CASHIER);
        long returnId = harness.ready(cashier, harness.customer(), "40.00", "1", "fail-" + UUID.randomUUID()).returnId();
        var context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(new UsernamePasswordAuthenticationToken(
                cashier.getUsername(), "hash", List.of(new SimpleGrantedAuthority("ROLE_CASHIER"))));
        SecurityContextHolder.setContext(context);
        try {
            RuntimeException failure = assertThrows(RuntimeException.class, () -> tenderService.complete(returnId));
            assertEquals("Tender authorization is unavailable", failure.getMessage());
            assertFalse(failure.getMessage().contains("agent down"));
        } finally {
            SecurityContextHolder.clearContext();
        }
        assertEquals(TransactionStatus.PENDING_AUTHORIZATION, transactions.findById(returnId).orElseThrow().getStatus());
        assertTrue(evaluations.findByReturnTransactionIdOrderByIdAsc(returnId).isEmpty());
    }

    @TestConfiguration
    static class Route {
        @Bean
        TenderAuthorizationRoute behaviourFailRoute() {
            return new TenderAuthorizationRoute() {
                @Override
                public String name() {
                    return "behaviour-fail";
                }

                @Override
                public AuthorizationResult authorize(ReturnAuthorizationContext context) {
                    throw new IllegalStateException("agent down");
                }
            };
        }
    }
}
