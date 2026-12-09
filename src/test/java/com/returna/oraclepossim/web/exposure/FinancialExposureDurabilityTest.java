package com.returna.oraclepossim.web.exposure;

import com.returna.oraclepossim.PosSimApplication;
import com.returna.oraclepossim.dto.returns.AddReturnItemRequest;
import com.returna.oraclepossim.dto.returns.CreateReturnRequest;
import com.returna.oraclepossim.dto.returns.SelectTenderRequest;
import com.returna.oraclepossim.model.catalog.Product;
import com.returna.oraclepossim.model.exposure.ReservationState;
import com.returna.oraclepossim.model.identity.Customer;
import com.returna.oraclepossim.model.identity.Employee;
import com.returna.oraclepossim.model.identity.EmployeeRole;
import com.returna.oraclepossim.model.transaction.RetailTransaction;
import com.returna.oraclepossim.model.transaction.RetailTransactionLine;
import com.returna.oraclepossim.model.transaction.TenderType;
import com.returna.oraclepossim.model.transaction.TransactionStatus;
import com.returna.oraclepossim.model.transaction.TransactionType;
import com.returna.oraclepossim.repository.catalog.ProductRepository;
import com.returna.oraclepossim.repository.exposure.ExposureReservationRepository;
import com.returna.oraclepossim.repository.identity.CustomerRepository;
import com.returna.oraclepossim.repository.identity.EmployeeRepository;
import com.returna.oraclepossim.repository.transaction.RetailTransactionRepository;
import com.returna.oraclepossim.service.returns.ReturnService;
import com.returna.oraclepossim.service.returns.TenderService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.Banner;
import org.springframework.boot.SpringApplication;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.sql.DriverManager;
import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * Opens a file database, shuts it down, and reads it from a new process-level application context.
 * This is the restart check. The in-memory dev database is not claimed to survive a restart.
 */
class FinancialExposureDurabilityTest {

    @TempDir
    Path directory;

    @Test
    void settledExposureSurvivesApplicationRestartOnFileDatabase() throws Exception {
        String url = "jdbc:h2:file:" + directory.resolve("possim").toAbsolutePath() + ";DB_CLOSE_ON_EXIT=FALSE";
        long customerId;
        long settledReturnId;
        try (ConfigurableApplicationContext first = start(url)) {
            Employee cashier = employee(first, "durable-cashier");
            Customer customer = first.getBean(CustomerRepository.class)
                    .save(new Customer("Durable", "durable@example.com", "5550199"));
            customerId = customer.getId();
            settledReturnId = refund(first, cashier, customer, "600.00", "durable-1").returnId();
            assertEquals(TransactionStatus.COMPLETED, settledReturnIdStatus(first, settledReturnId));
        }
        shutdown(url);

        try (ConfigurableApplicationContext second = start(url)) {
            var reservation = second.getBean(ExposureReservationRepository.class)
                    .findByReturnTransactionId(settledReturnId).orElseThrow();
            assertEquals(ReservationState.SETTLED, reservation.getState());
            assertNotNull(reservation.getSettledAt());
            assertEquals(0, reservation.getAmount().compareTo(new BigDecimal("600.00")));
            RetailTransaction stored = second.getBean(RetailTransactionRepository.class)
                    .findById(settledReturnId).orElseThrow();
            assertEquals(TransactionStatus.COMPLETED, stored.getStatus());
            assertNotNull(stored.getSettledAt());

            Employee cashier = second.getBean(EmployeeRepository.class).findByUsername("durable-cashier").orElseThrow();
            Customer customer = second.getBean(CustomerRepository.class).findById(customerId).orElseThrow();
            var secondRefund = refund(second, cashier, customer, "500.00", "durable-2");
            assertEquals(TransactionStatus.PENDING_MANAGER, secondRefund.status());
            assertEquals("STOP_LOSS", secondRefund.enforcement().code());
        }
        shutdown(url);
    }

    private static TransactionStatus settledReturnIdStatus(ConfigurableApplicationContext context, long returnId) {
        return context.getBean(RetailTransactionRepository.class).findById(returnId).orElseThrow().getStatus();
    }

    private static Refund refund(ConfigurableApplicationContext context, Employee cashier, Customer customer,
                                 String price, String sku) {
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
                cashier.getUsername(), "hash", List.of(new SimpleGrantedAuthority("ROLE_CASHIER"))));
        try {
            Product product = context.getBean(ProductRepository.class)
                    .save(new Product(sku, sku, new BigDecimal(price)));
            RetailTransaction sale = new RetailTransaction(
                    TransactionType.SALE, TransactionStatus.COMPLETED, "001", "02",
                    LocalDate.of(2026, 10, 27), cashier);
            sale.setReceiptNumber(sku);
            sale.setCustomer(customer);
            sale.addLine(new RetailTransactionLine(product, BigDecimal.ONE, new BigDecimal(price)));
            context.getBean(RetailTransactionRepository.class).save(sale);
            ReturnService returns = context.getBean(ReturnService.class);
            var created = returns.create(new CreateReturnRequest(sale.getId()));
            returns.addItem(created.returnId(), new AddReturnItemRequest(
                    sale.getLines().get(0).getId(), BigDecimal.ONE, "CHANGED_MIND", "NEW", null, null));
            TenderService tenders = context.getBean(TenderService.class);
            tenders.selectTender(created.returnId(), new SelectTenderRequest(TenderType.CASH, null));
            var completed = tenders.complete(created.returnId());
            return new Refund(completed.returnId(), completed.status(), completed.enforcement());
        } finally {
            SecurityContextHolder.clearContext();
        }
    }

    private static Employee employee(ConfigurableApplicationContext context, String username) {
        return context.getBean(EmployeeRepository.class)
                .save(new Employee(username, "hash", EmployeeRole.CASHIER));
    }

    private static ConfigurableApplicationContext start(String url) {
        SpringApplication application = new SpringApplication(PosSimApplication.class);
        application.setRegisterShutdownHook(false);
        application.setBannerMode(Banner.Mode.OFF);
        return application.run(
                "--spring.profiles.active=test",
                "--spring.datasource.url=" + url,
                "--spring.datasource.username=sa",
                "--spring.datasource.password=possim",
                "--server.port=0",
                "--spring.jpa.hibernate.ddl-auto=update");
    }

    private static void shutdown(String url) throws Exception {
        try (var connection = DriverManager.getConnection(url, "sa", "possim")) {
            connection.createStatement().execute("SHUTDOWN");
        }
    }

    private record Refund(long returnId, TransactionStatus status,
                          com.returna.oraclepossim.dto.exposure.EnforcementResponse enforcement) {
    }
}
