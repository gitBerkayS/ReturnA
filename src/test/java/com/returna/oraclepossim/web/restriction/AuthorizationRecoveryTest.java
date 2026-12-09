package com.returna.oraclepossim.web.restriction;

import com.returna.oraclepossim.authorization.AuthorizationDecision;
import com.returna.oraclepossim.authorization.AuthorizationResult;
import com.returna.oraclepossim.authorization.ReturnAuthorizationContext;
import com.returna.oraclepossim.authorization.TenderAuthorizationRoute;
import com.returna.oraclepossim.dto.returns.AuthorizationRecoveryRequest;
import com.returna.oraclepossim.model.activity.ActivityEventType;
import com.returna.oraclepossim.model.exposure.ReservationState;
import com.returna.oraclepossim.model.identity.Customer;
import com.returna.oraclepossim.model.identity.Employee;
import com.returna.oraclepossim.model.identity.EmployeeRole;
import com.returna.oraclepossim.model.restriction.RestrictionScope;
import com.returna.oraclepossim.model.restriction.RestrictionState;
import com.returna.oraclepossim.model.transaction.TransactionStatus;
import com.returna.oraclepossim.repository.activity.ActivityEventRepository;
import com.returna.oraclepossim.repository.exposure.ExposureReservationRepository;
import com.returna.oraclepossim.repository.identity.CustomerRepository;
import com.returna.oraclepossim.repository.identity.EmployeeRepository;
import com.returna.oraclepossim.repository.restriction.OperationalRestrictionRepository;
import com.returna.oraclepossim.repository.transaction.RetailTransactionRepository;
import com.returna.oraclepossim.service.returns.AuthorizationRecoveryService;
import com.returna.oraclepossim.service.returns.TenderService;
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
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "spring.profiles.active=test",
        "spring.datasource.url=jdbc:h2:mem:restriction-recovery;DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=30000",
        "spring.jpa.properties.jakarta.persistence.lock.timeout=15000",
        "possim.behaviour.enforcement=shadow",
        "possim.restriction.enforcement=enforce",
        "possim.exposure.zone=UTC",
        "possim.tender.authorization-route=recovery-gate"
})
@AutoConfigureMockMvc
@Import(AuthorizationRecoveryTest.Gate.class)
class AuthorizationRecoveryTest {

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
    private ExposureReservationRepository reservations;

    @Autowired
    private ActivityEventRepository activityEvents;

    @Autowired
    private OperationalRestrictionRepository restrictions;

    @Autowired
    private TenderService tenderService;

    @Autowired
    private AuthorizationRecoveryService recovery;

    private ReturnHarness harness;

    @BeforeEach
    void setUp() {
        Gate.parked = null;
        Gate.abandon = false;
        Gate.entered = new CountDownLatch(1);
        Gate.release = new CountDownLatch(1);
        harness = new ReturnHarness(mockMvc, employees, customers, products, transactions);
    }

    @AfterEach
    void release() {
        Gate.release.countDown();
        Gate.parked = null;
        Gate.abandon = false;
    }

    @Test
    void anAbandonedAuthorizationCanBeRecoveredOnceAndDoesNotClearARestriction() throws Exception {
        Employee cashier = harness.employee(EmployeeRole.CASHIER);
        Employee manager = harness.employee(EmployeeRole.MANAGER);
        Customer customer = harness.customer();
        Gate.abandon = true;
        long abandoned = harness.ready(cashier, customer, "20.00", "1", "ABANDON-a").returnId();
        SecurityContextHolder.getContext().setAuthentication(cashier(cashier));
        try {
            org.junit.jupiter.api.Assertions.assertThrows(
                    com.returna.oraclepossim.exception.returns.AuthorizationRouteException.class,
                    () -> tenderService.complete(abandoned));
        } finally {
            SecurityContextHolder.clearContext();
        }
        long held = finish(cashier, customer, "1500.00", "held", "PENDING_MANAGER");
        assertEquals(TransactionStatus.PENDING_AUTHORIZATION, transactions.findById(abandoned).orElseThrow().getStatus());
        assertEquals(ReservationState.RESERVED, reservations.findByReturnTransactionId(abandoned).orElseThrow().getState());

        mockMvc.perform(post("/api/v1/returns/" + abandoned + "/authorization-recovery")
                        .with(user(cashier.getUsername()).roles("CASHIER"))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"justification\":\"cashier\"}"))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/v1/returns/" + abandoned + "/authorization-recovery")
                        .with(user(manager.getUsername()).roles("MANAGER"))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"justification\":\" \"}"))
                .andExpect(status().isBadRequest());

        mockMvc.perform(post("/api/v1/returns/" + abandoned + "/authorization-recovery")
                        .with(user(manager.getUsername()).roles("MANAGER"))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"justification\":\"Route never returned\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"));
        mockMvc.perform(post("/api/v1/returns/" + abandoned + "/authorization-recovery")
                        .with(user(manager.getUsername()).roles("MANAGER"))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"justification\":\"Route never returned\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"));

        assertEquals(ReservationState.RELEASED, reservations.findByReturnTransactionId(abandoned).orElseThrow().getState());
        assertEquals(1, activityEvents.findByReturnTransactionIdOrderByOccurredAtAscIdAsc(abandoned).stream()
                .filter(event -> event.getType() == ActivityEventType.AUTHORIZATION_RECOVERED).count());
        assertEquals(RestrictionState.ACTIVE, restrictions.findByScopeTypeAndSubjectId(
                RestrictionScope.CUSTOMER, customer.getId()).orElseThrow().getState());
        assertEquals(TransactionStatus.PENDING_MANAGER, transactions.findById(held).orElseThrow().getStatus());
        assertEquals(ReservationState.RESERVED, reservations.findByReturnTransactionId(held).orElseThrow().getState());
    }

    @Test
    void recoveryRefusesSettledHeldAndDeniedReturns() throws Exception {
        Employee cashier = harness.employee(EmployeeRole.CASHIER);
        Employee manager = harness.employee(EmployeeRole.MANAGER);
        Customer customer = harness.customer();
        long settled = finish(cashier, customer, "10.00", "settled", "COMPLETED");
        long held = finish(cashier, harness.customer(), "1500.00", "held", "PENDING_MANAGER");
        long denied = finish(cashier, harness.customer(), "10.00", "DENY-SKU", "DENIED");

        recover(manager, settled, "A settled refund cannot be recovered");
        recover(manager, held, "A held return is resolved by a manager decision");
        recover(manager, denied, "A denied return cannot be recovered");
        assertEquals(TransactionStatus.COMPLETED, transactions.findById(settled).orElseThrow().getStatus());
        assertEquals(ReservationState.SETTLED, reservations.findByReturnTransactionId(settled).orElseThrow().getState());
        assertEquals(TransactionStatus.PENDING_MANAGER, transactions.findById(held).orElseThrow().getStatus());
        assertEquals(ReservationState.RESERVED, reservations.findByReturnTransactionId(held).orElseThrow().getState());
        assertEquals(TransactionStatus.DENIED, transactions.findById(denied).orElseThrow().getStatus());
    }

    @Test
    void aLateRouteResponseCannotSettleARecoveredReturn() throws Exception {
        Employee cashier = harness.employee(EmployeeRole.CASHIER);
        Employee manager = harness.employee(EmployeeRole.MANAGER);
        Customer customer = harness.customer();
        long parked = harness.ready(cashier, customer, "25.00", "1", "parked").returnId();
        Gate.parked = parked;
        ExecutorService pool = Executors.newSingleThreadExecutor();
        try {
            Future<String> completing = pool.submit(() -> finishReturn(cashier, parked));
            assertTrue(Gate.entered.await(20, TimeUnit.SECONDS));
            assertEquals(TransactionStatus.PENDING_AUTHORIZATION, transactions.findById(parked).orElseThrow().getStatus());
            SecurityContextHolder.getContext().setAuthentication(manager(manager));
            try {
                assertEquals(TransactionStatus.CANCELLED,
                        recovery.recover(parked, new AuthorizationRecoveryRequest("Route stalled")).status());
            } finally {
                SecurityContextHolder.clearContext();
            }
            Gate.release.countDown();
            assertEquals("ReturnCompletionException", completing.get(30, TimeUnit.SECONDS));
        } finally {
            pool.shutdownNow();
        }
        assertEquals(TransactionStatus.CANCELLED, transactions.findById(parked).orElseThrow().getStatus());
        assertEquals(ReservationState.RELEASED, reservations.findByReturnTransactionId(parked).orElseThrow().getState());
    }

    @Test
    void recoveryAndSettlementCannotBothSucceed() throws Exception {
        Employee cashier = harness.employee(EmployeeRole.CASHIER);
        Employee manager = harness.employee(EmployeeRole.MANAGER);
        Customer customer = harness.customer();
        long parked = harness.ready(cashier, customer, "25.00", "1", "race").returnId();
        Gate.parked = parked;
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Future<String> completing = pool.submit(() -> finishReturn(cashier, parked));
            assertTrue(Gate.entered.await(20, TimeUnit.SECONDS));
            Future<String> recovering = pool.submit(() -> recoverReturn(manager, parked));
            Gate.release.countDown();
            String completed = completing.get(30, TimeUnit.SECONDS);
            String recovered = recovering.get(30, TimeUnit.SECONDS);
            boolean settled = "COMPLETED".equals(completed);
            boolean cancelled = "CANCELLED".equals(recovered);
            assertTrue(settled || cancelled);
            assertEquals(settled, "COMPLETED".equals(transactions.findById(parked).orElseThrow().getStatus().name()));
            assertEquals(settled, reservations.findByReturnTransactionId(parked).orElseThrow().getState() == ReservationState.SETTLED);
            assertEquals(cancelled, transactions.findById(parked).orElseThrow().getStatus() == TransactionStatus.CANCELLED);
            assertEquals(cancelled, reservations.findByReturnTransactionId(parked).orElseThrow().getState() == ReservationState.RELEASED);
            assertTrue(!(settled && cancelled));
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void aJustificationThatExceedsTheEvidenceColumnDoesNotReleaseTheReservation() throws Exception {
        Employee cashier = harness.employee(EmployeeRole.CASHIER);
        Employee manager = harness.employee(EmployeeRole.MANAGER);
        Customer customer = harness.customer();
        Gate.abandon = true;
        long abandoned = harness.ready(cashier, customer, "20.00", "1", "ABANDON-fit").returnId();
        SecurityContextHolder.getContext().setAuthentication(cashier(cashier));
        try {
            org.junit.jupiter.api.Assertions.assertThrows(
                    com.returna.oraclepossim.exception.returns.AuthorizationRouteException.class,
                    () -> tenderService.complete(abandoned));
        } finally {
            SecurityContextHolder.clearContext();
        }

        mockMvc.perform(post("/api/v1/returns/" + abandoned + "/authorization-recovery")
                        .with(user(manager.getUsername()).roles("MANAGER"))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"justification\":\"" + "\\u0001".repeat(1000) + "\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("A justification is required"));
        assertEquals(TransactionStatus.PENDING_AUTHORIZATION, transactions.findById(abandoned).orElseThrow().getStatus());
        assertEquals(ReservationState.RESERVED, reservations.findByReturnTransactionId(abandoned).orElseThrow().getState());

        mockMvc.perform(post("/api/v1/returns/" + abandoned + "/authorization-recovery")
                        .with(user(manager.getUsername()).roles("MANAGER"))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"justification\":\"" + "\\\"".repeat(1000) + "\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Justification is too long to record"));
        assertEquals(TransactionStatus.PENDING_AUTHORIZATION, transactions.findById(abandoned).orElseThrow().getStatus());
        assertEquals(ReservationState.RESERVED, reservations.findByReturnTransactionId(abandoned).orElseThrow().getState());

        mockMvc.perform(post("/api/v1/returns/" + abandoned + "/authorization-recovery")
                        .with(user(manager.getUsername()).roles("MANAGER"))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"justification\":\"" + "a".repeat(1000) + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"));
        assertEquals(ReservationState.RELEASED, reservations.findByReturnTransactionId(abandoned).orElseThrow().getState());
        assertEquals(1, activityEvents.findByReturnTransactionIdOrderByOccurredAtAscIdAsc(abandoned).stream()
                .filter(event -> event.getType() == ActivityEventType.AUTHORIZATION_RECOVERED).count());
    }

    private void recover(Employee manager, long returnId, String message) throws Exception {
        var rejected = mockMvc.perform(post("/api/v1/returns/" + returnId + "/authorization-recovery")
                        .with(user(manager.getUsername()).roles("MANAGER"))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"justification\":\"not this return\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value(message))
                .andExpect(jsonPath("$.status").value(409))
                .andReturn();
        assertEquals(message, rejected.getResolvedException().getMessage());
    }

    private long finish(Employee cashier, Customer customer, String price, String sku, String expected) throws Exception {
        long returnId = harness.ready(cashier, customer, price, "1", sku + "-" + java.util.UUID.randomUUID()).returnId();
        mockMvc.perform(post("/api/v1/returns/" + returnId + "/complete")
                        .with(user(cashier.getUsername()).roles("CASHIER"))
                        .with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value(expected));
        return returnId;
    }

    private String finishReturn(Employee cashier, long returnId) {
        SecurityContextHolder.getContext().setAuthentication(cashier(cashier));
        try {
            return tenderService.complete(returnId).status().name();
        } catch (RuntimeException ex) {
            return ex.getClass().getSimpleName();
        } finally {
            SecurityContextHolder.clearContext();
        }
    }

    private String recoverReturn(Employee manager, long returnId) {
        SecurityContextHolder.getContext().setAuthentication(manager(manager));
        try {
            return recovery.recover(returnId, new AuthorizationRecoveryRequest("Concurrent recovery")).status().name();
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

    @TestConfiguration
    static class Gate {
        static volatile Long parked;
        static volatile boolean abandon;
        static CountDownLatch entered = new CountDownLatch(1);
        static CountDownLatch release = new CountDownLatch(1);

        @Bean
        TenderAuthorizationRoute recoveryGate() {
            return new TenderAuthorizationRoute() {
                @Override
                public String name() {
                    return "recovery-gate";
                }

                @Override
                public AuthorizationResult authorize(ReturnAuthorizationContext context) {
                    String sku = context.lines().get(0).sku();
                    if (abandon && sku.startsWith("ABANDON")) {
                        throw new IllegalStateException("route down");
                    }
                    if (sku.startsWith("DENY")) {
                        return new AuthorizationResult(AuthorizationDecision.DENY, "Denied");
                    }
                    if (parked != null && parked.equals(context.returnId())) {
                        entered.countDown();
                        await(release);
                    }
                    return new AuthorizationResult(AuthorizationDecision.APPROVE, "Approved");
                }
            };
        }

        private static void await(CountDownLatch latch) {
            try {
                if (!latch.await(20, TimeUnit.SECONDS)) {
                    throw new IllegalStateException("timed out waiting to apply");
                }
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException(ex);
            }
        }
    }
}
