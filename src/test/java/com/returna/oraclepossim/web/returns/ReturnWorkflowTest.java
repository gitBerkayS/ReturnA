package com.returna.oraclepossim.web.returns;

import com.returna.oraclepossim.model.catalog.Product;
import com.returna.oraclepossim.model.identity.Customer;
import com.returna.oraclepossim.model.identity.Employee;
import com.returna.oraclepossim.model.identity.EmployeeRole;
import com.returna.oraclepossim.model.transaction.RetailTransaction;
import com.returna.oraclepossim.model.transaction.RetailTransactionLine;
import com.returna.oraclepossim.model.transaction.TransactionStatus;
import com.returna.oraclepossim.model.transaction.TransactionType;
import com.returna.oraclepossim.repository.catalog.ProductRepository;
import com.returna.oraclepossim.repository.identity.CustomerRepository;
import com.returna.oraclepossim.repository.identity.EmployeeRepository;
import com.returna.oraclepossim.repository.transaction.RetailTransactionLineRepository;
import com.returna.oraclepossim.repository.transaction.RetailTransactionRepository;
import jakarta.persistence.EntityManager;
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
import static org.hamcrest.Matchers.nullValue;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = "spring.profiles.active=test")
@AutoConfigureMockMvc
@Transactional
class ReturnWorkflowTest {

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
    private RetailTransactionLineRepository lines;

    @Autowired
    private EntityManager entityManager;

    private Employee cashier;

    @BeforeEach
    void createCashier() {
        cashier = employees.save(new Employee("cashier", "hash", EmployeeRole.CASHIER));
    }

    @Test
    void completedSaleCanBeReturnedAndRefundedAtTheOriginalPrice() throws Exception {
        Product headphones = products.save(new Product("SONY-001", "Sony Headphones", new BigDecimal("349.99")));
        Customer customer = customers.save(new Customer("Ada Lovelace", "ada@example.com", "555-0100"));
        RetailTransaction sale = sale(customer, "100001");
        RetailTransactionLine purchased = new RetailTransactionLine(headphones, BigDecimal.ONE, new BigDecimal("299.99"));
        sale.addLine(purchased);
        transactions.save(sale);

        mockMvc.perform(get("/api/v1/transactions/" + sale.getId()))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/transactions/" + sale.getId()).with(cashierUser()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.receiptNumber").value("100001"))
                .andExpect(jsonPath("$.items[0].actualUnitPrice").value(closeTo(299.99, 0.001)));

        long returnId = createReturn(sale.getId());
        mockMvc.perform(get("/api/v1/returns/" + returnId).with(cashierUser()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.type").value("RETURN"))
                .andExpect(jsonPath("$.status").value("IN_PROGRESS"))
                .andExpect(jsonPath("$.refundTotal").value(closeTo(0, 0.001)))
                .andExpect(jsonPath("$.currency").value("CAD"));

        mockMvc.perform(post("/api/v1/returns/" + returnId + "/items")
                        .with(cashierUser())
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(item(purchased.getId(), "1", "DEFECTIVE", "OPENED")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.reasonCode").value("DEFECTIVE"))
                .andExpect(jsonPath("$.condition").value("OPENED"))
                .andExpect(jsonPath("$.actualUnitPrice").value(closeTo(299.99, 0.001)))
                .andExpect(jsonPath("$.lineRefundAmount").value(closeTo(299.99, 0.001)));

        mockMvc.perform(get("/api/v1/returns/" + returnId).with(cashierUser()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("READY_FOR_TENDER"))
                .andExpect(jsonPath("$.refundTotal").value(closeTo(299.99, 0.001)));

        mockMvc.perform(put("/api/v1/returns/" + returnId + "/tender")
                        .with(cashierUser())
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"tenderType\":\"ORIGINAL_CARD\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tender.tenderType").value("ORIGINAL_CARD"))
                .andExpect(jsonPath("$.tender.amount").value(closeTo(299.99, 0.001)));

        mockMvc.perform(post("/api/v1/returns/" + returnId + "/complete")
                        .with(cashierUser())
                        .with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("COMPLETED"))
                .andExpect(jsonPath("$.refundTotal").value(closeTo(299.99, 0.001)));

        entityManager.flush();
        entityManager.clear();
        RetailTransaction stored = transactions.findById(returnId).orElseThrow();
        assertEquals(TransactionType.RETURN, stored.getType());
        assertEquals(TransactionStatus.COMPLETED, stored.getStatus());
        assertEquals(sale.getId(), stored.getOriginalTransaction().getId());
        assertEquals(customer.getId(), stored.getCustomer().getId());
        assertEquals(cashier.getId(), stored.getEmployee().getId());
        assertEquals(1, stored.getLines().size());
        RetailTransactionLine returnLine = stored.getLines().get(0);
        assertEquals(purchased.getId(), returnLine.getOriginalSaleLine().getId());
        assertEquals(0, returnLine.getActualUnitPrice().compareTo(new BigDecimal("299.99")));
        assertEquals("DEFECTIVE", returnLine.getReason());
        assertEquals("OPENED", returnLine.getCondition());
        assertEquals(1, stored.getTenderLines().size());
        assertEquals(0, stored.getTenderLines().get(0).getAmount().compareTo(new BigDecimal("299.99")));
        assertNotNull(lines.findByIdAndTransactionId(returnLine.getId(), returnId).orElse(null));
    }

    @Test
    void clientSubmittedPricesAreRejected() throws Exception {
        Product headphones = products.save(new Product("SONY-001", "Sony Headphones", new BigDecimal("349.99")));
        RetailTransaction sale = sale(null, "100050");
        RetailTransactionLine purchased = new RetailTransactionLine(headphones, BigDecimal.ONE, new BigDecimal("299.99"));
        sale.addLine(purchased);
        transactions.save(sale);
        long returnId = createReturn(sale.getId());

        mockMvc.perform(post("/api/v1/returns/" + returnId + "/items")
                        .with(cashierUser())
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"originalSaleLineId":%d,"quantity":1,"reasonCode":"DEFECTIVE","condition":"OPENED","actualUnitPrice":1.00}
                                """.formatted(purchased.getId())))
                .andExpect(status().isBadRequest());
    }

    @Test
    void missingSaleIsNotFound() throws Exception {
        mockMvc.perform(post("/api/v1/returns")
                        .with(cashierUser())
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"originalTransactionId\":99999}"))
                .andExpect(status().isNotFound());
    }

    @Test
    void unfinishedSaleCannotBeReturned() throws Exception {
        RetailTransaction unfinished = sale(null, "100010");
        unfinished.setStatus(TransactionStatus.IN_PROGRESS);
        transactions.save(unfinished);
        mockMvc.perform(post("/api/v1/returns")
                        .with(cashierUser())
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"originalTransactionId\":" + unfinished.getId() + "}"))
                .andExpect(status().isConflict());
    }

    @Test
    void returnCannotBeUsedAsTheOriginalSale() throws Exception {
        RetailTransaction completed = sale(null, "100011");
        transactions.save(completed);
        long returnId = createReturn(completed.getId());
        mockMvc.perform(post("/api/v1/returns")
                        .with(cashierUser())
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"originalTransactionId\":" + returnId + "}"))
                .andExpect(status().isConflict());
    }

    @Test
    void rejectsItemsThatWereNotPurchasedOnTheOriginalSale() throws Exception {
        Product shoes = products.save(new Product("NIKE-002", "Running Shoes", new BigDecimal("89.99")));
        Product other = products.save(new Product("BOTTLE-003", "Water Bottle", new BigDecimal("12.50")));
        RetailTransaction sale = sale(null, "100002");
        sale.addLine(new RetailTransactionLine(shoes, new BigDecimal("2"), new BigDecimal("89.99")));
        transactions.save(sale);
        RetailTransaction otherSale = sale(null, "100012");
        RetailTransactionLine otherLine = new RetailTransactionLine(other, BigDecimal.ONE, new BigDecimal("12.50"));
        otherSale.addLine(otherLine);
        transactions.save(otherSale);

        long returnId = createReturn(sale.getId());
        mockMvc.perform(post("/api/v1/returns/" + returnId + "/items")
                        .with(cashierUser())
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(item(otherLine.getId(), "1", "CHANGED_MIND", "NEW")))
                .andExpect(status().isBadRequest());
    }

    @Test
    void rejectsQuantitiesAboveThePurchasedQuantity() throws Exception {
        RetailTransactionLine purchased = saleLine("NIKE-002", "Running Shoes", "89.99", "2", "89.99", "100013");
        long returnId = createReturn(purchased.getTransaction().getId());
        mockMvc.perform(post("/api/v1/returns/" + returnId + "/items")
                        .with(cashierUser())
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(item(purchased.getId(), "3", "CHANGED_MIND", "NEW")))
                .andExpect(status().isBadRequest());
    }

    @Test
    void rejectsNonPositiveQuantities() throws Exception {
        RetailTransactionLine purchased = saleLine("NIKE-002", "Running Shoes", "89.99", "2", "89.99", "100014");
        long returnId = createReturn(purchased.getTransaction().getId());
        mockMvc.perform(post("/api/v1/returns/" + returnId + "/items")
                        .with(cashierUser())
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(item(purchased.getId(), "0", "CHANGED_MIND", "NEW")))
                .andExpect(status().isBadRequest());
    }

    @Test
    void duplicateSelectedItemsCannotBypassTheQuantityLimit() throws Exception {
        RetailTransactionLine purchased = saleLine("NIKE-002", "Running Shoes", "89.99", "2", "89.99", "100015");
        long returnId = createReturn(purchased.getTransaction().getId());
        mockMvc.perform(post("/api/v1/returns/" + returnId + "/items")
                        .with(cashierUser())
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(item(purchased.getId(), "1", "CHANGED_MIND", "NEW")))
                .andExpect(status().isCreated());
        mockMvc.perform(post("/api/v1/returns/" + returnId + "/items")
                        .with(cashierUser())
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(item(purchased.getId(), "1", "CHANGED_MIND", "NEW")))
                .andExpect(status().isConflict());
    }

    @Test
    void quantityChangeRecalculatesTheRefundFromTheOriginalPrice() throws Exception {
        RetailTransactionLine purchased = saleLine("NIKE-002", "Running Shoes", "120.00", "2", "89.99", "100016");
        long returnId = createReturn(purchased.getTransaction().getId());
        MvcResult added = mockMvc.perform(post("/api/v1/returns/" + returnId + "/items")
                        .with(cashierUser())
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(item(purchased.getId(), "1", "CHANGED_MIND", "NEW")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.lineRefundAmount").value(closeTo(89.99, 0.001)))
                .andReturn();
        int returnItemId = com.jayway.jsonpath.JsonPath.read(added.getResponse().getContentAsString(), "$.returnItemId");

        mockMvc.perform(patch("/api/v1/returns/" + returnId + "/items/" + returnItemId)
                        .with(cashierUser())
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"quantity\":2}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.lineRefundAmount").value(closeTo(179.98, 0.001)));
        mockMvc.perform(get("/api/v1/returns/" + returnId + "/items").with(cashierUser()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].reasonCode").value("CHANGED_MIND"))
                .andExpect(jsonPath("$[0].condition").value("NEW"));
        mockMvc.perform(get("/api/v1/returns/" + returnId).with(cashierUser()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.refundTotal").value(closeTo(179.98, 0.001)));
    }

    @Test
    void discountedPurchaseRefundsThePricePaidRatherThanTheCurrentPrice() throws Exception {
        RetailTransactionLine purchased = saleLine("JACKET-004", "Winter Jacket", "349.99", "2", "199.99", "100003");
        long returnId = createReturn(purchased.getTransaction().getId());
        MvcResult added = mockMvc.perform(post("/api/v1/returns/" + returnId + "/items")
                        .with(cashierUser())
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(item(purchased.getId(), "1", "WRONG_ITEM", "USED")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.actualUnitPrice").value(closeTo(199.99, 0.001)))
                .andExpect(jsonPath("$.lineRefundAmount").value(closeTo(199.99, 0.001)))
                .andReturn();
        int returnItemId = com.jayway.jsonpath.JsonPath.read(added.getResponse().getContentAsString(), "$.returnItemId");

        mockMvc.perform(patch("/api/v1/returns/" + returnId + "/items/" + returnItemId)
                        .with(cashierUser())
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"quantity\":2}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.lineRefundAmount").value(closeTo(399.98, 0.001)));
    }

    @Test
    void priceAdjustmentOnUpdateIsRejected() throws Exception {
        RetailTransactionLine purchased = saleLine("JACKET-004", "Winter Jacket", "349.99", "2", "199.99", "100017");
        long returnId = createReturn(purchased.getTransaction().getId());
        MvcResult added = mockMvc.perform(post("/api/v1/returns/" + returnId + "/items")
                        .with(cashierUser())
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(item(purchased.getId(), "1", "WRONG_ITEM", "USED")))
                .andExpect(status().isCreated())
                .andReturn();
        int returnItemId = com.jayway.jsonpath.JsonPath.read(added.getResponse().getContentAsString(), "$.returnItemId");
        mockMvc.perform(patch("/api/v1/returns/" + returnId + "/items/" + returnItemId)
                        .with(cashierUser())
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"quantity\":2,\"actualUnitPrice\":1.00}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void previouslyCompletedReturnsReduceTheRemainingQuantity() throws Exception {
        RetailTransactionLine purchased = saleLine("NIKE-002", "Running Shoes", "89.99", "2", "89.99", "100020");
        long firstReturnId = createReturn(purchased.getTransaction().getId());
        addItem(firstReturnId, purchased.getId(), "1");
        selectCash(firstReturnId);
        mockMvc.perform(post("/api/v1/returns/" + firstReturnId + "/complete").with(cashierUser()).with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("COMPLETED"));

        long secondReturnId = createReturn(purchased.getTransaction().getId());
        mockMvc.perform(post("/api/v1/returns/" + secondReturnId + "/items")
                        .with(cashierUser())
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(item(purchased.getId(), "2", "DAMAGED", "DAMAGED")))
                .andExpect(status().isBadRequest());
    }

    @Test
    void remainingQuantityAfterACompletedReturnCanStillBeReturned() throws Exception {
        RetailTransactionLine purchased = saleLine("NIKE-002", "Running Shoes", "89.99", "2", "89.99", "100021");
        long firstReturnId = createReturn(purchased.getTransaction().getId());
        addItem(firstReturnId, purchased.getId(), "1");
        selectCash(firstReturnId);
        mockMvc.perform(post("/api/v1/returns/" + firstReturnId + "/complete").with(cashierUser()).with(csrf()))
                .andExpect(status().isOk());

        long secondReturnId = createReturn(purchased.getTransaction().getId());
        mockMvc.perform(post("/api/v1/returns/" + secondReturnId + "/items")
                        .with(cashierUser())
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(item(purchased.getId(), "1", "DAMAGED", "OPENED")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.lineRefundAmount").value(closeTo(89.99, 0.001)));
    }

    @Test
    void returnWithoutItemsCannotBeCompleted() throws Exception {
        RetailTransaction sale = sale(null, "100030");
        transactions.save(sale);
        long returnId = createReturn(sale.getId());
        mockMvc.perform(post("/api/v1/returns/" + returnId + "/complete").with(cashierUser()).with(csrf()))
                .andExpect(status().isConflict());
    }

    @Test
    void returnWithoutATenderCannotBeCompleted() throws Exception {
        RetailTransactionLine purchased = saleLine("SONY-001", "Sony Headphones", "349.99", "1", "299.99", "100031");
        long returnId = createReturn(purchased.getTransaction().getId());
        addItem(returnId, purchased.getId(), "1");
        mockMvc.perform(post("/api/v1/returns/" + returnId + "/complete").with(cashierUser()).with(csrf()))
                .andExpect(status().isConflict());
    }

    @Test
    void completedReturnCannotBeCompletedAgain() throws Exception {
        RetailTransactionLine purchased = saleLine("SONY-001", "Sony Headphones", "349.99", "1", "299.99", "100032");
        long returnId = finishReturn(purchased);
        mockMvc.perform(post("/api/v1/returns/" + returnId + "/complete").with(cashierUser()).with(csrf()))
                .andExpect(status().isConflict());
    }

    @Test
    void completedReturnCannotBeModified() throws Exception {
        RetailTransactionLine purchased = saleLine("SONY-001", "Sony Headphones", "349.99", "1", "299.99", "100033");
        long returnId = createReturn(purchased.getTransaction().getId());
        MvcResult added = addItem(returnId, purchased.getId(), "1");
        int returnItemId = com.jayway.jsonpath.JsonPath.read(added.getResponse().getContentAsString(), "$.returnItemId");
        selectCash(returnId);
        mockMvc.perform(post("/api/v1/returns/" + returnId + "/complete").with(cashierUser()).with(csrf()))
                .andExpect(status().isOk());
        mockMvc.perform(patch("/api/v1/returns/" + returnId + "/items/" + returnItemId)
                        .with(cashierUser())
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"quantity\":1}"))
                .andExpect(status().isConflict());
    }

    @Test
    void completedReturnItemCannotBeRemoved() throws Exception {
        RetailTransactionLine purchased = saleLine("SONY-001", "Sony Headphones", "349.99", "1", "299.99", "100034");
        long returnId = createReturn(purchased.getTransaction().getId());
        MvcResult added = addItem(returnId, purchased.getId(), "1");
        int returnItemId = com.jayway.jsonpath.JsonPath.read(added.getResponse().getContentAsString(), "$.returnItemId");
        selectCash(returnId);
        mockMvc.perform(post("/api/v1/returns/" + returnId + "/complete").with(cashierUser()).with(csrf()))
                .andExpect(status().isOk());
        mockMvc.perform(delete("/api/v1/returns/" + returnId + "/items/" + returnItemId)
                        .with(cashierUser())
                        .with(csrf()))
                .andExpect(status().isConflict());
    }

    @Test
    void removingTheLastItemClearsTheTenderAndReturnsToInProgress() throws Exception {
        RetailTransactionLine purchased = saleLine("BOTTLE-003", "Water Bottle", "12.50", "3", "12.50", "100040");
        long returnId = createReturn(purchased.getTransaction().getId());
        MvcResult added = addItem(returnId, purchased.getId(), "2");
        int returnItemId = com.jayway.jsonpath.JsonPath.read(added.getResponse().getContentAsString(), "$.returnItemId");
        selectCash(returnId);
        mockMvc.perform(delete("/api/v1/returns/" + returnId + "/items/" + returnItemId)
                        .with(cashierUser())
                        .with(csrf()))
                .andExpect(status().isNoContent());
        mockMvc.perform(get("/api/v1/returns/" + returnId).with(cashierUser()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("IN_PROGRESS"))
                .andExpect(jsonPath("$.refundTotal").value(closeTo(0, 0.001)))
                .andExpect(jsonPath("$.tender").value(nullValue()));
    }

    @Test
    void mutationsRequireAnAuthenticatedEmployeeAndCsrfToken() throws Exception {
        mockMvc.perform(post("/api/v1/returns")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"originalTransactionId\":1}"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/v1/returns")
                        .with(cashierUser())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"originalTransactionId\":1}"))
                .andExpect(status().isForbidden());
    }

    private long finishReturn(RetailTransactionLine purchased) throws Exception {
        long returnId = createReturn(purchased.getTransaction().getId());
        addItem(returnId, purchased.getId(), "1");
        selectCash(returnId);
        mockMvc.perform(post("/api/v1/returns/" + returnId + "/complete").with(cashierUser()).with(csrf()))
                .andExpect(status().isOk());
        return returnId;
    }

    private MvcResult addItem(long returnId, Long saleLineId, String quantity) throws Exception {
        return mockMvc.perform(post("/api/v1/returns/" + returnId + "/items")
                        .with(cashierUser())
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(item(saleLineId, quantity, "DEFECTIVE", "OPENED")))
                .andExpect(status().isCreated())
                .andReturn();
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

    private void selectCash(long returnId) throws Exception {
        mockMvc.perform(put("/api/v1/returns/" + returnId + "/tender")
                        .with(cashierUser())
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"tenderType\":\"CASH\"}"))
                .andExpect(status().isOk());
    }

    private RetailTransactionLine saleLine(String sku, String description, String currentPrice, String quantity,
                                           String paid, String receiptNumber) {
        Product product = products.save(new Product(sku, description, new BigDecimal(currentPrice)));
        RetailTransaction sale = sale(null, receiptNumber);
        RetailTransactionLine purchased = new RetailTransactionLine(product, new BigDecimal(quantity), new BigDecimal(paid));
        sale.addLine(purchased);
        transactions.save(sale);
        return purchased;
    }

    private static String item(Long saleLineId, String quantity, String reason, String condition) {
        return """
                {"originalSaleLineId":%d,"quantity":%s,"reasonCode":"%s","condition":"%s"}
                """.formatted(saleLineId, quantity, reason, condition);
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
}
