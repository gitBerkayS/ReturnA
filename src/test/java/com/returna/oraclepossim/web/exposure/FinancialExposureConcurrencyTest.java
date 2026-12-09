package com.returna.oraclepossim.web.exposure;

import com.returna.oraclepossim.authorization.AuthorizationDecision;
import com.returna.oraclepossim.authorization.AuthorizationResult;
import com.returna.oraclepossim.authorization.ReturnAuthorizationContext;
import com.returna.oraclepossim.authorization.TenderAuthorizationRoute;
import com.returna.oraclepossim.exception.RequestValidationException;
import com.returna.oraclepossim.exception.returns.ReturnCompletionException;
import com.returna.oraclepossim.model.exposure.ExposureReservation;
import com.returna.oraclepossim.model.exposure.ReservationState;
import com.returna.oraclepossim.model.identity.Employee;
import com.returna.oraclepossim.model.identity.EmployeeRole;
import com.returna.oraclepossim.model.transaction.TransactionStatus;
import com.returna.oraclepossim.repository.catalog.ProductRepository;
import com.returna.oraclepossim.repository.exposure.ExposureReservationRepository;
import com.returna.oraclepossim.repository.identity.CustomerRepository;
import com.returna.oraclepossim.repository.identity.EmployeeRepository;
import com.returna.oraclepossim.repository.transaction.RetailTransactionRepository;
import com.returna.oraclepossim.service.returns.TenderService;
import com.returna.oraclepossim.service.review.ManagerReviewService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest(properties = {
        "spring.profiles.active=test",
        "spring.datasource.url=jdbc:h2:mem:exposure-concurrency;DB_CLOSE_DELAY=-1",
        "possim.tender.authorization-route=exposure-concurrency",
        "spring.jpa.properties.jakarta.persistence.lock.timeout=15000"
})
@AutoConfigureMockMvc
@Import(FinancialExposureConcurrencyTest.Route.class)
class FinancialExposureConcurrencyTest {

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
    private TenderService tenderService;

    @Autowired
    private ManagerReviewService managerReview;

    private ReturnHarness harness;

    @BeforeEach
    void setUp() {
        harness = new ReturnHarness(mockMvc, employees, customers, products, transactions);
    }

    @Test
    void concurrentRefundsForOneCustomerCannotBothSettlePastTheCeiling() throws Exception {
        Employee cashier = harness.employee(EmployeeRole.CASHIER);
        var customer = harness.customer();
        long leftId = harness.ready(cashier, customer, "600.00", "1", "pair-a").returnId();
        long rightId = harness.ready(cashier, customer, "600.00", "1", "pair-b").returnId();
        List<String> results = race(cashier, leftId, cashier, rightId);
        assertTrue(results.contains("COMPLETED"), results.toString());
        assertTrue(results.contains("PENDING_MANAGER"), results.toString());
        assertEquals(0, settled(leftId, rightId).compareTo(new BigDecimal("600.00")));
        assertEquals(0, reserved(leftId, rightId).compareTo(new BigDecimal("600.00")));
        assertTrue(settled(leftId, rightId).compareTo(new BigDecimal("1000.00")) <= 0);
    }

    @Test
    void concurrentRefundsForDifferentCustomersBothSettle() throws Exception {
        Employee cashier = harness.employee(EmployeeRole.CASHIER);
        long leftId = harness.ready(cashier, harness.customer(), "600.00", "1", "sep-a").returnId();
        long rightId = harness.ready(cashier, harness.customer(), "600.00", "1", "sep-b").returnId();
        List<String> results = race(cashier, leftId, cashier, rightId);
        assertEquals(List.of("COMPLETED", "COMPLETED"), results.stream().sorted().toList());
        assertEquals(0, settled(leftId, rightId).compareTo(new BigDecimal("1200.00")));
    }

    @Test
    void twoCompletesOfOneReturnKeepASingleReservation() throws Exception {
        Employee cashier = harness.employee(EmployeeRole.CASHIER);
        long returnId = harness.ready(cashier, harness.customer(), "15.00", "1", "once").returnId();
        List<String> results = race(cashier, returnId, cashier, returnId);
        assertTrue(results.contains("COMPLETED"), results.toString());
        assertTrue(results.contains("CONFLICT"), results.toString());
        assertEquals(TransactionStatus.COMPLETED, transactions.findById(returnId).orElseThrow().getStatus());
        List<ExposureReservation> rows = reservations.findByReturnTransactionIdIn(List.of(returnId));
        assertEquals(1, rows.size());
        assertEquals(ReservationState.SETTLED, rows.get(0).getState());
        assertEquals(0, rows.get(0).getAmount().compareTo(new BigDecimal("15.00")));
    }

    @Test
    void concurrentCompletesOfOneSaleCannotSettleTheSameUnitTwice() throws Exception {
        Employee cashier = harness.employee(EmployeeRole.CASHIER);
        ReturnHarness.ReadyReturn first = harness.ready(cashier, harness.customer(), "40.00", "1", "unit");
        long second = secondReturn(cashier, first);
        List<String> results = race(cashier, first.returnId(), cashier, second);
        assertTrue(results.contains("COMPLETED"), results.toString());
        assertTrue(results.contains("QUANTITY") || results.contains("CONFLICT"), results.toString());
        long completed = transactions.findByOriginalTransactionId(first.saleId()).stream()
                .filter(tx -> tx.getStatus() == TransactionStatus.COMPLETED)
                .count();
        assertEquals(1, completed);
    }

    @Test
    void managerApprovalRacesAnotherRefundForTheSameUnit() throws Exception {
        Employee cashier = harness.employee(EmployeeRole.CASHIER);
        Employee manager = harness.employee(EmployeeRole.MANAGER);
        ReturnHarness.ReadyReturn held = harness.ready(cashier, harness.customer(), "30.00", "1", "REVIEW-RACE");
        long other = secondReturn(cashier, held);
        SecurityContextHolder.setContext(context(cashier, "CASHIER"));
        try {
            assertEquals(TransactionStatus.PENDING_MANAGER, tenderService.complete(held.returnId()).status());
        } finally {
            SecurityContextHolder.clearContext();
        }

        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch start = new CountDownLatch(1);
        try {
            Future<String> approval = pool.submit(() -> decide(manager, held.returnId(), start));
            Future<String> refund = pool.submit(() -> finish(context(cashier, "CASHIER"), other, start));
            start.countDown();
            String decided = approval.get(30, TimeUnit.SECONDS);
            String raced = refund.get(30, TimeUnit.SECONDS);
            assertEquals("COMPLETED", decided);
            assertNotEquals("COMPLETED", raced);
        } finally {
            pool.shutdownNow();
        }
        assertEquals(TransactionStatus.COMPLETED, transactions.findById(held.returnId()).orElseThrow().getStatus());
        assertNotEquals(TransactionStatus.COMPLETED, transactions.findById(other).orElseThrow().getStatus());
    }

    private long secondReturn(Employee cashier, ReturnHarness.ReadyReturn first) throws Exception {
        var created = mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/v1/returns")
                        .with(org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user(cashier.getUsername()).roles("CASHIER"))
                        .with(org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf())
                        .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                        .content("{\"originalTransactionId\":" + first.saleId() + "}"))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isCreated())
                .andReturn();
        Number returnId = com.jayway.jsonpath.JsonPath.read(created.getResponse().getContentAsString(), "$.returnId");
        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/v1/returns/" + returnId.longValue() + "/items")
                        .with(org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user(cashier.getUsername()).roles("CASHIER"))
                        .with(org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf())
                        .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                        .content("""
                                {"originalSaleLineId":%d,"quantity":1,"reasonCode":"CHANGED_MIND","condition":"NEW"}
                                """.formatted(first.saleLineId())))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isCreated());
        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put("/api/v1/returns/" + returnId.longValue() + "/tender")
                        .with(org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user(cashier.getUsername()).roles("CASHIER"))
                        .with(org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf())
                        .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                        .content("{\"tenderType\":\"CASH\"}"))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk());
        return returnId.longValue();
    }

    private List<String> race(Employee leftUser, long leftId, Employee rightUser, long rightId) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch start = new CountDownLatch(1);
        try {
            Future<String> left = pool.submit(() -> finish(context(leftUser, "CASHIER"), leftId, start));
            Future<String> right = pool.submit(() -> finish(context(rightUser, "CASHIER"), rightId, start));
            start.countDown();
            return List.of(left.get(30, TimeUnit.SECONDS), right.get(30, TimeUnit.SECONDS));
        } finally {
            pool.shutdownNow();
        }
    }

    private String finish(SecurityContext context, long returnId, CountDownLatch start) {
        SecurityContextHolder.setContext(context);
        try {
            start.await();
            return tenderService.complete(returnId).status().name();
        } catch (RequestValidationException ex) {
            return "QUANTITY";
        } catch (ReturnCompletionException | OptimisticLockingFailureException ex) {
            return "CONFLICT";
        } catch (Exception ex) {
            return ex.getClass().getSimpleName();
        } finally {
            SecurityContextHolder.clearContext();
        }
    }

    private String decide(Employee manager, long returnId, CountDownLatch start) {
        SecurityContextHolder.setContext(context(manager, "MANAGER"));
        try {
            start.await();
            return managerReview.decide(returnId, new com.returna.oraclepossim.dto.review.ManagerDecisionRequest("APPROVE", "race")).status().name();
        } catch (ReturnCompletionException | RequestValidationException | OptimisticLockingFailureException ex) {
            return "CONFLICT";
        } catch (Exception ex) {
            return ex.getClass().getSimpleName();
        } finally {
            SecurityContextHolder.clearContext();
        }
    }

    private SecurityContext context(Employee employee, String role) {
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(new UsernamePasswordAuthenticationToken(
                employee.getUsername(), "hash", List.of(new SimpleGrantedAuthority("ROLE_" + role))));
        return context;
    }

    private BigDecimal settled(long leftId, long rightId) {
        return sum(leftId, rightId, ReservationState.SETTLED);
    }

    private BigDecimal reserved(long leftId, long rightId) {
        return sum(leftId, rightId, ReservationState.RESERVED);
    }

    private BigDecimal sum(long leftId, long rightId, ReservationState state) {
        return reservations.findByReturnTransactionIdIn(List.of(leftId, rightId)).stream()
                .filter(row -> row.getState() == state)
                .map(ExposureReservation::getAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    @TestConfiguration
    static class Route {
        @Bean
        TenderAuthorizationRoute exposureConcurrencyRoute() {
            return new TenderAuthorizationRoute() {
                @Override
                public String name() {
                    return "exposure-concurrency";
                }

                @Override
                public AuthorizationResult authorize(ReturnAuthorizationContext context) {
                    if (context.lines().get(0).sku().contains("REVIEW")) {
                        return new AuthorizationResult(AuthorizationDecision.MANAGER_REVIEW, "Review");
                    }
                    return new AuthorizationResult(AuthorizationDecision.APPROVE, "Approved");
                }
            };
        }
    }
}
