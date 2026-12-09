package com.returna.oraclepossim.web.authorization;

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
import com.returna.oraclepossim.repository.transaction.RetailTransactionRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;

import static org.hamcrest.Matchers.hasItem;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = "spring.profiles.active=test")
@AutoConfigureMockMvc
@Transactional
@TestPropertySource(properties = {
        "possim.tender.authorization-route=returna",
        "possim.returna.base-url=http://127.0.0.1:9",
        "possim.returna.read-timeout=500ms",
        "possim.returna.shared-secret=returna-test-secret"
})
class ReturnaOutageTest {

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

    @BeforeEach
    void createCashier() {
        employees.save(new Employee("cashier", "hash", EmployeeRole.CASHIER));
    }

    @Test
    void unreachableAgentHoldsTheRefund() throws Exception {
        Product bottle = products.save(new Product("BOTTLE-003", "Water Bottle", new BigDecimal("12.50")));
        Customer grace = customers.save(new Customer("Grace Hopper", "grace-outage@example.com", "555-0199"));
        Employee cashier = employees.findByUsername("cashier").orElseThrow();
        RetailTransaction sale = new RetailTransaction(
                TransactionType.SALE, TransactionStatus.COMPLETED, "001", "02",
                LocalDate.of(2026, 10, 27), cashier);
        sale.setReceiptNumber("outage-receipt");
        sale.setCustomer(grace);
        sale.setOccurredAt(Instant.now().minus(30, ChronoUnit.DAYS));
        RetailTransactionLine purchased = new RetailTransactionLine(bottle, BigDecimal.ONE, new BigDecimal("12.50"));
        sale.addLine(purchased);
        transactions.save(sale);

        MvcResult created = mockMvc.perform(post("/api/v1/returns")
                        .with(user("cashier").roles("CASHIER"))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"originalTransactionId\":" + sale.getId() + "}"))
                .andExpect(status().isCreated())
                .andReturn();
        Number returnId = com.jayway.jsonpath.JsonPath.read(created.getResponse().getContentAsString(), "$.returnId");
        mockMvc.perform(post("/api/v1/returns/" + returnId.longValue() + "/items")
                        .with(user("cashier").roles("CASHIER"))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"originalSaleLineId":%d,"quantity":1,"reasonCode":"CHANGED_MIND","condition":"NEW"}
                                """.formatted(purchased.getId())))
                .andExpect(status().isCreated());
        mockMvc.perform(put("/api/v1/returns/" + returnId.longValue() + "/tender")
                        .with(user("cashier").roles("CASHIER"))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"tenderType\":\"CASH\"}"))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/v1/returns/" + returnId.longValue() + "/complete")
                        .with(user("cashier").roles("CASHIER"))
                        .with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PENDING_MANAGER"))
                .andExpect(jsonPath("$.assessment.decision").value("MANAGER_REVIEW"))
                .andExpect(jsonPath("$.assessment.reasons[*].code", hasItem("AGENT_UNAVAILABLE")));
    }
}
