package com.returna.oraclepossim.web.restriction;

import com.returna.oraclepossim.PosSimApplication;
import com.returna.oraclepossim.dto.restriction.RestrictionDecisionRequest;
import com.returna.oraclepossim.dto.returns.AddReturnItemRequest;
import com.returna.oraclepossim.dto.returns.CreateReturnRequest;
import com.returna.oraclepossim.dto.returns.SelectTenderRequest;
import com.returna.oraclepossim.model.catalog.Product;
import com.returna.oraclepossim.model.identity.Customer;
import com.returna.oraclepossim.model.identity.Employee;
import com.returna.oraclepossim.model.identity.EmployeeRole;
import com.returna.oraclepossim.model.restriction.OperationalRestriction;
import com.returna.oraclepossim.model.restriction.RestrictionEventType;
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
import com.returna.oraclepossim.repository.restriction.RestrictionEventRepository;
import com.returna.oraclepossim.repository.transaction.RetailTransactionRepository;
import com.returna.oraclepossim.service.restriction.RestrictionAuthorizationService;
import com.returna.oraclepossim.service.restriction.RestrictionReasons;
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
import static org.junit.jupiter.api.Assertions.assertTrue;

class AuthorizationDurabilityTest {

    @TempDir
    Path directory;

    @Test
    void anAuthorizationSurvivesRestartAndStillBoundsTheNextRefund() throws Exception {
        String url = "jdbc:h2:file:" + directory.resolve("possim").toAbsolutePath() + ";DB_CLOSE_ON_EXIT=FALSE";
        long customerId;
        long restrictionId;
        long saleId;
        try (ConfigurableApplicationContext first = start(url)) {
            Employee cashier = employee(first, "grant-cashier", EmployeeRole.CASHIER);
            Employee manager = employee(first, "grant-manager", EmployeeRole.MANAGER);
            Customer customer = first.getBean(CustomerRepository.class)
                    .save(new Customer("Granted", "granted@example.com", "5550199"));
            customerId = customer.getId();
            Settled firstRefund = settle(first, cashier, customer, "10.00", "grant-a");
            saleId = firstRefund.saleId();
            assertEquals(TransactionStatus.COMPLETED, settle(first, cashier, customer, "10.00", "grant-b").status());
            assertEquals(TransactionStatus.PENDING_MANAGER, settle(first, cashier, customer, "10.00", "grant-c").status());
            OperationalRestriction restriction = first.getBean(OperationalRestrictionRepository.class)
                    .findByScopeTypeAndSubjectId(RestrictionScope.CUSTOMER, customerId).orElseThrow();
            restrictionId = restriction.getId();
            SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
                    manager.getUsername(), "hash", List.of(new SimpleGrantedAuthority("ROLE_MANAGER"))));
            try {
                first.getBean(RestrictionAuthorizationService.class).decide(restrictionId,
                        new RestrictionDecisionRequest("AUTHORIZE", "CUSTOMER", customerId, 1,
                                "Reviewed before restart", new BigDecimal("40.00"), 0));
            } finally {
                SecurityContextHolder.clearContext();
            }
        }
        shutdown(url);

        try (ConfigurableApplicationContext second = start(url)) {
            OperationalRestriction restriction = second.getBean(OperationalRestrictionRepository.class)
                    .findById(restrictionId).orElseThrow();
            assertEquals(RestrictionState.AUTHORIZED, restriction.getState());
            assertEquals(1, restriction.getCycle());
            assertEquals(RestrictionReasons.BEHAVIOUR_MANAGER_THRESHOLD, restriction.getReason());
            assertEquals(0, restriction.getRemainingAmount().compareTo(new BigDecimal("40.00")));
            assertNotNull(restriction.getExpiresAt());
            assertNotNull(restriction.getAuthorizedAt());
            var history = second.getBean(RestrictionEventRepository.class)
                    .findByRestrictionIdOrderByIdAsc(restrictionId);
            assertEquals(RestrictionEventType.CREATED, history.get(0).getEventType());
            assertTrue(history.stream().anyMatch(event -> event.getEventType() == RestrictionEventType.AUTHORIZED));

            Employee cashier = second.getBean(EmployeeRepository.class).findByUsername("grant-cashier").orElseThrow();
            Customer customer = second.getBean(CustomerRepository.class).findById(customerId).orElseThrow();
            SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
                    cashier.getUsername(), "hash", List.of(new SimpleGrantedAuthority("ROLE_CASHIER"))));
            try {
                var created = second.getBean(ReturnService.class).create(new CreateReturnRequest(saleId));
                assertNotNull(created.returnId());
                assertEquals(TransactionStatus.COMPLETED,
                        settle(second, cashier, customer, "10.00", "grant-d").status());
            } finally {
                SecurityContextHolder.clearContext();
            }
            OperationalRestriction after = second.getBean(OperationalRestrictionRepository.class)
                    .findById(restrictionId).orElseThrow();
            assertEquals(RestrictionState.AUTHORIZED, after.getState());
            assertEquals(1, after.getCycle());
            assertEquals(0, after.getRemainingAmount().compareTo(new BigDecimal("30.00")));
            assertEquals(RestrictionReasons.BEHAVIOUR_MANAGER_THRESHOLD, after.getReason());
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

    private static Employee employee(ConfigurableApplicationContext context, String username, EmployeeRole role) {
        return context.getBean(EmployeeRepository.class).save(new Employee(username, "hash", role));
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
                "--possim.restriction.authorization-ttl=PT30M",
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
