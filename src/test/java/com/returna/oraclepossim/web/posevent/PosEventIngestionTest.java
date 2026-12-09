package com.returna.oraclepossim.web.posevent;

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
import com.returna.oraclepossim.repository.decision.RefundDecisionRepository;
import com.returna.oraclepossim.repository.exposure.ExposureReservationRepository;
import com.returna.oraclepossim.repository.identity.CustomerRepository;
import com.returna.oraclepossim.repository.identity.EmployeeRepository;
import com.returna.oraclepossim.repository.posevent.PosEventRepository;
import com.returna.oraclepossim.repository.restriction.OperationalRestrictionRepository;
import com.returna.oraclepossim.repository.review.ManagerReviewRepository;
import com.returna.oraclepossim.repository.transaction.RetailTransactionRepository;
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
import java.time.LocalDate;

import static org.hamcrest.Matchers.closeTo;
import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = "spring.profiles.active=test")
@AutoConfigureMockMvc
@Transactional
class PosEventIngestionTest {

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
    private PosEventRepository posEvents;

    @Autowired
    private ActivityEventRepository activityEvents;

    @Autowired
    private RefundDecisionRepository decisions;

    @Autowired
    private ManagerReviewRepository reviews;

    @Autowired
    private OperationalRestrictionRepository restrictions;

    @Autowired
    private ExposureReservationRepository reservations;

    private Employee cashier;

    @BeforeEach
    void createEmployees() {
        cashier = employees.save(new Employee("cashier", "hash", EmployeeRole.CASHIER));
        employees.save(new Employee("manager", "hash", EmployeeRole.MANAGER));
        employees.save(new Employee("other", "hash", EmployeeRole.CASHIER));
    }

    @Test
    void anonymousAndCrossSiteWritesAreRejectedBeforeAnEventIsStored() throws Exception {
        long before = posEvents.count();
        mockMvc.perform(post("/api/v1/pos-events")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(batch(event("proof_type_selected", "evt-anon", "{\"choice\":\"blind_return\"}", null))))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/v1/pos-events")
                        .with(user("cashier").roles("CASHIER"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(batch(event("proof_type_selected", "evt-nocsrf", "{\"choice\":\"blind_return\"}", null))))
                .andExpect(status().isForbidden());
        assertEquals(before, posEvents.count());
    }

    @Test
    void aValidEventIsStoredAsClientEvidenceForTheSignedInEmployee() throws Exception {
        String body = batch(event("proof_type_selected", "evt-proof",
                "{\"choice\":\"blind_return\"}", null).replace("\"persisted\": true", "\"persisted\": false")
                .replace("\"operatorId\": \"2001\"", "\"operatorId\": \"9001\"")
                .replace("\"approvingUserId\": null", "\"approvingUserId\": \"manager\""));
        mockMvc.perform(post("/api/v1/pos-events")
                        .with(cashierUser())
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.evidence").value("CLIENT_REPORTED"))
                .andExpect(jsonPath("$.events[0].stored").value(true))
                .andExpect(jsonPath("$.events[0].duplicate").value(false))
                .andExpect(jsonPath("$.events[0].actor.username").value("cashier"))
                .andExpect(jsonPath("$.events[0].actor.role").value("CASHIER"))
                .andExpect(jsonPath("$.events[0].actor.identitySource").value("session"))
                .andExpect(jsonPath("$.events[0].receivedAt", not("2026-12-08T18:02:11.430Z")));

        mockMvc.perform(get("/api/v1/pos-events/evt-proof").with(cashierUser()))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/v1/pos-events/evt-proof"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/pos-events/evt-proof").with(managerUser()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.evidence").value("CLIENT_REPORTED"))
                .andExpect(jsonPath("$.occurredAt").value("2026-12-08T18:02:11.430Z"))
                .andExpect(jsonPath("$.clientPersisted").value(false))
                .andExpect(jsonPath("$.actor.username").value("cashier"))
                .andExpect(jsonPath("$.actor.identitySource").value("session"))
                .andExpect(jsonPath("$.reported.operatorId").value("9001"))
                .andExpect(jsonPath("$.reported.approvingUserId").value("manager"))
                .andExpect(jsonPath("$.reported.actorRole").value("cashier"))
                .andExpect(jsonPath("$.details.choice").value("blind_return"));
        assertEquals(0, reviews.count());
    }

    @Test
    void severalCatalogShapesAreAcceptedAndRetrievedByReturnSession() throws Exception {
        String body = batch(
                event("sale_lookup_completed", "evt-lookup", """
                        {"lookupMethod":"transaction_barcode","result":"match","receiptId":"R-1","receiptAgeDays":7,"eligibleLineCount":2}
                        """, null),
                event("field_edited", "evt-field", """
                        {"field":"comment","editNumberForField":1,"inputType":"text","valueRedacted":true,"beforeLength":0,"afterLength":12}
                        """, null),
                event("receipt_return_quantities_confirmed", "evt-qty", """
                        {"receiptId":"R-1","items":[{"itemId":"100459821","quantity":1},{"itemId":"100459822","quantity":2}],"totalQuantity":3}
                        """, null),
                trainingEvent("evt-train"));
        mockMvc.perform(post("/api/v1/pos-events")
                        .with(cashierUser())
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.events.length()").value(4));

        mockMvc.perform(get("/api/v1/pos-events").with(managerUser()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(
                        "A return, sale, return session, or transaction filter is required"));
        mockMvc.perform(get("/api/v1/pos-events")
                        .param("returnSessionId", "rs-4")
                        .with(managerUser()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.events.length()").value(3))
                .andExpect(jsonPath("$.truncated").value(false));
        mockMvc.perform(get("/api/v1/pos-events")
                        .param("transactionId", "1042-3-20261208-441")
                        .with(cashierUser()))
                .andExpect(status().isForbidden());
    }

    @Test
    void invalidEventsAreRejectedAndNotStored() throws Exception {
        long before = posEvents.count();
        mockMvc.perform(post("/api/v1/pos-events")
                        .with(cashierUser())
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(batch(event("refund_settled", "evt-bad-type", "{\"choice\":\"blind_return\"}", null))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Event type is not supported"));
        mockMvc.perform(post("/api/v1/pos-events")
                        .with(cashierUser())
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(batch(event("sale_lookup_completed", "evt-bad-match", """
                                {"lookupMethod":"transaction_barcode","result":"match"}
                                """, null))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("details.receiptId is required when result is match"));
        mockMvc.perform(post("/api/v1/pos-events")
                        .with(cashierUser())
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(batch(event("proof_type_selected", "evt-pin",
                                "{\"choice\":\"blind_return\",\"pin\":\"1234\"}", null))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Sensitive values are not accepted"));
        mockMvc.perform(post("/api/v1/pos-events")
                        .with(cashierUser())
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(batch(event("tender_authorization_result", "evt-approved",
                                "{\"tenderType\":\"cash\",\"result\":\"approved\"}", null))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("details.result is not an allowed value"));
        String repeated = event("proof_type_selected", "evt-repeat", "{\"choice\":\"blind_return\"}", null);
        mockMvc.perform(post("/api/v1/pos-events")
                        .with(cashierUser())
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(batch(repeated, repeated)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Event evt-repeat is repeated in this batch"));
        assertEquals(before, posEvents.count());
    }

    @Test
    void theSameEventIdIsIdempotentUntilThePayloadOrActorChanges() throws Exception {
        String body = batch(event("proof_type_selected", "evt-dup", "{\"choice\":\"blind_return\"}", null));
        MvcResult first = mockMvc.perform(post("/api/v1/pos-events")
                        .with(cashierUser())
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isCreated())
                .andReturn();
        String receivedAt = com.jayway.jsonpath.JsonPath.read(first.getResponse().getContentAsString(),
                "$.events[0].receivedAt");
        Number id = com.jayway.jsonpath.JsonPath.read(first.getResponse().getContentAsString(), "$.events[0].id");

        mockMvc.perform(post("/api/v1/pos-events")
                        .with(cashierUser())
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.events[0].duplicate").value(true))
                .andExpect(jsonPath("$.events[0].id").value(id.intValue()))
                .andExpect(jsonPath("$.events[0].receivedAt").value(receivedAt));
        assertEquals(1, posEvents.count());

        MvcResult conflict = mockMvc.perform(post("/api/v1/pos-events")
                        .with(cashierUser())
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(batch(event("proof_type_selected", "evt-dup",
                                "{\"choice\":\"receipt_or_other_proof\"}", null))))
                .andExpect(status().isConflict())
                .andReturn();
        assertEquals("Event evt-dup was already stored", conflict.getResponse().getErrorMessage());
        mockMvc.perform(post("/api/v1/pos-events")
                        .with(user("other").roles("CASHIER"))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isConflict());
        assertEquals(1, posEvents.count());
    }

    @Test
    void aForgedActorIdIsRejectedAndAClaimedApproverDoesNotAuthorize() throws Exception {
        String forged = event("proof_type_selected", "evt-forge", "{\"choice\":\"blind_return\"}", null)
                .replace("\"id\": null", "\"id\": \"manager\"");
        mockMvc.perform(post("/api/v1/pos-events")
                        .with(cashierUser())
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(batch(forged)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("actor.id must be null"));
        assertEquals(0, reviews.count());
        assertEquals(0, restrictions.count());
    }

    @Test
    void unknownReturnAndSaleReferencesAreRejected() throws Exception {
        long before = posEvents.count();
        mockMvc.perform(post("/api/v1/pos-events")
                        .with(cashierUser())
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(batch(event("proof_type_selected", "evt-missing-return",
                                "{\"choice\":\"blind_return\"}", 99999L))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Return 99999 was not found"));

        RetailTransaction sale = sale(null, "R-SALE-ONLY");
        transactions.save(sale);
        mockMvc.perform(post("/api/v1/pos-events")
                        .with(cashierUser())
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(batch(event("proof_type_selected", "evt-sale-as-return",
                                "{\"choice\":\"blind_return\"}", sale.getId()))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Transaction " + sale.getId() + " is not a return"));
        assertEquals(before, posEvents.count());
    }

    @Test
    void anEventCanBeCorrelatedToAReturnWithoutChangingIt() throws Exception {
        Customer customer = customers.save(new Customer("Ada Lovelace", "ada-pos@example.com", "555-0142"));
        RetailTransaction sale = sale(customer, "R-CORR");
        RetailTransactionLine purchased = new RetailTransactionLine(
                products.save(new Product("POS-CORR", "Item", new BigDecimal("40.00"))),
                new BigDecimal("1"),
                new BigDecimal("40.00"));
        sale.addLine(purchased);
        transactions.save(sale);

        long returnId = createReturn(sale.getId());
        mockMvc.perform(post("/api/v1/pos-events")
                        .with(cashierUser())
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(batch(event("customer_attached", "evt-corr",
                                "{\"customerId\":\"C-999\"}", returnId))))
                .andExpect(status().isCreated());

        mockMvc.perform(get("/api/v1/pos-events/evt-corr").with(managerUser()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.returnId").value(returnId))
                .andExpect(jsonPath("$.saleId").value(sale.getId().intValue()))
                .andExpect(jsonPath("$.details.customerId").value("C-999"))
                .andExpect(jsonPath("$.actor.username").value("cashier"));

        RetailTransaction stored = transactions.findById(returnId).orElseThrow();
        assertEquals(customer.getId(), stored.getCustomer().getId());
        assertEquals(TransactionStatus.IN_PROGRESS, stored.getStatus());
    }

    @Test
    void ingestedEventsDoNotSettleRefundsChangePricesOrAuthorizeRestrictions() throws Exception {
        Customer customer = customers.save(new Customer("Grace Hopper", "grace-pos@example.com", "555-0143"));
        Product product = products.save(new Product("POS-KEEP", "Kept price", new BigDecimal("40.00")));
        RetailTransaction sale = sale(customer, "R-KEEP");
        RetailTransactionLine purchased = new RetailTransactionLine(product, new BigDecimal("1"), new BigDecimal("40.00"));
        sale.addLine(purchased);
        transactions.save(sale);

        long returnId = createReturn(sale.getId());
        mockMvc.perform(post("/api/v1/returns/" + returnId + "/items")
                        .with(cashierUser())
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"originalSaleLineId":%d,"quantity":1,"reasonCode":"CHANGED_MIND","condition":"NEW"}
                                """.formatted(purchased.getId())))
                .andExpect(status().isCreated());
        mockMvc.perform(put("/api/v1/returns/" + returnId + "/tender")
                        .with(cashierUser())
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"tenderType\":\"CASH\"}"))
                .andExpect(status().isOk());

        long activity = activityEvents.count();
        long decisionCount = decisions.count();
        long reviewCount = reviews.count();
        long restrictionCount = restrictions.count();
        long reservationCount = reservations.count();
        BigDecimal catalogPrice = product.getCurrentPrice();

        String events = batch(
                event("customer_attached", "evt-keep-customer", "{\"customerId\":\"C-OTHER\"}", returnId)
                        .replace("\"operatorId\": \"2001\"", "\"operatorId\": \"9001\"")
                        .replace("\"approvingUserId\": null", "\"approvingUserId\": \"manager\""),
                event("price_override", "evt-keep-price", """
                        {"itemId":"POS-KEEP","reasonCode":"PRICE_MATCH","originalAmount":45.00,"finalAmount":19.99,"changeAmount":-25.01,"beforeUnitPrice":45.00,"afterUnitPrice":19.99,"xstoreTable":"TRSL_RETAIL_PRICE_MOD","rtlog":"TDISC"}
                        """, returnId).replace("\"approvingUserId\": null", "\"approvingUserId\": \"manager\""),
                event("tender_authorization_result", "evt-keep-auth",
                        "{\"tenderType\":\"cash\",\"result\":\"simulated_failure\"}", returnId),
                event("transaction_completed", "evt-keep-done",
                        "{\"returnLineCount\":1,\"refundAmount\":1.00,\"tenderType\":\"cash\"}", returnId));
        mockMvc.perform(post("/api/v1/pos-events")
                        .with(cashierUser())
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(events))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.events.length()").value(4));

        mockMvc.perform(get("/api/v1/returns/" + returnId).with(cashierUser()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("READY_FOR_TENDER"))
                .andExpect(jsonPath("$.items[0].actualUnitPrice", closeTo(40.0, 0.0001)))
                .andExpect(jsonPath("$.refundTotal", closeTo(40.0, 0.0001)));
        RetailTransaction stored = transactions.findById(returnId).orElseThrow();
        assertEquals(customer.getId(), stored.getCustomer().getId());
        assertEquals(catalogPrice, product.getCurrentPrice());
        assertEquals(activity, activityEvents.count());
        assertEquals(decisionCount, decisions.count());
        assertEquals(reviewCount, reviews.count());
        assertEquals(restrictionCount, restrictions.count());
        assertEquals(reservationCount, reservations.count());

        mockMvc.perform(post("/api/v1/returns/" + returnId + "/complete")
                        .with(cashierUser())
                        .with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("COMPLETED"))
                .andExpect(jsonPath("$.refundTotal", closeTo(40.0, 0.0001)));
        mockMvc.perform(post("/api/v1/returns/1/manager-decisions")
                        .with(cashierUser())
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"decision\":\"APPROVE\"}"))
                .andExpect(status().isForbidden());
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

    private static String trainingEvent(String eventId) {
        return """
                {
                  "event": "training_mode_enter",
                  "eventId": "%s",
                  "occurredAt": "2026-12-08T18:02:11.430Z",
                  "sequence": 1,
                  "returnSessionId": null,
                  "returnSequence": null,
                  "transactionId": null,
                  "operatorId": "2001",
                  "approvingUserId": "9001",
                  "actor": {"id": null, "role": "cashier", "identitySource": "demo-placeholder-not-authenticated"},
                  "register": {
                    "organizationId": "1",
                    "storeId": "1042",
                    "workstationId": "3",
                    "businessDate": "2026-12-08",
                    "tillId": "3",
                    "transSeq": null
                  },
                  "intent": {"action": "TRAINING_MODE_ENTER", "entryMethod": "selected"},
                  "screen": "register",
                  "source": "pos",
                  "details": {
                    "mode": "enter",
                    "storeLocalHour": 14,
                    "peakWindow": true,
                    "xstoreTransTypCode": "TRAINING_MODE_ENTRY",
                    "rtlog": "THEAD_NTRAIN"
                  },
                  "persisted": true
                }
                """.formatted(eventId);
    }
}
