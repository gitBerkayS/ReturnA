package com.returna.oraclepossim.web.restriction;

import com.returna.oraclepossim.model.exposure.ReservationState;
import com.returna.oraclepossim.model.identity.Customer;
import com.returna.oraclepossim.model.identity.Employee;
import com.returna.oraclepossim.model.identity.EmployeeRole;
import com.returna.oraclepossim.model.restriction.RestrictionScope;
import com.returna.oraclepossim.model.restriction.RestrictionState;
import com.returna.oraclepossim.model.transaction.TransactionStatus;
import com.returna.oraclepossim.repository.catalog.ProductRepository;
import com.returna.oraclepossim.repository.exposure.ExposureReservationRepository;
import com.returna.oraclepossim.repository.identity.CustomerRepository;
import com.returna.oraclepossim.repository.identity.EmployeeRepository;
import com.returna.oraclepossim.repository.restriction.OperationalRestrictionRepository;
import com.returna.oraclepossim.repository.restriction.RestrictionEventRepository;
import com.returna.oraclepossim.repository.transaction.RetailTransactionRepository;
import com.returna.oraclepossim.service.returns.TenderService;
import com.returna.oraclepossim.web.exposure.ReturnHarness;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.web.servlet.MockMvc;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

@SpringBootTest(properties = {
        "spring.profiles.active=test",
        "spring.datasource.url=jdbc:h2:mem:restriction-race;DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=30000",
        "spring.jpa.properties.jakarta.persistence.lock.timeout=15000",
        "possim.behaviour.enforcement=enforce",
        "possim.behaviour.manager-at=0",
        "possim.restriction.enforcement=enforce",
        "possim.exposure.zone=UTC",
        "possim.tender.authorization-route=local"
})
@AutoConfigureMockMvc
class RestrictionConcurrencyTest {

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
    private RestrictionEventRepository events;

    @Autowired
    private ExposureReservationRepository reservations;

    @Autowired
    private TenderService tenderService;

    private ReturnHarness harness;

    @BeforeEach
    void setUp() {
        harness = new ReturnHarness(mockMvc, employees, customers, products, transactions);
    }

    @Test
    void twoConcurrentDecisionsCreateOneRestrictionAndNeitherSettles() throws Exception {
        Employee cashier = harness.employee(EmployeeRole.CASHIER);
        Customer customer = harness.customer();
        long left = harness.ready(cashier, customer, "15.00", "1", "race-a-" + customer.getId()).returnId();
        long right = harness.ready(cashier, customer, "15.00", "1", "race-b-" + customer.getId()).returnId();

        List<String> results = race(cashier, left, cashier, right);

        assertEquals(List.of("PENDING_MANAGER", "PENDING_MANAGER"), results.stream().sorted().toList());
        assertNotEquals(TransactionStatus.COMPLETED, transactions.findById(left).orElseThrow().getStatus());
        assertNotEquals(TransactionStatus.COMPLETED, transactions.findById(right).orElseThrow().getStatus());
        assertEquals(RestrictionState.ACTIVE, restrictions.findByScopeTypeAndSubjectId(
                RestrictionScope.CUSTOMER, customer.getId()).orElseThrow().getState());
        assertEquals(RestrictionState.ACTIVE, restrictions.findByScopeTypeAndSubjectId(
                RestrictionScope.EMPLOYEE, cashier.getId()).orElseThrow().getState());
        assertEquals(1, events.findByRestrictionIdOrderByIdAsc(restrictions.findByScopeTypeAndSubjectId(
                RestrictionScope.CUSTOMER, customer.getId()).orElseThrow().getId()).size());
        assertEquals(ReservationState.RESERVED, reservations.findByReturnTransactionId(left).orElseThrow().getState());
        assertEquals(ReservationState.RESERVED, reservations.findByReturnTransactionId(right).orElseThrow().getState());
    }

    private List<String> race(Employee leftUser, long leftId, Employee rightUser, long rightId) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch start = new CountDownLatch(1);
        try {
            Future<String> left = pool.submit(() -> finish(leftUser, leftId, start));
            Future<String> right = pool.submit(() -> finish(rightUser, rightId, start));
            start.countDown();
            List<String> results = new ArrayList<>();
            results.add(left.get(30, TimeUnit.SECONDS));
            results.add(right.get(30, TimeUnit.SECONDS));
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
        } catch (Exception ex) {
            return ex.getClass().getSimpleName();
        } finally {
            SecurityContextHolder.clearContext();
        }
    }
}
