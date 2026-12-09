package com.returna.oraclepossim.model.transaction;

import com.returna.oraclepossim.model.identity.Employee;
import com.returna.oraclepossim.model.identity.EmployeeRole;
import com.returna.oraclepossim.repository.identity.EmployeeRepository;
import com.returna.oraclepossim.repository.transaction.RetailTransactionRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

@SpringBootTest(properties = "spring.profiles.active=test")
@Transactional
class RetailTransactionReceiptUniquenessTest {

    @Autowired
    private EmployeeRepository employees;

    @Autowired
    private RetailTransactionRepository transactions;

    @Test
    void sameReceiptNumberIsAllowedAtAnotherStore() {
        Employee employee = employees.save(new Employee("cashier", "hash", EmployeeRole.CASHIER));
        LocalDate businessDate = LocalDate.of(2026, 10, 28);

        transactions.save(sale(employee, "1001", "store-1", "reg-1", businessDate));
        transactions.save(sale(employee, "1001", "store-2", "reg-1", businessDate));

        assertEquals(2, transactions.findByReceiptNumber("1001").size());
    }

    @Test
    void sameReceiptNumberIsRejectedForTheSameStoreRegisterAndBusinessDate() {
        Employee employee = employees.save(new Employee("cashier", "hash", EmployeeRole.CASHIER));
        LocalDate businessDate = LocalDate.of(2026, 10, 28);

        transactions.save(sale(employee, "1001", "store-1", "reg-1", businessDate));

        assertThrows(DataIntegrityViolationException.class, () ->
                transactions.saveAndFlush(sale(employee, "1001", "store-1", "reg-1", businessDate)));
    }

    private RetailTransaction sale(Employee employee, String receiptNumber, String storeId, String registerId,
                                   LocalDate businessDate) {
        RetailTransaction transaction = new RetailTransaction(
                TransactionType.SALE, TransactionStatus.COMPLETED, storeId, registerId, businessDate, employee);
        transaction.setReceiptNumber(receiptNumber);
        return transaction;
    }
}
