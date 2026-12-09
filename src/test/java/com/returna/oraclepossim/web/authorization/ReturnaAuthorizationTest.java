package com.returna.oraclepossim.web.authorization;

import com.returna.agent.ReturnaAgentApplication;
import com.returna.oraclepossim.model.catalog.Product;
import com.returna.oraclepossim.model.catalog.ReturnRiskCategory;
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
import com.returna.oraclepossim.repository.transaction.RetailTransactionRepository;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.web.server.context.WebServerApplicationContext;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.Map;

import static org.hamcrest.Matchers.closeTo;
import static org.hamcrest.Matchers.hasItem;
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
class ReturnaAuthorizationTest {

    private static ConfigurableApplicationContext agent;

    @DynamicPropertySource
    static void returna(DynamicPropertyRegistry registry) {
        registry.add("possim.returna.base-url", () -> "http://127.0.0.1:" + agentPort());
        registry.add("possim.tender.authorization-route", () -> "returna");
        registry.add("possim.returna.shared-secret", () -> "returna-test-secret");
    }

    @AfterAll
    static void stopAgent() {
        if (agent != null) {
            agent.close();
            agent = null;
        }
    }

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

    private Employee cashier;

    @BeforeEach
    void createEmployees() {
        cashier = employees.save(new Employee("cashier", "hash", EmployeeRole.CASHIER));
        employees.save(new Employee("manager", "hash", EmployeeRole.MANAGER));
    }

    @Test
    void ordinaryReturnCompletesAtThePricePaid() throws Exception {
        Product bottle = product("BOTTLE-003", "Water Bottle", "20.00", ReturnRiskCategory.NORMAL);
        Customer grace = customer("Grace Hopper", "grace-approve@example.com");
        RetailTransaction sale = sale(grace, "approve-receipt", Instant.now().minus(30, ChronoUnit.DAYS));
        RetailTransactionLine purchased = new RetailTransactionLine(bottle, BigDecimal.ONE, new BigDecimal("12.50"));
        sale.addLine(purchased);
        transactions.save(sale);

        long returnId = returnItem(sale.getId(), purchased.getId(), "CHANGED_MIND", "NEW");
        mockMvc.perform(post("/api/v1/returns/" + returnId + "/complete").with(cashierUser()).with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("COMPLETED"))
                .andExpect(jsonPath("$.refundTotal").value(closeTo(12.50, 0.001)))
                .andExpect(jsonPath("$.tender.amount").value(closeTo(12.50, 0.001)))
                .andExpect(jsonPath("$.assessment.decision").value("APPROVE"))
                .andExpect(jsonPath("$.assessment.score").value(0))
                .andExpect(jsonPath("$.assessment.policyVersion").value("returna-policy-v1"))
                .andExpect(jsonPath("$.assessment.reasons[*].code", hasItem("INSUFFICIENT_HISTORY")));
    }

    @Test
    void sameWeekOpenedHeadphonesAreHeldAndReserveTheSaleQuantity() throws Exception {
        Product headphones = product("SONY-001", "Sony Headphones", "349.99", ReturnRiskCategory.HIGH);
        Customer ada = customer("Ada Lovelace", "ada-hold@example.com");
        RetailTransaction sale = sale(ada, "hold-receipt", Instant.now().minus(2, ChronoUnit.DAYS));
        RetailTransactionLine purchased = new RetailTransactionLine(headphones, BigDecimal.ONE, new BigDecimal("299.99"));
        sale.addLine(purchased);
        transactions.save(sale);

        long returnId = returnItem(sale.getId(), purchased.getId(), "DEFECTIVE", "OPENED");
        mockMvc.perform(post("/api/v1/returns/" + returnId + "/complete").with(cashierUser()).with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PENDING_MANAGER"))
                .andExpect(jsonPath("$.refundTotal").value(closeTo(299.99, 0.001)))
                .andExpect(jsonPath("$.assessment.decision").value("MANAGER_REVIEW"))
                .andExpect(jsonPath("$.assessment.score").value(50))
                .andExpect(jsonPath("$.assessment.reasons[*].code", hasItem("HIGH_VALUE")))
                .andExpect(jsonPath("$.assessment.reasons[*].code", hasItem("SHORT_WINDOW_OPENED")))
                .andExpect(jsonPath("$.assessment.reasons[*].code", hasItem("HIGH_RISK_CATEGORY")));
        mockMvc.perform(post("/api/v1/returns/" + returnId + "/complete").with(cashierUser()).with(csrf()))
                .andExpect(status().isConflict());

        long second = createReturn(sale.getId());
        MvcResult rejected = mockMvc.perform(post("/api/v1/returns/" + second + "/items")
                        .with(cashierUser())
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(itemBody(purchased.getId(), "DEFECTIVE", "OPENED")))
                .andExpect(status().isBadRequest())
                .andReturn();
        assertEquals(
                "Return quantity exceeds the remaining returnable quantity of 0",
                rejected.getResolvedException().getMessage());
    }

    @Test
    void stackedSignalsDenyWithoutSettlingTheRefund() throws Exception {
        Product headphones = product("STACK-SKU", "Stacked Headphones", "250.00", ReturnRiskCategory.NORMAL);
        Customer ada = customer("Ada Lovelace", "ada-deny@example.com");
        Instant recent = Instant.now().minus(10, ChronoUnit.DAYS);
        for (int i = 0; i < 3; i++) {
            completedReturn(ada, headphones, recent, "10.00");
        }
        RetailTransaction sale = sale(ada, "deny-receipt", Instant.now().minus(1, ChronoUnit.DAYS));
        RetailTransactionLine purchased = new RetailTransactionLine(headphones, BigDecimal.ONE, new BigDecimal("250.00"));
        sale.addLine(purchased);
        transactions.save(sale);

        long returnId = returnItem(sale.getId(), purchased.getId(), "WRONG_ITEM", "OPENED");
        mockMvc.perform(post("/api/v1/returns/" + returnId + "/complete").with(cashierUser()).with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("DENIED"))
                .andExpect(jsonPath("$.assessment.decision").value("DENY"))
                .andExpect(jsonPath("$.assessment.score").value(100))
                .andExpect(jsonPath("$.assessment.reasons[*].code", hasItem("FREQUENT_RETURNS")))
                .andExpect(jsonPath("$.assessment.reasons[*].code", hasItem("REPEAT_SKU")))
                .andExpect(jsonPath("$.assessment.reasons[*].code", hasItem("WRONG_ITEM")));

        RetailTransaction stored = transactions.findById(returnId).orElseThrow();
        assertEquals(TransactionStatus.DENIED, stored.getStatus());

        long retry = createReturn(sale.getId());
        mockMvc.perform(post("/api/v1/returns/" + retry + "/items")
                        .with(cashierUser())
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(itemBody(purchased.getId(), "CHANGED_MIND", "NEW")))
                .andExpect(status().isCreated());
    }

    @Test
    void cashierCannotResolveAHoldAndAManagerCanApproveItOnce() throws Exception {
        long returnId = heldHeadphones("manager-approve");
        mockMvc.perform(post("/api/v1/returns/" + returnId + "/manager-decisions")
                        .with(cashierUser())
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"decision\":\"APPROVE\",\"note\":\"looks fine\"}"))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/v1/returns").param("status", "PENDING_MANAGER").with(cashierUser()))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/v1/returns").param("status", "PENDING_MANAGER").with(managerUser()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].returnId", hasItem((int) returnId)));
        mockMvc.perform(post("/api/v1/returns/" + returnId + "/manager-decisions")
                        .with(managerUser())
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"decision\":\"APPROVE\",\"note\":\"customer is known\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("COMPLETED"))
                .andExpect(jsonPath("$.refundTotal").value(closeTo(299.99, 0.001)))
                .andExpect(jsonPath("$.managerReview.employeeUsername").value("manager"))
                .andExpect(jsonPath("$.managerReview.decision").value("APPROVE"))
                .andExpect(jsonPath("$.assessment.score").value(50));
        mockMvc.perform(post("/api/v1/returns/" + returnId + "/manager-decisions")
                        .with(managerUser())
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"decision\":\"APPROVE\",\"note\":\"again\"}"))
                .andExpect(status().isConflict());
        mockMvc.perform(post("/api/v1/returns/" + returnId + "/complete").with(cashierUser()).with(csrf()))
                .andExpect(status().isConflict());
    }

    @Test
    void managerDenialDoesNotConsumeThePurchasedQuantity() throws Exception {
        long returnId = heldHeadphones("manager-deny");
        long saleId = transactions.findById(returnId).orElseThrow().getOriginalTransaction().getId();
        long saleLineId = transactions.findById(saleId).orElseThrow().getLines().get(0).getId();

        mockMvc.perform(post("/api/v1/returns/" + returnId + "/manager-decisions")
                        .with(managerUser())
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"decision\":\"DENY\",\"note\":\"wardrobing\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("DENIED"))
                .andExpect(jsonPath("$.managerReview.decision").value("DENY"));

        long retry = createReturn(saleId);
        mockMvc.perform(post("/api/v1/returns/" + retry + "/items")
                        .with(cashierUser())
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(itemBody(saleLineId, "CHANGED_MIND", "NEW")))
                .andExpect(status().isCreated());
    }

    private long heldHeadphones(String receipt) throws Exception {
        Product headphones = product("SONY-" + receipt, "Sony Headphones", "349.99", ReturnRiskCategory.HIGH);
        Customer ada = customer("Ada Lovelace", receipt + "@example.com");
        RetailTransaction sale = sale(ada, receipt, Instant.now().minus(2, ChronoUnit.DAYS));
        RetailTransactionLine purchased = new RetailTransactionLine(headphones, BigDecimal.ONE, new BigDecimal("299.99"));
        sale.addLine(purchased);
        transactions.save(sale);
        long returnId = returnItem(sale.getId(), purchased.getId(), "DEFECTIVE", "OPENED");
        mockMvc.perform(post("/api/v1/returns/" + returnId + "/complete").with(cashierUser()).with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PENDING_MANAGER"));
        return returnId;
    }

    private void completedReturn(Customer customer, Product product, Instant when, String amount) {
        RetailTransaction prior = new RetailTransaction(
                TransactionType.RETURN, TransactionStatus.COMPLETED, "001", "02",
                LocalDate.of(2026, 10, 27), cashier);
        prior.setCustomer(customer);
        prior.setOccurredAt(when);
        prior.addLine(new RetailTransactionLine(product, BigDecimal.ONE, new BigDecimal(amount)));
        transactions.save(prior);
    }

    private long returnItem(long saleId, long saleLineId, String reason, String condition) throws Exception {
        long returnId = createReturn(saleId);
        mockMvc.perform(post("/api/v1/returns/" + returnId + "/items")
                        .with(cashierUser())
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(itemBody(saleLineId, reason, condition)))
                .andExpect(status().isCreated());
        mockMvc.perform(put("/api/v1/returns/" + returnId + "/tender")
                        .with(cashierUser())
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"tenderType\":\"ORIGINAL_CARD\"}"))
                .andExpect(status().isOk());
        return returnId;
    }

    private long createReturn(long saleId) throws Exception {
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

    private RetailTransaction sale(Customer customer, String receipt, Instant occurredAt) {
        RetailTransaction sale = new RetailTransaction(
                TransactionType.SALE, TransactionStatus.COMPLETED, "001", "02",
                LocalDate.of(2026, 10, 27), cashier);
        sale.setReceiptNumber(receipt);
        sale.setCustomer(customer);
        sale.setOccurredAt(occurredAt);
        return sale;
    }

    private Product product(String sku, String description, String price, ReturnRiskCategory category) {
        Product product = new Product(sku, description, new BigDecimal(price));
        product.setReturnRiskCategory(category);
        return products.save(product);
    }

    private int phoneSequence;

    private Customer customer(String name, String email) {
        phoneSequence++;
        return customers.save(new Customer(name, email, "555-01" + phoneSequence));
    }

    private static String itemBody(long saleLineId, String reason, String condition) {
        return "{\"originalSaleLineId\":" + saleLineId + ",\"quantity\":1,\"reasonCode\":\""
                + reason + "\",\"condition\":\"" + condition + "\"}";
    }

    private org.springframework.test.web.servlet.request.RequestPostProcessor cashierUser() {
        return user("cashier").roles("CASHIER");
    }

    private org.springframework.test.web.servlet.request.RequestPostProcessor managerUser() {
        return user("manager").roles("MANAGER");
    }

    private static int agentPort() {
        if (agent == null) {
            SpringApplication application = new SpringApplication(ReturnaAgentApplication.class);
            application.setDefaultProperties(Map.of(
                    "server.port", "0",
                    "returna.shared-secret", "returna-test-secret",
                    "spring.config.name", "returna-agent-embedded",
                    "spring.main.banner-mode", "off",
                    "spring.main.log-startup-info", "false",
                    "spring.autoconfigure.exclude", String.join(",",
                            "org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration",
                            "org.springframework.boot.jdbc.autoconfigure.DataSourceTransactionManagerAutoConfiguration",
                            "org.springframework.boot.hibernate.autoconfigure.HibernateJpaAutoConfiguration",
                            "org.springframework.boot.data.jpa.autoconfigure.DataJpaRepositoriesAutoConfiguration",
                            "org.springframework.boot.security.autoconfigure.SecurityAutoConfiguration",
                            "org.springframework.boot.security.autoconfigure.UserDetailsServiceAutoConfiguration",
                            "org.springframework.boot.security.autoconfigure.web.servlet.SecurityFilterAutoConfiguration",
                            "org.springframework.boot.security.autoconfigure.web.servlet.ServletWebSecurityAutoConfiguration")));
            agent = application.run();
        }
        if (agent instanceof WebServerApplicationContext webServer) {
            return webServer.getWebServer().getPort();
        }
        throw new IllegalStateException("Returna agent did not start a web server");
    }
}
