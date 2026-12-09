package com.returna.oraclepossim.web.exposure;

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
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Builds a tendered return through the HTTP API. */
public final class ReturnHarness {

    final MockMvc mockMvc;
    final EmployeeRepository employees;
    final CustomerRepository customers;
    final ProductRepository products;
    final RetailTransactionRepository transactions;

    public ReturnHarness(MockMvc mockMvc, EmployeeRepository employees, CustomerRepository customers,
                  ProductRepository products, RetailTransactionRepository transactions) {
        this.mockMvc = mockMvc;
        this.employees = employees;
        this.customers = customers;
        this.products = products;
        this.transactions = transactions;
    }

    public Employee employee(EmployeeRole role) {
        String username = role.name().toLowerCase() + "-" + UUID.randomUUID();
        return employees.save(new Employee(username, "hash", role));
    }

    public Customer customer() {
        String token = UUID.randomUUID().toString().substring(0, 8);
        return customers.save(new Customer("Customer " + token, token + "@example.com", "p" + token));
    }

    public ReadyReturn ready(Employee cashier, Customer customer, String price, String quantity, String sku) throws Exception {
        Product product = products.save(new Product(sku, sku, new BigDecimal(price)));
        RetailTransaction sale = new RetailTransaction(
                TransactionType.SALE, TransactionStatus.COMPLETED, "001", "02",
                LocalDate.of(2026, 10, 27), cashier);
        sale.setReceiptNumber("rcpt-" + UUID.randomUUID());
        sale.setCustomer(customer);
        RetailTransactionLine purchased = new RetailTransactionLine(product, new BigDecimal(quantity), new BigDecimal(price));
        sale.addLine(purchased);
        transactions.save(sale);

        MvcResult created = mockMvc.perform(post("/api/v1/returns")
                        .with(user(cashier.getUsername()).roles("CASHIER"))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"originalTransactionId\":" + sale.getId() + "}"))
                .andExpect(status().isCreated())
                .andReturn();
        Number returnId = com.jayway.jsonpath.JsonPath.read(created.getResponse().getContentAsString(), "$.returnId");
        mockMvc.perform(post("/api/v1/returns/" + returnId.longValue() + "/items")
                        .with(user(cashier.getUsername()).roles("CASHIER"))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"originalSaleLineId":%d,"quantity":%s,"reasonCode":"CHANGED_MIND","condition":"NEW"}
                                """.formatted(purchased.getId(), quantity)))
                .andExpect(status().isCreated());
        mockMvc.perform(put("/api/v1/returns/" + returnId.longValue() + "/tender")
                        .with(user(cashier.getUsername()).roles("CASHIER"))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"tenderType\":\"CASH\"}"))
                .andExpect(status().isOk());
        return new ReadyReturn(returnId.longValue(), sale.getId(), purchased.getId());
    }

    public record ReadyReturn(long returnId, long saleId, long saleLineId) {
    }
}
