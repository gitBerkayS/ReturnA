package com.returna.oraclepossim.web.identity;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.returna.oraclepossim.model.activity.ActivityEvent;
import com.returna.oraclepossim.model.activity.ActivityEventType;
import com.returna.oraclepossim.model.activity.ActivityOutcome;
import com.returna.oraclepossim.model.catalog.Product;
import com.returna.oraclepossim.model.exposure.ExposureReservation;
import com.returna.oraclepossim.model.identity.Customer;
import com.returna.oraclepossim.model.identity.Employee;
import com.returna.oraclepossim.model.identity.EmployeeRole;
import com.returna.oraclepossim.model.restriction.OperationalRestriction;
import com.returna.oraclepossim.model.restriction.RestrictionScope;
import com.returna.oraclepossim.model.restriction.RestrictionState;
import com.returna.oraclepossim.model.review.ManagerReview;
import com.returna.oraclepossim.model.transaction.RetailTransaction;
import com.returna.oraclepossim.model.transaction.RetailTransactionLine;
import com.returna.oraclepossim.model.transaction.TransactionStatus;
import com.returna.oraclepossim.model.transaction.TransactionType;
import com.returna.oraclepossim.repository.activity.ActivityEventRepository;
import com.returna.oraclepossim.repository.catalog.ProductRepository;
import com.returna.oraclepossim.repository.exposure.ExposureReservationRepository;
import com.returna.oraclepossim.repository.identity.CustomerRepository;
import com.returna.oraclepossim.repository.identity.EmployeeRepository;
import com.returna.oraclepossim.repository.posevent.PosEventRepository;
import com.returna.oraclepossim.repository.restriction.OperationalRestrictionRepository;
import com.returna.oraclepossim.repository.review.ManagerReviewRepository;
import com.returna.oraclepossim.repository.transaction.RetailTransactionRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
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
import java.util.UUID;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.api.Assertions.assertEquals;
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
class CustomerLookupTest {

    private static final String SECRET_QUERY = "lookup-text-not-stored";
    private static final String SECRET_NOTE = "note-do-not-show";
    private static final String SECRET_SCORE = "score-secret-88";
    private static final String CLAIMED_CUSTOMER = "CLAIMED-OTHER";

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
    private ActivityEventRepository activityEvents;

    @Autowired
    private PosEventRepository posEvents;

    @Autowired
    private ExposureReservationRepository reservations;

    @Autowired
    private OperationalRestrictionRepository restrictions;

    @Autowired
    private ManagerReviewRepository reviews;

    private Employee cashier;

    @BeforeEach
    void createCashier() {
        cashier = employees.save(new Employee("cashier", "hash", EmployeeRole.CASHIER));
    }

    @Test
    void searchMatchesNameEmailPhoneAndIdAndRejectsAnUnboundedQuery() throws Exception {
        Customer ada = customers.save(new Customer("Ada Lovelace", "ada@example.com", "555-0142"));
        customers.save(new Customer("Grace Hopper", "grace@example.com", "555-0143"));
        Customer byId = customers.save(new Customer("Temp", "temp-id@example.com", "000"));
        String idText = Long.toString(byId.getId());
        byId.setName("No Digits");
        byId.setEmail("letters@example.com");
        byId.setPhone("abc");
        customers.save(new Customer("Other Person", "other-person@example.com", "xyz"));
        customers.save(new Customer("100% Off", "percent@example.com", "555-0170"));
        customers.save(new Customer("A_B", "underscore@example.com", "555-0171"));
        customers.save(new Customer("AXB", "plainx@example.com", "555-0172"));

        mockMvc.perform(get("/api/v1/customers").param("query", "lovelace").with(cashierUser()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(1))
                .andExpect(jsonPath("$.items[0].customerId").value(ada.getId()))
                .andExpect(jsonPath("$.items[0].name").value("Ada Lovelace"))
                .andExpect(jsonPath("$.items[0].email").value("ada@example.com"))
                .andExpect(jsonPath("$.items[0].phone").value("555-0142"))
                .andExpect(jsonPath("$.items[0].behaviourScore").doesNotExist());
        mockMvc.perform(get("/api/v1/customers").param("query", "GRACE@example.com").with(cashierUser()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(1))
                .andExpect(jsonPath("$.items[0].name").value("Grace Hopper"));
        mockMvc.perform(get("/api/v1/customers").param("query", "555-0142").with(cashierUser()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(1))
                .andExpect(jsonPath("$.items[0].customerId").value(ada.getId()));
        mockMvc.perform(get("/api/v1/customers").param("query", "%").with(cashierUser()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(1))
                .andExpect(jsonPath("$.items[0].name").value("100% Off"));
        mockMvc.perform(get("/api/v1/customers").param("query", "A_B").with(cashierUser()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(1))
                .andExpect(jsonPath("$.items[0].name").value("A_B"));
        int mark = 0;
        for (Customer customer : customers.findAll()) {
            char letter = (char) ('a' + mark++);
            if (customer.getId().equals(byId.getId())) {
                customer.setName("No Digits");
                customer.setEmail("letters@example.com");
                customer.setPhone("abc");
            } else {
                customer.setName("Person " + letter);
                customer.setEmail(letter + "@example.com");
                customer.setPhone("phone" + letter);
            }
        }
        mockMvc.perform(get("/api/v1/customers").param("query", idText).with(cashierUser()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(1))
                .andExpect(jsonPath("$.items[0].customerId").value(byId.getId()))
                .andExpect(jsonPath("$.items[0].name").value("No Digits"));

        mockMvc.perform(get("/api/v1/customers").with(cashierUser()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("query is required"));
        mockMvc.perform(get("/api/v1/customers").param("query", "   ").with(cashierUser()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("query is required"));
        mockMvc.perform(get("/api/v1/customers").param("query", "x".repeat(256)).with(cashierUser()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("query is too long"));
        mockMvc.perform(get("/api/v1/customers").param("query", "ada").param("page", "-1").with(cashierUser()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("page must be zero or greater"));
        mockMvc.perform(get("/api/v1/customers").param("query", "ada").param("size", "51").with(cashierUser()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("size must be between 1 and 50"));
    }

    @Test
    void searchIsPagedAndDoesNotStoreTheQuery() throws Exception {
        customers.save(new Customer("Pager One", "pager-one@example.com", "555-0181"));
        customers.save(new Customer("Pager Two", "pager-two@example.com", "555-0182"));
        customers.save(new Customer("Pager Three", "pager-three@example.com", "555-0183"));
        customers.save(new Customer("Someone Else", "else@example.com", "555-0184"));
        long activityBefore = activityEvents.count();
        long eventsBefore = posEvents.count();

        Logger app = (Logger) LoggerFactory.getLogger("com.returna");
        Level previous = app.getLevel();
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        app.addAppender(appender);
        app.setLevel(Level.TRACE);
        MvcResult logged;
        try {
            logged = mockMvc.perform(get("/api/v1/customers").param("query", SECRET_QUERY).with(cashierUser()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.total").value(0))
                    .andExpect(jsonPath("$.items.length()").value(0))
                    .andExpect(content().string(not(containsString(SECRET_QUERY))))
                    .andReturn();
        } finally {
            app.detachAppender(appender);
            app.setLevel(previous);
        }
        assertTrue(appender.list.stream().noneMatch(event ->
                event.getFormattedMessage().contains(SECRET_QUERY)));
        assertEquals(activityBefore, activityEvents.count());
        assertEquals(eventsBefore, posEvents.count());
        assertEquals(200, logged.getResponse().getStatus());

        mockMvc.perform(get("/api/v1/customers")
                        .param("query", "Pager")
                        .param("page", "0")
                        .param("size", "1")
                        .with(cashierUser()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(1))
                .andExpect(jsonPath("$.total").value(3))
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].name").value("Pager One"));
        mockMvc.perform(get("/api/v1/customers")
                        .param("query", "Pager")
                        .param("page", "1")
                        .param("size", "1")
                        .with(cashierUser()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].name").value("Pager Two"));
        mockMvc.perform(get("/api/v1/customers")
                        .param("query", "Pager")
                        .param("page", "2")
                        .param("size", "1")
                        .with(cashierUser()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].name").value("Pager Three"));
        mockMvc.perform(get("/api/v1/customers")
                        .param("query", "Pager")
                        .param("page", "3")
                        .param("size", "1")
                        .with(cashierUser()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(0))
                .andExpect(jsonPath("$.total").value(3));
    }

    @Test
    void profileReturnsTheCustomerAndUnknownIdsAreNotFound() throws Exception {
        Customer ada = customers.save(new Customer("Ada Lovelace", "ada-profile@example.com", "555-0144"));

        mockMvc.perform(get("/api/v1/customers/" + ada.getId()).with(cashierUser()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.customerId").value(ada.getId()))
                .andExpect(jsonPath("$.name").value("Ada Lovelace"))
                .andExpect(jsonPath("$.email").value("ada-profile@example.com"))
                .andExpect(jsonPath("$.phone").value("555-0144"))
                .andExpect(jsonPath("$.items").doesNotExist());
        mockMvc.perform(get("/api/v1/customers/" + ada.getId()).with(managerUser()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.customerId").value(ada.getId()));
        mockMvc.perform(get("/api/v1/customers/99999").with(cashierUser()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("Customer 99999 was not found"));
        mockMvc.perform(get("/api/v1/customers/not-a-customer").with(cashierUser()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("Customer was not found"));
        mockMvc.perform(get("/api/v1/customers/99999/purchases").with(cashierUser()))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/api/v1/customers/99999/transactions").with(cashierUser()))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/api/v1/customers/99999/activity").with(cashierUser()))
                .andExpect(status().isNotFound());
    }

    @Test
    void purchaseHistoryAgreesWithTheRefundEngine() throws Exception {
        Customer ada = customers.save(new Customer("Ada Lovelace", "ada-history@example.com", "555-0145"));
        Customer other = customers.save(new Customer("Grace Hopper", "grace-history@example.com", "555-0146"));
        Product headphones = products.save(new Product("SONY-HIST", "Sony Headphones", new BigDecimal("349.99")));
        Product bottle = products.save(new Product("BOTTLE-HIST", "Water Bottle", new BigDecimal("12.50")));
        RetailTransaction sale = sale(ada, "R-HIST");
        RetailTransactionLine purchased = new RetailTransactionLine(headphones, new BigDecimal("4.0000"), new BigDecimal("10.0000"));
        RetailTransactionLine extra = new RetailTransactionLine(bottle, BigDecimal.ONE, new BigDecimal("12.5000"));
        sale.addLine(purchased);
        sale.addLine(extra);
        transactions.save(sale);
        RetailTransaction otherSale = sale(other, "R-OTHER");
        otherSale.addLine(new RetailTransactionLine(headphones, BigDecimal.ONE, new BigDecimal("10.0000")));
        transactions.save(otherSale);

        completeReturn(sale.getId(), purchased.getId(), "1");
        long reservedReturn = openReturn(sale.getId(), purchased.getId(), "1");
        reservations.save(new ExposureReservation(
                transactions.findById(reservedReturn).orElseThrow(),
                new BigDecimal("10.00"),
                "CAD",
                Instant.parse("2026-12-01T00:00:00Z"),
                "returna-exposure-v1",
                new BigDecimal("1000.00"),
                new BigDecimal("2000.00")));
        long pendingReturn = openReturn(sale.getId(), purchased.getId(), "1");
        long reservationsBefore = reservations.count();

        mockMvc.perform(get("/api/v1/customers/" + ada.getId() + "/purchases").with(cashierUser()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(2))
                .andExpect(jsonPath("$.items[0].lineId").value(purchased.getId()))
                .andExpect(jsonPath("$.items[0].transactionId").value(sale.getId()))
                .andExpect(jsonPath("$.items[0].receiptNumber").value("R-HIST"))
                .andExpect(jsonPath("$.items[0].businessDate").value("2026-10-27"))
                .andExpect(jsonPath("$.items[0].sku").value("SONY-HIST"))
                .andExpect(jsonPath("$.items[0].saleStatus").value("COMPLETED"))
                .andExpect(jsonPath("$.items[0].quantity").value(4.0))
                .andExpect(jsonPath("$.items[0].actualUnitPrice").value(10.0))
                .andExpect(jsonPath("$.items[0].returnedQuantity").value(1.0))
                .andExpect(jsonPath("$.items[0].reservedQuantity").value(1.0))
                .andExpect(jsonPath("$.items[0].pendingQuantity").value(1.0))
                .andExpect(jsonPath("$.items[0].refundableQuantity").value(2.0))
                .andExpect(jsonPath("$.items[0].authorizesRefund").doesNotExist())
                .andExpect(jsonPath("$.items[0].returns[0].status").value("COMPLETED"))
                .andExpect(jsonPath("$.items[0].returns[0].reserved").value(false))
                .andExpect(jsonPath("$.items[0].returns[1].returnId").value(reservedReturn))
                .andExpect(jsonPath("$.items[0].returns[1].reserved").value(true))
                .andExpect(jsonPath("$.items[0].returns[2].returnId").value(pendingReturn))
                .andExpect(jsonPath("$.items[0].returns[2].status").value("READY_FOR_TENDER"))
                .andExpect(jsonPath("$.items[0].returns[2].reserved").value(false))
                .andExpect(jsonPath("$.items[1].sku").value("BOTTLE-HIST"))
                .andExpect(jsonPath("$.items[1].refundableQuantity").value(1.0))
                .andExpect(jsonPath("$.items[1].returnedQuantity").value(0.0));
        mockMvc.perform(get("/api/v1/customers/" + ada.getId() + "/purchases")
                        .param("sku", "BOTTLE-HIST")
                        .with(cashierUser()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(1))
                .andExpect(jsonPath("$.items[0].sku").value("BOTTLE-HIST"));
        mockMvc.perform(get("/api/v1/customers/" + ada.getId() + "/purchases")
                        .param("page", "0")
                        .param("size", "1")
                        .with(cashierUser()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(2))
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].lineId").value(purchased.getId()));
        mockMvc.perform(get("/api/v1/customers/" + other.getId() + "/purchases").with(cashierUser()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(1))
                .andExpect(jsonPath("$.items[0].receiptNumber").value("R-OTHER"));
        assertEquals(reservationsBefore, reservations.count());

        long attempt = createReturn(sale.getId());
        mockMvc.perform(post("/api/v1/returns/" + attempt + "/items")
                        .with(cashierUser())
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(item(purchased.getId(), "3")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(
                        "Return quantity exceeds the remaining returnable quantity of 2"));
        mockMvc.perform(post("/api/v1/returns/" + attempt + "/items")
                        .with(cashierUser())
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(item(purchased.getId(), "2")))
                .andExpect(status().isCreated());
        mockMvc.perform(get("/api/v1/customers/" + ada.getId() + "/purchases")
                        .param("sku", "SONY-HIST")
                        .with(cashierUser()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].refundableQuantity").value(2.0))
                .andExpect(jsonPath("$.items[0].pendingQuantity").value(3.0))
                .andExpect(jsonPath("$.items[0].reservedQuantity").value(1.0))
                .andExpect(jsonPath("$.items[0].returnedQuantity").value(1.0));
    }

    @Test
    void aFullyReturnedPurchaseHasNothingLeftToRefund() throws Exception {
        Customer ada = customers.save(new Customer("Ada Lovelace", "ada-full@example.com", "555-0147"));
        Product headphones = products.save(new Product("SONY-FULL", "Sony Headphones", new BigDecimal("10.00")));
        RetailTransaction sale = sale(ada, "R-FULL");
        RetailTransactionLine purchased = new RetailTransactionLine(headphones, BigDecimal.ONE, new BigDecimal("10.0000"));
        sale.addLine(purchased);
        transactions.save(sale);
        completeReturn(sale.getId(), purchased.getId(), "1");

        mockMvc.perform(get("/api/v1/customers/" + ada.getId() + "/purchases").with(cashierUser()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].quantity").value(1.0))
                .andExpect(jsonPath("$.items[0].returnedQuantity").value(1.0))
                .andExpect(jsonPath("$.items[0].reservedQuantity").value(0.0))
                .andExpect(jsonPath("$.items[0].pendingQuantity").value(0.0))
                .andExpect(jsonPath("$.items[0].refundableQuantity").value(0.0))
                .andExpect(jsonPath("$.items[0].returns[0].status").value("COMPLETED"));
        long attempt = createReturn(sale.getId());
        mockMvc.perform(post("/api/v1/returns/" + attempt + "/items")
                        .with(cashierUser())
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(item(purchased.getId(), "1")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(
                        "Return quantity exceeds the remaining returnable quantity of 0"));
    }

    @Test
    void transactionsListSalesAndReturnsWithoutChangingThem() throws Exception {
        Customer ada = customers.save(new Customer("Ada Lovelace", "ada-tx@example.com", "555-0148"));
        Product headphones = products.save(new Product("SONY-TX", "Sony Headphones", new BigDecimal("10.00")));
        RetailTransaction sale = sale(ada, "R-TX");
        RetailTransactionLine purchased = new RetailTransactionLine(headphones, new BigDecimal("2.0000"), new BigDecimal("10.0000"));
        sale.addLine(purchased);
        transactions.save(sale);
        RetailTransaction unfinished = sale(ada, "R-OPEN");
        unfinished.setStatus(TransactionStatus.IN_PROGRESS);
        transactions.save(unfinished);
        long returnId = openReturn(sale.getId(), purchased.getId(), "1");
        BigDecimal quantityBefore = purchased.getQuantity();

        mockMvc.perform(get("/api/v1/customers/" + ada.getId() + "/transactions").with(cashierUser()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(3))
                .andExpect(jsonPath("$.items[0].transactionId").value(returnId))
                .andExpect(jsonPath("$.items[0].type").value("RETURN"))
                .andExpect(jsonPath("$.items[0].originalTransactionId").value(sale.getId()))
                .andExpect(jsonPath("$.items[0].items[0].originalSaleLineId").value(purchased.getId()))
                .andExpect(jsonPath("$.items[0].items[0].sku").value("SONY-TX"))
                .andExpect(jsonPath("$.items[1].transactionId").value(unfinished.getId()))
                .andExpect(jsonPath("$.items[1].status").value("IN_PROGRESS"))
                .andExpect(jsonPath("$.items[2].transactionId").value(sale.getId()))
                .andExpect(jsonPath("$.items[2].type").value("SALE"))
                .andExpect(jsonPath("$.items[2].status").value("COMPLETED"))
                .andExpect(jsonPath("$.items[2].receiptNumber").value("R-TX"))
                .andExpect(jsonPath("$.items[2].items[0].quantity").value(2.0))
                .andExpect(jsonPath("$.items[2].items[0].actualUnitPrice").value(10.0));
        assertEquals(0, quantityBefore.compareTo(
                transactions.findById(sale.getId()).orElseThrow().getLines().get(0).getQuantity()));
        assertEquals("Ada Lovelace", customers.findById(ada.getId()).orElseThrow().getName());
    }

    @Test
    void activitySeparatesServerRecordsFromClientClaims() throws Exception {
        Customer ada = customers.save(new Customer("Ada Lovelace", "ada-act@example.com", "555-0149"));
        Customer other = customers.save(new Customer("Grace Hopper", "grace-act@example.com", "555-0150"));
        Product headphones = products.save(new Product("SONY-ACT", "Sony Headphones", new BigDecimal("10.00")));
        RetailTransaction sale = sale(ada, "R-ACT");
        RetailTransactionLine purchased = new RetailTransactionLine(headphones, BigDecimal.ONE, new BigDecimal("10.0000"));
        sale.addLine(purchased);
        transactions.save(sale);
        long returnId = createReturn(sale.getId());
        RetailTransaction returnTx = transactions.findById(returnId).orElseThrow();
        activityEvents.save(new ActivityEvent(
                UUID.randomUUID().toString(),
                ActivityEventType.MANAGER_DECIDED,
                Instant.parse("2026-12-01T00:00:00Z"),
                cashier,
                cashier.getRole(),
                cashier.getUsername(),
                cashier,
                cashier.getRole(),
                cashier.getUsername(),
                ada,
                returnTx,
                sale,
                new BigDecimal("10.00"),
                "CAD",
                ActivityOutcome.APPROVED,
                null,
                "dedup-" + UUID.randomUUID(),
                "{\"" + SECRET_NOTE + "\":\"" + SECRET_SCORE + "\"}"));
        reviews.save(new ManagerReview(returnTx, cashier, "APPROVE", SECRET_NOTE, Instant.parse("2026-12-01T00:00:00Z")));
        restrictions.save(restriction(ada, returnTx));

        mockMvc.perform(post("/api/v1/pos-events")
                        .with(cashierUser())
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(batch(
                                event("customer_attached", "evt-linked",
                                        "{\"customerId\":\"" + CLAIMED_CUSTOMER + "\"}", returnId),
                                event("customer_profile_viewed", "evt-unlinked",
                                        "{\"customerId\":\"" + ada.getId() + "\",\"activityCount\":1}", null))))
                .andExpect(status().isCreated());

        mockMvc.perform(get("/api/v1/customers/" + ada.getId() + "/activity").with(cashierUser()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(3))
                .andExpect(jsonPath("$.items[0].type").value("RETURN_OPENED"))
                .andExpect(jsonPath("$.items[0].source").value("SERVER"))
                .andExpect(jsonPath("$.items[0].authoritative").value(true))
                .andExpect(jsonPath("$.items[0].returnId").value(returnId))
                .andExpect(jsonPath("$.items[0].saleId").value(sale.getId()))
                .andExpect(jsonPath("$.items[1].type").value("customer_attached"))
                .andExpect(jsonPath("$.items[1].source").value("CLIENT"))
                .andExpect(jsonPath("$.items[1].authoritative").value(false))
                .andExpect(jsonPath("$.items[1].returnId").value(returnId))
                .andExpect(jsonPath("$.items[1].saleId").value(sale.getId()))
                .andExpect(jsonPath("$.items[1].outcome").value(org.hamcrest.Matchers.nullValue()))
                .andExpect(jsonPath("$.items[1].amount").value(org.hamcrest.Matchers.nullValue()))
                .andExpect(jsonPath("$.items[2].type").value("MANAGER_DECIDED"))
                .andExpect(jsonPath("$.items[2].authoritative").value(true))
                .andExpect(content().string(not(containsString("evt-unlinked"))))
                .andExpect(content().string(not(containsString(SECRET_NOTE))))
                .andExpect(content().string(not(containsString(SECRET_SCORE))))
                .andExpect(content().string(not(containsString(CLAIMED_CUSTOMER))))
                .andExpect(content().string(not(containsString("BAND-SECRET"))));
        mockMvc.perform(get("/api/v1/customers/" + other.getId() + "/activity").with(cashierUser()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(0));
        assertEquals(ada.getId(), transactions.findById(returnId).orElseThrow().getCustomer().getId());
        assertEquals(RestrictionState.ACTIVE, restrictions.findByScopeTypeAndSubjectId(
                RestrictionScope.CUSTOMER, ada.getId()).orElseThrow().getState());
    }

    @Test
    void restrictedCustomersStaySearchableAndHistoryDoesNotLiftTheBlock() throws Exception {
        Customer ada = customers.save(new Customer("Ada Lovelace", "ada-block@example.com", "555-0151"));
        Product headphones = products.save(new Product("SONY-BLOCK", "Sony Headphones", new BigDecimal("10.00")));
        RetailTransaction sale = sale(ada, "R-BLOCK");
        RetailTransactionLine purchased = new RetailTransactionLine(headphones, BigDecimal.ONE, new BigDecimal("10.0000"));
        sale.addLine(purchased);
        transactions.save(sale);
        long returnId = createReturn(sale.getId());
        restrictions.save(restriction(ada, transactions.findById(returnId).orElseThrow()));
        long reservationsBefore = reservations.count();

        mockMvc.perform(get("/api/v1/customers").param("query", "ada-block@example.com").with(cashierUser()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].customerId").value(ada.getId()))
                .andExpect(content().string(not(containsString("BAND-SECRET"))))
                .andExpect(content().string(not(containsString(SECRET_SCORE))));
        mockMvc.perform(get("/api/v1/customers/" + ada.getId() + "/purchases").with(cashierUser()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].refundableQuantity").value(1.0))
                .andExpect(content().string(not(containsString("BAND-SECRET"))));
        mockMvc.perform(post("/api/v1/returns")
                        .with(cashierUser())
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"originalTransactionId\":" + sale.getId() + "}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("SCOPE_RESTRICTED"));
        assertEquals(RestrictionState.ACTIVE, restrictions.findByScopeTypeAndSubjectId(
                RestrictionScope.CUSTOMER, ada.getId()).orElseThrow().getState());
        assertEquals(reservationsBefore, reservations.count());
    }

    @Test
    void anonymousCallsAreRejectedAndCustomerWritesStayUnimplemented() throws Exception {
        Customer ada = customers.save(new Customer("Ada Lovelace", "ada-auth@example.com", "555-0152"));

        mockMvc.perform(get("/api/v1/customers").param("query", "Ada"))
                .andExpect(status().isUnauthorized())
                .andExpect(content().string(""));
        mockMvc.perform(get("/api/v1/customers/" + ada.getId()))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/customers/" + ada.getId() + "/purchases"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/v1/customers")
                        .with(cashierUser())
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"New\"}"))
                .andExpect(status().isNotImplemented())
                .andExpect(content().string(""));
        mockMvc.perform(patch("/api/v1/customers/" + ada.getId())
                        .with(cashierUser())
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Renamed\"}"))
                .andExpect(status().isNotImplemented());
        assertEquals("Ada Lovelace", customers.findById(ada.getId()).orElseThrow().getName());
    }

    private OperationalRestriction restriction(Customer customer, RetailTransaction returnTx) {
        return new OperationalRestriction(
                RestrictionScope.CUSTOMER,
                customer.getId(),
                "BEHAVIOUR_MANAGER_THRESHOLD",
                returnTx,
                null,
                88,
                "BAND-SECRET",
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

    private void completeReturn(Long saleId, Long saleLineId, String quantity) throws Exception {
        long returnId = openReturn(saleId, saleLineId, quantity);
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
                .andExpect(jsonPath("$.status").value("COMPLETED"));
    }

    private long openReturn(Long saleId, Long saleLineId, String quantity) throws Exception {
        long returnId = createReturn(saleId);
        mockMvc.perform(post("/api/v1/returns/" + returnId + "/items")
                        .with(cashierUser())
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(item(saleLineId, quantity)))
                .andExpect(status().isCreated());
        return returnId;
    }

    private long createReturn(Long saleId) throws Exception {
        MvcResult created = mockMvc.perform(post("/api/v1/returns")
                        .with(cashierUser())
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"originalTransactionId\":" + saleId + "}"))
                .andExpect(status().isCreated())
                .andReturn();
        Number returnId = com.jayway.jsonpath.JsonPath.read(created.getResponse().getContentAsString(), "$.returnId");
        return returnId.longValue();
    }

    private RetailTransaction sale(Customer customer, String receiptNumber) {
        RetailTransaction sale = new RetailTransaction(
                TransactionType.SALE,
                TransactionStatus.COMPLETED,
                "001",
                "02",
                LocalDate.of(2026, 10, 27),
                cashier);
        sale.setReceiptNumber(receiptNumber);
        sale.setCustomer(customer);
        return sale;
    }

    private static String item(Long saleLineId, String quantity) {
        return """
                {"originalSaleLineId":%d,"quantity":%s,"reasonCode":"CHANGED_MIND","condition":"NEW"}
                """.formatted(saleLineId, quantity);
    }

    private static org.springframework.test.web.servlet.request.RequestPostProcessor cashierUser() {
        return user("cashier").roles("CASHIER");
    }

    private static org.springframework.test.web.servlet.request.RequestPostProcessor managerUser() {
        return user("manager").roles("MANAGER");
    }

    private static String batch(String... events) {
        return "{\"events\":[" + String.join(",", events) + "]}";
    }

    private static String event(String name, String eventId, String details, Long returnId) {
        String correlation = returnId == null ? "" : ",\"returnId\":" + returnId;
        return """
                {
                  "event": "%s",
                  "eventId": "%s",
                  "occurredAt": "2026-12-08T18:02:11.430Z",
                  "sequence": 12,
                  "returnSessionId": "rs-4",
                  "returnSequence": 3,
                  "transactionId": "1042-3-20261208-441",
                  "operatorId": "2001",
                  "approvingUserId": null,
                  "actor": {"id": null, "role": "cashier", "identitySource": "demo-placeholder-not-authenticated"},
                  "register": {
                    "organizationId": "1",
                    "storeId": "1042",
                    "workstationId": "3",
                    "businessDate": "2026-12-08",
                    "tillId": "3",
                    "transSeq": 441
                  },
                  "intent": {"action": "RECORDED", "entryMethod": "selected"},
                  "screen": "return",
                  "source": "pos",
                  "details": %s,
                  "persisted": true%s
                }
                """.formatted(name, eventId, details, correlation);
    }
}
