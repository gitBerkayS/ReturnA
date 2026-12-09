package com.returna.oraclepossim.web.returns;

import com.returna.oraclepossim.model.activity.ActivityEvent;
import com.returna.oraclepossim.model.activity.ActivityEventType;
import com.returna.oraclepossim.model.behaviour.BehaviourContribution;
import com.returna.oraclepossim.model.behaviour.BehaviourEvaluation;
import com.returna.oraclepossim.model.catalog.Product;
import com.returna.oraclepossim.model.exposure.ReservationState;
import com.returna.oraclepossim.model.identity.Customer;
import com.returna.oraclepossim.model.identity.Employee;
import com.returna.oraclepossim.model.identity.EmployeeRole;
import com.returna.oraclepossim.model.transaction.PriceSource;
import com.returna.oraclepossim.model.transaction.PurchaseVerification;
import com.returna.oraclepossim.model.transaction.RetailTransaction;
import com.returna.oraclepossim.model.transaction.RetailTransactionLine;
import com.returna.oraclepossim.model.transaction.ReturnBasis;
import com.returna.oraclepossim.model.transaction.TransactionStatus;
import com.returna.oraclepossim.model.transaction.TransactionType;
import com.returna.oraclepossim.repository.activity.ActivityEventRepository;
import com.returna.oraclepossim.repository.behaviour.BehaviourEvaluationRepository;
import com.returna.oraclepossim.repository.catalog.ProductRepository;
import com.returna.oraclepossim.repository.exposure.ExposureReservationRepository;
import com.returna.oraclepossim.repository.identity.CustomerRepository;
import com.returna.oraclepossim.repository.identity.EmployeeRepository;
import com.returna.oraclepossim.repository.posevent.PosEventRepository;
import com.returna.oraclepossim.repository.transaction.RetailTransactionRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.EnumSet;
import java.util.UUID;

import static org.hamcrest.Matchers.closeTo;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.nullValue;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "spring.profiles.active=test",
        "spring.datasource.url=jdbc:h2:mem:blind-return;DB_CLOSE_DELAY=-1",
        "possim.behaviour.enforcement=shadow",
        "possim.restriction.enforcement=off",
        "possim.tender.authorization-route=local"
})
@AutoConfigureMockMvc
class BlindReturnTest {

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
    private ActivityEventRepository activity;

    @Autowired
    private BehaviourEvaluationRepository behaviour;

    @Autowired
    private PosEventRepository posEvents;

    @Autowired
    private PlatformTransactionManager transactionManager;

    private Employee cashier;
    private Employee manager;
    private Customer customer;

    @BeforeEach
    void setUp() {
        cashier = employees.save(new Employee("cashier-" + token(), "hash", EmployeeRole.CASHIER));
        manager = employees.save(new Employee("manager-" + token(), "hash", EmployeeRole.MANAGER));
        customer = customers.save(new Customer("Ada " + token(), token() + "@example.com", "p" + token()));
    }

    @Test
    void anExistingCustomerCanOpenABlindReturnWithoutASale() throws Exception {
        MvcResult created = mockMvc.perform(post("/api/v1/returns")
                        .with(cashierUser())
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(blind(customer.getId())))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("IN_PROGRESS"))
                .andExpect(jsonPath("$.type").value("RETURN"))
                .andExpect(jsonPath("$.returnBasis").value("BLIND"))
                .andExpect(jsonPath("$.purchaseVerification").value("UNAVAILABLE"))
                .andExpect(jsonPath("$.originalTransactionId").value(nullValue()))
                .andExpect(jsonPath("$.originalPurchaserId").value(nullValue()))
                .andExpect(jsonPath("$.returningCustomerId").value(customer.getId()))
                .andExpect(jsonPath("$.refundTotal").value(closeTo(0, 0.001)))
                .andReturn();
        long returnId = id(created, "$.returnId");
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            RetailTransaction stored = transactions.findById(returnId).orElseThrow();
            assertEquals(ReturnBasis.BLIND, stored.getReturnBasis());
            assertEquals(PurchaseVerification.UNAVAILABLE, stored.getPurchaseVerification());
            assertNull(stored.getOriginalTransaction());
            assertEquals(customer.getId(), stored.getCustomer().getId());
            assertEquals(customer.getId(), stored.getReturningCustomer().getId());
            assertEquals(cashier.getId(), stored.getEmployee().getId());
            assertEquals("001", stored.getStoreId());
            assertEquals("02", stored.getRegisterId());
            assertEquals(LocalDate.now(), stored.getBusinessDate());
            ActivityEvent opened = activity.findByReturnTransactionIdIn(java.util.List.of(returnId)).stream()
                    .filter(event -> event.getType() == ActivityEventType.RETURN_OPENED)
                    .findFirst()
                    .orElseThrow();
            assertEquals(customer.getId(), opened.getCustomer().getId());
            assertNull(opened.getOriginalSale());
            assertTrue(opened.getEvidence().contains("\"returnBasis\":\"BLIND\""));
            assertTrue(opened.getEvidence().contains("\"purchaseVerification\":\"UNAVAILABLE\""));
            assertFalse(opened.getEvidence().contains("FRAUD"));
        });
    }

    @Test
    void aMissingOrUnknownCustomerIsRejectedAndASaleIsNotInvented() throws Exception {
        long before = returnCount();
        mockMvc.perform(post("/api/v1/returns")
                        .with(cashierUser())
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"returnBasis":"BLIND","storeId":"001","registerId":"02"}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("An existing customer is required for a blind return"));
        mockMvc.perform(post("/api/v1/returns")
                        .with(cashierUser())
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"returnBasis":"BLIND","customerId":999999,"storeId":"001","registerId":"02"}
                                """))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("Customer 999999 was not found"));
        mockMvc.perform(post("/api/v1/returns")
                        .with(cashierUser())
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"returnBasis":"BLIND","customerId":%d,"originalTransactionId":1,"storeId":"001","registerId":"02"}
                                """.formatted(customer.getId())))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("A blind return cannot be linked to an original sale"));
        assertEquals(before, returnCount());
    }

    @Test
    void theServerPricesACatalogueProductAndIgnoresAClientPrice() throws Exception {
        Product bottle = products.save(new Product(sku(), "Water Bottle", new BigDecimal("12.50")));
        long returnId = open();
        mockMvc.perform(post("/api/v1/returns/" + returnId + "/items")
                        .with(cashierUser())
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(item(bottle.getSku(), "1", "12.50", "99.99")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("cannot be submitted by the client")));
        new TransactionTemplate(transactionManager).executeWithoutResult(status ->
                assertTrue(transactions.findById(returnId).orElseThrow().getLines().isEmpty()));

        mockMvc.perform(post("/api/v1/returns/" + returnId + "/items")
                        .with(cashierUser())
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(item(bottle.getSku(), "1", null, null)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.sku").value(bottle.getSku()))
                .andExpect(jsonPath("$.originalSaleLineId").value(nullValue()))
                .andExpect(jsonPath("$.priceSource").value("CATALOGUE_REFERENCE"))
                .andExpect(jsonPath("$.actualUnitPrice").value(closeTo(12.50, 0.001)))
                .andExpect(jsonPath("$.lineRefundAmount").value(closeTo(12.50, 0.001)));

        bottle.setCurrentPrice(new BigDecimal("1.00"));
        products.save(bottle);
        mockMvc.perform(patch("/api/v1/returns/" + returnId + "/items/" + lineId(returnId))
                        .with(cashierUser())
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"quantity\":2}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.actualUnitPrice").value(closeTo(12.50, 0.001)))
                .andExpect(jsonPath("$.lineRefundAmount").value(closeTo(25.00, 0.001)));
        mockMvc.perform(get("/api/v1/returns/" + returnId).with(cashierUser()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.refundTotal").value(closeTo(25.00, 0.001)))
                .andExpect(jsonPath("$.status").value("READY_FOR_TENDER"));

        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            RetailTransactionLine line = transactions.findById(returnId).orElseThrow().getLines().get(0);
            assertEquals(PriceSource.CATALOGUE_REFERENCE, line.getPriceSource());
            assertNull(line.getOriginalSaleLine());
            assertEquals(0, line.getActualUnitPrice().compareTo(new BigDecimal("12.5000")));
            ActivityEvent added = activity.findByReturnTransactionIdIn(java.util.List.of(returnId)).stream()
                    .filter(event -> event.getType() == ActivityEventType.RETURN_LINE_ADDED)
                    .findFirst()
                    .orElseThrow();
            assertTrue(added.getEvidence().contains("\"priceSource\":\"CATALOGUE_REFERENCE\""));
            assertTrue(added.getEvidence().contains("\"unitPrice\":\"12.50\""));
            assertFalse(added.getEvidence().contains("99.99"));
        });
    }

    @Test
    void aProductWithoutAnEligiblePriceOrOutsideTheBlindLimitsIsRejected() throws Exception {
        Product priced = products.save(new Product(sku(), "Shoes", new BigDecimal("89.99")));
        Product free = products.save(new Product(sku(), "Free", BigDecimal.ZERO));
        Product headphones = products.save(new Product(sku(), "Headphones", new BigDecimal("349.99")));
        long returnId = open();
        mockMvc.perform(post("/api/v1/returns/" + returnId + "/items")
                        .with(cashierUser())
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(item("MISSING-" + token(), "1", null, null)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("was not found")));
        mockMvc.perform(post("/api/v1/returns/" + returnId + "/items")
                        .with(cashierUser())
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(item(free.getSku(), "1", null, null)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("no eligible catalogue reference price")));
        mockMvc.perform(post("/api/v1/returns/" + returnId + "/items")
                        .with(cashierUser())
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(item(headphones.getSku(), "1", null, null)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Blind return total cannot exceed 200.00"));
        mockMvc.perform(post("/api/v1/returns/" + returnId + "/items")
                        .with(cashierUser())
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(item(priced.getSku(), "3", null, null)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Blind return quantity cannot exceed 2"));
        mockMvc.perform(post("/api/v1/returns/" + returnId + "/items")
                        .with(cashierUser())
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"originalSaleLineId":1,"sku":"%s","quantity":1,"reasonCode":"CHANGED_MIND","condition":"NEW"}
                                """.formatted(priced.getSku())))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("A blind return item cannot reference a sale line"));
        mockMvc.perform(post("/api/v1/returns/" + returnId + "/items")
                        .with(cashierUser())
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(item(priced.getSku(), "2", null, null)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.lineRefundAmount").value(closeTo(179.98, 0.001)));
        mockMvc.perform(post("/api/v1/returns/" + returnId + "/items")
                        .with(cashierUser())
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(item(priced.getSku(), "1", null, null)))
                .andExpect(status().isConflict());
        long line = lineId(returnId);
        mockMvc.perform(delete("/api/v1/returns/" + returnId + "/items/" + line)
                        .with(cashierUser())
                        .with(csrf()))
                .andExpect(status().isNoContent());
        mockMvc.perform(get("/api/v1/returns/" + returnId).with(cashierUser()))
                .andExpect(jsonPath("$.status").value("IN_PROGRESS"))
                .andExpect(jsonPath("$.items").isEmpty());
    }

    @Test
    void settlementRequiresManagerReviewAndStoreCreditAndKeepsTheSnapshot() throws Exception {
        Product bottle = products.save(new Product(sku(), "Water Bottle", new BigDecimal("12.50")));
        long returnId = open();
        add(returnId, bottle.getSku(), "1");
        mockMvc.perform(put("/api/v1/returns/" + returnId + "/tender")
                        .with(cashierUser())
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"tenderType\":\"CASH\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("A blind return can only be refunded as store credit"));
        mockMvc.perform(put("/api/v1/returns/" + returnId + "/tender")
                        .with(cashierUser())
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"tenderType\":\"ORIGINAL_CARD\"}"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(put("/api/v1/returns/" + returnId + "/tender")
                        .with(cashierUser())
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"tenderType\":\"STORE_CREDIT\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tender.tenderType").value("STORE_CREDIT"))
                .andExpect(jsonPath("$.tender.amount").value(closeTo(12.50, 0.001)));

        bottle.setCurrentPrice(new BigDecimal("40.00"));
        products.save(bottle);
        mockMvc.perform(post("/api/v1/returns/" + returnId + "/complete")
                        .with(cashierUser())
                        .with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PENDING_MANAGER"))
                .andExpect(jsonPath("$.refundTotal").value(closeTo(12.50, 0.001)))
                .andExpect(jsonPath("$.decision.outcome").value("MANAGER_REVIEW"))
                .andExpect(jsonPath("$.decision.governingReason").value("BLIND_RETURN_REVIEW"))
                .andExpect(jsonPath("$.decision.managerReviewRequired").value(true))
                .andExpect(jsonPath("$.decision.reasonCodes", hasItem("BLIND_RETURN_REVIEW")))
                .andExpect(jsonPath("$.decision.reasonCodes", hasItem("ROUTE_APPROVE")))
                .andExpect(jsonPath("$.decision.behaviourApplied").value(false));
        mockMvc.perform(post("/api/v1/returns/" + returnId + "/complete")
                        .with(cashierUser())
                        .with(csrf()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("Return is waiting for manager review"));
        mockMvc.perform(post("/api/v1/returns/" + returnId + "/manager-decisions")
                        .with(cashierUser())
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"decision\":\"APPROVE\"}"))
                .andExpect(status().isForbidden());

        Product ownBottle = products.save(new Product(sku(), "Own Bottle", new BigDecimal("12.50")));
        MvcResult ownCreated = mockMvc.perform(post("/api/v1/returns")
                        .with(managerUser())
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(blind(customer.getId())))
                .andExpect(status().isCreated())
                .andReturn();
        long ownId = id(ownCreated, "$.returnId");
        mockMvc.perform(post("/api/v1/returns/" + ownId + "/items")
                        .with(managerUser())
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(item(ownBottle.getSku(), "1", null, null)))
                .andExpect(status().isCreated());
        mockMvc.perform(put("/api/v1/returns/" + ownId + "/tender")
                        .with(managerUser())
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"tenderType\":\"STORE_CREDIT\"}"))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/v1/returns/" + ownId + "/complete")
                        .with(managerUser())
                        .with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PENDING_MANAGER"));
        mockMvc.perform(post("/api/v1/returns/" + ownId + "/manager-decisions")
                        .with(managerUser())
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"decision\":\"APPROVE\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("A manager cannot approve a return they opened"));

        mockMvc.perform(post("/api/v1/returns/" + returnId + "/manager-decisions")
                        .with(managerUser())
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"decision\":\"APPROVE\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("COMPLETED"))
                .andExpect(jsonPath("$.refundTotal").value(closeTo(12.50, 0.001)))
                .andExpect(jsonPath("$.tender.amount").value(closeTo(12.50, 0.001)));
        mockMvc.perform(post("/api/v1/returns/" + returnId + "/manager-decisions")
                        .with(managerUser())
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"decision\":\"APPROVE\"}"))
                .andExpect(status().isConflict());

        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            RetailTransaction stored = transactions.findById(returnId).orElseThrow();
            assertEquals(TransactionStatus.COMPLETED, stored.getStatus());
            assertEquals(0, stored.getLines().get(0).getActualUnitPrice().compareTo(new BigDecimal("12.5000")));
            assertEquals(ReservationState.SETTLED, reservations.findByReturnTransactionId(returnId).orElseThrow().getState());
            assertEquals(0, reservations.findByReturnTransactionId(returnId).orElseThrow().getAmount()
                    .compareTo(new BigDecimal("12.50")));
            assertTrue(reservations.findForCustomer(customer.getId(), EnumSet.of(ReservationState.SETTLED)).stream()
                    .anyMatch(row -> row.getReturnTransaction().getId().equals(returnId)));
            assertTrue(reservations.findForEmployee(cashier.getId(), EnumSet.of(ReservationState.SETTLED)).stream()
                    .anyMatch(row -> row.getReturnTransaction().getId().equals(returnId)));
            BehaviourEvaluation scored = behaviour.findByReturnTransactionIdOrderByIdAsc(returnId).stream()
                    .findFirst()
                    .orElseThrow();
            assertEquals(customer.getId(), scored.getCustomerId());
            for (BehaviourContribution contribution : scored.getContributions()) {
                assertFalse(contribution.getAnomalyId().contains("BLIND"));
                assertFalse(contribution.getAnomalyId().equals("TX_NO_CUSTOMER"));
                assertFalse(contribution.getAnomalyId().equals("TX_SHORT_WINDOW_OPENED"));
                assertFalse(contribution.getAnomalyId().equals("TENDER_DIVERGENCE"));
            }
        });
    }

    @Test
    void theCustomerCannotBeReassignedAndHistoryDoesNotShowAPurchase() throws Exception {
        Product bottle = products.save(new Product(sku(), "Water Bottle", new BigDecimal("12.50")));
        Customer other = customers.save(new Customer("Grace " + token(), token() + "@example.com", "q" + token()));
        long returnId = open();
        add(returnId, bottle.getSku(), "1");
        mockMvc.perform(patch("/api/v1/returns/" + returnId)
                        .with(cashierUser())
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"returningCustomerId\":" + other.getId() + "}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("The customer on a blind return is fixed when the return is opened"));
        mockMvc.perform(patch("/api/v1/returns/" + returnId)
                        .with(cashierUser())
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"returningCustomerId\":null}"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(patch("/api/v1/returns/" + returnId)
                        .with(cashierUser())
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"returningCustomerId\":" + customer.getId() + "}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.returningCustomerId").value(customer.getId()));

        tender(returnId);
        mockMvc.perform(post("/api/v1/returns/" + returnId + "/complete").with(cashierUser()).with(csrf()))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/v1/returns/" + returnId + "/manager-decisions")
                        .with(managerUser())
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"decision\":\"APPROVE\"}"))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/v1/customers/" + customer.getId() + "/purchases").with(cashierUser()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items").isEmpty());
        mockMvc.perform(get("/api/v1/customers/" + customer.getId() + "/transactions").with(cashierUser()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].transactionId").value(returnId))
                .andExpect(jsonPath("$.items[0].type").value("RETURN"))
                .andExpect(jsonPath("$.items[0].originalTransactionId").value(nullValue()))
                .andExpect(jsonPath("$.items[0].items[0].originalSaleLineId").value(nullValue()))
                .andExpect(jsonPath("$.items[0].items[0].actualUnitPrice").value(closeTo(12.50, 0.001)));
        mockMvc.perform(get("/api/v1/customers/" + other.getId() + "/transactions").with(cashierUser()))
                .andExpect(jsonPath("$.items").isEmpty());
        mockMvc.perform(get("/api/v1/customers/" + customer.getId() + "/activity").with(cashierUser()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[?(@.type == 'RETURN_OPENED')].authoritative").value(hasItem(true)))
                .andExpect(jsonPath("$.items[?(@.type == 'RETURN_OPENED')].saleId").value(hasItem(nullValue())));
    }

    @Test
    void aReportedBlindReturnEventDoesNotOpenAReturn() throws Exception {
        long before = returnCount();
        long eventsBefore = posEvents.count();
        mockMvc.perform(post("/api/v1/pos-events")
                        .with(cashierUser())
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(batch(event("proof_type_selected", "evt-" + token(), "{\"choice\":\"blind_return\"}"))))
                .andExpect(status().isCreated());
        mockMvc.perform(post("/api/v1/pos-events")
                        .with(cashierUser())
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(batch(event("blind_return", "evt-" + token(), """
                                {"returnPath":"blind","itemId":"BOTTLE","quantity":1,"reasonCode":"CHANGED_MIND","originalAmount":12.50,"finalAmount":12.50,"xstoreColumn":"TRSL","rtlogItemStatus":"R"}
                                """))))
                .andExpect(status().isCreated());
        assertEquals(before, returnCount());
        assertTrue(posEvents.count() > eventsBefore);
    }

    @Test
    void aReceiptReturnStillUsesThePricePaid() throws Exception {
        Product product = products.save(new Product(sku(), "Shoes", new BigDecimal("89.99")));
        RetailTransaction sale = new RetailTransaction(
                TransactionType.SALE, TransactionStatus.COMPLETED, "001", "02",
                LocalDate.of(2026, 10, 27), cashier);
        sale.setReceiptNumber("rcpt-" + token());
        sale.setCustomer(customer);
        RetailTransactionLine purchased = new RetailTransactionLine(product, BigDecimal.ONE, new BigDecimal("10.00"));
        sale.addLine(purchased);
        transactions.save(sale);

        MvcResult created = mockMvc.perform(post("/api/v1/returns")
                        .with(cashierUser())
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"originalTransactionId\":" + sale.getId() + "}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.returnBasis").value("RECEIPT"))
                .andExpect(jsonPath("$.purchaseVerification").value("VERIFIED"))
                .andExpect(jsonPath("$.originalTransactionId").value(sale.getId()))
                .andExpect(jsonPath("$.originalPurchaserId").value(customer.getId()))
                .andReturn();
        long returnId = id(created, "$.returnId");
        mockMvc.perform(post("/api/v1/returns/" + returnId + "/items")
                        .with(cashierUser())
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"originalSaleLineId":%d,"quantity":1,"reasonCode":"CHANGED_MIND","condition":"NEW"}
                                """.formatted(purchased.getId())))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.priceSource").value("ORIGINAL_PURCHASE"))
                .andExpect(jsonPath("$.actualUnitPrice").value(closeTo(10.00, 0.001)))
                .andExpect(jsonPath("$.lineRefundAmount").value(closeTo(10.00, 0.001)));
        mockMvc.perform(put("/api/v1/returns/" + returnId + "/tender")
                        .with(cashierUser())
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"tenderType\":\"CASH\"}"))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/v1/returns/" + returnId + "/complete")
                        .with(cashierUser())
                        .with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("COMPLETED"))
                .andExpect(jsonPath("$.refundTotal").value(closeTo(10.00, 0.001)))
                .andExpect(jsonPath("$.decision.outcome").value("APPROVE"))
                .andExpect(jsonPath("$.decision.reasonCodes", org.hamcrest.Matchers.not(hasItem("BLIND_RETURN_REVIEW"))));
    }

    @Test
    void anAbandonedBlindAuthorizationCanBeRecovered() throws Exception {
        Product bottle = products.save(new Product(sku(), "Water Bottle", new BigDecimal("12.50")));
        long returnId = open();
        add(returnId, bottle.getSku(), "1");
        tender(returnId);
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            RetailTransaction stored = transactions.findById(returnId).orElseThrow();
            stored.setStatus(TransactionStatus.PENDING_AUTHORIZATION);
            reservations.save(new com.returna.oraclepossim.model.exposure.ExposureReservation(
                    stored, new BigDecimal("12.50"), "CAD", java.time.Instant.parse("2026-12-09T15:00:00Z"),
                    "returna-exposure-v1", new BigDecimal("1000.00"), new BigDecimal("2000.00")));
        });
        mockMvc.perform(post("/api/v1/returns/" + returnId + "/authorization-recovery")
                        .with(managerUser())
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"justification\":\"Route never returned\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"));
        assertEquals(ReservationState.RELEASED, reservations.findByReturnTransactionId(returnId).orElseThrow().getState());
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            ActivityEvent recovered = activity.findByReturnTransactionIdIn(java.util.List.of(returnId)).stream()
                    .filter(event -> event.getType() == ActivityEventType.AUTHORIZATION_RECOVERED)
                    .findFirst()
                    .orElseThrow();
            assertTrue(recovered.getEvidence().contains("\"returnBasis\":\"BLIND\""));
            assertTrue(recovered.getEvidence().contains("\"purchaseVerification\":\"UNAVAILABLE\""));
            assertEquals(customer.getId(), recovered.getCustomer().getId());
            assertNull(recovered.getOriginalSale());
        });
    }

    private long open() throws Exception {
        MvcResult created = mockMvc.perform(post("/api/v1/returns")
                        .with(cashierUser())
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(blind(customer.getId())))
                .andExpect(status().isCreated())
                .andReturn();
        return id(created, "$.returnId");
    }

    private void add(long returnId, String sku, String quantity) throws Exception {
        mockMvc.perform(post("/api/v1/returns/" + returnId + "/items")
                        .with(cashierUser())
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(item(sku, quantity, null, null)))
                .andExpect(status().isCreated());
    }

    private void tender(long returnId) throws Exception {
        mockMvc.perform(put("/api/v1/returns/" + returnId + "/tender")
                        .with(cashierUser())
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"tenderType\":\"STORE_CREDIT\"}"))
                .andExpect(status().isOk());
    }

    private long lineId(long returnId) throws Exception {
        MvcResult items = mockMvc.perform(get("/api/v1/returns/" + returnId + "/items").with(cashierUser()))
                .andExpect(status().isOk())
                .andReturn();
        return id(items, "$[0].returnItemId");
    }

    private long returnCount() {
        return transactions.findAll().stream().filter(row -> row.getType() == TransactionType.RETURN).count();
    }

    private org.springframework.test.web.servlet.request.RequestPostProcessor cashierUser() {
        return user(cashier.getUsername()).roles("CASHIER");
    }

    private org.springframework.test.web.servlet.request.RequestPostProcessor managerUser() {
        return user(manager.getUsername()).roles("MANAGER");
    }

    private static long id(MvcResult result, String path) throws Exception {
        Number value = com.jayway.jsonpath.JsonPath.read(result.getResponse().getContentAsString(), path);
        return value.longValue();
    }

    private static String blind(long customerId) {
        return """
                {"returnBasis":"BLIND","customerId":%d,"storeId":"001","registerId":"02"}
                """.formatted(customerId);
    }

    private static String item(String sku, String quantity, String unitPrice, String refundTotal) {
        String price = unitPrice == null ? "" : ",\"actualUnitPrice\":" + unitPrice;
        String total = refundTotal == null ? "" : ",\"refundTotal\":" + refundTotal;
        return """
                {"sku":"%s","quantity":%s,"reasonCode":"CHANGED_MIND","condition":"NEW"%s%s}
                """.formatted(sku, quantity, price, total);
    }

    private static String batch(String event) {
        return "{\"events\":[" + event + "]}";
    }

    private static String event(String name, String eventId, String details) {
        return """
                {
                  "event": "%s",
                  "eventId": "%s",
                  "occurredAt": "2026-12-09T15:00:00Z",
                  "sequence": 1,
                  "returnSessionId": "rs-blind",
                  "returnSequence": 1,
                  "transactionId": "blind-session",
                  "operatorId": "2001",
                  "approvingUserId": null,
                  "actor": {"id": null, "role": "cashier", "identitySource": "demo-placeholder-not-authenticated"},
                  "register": {
                    "organizationId": "1",
                    "storeId": "001",
                    "workstationId": "02",
                    "businessDate": "2026-12-09",
                    "tillId": "02",
                    "transSeq": 1
                  },
                  "intent": {"action": "RECORDED", "entryMethod": "selected"},
                  "screen": "return",
                  "source": "pos",
                  "details": %s,
                  "persisted": true
                }
                """.formatted(name, eventId, details);
    }

    private static String token() {
        return UUID.randomUUID().toString().substring(0, 8);
    }

    private static String sku() {
        return "sku-" + token();
    }
}
