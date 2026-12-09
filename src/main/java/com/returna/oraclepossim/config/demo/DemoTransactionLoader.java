package com.returna.oraclepossim.config.demo;

import com.returna.oraclepossim.model.catalog.Product;
import com.returna.oraclepossim.model.catalog.ReturnRiskCategory;
import com.returna.oraclepossim.model.identity.Customer;
import com.returna.oraclepossim.model.identity.Employee;
import com.returna.oraclepossim.model.identity.EmployeeRole;
import com.returna.oraclepossim.model.transaction.RetailTransaction;
import com.returna.oraclepossim.model.transaction.RetailTransactionLine;
import com.returna.oraclepossim.model.transaction.TenderLine;
import com.returna.oraclepossim.model.transaction.TenderType;
import com.returna.oraclepossim.model.transaction.TransactionStatus;
import com.returna.oraclepossim.model.transaction.TransactionType;
import com.returna.oraclepossim.repository.catalog.ProductRepository;
import com.returna.oraclepossim.repository.identity.CustomerRepository;
import com.returna.oraclepossim.repository.identity.EmployeeRepository;
import com.returna.oraclepossim.repository.transaction.RetailTransactionRepository;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneOffset;

@Component
@Profile("dev")
public class DemoTransactionLoader implements ApplicationRunner {

    static final String DEV_PASSWORD = "dev-password";

    private final EmployeeRepository employees;
    private final CustomerRepository customers;
    private final ProductRepository products;
    private final RetailTransactionRepository transactions;
    private final PasswordEncoder passwordEncoder;

    public DemoTransactionLoader(EmployeeRepository employees, CustomerRepository customers,
                                 ProductRepository products, RetailTransactionRepository transactions,
                                 PasswordEncoder passwordEncoder) {
        this.employees = employees;
        this.customers = customers;
        this.products = products;
        this.transactions = transactions;
        this.passwordEncoder = passwordEncoder;
    }

    @Override
    public void run(ApplicationArguments args) {
        Employee cashier = employee("cashier", EmployeeRole.CASHIER);
        employee("manager", EmployeeRole.MANAGER);
        Customer ada = customer("Ada Lovelace", "ada@example.com", "555-0100");
        Customer grace = customer("Grace Hopper", "grace@example.com", "555-0101");
        Product headphones = product("SONY-001", "Sony Headphones", "349.99", ReturnRiskCategory.HIGH);
        Product shoes = product("NIKE-002", "Running Shoes", "89.99", ReturnRiskCategory.NORMAL);
        Product bottle = product("BOTTLE-003", "Water Bottle", "12.50", ReturnRiskCategory.NORMAL);
        Product jacket = product("JACKET-004", "Winter Jacket", "349.99", ReturnRiskCategory.HIGH);
        LocalDate businessDate = LocalDate.of(2026, 10, 27);

        sale("100001", "001", "02", businessDate, cashier, ada, TenderType.CASH,
                line(headphones, "1", "299.99"));
        sale("100002", "001", "02", businessDate, cashier, grace, TenderType.ORIGINAL_CARD,
                line(shoes, "2", "89.99"),
                line(bottle, "3", "12.50"));
        sale("100003", "001", "02", businessDate, cashier, ada, TenderType.STORE_CREDIT,
                line(jacket, "2", "199.99"));
    }

    private void sale(String receiptNumber, String storeId, String registerId, LocalDate businessDate,
                      Employee employee, Customer customer, TenderType tenderType, RetailTransactionLine... saleLines) {
        if (transactions.findByReceiptNumberAndStoreIdAndRegisterIdAndBusinessDate(
                receiptNumber, storeId, registerId, businessDate).isPresent()) {
            return;
        }
        RetailTransaction sale = new RetailTransaction(
                TransactionType.SALE,
                TransactionStatus.COMPLETED,
                storeId,
                registerId,
                businessDate,
                employee);
        sale.setReceiptNumber(receiptNumber);
        sale.setCustomer(customer);
        sale.setOccurredAt(businessDate.atTime(12, 0).atOffset(ZoneOffset.UTC).toInstant());
        BigDecimal tenderAmount = BigDecimal.ZERO;
        for (RetailTransactionLine saleLine : saleLines) {
            sale.addLine(saleLine);
            tenderAmount = tenderAmount.add(saleLine.getQuantity().multiply(saleLine.getActualUnitPrice()));
        }
        sale.addTenderLine(new TenderLine(tenderType, tenderAmount));
        transactions.save(sale);
    }

    private Employee employee(String username, EmployeeRole role) {
        String passwordHash = passwordEncoder.encode(DEV_PASSWORD);
        return employees.findByUsername(username).map(existing -> {
            existing.setPasswordHash(passwordHash);
            existing.setRole(role);
            return employees.save(existing);
        }).orElseGet(() -> employees.save(new Employee(username, passwordHash, role)));
    }

    private Customer customer(String name, String email, String phone) {
        return customers.findByEmail(email).orElseGet(() -> customers.save(new Customer(name, email, phone)));
    }

    private Product product(String sku, String description, String currentPrice, ReturnRiskCategory category) {
        return products.findBySku(sku).map(existing -> {
            existing.setDescription(description);
            existing.setCurrentPrice(new BigDecimal(currentPrice));
            existing.setReturnRiskCategory(category);
            return products.save(existing);
        }).orElseGet(() -> {
            Product created = new Product(sku, description, new BigDecimal(currentPrice));
            created.setReturnRiskCategory(category);
            return products.save(created);
        });
    }

    private static RetailTransactionLine line(Product product, String quantity, String actualUnitPrice) {
        return new RetailTransactionLine(product, new BigDecimal(quantity), new BigDecimal(actualUnitPrice));
    }
}
