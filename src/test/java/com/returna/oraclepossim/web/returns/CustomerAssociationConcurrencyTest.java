package com.returna.oraclepossim.web.returns;

import com.returna.oraclepossim.dto.returns.ReturnResponse;
import com.returna.oraclepossim.dto.returns.UpdateReturnRequest;
import com.returna.oraclepossim.exception.returns.ReturnCompletionException;
import com.returna.oraclepossim.exception.returns.ReturnNotEditableException;
import com.returna.oraclepossim.model.activity.ActivityEvent;
import com.returna.oraclepossim.model.activity.ActivityEventType;
import com.returna.oraclepossim.model.catalog.Product;
import com.returna.oraclepossim.model.decision.RefundDecision;
import com.returna.oraclepossim.model.exposure.ReservationState;
import com.returna.oraclepossim.model.identity.Customer;
import com.returna.oraclepossim.model.identity.Employee;
import com.returna.oraclepossim.model.identity.EmployeeRole;
import com.returna.oraclepossim.model.transaction.RetailTransaction;
import com.returna.oraclepossim.model.transaction.RetailTransactionLine;
import com.returna.oraclepossim.model.transaction.TransactionStatus;
import com.returna.oraclepossim.model.transaction.TransactionType;
import com.returna.oraclepossim.repository.activity.ActivityEventRepository;
import com.returna.oraclepossim.repository.behaviour.BehaviourEvaluationRepository;
import com.returna.oraclepossim.repository.catalog.ProductRepository;
import com.returna.oraclepossim.repository.decision.RefundDecisionRepository;
import com.returna.oraclepossim.repository.exposure.ExposureReservationRepository;
import com.returna.oraclepossim.repository.exposure.FinancialEnforcementRepository;
import com.returna.oraclepossim.repository.identity.CustomerRepository;
import com.returna.oraclepossim.repository.identity.EmployeeRepository;
import com.returna.oraclepossim.repository.review.ManagerReviewRepository;
import com.returna.oraclepossim.repository.risk.RiskAssessmentRepository;
import com.returna.oraclepossim.repository.transaction.RetailTransactionRepository;
import com.returna.oraclepossim.service.returns.ReturnService;
import com.returna.oraclepossim.service.returns.TenderService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.dao.OptimisticLockingFailureException;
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
import java.time.LocalDate;
import java.util.EnumSet;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = "spring.profiles.active=test")
@AutoConfigureMockMvc
class CustomerAssociationConcurrencyTest {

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
    private ActivityEventRepository events;

    @Autowired
    private ExposureReservationRepository reservations;

    @Autowired
    private FinancialEnforcementRepository enforcements;

    @Autowired
    private RiskAssessmentRepository assessments;

    @Autowired
    private ManagerReviewRepository reviews;

    @Autowired
    private RefundDecisionRepository decisions;

    @Autowired
    private BehaviourEvaluationRepository evaluations;

    @Autowired
    private ReturnService returnService;

    @Autowired
    private TenderService tenderService;

    @Autowired
    private PlatformTransactionManager transactionManager;

    private Employee cashier;

    @BeforeEach
    void createCashier() {
        cashier = employees.save(new Employee("assoc-" + UUID.randomUUID(), "hash", EmployeeRole.CASHIER));
    }

    @AfterEach
    void deleteCommittedRows() {
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            List<Employee> created = employees.findByUsernameStartingWith("assoc-");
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
                for (Long transactionId : transactionIds) {
                    decisions.findByReturnTransactionId(transactionId).ifPresent(decisions::delete);
                    evaluations.deleteAll(evaluations.findByReturnTransactionIdOrderByIdAsc(transactionId));
                }
                decisions.flush();
                evaluations.flush();
                var storedAssessments = assessments.findByReturnTransactionIdIn(transactionIds);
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
            customers.deleteAll(customers.findAll().stream()
                    .filter(customer -> customer.getEmail() != null && customer.getEmail().startsWith("assoc-"))
                    .toList());
            products.deleteAll(products.findBySkuStartingWith("assoc-"));
            employees.deleteAll(created);
        });
    }

    @Test
    void concurrentAssociationsKeepOnePurchaserAndAMatchingEvidenceChain() throws Exception {
        Customer purchaser = customer("Ada Lovelace");
        Customer first = customer("Grace Hopper");
        Customer second = customer("Katherine Johnson");
        RetailTransactionLine purchased = saleLine(purchaser, "1", "10.00");
        long returnId = openReturn(purchased.getTransaction().getId());
        SecurityContext context = securityContext();
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch start = new CountDownLatch(1);
        String left;
        String right;
        try {
            Future<String> firstResult = pool.submit(() -> associate(context, returnId, first.getId(), start));
            Future<String> secondResult = pool.submit(() -> associate(context, returnId, second.getId(), start));
            start.countDown();
            left = firstResult.get(30, TimeUnit.SECONDS);
            right = secondResult.get(30, TimeUnit.SECONDS);
        } finally {
            pool.shutdownNow();
        }
        assertFalse(left.startsWith("ERROR"), left);
        assertFalse(right.startsWith("ERROR"), right);

        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            RetailTransaction stored = transactions.findById(returnId).orElseThrow();
            RetailTransaction sale = transactions.findById(purchased.getTransaction().getId()).orElseThrow();
            assertEquals(purchaser.getId(), stored.getCustomer().getId());
            assertEquals(purchaser.getId(), sale.getCustomer().getId());
            assertEquals(0, sale.getLines().get(0).getActualUnitPrice().compareTo(new BigDecimal("10.00")));
            assertEquals(0, sale.getLines().get(0).getQuantity().compareTo(BigDecimal.ONE));
            Long returningId = stored.getReturningCustomer() == null ? null : stored.getReturningCustomer().getId();
            assertTrue(first.getId().equals(returningId) || second.getId().equals(returningId));
            List<ActivityEvent> recorded = associations(returnId);
            assertTrue(recorded.size() == 1 || recorded.size() == 2);
            Long previous = null;
            for (ActivityEvent event : recorded) {
                assertEquals(purchaser.getId(), event.getCustomer().getId());
                assertEquals(cashier.getId(), event.getEmployee().getId());
                assertTrue(event.getEvidence().contains("\"previousReturningCustomerId\":" + json(previous)));
                previous = event.getEvidence().contains("\"returningCustomerId\":" + first.getId())
                        ? first.getId()
                        : second.getId();
                assertTrue(event.getEvidence().contains("\"returningCustomerId\":" + previous));
                assertTrue(event.getEvidence().contains("\"originalPurchaserId\":" + purchaser.getId()));
                assertTrue(event.getOccurredAt() != null);
            }
            assertEquals(previous, returningId);
        });
    }

    @Test
    void concurrentAssociationAndCompletionKeepThePurchaserOnTheRefund() throws Exception {
        Customer purchaser = customer("Ada Lovelace");
        Customer returning = customer("Grace Hopper");
        RetailTransactionLine purchased = saleLine(purchaser, "1", "15.00");
        long returnId = readyReturn(purchased);
        SecurityContext context = securityContext();
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch start = new CountDownLatch(1);
        String associated;
        String completed;
        try {
            Future<String> association = pool.submit(() -> associate(context, returnId, returning.getId(), start));
            Future<String> completion = pool.submit(() -> complete(context, returnId, start));
            start.countDown();
            associated = association.get(30, TimeUnit.SECONDS);
            completed = completion.get(30, TimeUnit.SECONDS);
        } finally {
            pool.shutdownNow();
        }
        assertFalse(associated.startsWith("ERROR"), associated);
        assertFalse(completed.startsWith("ERROR"), completed);

        if (transactions.findById(returnId).orElseThrow().getStatus() != TransactionStatus.COMPLETED) {
            SecurityContextHolder.setContext(context);
            try {
                tenderService.complete(returnId);
            } finally {
                SecurityContextHolder.clearContext();
            }
        }

        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            RetailTransaction stored = transactions.findById(returnId).orElseThrow();
            assertEquals(TransactionStatus.COMPLETED, stored.getStatus());
            assertEquals(purchaser.getId(), stored.getCustomer().getId());
            assertEquals(purchaser.getId(), stored.getOriginalTransaction().getCustomer().getId());
            assertEquals(0, stored.getLines().get(0).getActualUnitPrice().compareTo(new BigDecimal("15.00")));
            assertEquals(0, stored.getLines().get(0).getQuantity().compareTo(BigDecimal.ONE));
            RefundDecision decision = decisions.findByReturnTransactionId(returnId).orElseThrow();
            assertEquals(purchaser.getId(), decision.getCustomerId());
            assertTrue(reservations.findForCustomer(purchaser.getId(), EnumSet.of(ReservationState.SETTLED)).stream()
                    .anyMatch(row -> row.getReturnTransaction().getId().equals(returnId)));
            assertTrue(reservations.findForCustomer(returning.getId(), EnumSet.allOf(ReservationState.class)).stream()
                    .noneMatch(row -> row.getReturnTransaction().getId().equals(returnId)));
            List<ActivityEvent> recorded = associations(returnId);
            Long returningId = stored.getReturningCustomer() == null ? null : stored.getReturningCustomer().getId();
            if (returningId == null) {
                assertEquals(0, recorded.size());
            } else {
                assertEquals(returning.getId(), returningId);
                assertEquals(1, recorded.size());
                assertTrue(recorded.get(0).getEvidence().contains("\"previousReturningCustomerId\":null"));
                assertTrue(recorded.get(0).getEvidence().contains("\"returningCustomerId\":" + returning.getId()));
                assertEquals(purchaser.getId(), recorded.get(0).getCustomer().getId());
            }
        });
    }

    private String associate(SecurityContext context, long returnId, long customerId, CountDownLatch start) {
        SecurityContextHolder.setContext(context);
        try {
            start.await();
            ReturnResponse response = returnService.associateCustomer(
                    returnId, UpdateReturnRequest.returningCustomer(customerId));
            return "OK:" + response.returningCustomerId();
        } catch (Exception ex) {
            return outcome(ex);
        } finally {
            SecurityContextHolder.clearContext();
        }
    }

    private String complete(SecurityContext context, long returnId, CountDownLatch start) {
        SecurityContextHolder.setContext(context);
        try {
            start.await();
            return tenderService.complete(returnId).status().name();
        } catch (Exception ex) {
            return outcome(ex);
        } finally {
            SecurityContextHolder.clearContext();
        }
    }

    private static String outcome(Throwable failure) {
        Throwable current = failure;
        while (current != null) {
            if (current instanceof ReturnNotEditableException
                    || current instanceof ReturnCompletionException
                    || current instanceof OptimisticLockingFailureException) {
                return "CONFLICT";
            }
            current = current.getCause();
        }
        return "ERROR:" + failure;
    }

    private long readyReturn(RetailTransactionLine purchased) throws Exception {
        long returnId = openReturn(purchased.getTransaction().getId());
        mockMvc.perform(post("/api/v1/returns/" + returnId + "/items")
                        .with(user(cashier.getUsername()).roles("CASHIER"))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"originalSaleLineId":%d,"quantity":1,"reasonCode":"DEFECTIVE","condition":"NEW"}
                                """.formatted(purchased.getId())))
                .andExpect(status().isCreated());
        mockMvc.perform(put("/api/v1/returns/" + returnId + "/tender")
                        .with(user(cashier.getUsername()).roles("CASHIER"))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"tenderType\":\"CASH\"}"))
                .andExpect(status().isOk());
        return returnId;
    }

    private long openReturn(long saleId) throws Exception {
        MvcResult created = mockMvc.perform(post("/api/v1/returns")
                        .with(user(cashier.getUsername()).roles("CASHIER"))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"originalTransactionId\":" + saleId + "}"))
                .andExpect(status().isCreated())
                .andReturn();
        Number returnId = com.jayway.jsonpath.JsonPath.read(created.getResponse().getContentAsString(), "$.returnId");
        return returnId.longValue();
    }

    private RetailTransactionLine saleLine(Customer customer, String quantity, String paid) {
        String suffix = UUID.randomUUID().toString();
        Product product = products.save(new Product("assoc-" + suffix, "Item", new BigDecimal(paid)));
        RetailTransaction sale = new RetailTransaction(
                TransactionType.SALE,
                TransactionStatus.COMPLETED,
                "001",
                "02",
                LocalDate.of(2026, 10, 27),
                cashier);
        sale.setReceiptNumber("assoc-" + suffix);
        sale.setCustomer(customer);
        RetailTransactionLine line = new RetailTransactionLine(product, new BigDecimal(quantity), new BigDecimal(paid));
        sale.addLine(line);
        transactions.save(sale);
        return line;
    }

    private Customer customer(String name) {
        String suffix = UUID.randomUUID().toString();
        return customers.save(new Customer(name, "assoc-" + suffix + "@example.com", suffix.substring(0, 12)));
    }

    private List<ActivityEvent> associations(long returnId) {
        return events.findByReturnTransactionIdOrderByOccurredAtAscIdAsc(returnId).stream()
                .filter(event -> event.getType() == ActivityEventType.RETURN_CUSTOMER_ASSOCIATED)
                .toList();
    }

    private static String json(Long id) {
        return id == null ? "null" : Long.toString(id);
    }

    private SecurityContext securityContext() {
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(new UsernamePasswordAuthenticationToken(
                cashier.getUsername(),
                "hash",
                List.of(new SimpleGrantedAuthority("ROLE_CASHIER"))));
        return context;
    }
}
