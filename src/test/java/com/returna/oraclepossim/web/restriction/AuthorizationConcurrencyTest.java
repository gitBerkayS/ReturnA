package com.returna.oraclepossim.web.restriction;

import com.returna.oraclepossim.authorization.AuthorizationDecision;
import com.returna.oraclepossim.authorization.AuthorizationResult;
import com.returna.oraclepossim.authorization.ReturnAuthorizationContext;
import com.returna.oraclepossim.authorization.TenderAuthorizationRoute;
import com.returna.oraclepossim.dto.restriction.RestrictionDecisionRequest;
import com.returna.oraclepossim.model.exposure.ReservationState;
import com.returna.oraclepossim.model.identity.Customer;
import com.returna.oraclepossim.model.identity.Employee;
import com.returna.oraclepossim.model.identity.EmployeeRole;
import com.returna.oraclepossim.model.restriction.RestrictionEventType;
import com.returna.oraclepossim.model.restriction.RestrictionScope;
import com.returna.oraclepossim.model.restriction.RestrictionState;
import com.returna.oraclepossim.model.transaction.TransactionStatus;
import com.returna.oraclepossim.repository.exposure.ExposureReservationRepository;
import com.returna.oraclepossim.repository.identity.CustomerRepository;
import com.returna.oraclepossim.repository.identity.EmployeeRepository;
import com.returna.oraclepossim.repository.restriction.OperationalRestrictionRepository;
import com.returna.oraclepossim.repository.restriction.RestrictionEventRepository;
import com.returna.oraclepossim.repository.transaction.RetailTransactionRepository;
import com.returna.oraclepossim.service.restriction.RestrictionAuthorizationService;
import com.returna.oraclepossim.service.returns.TenderService;
import com.returna.oraclepossim.web.exposure.ReturnHarness;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.util.ArrayList;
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
        "spring.datasource.url=jdbc:h2:mem:restriction-grant-race;DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=30000",
        "spring.jpa.properties.jakarta.persistence.lock.timeout=15000",
        "possim.behaviour.enforcement=shadow",
        "possim.restriction.enforcement=enforce",
        "possim.exposure.zone=UTC",
        "possim.tender.authorization-route=grant-race"
})
@AutoConfigureMockMvc
@Import(AuthorizationConcurrencyTest.Gate.class)
class AuthorizationConcurrencyTest {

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
    private RestrictionEventRepository events;

    @Autowired
    private ExposureReservationRepository reservations;

    @Autowired
    private RestrictionAuthorizationService authorizations;

    @Autowired
    private TenderService tenderService;

    private ReturnHarness harness;

    @BeforeEach
    void setUp() {
        Gate.race = false;
        Gate.arrived = new CountDownLatch(2);
        Gate.release = new CountDownLatch(1);
        harness = new ReturnHarness(mockMvc, employees, customers, products, transactions);
    }

    @AfterEach
    void release() {
        Gate.release.countDown();
    }

    @Test
    void twoManagersCannotBothGrantTheSameCycle() throws Exception {
        Employee cashier = harness.employee(EmployeeRole.CASHIER);
        Employee first = harness.employee(EmployeeRole.MANAGER);
        Employee second = harness.employee(EmployeeRole.MANAGER);
        Customer customer = harness.customer();
        finish(cashier, customer, "1500.00", "seed-" + java.util.UUID.randomUUID());
        var row = restrictions.findByScopeTypeAndSubjectId(RestrictionScope.CUSTOMER, customer.getId()).orElseThrow();

        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Future<String> left = pool.submit(() -> decide(first, row.getId(), customer.getId()));
            Future<String> right = pool.submit(() -> decide(second, row.getId(), customer.getId()));
            List<String> results = List.of(left.get(30, TimeUnit.SECONDS), right.get(30, TimeUnit.SECONDS));
            assertTrue(results.contains("AUTHORIZED"));
            assertTrue(results.contains("ReturnCompletionException"));
        } finally {
            pool.shutdownNow();
        }
        var granted = restrictions.findByScopeTypeAndSubjectId(RestrictionScope.CUSTOMER, customer.getId()).orElseThrow();
        assertEquals(RestrictionState.AUTHORIZED, granted.getState());
        assertEquals(0, granted.getRemainingAmount().compareTo(new BigDecimal("100.00")));
        assertEquals(1, events.findByRestrictionIdOrderByIdAsc(granted.getId()).stream()
                .filter(event -> event.getEventType() == RestrictionEventType.AUTHORIZED).count());
    }

    @Test
    void twoRefundsCannotSpendTheSameRemainingAmount() throws Exception {
        Employee cashier = harness.employee(EmployeeRole.CASHIER);
        Employee manager = harness.employee(EmployeeRole.MANAGER);
        Customer customer = harness.customer();
        finish(cashier, customer, "1500.00", "seed-" + java.util.UUID.randomUUID());
        var row = restrictions.findByScopeTypeAndSubjectId(RestrictionScope.CUSTOMER, customer.getId()).orElseThrow();
        mockMvc.perform(post("/api/v1/restrictions/" + row.getId() + "/decisions")
                        .with(user(manager.getUsername()).roles("MANAGER"))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"decision":"AUTHORIZE","scope":"CUSTOMER","subjectId":%d,"cycle":1,"actionSequence":0,"justification":"One hundred","authorizedAmount":100.00}
                                """.formatted(customer.getId())))
                .andExpect(status().isOk());
        long left = harness.ready(cashier, customer, "100.00", "1", "RACE-a").returnId();
        long right = harness.ready(cashier, customer, "100.00", "1", "RACE-b").returnId();
        Gate.race = true;

        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Future<String> first = pool.submit(() -> finishReturn(cashier, left));
            Future<String> second = pool.submit(() -> finishReturn(cashier, right));
            assertTrue(Gate.arrived.await(20, TimeUnit.SECONDS));
            Gate.release.countDown();
            List<String> results = new ArrayList<>();
            results.add(first.get(30, TimeUnit.SECONDS));
            results.add(second.get(30, TimeUnit.SECONDS));
            assertEquals(1, results.stream().filter("COMPLETED"::equals).count());
            assertEquals(1, results.stream().filter("PENDING_MANAGER"::equals).count());
        } finally {
            pool.shutdownNow();
        }
        assertEquals(0, restrictions.findByScopeTypeAndSubjectId(RestrictionScope.CUSTOMER, customer.getId())
                .orElseThrow().getRemainingAmount().compareTo(new BigDecimal("0.00")));
        assertEquals(1, List.of(left, right).stream()
                .filter(id -> reservations.findByReturnTransactionId(id).orElseThrow().getState() == ReservationState.SETTLED)
                .count());
        assertEquals(1, List.of(left, right).stream()
                .filter(id -> transactions.findById(id).orElseThrow().getStatus() == TransactionStatus.PENDING_MANAGER)
                .count());
    }

    @Test
    void twoRenewalsOfAnExhaustedGrantCannotBothCreateCapacity() throws Exception {
        Employee cashier = harness.employee(EmployeeRole.CASHIER);
        Employee first = harness.employee(EmployeeRole.MANAGER);
        Employee second = harness.employee(EmployeeRole.MANAGER);
        Customer customer = harness.customer();
        finish(cashier, customer, "1500.00", "seed-" + java.util.UUID.randomUUID());
        var row = restrictions.findByScopeTypeAndSubjectId(RestrictionScope.CUSTOMER, customer.getId()).orElseThrow();
        mockMvc.perform(post("/api/v1/restrictions/" + row.getId() + "/decisions")
                        .with(user(first.getUsername()).roles("MANAGER"))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"decision":"AUTHORIZE","scope":"CUSTOMER","subjectId":%d,"cycle":1,"actionSequence":0,"justification":"One hundred","authorizedAmount":100.00}
                                """.formatted(customer.getId())))
                .andExpect(status().isOk());
        long settled = harness.ready(cashier, customer, "100.00", "1", "spend-" + java.util.UUID.randomUUID()).returnId();
        mockMvc.perform(post("/api/v1/returns/" + settled + "/complete")
                        .with(user(cashier.getUsername()).roles("CASHIER"))
                        .with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("COMPLETED"));
        int sequence = restrictions.findByScopeTypeAndSubjectId(RestrictionScope.CUSTOMER, customer.getId())
                .orElseThrow().getActionSequence();
        assertEquals(0, restrictions.findByScopeTypeAndSubjectId(RestrictionScope.CUSTOMER, customer.getId())
                .orElseThrow().getRemainingAmount().compareTo(new BigDecimal("0.00")));

        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Future<String> left = pool.submit(() -> decide(first, row.getId(), customer.getId(), sequence, "40.00", "Renew left"));
            Future<String> right = pool.submit(() -> decide(second, row.getId(), customer.getId(), sequence, "70.00", "Renew right"));
            List<String> results = List.of(left.get(30, TimeUnit.SECONDS), right.get(30, TimeUnit.SECONDS));
            assertTrue(results.contains("AUTHORIZED"));
            assertTrue(results.contains("ReturnCompletionException"));
        } finally {
            pool.shutdownNow();
        }
        var renewed = restrictions.findByScopeTypeAndSubjectId(RestrictionScope.CUSTOMER, customer.getId()).orElseThrow();
        assertEquals(1, renewed.getCycle());
        assertTrue(renewed.getRemainingAmount().compareTo(new BigDecimal("40.00")) == 0
                || renewed.getRemainingAmount().compareTo(new BigDecimal("70.00")) == 0);
        assertEquals(2, events.findByRestrictionIdOrderByIdAsc(renewed.getId()).stream()
                .filter(event -> event.getEventType() == RestrictionEventType.AUTHORIZED).count());
    }

    private String decide(Employee manager, long restrictionId, long customerId) {
        return decide(manager, restrictionId, customerId, 0, "100.00", "Concurrent review");
    }

    private String decide(Employee manager, long restrictionId, long customerId, int sequence,
                          String amount, String justification) {
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(new UsernamePasswordAuthenticationToken(
                manager.getUsername(), "hash", List.of(new SimpleGrantedAuthority("ROLE_MANAGER"))));
        SecurityContextHolder.setContext(context);
        try {
            return authorizations.decide(restrictionId, new RestrictionDecisionRequest(
                    "AUTHORIZE", "CUSTOMER", customerId, 1, justification, new BigDecimal(amount), sequence)).state();
        } catch (RuntimeException ex) {
            return ex.getClass().getSimpleName();
        } finally {
            SecurityContextHolder.clearContext();
        }
    }

    private void finish(Employee cashier, Customer customer, String price, String sku) throws Exception {
        long returnId = harness.ready(cashier, customer, price, "1", sku).returnId();
        mockMvc.perform(post("/api/v1/returns/" + returnId + "/complete")
                        .with(user(cashier.getUsername()).roles("CASHIER"))
                        .with(csrf()))
                .andExpect(status().isOk());
    }

    private String finishReturn(Employee cashier, long returnId) {
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(new UsernamePasswordAuthenticationToken(
                cashier.getUsername(), "hash", List.of(new SimpleGrantedAuthority("ROLE_CASHIER"))));
        SecurityContextHolder.setContext(context);
        try {
            return tenderService.complete(returnId).status().name();
        } catch (Exception ex) {
            return ex.getClass().getSimpleName();
        } finally {
            SecurityContextHolder.clearContext();
        }
    }

    static class Gate {
        static volatile boolean race;
        static CountDownLatch arrived = new CountDownLatch(2);
        static CountDownLatch release = new CountDownLatch(1);

        @Bean
        TenderAuthorizationRoute grantRace() {
            return new TenderAuthorizationRoute() {
                @Override
                public String name() {
                    return "grant-race";
                }

                @Override
                public AuthorizationResult authorize(ReturnAuthorizationContext context) {
                    if (race && context.lines().get(0).sku().startsWith("RACE")) {
                        arrived.countDown();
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
