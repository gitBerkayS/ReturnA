package com.returna.oraclepossim.web.behaviour;

import com.returna.oraclepossim.model.activity.ActivityEvent;
import com.returna.oraclepossim.model.activity.ActivityEventType;
import com.returna.oraclepossim.model.behaviour.BehaviourContribution;
import com.returna.oraclepossim.model.behaviour.BehaviourEvaluation;
import com.returna.oraclepossim.model.catalog.ReturnRiskCategory;
import com.returna.oraclepossim.model.exposure.ReservationState;
import com.returna.oraclepossim.model.identity.Customer;
import com.returna.oraclepossim.model.identity.Employee;
import com.returna.oraclepossim.model.identity.EmployeeRole;
import com.returna.oraclepossim.exception.returns.ReturnCompletionException;
import com.returna.oraclepossim.model.transaction.TransactionStatus;
import com.returna.oraclepossim.repository.activity.ActivityEventRepository;
import com.returna.oraclepossim.repository.behaviour.BehaviourEvaluationRepository;
import com.returna.oraclepossim.repository.catalog.ProductRepository;
import com.returna.oraclepossim.repository.exposure.ExposureReservationRepository;
import com.returna.oraclepossim.repository.identity.CustomerRepository;
import com.returna.oraclepossim.repository.identity.EmployeeRepository;
import com.returna.oraclepossim.repository.transaction.RetailTransactionRepository;
import com.returna.oraclepossim.service.behaviour.BehaviourFactsAssembler;
import com.returna.oraclepossim.service.behaviour.BehaviourIds;
import com.returna.oraclepossim.service.behaviour.BehaviourInput;
import com.returna.oraclepossim.service.behaviour.BehaviourPolicy;
import com.returna.oraclepossim.service.behaviour.BehaviourShadowService;
import com.returna.oraclepossim.service.exposure.FinancialLockOrder;
import com.returna.oraclepossim.service.returns.TenderService;
import com.returna.oraclepossim.web.exposure.ExposureTestClock;
import com.returna.oraclepossim.web.exposure.MutableClock;
import com.returna.oraclepossim.web.exposure.ReturnHarness;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "spring.profiles.active=test",
        "spring.datasource.url=jdbc:h2:mem:behaviour-hard;DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=30000"
})
@AutoConfigureMockMvc
@Import(ExposureTestClock.class)
@TestPropertySource(properties = "possim.exposure.zone=UTC")
class BehaviourHardeningTest {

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
    private ActivityEventRepository activityEvents;

    @Autowired
    private ExposureReservationRepository reservations;

    @Autowired
    private BehaviourFactsAssembler assembler;

    @Autowired
    private BehaviourShadowService shadow;

    @Autowired
    private BehaviourPolicy policy;

    @Autowired
    private FinancialLockOrder locks;

    @Autowired
    private TenderService tenderService;

    @Autowired
    private java.time.Clock clock;

    @Autowired
    private PlatformTransactionManager transactionManager;

    private ReturnHarness harness;
    private MutableClock time;
    private TransactionTemplate tx;

    @BeforeEach
    void setUp() {
        harness = new ReturnHarness(mockMvc, employees, customers, products, transactions);
        time = (MutableClock) clock;
        time.set(ExposureTestClock.START);
        tx = new TransactionTemplate(transactionManager);
    }

    @Test
    void managerApprovalDoesNotMoveTheActivityIntoTheCurrentWindow() throws Exception {
        Employee cashier = harness.employee(EmployeeRole.CASHIER);
        Employee manager = harness.employee(EmployeeRole.MANAGER);
        Customer customer = harness.customer();
        long held = harness.ready(cashier, customer, "1000.01", "1", sku()).returnId();
        complete(cashier, held).andExpect(jsonPath("$.status").value("PENDING_MANAGER"));
        var authorization = decided(held, ActivityEventType.AUTHORIZATION_DECIDED);
        BehaviourEvaluation atTheHold = one(held);

        time.set(ExposureTestClock.START.plus(100, ChronoUnit.DAYS));
        decide(manager, held, "APPROVE");
        time.set(ExposureTestClock.START.plus(100, ChronoUnit.DAYS).plus(25, ChronoUnit.HOURS));
        long first = harness.ready(cashier, customer, "12.50", "1", sku()).returnId();
        long second = harness.ready(cashier, customer, "12.50", "1", sku()).returnId();
        complete(cashier, first).andExpect(jsonPath("$.status").value("COMPLETED"));
        complete(cashier, second).andExpect(jsonPath("$.status").value("COMPLETED"));

        var settledAt = transactions.findById(held).orElseThrow().getSettledAt();
        assertTrue(settledAt.isAfter(authorization.getOccurredAt()));
        BehaviourInput input = assemble(second);
        BehaviourInput.Attempt prior = input.attempts().stream()
                .filter(attempt -> attempt.returnId() == held)
                .findFirst()
                .orElseThrow();
        assertEquals(authorization.getOccurredAt(), prior.decisionAt());
        assertEquals(0, one(second).getCustomerScore());
        assertEquals(atTheHold.getTransactionScore(), one(held).getTransactionScore());
        assertEquals(atTheHold.getRecommendation(), one(held).getRecommendation());
        assertEquals(1, evaluations.findByReturnTransactionIdOrderByIdAsc(held).size());
        assertEquals(ReservationState.SETTLED, reservations.findByReturnTransactionId(held).orElseThrow().getState());
    }

    @Test
    void managerDenialUsesTheDecisionTimeAndLeavesTheEarlierEvaluationUntouched() throws Exception {
        Employee cashier = harness.employee(EmployeeRole.CASHIER);
        Employee manager = harness.employee(EmployeeRole.MANAGER);
        Customer customer = harness.customer();
        long held = harness.ready(cashier, customer, "1000.01", "1", sku()).returnId();
        complete(cashier, held).andExpect(jsonPath("$.status").value("PENDING_MANAGER"));
        BehaviourEvaluation atTheHold = one(held);
        var authorization = decided(held, ActivityEventType.AUTHORIZATION_DECIDED);

        time.set(ExposureTestClock.START.plus(10, ChronoUnit.DAYS));
        decide(manager, held, "DENY");
        var denial = decided(held, ActivityEventType.MANAGER_DECIDED);
        long retry = harness.ready(cashier, customer, "20.00", "1", sku()).returnId();
        complete(cashier, retry)
                .andExpect(jsonPath("$.status").value("COMPLETED"))
                .andExpect(jsonPath("$.assessment").value(org.hamcrest.Matchers.nullValue()));

        BehaviourInput input = assemble(retry);
        BehaviourInput.Attempt prior = input.attempts().stream()
                .filter(attempt -> attempt.returnId() == held)
                .findFirst()
                .orElseThrow();
        assertEquals(denial.getOccurredAt(), prior.decisionAt());
        assertTrue(prior.decisionAt().isAfter(authorization.getOccurredAt()));
        BehaviourEvaluation stored = one(retry);
        assertEquals(12, stored.getCustomerScore());
        assertEquals(BehaviourIds.NORMAL, stored.getRecommendation());
        assertTrue(stored.getContributions().stream()
                .anyMatch(row -> BehaviourIds.DENIED_RETRY.equals(row.getAnomalyId())));
        assertTrue(stored.getContributions().stream()
                .noneMatch(row -> BehaviourIds.FREQUENT_RETURN.equals(row.getAnomalyId())));
        assertEquals(atTheHold.getRecommendation(), one(held).getRecommendation());
        assertEquals(TransactionStatus.DENIED, transactions.findById(held).orElseThrow().getStatus());
        assertEquals(ReservationState.RELEASED, reservations.findByReturnTransactionId(held).orElseThrow().getState());
    }

    @Test
    void aDelayedEvaluationKeepsTheAuthorizationInstant() throws Exception {
        Employee cashier = harness.employee(EmployeeRole.CASHIER);
        long returnId = harness.ready(cashier, harness.customer(), "40.00", "1", sku()).returnId();
        complete(cashier, returnId).andExpect(jsonPath("$.status").value("COMPLETED"));
        var authorization = decided(returnId, ActivityEventType.AUTHORIZATION_DECIDED);
        BehaviourEvaluation first = one(returnId);

        time.set(ExposureTestClock.START.plus(3, ChronoUnit.DAYS));
        shadow.record(returnId);
        List<BehaviourEvaluation> rows = evaluations.findByReturnTransactionIdOrderByIdAsc(returnId);
        assertEquals(2, rows.size());
        assertEquals(first.getTransactionScore(), rows.get(1).getTransactionScore());
        assertEquals(first.getCustomerScore(), rows.get(1).getCustomerScore());
        assertEquals(authorization.getOccurredAt(), assemble(returnId).attempts().stream()
                .filter(attempt -> attempt.returnId() == returnId)
                .findFirst()
                .orElseThrow()
                .decisionAt());
        explains(first);
        explains(rows.get(1));
    }

    @Test
    void storedEvaluationSurvivesLaterCatalogAndPolicyChanges() throws Exception {
        Employee cashier = harness.employee(EmployeeRole.CASHIER);
        String code = sku();
        var ready = harness.ready(cashier, harness.customer(), "299.99", "1", code);
        var product = products.findBySku(code).orElseThrow();
        product.setReturnRiskCategory(ReturnRiskCategory.HIGH);
        products.save(product);
        long returnId = ready.returnId();
        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .patch("/api/v1/returns/" + returnId + "/items/" + saleItem(cashier, returnId))
                        .with(user(cashier.getUsername()).roles("CASHIER"))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"condition\":\"OPENED\"}"))
                .andExpect(status().isOk());
        complete(cashier, returnId).andExpect(jsonPath("$.status").value("COMPLETED"));
        BehaviourEvaluation stored = one(returnId);
        assertEquals(20, stored.getTransactionScore());
        assertEquals(BehaviourIds.ELEVATED, stored.getRecommendation());
        explains(stored);

        product.setReturnRiskCategory(ReturnRiskCategory.NORMAL);
        products.save(product);
        String version = policy.getPolicyVersion();
        int elevated = policy.getElevatedAt();
        try {
            policy.setPolicyVersion("returna-behaviour-mutated");
            policy.setElevatedAt(1);
            shadow.record(returnId);
        } finally {
            policy.setPolicyVersion(version);
            policy.setElevatedAt(elevated);
        }

        List<BehaviourEvaluation> rows = evaluations.findByReturnTransactionIdOrderByIdAsc(returnId);
        assertEquals(2, rows.size());
        assertEquals(BehaviourPolicy.DEFAULT_VERSION, rows.get(0).getPolicyVersion());
        assertEquals(20, rows.get(0).getTransactionScore());
        assertEquals(BehaviourIds.ELEVATED, rows.get(0).getRecommendation());
        assertEquals(20, rows.get(0).getElevatedAt());
        explains(rows.get(0));
        assertEquals("returna-behaviour-mutated", rows.get(1).getPolicyVersion());
        assertEquals(16, rows.get(1).getTransactionScore());
    }

    @Test
    void concurrentReturnsOnDifferentSalesStaySettledAndALaterReadSeesBoth() throws Exception {
        Employee cashier = harness.employee(EmployeeRole.CASHIER);
        Customer customer = harness.customer();
        long left = harness.ready(cashier, customer, "15.00", "1", sku()).returnId();
        long right = harness.ready(cashier, customer, "16.00", "1", sku()).returnId();
        List<String> results = finishTogether(cashier, left, right);
        assertEquals(List.of("COMPLETED", "COMPLETED"), results.stream().sorted().toList());
        assertEquals(TransactionStatus.COMPLETED, transactions.findById(left).orElseThrow().getStatus());
        assertEquals(TransactionStatus.COMPLETED, transactions.findById(right).orElseThrow().getStatus());
        assertEquals(ReservationState.SETTLED, reservations.findByReturnTransactionId(left).orElseThrow().getState());
        assertEquals(ReservationState.SETTLED, reservations.findByReturnTransactionId(right).orElseThrow().getState());
        BehaviourInput input = assemble(right);
        assertTrue(input.attempts().stream().anyMatch(attempt -> attempt.returnId() == left));
        assertTrue(input.attempts().stream().anyMatch(attempt -> attempt.returnId() == right));
        assertEquals(1, evaluations.findByReturnTransactionIdOrderByIdAsc(left).size());
        assertEquals(1, evaluations.findByReturnTransactionIdOrderByIdAsc(right).size());
    }

    @Test
    void concurrentReturnsForOneEmployeeAndDifferentCustomersBothSettle() throws Exception {
        Employee cashier = harness.employee(EmployeeRole.CASHIER);
        long left = harness.ready(cashier, harness.customer(), "18.00", "1", sku()).returnId();
        long right = harness.ready(cashier, harness.customer(), "19.00", "1", sku()).returnId();
        List<String> results = finishTogether(cashier, left, right);
        assertEquals(List.of("COMPLETED", "COMPLETED"), results.stream().sorted().toList());
        assertEquals(ReservationState.SETTLED, reservations.findByReturnTransactionId(left).orElseThrow().getState());
        assertEquals(ReservationState.SETTLED, reservations.findByReturnTransactionId(right).orElseThrow().getState());
        assertEquals(BehaviourIds.NORMAL, one(left).getRecommendation());
        assertEquals(BehaviourIds.NORMAL, one(right).getRecommendation());
    }

    @Test
    void shadowEvaluationWaitsOnTheSharedCustomerLock() throws Exception {
        Employee cashier = harness.employee(EmployeeRole.CASHIER);
        Customer customer = harness.customer();
        long first = harness.ready(cashier, customer, "11.00", "1", sku()).returnId();
        long second = harness.ready(cashier, customer, "12.00", "1", sku()).returnId();
        complete(cashier, first).andExpect(jsonPath("$.status").value("COMPLETED"));
        complete(cashier, second).andExpect(jsonPath("$.status").value("COMPLETED"));
        assertEquals(1, evaluations.findByReturnTransactionIdOrderByIdAsc(second).size());

        CountDownLatch locked = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        AtomicReference<Exception> holderFailure = new AtomicReference<>();
        Thread holder = new Thread(() -> {
            try {
                tx.executeWithoutResult(status -> {
                    locks.lockReturn(first);
                    locked.countDown();
                    try {
                        if (!release.await(20, TimeUnit.SECONDS)) {
                            throw new IllegalStateException("customer lock was not released");
                        }
                    } catch (InterruptedException ex) {
                        Thread.currentThread().interrupt();
                        throw new IllegalStateException("customer lock wait was interrupted", ex);
                    }
                });
            } catch (Exception ex) {
                holderFailure.set(ex);
                locked.countDown();
            }
        });
        holder.start();
        assertTrue(locked.await(20, TimeUnit.SECONDS));
        assertNull(holderFailure.get());
        ExecutorService pool = Executors.newSingleThreadExecutor();
        try {
            Future<?> evaluation = pool.submit(() -> shadow.record(second));
            assertThrows(TimeoutException.class, () -> evaluation.get(750, TimeUnit.MILLISECONDS));
            release.countDown();
            evaluation.get(20, TimeUnit.SECONDS);
        } finally {
            release.countDown();
            pool.shutdownNow();
            holder.join(5000);
        }
        assertNull(holderFailure.get());
        assertEquals(2, evaluations.findByReturnTransactionIdOrderByIdAsc(second).size());
        assertEquals(TransactionStatus.COMPLETED, transactions.findById(first).orElseThrow().getStatus());
        assertEquals(TransactionStatus.COMPLETED, transactions.findById(second).orElseThrow().getStatus());
    }

    private BehaviourInput assemble(long returnId) {
        return tx.execute(status -> assembler.assemble(
                transactions.findById(returnId).orElseThrow(), time.instant(), ZoneOffset.UTC));
    }

    private ActivityEvent decided(long returnId, ActivityEventType type) {
        return activityEvents.findFirstByReturnTransactionIdAndTypeOrderByIdDesc(returnId, type).orElseThrow();
    }

    private void explains(BehaviourEvaluation stored) {
        assertEquals(stored.getTransactionScore(), included(stored, BehaviourIds.SCOPE_TRANSACTION));
        if (stored.getCustomerScore() == null) {
            assertEquals(0, included(stored, BehaviourIds.SCOPE_CUSTOMER));
        } else {
            assertEquals(stored.getCustomerScore().intValue(), included(stored, BehaviourIds.SCOPE_CUSTOMER));
        }
        assertEquals(stored.getEmployeeScore(), included(stored, BehaviourIds.SCOPE_EMPLOYEE));
    }

    private static int included(BehaviourEvaluation stored, String scope) {
        return stored.getContributions().stream()
                .filter(row -> scope.equals(row.getScope()))
                .mapToInt(BehaviourContribution::getIncludedPoints)
                .sum();
    }

    private BehaviourEvaluation one(long returnId) {
        List<BehaviourEvaluation> rows = evaluations.findByReturnTransactionIdOrderByIdAsc(returnId);
        assertEquals(1, rows.size());
        return rows.get(0);
    }

    private org.springframework.test.web.servlet.ResultActions complete(Employee cashier, long returnId) throws Exception {
        return mockMvc.perform(post("/api/v1/returns/" + returnId + "/complete")
                .with(user(cashier.getUsername()).roles("CASHIER"))
                .with(csrf()));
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

    private long saleItem(Employee cashier, long returnId) throws Exception {
        Number itemId = com.jayway.jsonpath.JsonPath.read(mockMvc.perform(
                        org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/v1/returns/" + returnId + "/items")
                                .with(user(cashier.getUsername()).roles("CASHIER")))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(), "$[0].returnItemId");
        return itemId.longValue();
    }

    private List<String> finishTogether(Employee cashier, long left, long right) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch start = new CountDownLatch(1);
        try {
            Future<String> first = pool.submit(() -> finish(cashier, left, start));
            Future<String> second = pool.submit(() -> finish(cashier, right, start));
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
        } catch (ReturnCompletionException | OptimisticLockingFailureException ex) {
            return "CONFLICT";
        } catch (Exception ex) {
            return ex.getClass().getSimpleName();
        } finally {
            SecurityContextHolder.clearContext();
        }
    }

    private static String sku() {
        return "sku-" + UUID.randomUUID();
    }
}
