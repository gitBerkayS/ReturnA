package com.returna.oraclepossim.web.restriction;

import com.returna.oraclepossim.authorization.AuthorizationDecision;
import com.returna.oraclepossim.authorization.AuthorizationResult;
import com.returna.oraclepossim.authorization.ReturnAuthorizationContext;
import com.returna.oraclepossim.authorization.TenderAuthorizationRoute;
import com.returna.oraclepossim.model.exposure.ReservationState;
import com.returna.oraclepossim.model.identity.Customer;
import com.returna.oraclepossim.model.identity.Employee;
import com.returna.oraclepossim.model.identity.EmployeeRole;
import com.returna.oraclepossim.model.restriction.RestrictionScope;
import com.returna.oraclepossim.repository.exposure.ExposureReservationRepository;
import com.returna.oraclepossim.repository.identity.CustomerRepository;
import com.returna.oraclepossim.repository.identity.EmployeeRepository;
import com.returna.oraclepossim.repository.restriction.OperationalRestrictionRepository;
import com.returna.oraclepossim.repository.transaction.RetailTransactionRepository;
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
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.util.EnumSet;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "spring.profiles.active=test",
        "spring.datasource.url=jdbc:h2:mem:returning-grant-race;DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=30000",
        "spring.jpa.properties.jakarta.persistence.lock.timeout=15000",
        "possim.behaviour.enforcement=shadow",
        "possim.restriction.enforcement=enforce",
        "possim.exposure.zone=UTC",
        "possim.tender.authorization-route=returning-grant-race"
})
@AutoConfigureMockMvc
@Import(ReturningCustomerGrantConcurrencyTest.Gate.class)
class ReturningCustomerGrantConcurrencyTest {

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
    private ExposureReservationRepository reservations;

    @Autowired
    private TenderService tenderService;

    @Autowired
    private PlatformTransactionManager transactionManager;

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
    void twoRefundsCannotSpendTheSameReturningCustomerGrant() throws Exception {
        Employee seed = harness.employee(EmployeeRole.CASHIER);
        Employee cashier = harness.employee(EmployeeRole.CASHIER);
        Employee manager = harness.employee(EmployeeRole.MANAGER);
        Customer returning = harness.customer();
        Customer leftPurchaser = harness.customer();
        Customer rightPurchaser = harness.customer();
        long seedReturn = harness.ready(seed, returning, "1500.00", "1", sku()).returnId();
        mockMvc.perform(post("/api/v1/returns/" + seedReturn + "/complete")
                        .with(user(seed.getUsername()).roles("CASHIER"))
                        .with(csrf()))
                .andExpect(status().isOk());
        var row = restrictions.findByScopeTypeAndSubjectId(RestrictionScope.CUSTOMER, returning.getId()).orElseThrow();
        mockMvc.perform(post("/api/v1/restrictions/" + row.getId() + "/decisions")
                        .with(user(manager.getUsername()).roles("MANAGER"))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"decision":"AUTHORIZE","scope":"CUSTOMER","subjectId":%d,"cycle":1,"actionSequence":0,"justification":"One hundred","authorizedAmount":100.00}
                                """.formatted(returning.getId())))
                .andExpect(status().isOk());

        long left = associated(cashier, leftPurchaser, returning, "RACE-a");
        long right = associated(cashier, rightPurchaser, returning, "RACE-b");
        Gate.race = true;
        ExecutorService pool = Executors.newFixedThreadPool(2);
        List<String> results;
        try {
            Future<String> first = pool.submit(() -> finish(cashier, left));
            Future<String> second = pool.submit(() -> finish(cashier, right));
            assertTrue(Gate.arrived.await(20, TimeUnit.SECONDS));
            Gate.release.countDown();
            results = List.of(first.get(30, TimeUnit.SECONDS), second.get(30, TimeUnit.SECONDS));
        } finally {
            pool.shutdownNow();
        }
        assertEquals(1, results.stream().filter("COMPLETED"::equals).count(), results.toString());
        assertEquals(1, results.stream().filter("PENDING_MANAGER"::equals).count(), results.toString());
        assertEquals(0, restrictions.findByScopeTypeAndSubjectId(RestrictionScope.CUSTOMER, returning.getId())
                .orElseThrow().getRemainingAmount().compareTo(new BigDecimal("0.00")));
        assertEquals(1, List.of(left, right).stream()
                .filter(id -> reservations.findByReturnTransactionId(id).orElseThrow().getState() == ReservationState.SETTLED)
                .count());
        new TransactionTemplate(transactionManager).executeWithoutResult(status ->
                assertTrue(reservations.findForCustomer(returning.getId(), EnumSet.allOf(ReservationState.class)).stream()
                        .noneMatch(reservation -> reservation.getReturnTransaction().getId().equals(left)
                                || reservation.getReturnTransaction().getId().equals(right))));
    }

    private long associated(Employee cashier, Customer purchaser, Customer returning, String sku) throws Exception {
        long returnId = harness.ready(cashier, purchaser, "100.00", "1", sku).returnId();
        mockMvc.perform(patch("/api/v1/returns/" + returnId)
                        .with(user(cashier.getUsername()).roles("CASHIER"))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"returningCustomerId\":" + returning.getId() + "}"))
                .andExpect(status().isOk());
        return returnId;
    }

    private String finish(Employee cashier, long returnId) {
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(new UsernamePasswordAuthenticationToken(
                cashier.getUsername(), "hash", List.of(new SimpleGrantedAuthority("ROLE_CASHIER"))));
        SecurityContextHolder.setContext(context);
        try {
            return tenderService.complete(returnId).status().name();
        } catch (Exception ex) {
            return ex.getClass().getSimpleName() + ":" + ex.getMessage();
        } finally {
            SecurityContextHolder.clearContext();
        }
    }

    private static String sku() {
        return "seed-" + UUID.randomUUID();
    }

    static class Gate {
        static volatile boolean race;
        static CountDownLatch arrived = new CountDownLatch(2);
        static CountDownLatch release = new CountDownLatch(1);

        @Bean
        TenderAuthorizationRoute returningGrantRace() {
            return new TenderAuthorizationRoute() {
                @Override
                public String name() {
                    return "returning-grant-race";
                }

                @Override
                public AuthorizationResult authorize(ReturnAuthorizationContext context) {
                    if (race && context.lines().get(0).sku().startsWith("RACE")) {
                        arrived.countDown();
                        try {
                            if (!release.await(20, TimeUnit.SECONDS)) {
                                throw new IllegalStateException("timed out waiting to apply");
                            }
                        } catch (InterruptedException ex) {
                            Thread.currentThread().interrupt();
                            throw new IllegalStateException(ex);
                        }
                    }
                    return new AuthorizationResult(AuthorizationDecision.APPROVE, "Approved");
                }
            };
        }
    }
}
