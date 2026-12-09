package com.returna.oraclepossim.service.activity;

import com.returna.oraclepossim.model.activity.ActivityEventType;
import com.returna.oraclepossim.model.activity.ActivityOutcome;
import com.returna.oraclepossim.model.catalog.Product;
import com.returna.oraclepossim.model.identity.Employee;
import com.returna.oraclepossim.model.identity.EmployeeRole;
import com.returna.oraclepossim.model.transaction.RetailTransaction;
import com.returna.oraclepossim.model.transaction.RetailTransactionLine;
import com.returna.oraclepossim.model.transaction.TransactionStatus;
import com.returna.oraclepossim.model.transaction.TransactionType;
import com.returna.oraclepossim.repository.activity.ActivityEventRepository;
import com.returna.oraclepossim.repository.catalog.ProductRepository;
import com.returna.oraclepossim.repository.identity.EmployeeRepository;
import com.returna.oraclepossim.repository.transaction.RetailTransactionRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest(properties = "spring.profiles.active=test")
@Transactional
class ActivityEventRecorderTest {

    @Autowired
    private ActivityEventRecorder recorder;

    @Autowired
    private ActivityEventRepository events;

    @Autowired
    private EmployeeRepository employees;

    @Autowired
    private ProductRepository products;

    @Autowired
    private RetailTransactionRepository transactions;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Test
    void rolledBackWorkDoesNotLeaveAnEvent() {
        String correlation = "rollback-" + UUID.randomUUID();
        TransactionTemplate separate = new TransactionTemplate(transactionManager);
        separate.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        assertThrows(IllegalStateException.class, () -> separate.executeWithoutResult(status -> {
            Employee actor = employees.save(new Employee("rollback-cashier", "hash", EmployeeRole.CASHIER));
            Product product = products.save(new Product("ROLL-" + UUID.randomUUID(), "Rollback", new BigDecimal("10.00")));
            RetailTransaction sale = new RetailTransaction(
                    TransactionType.SALE, TransactionStatus.COMPLETED, "001", "02",
                    LocalDate.of(2026, 10, 27), actor);
            sale.addLine(new RetailTransactionLine(product, BigDecimal.ONE, new BigDecimal("10.00")));
            transactions.save(sale);
            RetailTransaction returnTx = new RetailTransaction(
                    TransactionType.RETURN, TransactionStatus.IN_PROGRESS, "001", "02",
                    LocalDate.of(2026, 10, 27), actor);
            returnTx.setOriginalTransaction(sale);
            transactions.save(returnTx);
            recorder.append(new ActivityEventDraft(
                    ActivityEventType.RETURN_OPENED,
                    actor,
                    returnTx,
                    new BigDecimal("0.00"),
                    ActivityOutcome.COMMITTED,
                    correlation,
                    "rollback:" + correlation,
                    null));
            throw new IllegalStateException("rollback");
        }));

        assertTrue(events.findByCorrelationId(correlation).isEmpty());
    }
}
