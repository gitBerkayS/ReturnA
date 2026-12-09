package com.returna.oraclepossim.web.returns;

import com.returna.oraclepossim.authorization.ReturnHistorySnapshot;
import com.returna.oraclepossim.model.activity.ActivityEvent;
import com.returna.oraclepossim.model.activity.ActivityEventType;
import com.returna.oraclepossim.model.activity.ActivityOutcome;
import com.returna.oraclepossim.model.catalog.Product;
import com.returna.oraclepossim.model.decision.RefundDecision;
import com.returna.oraclepossim.model.exposure.ExposureReservation;
import com.returna.oraclepossim.model.exposure.ReservationState;
import com.returna.oraclepossim.model.identity.Customer;
import com.returna.oraclepossim.model.identity.Employee;
import com.returna.oraclepossim.model.identity.EmployeeRole;
import com.returna.oraclepossim.model.restriction.OperationalRestriction;
import com.returna.oraclepossim.model.restriction.RestrictionScope;
import com.returna.oraclepossim.model.restriction.RestrictionState;
import com.returna.oraclepossim.model.transaction.RetailTransaction;
import com.returna.oraclepossim.model.transaction.RetailTransactionLine;
import com.returna.oraclepossim.model.transaction.TransactionStatus;
import com.returna.oraclepossim.model.transaction.TransactionType;
import com.returna.oraclepossim.repository.activity.ActivityEventRepository;
import com.returna.oraclepossim.repository.catalog.ProductRepository;
import com.returna.oraclepossim.repository.decision.RefundDecisionRepository;
import com.returna.oraclepossim.repository.exposure.ExposureReservationRepository;
import com.returna.oraclepossim.repository.identity.CustomerRepository;
import com.returna.oraclepossim.repository.identity.EmployeeRepository;
import com.returna.oraclepossim.repository.restriction.OperationalRestrictionRepository;
import com.returna.oraclepossim.repository.transaction.RetailTransactionRepository;
import com.returna.oraclepossim.service.behaviour.BehaviourFactsAssembler;
import com.returna.oraclepossim.service.behaviour.BehaviourInput;
import com.returna.oraclepossim.service.risk.ReturnHistoryAssembler;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.EnumSet;
import java.util.List;
import java.util.UUID;

import static org.hamcrest.Matchers.closeTo;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "spring.profiles.active=test",
        "possim.restriction.enforcement=enforce"
})
@AutoConfigureMockMvc
@Transactional
class CustomerAssociationTest {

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
    private RefundDecisionRepository decisions;

    @Autowired
    private OperationalRestrictionRepository restrictions;

    @Autowired
    private BehaviourFactsAssembler behaviourFacts;

    @Autowired
    private ReturnHistoryAssembler history;

    private Employee cashier;

    @BeforeEach
    void createCashier() {
        cashier = employees.save(new Employee("assoc-" + UUID.randomUUID(), "hash", EmployeeRole.CASHIER));
    }

    @Test
    void associatingAnExistingCustomerPreservesThePurchaserAndTheRefund() throws Exception {
        Customer purchaser = customer("Ada Lovelace");
        Customer returning = customer("Grace Hopper");
        RetailTransactionLine purchased = saleLine(purchaser, "2", "10.00");
        long returnId = createReturn(purchased.getTransaction().getId());
        Instant before = Instant.now().minusSeconds(1);

        mockMvc.perform(patch("/api/v1/returns/" + returnId)
                        .with(cashierUser())
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"returningCustomerId\":" + returning.getId() + "}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.returnId").value(returnId))
                .andExpect(jsonPath("$.originalTransactionId").value(purchased.getTransaction().getId()))
                .andExpect(jsonPath("$.originalPurchaserId").value(purchaser.getId()))
                .andExpect(jsonPath("$.returningCustomerId").value(returning.getId()))
                .andExpect(jsonPath("$.refundTotal", closeTo(0, 0.001)))
                .andExpect(jsonPath("$.status").value("IN_PROGRESS"));

        mockMvc.perform(post("/api/v1/returns/" + returnId + "/items")
                        .with(cashierUser())
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(item(purchased.getId(), "2", "CHANGED_MIND", "NEW")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.quantity").value(2))
                .andExpect(jsonPath("$.actualUnitPrice", closeTo(10, 0.001)))
                .andExpect(jsonPath("$.lineRefundAmount", closeTo(20, 0.001)));

        RetailTransaction stored = transactions.findById(returnId).orElseThrow();
        RetailTransaction sale = transactions.findById(purchased.getTransaction().getId()).orElseThrow();
        assertEquals(purchaser.getId(), sale.getCustomer().getId());
        assertEquals(purchaser.getId(), stored.getCustomer().getId());
        assertEquals(returning.getId(), stored.getReturningCustomer().getId());
        assertEquals(0, sale.getLines().get(0).getQuantity().compareTo(new BigDecimal("2")));
        assertEquals(0, sale.getLines().get(0).getActualUnitPrice().compareTo(new BigDecimal("10.00")));
        assertEquals(0, stored.getLines().get(0).getActualUnitPrice().compareTo(new BigDecimal("10.00")));
        assertEquals(0, stored.getLines().get(0).getQuantity().compareTo(new BigDecimal("2")));

        ActivityEvent recorded = association(returnId);
        assertEquals(ActivityOutcome.COMMITTED, recorded.getOutcome());
        assertEquals(cashier.getId(), recorded.getEmployee().getId());
        assertEquals(cashier.getUsername(), recorded.getEmployeeUsername());
        assertEquals(purchaser.getId(), recorded.getCustomer().getId());
        assertEquals(returnId, recorded.getReturnTransaction().getId());
        assertEquals(sale.getId(), recorded.getOriginalSale().getId());
        assertNotNull(recorded.getOccurredAt());
        assertTrue(!recorded.getOccurredAt().isBefore(before));
        assertEquals(evidence(returnId, sale.getId(), purchaser.getId(), null, returning.getId()), recorded.getEvidence());
        assertEquals(1, associations(returnId).size());
    }

    @Test
    void changingAndClearingRecordOnlyTheActualChange() throws Exception {
        Customer purchaser = customer("Ada Lovelace");
        Customer first = customer("Grace Hopper");
        Customer second = customer("Katherine Johnson");
        RetailTransactionLine purchased = saleLine(purchaser, "1", "25.00");
        long returnId = createReturn(purchased.getTransaction().getId());
        addItem(returnId, purchased.getId(), "1");

        associate(returnId, first.getId());
        associate(returnId, second.getId());
        mockMvc.perform(patch("/api/v1/returns/" + returnId)
                        .with(cashierUser())
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"returningCustomerId\":" + second.getId() + "}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.returningCustomerId").value(second.getId()))
                .andExpect(jsonPath("$.refundTotal", closeTo(25, 0.001)));
        assertEquals(2, associations(returnId).size());

        mockMvc.perform(patch("/api/v1/returns/" + returnId)
                        .with(cashierUser())
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"returningCustomerId\":null}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.originalPurchaserId").value(purchaser.getId()))
                .andExpect(jsonPath("$.returningCustomerId").value(org.hamcrest.Matchers.nullValue()))
                .andExpect(jsonPath("$.refundTotal", closeTo(25, 0.001)));
        mockMvc.perform(patch("/api/v1/returns/" + returnId)
                        .with(cashierUser())
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"returningCustomerId\":null}"))
                .andExpect(status().isOk());

        List<ActivityEvent> recorded = associations(returnId);
        assertEquals(3, recorded.size());
        assertEquals(evidence(returnId, purchased.getTransaction().getId(), purchaser.getId(), null, first.getId()),
                recorded.get(0).getEvidence());
        assertEquals(evidence(returnId, purchased.getTransaction().getId(), purchaser.getId(), first.getId(), second.getId()),
                recorded.get(1).getEvidence());
        assertEquals(evidence(returnId, purchased.getTransaction().getId(), purchaser.getId(), second.getId(), null),
                recorded.get(2).getEvidence());
        RetailTransaction stored = transactions.findById(returnId).orElseThrow();
        assertEquals(purchaser.getId(), stored.getCustomer().getId());
        assertNull(stored.getReturningCustomer());
        assertEquals(purchaser.getId(), stored.getOriginalTransaction().getCustomer().getId());
        assertEquals(0, stored.getLines().get(0).getActualUnitPrice().compareTo(new BigDecimal("25.00")));
    }

    @Test
    void anUnknownCustomerAndAClientPriceDoNotChangeTheReturn() throws Exception {
        Customer purchaser = customer("Ada Lovelace");
        RetailTransactionLine purchased = saleLine(purchaser, "1", "10.00");
        long returnId = createReturn(purchased.getTransaction().getId());

        mockMvc.perform(patch("/api/v1/returns/" + returnId)
                        .with(cashierUser())
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"returningCustomerId\":99999}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("Customer 99999 was not found"));
        mockMvc.perform(patch("/api/v1/returns/" + returnId)
                        .with(cashierUser())
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Provide a returning customer id, or null to clear it"));
        mockMvc.perform(patch("/api/v1/returns/" + returnId)
                        .with(cashierUser())
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"returningCustomerId\":" + purchaser.getId() + ",\"actualUnitPrice\":1.00}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(containsString("cannot be submitted by the client")));
        mockMvc.perform(patch("/api/v1/returns/" + returnId)
                        .with(cashierUser())
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"returningCustomerId\":" + purchaser.getId() + ",\"refundTotal\":1.00}"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(patch("/api/v1/returns/99999")
                        .with(cashierUser())
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"returningCustomerId\":" + purchaser.getId() + "}"))
                .andExpect(status().isNotFound());

        RetailTransaction stored = transactions.findById(returnId).orElseThrow();
        assertEquals(purchaser.getId(), stored.getCustomer().getId());
        assertNull(stored.getReturningCustomer());
        assertEquals(0, associations(returnId).size());
        assertEquals(purchaser.getId(), stored.getOriginalTransaction().getCustomer().getId());
    }

    @Test
    void authenticationIsRequiredAndAClientEventDoesNotAssociate() throws Exception {
        Customer purchaser = customer("Ada Lovelace");
        Customer returning = customer("Grace Hopper");
        RetailTransactionLine purchased = saleLine(purchaser, "1", "10.00");
        long returnId = createReturn(purchased.getTransaction().getId());

        mockMvc.perform(patch("/api/v1/returns/" + returnId)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"returningCustomerId\":" + returning.getId() + "}"))
                .andExpect(status().isUnauthorized())
                .andExpect(content().string(""));
        mockMvc.perform(patch("/api/v1/returns/" + returnId)
                        .with(cashierUser())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"returningCustomerId\":" + returning.getId() + "}"))
                .andExpect(status().isForbidden());

        mockMvc.perform(post("/api/v1/pos-events")
                        .with(cashierUser())
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(customerAttached(returning.getId(), returnId)))
                .andExpect(status().isCreated());

        RetailTransaction stored = transactions.findById(returnId).orElseThrow();
        assertEquals(purchaser.getId(), stored.getCustomer().getId());
        assertNull(stored.getReturningCustomer());
        assertEquals(0, associations(returnId).size());
        mockMvc.perform(get("/api/v1/customers/" + returning.getId() + "/activity").with(cashierUser()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(0));
    }

    @Test
    void aRestrictionOnEitherCustomerOrTheEmployeeBlocksTheChange() throws Exception {
        Customer purchaser = customer("Ada Lovelace");
        Customer returning = customer("Grace Hopper");
        Customer replacement = customer("Katherine Johnson");
        RetailTransactionLine purchased = saleLine(purchaser, "1", "10.00");
        long returnId = createReturn(purchased.getTransaction().getId());
        restrictions.save(restriction(RestrictionScope.CUSTOMER, purchaser.getId(), transactions.findById(returnId).orElseThrow()));

        mockMvc.perform(patch("/api/v1/returns/" + returnId)
                        .with(cashierUser())
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"returningCustomerId\":" + returning.getId() + "}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("SCOPE_RESTRICTED"))
                .andExpect(jsonPath("$.scope").value("CUSTOMER"));
        assertNull(transactions.findById(returnId).orElseThrow().getReturningCustomer());
        assertEquals(0, associations(returnId).size());

        restrictions.deleteAll();
        long proposed = createReturn(purchased.getTransaction().getId());
        restrictions.save(restriction(RestrictionScope.CUSTOMER, returning.getId(), transactions.findById(proposed).orElseThrow()));
        mockMvc.perform(patch("/api/v1/returns/" + proposed)
                        .with(cashierUser())
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"returningCustomerId\":" + returning.getId() + "}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("SCOPE_RESTRICTED"));
        assertNull(transactions.findById(proposed).orElseThrow().getReturningCustomer());

        restrictions.deleteAll();
        long employeeBlocked = createReturn(purchased.getTransaction().getId());
        restrictions.save(restriction(RestrictionScope.EMPLOYEE, cashier.getId(),
                transactions.findById(employeeBlocked).orElseThrow()));
        mockMvc.perform(patch("/api/v1/returns/" + employeeBlocked)
                        .with(cashierUser())
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"returningCustomerId\":" + replacement.getId() + "}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("SCOPE_RESTRICTED"))
                .andExpect(jsonPath("$.scope").value("EMPLOYEE"));
        assertEquals(purchaser.getId(), transactions.findById(employeeBlocked).orElseThrow().getCustomer().getId());
        assertEquals(0, associations(employeeBlocked).size());
    }

    @Test
    void clearingOrReplacingARestrictedCustomerDoesNotBypassTheBlock() throws Exception {
        Customer purchaser = customer("Ada Lovelace");
        Customer returning = customer("Grace Hopper");
        Customer replacement = customer("Katherine Johnson");
        RetailTransactionLine purchased = saleLine(purchaser, "1", "10.00");
        long returnId = createReturn(purchased.getTransaction().getId());
        addItem(returnId, purchased.getId(), "1");
        associate(returnId, returning.getId());
        selectCash(returnId);
        restrictions.save(restriction(RestrictionScope.CUSTOMER, returning.getId(), transactions.findById(returnId).orElseThrow()));

        mockMvc.perform(patch("/api/v1/returns/" + returnId)
                        .with(cashierUser())
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"returningCustomerId\":null}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("SCOPE_RESTRICTED"));
        mockMvc.perform(patch("/api/v1/returns/" + returnId)
                        .with(cashierUser())
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"returningCustomerId\":" + replacement.getId() + "}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("SCOPE_RESTRICTED"));
        assertEquals(returning.getId(), transactions.findById(returnId).orElseThrow().getReturningCustomer().getId());
        assertEquals(purchaser.getId(), transactions.findById(returnId).orElseThrow().getCustomer().getId());
        assertEquals(1, associations(returnId).size());

        mockMvc.perform(post("/api/v1/returns/" + returnId + "/complete")
                        .with(cashierUser())
                        .with(csrf()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("SCOPE_RESTRICTED"));
        assertTrue(reservations.findByReturnTransactionId(returnId).isEmpty());

        restrictions.deleteAll();
        restrictions.save(restriction(RestrictionScope.CUSTOMER, purchaser.getId(), transactions.findById(returnId).orElseThrow()));
        mockMvc.perform(post("/api/v1/returns/" + returnId + "/complete")
                        .with(cashierUser())
                        .with(csrf()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("SCOPE_RESTRICTED"));
        assertEquals(TransactionStatus.READY_FOR_TENDER, transactions.findById(returnId).orElseThrow().getStatus());
        assertTrue(reservations.findByReturnTransactionId(returnId).isEmpty());
    }

    @Test
    void associationStopsOnceAuthorizationOrAReservationHasStarted() throws Exception {
        Customer purchaser = customer("Ada Lovelace");
        Customer returning = customer("Grace Hopper");
        RetailTransactionLine purchased = saleLine(purchaser, "5", "10.00");
        for (TransactionStatus status : List.of(
                TransactionStatus.PENDING_AUTHORIZATION,
                TransactionStatus.PENDING_MANAGER,
                TransactionStatus.COMPLETED,
                TransactionStatus.DENIED,
                TransactionStatus.CANCELLED)) {
            long returnId = createReturn(purchased.getTransaction().getId());
            RetailTransaction returnTx = transactions.findById(returnId).orElseThrow();
            returnTx.setStatus(status);
            mockMvc.perform(patch("/api/v1/returns/" + returnId)
                            .with(cashierUser())
                            .with(csrf())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"returningCustomerId\":" + returning.getId() + "}"))
                    .andExpect(status().isConflict());
            assertNull(transactions.findById(returnId).orElseThrow().getReturningCustomer());
        }

        long reservedId = createReturn(purchased.getTransaction().getId());
        addItem(reservedId, purchased.getId(), "1");
        reservations.save(new ExposureReservation(
                transactions.findById(reservedId).orElseThrow(),
                new BigDecimal("10.00"),
                "CAD",
                Instant.parse("2026-12-01T00:00:00Z"),
                "returna-exposure-v1",
                new BigDecimal("1000.00"),
                new BigDecimal("2000.00")));
        mockMvc.perform(patch("/api/v1/returns/" + reservedId)
                        .with(cashierUser())
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"returningCustomerId\":" + returning.getId() + "}"))
                .andExpect(status().isConflict());
        reservations.findByReturnTransactionId(reservedId).orElseThrow().release(Instant.parse("2026-12-01T00:01:00Z"));
        associate(reservedId, returning.getId());
        assertEquals(returning.getId(), transactions.findById(reservedId).orElseThrow().getReturningCustomer().getId());

        long completedId = createReturn(purchased.getTransaction().getId());
        addItem(completedId, purchased.getId(), "1");
        selectCash(completedId);
        mockMvc.perform(post("/api/v1/returns/" + completedId + "/complete")
                        .with(cashierUser())
                        .with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("COMPLETED"));
        mockMvc.perform(patch("/api/v1/returns/" + completedId)
                        .with(cashierUser())
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"returningCustomerId\":" + returning.getId() + "}"))
                .andExpect(status().isConflict());
        assertNull(transactions.findById(completedId).orElseThrow().getReturningCustomer());
    }

    @Test
    void historyAndExposureStayWithThePurchaser() throws Exception {
        Customer purchaser = customer("Ada Lovelace");
        Customer returning = customer("Grace Hopper");
        RetailTransactionLine otherPurchase = saleLine(returning, "1", "8.00");
        long otherReturnId = createReturn(otherPurchase.getTransaction().getId());
        addItem(otherReturnId, otherPurchase.getId(), "1");
        selectCash(otherReturnId);
        mockMvc.perform(post("/api/v1/returns/" + otherReturnId + "/complete")
                        .with(cashierUser())
                        .with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("COMPLETED"));

        RetailTransactionLine purchased = saleLine(purchaser, "1", "15.00");
        long returnId = createReturn(purchased.getTransaction().getId());
        addItem(returnId, purchased.getId(), "1");
        associate(returnId, returning.getId());
        selectCash(returnId);

        mockMvc.perform(get("/api/v1/customers/" + purchaser.getId() + "/purchases").with(cashierUser()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(1))
                .andExpect(jsonPath("$.items[0].transactionId").value(purchased.getTransaction().getId()))
                .andExpect(jsonPath("$.items[0].actualUnitPrice", closeTo(15, 0.001)))
                .andExpect(jsonPath("$.items[0].returns[0].returnId").value(returnId));
        mockMvc.perform(get("/api/v1/customers/" + returning.getId() + "/purchases").with(cashierUser()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(1))
                .andExpect(jsonPath("$.items[0].transactionId").value(otherPurchase.getTransaction().getId()));
        mockMvc.perform(get("/api/v1/customers/" + purchaser.getId() + "/transactions").with(cashierUser()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(2));
        mockMvc.perform(get("/api/v1/customers/" + returning.getId() + "/transactions").with(cashierUser()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(2))
                .andExpect(jsonPath("$.items[?(@.transactionId == " + returnId + ")]").isEmpty());
        mockMvc.perform(get("/api/v1/customers/" + purchaser.getId() + "/activity").with(cashierUser()))
                .andExpect(status().isOk())
                .andExpect(jsonPath(
                        "$.items[?(@.type == 'RETURN_CUSTOMER_ASSOCIATED' && @.returnId == " + returnId
                                + " && @.saleId == " + purchased.getTransaction().getId() + ")].authoritative",
                        hasItem(true)));
        mockMvc.perform(get("/api/v1/customers/" + returning.getId() + "/activity").with(cashierUser()))
                .andExpect(status().isOk())
                .andExpect(content().string(not(containsString("RETURN_CUSTOMER_ASSOCIATED"))));

        mockMvc.perform(post("/api/v1/returns/" + returnId + "/complete")
                        .with(cashierUser())
                        .with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("COMPLETED"))
                .andExpect(jsonPath("$.originalPurchaserId").value(purchaser.getId()))
                .andExpect(jsonPath("$.returningCustomerId").value(returning.getId()))
                .andExpect(jsonPath("$.refundTotal", closeTo(15, 0.001)));

        RetailTransaction stored = transactions.findById(returnId).orElseThrow();
        assertEquals(purchaser.getId(), stored.getCustomer().getId());
        assertEquals(returning.getId(), stored.getReturningCustomer().getId());
        RefundDecision decision = decisions.findByReturnTransactionId(returnId).orElseThrow();
        assertEquals(purchaser.getId(), decision.getCustomerId());
        assertTrue(reservations.findForCustomer(purchaser.getId(), EnumSet.of(ReservationState.SETTLED)).stream()
                .anyMatch(row -> row.getReturnTransaction().getId().equals(returnId)));
        assertTrue(reservations.findForCustomer(returning.getId(), EnumSet.allOf(ReservationState.class)).stream()
                .noneMatch(row -> row.getReturnTransaction().getId().equals(returnId)));
        BehaviourInput facts = behaviourFacts.assemble(stored, Instant.now(), ZoneOffset.UTC);
        assertEquals(purchaser.getId(), facts.customerId());
        BehaviourInput.Attempt attempt = facts.attempts().stream()
                .filter(candidate -> candidate.returnId() == returnId)
                .findFirst()
                .orElseThrow();
        assertEquals(purchaser.getId(), attempt.customerId());
        ReturnHistorySnapshot snapshot = history.snapshot(stored);
        assertEquals(0, snapshot.customerPriorRefundCount());
        assertEquals(0, snapshot.customerCompletedReturnCount90d());
    }

    @Test
    void anAnonymousSaleCanNameAReturningCustomerWithoutGainingAPurchaser() throws Exception {
        Customer returning = customer("Grace Hopper");
        RetailTransactionLine purchased = saleLine(null, "1", "12.00");
        long returnId = createReturn(purchased.getTransaction().getId());
        addItem(returnId, purchased.getId(), "1");
        associate(returnId, returning.getId());
        selectCash(returnId);
        mockMvc.perform(post("/api/v1/returns/" + returnId + "/complete")
                        .with(cashierUser())
                        .with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.originalPurchaserId").value(org.hamcrest.Matchers.nullValue()))
                .andExpect(jsonPath("$.returningCustomerId").value(returning.getId()))
                .andExpect(jsonPath("$.refundTotal", closeTo(12, 0.001)));

        RetailTransaction stored = transactions.findById(returnId).orElseThrow();
        assertNull(stored.getCustomer());
        assertNull(stored.getOriginalTransaction().getCustomer());
        assertEquals(returning.getId(), stored.getReturningCustomer().getId());
        assertNull(decisions.findByReturnTransactionId(returnId).orElseThrow().getCustomerId());
        assertTrue(reservations.findForCustomer(returning.getId(), EnumSet.allOf(ReservationState.class)).isEmpty());
        assertNull(behaviourFacts.assemble(stored, Instant.now(), ZoneOffset.UTC).customerId());
        mockMvc.perform(get("/api/v1/customers/" + returning.getId() + "/transactions").with(cashierUser()))
                .andExpect(jsonPath("$.total").value(0));
        mockMvc.perform(get("/api/v1/customers/" + returning.getId() + "/purchases").with(cashierUser()))
                .andExpect(jsonPath("$.total").value(0));
        ActivityEvent recorded = association(returnId);
        assertNull(recorded.getCustomer());
        assertEquals(evidence(returnId, purchased.getTransaction().getId(), null, null, returning.getId()),
                recorded.getEvidence());
    }

    private void associate(long returnId, long customerId) throws Exception {
        mockMvc.perform(patch("/api/v1/returns/" + returnId)
                        .with(cashierUser())
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"returningCustomerId\":" + customerId + "}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.returningCustomerId").value(customerId));
    }

    private void addItem(long returnId, long saleLineId, String quantity) throws Exception {
        mockMvc.perform(post("/api/v1/returns/" + returnId + "/items")
                        .with(cashierUser())
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(item(saleLineId, quantity, "DEFECTIVE", "NEW")))
                .andExpect(status().isCreated());
    }

    private void selectCash(long returnId) throws Exception {
        mockMvc.perform(put("/api/v1/returns/" + returnId + "/tender")
                        .with(cashierUser())
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"tenderType\":\"CASH\"}"))
                .andExpect(status().isOk());
    }

    private long createReturn(long saleId) throws Exception {
        MvcResult created = mockMvc.perform(post("/api/v1/returns")
                        .with(cashierUser())
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"originalTransactionId\":" + saleId + "}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.returningCustomerId").value(org.hamcrest.Matchers.nullValue()))
                .andReturn();
        Number returnId = com.jayway.jsonpath.JsonPath.read(created.getResponse().getContentAsString(), "$.returnId");
        return returnId.longValue();
    }

    private RetailTransactionLine saleLine(Customer customer, String quantity, String paid) {
        String suffix = UUID.randomUUID().toString();
        Product product = products.save(new Product("ASSOC-" + suffix, "Item", new BigDecimal(paid)));
        RetailTransaction sale = new RetailTransaction(
                TransactionType.SALE,
                TransactionStatus.COMPLETED,
                "001",
                "02",
                LocalDate.of(2026, 10, 27),
                cashier);
        sale.setReceiptNumber("ASSOC-" + suffix);
        sale.setCustomer(customer);
        RetailTransactionLine line = new RetailTransactionLine(product, new BigDecimal(quantity), new BigDecimal(paid));
        sale.addLine(line);
        transactions.save(sale);
        return line;
    }

    private Customer customer(String name) {
        String suffix = UUID.randomUUID().toString();
        return customers.save(new Customer(name, suffix + "@example.com", suffix.substring(0, 12)));
    }

    private List<ActivityEvent> associations(long returnId) {
        return events.findByReturnTransactionIdOrderByOccurredAtAscIdAsc(returnId).stream()
                .filter(event -> event.getType() == ActivityEventType.RETURN_CUSTOMER_ASSOCIATED)
                .toList();
    }

    private ActivityEvent association(long returnId) {
        List<ActivityEvent> recorded = associations(returnId);
        assertEquals(1, recorded.size());
        return recorded.get(0);
    }

    private OperationalRestriction restriction(RestrictionScope scope, long subjectId, RetailTransaction returnTx) {
        return new OperationalRestriction(
                scope,
                subjectId,
                "BEHAVIOUR_MANAGER_THRESHOLD",
                returnTx,
                null,
                88,
                "BAND",
                new BigDecimal("10.00"),
                new BigDecimal("1000.00"),
                false,
                "CAD",
                "returna-behaviour-v1.1",
                "returna-exposure-v1",
                "returna-restriction-v1",
                8,
                70,
                Instant.parse("2026-12-01T00:00:00Z"));
    }

    private static String evidence(long returnId, long saleId, Long purchaserId, Long previousId, Long returningId) {
        return "{\"returnId\":" + returnId
                + ",\"saleId\":" + saleId
                + ",\"originalPurchaserId\":" + jsonId(purchaserId)
                + ",\"previousReturningCustomerId\":" + jsonId(previousId)
                + ",\"returningCustomerId\":" + jsonId(returningId)
                + "}";
    }

    private static String jsonId(Long id) {
        return id == null ? "null" : Long.toString(id);
    }

    private static String item(long saleLineId, String quantity, String reason, String condition) {
        return """
                {"originalSaleLineId":%d,"quantity":%s,"reasonCode":"%s","condition":"%s"}
                """.formatted(saleLineId, quantity, reason, condition);
    }

    private static String customerAttached(long customerId, long returnId) {
        return """
                {"events":[{
                  "event":"customer_attached",
                  "eventId":"%s",
                  "occurredAt":"2026-12-08T18:02:11.430Z",
                  "sequence":12,
                  "returnSessionId":"rs-4",
                  "returnSequence":3,
                  "transactionId":"1042-3-20261208-441",
                  "operatorId":"2001",
                  "approvingUserId":null,
                  "actor":{"id":null,"role":"cashier","identitySource":"demo-placeholder-not-authenticated"},
                  "register":{
                    "organizationId":"1","storeId":"1042","workstationId":"3",
                    "businessDate":"2026-12-08","tillId":"3","transSeq":441
                  },
                  "intent":{"action":"RECORDED","entryMethod":"selected"},
                  "screen":"return",
                  "source":"pos",
                  "details":{"customerId":"%d"},
                  "persisted":true,
                  "returnId":%d
                }]}
                """.formatted(UUID.randomUUID(), customerId, returnId);
    }

    private org.springframework.test.web.servlet.request.RequestPostProcessor cashierUser() {
        return user(cashier.getUsername()).roles("CASHIER");
    }
}
