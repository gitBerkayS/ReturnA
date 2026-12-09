package com.returna.oraclepossim.web.restriction;

import com.returna.oraclepossim.PosSimApplication;
import com.returna.oraclepossim.dto.returns.AddReturnItemRequest;
import com.returna.oraclepossim.dto.returns.CreateReturnRequest;
import com.returna.oraclepossim.dto.returns.SelectTenderRequest;
import com.returna.oraclepossim.exception.restriction.ScopeRestrictedException;
import com.returna.oraclepossim.model.catalog.Product;
import com.returna.oraclepossim.model.identity.Customer;
import com.returna.oraclepossim.model.identity.Employee;
import com.returna.oraclepossim.model.identity.EmployeeRole;
import com.returna.oraclepossim.model.restriction.OperationalRestriction;
import com.returna.oraclepossim.model.restriction.RestrictionScope;
import com.returna.oraclepossim.model.restriction.RestrictionState;
import com.returna.oraclepossim.model.transaction.RetailTransaction;
import com.returna.oraclepossim.model.transaction.RetailTransactionLine;
import com.returna.oraclepossim.model.transaction.TenderType;
import com.returna.oraclepossim.model.transaction.TransactionStatus;
import com.returna.oraclepossim.model.transaction.TransactionType;
import com.returna.oraclepossim.repository.catalog.ProductRepository;
import com.returna.oraclepossim.repository.identity.CustomerRepository;
import com.returna.oraclepossim.repository.identity.EmployeeRepository;
import com.returna.oraclepossim.repository.restriction.OperationalRestrictionRepository;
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
import static org.junit.jupiter.api.Assertions.assertThrows;

class RestrictionDurabilityTest {

    @TempDir
    Path directory;

    @Test
    void anActiveRestrictionSurvivesRestartAndIsNotClearedByAFreshProcess() throws Exception {
        String url = "jdbc:h2:file:" + directory.resolve("possim").toAbsolutePath() + ";DB_CLOSE_ON_EXIT=FALSE";
        long customerId;
        long restrictionId;
        long saleId;
        try (ConfigurableApplicationContext first = start(url)) {
            Employee cashier = employee(first, "restriction-cashier");
            Customer customer = first.getBean(CustomerRepository.class)
                    .save(new Customer("Restricted", "restricted@example.com", "5550188"));
            customerId = customer.getId();
            Settled firstRefund = settle(first, cashier, customer, "10.00", "durable-a");
            saleId = firstRefund.saleId();
            assertEquals(TransactionStatus.COMPLETED, firstRefund.status());
            assertEquals(TransactionStatus.COMPLETED, settle(first, cashier, customer, "10.00", "durable-b").status());
            assertEquals(TransactionStatus.PENDING_MANAGER, settle(first, cashier, customer, "10.00", "durable-c").status());
            OperationalRestriction restriction = first.getBean(OperationalRestrictionRepository.class)
                    .findByScopeTypeAndSubjectId(RestrictionScope.CUSTOMER, customerId).orElseThrow();
            restrictionId = restriction.getId();
            assertEquals(RestrictionState.ACTIVE, restriction.getState());
            assertNotNull(restriction.getCreatedAt());
        }
        shutdown(url);

        try (ConfigurableApplicationContext second = start(url)) {
            OperationalRestriction restriction = second.getBean(OperationalRestrictionRepository.class)
                    .findById(restrictionId).orElseThrow();
            assertEquals(RestrictionState.ACTIVE, restriction.getState());
            assertEquals(RestrictionScope.CUSTOMER, restriction.getScopeType());
            assertEquals(customerId, restriction.getSubjectId());
            Employee cashier = second.getBean(EmployeeRepository.class)
                    .findByUsername("restriction-cashier").orElseThrow();
            SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
                    cashier.getUsername(), "hash", List.of(new SimpleGrantedAuthority("ROLE_CASHIER"))));
            try {
                assertThrows(ScopeRestrictedException.class,
                        () -> second.getBean(ReturnService.class).create(new CreateReturnRequest(saleId)));
            } finally {
                SecurityContextHolder.clearContext();
            }
            assertEquals(RestrictionState.ACTIVE, second.getBean(OperationalRestrictionRepository.class)
                    .findById(restrictionId).orElseThrow().getState());
        }
        shutdown(url);
    }

    private static Settled settle(ConfigurableApplicationContext context, Employee cashier, Customer customer,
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
            return new Settled(sale.getId(), completed.status());
        } finally {
            SecurityContextHolder.clearContext();
        }
    }

    private static Employee employee(ConfigurableApplicationContext context, String username) {
        return context.getBean(EmployeeRepository.class).save(new Employee(username, "hash", EmployeeRole.CASHIER));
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
                "--spring.jpa.hibernate.ddl-auto=update",
                "--possim.behaviour.enforcement=enforce",
                "--possim.behaviour.manager-at=8",
                "--possim.restriction.enforcement=enforce",
                "--possim.exposure.zone=UTC",
                "--possim.tender.authorization-route=local");
    }

    private static void shutdown(String url) throws Exception {
        try (var connection = DriverManager.getConnection(url, "sa", "possim")) {
            connection.createStatement().execute("SHUTDOWN");
        }
    }

    private record Settled(long saleId, TransactionStatus status) {
    }
}
