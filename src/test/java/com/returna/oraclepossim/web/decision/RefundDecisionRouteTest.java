package com.returna.oraclepossim.web.decision;

import com.returna.oraclepossim.authorization.AssessmentPayload;
import com.returna.oraclepossim.authorization.AuthorizationDecision;
import com.returna.oraclepossim.authorization.AuthorizationResult;
import com.returna.oraclepossim.authorization.ReturnAuthorizationContext;
import com.returna.oraclepossim.authorization.TenderAuthorizationRoute;
import com.returna.oraclepossim.model.activity.ActivityEventType;
import com.returna.oraclepossim.model.exposure.ReservationState;
import com.returna.oraclepossim.model.identity.Customer;
import com.returna.oraclepossim.model.identity.Employee;
import com.returna.oraclepossim.model.identity.EmployeeRole;
import com.returna.oraclepossim.model.transaction.RetailTransaction;
import com.returna.oraclepossim.model.transaction.TransactionStatus;
import com.returna.oraclepossim.repository.activity.ActivityEventRepository;
import com.returna.oraclepossim.repository.behaviour.BehaviourEvaluationRepository;
import com.returna.oraclepossim.repository.catalog.ProductRepository;
import com.returna.oraclepossim.repository.decision.RefundDecisionRepository;
import com.returna.oraclepossim.repository.exposure.ExposureReservationRepository;
import com.returna.oraclepossim.repository.identity.CustomerRepository;
import com.returna.oraclepossim.repository.identity.EmployeeRepository;
import com.returna.oraclepossim.repository.transaction.RetailTransactionRepository;
import com.returna.oraclepossim.web.exposure.ReturnHarness;
import jakarta.servlet.ServletException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.nullValue;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "spring.profiles.active=test",
        "spring.datasource.url=jdbc:h2:mem:refund-route;DB_CLOSE_DELAY=-1",
        "possim.behaviour.enforcement=enforce",
        "possim.tender.authorization-route=decision-route"
})
@AutoConfigureMockMvc
@Import(RefundDecisionRouteTest.Route.class)
class RefundDecisionRouteTest {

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
    private RefundDecisionRepository decisions;

    @Autowired
    private ExposureReservationRepository reservations;

    @Autowired
    private ActivityEventRepository activityEvents;

    private ReturnHarness harness;

    @BeforeEach
    void setUp() {
        Route.failures.set(0);
        harness = new ReturnHarness(mockMvc, employees, customers, products, transactions);
    }

    @Test
    void aLegacyDenialKeepsDenyWhenStopLossAndBehaviourAlsoApply() throws Exception {
        Employee cashier = harness.employee(EmployeeRole.CASHIER);
        Customer customer = harness.customer();
        for (int index = 0; index < 4; index++) {
            long prior = harness.ready(cashier, customer, "10.00", "1", "prior-" + UUID.randomUUID()).returnId();
            mockMvc.perform(post("/api/v1/returns/" + prior + "/complete")
                            .with(user(cashier.getUsername()).roles("CASHIER"))
                            .with(csrf()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("COMPLETED"));
        }
        long denied = harness.ready(cashier, customer, "1000.01", "1", "DENY-" + UUID.randomUUID()).returnId();

        mockMvc.perform(post("/api/v1/returns/" + denied + "/complete")
                        .with(user(cashier.getUsername()).roles("CASHIER"))
                        .with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("DENIED"))
                .andExpect(jsonPath("$.assessment.decision").value("DENY"))
                .andExpect(jsonPath("$.assessment.policyVersion").value("returna-policy-v1"))
                .andExpect(jsonPath("$.decision.outcome").value("DENY"))
                .andExpect(jsonPath("$.decision.governingReason").value("ROUTE_DENY"))
                .andExpect(jsonPath("$.decision.authorizationPolicyVersion").value("returna-policy-v1"))
                .andExpect(jsonPath("$.decision.behaviourRecommendation").value("MANAGER_APPROVAL_RECOMMENDED"))
                .andExpect(jsonPath("$.decision.exposureExceeded").value(true))
                .andExpect(jsonPath("$.decision.reviewPriority").value(nullValue()))
                .andExpect(jsonPath("$.decision.reasonCodes", hasItem("ROUTE_DENY")))
                .andExpect(jsonPath("$.decision.reasonCodes", hasItem("STOP_LOSS")))
                .andExpect(jsonPath("$.decision.reasonCodes", hasItem("BEHAVIOUR_MANAGER_APPROVAL_RECOMMENDED")))
                .andExpect(jsonPath("$.enforcement").value(nullValue()));

        assertEquals(ReservationState.RELEASED, reservations.findByReturnTransactionId(denied).orElseThrow().getState());
        assertEquals(1, evaluations.findByReturnTransactionIdOrderByIdAsc(denied).size());
    }

    @Test
    void anAuthorizationFailureCanBeRetried() throws Exception {
        Employee cashier = harness.employee(EmployeeRole.CASHIER);
        long returnId = harness.ready(cashier, harness.customer(), "15.00", "1", "FAIL-" + UUID.randomUUID()).returnId();

        mockMvc.perform(post("/api/v1/returns/" + returnId + "/complete")
                        .with(user(cashier.getUsername()).roles("CASHIER"))
                        .with(csrf()))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.code").value("ROUTE_FAILED"))
                .andExpect(jsonPath("$.message").value("Tender authorization is unavailable"))
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.not(
                        org.hamcrest.Matchers.containsString("agent down"))));
        assertEquals(TransactionStatus.PENDING_AUTHORIZATION, transactions.findById(returnId).orElseThrow().getStatus());
        assertEquals(ReservationState.RESERVED, reservations.findByReturnTransactionId(returnId).orElseThrow().getState());
        assertTrue(decisions.findByReturnTransactionId(returnId).isEmpty());
        assertTrue(activityEvents.findFirstByReturnTransactionIdAndTypeOrderByIdDesc(
                        returnId, ActivityEventType.AUTHORIZATION_FAILED)
                .orElseThrow().getEvidence().contains("ROUTE_FAILED"));

        mockMvc.perform(post("/api/v1/returns/" + returnId + "/complete")
                        .with(user(cashier.getUsername()).roles("CASHIER"))
                        .with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("COMPLETED"))
                .andExpect(jsonPath("$.decision.outcome").value("APPROVE"));
        assertEquals(1, evaluations.findByReturnTransactionIdOrderByIdAsc(returnId).size());
    }

    @Test
    void aStaleAuthorizationStoresNoDecision() throws Exception {
        Employee cashier = harness.employee(EmployeeRole.CASHIER);
        long returnId = harness.ready(cashier, harness.customer(), "15.00", "1", "STALE-" + UUID.randomUUID()).returnId();

        mockMvc.perform(post("/api/v1/returns/" + returnId + "/complete")
                        .with(user(cashier.getUsername()).roles("CASHIER"))
                        .with(csrf()))
                .andExpect(status().isConflict());

        RetailTransaction stored = transactions.findById(returnId).orElseThrow();
        assertEquals(TransactionStatus.PENDING_AUTHORIZATION, stored.getStatus());
        assertTrue(decisions.findByReturnTransactionId(returnId).isEmpty());
        assertTrue(evaluations.findByReturnTransactionIdOrderByIdAsc(returnId).isEmpty());
        assertEquals(ReservationState.RESERVED, reservations.findByReturnTransactionId(returnId).orElseThrow().getState());
    }

    @TestConfiguration
    static class Route {
        static final AtomicInteger failures = new AtomicInteger();

        @Bean
        TenderAuthorizationRoute decisionRoute(RetailTransactionRepository transactions) {
            return new TenderAuthorizationRoute() {
                @Override
                public String name() {
                    return "decision-route";
                }

                @Override
                public AuthorizationResult authorize(ReturnAuthorizationContext context) {
                    String sku = context.lines().get(0).sku();
                    if (sku.startsWith("FAIL")) {
                        if (failures.getAndIncrement() == 0) {
                            throw new IllegalStateException("agent down");
                        }
                        return new AuthorizationResult(AuthorizationDecision.APPROVE, "retried");
                    }
                    if (sku.startsWith("DENY")) {
                        return new AuthorizationResult(AuthorizationDecision.DENY, "legacy deny",
                                new AssessmentPayload("returna-policy-v1", 90, "HIGH", List.of(
                                        new AssessmentPayload.Reason("STACKED", 90, "legacy denial"))));
                    }
                    if (sku.startsWith("STALE")) {
                        RetailTransaction current = transactions.findById(context.returnId()).orElseThrow();
                        current.setReceiptNumber("changed-" + context.returnId());
                        transactions.saveAndFlush(current);
                        return new AuthorizationResult(AuthorizationDecision.APPROVE, "stale");
                    }
                    return new AuthorizationResult(AuthorizationDecision.APPROVE, "approved");
                }
            };
        }
    }
}
