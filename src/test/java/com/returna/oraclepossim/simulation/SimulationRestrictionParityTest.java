package com.returna.oraclepossim.simulation;

import com.returna.oraclepossim.model.catalog.Product;
import com.returna.oraclepossim.model.identity.Customer;
import com.returna.oraclepossim.model.identity.Employee;
import com.returna.oraclepossim.model.identity.EmployeeRole;
import com.returna.oraclepossim.model.transaction.RetailTransaction;
import com.returna.oraclepossim.model.transaction.RetailTransactionLine;
import com.returna.oraclepossim.model.transaction.TransactionStatus;
import com.returna.oraclepossim.model.transaction.TransactionType;
import com.returna.oraclepossim.repository.catalog.ProductRepository;
import com.returna.oraclepossim.repository.decision.RefundDecisionRepository;
import com.returna.oraclepossim.repository.identity.CustomerRepository;
import com.returna.oraclepossim.repository.identity.EmployeeRepository;
import com.returna.oraclepossim.repository.transaction.RetailTransactionRepository;
import com.returna.oraclepossim.service.behaviour.BehaviourPolicy;
import com.returna.oraclepossim.web.exposure.ReturnHarness;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * A later return after a restriction is refused by the API before a decision row exists.
 * The harness records that attempt as blocked and does not score it.
 */
@SpringBootTest(properties = {
        "spring.profiles.active=test",
        "spring.datasource.url=jdbc:h2:mem:sim-parity-restriction;DB_CLOSE_DELAY=-1",
        "possim.behaviour.enforcement=enforce",
        "possim.restriction.enforcement=enforce",
        "possim.tender.authorization-route=local",
        "possim.exposure.zone=UTC"
})
@AutoConfigureMockMvc
class SimulationRestrictionParityTest {

    private static final Instant T0 = Instant.parse("2026-07-06T15:00:00Z");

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

    @Autowired
    private RefundDecisionRepository decisions;

    private ReturnHarness harness;

    @BeforeEach
    void setUp() {
        harness = new ReturnHarness(mockMvc, employees, customers, products, transactions);
    }

    @Test
    void anActiveRestrictionBlocksTheNextReturnBeforeScoring() throws Exception {
        Employee cashier = harness.employee(EmployeeRole.CASHIER);
        Customer customer = harness.customer();
        for (int index = 0; index < 4; index++) {
            complete(cashier, customer, "COMPLETED");
        }
        complete(cashier, customer, "PENDING_MANAGER");
        long decisionsAfterHold = decisions.count();

        Product product = products.save(new Product("blocked-" + UUID.randomUUID(), "Blocked", new BigDecimal("10.00")));
        RetailTransaction sale = new RetailTransaction(
                TransactionType.SALE, TransactionStatus.COMPLETED, "001", "02",
                LocalDate.of(2026, 10, 27), cashier);
        sale.setReceiptNumber("rcpt-" + UUID.randomUUID());
        sale.setCustomer(customer);
        sale.addLine(new RetailTransactionLine(product, BigDecimal.ONE, new BigDecimal("10.00")));
        transactions.save(sale);

        mockMvc.perform(post("/api/v1/returns")
                        .with(user(cashier.getUsername()).roles("CASHIER"))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"originalTransactionId\":" + sale.getId() + "}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("SCOPE_RESTRICTED"));
        assertEquals(decisionsAfterHold, decisions.count());

        List<ReturnRecord> simulated = harnessSequence();
        assertEquals(5, simulated.stream().filter(ReturnRecord::scored).count());
        ReturnRecord blocked = simulated.get(5);
        assertTrue(blocked.blockedBeforeScore());
        assertFalse(blocked.scored());
        assertEquals("SCOPE_RESTRICTED", blocked.governingReason());
    }

    private void complete(Employee cashier, Customer customer, String status) throws Exception {
        long returnId = harness.ready(cashier, customer, "10.00", "1", "restrict-" + UUID.randomUUID()).returnId();
        mockMvc.perform(post("/api/v1/returns/" + returnId + "/complete")
                        .with(user(cashier.getUsername()).roles("CASHIER"))
                        .with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value(status));
    }

    private static List<ReturnRecord> harnessSequence() {
        List<Command> commands = new ArrayList<>();
        for (int index = 0; index < 6; index++) {
            commands.add(ReturnStep.at(T0.plus(index, ChronoUnit.HOURS))
                    .customer(1L)
                    .employee(10L)
                    .sale(8100L + index)
                    .amount("10.00")
                    .sku("BLOCK-" + index)
                    .role(GroundTruth.LEGITIMATE)
                    .build());
        }
        Scenario scenario = new Scenario("blocked", "blocked", "restriction stops the sixth return",
                Partition.CALIBRATION, GroundTruth.LEGITIMATE, true, "", "", "", "", commands);
        return SimulationHarness.run(scenario, PolicyProfile.RESTRICTIONS, new BehaviourPolicy(), Limits.defaults())
                .returns();
    }
}
