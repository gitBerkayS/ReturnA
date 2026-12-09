package com.returna.oraclepossim.web.behaviour;

import com.returna.oraclepossim.model.behaviour.BehaviourContribution;
import com.returna.oraclepossim.model.behaviour.BehaviourEvaluation;
import com.returna.oraclepossim.model.catalog.ReturnRiskCategory;
import com.returna.oraclepossim.model.identity.Customer;
import com.returna.oraclepossim.model.identity.Employee;
import com.returna.oraclepossim.model.identity.EmployeeRole;
import com.returna.oraclepossim.model.transaction.RetailTransaction;
import com.returna.oraclepossim.model.transaction.TenderLine;
import com.returna.oraclepossim.model.transaction.TenderType;
import com.returna.oraclepossim.model.transaction.TransactionStatus;
import com.returna.oraclepossim.repository.behaviour.BehaviourEvaluationRepository;
import com.returna.oraclepossim.repository.catalog.ProductRepository;
import com.returna.oraclepossim.repository.identity.CustomerRepository;
import com.returna.oraclepossim.repository.identity.EmployeeRepository;
import com.returna.oraclepossim.repository.transaction.RetailTransactionRepository;
import com.returna.oraclepossim.service.behaviour.BehaviourFactsAssembler;
import com.returna.oraclepossim.service.behaviour.BehaviourIds;
import com.returna.oraclepossim.service.behaviour.BehaviourMath;
import com.returna.oraclepossim.service.behaviour.BehaviourPolicy;
import com.returna.oraclepossim.service.behaviour.BehaviourResult;
import com.returna.oraclepossim.service.behaviour.BehaviourShadowService;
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
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "spring.profiles.active=test",
        "spring.datasource.url=jdbc:h2:mem:behaviour;DB_CLOSE_DELAY=-1;DB_CLOSE_ON_EXIT=FALSE"
})
@AutoConfigureMockMvc
@Import(ExposureTestClock.class)
@TestPropertySource(properties = "possim.exposure.zone=UTC")
class BehaviourShadowTest {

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
    private BehaviourFactsAssembler assembler;

    @Autowired
    private BehaviourMath math;

    @Autowired
    private BehaviourShadowService shadow;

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
    void oneSuspiciousRefundSettlesAndTheShadowRecommendationIsElevated() throws Exception {
        Employee cashier = harness.employee(EmployeeRole.CASHIER);
        Customer customer = harness.customer();
        String sku = sku();
        ReturnHarness.ReadyReturn ready = harness.ready(cashier, customer, "299.99", "1", sku);
        var product = products.findBySku(sku).orElseThrow();
        product.setReturnRiskCategory(ReturnRiskCategory.HIGH);
        products.save(product);
        Number itemId = com.jayway.jsonpath.JsonPath.read(mockMvc.perform(get("/api/v1/returns/" + ready.returnId() + "/items")
                        .with(user(cashier.getUsername()).roles("CASHIER")))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(), "$[0].returnItemId");
        mockMvc.perform(patch("/api/v1/returns/" + ready.returnId() + "/items/" + itemId.longValue())
                        .with(user(cashier.getUsername()).roles("CASHIER"))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"condition\":\"OPENED\"}"))
                .andExpect(status().isOk());

        complete(cashier, ready.returnId())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("COMPLETED"))
                .andExpect(jsonPath("$.assessment").value(org.hamcrest.Matchers.nullValue()))
                .andExpect(jsonPath("$.enforcement").value(org.hamcrest.Matchers.nullValue()))
                .andExpect(jsonPath("$.behavioural").doesNotExist());

        BehaviourEvaluation stored = one(ready.returnId());
        assertEquals(BehaviourPolicy.DEFAULT_VERSION, stored.getPolicyVersion());
        assertEquals(20, stored.getTransactionScore());
        assertEquals(0, stored.getCustomerScore());
        assertEquals(0, stored.getEmployeeScore());
        assertEquals(BehaviourIds.ELEVATED, stored.getRecommendation());
        assertEquals(BehaviourIds.NORMAL, stored.getCustomerRecommendation());
        assertEquals(BehaviourIds.NORMAL, stored.getEmployeeRecommendation());
        assertEquals(20, stored.getElevatedAt());
        assertEquals(40, stored.getManagerAt());
        assertEquals(70, stored.getHighPriorityAt());
        assertEquals(cashier.getId().longValue(), stored.getEmployeeId());
        assertRecomputes(stored);
    }

    @Test
    void fiveLowValueReturnsRecommendManagerWithoutChangingSettlement() throws Exception {
        Employee cashier = harness.employee(EmployeeRole.CASHIER);
        Customer customer = harness.customer();
        long last = 0;
        for (int index = 0; index < 5; index++) {
            time.set(ExposureTestClock.START.plus(index, ChronoUnit.DAYS));
            last = harness.ready(cashier, customer, "12.50", "1", sku()).returnId();
            complete(cashier, last)
                    .andExpect(jsonPath("$.status").value("COMPLETED"))
                    .andExpect(jsonPath("$.assessment").value(org.hamcrest.Matchers.nullValue()));
        }
        BehaviourEvaluation stored = one(last);
        assertEquals(40, stored.getCustomerScore());
        assertEquals(42, stored.getCustomerRawScore());
        assertEquals(0, stored.getEmployeeScore());
        assertEquals(0, stored.getTransactionScore());
        assertEquals(BehaviourIds.MANAGER_APPROVAL_RECOMMENDED, stored.getRecommendation());
        assertEquals(TransactionStatus.COMPLETED, transactions.findById(last).orElseThrow().getStatus());
        int included = stored.getContributions().stream()
                .filter(row -> "CUSTOMER".equals(row.getScope()))
                .mapToInt(BehaviourContribution::getIncludedPoints)
                .sum();
        assertEquals(stored.getCustomerScore().intValue(), included);
        assertTrue(stored.getContributions().stream()
                .filter(row -> BehaviourIds.FREQUENT_RETURN.equals(row.getAnomalyId()))
                .allMatch(row -> row.getActivityEventIds() != null && !row.getActivityEventIds().isBlank()));
        assertRecomputes(stored);

        complete(cashier, last).andExpect(status().isConflict());
        assertEquals(1, evaluations.findByReturnTransactionIdOrderByIdAsc(last).size());
        shadow.record(last);
        List<BehaviourEvaluation> rows = evaluations.findByReturnTransactionIdOrderByIdAsc(last);
        assertEquals(2, rows.size());
        assertEquals(40, rows.get(0).getCustomerScore());
        assertEquals(rows.get(0).getCustomerScore(), rows.get(1).getCustomerScore());
    }

    @Test
    void highExposureHoldRemainsFinancialAndBehaviourStaysLow() throws Exception {
        Employee cashier = harness.employee(EmployeeRole.CASHIER);
        Customer customer = harness.customer();
        long returnId = harness.ready(cashier, customer, "1000.01", "1", sku()).returnId();
        complete(cashier, returnId)
                .andExpect(jsonPath("$.status").value("PENDING_MANAGER"))
                .andExpect(jsonPath("$.assessment").value(org.hamcrest.Matchers.nullValue()))
                .andExpect(jsonPath("$.enforcement.code").value("STOP_LOSS"))
                .andExpect(jsonPath("$.enforcement.policyVersion").value("returna-exposure-v1"));
        BehaviourEvaluation stored = one(returnId);
        assertEquals(8, stored.getTransactionScore());
        assertEquals(0, stored.getCustomerScore());
        assertEquals(BehaviourIds.NORMAL, stored.getRecommendation());
        assertEquals(TransactionStatus.PENDING_MANAGER, transactions.findById(returnId).orElseThrow().getStatus());
    }

    @Test
    void anonymousCustomersAreNotCombined() throws Exception {
        Employee cashier = harness.employee(EmployeeRole.CASHIER);
        long last = 0;
        for (int index = 0; index < 5; index++) {
            last = harness.ready(cashier, null, "30.00", "1", sku()).returnId();
            complete(cashier, last).andExpect(jsonPath("$.status").value("COMPLETED"))
                    .andExpect(jsonPath("$.enforcement").value(org.hamcrest.Matchers.nullValue()));
        }
        BehaviourEvaluation stored = one(last);
        assertNull(stored.getCustomerId());
        assertNull(stored.getCustomerScore());
        assertEquals(4, stored.getTransactionScore());
        assertEquals(4, stored.getEmployeeScore());
        assertEquals(BehaviourIds.NORMAL, stored.getRecommendation());
        assertTrue(stored.getContributions().stream().noneMatch(row -> "CUSTOMER".equals(row.getScope())));
    }

    @Test
    void tenderDivergenceIsAttributedToTheCashierWhoOpenedTheReturn() throws Exception {
        Employee cashier = harness.employee(EmployeeRole.CASHIER);
        Employee manager = harness.employee(EmployeeRole.MANAGER);
        Customer customer = harness.customer();
        ReturnHarness.ReadyReturn ready = harness.ready(cashier, customer, "40.00", "1", sku());
        tx.executeWithoutResult(status -> {
            RetailTransaction sale = transactions.findById(ready.saleId()).orElseThrow();
            sale.addTenderLine(new TenderLine(TenderType.ORIGINAL_CARD, new java.math.BigDecimal("40.00")));
        });
        complete(cashier, ready.returnId()).andExpect(jsonPath("$.status").value("COMPLETED"));

        BehaviourEvaluation stored = one(ready.returnId());
        assertEquals(cashier.getId().longValue(), stored.getEmployeeId());
        assertTrue(stored.getEmployeeId() != manager.getId());
        assertEquals(12, stored.getEmployeeScore());
        assertEquals(0, stored.getCustomerScore());
        assertEquals(BehaviourIds.NORMAL, stored.getRecommendation());
        assertEquals("EMPLOYEE", stored.getContributions().stream()
                .filter(row -> BehaviourIds.TENDER_DIVERGENCE.equals(row.getAnomalyId()))
                .findFirst().orElseThrow().getScope());
    }

    @Test
    void unfinishedBasketsAndALostQuantityRaceAddNoBehaviouralPoints() throws Exception {
        Employee cashier = harness.employee(EmployeeRole.CASHIER);
        Customer customer = harness.customer();
        harness.ready(cashier, customer, "10.00", "1", sku());
        harness.ready(cashier, customer, "10.00", "1", sku());
        harness.ready(cashier, customer, "10.00", "1", sku());
        long first = harness.ready(cashier, customer, "10.00", "1", sku()).returnId();
        long second = harness.ready(cashier, customer, "10.00", "1", sku()).returnId();
        complete(cashier, first).andExpect(jsonPath("$.status").value("COMPLETED"));
        complete(cashier, second).andExpect(jsonPath("$.status").value("COMPLETED"));
        assertEquals(0, one(second).getCustomerScore());

        ReturnHarness.ReadyReturn held = harness.ready(cashier, customer, "25.00", "1", sku());
        long other = secondReturn(cashier, held);
        complete(cashier, held.returnId()).andExpect(jsonPath("$.status").value("COMPLETED"));
        complete(cashier, other).andExpect(status().is4xxClientError());
        assertTrue(evaluations.findByReturnTransactionIdOrderByIdAsc(other).isEmpty());
    }

    @Test
    void concurrentCompletesDoNotStackEvaluationsOrChangeTheSettlement() throws Exception {
        Employee cashier = harness.employee(EmployeeRole.CASHIER);
        long returnId = harness.ready(cashier, harness.customer(), "15.00", "1", sku()).returnId();
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch start = new CountDownLatch(1);
        try {
            Future<String> left = pool.submit(() -> finish(cashier, returnId, start));
            Future<String> right = pool.submit(() -> finish(cashier, returnId, start));
            start.countDown();
            List<String> results = List.of(left.get(30, TimeUnit.SECONDS), right.get(30, TimeUnit.SECONDS));
            assertTrue(results.contains("COMPLETED"), results.toString());
            assertTrue(results.contains("CONFLICT"), results.toString());
        } finally {
            pool.shutdownNow();
        }
        assertEquals(TransactionStatus.COMPLETED, transactions.findById(returnId).orElseThrow().getStatus());
        assertEquals(1, evaluations.findByReturnTransactionIdOrderByIdAsc(returnId).size());
        assertEquals(BehaviourIds.NORMAL, one(returnId).getRecommendation());
    }

    private void assertRecomputes(BehaviourEvaluation stored) {
        tx.executeWithoutResult(status -> {
            RetailTransaction returnTx = transactions.findById(stored.getReturnTransaction().getId()).orElseThrow();
            BehaviourResult fresh = math.evaluate(assembler.assemble(
                    returnTx, stored.getEvaluatedAt(), ZoneId.of(stored.getZoneId())));
            assertEquals(stored.getPolicyVersion(), fresh.policyVersion());
            assertEquals(stored.getTransactionScore(), fresh.transactionScore());
            assertEquals(stored.getCustomerScore(), fresh.customerScore());
            assertEquals(stored.getEmployeeScore(), fresh.employeeScore());
            assertEquals(stored.getRecommendation(), fresh.recommendation());
            assertEquals(stored.getContributions().size(), fresh.contributions().size());
        });
    }

    private BehaviourEvaluation one(long returnId) {
        List<BehaviourEvaluation> rows = evaluations.findByReturnTransactionIdOrderByIdAsc(returnId);
        assertEquals(1, rows.size());
        return rows.get(0);
    }

    private ResultActions complete(Employee cashier, long returnId) throws Exception {
        return mockMvc.perform(post("/api/v1/returns/" + returnId + "/complete")
                .with(user(cashier.getUsername()).roles("CASHIER"))
                .with(csrf()));
    }

    private long secondReturn(Employee cashier, ReturnHarness.ReadyReturn first) throws Exception {
        var created = mockMvc.perform(post("/api/v1/returns")
                        .with(user(cashier.getUsername()).roles("CASHIER"))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"originalTransactionId\":" + first.saleId() + "}"))
                .andExpect(status().isCreated())
                .andReturn();
        Number returnId = com.jayway.jsonpath.JsonPath.read(created.getResponse().getContentAsString(), "$.returnId");
        mockMvc.perform(post("/api/v1/returns/" + returnId.longValue() + "/items")
                        .with(user(cashier.getUsername()).roles("CASHIER"))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"originalSaleLineId":%d,"quantity":1,"reasonCode":"CHANGED_MIND","condition":"NEW"}
                                """.formatted(first.saleLineId())))
                .andExpect(status().isCreated());
        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put(
                        "/api/v1/returns/" + returnId.longValue() + "/tender")
                        .with(user(cashier.getUsername()).roles("CASHIER"))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"tenderType\":\"CASH\"}"))
                .andExpect(status().isOk());
        return returnId.longValue();
    }

    private String finish(Employee cashier, long returnId, CountDownLatch start) {
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(new UsernamePasswordAuthenticationToken(
                cashier.getUsername(), "hash", List.of(new SimpleGrantedAuthority("ROLE_CASHIER"))));
        SecurityContextHolder.setContext(context);
        try {
            start.await();
            return tenderService.complete(returnId).status().name();
        } catch (com.returna.oraclepossim.exception.returns.ReturnCompletionException | OptimisticLockingFailureException ex) {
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
