package com.returna.oraclepossim.web.activity;

import com.returna.oraclepossim.model.activity.ActivityEvent;
import com.returna.oraclepossim.model.activity.ActivityEventType;
import com.returna.oraclepossim.model.activity.ActivityOutcome;
import com.returna.oraclepossim.model.catalog.Product;
import com.returna.oraclepossim.model.identity.Customer;
import com.returna.oraclepossim.model.identity.Employee;
import com.returna.oraclepossim.model.identity.EmployeeRole;
import com.returna.oraclepossim.model.transaction.RetailTransaction;
import com.returna.oraclepossim.model.transaction.RetailTransactionLine;
import com.returna.oraclepossim.model.transaction.TransactionStatus;
import com.returna.oraclepossim.model.transaction.TransactionType;
import com.returna.oraclepossim.repository.activity.ActivityEventRepository;
import com.returna.oraclepossim.repository.catalog.ProductRepository;
import com.returna.oraclepossim.repository.identity.CustomerRepository;
import com.returna.oraclepossim.repository.identity.EmployeeRepository;
import com.returna.oraclepossim.repository.transaction.RetailTransactionRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.metamodel.Attribute;
import jakarta.persistence.metamodel.EntityType;
import jakarta.servlet.ServletException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.hamcrest.Matchers.closeTo;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.nullValue;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = "spring.profiles.active=test")
@AutoConfigureMockMvc
@Transactional
@Import(ActivityEventAuthorizationRoute.class)
@TestPropertySource(properties = "possim.tender.authorization-route=scripted")
class ActivityEventTest {

    private static final Instant EARLIEST = Instant.parse("2000-01-01T00:00:00Z");
    private static final Instant LATEST = Instant.parse("2100-01-01T00:00:00Z");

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
    private EntityManager entityManager;

    private Employee cashier;

    @BeforeEach
    void createCashier() {
        cashier = employees.save(new Employee("cashier", "hash", EmployeeRole.CASHIER));
    }

    @Test
    void recordsTheReturnAndKeepsTheExistingResponse() throws Exception {
        Customer customer = customers.save(new Customer("Ada Lovelace", "secret-ada@example.com", "555-0100"));
        Product product = products.save(new Product("SONY-001", "DO-NOT-STORE-DESCRIPTION", new BigDecimal("349.99")));
        RetailTransaction sale = sale(customer, product, "2", "299.99", "STORE-NOT-ACTING", "REG-NOT-ACTING");
        long returnId = openReturn(sale.getId());

        mockMvc.perform(post("/api/v1/returns/" + returnId + "/items")
                        .with(cashier())
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(item(sale.getLines().get(0).getId(), "1", "DEFECTIVE", "OPENED")))
                .andExpect(status().isCreated());
        long lineId = transactions.findById(returnId).orElseThrow().getLines().get(0).getId();
        mockMvc.perform(patch("/api/v1/returns/" + returnId + "/items/" + lineId)
                        .with(cashier())
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"quantity\":2,\"reasonCode\":\"WRONG_ITEM\"}"))
                .andExpect(status().isOk());
        mockMvc.perform(put("/api/v1/returns/" + returnId + "/tender")
                        .with(cashier())
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"tenderType\":\"CASH\"}"))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/v1/returns/" + returnId + "/complete")
                        .with(cashier())
                        .with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("COMPLETED"))
                .andExpect(jsonPath("$.refundTotal").value(closeTo(599.98, 0.001)))
                .andExpect(jsonPath("$.currency").value("CAD"))
                .andExpect(jsonPath("$.assessment").value(nullValue()))
                .andExpect(jsonPath("$.managerReview").value(nullValue()))
                .andExpect(jsonPath("$.enforcement").doesNotExist());

        entityManager.flush();
        entityManager.clear();
        RetailTransaction stored = transactions.findById(returnId).orElseThrow();
        assertEquals("STORE-NOT-ACTING", stored.getStoreId());
        assertEquals("REG-NOT-ACTING", stored.getRegisterId());

        List<ActivityEvent> recorded = events.findByReturnTransactionIdOrderByOccurredAtAscIdAsc(returnId);
        assertEquals(List.of(
                ActivityEventType.RETURN_OPENED,
                ActivityEventType.RETURN_LINE_ADDED,
                ActivityEventType.RETURN_LINE_UPDATED,
                ActivityEventType.RETURN_TENDER_SELECTED,
                ActivityEventType.AUTHORIZATION_ATTEMPTED,
                ActivityEventType.AUTHORIZATION_DECIDED), recorded.stream().map(ActivityEvent::getType).toList());

        ActivityEvent opened = recorded.get(0);
        assertEquals(cashier.getId(), opened.getEmployee().getId());
        assertEquals(EmployeeRole.CASHIER, opened.getEmployeeRole());
        assertEquals("cashier", opened.getEmployeeUsername());
        assertEquals(cashier.getId(), opened.getReturnEmployee().getId());
        assertEquals(customer.getId(), opened.getCustomer().getId());
        assertEquals(sale.getId(), opened.getOriginalSale().getId());
        assertEquals(0, opened.getAmount().compareTo(new BigDecimal("0.00")));
        assertEquals("CAD", opened.getCurrency());
        assertEquals(ActivityOutcome.COMMITTED, opened.getOutcome());
        assertNull(opened.getCorrelationId());

        ActivityEvent updated = recorded.get(2);
        assertTrue(updated.getEvidence().contains("\"previousQuantity\":\"1\""));
        assertTrue(updated.getEvidence().contains("\"previousReason\":\"DEFECTIVE\""));
        assertTrue(updated.getEvidence().contains("\"quantity\":\"2\""));
        assertEquals(0, updated.getAmount().compareTo(new BigDecimal("599.98")));

        ActivityEvent decided = recorded.get(5);
        assertEquals(ActivityOutcome.APPROVED, decided.getOutcome());
        assertEquals(recorded.get(4).getCorrelationId(), decided.getCorrelationId());
        assertTrue(decided.getEvidence().contains("\"decision\":\"APPROVE\""));
        assertTrue(decided.getEvidence().contains("\"tenderType\":\"CASH\""));
        assertFalse(decided.getEvidence().contains("STORE-NOT-ACTING"));
        assertFalse(decided.getEvidence().contains("REG-NOT-ACTING"));
        assertFalse(joinedEvidence(recorded).contains("secret-ada@example.com"));
        assertFalse(joinedEvidence(recorded).contains("DO-NOT-STORE-DESCRIPTION"));
        assertFalse(joinedEvidence(recorded).contains("Ada Lovelace"));

        EntityType<ActivityEvent> model = entityManager.getMetamodel().entity(ActivityEvent.class);
        assertTrue(model.getAttributes().stream().map(Attribute::getName).noneMatch(name ->
                name.toLowerCase().contains("store") || name.toLowerCase().contains("register")));

        cashier.setUsername("renamed-cashier");
        cashier.setRole(EmployeeRole.MANAGER);
        entityManager.flush();
        entityManager.clear();
        ActivityEvent reloaded = events.findById(opened.getId()).orElseThrow();
        assertEquals("cashier", reloaded.getEmployeeUsername());
        assertEquals(EmployeeRole.CASHIER, reloaded.getEmployeeRole());
        assertEquals(opened.getOccurredAt(), reloaded.getOccurredAt());
        assertEquals(opened.getAmount(), reloaded.getAmount());

        Instant at = reloaded.getOccurredAt();
        assertEquals(1, events.findWithin(cashier.getId(), customer.getId(), returnId, sale.getId(),
                ActivityEventType.RETURN_OPENED, ActivityOutcome.COMMITTED, at, at).size());
        assertTrue(events.findWithin(cashier.getId(), null, returnId, null,
                ActivityEventType.RETURN_OPENED, null, at.plusNanos(1), LATEST).isEmpty());
        assertTrue(events.findWithin(null, null, returnId, null,
                ActivityEventType.RETURN_OPENED, null, EARLIEST, at.minusNanos(1)).isEmpty());
        assertEquals(1, events.findWithin(null, null, null, sale.getId(),
                ActivityEventType.AUTHORIZATION_DECIDED, ActivityOutcome.APPROVED, EARLIEST, LATEST).size());
        assertTrue(events.findWithin(null, customers.save(new Customer("Other", "other@example.com", "555-0199")).getId(),
                null, null, null, null, EARLIEST, LATEST).isEmpty());
    }

    @Test
    void repeatedRequestsAndFailedChangesDoNotRecordAFalseSuccess() throws Exception {
        Product product = products.save(new Product("BOTTLE-003", "Water", new BigDecimal("12.50")));
        RetailTransaction sale = sale(null, product, "1", "12.50", "001", "02");
        long returnId = openReturn(sale.getId());
        long saleLineId = sale.getLines().get(0).getId();

        mockMvc.perform(post("/api/v1/returns/" + returnId + "/items")
                        .with(cashier())
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(item(saleLineId, "2", "CHANGED_MIND", "NEW")))
                .andExpect(status().isBadRequest());
        mockMvc.perform(post("/api/v1/returns/" + returnId + "/items")
                        .with(cashier())
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"originalSaleLineId":%d,"quantity":1,"reasonCode":"CHANGED_MIND","condition":"NEW","actualUnitPrice":1.00}
                                """.formatted(saleLineId)))
                .andExpect(status().isBadRequest());
        mockMvc.perform(post("/api/v1/returns/" + returnId + "/items")
                        .with(cashier())
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(item(saleLineId, "1", "CHANGED_MIND", "NEW")))
                .andExpect(status().isCreated());
        mockMvc.perform(post("/api/v1/returns/" + returnId + "/items")
                        .with(cashier())
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(item(saleLineId, "1", "CHANGED_MIND", "NEW")))
                .andExpect(status().isConflict());

        long lineId = transactions.findById(returnId).orElseThrow().getLines().get(0).getId();
        mockMvc.perform(patch("/api/v1/returns/" + returnId + "/items/" + lineId)
                        .with(cashier())
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reasonCode\":\"CHANGED_MIND\",\"condition\":\"NEW\"}"))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/returns/" + returnId).with(cashier()))
                .andExpect(status().isOk());
        mockMvc.perform(put("/api/v1/returns/" + returnId + "/tender")
                        .with(cashier())
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"tenderType\":\"ORIGINAL_CARD\"}"))
                .andExpect(status().isOk());
        mockMvc.perform(put("/api/v1/returns/" + returnId + "/tender")
                        .with(cashier())
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"tenderType\":\"ORIGINAL_CARD\"}"))
                .andExpect(status().isOk());
        mockMvc.perform(put("/api/v1/returns/" + returnId + "/tender")
                        .with(cashier())
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"tenderType\":\"STORE_CREDIT\"}"))
                .andExpect(status().isOk());

        List<ActivityEventType> types = types(returnId);
        assertEquals(1, types.stream().filter(type -> type == ActivityEventType.RETURN_LINE_ADDED).count());
        assertEquals(0, types.stream().filter(type -> type == ActivityEventType.RETURN_LINE_UPDATED).count());
        assertEquals(2, types.stream().filter(type -> type == ActivityEventType.RETURN_TENDER_SELECTED).count());
        assertTrue(types.stream().noneMatch(type -> type == ActivityEventType.AUTHORIZATION_ATTEMPTED));
        assertEquals(0, transactions.findById(returnId).orElseThrow().getLines().get(0).getQuantity()
                .compareTo(BigDecimal.ONE));

        mockMvc.perform(post("/api/v1/returns")
                        .with(cashier())
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"originalTransactionId\":99999}"))
                .andExpect(status().isNotFound());
        assertEquals(types(returnId).size(), events.findWithin(cashier.getId(), null, null, null, null, null,
                EARLIEST, LATEST).size());
    }

    @Test
    void authorizationRetriesAndRejectionsStayDistinctFromADecision() throws Exception {
        long deniedId = readyReturn("DENY-SKU", null);
        mockMvc.perform(post("/api/v1/returns/" + deniedId + "/complete").with(cashier()).with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("DENIED"))
                .andExpect(jsonPath("$.assessment").value(nullValue()));
        mockMvc.perform(post("/api/v1/returns/" + deniedId + "/complete").with(cashier()).with(csrf()))
                .andExpect(status().isConflict());
        assertEquals(1, count(deniedId, ActivityEventType.AUTHORIZATION_ATTEMPTED));
        assertEquals(1, count(deniedId, ActivityEventType.AUTHORIZATION_DECIDED));
        assertEquals(ActivityOutcome.DENIED, one(deniedId, ActivityEventType.AUTHORIZATION_DECIDED).getOutcome());

        long reviewId = readyReturn("REVIEW-SKU", null);
        mockMvc.perform(post("/api/v1/returns/" + reviewId + "/complete").with(cashier()).with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PENDING_MANAGER"));
        Employee manager = employees.save(new Employee("manager", "hash", EmployeeRole.MANAGER));
        mockMvc.perform(post("/api/v1/returns/" + reviewId + "/manager-decisions")
                        .with(cashier())
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"decision\":\"APPROVE\",\"note\":\"note-secret-should-not-be-copied\"}"))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/v1/returns/" + reviewId + "/manager-decisions")
                        .with(user("manager").roles("MANAGER"))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"decision\":\"APPROVE\",\"note\":\"note-secret-should-not-be-copied\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("COMPLETED"))
                .andExpect(jsonPath("$.managerReview.decision").value("APPROVE"));
        mockMvc.perform(post("/api/v1/returns/" + reviewId + "/manager-decisions")
                        .with(user("manager").roles("MANAGER"))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"decision\":\"APPROVE\",\"note\":\"again\"}"))
                .andExpect(status().isConflict());
        ActivityEvent managerDecision = one(reviewId, ActivityEventType.MANAGER_DECIDED);
        assertEquals(ActivityOutcome.APPROVED, managerDecision.getOutcome());
        assertEquals(manager.getId(), managerDecision.getEmployee().getId());
        assertEquals(EmployeeRole.MANAGER, managerDecision.getEmployeeRole());
        assertEquals(cashier.getId(), managerDecision.getReturnEmployee().getId());
        assertEquals(EmployeeRole.CASHIER, managerDecision.getReturnEmployeeRole());
        assertFalse(managerDecision.getEvidence().contains("note-secret"));
        assertEquals(1, events.findWithin(cashier.getId(), null, reviewId, null,
                ActivityEventType.MANAGER_DECIDED, null, EARLIEST, LATEST).size());
        assertEquals(1, events.findWithin(manager.getId(), null, reviewId, null,
                ActivityEventType.MANAGER_DECIDED, ActivityOutcome.APPROVED, EARLIEST, LATEST).size());

        long deniedByManager = readyReturn("REVIEW-MGR", null);
        mockMvc.perform(post("/api/v1/returns/" + deniedByManager + "/complete").with(cashier()).with(csrf()))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/v1/returns/" + deniedByManager + "/manager-decisions")
                        .with(user("manager").roles("MANAGER"))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"decision\":\"DENY\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("DENIED"));
        assertEquals(ActivityOutcome.DENIED, one(deniedByManager, ActivityEventType.MANAGER_DECIDED).getOutcome());

        long outageId = readyReturn("OUTAGE-SKU", null);
        mockMvc.perform(post("/api/v1/returns/" + outageId + "/complete").with(cashier()).with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PENDING_MANAGER"))
                .andExpect(jsonPath("$.assessment.decision").value("MANAGER_REVIEW"))
                .andExpect(jsonPath("$.assessment.policyVersion").value("unscored"));
        ActivityEvent outage = one(outageId, ActivityEventType.AUTHORIZATION_DECIDED);
        assertEquals(ActivityOutcome.MANAGER_REVIEW, outage.getOutcome());
        assertTrue(outage.getEvidence().contains("AGENT_UNAVAILABLE"));
        assertTrue(outage.getEvidence().contains("unscored"));
        assertFalse(outage.getEvidence().contains("DO_NOT_COPY_DETAIL"));
        assertFalse(outage.getEvidence().contains("99"));

        long boomId = readyReturn("BOOM-SKU", null);
        mockMvc.perform(post("/api/v1/returns/" + boomId + "/complete").with(cashier()).with(csrf()))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.code").value("ROUTE_FAILED"))
                .andExpect(jsonPath("$.message").value("Tender authorization is unavailable"))
                .andExpect(content().string(not(containsString("4111111111111111"))));
        assertEquals(TransactionStatus.PENDING_AUTHORIZATION, transactions.findById(boomId).orElseThrow().getStatus());
        assertEquals(1, count(boomId, ActivityEventType.AUTHORIZATION_ATTEMPTED));
        assertEquals(1, count(boomId, ActivityEventType.AUTHORIZATION_FAILED));
        assertEquals(0, count(boomId, ActivityEventType.AUTHORIZATION_DECIDED));
        assertFalse(one(boomId, ActivityEventType.AUTHORIZATION_FAILED).getEvidence().contains("4111111111111111"));
        mockMvc.perform(post("/api/v1/returns/" + boomId + "/complete").with(cashier()).with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("COMPLETED"));
        assertEquals(1, count(boomId, ActivityEventType.AUTHORIZATION_ATTEMPTED));
        assertEquals(1, count(boomId, ActivityEventType.AUTHORIZATION_FAILED));
        assertEquals(1, count(boomId, ActivityEventType.AUTHORIZATION_DECIDED));

        long staleId = readyReturn("STALE-SKU", null);
        mockMvc.perform(post("/api/v1/returns/" + staleId + "/complete").with(cashier()).with(csrf()))
                .andExpect(status().isConflict());
        assertEquals(TransactionStatus.PENDING_AUTHORIZATION, transactions.findById(staleId).orElseThrow().getStatus());
        assertEquals(ActivityOutcome.REJECTED, one(staleId, ActivityEventType.AUTHORIZATION_REJECTED).getOutcome());
        assertTrue(one(staleId, ActivityEventType.AUTHORIZATION_REJECTED).getEvidence().contains("STALE"));
        assertEquals(0, count(staleId, ActivityEventType.AUTHORIZATION_DECIDED));
        mockMvc.perform(post("/api/v1/returns/" + staleId + "/complete").with(cashier()).with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("COMPLETED"));
        assertEquals(1, count(staleId, ActivityEventType.AUTHORIZATION_ATTEMPTED));
        assertEquals(1, count(staleId, ActivityEventType.AUTHORIZATION_REJECTED));
        assertEquals(1, count(staleId, ActivityEventType.AUTHORIZATION_DECIDED));

        long nullDecisionId = readyReturn("NULLDEC-SKU", null);
        mockMvc.perform(post("/api/v1/returns/" + nullDecisionId + "/complete").with(cashier()).with(csrf()))
                .andExpect(status().isConflict());
        assertEquals(TransactionStatus.PENDING_AUTHORIZATION,
                transactions.findById(nullDecisionId).orElseThrow().getStatus());
        assertEquals(0, count(nullDecisionId, ActivityEventType.AUTHORIZATION_DECIDED));
        assertEquals(1, count(nullDecisionId, ActivityEventType.AUTHORIZATION_FAILED));
    }

    @Test
    void aLostQuantityCheckRecordsRejectionWithoutSettlement() throws Exception {
        Product product = products.save(new Product("RACE-SKU", "Race", new BigDecimal("40.00")));
        Customer customer = customers.save(new Customer("Race", "race@example.com", "555-0140"));
        RetailTransaction sale = sale(customer, product, "1", "40.00", "001", "02");
        long otherId = openReturn(sale.getId());
        mockMvc.perform(post("/api/v1/returns/" + otherId + "/items")
                        .with(cashier())
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(item(sale.getLines().get(0).getId(), "1", "DEFECTIVE", "NEW")))
                .andExpect(status().isCreated());
        long returnId = readyReturn("RACE-TARGET", sale);
        mockMvc.perform(post("/api/v1/returns/" + returnId + "/complete").with(cashier()).with(csrf()))
                .andExpect(status().isConflict());

        RetailTransaction attempted = transactions.findById(returnId).orElseThrow();
        assertEquals(TransactionStatus.READY_FOR_TENDER, attempted.getStatus());
        assertEquals(TransactionStatus.COMPLETED, transactions.findById(otherId).orElseThrow().getStatus());
        assertEquals(1, count(returnId, ActivityEventType.AUTHORIZATION_REJECTED));
        assertEquals(0, count(returnId, ActivityEventType.AUTHORIZATION_DECIDED));
        assertTrue(one(returnId, ActivityEventType.AUTHORIZATION_REJECTED).getEvidence().contains("QUANTITY"));
        assertEquals(ActivityOutcome.REJECTED, one(returnId, ActivityEventType.AUTHORIZATION_REJECTED).getOutcome());
    }

    @Test
    void aMissingCustomerIsStoredOnTheEventAndIsNotGroupedWithAnotherCustomer() throws Exception {
        Product product = products.save(new Product("ANON-SKU", "Anon", new BigDecimal("10.00")));
        Customer known = customers.save(new Customer("Known", "known@example.com", "555-0111"));
        RetailTransaction anonymousSale = sale(null, product, "1", "10.00", "001", "02");
        long anonymousId = openReturn(anonymousSale.getId());
        RetailTransaction knownSale = sale(known, product, "1", "10.00", "001", "03");
        long knownId = openReturn(knownSale.getId());

        ActivityEvent anonymous = one(anonymousId, ActivityEventType.RETURN_OPENED);
        assertNull(anonymous.getCustomer());
        assertEquals(anonymousSale.getId(), anonymous.getOriginalSale().getId());
        assertEquals(1, events.findWithin(null, known.getId(), null, null, null, null, EARLIEST, LATEST).size());
        assertEquals(knownId, events.findWithin(null, known.getId(), null, null, null, null, EARLIEST, LATEST)
                .get(0).getReturnTransaction().getId());
    }

    @Test
    void removingTheLastItemRecordsTheRemovalAndNotATenderChoice() throws Exception {
        Product product = products.save(new Product("REMOVE-SKU", "Remove", new BigDecimal("10.00")));
        RetailTransaction sale = sale(null, product, "1", "10.00", "001", "02");
        long returnId = openReturn(sale.getId());
        MvcResult added = mockMvc.perform(post("/api/v1/returns/" + returnId + "/items")
                        .with(cashier())
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(item(sale.getLines().get(0).getId(), "1", "DAMAGED", "DAMAGED")))
                .andExpect(status().isCreated())
                .andReturn();
        Number lineId = com.jayway.jsonpath.JsonPath.read(added.getResponse().getContentAsString(), "$.returnItemId");
        mockMvc.perform(put("/api/v1/returns/" + returnId + "/tender")
                        .with(cashier())
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"tenderType\":\"CASH\"}"))
                .andExpect(status().isOk());
        mockMvc.perform(delete("/api/v1/returns/" + returnId + "/items/" + lineId.longValue())
                        .with(cashier())
                        .with(csrf()))
                .andExpect(status().isNoContent());

        ActivityEvent removed = one(returnId, ActivityEventType.RETURN_LINE_REMOVED);
        assertEquals(0, removed.getAmount().compareTo(new BigDecimal("0.00")));
        assertTrue(removed.getEvidence().contains("\"tenderCleared\":true"));
        assertTrue(removed.getEvidence().contains("\"sku\":\"REMOVE-SKU\""));
        assertEquals(1, count(returnId, ActivityEventType.RETURN_TENDER_SELECTED));
        assertEquals(TransactionStatus.IN_PROGRESS, transactions.findById(returnId).orElseThrow().getStatus());
    }

    private RetailTransaction sale(Customer customer, Product product, String quantity, String price,
                                   String storeId, String registerId) {
        RetailTransaction sale = new RetailTransaction(
                TransactionType.SALE, TransactionStatus.COMPLETED, storeId, registerId,
                LocalDate.of(2026, 10, 27), cashier);
        sale.setReceiptNumber("receipt-" + UUID.randomUUID());
        sale.setCustomer(customer);
        sale.addLine(new RetailTransactionLine(product, new BigDecimal(quantity), new BigDecimal(price)));
        return transactions.save(sale);
    }

    private long openReturn(long saleId) throws Exception {
        MvcResult created = mockMvc.perform(post("/api/v1/returns")
                        .with(cashier())
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"originalTransactionId\":" + saleId + "}"))
                .andExpect(status().isCreated())
                .andReturn();
        Number returnId = com.jayway.jsonpath.JsonPath.read(created.getResponse().getContentAsString(), "$.returnId");
        return returnId.longValue();
    }

    private long readyReturn(String sku, RetailTransaction existingSale) throws Exception {
        RetailTransaction sale = existingSale;
        if (sale == null) {
            Product product = products.save(new Product(sku, sku, new BigDecimal("40.00")));
            sale = sale(null, product, "1", "40.00", "001", "02");
        }
        long returnId = openReturn(sale.getId());
        mockMvc.perform(post("/api/v1/returns/" + returnId + "/items")
                        .with(cashier())
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(item(sale.getLines().get(0).getId(), "1", "DEFECTIVE", "OPENED")))
                .andExpect(status().isCreated());
        mockMvc.perform(put("/api/v1/returns/" + returnId + "/tender")
                        .with(cashier())
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"tenderType\":\"CASH\"}"))
                .andExpect(status().isOk());
        return returnId;
    }

    private List<ActivityEventType> types(long returnId) {
        return events.findByReturnTransactionIdOrderByOccurredAtAscIdAsc(returnId).stream()
                .map(ActivityEvent::getType)
                .toList();
    }

    private int count(long returnId, ActivityEventType type) {
        return (int) types(returnId).stream().filter(candidate -> candidate == type).count();
    }

    private ActivityEvent one(long returnId, ActivityEventType type) {
        return events.findByReturnTransactionIdOrderByOccurredAtAscIdAsc(returnId).stream()
                .filter(event -> event.getType() == type)
                .findFirst()
                .orElseThrow();
    }

    private static String joinedEvidence(List<ActivityEvent> recorded) {
        StringBuilder evidence = new StringBuilder();
        for (ActivityEvent event : recorded) {
            if (event.getEvidence() != null) {
                evidence.append(event.getEvidence());
            }
        }
        return evidence.toString();
    }

    private static String item(long saleLineId, String quantity, String reason, String condition) {
        return """
                {"originalSaleLineId":%d,"quantity":%s,"reasonCode":"%s","condition":"%s"}
                """.formatted(saleLineId, quantity, reason, condition);
    }

    private org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.UserRequestPostProcessor cashier() {
        return user("cashier").roles("CASHIER");
    }
}
