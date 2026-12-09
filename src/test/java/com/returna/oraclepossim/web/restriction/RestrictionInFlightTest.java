package com.returna.oraclepossim.web.restriction;

import com.returna.oraclepossim.authorization.AuthorizationDecision;
import com.returna.oraclepossim.authorization.AuthorizationResult;
import com.returna.oraclepossim.authorization.ReturnAuthorizationContext;
import com.returna.oraclepossim.authorization.TenderAuthorizationRoute;
import com.returna.oraclepossim.dto.review.ManagerDecisionRequest;
import com.returna.oraclepossim.exception.restriction.ScopeRestrictedException;
import com.returna.oraclepossim.model.decision.RefundDecision;
import com.returna.oraclepossim.model.exposure.ReservationState;
import com.returna.oraclepossim.model.identity.Customer;
import com.returna.oraclepossim.model.identity.Employee;
import com.returna.oraclepossim.model.identity.EmployeeRole;
import com.returna.oraclepossim.model.restriction.RestrictionScope;
import com.returna.oraclepossim.model.restriction.RestrictionState;
import com.returna.oraclepossim.model.transaction.TransactionStatus;
import com.returna.oraclepossim.repository.catalog.ProductRepository;
import com.returna.oraclepossim.repository.decision.RefundDecisionRepository;
import com.returna.oraclepossim.repository.exposure.ExposureReservationRepository;
import com.returna.oraclepossim.repository.identity.CustomerRepository;
import com.returna.oraclepossim.repository.identity.EmployeeRepository;
import com.returna.oraclepossim.repository.restriction.OperationalRestrictionRepository;
import com.returna.oraclepossim.repository.transaction.RetailTransactionRepository;
import com.returna.oraclepossim.service.decision.DecisionReasons;
import com.returna.oraclepossim.service.exposure.FinancialLockOrder;
import com.returna.oraclepossim.service.restriction.RestrictionPolicyEngine;
import com.returna.oraclepossim.service.restriction.RestrictionReasons;
import com.returna.oraclepossim.service.restriction.RestrictionService;
import com.returna.oraclepossim.service.returns.TenderService;
import com.returna.oraclepossim.service.review.ManagerReviewService;
import com.returna.oraclepossim.web.exposure.ReturnHarness;
import org.junit.jupiter.api.AfterEach;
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
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest(properties = {
        "spring.profiles.active=test",
        "spring.datasource.url=jdbc:h2:mem:restriction-inflight;DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=30000",
        "spring.jpa.properties.jakarta.persistence.lock.timeout=15000",
        "possim.behaviour.enforcement=shadow",
        "possim.restriction.enforcement=enforce",
        "possim.exposure.zone=UTC",
        "possim.tender.authorization-route=restriction-gate"
})
@AutoConfigureMockMvc
@Import(RestrictionInFlightTest.Gate.class)
class RestrictionInFlightTest {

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
    private RefundDecisionRepository decisions;

    @Autowired
    private ExposureReservationRepository reservations;

    @Autowired
    private TenderService tenderService;

    @Autowired
    private ManagerReviewService managerReview;

    @Autowired
    private RestrictionService restrictionService;

    @Autowired
    private FinancialLockOrder locks;

    @Autowired
    private PlatformTransactionManager transactionManager;

    private ReturnHarness harness;

    @BeforeEach
    void setUp() {
        harness = new ReturnHarness(mockMvc, employees, customers, products, transactions);
        Gate.parked = null;
        Gate.entered = new CountDownLatch(1);
        Gate.release = new CountDownLatch(1);
    }

    @AfterEach
    void clearGate() {
        if (Gate.release != null) {
            Gate.release.countDown();
        }
        Gate.parked = null;
    }

    @Test
    void aRestrictionActivatedDuringAuthorizationHoldsTheReturnAndKeepsTheReservationRecoverable() throws Exception {
        Employee cashier = harness.employee(EmployeeRole.CASHIER);
        Employee manager = harness.employee(EmployeeRole.MANAGER);
        Customer customer = harness.customer();
        long settled = complete(cashier, harness.ready(cashier, customer, "12.50", "1", "settled-a").returnId());
        assertEquals(TransactionStatus.COMPLETED, transactions.findById(settled).orElseThrow().getStatus());

        long parked = harness.ready(cashier, customer, "12.50", "1", "parked-b").returnId();
        Gate.parked = parked;
        ExecutorService pool = Executors.newSingleThreadExecutor();
        try {
            Future<String> completing = pool.submit(() -> finish(cashier, parked));
            assertTrue(Gate.entered.await(20, TimeUnit.SECONDS));
            activate(cashier, customer.getId(), settled);
            Gate.release.countDown();
            assertEquals("PENDING_MANAGER", completing.get(30, TimeUnit.SECONDS));
        } finally {
            pool.shutdownNow();
        }

        assertEquals(TransactionStatus.PENDING_MANAGER, transactions.findById(parked).orElseThrow().getStatus());
        assertEquals(ReservationState.RESERVED, reservations.findByReturnTransactionId(parked).orElseThrow().getState());
        assertEquals(DecisionReasons.SCOPE_RESTRICTED, decisions.findByReturnTransactionId(parked).orElseThrow().getGoverningReason());
        assertEquals(RestrictionState.ACTIVE, restrictions.findByScopeTypeAndSubjectId(
                RestrictionScope.CUSTOMER, customer.getId()).orElseThrow().getState());

        SecurityContextHolder.getContext().setAuthentication(manager(manager));
        try {
            ScopeRestrictedException blocked = org.junit.jupiter.api.Assertions.assertThrows(
                    ScopeRestrictedException.class,
                    () -> managerReview.decide(parked, new ManagerDecisionRequest("APPROVE", "race")));
            assertEquals(RestrictionScope.CUSTOMER, blocked.getScope());
            assertEquals(TransactionStatus.PENDING_MANAGER, transactions.findById(parked).orElseThrow().getStatus());
            assertEquals(TransactionStatus.DENIED, managerReview.decide(parked, new ManagerDecisionRequest("DENY", null)).status());
        } finally {
            SecurityContextHolder.clearContext();
        }
        assertEquals(ReservationState.RELEASED, reservations.findByReturnTransactionId(parked).orElseThrow().getState());
        assertEquals(RestrictionState.ACTIVE, restrictions.findByScopeTypeAndSubjectId(
                RestrictionScope.CUSTOMER, customer.getId()).orElseThrow().getState());
    }

    @Test
    void aManagerApprovalWaitsForTheRestrictionLockAndDoesNotSettle() throws Exception {
        Employee cashier = harness.employee(EmployeeRole.CASHIER);
        Employee manager = harness.employee(EmployeeRole.MANAGER);
        Customer customer = harness.customer();
        long held = complete(cashier, harness.ready(cashier, customer, "10.00", "1", "HOLD-race").returnId());
        assertEquals(TransactionStatus.PENDING_MANAGER, transactions.findById(held).orElseThrow().getStatus());
        assertTrue(restrictions.findByScopeTypeAndSubjectId(RestrictionScope.CUSTOMER, customer.getId()).isEmpty());

        CountDownLatch locked = new CountDownLatch(1);
        CountDownLatch go = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        AtomicReference<Throwable> approvalFailure = new AtomicReference<>();
        try {
            Future<?> writer = pool.submit(() -> new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
                locks.lockSubjects(customer.getId(), cashier.getId());
                locked.countDown();
                await(go);
                activate(cashier, customer.getId(), held);
            }));
            assertTrue(locked.await(20, TimeUnit.SECONDS));
            Future<?> approval = pool.submit(() -> {
                SecurityContextHolder.getContext().setAuthentication(manager(manager));
                try {
                    managerReview.decide(held, new ManagerDecisionRequest("APPROVE", "while locking"));
                } catch (RuntimeException ex) {
                    approvalFailure.set(ex);
                } finally {
                    SecurityContextHolder.clearContext();
                }
            });
            go.countDown();
            writer.get(30, TimeUnit.SECONDS);
            approval.get(30, TimeUnit.SECONDS);
        } finally {
            go.countDown();
            pool.shutdownNow();
        }

        assertInstanceOf(ScopeRestrictedException.class, approvalFailure.get());
        assertEquals(TransactionStatus.PENDING_MANAGER, transactions.findById(held).orElseThrow().getStatus());
        assertEquals(ReservationState.RESERVED, reservations.findByReturnTransactionId(held).orElseThrow().getState());
        assertEquals(RestrictionState.ACTIVE, restrictions.findByScopeTypeAndSubjectId(
                RestrictionScope.CUSTOMER, customer.getId()).orElseThrow().getState());
    }

    private void activate(Employee cashier, long customerId, long returnId) {
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            RefundDecision decision = decisions.findByReturnTransactionId(returnId).orElseThrow();
            restrictionService.activate(
                    transactions.findById(returnId).orElseThrow(),
                    decision,
                    employees.findById(cashier.getId()).orElseThrow(),
                    List.of(new RestrictionPolicyEngine.Trigger(
                            RestrictionScope.CUSTOMER,
                            customerId,
                            RestrictionReasons.BEHAVIOUR_MANAGER_THRESHOLD,
                            40,
                            "MANAGER_APPROVAL_RECOMMENDED",
                            new BigDecimal("12.50"),
                            new BigDecimal("1000.00"),
                            false,
                            "CAD",
                            "returna-behaviour-v1.1",
                            "returna-exposure-v1",
                            40,
                            70)));
        });
    }

    private long complete(Employee cashier, long returnId) {
        SecurityContextHolder.getContext().setAuthentication(cashier(cashier));
        try {
            return tenderService.complete(returnId).returnId();
        } finally {
            SecurityContextHolder.clearContext();
        }
    }

    private String finish(Employee cashier, long returnId) {
        SecurityContextHolder.getContext().setAuthentication(cashier(cashier));
        try {
            return tenderService.complete(returnId).status().name();
        } catch (RuntimeException ex) {
            return ex.getClass().getSimpleName();
        } finally {
            SecurityContextHolder.clearContext();
        }
    }

    private static UsernamePasswordAuthenticationToken cashier(Employee employee) {
        return new UsernamePasswordAuthenticationToken(
                employee.getUsername(), "hash", List.of(new SimpleGrantedAuthority("ROLE_CASHIER")));
    }

    private static UsernamePasswordAuthenticationToken manager(Employee employee) {
        return new UsernamePasswordAuthenticationToken(
                employee.getUsername(), "hash", List.of(new SimpleGrantedAuthority("ROLE_MANAGER")));
    }

    private static void await(CountDownLatch latch) {
        try {
            if (!latch.await(20, TimeUnit.SECONDS)) {
                throw new IllegalStateException("timed out waiting for the other transaction");
            }
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(ex);
        }
    }

    @TestConfiguration
    static class Gate {
        static volatile Long parked;
        static CountDownLatch entered = new CountDownLatch(1);
        static CountDownLatch release = new CountDownLatch(1);

        @Bean
        TenderAuthorizationRoute restrictionGate() {
            return new TenderAuthorizationRoute() {
                @Override
                public String name() {
                    return "restriction-gate";
                }

                @Override
                public AuthorizationResult authorize(ReturnAuthorizationContext context) {
                    if (parked != null && parked.equals(context.returnId())) {
                        entered.countDown();
                        await(release);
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
