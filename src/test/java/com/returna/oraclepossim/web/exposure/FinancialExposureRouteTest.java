package com.returna.oraclepossim.web.exposure;

import com.returna.oraclepossim.authorization.AssessmentPayload;
import com.returna.oraclepossim.authorization.AuthorizationDecision;
import com.returna.oraclepossim.authorization.AuthorizationResult;
import com.returna.oraclepossim.authorization.ReturnAuthorizationContext;
import com.returna.oraclepossim.authorization.TenderAuthorizationRoute;
import com.returna.oraclepossim.model.exposure.ReservationState;
import com.returna.oraclepossim.model.identity.Employee;
import com.returna.oraclepossim.model.identity.EmployeeRole;
import com.returna.oraclepossim.model.transaction.TransactionStatus;
import com.returna.oraclepossim.repository.catalog.ProductRepository;
import com.returna.oraclepossim.repository.exposure.ExposureReservationRepository;
import com.returna.oraclepossim.repository.identity.CustomerRepository;
import com.returna.oraclepossim.repository.identity.EmployeeRepository;
import com.returna.oraclepossim.repository.transaction.RetailTransactionRepository;
import jakarta.persistence.EntityManager;
import jakarta.servlet.ServletException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import static org.hamcrest.Matchers.nullValue;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = "spring.profiles.active=test")
@AutoConfigureMockMvc
@Transactional
@Import(FinancialExposureRouteTest.Script.class)
@TestPropertySource(properties = "possim.tender.authorization-route=exposure-script")
class FinancialExposureRouteTest {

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
    private ExposureReservationRepository reservations;

    @Autowired
    private EntityManager entityManager;

    private ReturnHarness harness;

    @BeforeEach
    void setUp() {
        harness = new ReturnHarness(mockMvc, employees, customers, products, transactions);
    }

    @Test
    void aRouteDenialStaysADenialWhenExposureIsAlsoOverTheCeiling() throws Exception {
        Employee cashier = harness.employee(EmployeeRole.CASHIER);
        long returnId = harness.ready(cashier, harness.customer(), "1000.01", "1", "DENY80-" + UUID.randomUUID()).returnId();
        mockMvc.perform(post("/api/v1/returns/" + returnId + "/complete")
                        .with(user(cashier.getUsername()).roles("CASHIER"))
                        .with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("DENIED"))
                .andExpect(jsonPath("$.assessment.score").value(80))
                .andExpect(jsonPath("$.assessment.level").value("HIGH"))
                .andExpect(jsonPath("$.assessment.decision").value("DENY"))
                .andExpect(jsonPath("$.assessment.policyVersion").value("returna-policy-v1"))
                .andExpect(jsonPath("$.assessment.reasons[0].points").value(15))
                .andExpect(jsonPath("$.enforcement").value(nullValue()));
        assertEquals(ReservationState.RELEASED, reservation(returnId).getState());
    }

    @Test
    void aBehaviouralHoldBelowTheCeilingKeepsTheV1ScoreAndReservesQuantity() throws Exception {
        Employee cashier = harness.employee(EmployeeRole.CASHIER);
        var customer = harness.customer();
        ReturnHarness.ReadyReturn first = harness.ready(cashier, customer, "40.00", "1", "SCORE50-" + UUID.randomUUID());
        mockMvc.perform(post("/api/v1/returns/" + first.returnId() + "/complete")
                        .with(user(cashier.getUsername()).roles("CASHIER"))
                        .with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PENDING_MANAGER"))
                .andExpect(jsonPath("$.assessment.score").value(50))
                .andExpect(jsonPath("$.assessment.decision").value("MANAGER_REVIEW"))
                .andExpect(jsonPath("$.assessment.policyVersion").value("returna-policy-v1"))
                .andExpect(jsonPath("$.enforcement").value(nullValue()));
        assertEquals(ReservationState.RESERVED, reservation(first.returnId()).getState());

        long other = openReturn(cashier, first.saleId());
        MvcResult rejected = mockMvc.perform(post("/api/v1/returns/" + other + "/items")
                        .with(user(cashier.getUsername()).roles("CASHIER"))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"originalSaleLineId":%d,"quantity":1,"reasonCode":"CHANGED_MIND","condition":"NEW"}
                                """.formatted(first.saleLineId())))
                .andExpect(status().isBadRequest())
                .andReturn();
        assertEquals(
                "Return quantity exceeds the remaining returnable quantity of 0",
                rejected.getResolvedException().getMessage());
    }

    @Test
    void anAgentApprovalOverTheCeilingIsTightenedWithoutChangingTheScore() throws Exception {
        Employee cashier = harness.employee(EmployeeRole.CASHIER);
        long returnId = harness.ready(cashier, null, "2000.01", "1", "APPROVE10-" + UUID.randomUUID()).returnId();
        mockMvc.perform(post("/api/v1/returns/" + returnId + "/complete")
                        .with(user(cashier.getUsername()).roles("CASHIER"))
                        .with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PENDING_MANAGER"))
                .andExpect(jsonPath("$.assessment.score").value(10))
                .andExpect(jsonPath("$.assessment.decision").value("APPROVE"))
                .andExpect(jsonPath("$.assessment.level").value("LOW"))
                .andExpect(jsonPath("$.assessment.reasons[0].code").value("NO_CUSTOMER"))
                .andExpect(jsonPath("$.assessment.reasons[0].points").value(10))
                .andExpect(jsonPath("$.enforcement.code").value("STOP_LOSS"))
                .andExpect(jsonPath("$.enforcement.scopes[0].type").value("EMPLOYEE"));
        assertEquals(ReservationState.RESERVED, reservation(returnId).getState());
    }

    @Test
    void anAuthorizationFailureKeepsOneReservationAndARetryDoesNotDuplicateIt() throws Exception {
        Employee cashier = harness.employee(EmployeeRole.CASHIER);
        long returnId = harness.ready(cashier, harness.customer(), "15.00", "1", "FAILONCE-" + UUID.randomUUID()).returnId();
        mockMvc.perform(post("/api/v1/returns/" + returnId + "/complete")
                        .with(user(cashier.getUsername()).roles("CASHIER"))
                        .with(csrf()))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.code").value("ROUTE_FAILED"))
                .andExpect(jsonPath("$.message").value("Tender authorization is unavailable"))
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.not(
                        org.hamcrest.Matchers.containsString("authorization unavailable"))));
        assertEquals(TransactionStatus.PENDING_AUTHORIZATION, transactions.findById(returnId).orElseThrow().getStatus());
        assertEquals(ReservationState.RESERVED, reservation(returnId).getState());

        mockMvc.perform(post("/api/v1/returns/" + returnId + "/complete")
                        .with(user(cashier.getUsername()).roles("CASHIER"))
                        .with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("COMPLETED"))
                .andExpect(jsonPath("$.enforcement").value(nullValue()));
        assertEquals(1, reservations.findByReturnTransactionIdIn(List.of(returnId)).size());
        assertEquals(ReservationState.SETTLED, reservation(returnId).getState());
    }

    @Test
    void managerDenialReleasesReservedQuantity() throws Exception {
        Employee cashier = harness.employee(EmployeeRole.CASHIER);
        Employee manager = harness.employee(EmployeeRole.MANAGER);
        ReturnHarness.ReadyReturn first = harness.ready(cashier, harness.customer(), "20.00", "1", "REVIEW-UNIT-" + UUID.randomUUID());
        long second = openReturn(cashier, first.saleId());
        mockMvc.perform(post("/api/v1/returns/" + second + "/items")
                        .with(user(cashier.getUsername()).roles("CASHIER"))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"originalSaleLineId":%d,"quantity":1,"reasonCode":"CHANGED_MIND","condition":"NEW"}
                                """.formatted(first.saleLineId())))
                .andExpect(status().isCreated());
        mockMvc.perform(put("/api/v1/returns/" + second + "/tender")
                        .with(user(cashier.getUsername()).roles("CASHIER"))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"tenderType\":\"CASH\"}"))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/v1/returns/" + first.returnId() + "/complete")
                        .with(user(cashier.getUsername()).roles("CASHIER"))
                        .with(csrf()))
                .andExpect(jsonPath("$.status").value("PENDING_MANAGER"));
        mockMvc.perform(post("/api/v1/returns/" + second + "/complete")
                        .with(user(cashier.getUsername()).roles("CASHIER"))
                        .with(csrf()))
                .andExpect(status().isBadRequest());
        assertEquals(TransactionStatus.READY_FOR_TENDER, transactions.findById(second).orElseThrow().getStatus());

        mockMvc.perform(post("/api/v1/returns/" + first.returnId() + "/manager-decisions")
                        .with(user(manager.getUsername()).roles("MANAGER"))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"decision\":\"DENY\"}"))
                .andExpect(jsonPath("$.status").value("DENIED"));
        assertEquals(ReservationState.RELEASED, reservation(first.returnId()).getState());

        mockMvc.perform(post("/api/v1/returns/" + second + "/complete")
                        .with(user(cashier.getUsername()).roles("CASHIER"))
                        .with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PENDING_MANAGER"));
        assertEquals(ReservationState.RESERVED, reservation(second).getState());
    }

    private long openReturn(Employee cashier, long saleId) throws Exception {
        MvcResult created = mockMvc.perform(post("/api/v1/returns")
                        .with(user(cashier.getUsername()).roles("CASHIER"))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"originalTransactionId\":" + saleId + "}"))
                .andExpect(status().isCreated())
                .andReturn();
        Number returnId = com.jayway.jsonpath.JsonPath.read(created.getResponse().getContentAsString(), "$.returnId");
        return returnId.longValue();
    }

    private com.returna.oraclepossim.model.exposure.ExposureReservation reservation(long returnId) {
        entityManager.flush();
        entityManager.clear();
        return reservations.findByReturnTransactionId(returnId).orElseThrow();
    }

    @TestConfiguration
    static class Script {
        @Bean
        TenderAuthorizationRoute exposureScriptRoute() {
            return new TenderAuthorizationRoute() {
                private final Map<Long, Integer> calls = new ConcurrentHashMap<>();

                @Override
                public String name() {
                    return "exposure-script";
                }

                @Override
                public AuthorizationResult authorize(ReturnAuthorizationContext context) {
                    String sku = context.lines().get(0).sku();
                    if (sku.contains("DENY80")) {
                        return new AuthorizationResult(AuthorizationDecision.DENY, "Denied",
                                new AssessmentPayload("returna-policy-v1", 80, "HIGH", List.of(
                                        new AssessmentPayload.Reason("HIGH_VALUE", 15, "Refund total is at least 200"))));
                    }
                    if (sku.contains("SCORE50")) {
                        return new AuthorizationResult(AuthorizationDecision.MANAGER_REVIEW, "Review",
                                new AssessmentPayload("returna-policy-v1", 50, "MEDIUM", List.of(
                                        new AssessmentPayload.Reason("HIGH_VALUE", 15, "Refund total is at least 200"),
                                        new AssessmentPayload.Reason("SHORT_WINDOW_OPENED", 25, "Opened within 7 days"),
                                        new AssessmentPayload.Reason("HIGH_RISK_CATEGORY", 10, "High risk"))));
                    }
                    if (sku.contains("APPROVE10")) {
                        return new AuthorizationResult(AuthorizationDecision.APPROVE, "Approved",
                                new AssessmentPayload("returna-policy-v1", 10, "LOW", List.of(
                                        new AssessmentPayload.Reason("NO_CUSTOMER", 10, "Sale has no customer"))));
                    }
                    if (sku.contains("FAILONCE")) {
                        int call = calls.merge(context.returnId(), 1, Integer::sum);
                        if (call == 1) {
                            throw new IllegalStateException("authorization unavailable");
                        }
                    }
                    if (sku.contains("REVIEW")) {
                        return new AuthorizationResult(AuthorizationDecision.MANAGER_REVIEW, "Review");
                    }
                    return new AuthorizationResult(AuthorizationDecision.APPROVE, "Approved");
                }
            };
        }
    }
}
