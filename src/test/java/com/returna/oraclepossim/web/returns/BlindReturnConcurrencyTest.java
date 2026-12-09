package com.returna.oraclepossim.web.returns;

import com.returna.oraclepossim.model.catalog.Product;
import com.returna.oraclepossim.model.exposure.ReservationState;
import com.returna.oraclepossim.model.identity.Customer;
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
import com.returna.oraclepossim.dto.review.ManagerDecisionRequest;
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
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "spring.profiles.active=test",
        "spring.datasource.url=jdbc:h2:mem:blind-concurrency;DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=30000",
        "spring.jpa.properties.jakarta.persistence.lock.timeout=15000",
        "possim.behaviour.enforcement=shadow",
        "possim.restriction.enforcement=off",
        "possim.tender.authorization-route=local"
})
@AutoConfigureMockMvc
class BlindReturnConcurrencyTest {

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
    private ManagerReviewService reviews;

    @Autowired
    private PlatformTransactionManager transactionManager;

    private Employee cashier;
    private Employee manager;

    @BeforeEach
    void setUp() {
        cashier = employees.save(new Employee("cashier-" + token(), "hash", EmployeeRole.CASHIER));
        manager = employees.save(new Employee("manager-" + token(), "hash", EmployeeRole.MANAGER));
    }

    @Test
    void concurrentCompletionSettlesOnce() throws Exception {
        Customer customer = customers.save(new Customer("Ada " + token(), token() + "@example.com", "p" + token()));
        Product product = products.save(new Product("sku-" + token(), "Bottle", new BigDecimal("12.50")));
        long returnId = ready(customer.getId(), product.getSku());
        SecurityContext cashierContext = context(cashier.getUsername(), "ROLE_CASHIER");
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch start = new CountDownLatch(1);
        Future<String> left;
        Future<String> right;
        try {
            left = pool.submit(() -> complete(cashierContext, returnId, start));
            right = pool.submit(() -> complete(cashierContext, returnId, start));
            start.countDown();
            String first = left.get(30, TimeUnit.SECONDS);
            String second = right.get(30, TimeUnit.SECONDS);
            long pending = List.of(first, second).stream().filter("PENDING_MANAGER"::equals).count();
            long rejected = List.of(first, second).stream().filter(result -> result.startsWith("ERROR")).count();
            assertEquals(1, pending, first + " / " + second);
            assertEquals(1, rejected, first + " / " + second);
        } finally {
            pool.shutdownNow();
        }
        assertEquals(TransactionStatus.PENDING_MANAGER, transactions.findById(returnId).orElseThrow().getStatus());
        assertEquals(ReservationState.RESERVED, reservations.findByReturnTransactionId(returnId).orElseThrow().getState());

        SecurityContext managerContext = context(manager.getUsername(), "ROLE_MANAGER");
        ExecutorService approvers = Executors.newFixedThreadPool(2);
        CountDownLatch approveStart = new CountDownLatch(1);
        try {
            Future<String> approveLeft = approvers.submit(() -> approve(managerContext, returnId, approveStart));
            Future<String> approveRight = approvers.submit(() -> approve(managerContext, returnId, approveStart));
            approveStart.countDown();
            String approved = approveLeft.get(30, TimeUnit.SECONDS);
            String other = approveRight.get(30, TimeUnit.SECONDS);
            long completed = List.of(approved, other).stream().filter("COMPLETED"::equals).count();
            long rejected = List.of(approved, other).stream().filter(result -> result.startsWith("ERROR")).count();
            assertEquals(1, completed, approved + " / " + other);
            assertEquals(1, rejected, approved + " / " + other);
        } finally {
            approvers.shutdownNow();
        }
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            assertEquals(TransactionStatus.COMPLETED, transactions.findById(returnId).orElseThrow().getStatus());
            assertEquals(ReservationState.SETTLED, reservations.findByReturnTransactionId(returnId).orElseThrow().getState());
            assertEquals(0, reservations.findByReturnTransactionId(returnId).orElseThrow().getAmount()
                    .compareTo(new BigDecimal("12.50")));
            assertEquals(0, transactions.findById(returnId).orElseThrow().getLines().get(0).getActualUnitPrice()
                    .compareTo(new BigDecimal("12.5000")));
            assertTrue(transactions.findById(returnId).orElseThrow().getOriginalTransaction() == null);
        });
    }

    private String complete(SecurityContext context, long returnId, CountDownLatch start) {
        try {
            start.await(30, TimeUnit.SECONDS);
            SecurityContextHolder.setContext(context);
            return tenderService.complete(returnId).status().name();
        } catch (RuntimeException | InterruptedException ex) {
            return "ERROR " + ex.getMessage();
        } finally {
            SecurityContextHolder.clearContext();
        }
    }

    private String approve(SecurityContext context, long returnId, CountDownLatch start) {
        try {
            start.await(30, TimeUnit.SECONDS);
            SecurityContextHolder.setContext(context);
            return reviews.decide(returnId, new ManagerDecisionRequest("APPROVE", null)).status().name();
        } catch (RuntimeException | InterruptedException ex) {
            return "ERROR " + ex.getMessage();
        } finally {
            SecurityContextHolder.clearContext();
        }
    }

    private long ready(long customerId, String sku) throws Exception {
        MvcResult created = mockMvc.perform(post("/api/v1/returns")
                        .with(user(cashier.getUsername()).roles("CASHIER"))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"returnBasis":"BLIND","customerId":%d,"storeId":"001","registerId":"02"}
                                """.formatted(customerId)))
                .andExpect(status().isCreated())
                .andReturn();
        long returnId = ((Number) com.jayway.jsonpath.JsonPath.read(created.getResponse().getContentAsString(), "$.returnId")).longValue();
        mockMvc.perform(post("/api/v1/returns/" + returnId + "/items")
                        .with(user(cashier.getUsername()).roles("CASHIER"))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"sku":"%s","quantity":1,"reasonCode":"CHANGED_MIND","condition":"NEW"}
                                """.formatted(sku)))
                .andExpect(status().isCreated());
        mockMvc.perform(put("/api/v1/returns/" + returnId + "/tender")
                        .with(user(cashier.getUsername()).roles("CASHIER"))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"tenderType\":\"STORE_CREDIT\"}"))
                .andExpect(status().isOk());
        return returnId;
    }

    private static SecurityContext context(String username, String authority) {
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(new UsernamePasswordAuthenticationToken(
                username, "n/a", List.of(new SimpleGrantedAuthority(authority))));
        return context;
    }

    private static String token() {
        return UUID.randomUUID().toString().substring(0, 8);
    }
}
