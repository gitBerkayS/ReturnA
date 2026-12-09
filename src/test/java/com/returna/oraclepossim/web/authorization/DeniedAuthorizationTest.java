package com.returna.oraclepossim.web.authorization;

import com.returna.oraclepossim.authorization.AuthorizationDecision;
import com.returna.oraclepossim.authorization.AuthorizationResult;
import com.returna.oraclepossim.authorization.TenderAuthorizationRoute;
import com.returna.oraclepossim.model.catalog.Product;
import com.returna.oraclepossim.model.identity.Employee;
import com.returna.oraclepossim.model.identity.EmployeeRole;
import com.returna.oraclepossim.model.transaction.RetailTransaction;
import com.returna.oraclepossim.model.transaction.RetailTransactionLine;
import com.returna.oraclepossim.model.transaction.TransactionStatus;
import com.returna.oraclepossim.model.transaction.TransactionType;
import com.returna.oraclepossim.repository.catalog.ProductRepository;
import com.returna.oraclepossim.repository.identity.EmployeeRepository;
import com.returna.oraclepossim.repository.transaction.RetailTransactionRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = "spring.profiles.active=test")
@AutoConfigureMockMvc
@Transactional
@Import(DeniedAuthorizationTest.ScriptedRoute.class)
@TestPropertySource(properties = "possim.tender.authorization-route=scripted")
class DeniedAuthorizationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private EmployeeRepository employees;

    @Autowired
    private ProductRepository products;

    @Autowired
    private RetailTransactionRepository transactions;

    @BeforeEach
    void createCashier() {
        employees.save(new Employee("cashier", "hash", EmployeeRole.CASHIER));
    }

    @Test
    void deniedReturnDoesNotCompleteAndCanBeRetriedOnlyAsANewDecision() throws Exception {
        long returnId = prepareReturn("DENY-SKU", "Denied Headphones");
        mockMvc.perform(post("/api/v1/returns/" + returnId + "/complete")
                        .with(user("cashier").roles("CASHIER"))
                        .with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("DENIED"));
        mockMvc.perform(post("/api/v1/returns/" + returnId + "/complete")
                        .with(user("cashier").roles("CASHIER"))
                        .with(csrf()))
                .andExpect(status().isConflict());
    }

    @Test
    void managerReviewBlocksCompletionUntilALaterDecision() throws Exception {
        long returnId = prepareReturn("REVIEW-SKU", "Review Jacket");
        mockMvc.perform(post("/api/v1/returns/" + returnId + "/complete")
                        .with(user("cashier").roles("CASHIER"))
                        .with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PENDING_MANAGER"));
        mockMvc.perform(post("/api/v1/returns/" + returnId + "/complete")
                        .with(user("cashier").roles("CASHIER"))
                        .with(csrf()))
                .andExpect(status().isConflict());
    }

    private long prepareReturn(String sku, String description) throws Exception {
        Product product = products.save(new Product(sku, description, new BigDecimal("50.00")));
        RetailTransaction sale = new RetailTransaction(
                TransactionType.SALE, TransactionStatus.COMPLETED, "001", "02",
                LocalDate.of(2026, 10, 27), employees.findByUsername("cashier").orElseThrow());
        sale.setReceiptNumber(sku);
        RetailTransactionLine purchased = new RetailTransactionLine(product, BigDecimal.ONE, new BigDecimal("40.00"));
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
                                {"originalSaleLineId":%d,"quantity":1,"reasonCode":"DEFECTIVE","condition":"OPENED"}
                                """.formatted(purchased.getId())))
                .andExpect(status().isCreated());
        mockMvc.perform(put("/api/v1/returns/" + returnId.longValue() + "/tender")
                        .with(user("cashier").roles("CASHIER"))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"tenderType\":\"STORE_CREDIT\"}"))
                .andExpect(status().isOk());
        return returnId.longValue();
    }

    static class ScriptedRoute {
        @Bean
        TenderAuthorizationRoute scriptedAuthorizationRoute() {
            return new TenderAuthorizationRoute() {
                @Override
                public String name() {
                    return "scripted";
                }

                @Override
                public AuthorizationResult authorize(com.returna.oraclepossim.authorization.ReturnAuthorizationContext context) {
                    String sku = context.lines().get(0).sku();
                    if ("DENY-SKU".equals(sku)) {
                        return new AuthorizationResult(AuthorizationDecision.DENY, "Denied by test route");
                    }
                    if ("REVIEW-SKU".equals(sku)) {
                        return new AuthorizationResult(AuthorizationDecision.MANAGER_REVIEW, "Manager review required");
                    }
                    return new AuthorizationResult(AuthorizationDecision.APPROVE, "Approved by test route");
                }
            };
        }
    }
}
