package com.returna.oraclepossim.service.transaction;

import com.returna.oraclepossim.dto.transaction.TransactionResponse;
import com.returna.oraclepossim.exception.transaction.MissingReceiptNumberException;
import com.returna.oraclepossim.exception.transaction.TransactionNotEligibleException;
import com.returna.oraclepossim.exception.transaction.TransactionNotFoundException;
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
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

@SpringBootTest(properties = "spring.profiles.active=test")
@Transactional
class TransactionServiceTest {

    @Autowired
    private TransactionService transactionService;

    @Autowired
    private EmployeeRepository employees;

    @Autowired
    private CustomerRepository customers;

    @Autowired
    private ProductRepository products;

    @Autowired
    private RetailTransactionRepository transactions;

    @Test
    void getTransactionByIdReturnsCompletedSaleAndPurchasedLines() {
        Employee employee = employees.save(new Employee("cashier", "hash", EmployeeRole.CASHIER));
        Customer customer = customers.save(new Customer("Ada Lovelace", "ada@example.com", "555-0100"));
        Product product = products.save(new Product("SKU-1", "Wool coat", new BigDecimal("120.00")));
        RetailTransaction sale = completedSale(employee, customer, "1001", "store-1", "reg-1");
        sale.addLine(new RetailTransactionLine(product, new BigDecimal("1"), new BigDecimal("120.00")));
        transactions.saveAndFlush(sale);

        TransactionResponse response = transactionService.getTransactionById(sale.getId());

        assertEquals(sale.getId(), response.transactionId());
        assertEquals(TransactionType.SALE, response.type());
        assertEquals(TransactionStatus.COMPLETED, response.status());
        assertEquals("1001", response.receiptNumber());
        assertEquals(1, response.items().size());
        assertEquals(sale.getLines().getFirst().getId(), response.items().getFirst().lineId());
        assertEquals("SKU-1", response.items().getFirst().sku());
        assertEquals("Wool coat", response.items().getFirst().description());
        assertEquals(0, response.items().getFirst().quantity().compareTo(new BigDecimal("1")));
        assertEquals(0, response.items().getFirst().actualUnitPrice().compareTo(new BigDecimal("120.00")));
    }

    @Test
    void getTransactionByIdRejectsAMissingTransaction() {
        assertThrows(TransactionNotFoundException.class, () -> transactionService.getTransactionById(999L));
    }

    @Test
    void getTransactionByIdRejectsATransactionThatIsNotACompletedSale() {
        Employee employee = employees.save(new Employee("cashier", "hash", EmployeeRole.CASHIER));
        RetailTransaction openReturn = new RetailTransaction(
                TransactionType.RETURN, TransactionStatus.IN_PROGRESS, "store-1", "reg-1",
                LocalDate.of(2026, 10, 28), employee);
        transactions.saveAndFlush(openReturn);

        assertThrows(TransactionNotEligibleException.class,
                () -> transactionService.getTransactionById(openReturn.getId()));
    }

    @Test
    void searchByReceiptNumberReturnsEachCompletedSale() {
        Employee employee = employees.save(new Employee("cashier", "hash", EmployeeRole.CASHIER));
        Product product = products.save(new Product("SKU-1", "Wool coat", new BigDecimal("120.00")));
        RetailTransaction firstStore = completedSale(employee, null, "1001", "store-1", "reg-1");
        firstStore.addLine(new RetailTransactionLine(product, new BigDecimal("1"), new BigDecimal("120.00")));
        RetailTransaction secondStore = completedSale(employee, null, "1001", "store-2", "reg-1");
        RetailTransaction sameReceiptReturn = new RetailTransaction(
                TransactionType.RETURN, TransactionStatus.COMPLETED, "store-3", "reg-1",
                LocalDate.of(2026, 10, 28), employee);
        sameReceiptReturn.setReceiptNumber("1001");
        transactions.saveAllAndFlush(List.of(firstStore, secondStore, sameReceiptReturn));

        List<TransactionResponse> results = transactionService.searchByReceiptNumber("1001");

        assertEquals(2, results.size());
        assertEquals("store-1", results.get(0).storeId());
        assertEquals("store-2", results.get(1).storeId());
        assertEquals(1, results.get(0).items().size());
        assertEquals(0, results.get(1).items().size());
    }

    @Test
    void searchByReceiptNumberRejectsAnUnknownReceipt() {
        assertThrows(TransactionNotFoundException.class,
                () -> transactionService.searchByReceiptNumber("missing"));
    }

    @Test
    void searchByReceiptNumberRejectsABlankReceipt() {
        assertThrows(MissingReceiptNumberException.class,
                () -> transactionService.searchByReceiptNumber("  "));
    }

    @Test
    void searchByReceiptNumberRejectsAReceiptWithNoCompletedSale() {
        Employee employee = employees.save(new Employee("cashier", "hash", EmployeeRole.CASHIER));
        RetailTransaction inProgress = new RetailTransaction(
                TransactionType.SALE, TransactionStatus.IN_PROGRESS, "store-1", "reg-1",
                LocalDate.of(2026, 10, 28), employee);
        inProgress.setReceiptNumber("1001");
        transactions.saveAndFlush(inProgress);

        assertThrows(TransactionNotEligibleException.class,
                () -> transactionService.searchByReceiptNumber("1001"));
    }

    private RetailTransaction completedSale(Employee employee, Customer customer, String receiptNumber,
                                            String storeId, String registerId) {
        RetailTransaction sale = new RetailTransaction(
                TransactionType.SALE, TransactionStatus.COMPLETED, storeId, registerId,
                LocalDate.of(2026, 10, 28), employee);
        sale.setReceiptNumber(receiptNumber);
        sale.setCustomer(customer);
        return sale;
    }
}
