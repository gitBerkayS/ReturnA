package com.returna.oraclepossim.web.decision;

import com.returna.oraclepossim.exception.decision.OperationalDecisionException;
import com.returna.oraclepossim.model.activity.ActivityEventType;
import com.returna.oraclepossim.model.behaviour.BehaviourEvaluation;
import com.returna.oraclepossim.model.catalog.Product;
import com.returna.oraclepossim.model.catalog.ReturnRiskCategory;
import com.returna.oraclepossim.model.decision.RefundDecision;
import com.returna.oraclepossim.model.exposure.ReservationState;
import com.returna.oraclepossim.model.identity.Customer;
import com.returna.oraclepossim.model.identity.Employee;
import com.returna.oraclepossim.model.identity.EmployeeRole;
import com.returna.oraclepossim.model.transaction.RetailTransaction;
import com.returna.oraclepossim.model.transaction.RetailTransactionLine;
import com.returna.oraclepossim.model.transaction.TenderLine;
import com.returna.oraclepossim.model.transaction.TenderType;
import com.returna.oraclepossim.model.transaction.TransactionStatus;
import com.returna.oraclepossim.model.transaction.TransactionType;
import com.returna.oraclepossim.repository.activity.ActivityEventRepository;
import com.returna.oraclepossim.repository.behaviour.BehaviourEvaluationRepository;
import com.returna.oraclepossim.repository.catalog.ProductRepository;
import com.returna.oraclepossim.repository.decision.RefundDecisionRepository;
import com.returna.oraclepossim.repository.exposure.ExposureReservationRepository;
import com.returna.oraclepossim.repository.identity.CustomerRepository;
import com.returna.oraclepossim.repository.identity.EmployeeRepository;
import com.returna.oraclepossim.repository.transaction.RetailTransactionRepository;
import com.returna.oraclepossim.service.behaviour.BehaviourAttemptStatus;
import com.returna.oraclepossim.service.behaviour.BehaviourFactsAssembler;
import com.returna.oraclepossim.service.behaviour.BehaviourIds;
import com.returna.oraclepossim.service.behaviour.BehaviourInput;
import com.returna.oraclepossim.service.behaviour.BehaviourMath;
import com.returna.oraclepossim.service.exposure.ExposureService;
import com.returna.oraclepossim.service.returns.TenderService;
import com.returna.oraclepossim.web.exposure.ReturnHarness;
import jakarta.servlet.ServletException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.hamcrest.Matchers.hasItem;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.reset;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "spring.profiles.active=test",
        "spring.datasource.url=jdbc:h2:mem:refund-decision;DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=30000",
        "spring.jpa.properties.jakarta.persistence.lock.timeout=15000",
        "possim.behaviour.enforcement=enforce",
        "possim.exposure.zone=UTC",
        "possim.tender.authorization-route=local"
})
@AutoConfigureMockMvc
class RefundDecisionEnforcementTest {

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

    @Autowired
    private BehaviourFactsAssembler assembler;

    @Autowired
    private TenderService tenderService;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @MockitoSpyBean
    private BehaviourMath math;

    @MockitoSpyBean
    private ExposureService exposure;

    @MockitoSpyBean
    private RefundDecisionRepository decisionSpy;

    private ReturnHarness harness;

    @BeforeEach
    void setUp() {
        reset(math, exposure, decisionSpy);
        harness = new ReturnHarness(mockMvc, employees, customers, products, transactions);
    }

    @Test
    void aNormalReturnSettlesOnceThroughTheLocalRoute() throws Exception {
        Employee cashier = harness.employee(EmployeeRole.CASHIER);
        long returnId = harness.ready(cashier, harness.customer(), "12.50", "1", sku()).returnId();

        mockMvc.perform(post("/api/v1/returns/" + returnId + "/complete")
                        .with(user(cashier.getUsername()).roles("CASHIER"))
                        .with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("COMPLETED"))
                .andExpect(jsonPath("$.assessment").value(org.hamcrest.Matchers.nullValue()))
                .andExpect(jsonPath("$.enforcement").value(org.hamcrest.Matchers.nullValue()))
                .andExpect(jsonPath("$.decision.outcome").value("APPROVE"))
                .andExpect(jsonPath("$.decision.mode").value("ENFORCE"))
                .andExpect(jsonPath("$.decision.route").value("local"))
                .andExpect(jsonPath("$.decision.behaviourApplied").value(true))
                .andExpect(jsonPath("$.decision.behaviourRecommendation").value("NORMAL"))
                .andExpect(jsonPath("$.decision.governingReason").value("ROUTE_APPROVE"))
                .andExpect(jsonPath("$.decision.transactionScore").value(0))
                .andExpect(jsonPath("$.decision.customerScore").value(0))
                .andExpect(jsonPath("$.decision.employeeScore").value(0))
                .andExpect(jsonPath("$.decision.behaviourPolicyVersion").value("returna-behaviour-v1.1"))
                .andExpect(jsonPath("$.decision.exposurePolicyVersion").value("returna-exposure-v1"))
                .andExpect(jsonPath("$.decision.managerReviewRequired").value(false))
                .andExpect(jsonPath("$.decision.reasonCodes", hasItem("BEHAVIOUR_NORMAL")))
                .andExpect(jsonPath("$.decision.reasonCodes", hasItem("EXPOSURE_WITHIN_LIMIT")));

        assertEquals(1, evaluations.findByReturnTransactionIdOrderByIdAsc(returnId).size());
        assertEquals(ReservationState.SETTLED, reservations.findByReturnTransactionId(returnId).orElseThrow().getState());
    }

    @Test
    void elevatedBehaviourIsRecordedAndDoesNotBlockSettlement() throws Exception {
        Employee cashier = harness.employee(EmployeeRole.CASHIER);
        long returnId = openedReturn(cashier, harness.customer(), "299.99", sku());

        mockMvc.perform(post("/api/v1/returns/" + returnId + "/complete")
                        .with(user(cashier.getUsername()).roles("CASHIER"))
                        .with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("COMPLETED"))
                .andExpect(jsonPath("$.decision.outcome").value("APPROVE"))
                .andExpect(jsonPath("$.decision.behaviourRecommendation").value("ELEVATED"))
                .andExpect(jsonPath("$.decision.transactionScore").value(20))
                .andExpect(jsonPath("$.decision.exposureExceeded").value(false))
                .andExpect(jsonPath("$.enforcement").value(org.hamcrest.Matchers.nullValue()));

        BehaviourEvaluation stored = one(returnId);
        assertEquals(BehaviourIds.ELEVATED, stored.getRecommendation());
        assertEquals(1, stored.getContributions().stream()
                .filter(row -> BehaviourIds.TX_HIGH_VALUE.equals(row.getAnomalyId()))
                .count());
    }

    @Test
    void stopLossHoldsWhenBehaviourIsNormal() throws Exception {
        Employee cashier = harness.employee(EmployeeRole.CASHIER);
        long returnId = harness.ready(cashier, harness.customer(), "1000.01", "1", sku()).returnId();

        mockMvc.perform(post("/api/v1/returns/" + returnId + "/complete")
                        .with(user(cashier.getUsername()).roles("CASHIER"))
                        .with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PENDING_MANAGER"))
                .andExpect(jsonPath("$.decision.outcome").value("MANAGER_REVIEW"))
                .andExpect(jsonPath("$.decision.governingReason").value("STOP_LOSS"))
                .andExpect(jsonPath("$.decision.behaviourRecommendation").value("NORMAL"))
                .andExpect(jsonPath("$.decision.customerScore").value(0))
                .andExpect(jsonPath("$.decision.employeeScore").value(0))
                .andExpect(jsonPath("$.decision.reviewPriority").value("STANDARD"))
                .andExpect(jsonPath("$.decision.reasonCodes", hasItem("STOP_LOSS")))
                .andExpect(jsonPath("$.decision.reasonCodes", hasItem("BEHAVIOUR_NORMAL")))
                .andExpect(jsonPath("$.enforcement.code").value("STOP_LOSS"));

        assertEquals(ReservationState.RESERVED, reservations.findByReturnTransactionId(returnId).orElseThrow().getState());
    }

    @Test
    void managerLevelBehaviourHoldsASmallRefundAndApprovalDoesNotClearIt() throws Exception {
        Employee cashier = harness.employee(EmployeeRole.CASHIER);
        Employee manager = harness.employee(EmployeeRole.MANAGER);
        Customer customer = harness.customer();
        for (int index = 0; index < 3; index++) {
            complete(cashier, harness.ready(cashier, customer, "10.00", "1", sku()).returnId(), "COMPLETED");
        }
        long fourth = harness.ready(cashier, customer, "10.00", "1", sku()).returnId();
        complete(cashier, fourth, "COMPLETED");
        assertEquals("ELEVATED", decisions.findByReturnTransactionId(fourth).orElseThrow().getBehaviourRecommendation());

        long held = harness.ready(cashier, customer, "10.00", "1", sku()).returnId();
        mockMvc.perform(post("/api/v1/returns/" + held + "/complete")
                        .with(user(cashier.getUsername()).roles("CASHIER"))
                        .with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PENDING_MANAGER"))
                .andExpect(jsonPath("$.decision.behaviourRecommendation").value("MANAGER_APPROVAL_RECOMMENDED"))
                .andExpect(jsonPath("$.decision.governingReason").value("BEHAVIOUR_MANAGER_APPROVAL_RECOMMENDED"))
                .andExpect(jsonPath("$.decision.reviewPriority").value("STANDARD"))
                .andExpect(jsonPath("$.decision.exposureExceeded").value(false))
                .andExpect(jsonPath("$.enforcement").value(org.hamcrest.Matchers.nullValue()));
        int scoreBeforeApproval = decisions.findByReturnTransactionId(held).orElseThrow().getCustomerScore();
        assertTrue(scoreBeforeApproval >= 40);

        decide(manager, held, "APPROVE");

        assertEquals(TransactionStatus.COMPLETED, transactions.findById(held).orElseThrow().getStatus());
        assertEquals(ReservationState.SETTLED, reservations.findByReturnTransactionId(held).orElseThrow().getState());
        assertEquals(1, evaluations.findByReturnTransactionIdOrderByIdAsc(held).size());
        assertEquals(scoreBeforeApproval, decisions.findByReturnTransactionId(held).orElseThrow().getCustomerScore());
        assertEquals("MANAGER_APPROVAL_RECOMMENDED",
                decisions.findByReturnTransactionId(held).orElseThrow().getBehaviourRecommendation());

        long next = harness.ready(cashier, customer, "10.00", "1", sku()).returnId();
        complete(cashier, next, "PENDING_MANAGER");
        assertEquals("MANAGER_REVIEW", decisions.findByReturnTransactionId(next).orElseThrow().getOutcome());
        assertTrue(decisions.findByReturnTransactionId(next).orElseThrow().getCustomerScore() >= scoreBeforeApproval);
    }

    @Test
    void aManagerDenialReleasesTheReservationAndKeepsTheBehaviouralEvidence() throws Exception {
        Employee cashier = harness.employee(EmployeeRole.CASHIER);
        Employee manager = harness.employee(EmployeeRole.MANAGER);
        long held = holdTheFifth(cashier, harness.customer());
        long evaluationId = one(held).getId();

        decide(manager, held, "DENY");

        assertEquals(TransactionStatus.DENIED, transactions.findById(held).orElseThrow().getStatus());
        assertEquals(ReservationState.RELEASED, reservations.findByReturnTransactionId(held).orElseThrow().getState());
        assertEquals(evaluationId, one(held).getId());
        assertEquals("MANAGER_APPROVAL_RECOMMENDED",
                decisions.findByReturnTransactionId(held).orElseThrow().getBehaviourRecommendation());
    }

    @Test
    void managerApprovalStillEnforcesQuantity() throws Exception {
        Employee cashier = harness.employee(EmployeeRole.CASHIER);
        Employee manager = harness.employee(EmployeeRole.MANAGER);
        long held = holdTheFifth(cashier, harness.customer());
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            RetailTransaction heldReturn = transactions.findById(held).orElseThrow();
            heldReturn.getLines().get(0).getOriginalSaleLine().setQuantity(BigDecimal.ZERO);
        });

        mockMvc.perform(post("/api/v1/returns/" + held + "/manager-decisions")
                        .with(user(manager.getUsername()).roles("MANAGER"))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"decision\":\"APPROVE\"}"))
                .andExpect(status().isBadRequest());

        assertEquals(TransactionStatus.PENDING_MANAGER, transactions.findById(held).orElseThrow().getStatus());
        assertEquals(ReservationState.RESERVED, reservations.findByReturnTransactionId(held).orElseThrow().getState());
        assertEquals(1, evaluations.findByReturnTransactionIdOrderByIdAsc(held).size());
    }

    @Test
    void highPriorityBehaviourHoldsWithLowExposure() throws Exception {
        Employee cashier = harness.employee(EmployeeRole.CASHIER);
        Customer customer = harness.customer();
        remembered(cashier, customer, 4, true);
        long returnId = harness.ready(cashier, customer, "10.00", "1", sku()).returnId();
        divergentSale(returnId);

        mockMvc.perform(post("/api/v1/returns/" + returnId + "/complete")
                        .with(user(cashier.getUsername()).roles("CASHIER"))
                        .with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PENDING_MANAGER"))
                .andExpect(jsonPath("$.decision.behaviourRecommendation").value("HIGH_PRIORITY_REVIEW"))
                .andExpect(jsonPath("$.decision.reviewPriority").value("HIGH"))
                .andExpect(jsonPath("$.decision.governingReason").value("BEHAVIOUR_HIGH_PRIORITY_REVIEW"))
                .andExpect(jsonPath("$.decision.exposureExceeded").value(false))
                .andExpect(jsonPath("$.enforcement").value(org.hamcrest.Matchers.nullValue()));

        RefundDecision decision = decisions.findByReturnTransactionId(returnId).orElseThrow();
        assertTrue(decision.getCustomerScore() >= 40);
        assertTrue(decision.getEmployeeScore() >= 40);
        assertEquals(ReservationState.RESERVED, reservations.findByReturnTransactionId(returnId).orElseThrow().getState());
    }

    @Test
    void theCandidateIsScoredOnceAndAnotherInFlightReturnIsNotEvidence() throws Exception {
        Employee cashier = harness.employee(EmployeeRole.CASHIER);
        Customer customer = harness.customer();
        long currentId = harness.ready(cashier, customer, "12.50", "1", sku()).returnId();
        long otherId = harness.ready(cashier, customer, "12.50", "1", sku()).returnId();
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            transactions.findById(currentId).orElseThrow().setStatus(TransactionStatus.PENDING_AUTHORIZATION);
            transactions.findById(otherId).orElseThrow().setStatus(TransactionStatus.PENDING_AUTHORIZATION);
        });

        BehaviourInput input = new TransactionTemplate(transactionManager).execute(status -> assembler.assemble(
                transactions.findById(currentId).orElseThrow(), Instant.now(), ZoneOffset.UTC));

        assertEquals(1, input.attempts().stream().filter(attempt -> attempt.returnId() == currentId).count());
        assertEquals(BehaviourAttemptStatus.CANDIDATE, input.attempts().stream()
                .filter(attempt -> attempt.returnId() == currentId).findFirst().orElseThrow().status());
        assertTrue(input.attempts().stream().noneMatch(attempt -> attempt.returnId() == otherId));
    }

    @Test
    void futureHistoryIsOmittedAndDoesNotFailTheDecision() throws Exception {
        Employee cashier = harness.employee(EmployeeRole.CASHIER);
        Customer customer = harness.customer();
        remembered(cashier, customer, 2, false);
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            for (RetailTransaction candidate : transactions.findByCustomerIdAndType(customer.getId(), TransactionType.RETURN)) {
                candidate.setOccurredAt(Instant.now().plus(Duration.ofDays(2)));
            }
        });
        long returnId = harness.ready(cashier, customer, "12.50", "1", sku()).returnId();

        complete(cashier, returnId, "COMPLETED");

        assertEquals(0, decisions.findByReturnTransactionId(returnId).orElseThrow().getCustomerScore());
        assertEquals("APPROVE", decisions.findByReturnTransactionId(returnId).orElseThrow().getOutcome());
    }

    @Test
    void concurrentSplitReturnsCannotBothSettleOnTheSameHistory() throws Exception {
        Employee cashier = harness.employee(EmployeeRole.CASHIER);
        Customer customer = harness.customer();
        long left = splitReturn(cashier, customer, sku());
        long right = splitReturn(cashier, customer, sku());

        List<String> results = race(cashier, left, cashier, right);

        assertTrue(results.contains("COMPLETED"), results.toString());
        assertTrue(results.contains("PENDING_MANAGER"), results.toString());
        long held = "PENDING_MANAGER".equals(results.get(0)) ? left : right;
        assertEquals("MANAGER_APPROVAL_RECOMMENDED",
                decisions.findByReturnTransactionId(held).orElseThrow().getBehaviourRecommendation());
        assertTrue(one(held).getContributions().stream()
                .anyMatch(row -> BehaviourIds.SPLIT_SEQUENCE.equals(row.getAnomalyId())));
    }

    @Test
    void concurrentEmployeeReturnsCannotBothPassTheSameTenderHistory() throws Exception {
        Employee cashier = harness.employee(EmployeeRole.CASHIER);
        long prior = harness.ready(cashier, harness.customer(), "10.00", "1", sku()).returnId();
        divergentSale(prior);
        complete(cashier, prior, "COMPLETED");
        long left = harness.ready(cashier, harness.customer(), "10.00", "1", sku()).returnId();
        long right = harness.ready(cashier, harness.customer(), "10.00", "1", sku()).returnId();
        divergentSale(left);
        divergentSale(right);

        List<String> results = race(cashier, left, cashier, right);

        assertTrue(results.contains("COMPLETED"), results.toString());
        assertTrue(results.contains("PENDING_MANAGER"), results.toString());
    }

    @Test
    void aBehaviourFailureKeepsTheReservationAndARetryCanSettle() throws Exception {
        doThrow(new IllegalStateException("behaviour down")).when(math).evaluate(any());
        Employee cashier = harness.employee(EmployeeRole.CASHIER);
        long returnId = harness.ready(cashier, harness.customer(), "12.50", "1", sku()).returnId();

        mockMvc.perform(post("/api/v1/returns/" + returnId + "/complete")
                        .with(user(cashier.getUsername()).roles("CASHIER"))
                        .with(csrf()))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.code").value("BEHAVIOUR_EVALUATION_FAILED"))
                .andExpect(jsonPath("$.message").value("Behavioural evaluation is unavailable"))
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.not(
                        org.hamcrest.Matchers.containsString("behaviour down"))));

        assertEquals(TransactionStatus.PENDING_AUTHORIZATION, transactions.findById(returnId).orElseThrow().getStatus());
        assertEquals(ReservationState.RESERVED, reservations.findByReturnTransactionId(returnId).orElseThrow().getState());
        assertTrue(evaluations.findByReturnTransactionIdOrderByIdAsc(returnId).isEmpty());
        assertTrue(decisions.findByReturnTransactionId(returnId).isEmpty());
        assertTrue(failedEvidence(returnId).contains("BEHAVIOUR_EVALUATION_FAILED"));

        reset(math);
        complete(cashier, returnId, "COMPLETED");
        assertEquals(1, evaluations.findByReturnTransactionIdOrderByIdAsc(returnId).size());
        assertEquals("APPROVE", decisions.findByReturnTransactionId(returnId).orElseThrow().getOutcome());
    }

    @Test
    void aFinancialFailureDoesNotSettleOrAddBehaviourPoints() throws Exception {
        doThrow(new IllegalStateException("exposure down")).when(exposure).project(any());
        Employee cashier = harness.employee(EmployeeRole.CASHIER);
        long returnId = harness.ready(cashier, harness.customer(), "12.50", "1", sku()).returnId();

        mockMvc.perform(post("/api/v1/returns/" + returnId + "/complete")
                        .with(user(cashier.getUsername()).roles("CASHIER"))
                        .with(csrf()))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.code").value("FINANCIAL_EVALUATION_FAILED"))
                .andExpect(jsonPath("$.message").value("Financial evaluation is unavailable"))
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.not(
                        org.hamcrest.Matchers.containsString("exposure down"))));

        assertEquals(TransactionStatus.PENDING_AUTHORIZATION, transactions.findById(returnId).orElseThrow().getStatus());
        assertEquals(ReservationState.RESERVED, reservations.findByReturnTransactionId(returnId).orElseThrow().getState());
        assertTrue(evaluations.findByReturnTransactionIdOrderByIdAsc(returnId).isEmpty());
        assertTrue(decisions.findByReturnTransactionId(returnId).isEmpty());
        assertTrue(failedEvidence(returnId).contains("FINANCIAL_EVALUATION_FAILED"));
        assertFalse(failedEvidence(returnId).contains("FREQUENT_RETURN"));
    }

    @Test
    void aDecisionPersistenceFailureRollsTheSettlementBack() throws Exception {
        doThrow(new IllegalStateException("store failed")).when(decisionSpy).saveAndFlush(any());
        Employee cashier = harness.employee(EmployeeRole.CASHIER);
        long returnId = harness.ready(cashier, harness.customer(), "12.50", "1", sku()).returnId();

        mockMvc.perform(post("/api/v1/returns/" + returnId + "/complete")
                        .with(user(cashier.getUsername()).roles("CASHIER"))
                        .with(csrf()))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.code").value("DECISION_PERSISTENCE_FAILED"))
                .andExpect(jsonPath("$.message").value("The refund decision could not be stored"))
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.not(
                        org.hamcrest.Matchers.containsString("store failed"))));

        assertEquals(TransactionStatus.PENDING_AUTHORIZATION, transactions.findById(returnId).orElseThrow().getStatus());
        assertEquals(ReservationState.RESERVED, reservations.findByReturnTransactionId(returnId).orElseThrow().getState());
        assertTrue(evaluations.findByReturnTransactionIdOrderByIdAsc(returnId).isEmpty());
        assertTrue(decisions.findByReturnTransactionId(returnId).isEmpty());
        assertTrue(failedEvidence(returnId).contains("DECISION_PERSISTENCE_FAILED"));
    }

    private long holdTheFifth(Employee cashier, Customer customer) throws Exception {
        for (int index = 0; index < 4; index++) {
            complete(cashier, harness.ready(cashier, customer, "10.00", "1", sku()).returnId(), "COMPLETED");
        }
        long held = harness.ready(cashier, customer, "10.00", "1", sku()).returnId();
        complete(cashier, held, "PENDING_MANAGER");
        return held;
    }

    private void complete(Employee cashier, long returnId, String status) throws Exception {
        mockMvc.perform(post("/api/v1/returns/" + returnId + "/complete")
                        .with(user(cashier.getUsername()).roles("CASHIER"))
                        .with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value(status));
    }

    private void decide(Employee manager, long returnId, String decision) throws Exception {
        mockMvc.perform(post("/api/v1/returns/" + returnId + "/manager-decisions")
                        .with(user(manager.getUsername()).roles("MANAGER"))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"decision\":\"" + decision + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("APPROVE".equals(decision) ? "COMPLETED" : "DENIED"));
    }

    private long openedReturn(Employee cashier, Customer customer, String price, String sku) throws Exception {
        Product product = products.save(new Product(sku, sku, new BigDecimal(price)));
        product.setReturnRiskCategory(ReturnRiskCategory.HIGH);
        products.save(product);
        RetailTransaction sale = sale(cashier, customer, product, new BigDecimal(price));
        sale.setOccurredAt(Instant.now().minus(Duration.ofDays(1)));
        transactions.saveAndFlush(sale);
        return tendered(cashier, sale, "OPENED", "CHANGED_MIND");
    }

    private long splitReturn(Employee cashier, Customer customer, String sku) throws Exception {
        Product risky = products.save(new Product(sku + "-a", sku, new BigDecimal("50.00")));
        risky.setReturnRiskCategory(ReturnRiskCategory.HIGH);
        products.save(risky);
        Product other = products.save(new Product(sku + "-b", sku, new BigDecimal("50.00")));
        RetailTransaction sale = new RetailTransaction(
                TransactionType.SALE, TransactionStatus.COMPLETED, "001", "02",
                LocalDate.of(2026, 10, 27), cashier);
        sale.setReceiptNumber("rcpt-" + UUID.randomUUID());
        sale.setCustomer(customer);
        sale.setOccurredAt(Instant.now().minus(Duration.ofDays(1)));
        RetailTransactionLine first = new RetailTransactionLine(risky, BigDecimal.ONE, new BigDecimal("50.00"));
        RetailTransactionLine second = new RetailTransactionLine(other, BigDecimal.ONE, new BigDecimal("50.00"));
        sale.addLine(first);
        sale.addLine(second);
        transactions.saveAndFlush(sale);
        long returnId = open(cashier, sale.getId());
        addItem(cashier, returnId, first.getId(), "OPENED", "CHANGED_MIND");
        addItem(cashier, returnId, second.getId(), "DAMAGED", "WRONG_ITEM");
        selectCash(cashier, returnId);
        return returnId;
    }

    private void remembered(Employee cashier, Customer customer, int count, boolean divergent) {
        for (int index = 0; index < count; index++) {
            Product product = products.save(new Product("hist-" + UUID.randomUUID(), "history", new BigDecimal("10.00")));
            RetailTransaction sale = sale(cashier, customer, product, new BigDecimal("10.00"));
            sale.setOccurredAt(Instant.now().minus(Duration.ofDays(2)));
            if (divergent) {
                sale.addTenderLine(new TenderLine(TenderType.ORIGINAL_CARD, new BigDecimal("10.00")));
            }
            transactions.saveAndFlush(sale);
            RetailTransaction prior = new RetailTransaction(
                    TransactionType.RETURN, TransactionStatus.COMPLETED, "001", "02",
                    LocalDate.of(2026, 10, 27), cashier);
            prior.setCustomer(customer);
            prior.setOriginalTransaction(sale);
            prior.setOccurredAt(Instant.now().minus(Duration.ofHours(count - index + 1L)));
            RetailTransactionLine line = new RetailTransactionLine(product, BigDecimal.ONE, new BigDecimal("10.00"));
            line.setOriginalSaleLine(sale.getLines().get(0));
            line.setReason("CHANGED_MIND");
            line.setCondition("NEW");
            prior.addLine(line);
            prior.addTenderLine(new TenderLine(TenderType.CASH, new BigDecimal("10.00")));
            transactions.saveAndFlush(prior);
        }
    }

    private void divergentSale(long returnId) {
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            RetailTransaction returnTx = transactions.findById(returnId).orElseThrow();
            RetailTransaction sale = returnTx.getOriginalTransaction();
            if (sale.getTenderLines().isEmpty()) {
                sale.addTenderLine(new TenderLine(TenderType.ORIGINAL_CARD, new BigDecimal("10.00")));
            }
        });
    }

    private RetailTransaction sale(Employee cashier, Customer customer, Product product, BigDecimal price) {
        RetailTransaction sale = new RetailTransaction(
                TransactionType.SALE, TransactionStatus.COMPLETED, "001", "02",
                LocalDate.of(2026, 10, 27), cashier);
        sale.setReceiptNumber("rcpt-" + UUID.randomUUID());
        sale.setCustomer(customer);
        sale.addLine(new RetailTransactionLine(product, BigDecimal.ONE, price));
        return sale;
    }

    private long tendered(Employee cashier, RetailTransaction sale, String condition, String reason) throws Exception {
        long returnId = open(cashier, sale.getId());
        addItem(cashier, returnId, sale.getLines().get(0).getId(), condition, reason);
        selectCash(cashier, returnId);
        return returnId;
    }

    private long open(Employee cashier, long saleId) throws Exception {
        String body = mockMvc.perform(post("/api/v1/returns")
                        .with(user(cashier.getUsername()).roles("CASHIER"))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"originalTransactionId\":" + saleId + "}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return ((Number) com.jayway.jsonpath.JsonPath.read(body, "$.returnId")).longValue();
    }

    private void addItem(Employee cashier, long returnId, long saleLineId, String condition, String reason) throws Exception {
        mockMvc.perform(post("/api/v1/returns/" + returnId + "/items")
                        .with(user(cashier.getUsername()).roles("CASHIER"))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"originalSaleLineId":%d,"quantity":1,"reasonCode":"%s","condition":"%s"}
                                """.formatted(saleLineId, reason, condition)))
                .andExpect(status().isCreated());
    }

    private void selectCash(Employee cashier, long returnId) throws Exception {
        mockMvc.perform(put("/api/v1/returns/" + returnId + "/tender")
                        .with(user(cashier.getUsername()).roles("CASHIER"))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"tenderType\":\"CASH\"}"))
                .andExpect(status().isOk());
    }

    private BehaviourEvaluation one(long returnId) {
        List<BehaviourEvaluation> rows = evaluations.findByReturnTransactionIdOrderByIdAsc(returnId);
        assertEquals(1, rows.size());
        return rows.get(0);
    }

    private String failedEvidence(long returnId) {
        return activityEvents.findFirstByReturnTransactionIdAndTypeOrderByIdDesc(
                        returnId, ActivityEventType.AUTHORIZATION_FAILED)
                .orElseThrow()
                .getEvidence();
    }

    private List<String> race(Employee leftCashier, long left, Employee rightCashier, long right) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch start = new CountDownLatch(1);
        try {
            Future<String> first = pool.submit(() -> finish(leftCashier, left, start));
            Future<String> second = pool.submit(() -> finish(rightCashier, right, start));
            start.countDown();
            List<String> results = new ArrayList<>();
            results.add(first.get(30, TimeUnit.SECONDS));
            results.add(second.get(30, TimeUnit.SECONDS));
            return results;
        } finally {
            pool.shutdownNow();
        }
    }

    private String finish(Employee cashier, long returnId, CountDownLatch start) {
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(new UsernamePasswordAuthenticationToken(
                cashier.getUsername(), "hash", List.of(new SimpleGrantedAuthority("ROLE_CASHIER"))));
        SecurityContextHolder.setContext(context);
        try {
            start.await();
            return tenderService.complete(returnId).status().name();
        } catch (RuntimeException ex) {
            return ex.getClass().getSimpleName();
        } catch (Exception ex) {
            return ex.getClass().getSimpleName();
        } finally {
            SecurityContextHolder.clearContext();
        }
    }

    private static String sku() {
        return "decision-" + UUID.randomUUID();
    }
}
