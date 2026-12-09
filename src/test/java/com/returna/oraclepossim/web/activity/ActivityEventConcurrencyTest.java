package com.returna.oraclepossim.web.activity;

import com.returna.oraclepossim.model.activity.ActivityEvent;
import com.returna.oraclepossim.model.activity.ActivityEventType;
import com.returna.oraclepossim.model.activity.ActivityOutcome;
import com.returna.oraclepossim.model.catalog.Product;
import com.returna.oraclepossim.model.identity.Employee;
import com.returna.oraclepossim.model.identity.EmployeeRole;
import com.returna.oraclepossim.model.risk.RiskAssessment;
import com.returna.oraclepossim.model.transaction.RetailTransaction;
import com.returna.oraclepossim.model.transaction.RetailTransactionLine;
import com.returna.oraclepossim.model.transaction.TransactionStatus;
import com.returna.oraclepossim.model.transaction.TransactionType;
import com.returna.oraclepossim.repository.activity.ActivityEventRepository;
import com.returna.oraclepossim.repository.catalog.ProductRepository;
import com.returna.oraclepossim.repository.exposure.ExposureReservationRepository;
import com.returna.oraclepossim.repository.exposure.FinancialEnforcementRepository;
import com.returna.oraclepossim.repository.identity.EmployeeRepository;
import com.returna.oraclepossim.repository.review.ManagerReviewRepository;
import com.returna.oraclepossim.repository.risk.RiskAssessmentRepository;
import com.returna.oraclepossim.repository.transaction.RetailTransactionRepository;
import com.returna.oraclepossim.service.returns.TenderService;
import jakarta.servlet.ServletException;
import org.junit.jupiter.api.AfterEach;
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
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = "spring.profiles.active=test")
@AutoConfigureMockMvc
@Import(ActivityEventAuthorizationRoute.class)
@TestPropertySource(properties = "possim.tender.authorization-route=scripted")
class ActivityEventConcurrencyTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private EmployeeRepository employees;

    @Autowired
    private ProductRepository products;

    @Autowired
    private RetailTransactionRepository transactions;

    @Autowired
    private ActivityEventRepository events;

    @Autowired
    private RiskAssessmentRepository assessments;

    @Autowired
    private ManagerReviewRepository reviews;

    @Autowired
    private ExposureReservationRepository reservations;

    @Autowired
    private FinancialEnforcementRepository enforcements;

    @Autowired
    private TenderService tenderService;

    @Autowired
    private PlatformTransactionManager transactionManager;

    private Employee cashier;

    @BeforeEach
    void createCashier() {
        cashier = employees.save(new Employee("evt-cashier-" + UUID.randomUUID(), "hash", EmployeeRole.CASHIER));
    }

    @AfterEach
    void deleteCommittedRows() {
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            List<Employee> created = employees.findByUsernameStartingWith("evt-");
            if (created.isEmpty()) {
                return;
            }
            List<Long> employeeIds = created.stream().map(Employee::getId).toList();
            events.deleteAll(events.findByEmployeeIdInOrReturnEmployeeIdIn(employeeIds, employeeIds));
            events.flush();
            List<RetailTransaction> owned = transactions.findByEmployeeIdIn(employeeIds);
            if (!owned.isEmpty()) {
                List<Long> transactionIds = owned.stream().map(RetailTransaction::getId).toList();
                reservations.deleteAll(reservations.findByReturnTransactionIdIn(transactionIds));
                reservations.flush();
                enforcements.deleteAll(enforcements.findByReturnTransactionIdIn(transactionIds));
                enforcements.flush();
                List<RiskAssessment> storedAssessments = assessments.findByReturnTransactionIdIn(transactionIds);
                storedAssessments.forEach(assessment -> assessment.getReasons().clear());
                assessments.deleteAll(storedAssessments);
                assessments.flush();
                reviews.deleteAll(reviews.findByReturnTransactionIdIn(transactionIds));
                reviews.flush();
                transactions.deleteAll(owned.stream()
                        .filter(transaction -> transaction.getType() == TransactionType.RETURN)
                        .toList());
                transactions.flush();
                transactions.deleteAll(owned.stream()
                        .filter(transaction -> transaction.getType() != TransactionType.RETURN)
                        .toList());
                transactions.flush();
            }
            products.deleteAll(products.findBySkuStartingWith("evt-"));
            employees.deleteAll(created);
        });
    }

    @Test
    void concurrentCompletesRecordOneAttemptAndOneDecision() throws Exception {
        long returnId = readyReturn("evt-CONC-" + UUID.randomUUID());
        SecurityContext context = securityContext();
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch start = new CountDownLatch(1);
        try {
            Future<String> first = pool.submit(() -> complete(context, returnId, start));
            Future<String> second = pool.submit(() -> complete(context, returnId, start));
            start.countDown();
            String left = first.get(30, TimeUnit.SECONDS);
            String right = second.get(30, TimeUnit.SECONDS);
            assertTrue(left.equals("COMPLETED") || right.equals("COMPLETED"));
            assertTrue(left.equals("CONFLICT") || right.equals("CONFLICT"));
        } finally {
            pool.shutdownNow();
        }

        assertEquals(TransactionStatus.COMPLETED, transactions.findById(returnId).orElseThrow().getStatus());
        List<ActivityEvent> recorded = events.findByReturnTransactionIdOrderByOccurredAtAscIdAsc(returnId);
        assertEquals(1, recorded.stream().filter(event -> event.getType() == ActivityEventType.AUTHORIZATION_ATTEMPTED).count());
        assertEquals(1, recorded.stream().filter(event -> event.getType() == ActivityEventType.AUTHORIZATION_DECIDED).count());
        ActivityEvent decided = recorded.stream()
                .filter(event -> event.getType() == ActivityEventType.AUTHORIZATION_DECIDED)
                .findFirst()
                .orElseThrow();
        assertEquals(ActivityOutcome.APPROVED, decided.getOutcome());
        assertEquals(0, decided.getAmount().compareTo(new BigDecimal("15.00")));
    }

    @Test
    void aRouteFailureIsCommittedWithoutASuccessfulDecision() throws Exception {
        long returnId = readyReturn("evt-BOOM-" + UUID.randomUUID());
        mockMvc.perform(post("/api/v1/returns/" + returnId + "/complete")
                        .with(user(cashier.getUsername()).roles("CASHIER"))
                        .with(csrf()))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.code").value("ROUTE_FAILED"))
                .andExpect(content().string(not(containsString("4111111111111111"))));

        RetailTransaction stored = transactions.findById(returnId).orElseThrow();
        assertEquals(TransactionStatus.PENDING_AUTHORIZATION, stored.getStatus());
        List<ActivityEvent> recorded = events.findByReturnTransactionIdOrderByOccurredAtAscIdAsc(returnId);
        assertEquals(1, recorded.stream().filter(event -> event.getType() == ActivityEventType.AUTHORIZATION_FAILED).count());
        assertEquals(0, recorded.stream().filter(event -> event.getType() == ActivityEventType.AUTHORIZATION_DECIDED).count());
        ActivityEvent failed = recorded.stream()
                .filter(event -> event.getType() == ActivityEventType.AUTHORIZATION_FAILED)
                .findFirst()
                .orElseThrow();
        assertEquals(ActivityOutcome.FAILED, failed.getOutcome());
        assertEquals(0, failed.getAmount().compareTo(new BigDecimal("15.00")));
        assertFalse(failed.getEvidence().contains("4111111111111111"));
    }

    private String complete(SecurityContext context, long returnId, CountDownLatch start) throws Exception {
        SecurityContextHolder.setContext(context);
        try {
            start.await();
            return tenderService.complete(returnId).status().name();
        } catch (com.returna.oraclepossim.exception.returns.ReturnCompletionException | OptimisticLockingFailureException ex) {
            return "CONFLICT";
        } finally {
            SecurityContextHolder.clearContext();
        }
    }

    private SecurityContext securityContext() {
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(new UsernamePasswordAuthenticationToken(
                cashier.getUsername(),
                "hash",
                List.of(new SimpleGrantedAuthority("ROLE_CASHIER"))));
        return context;
    }

    private long readyReturn(String sku) throws Exception {
        Product product = products.save(new Product(sku, sku, new BigDecimal("15.00")));
        RetailTransaction sale = new RetailTransaction(
                TransactionType.SALE, TransactionStatus.COMPLETED, "001", "02",
                LocalDate.of(2026, 10, 27), cashier);
        sale.setReceiptNumber(sku);
        sale.addLine(new RetailTransactionLine(product, BigDecimal.ONE, new BigDecimal("15.00")));
        transactions.save(sale);

        MvcResult created = mockMvc.perform(post("/api/v1/returns")
                        .with(user(cashier.getUsername()).roles("CASHIER"))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"originalTransactionId\":" + sale.getId() + "}"))
                .andExpect(status().isCreated())
                .andReturn();
        Number returnId = com.jayway.jsonpath.JsonPath.read(created.getResponse().getContentAsString(), "$.returnId");
        mockMvc.perform(post("/api/v1/returns/" + returnId.longValue() + "/items")
                        .with(user(cashier.getUsername()).roles("CASHIER"))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"originalSaleLineId":%d,"quantity":1,"reasonCode":"DEFECTIVE","condition":"NEW"}
                                """.formatted(sale.getLines().get(0).getId())))
                .andExpect(status().isCreated());
        mockMvc.perform(put("/api/v1/returns/" + returnId.longValue() + "/tender")
                        .with(user(cashier.getUsername()).roles("CASHIER"))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"tenderType\":\"CASH\"}"))
                .andExpect(status().isOk());
        return returnId.longValue();
    }
}
