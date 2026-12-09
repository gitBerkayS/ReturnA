package com.returna.oraclepossim.simulation;

import com.returna.oraclepossim.authorization.AuthorizationDecision;
import com.returna.oraclepossim.model.behaviour.BehaviourEvaluation;
import com.returna.oraclepossim.model.decision.RefundDecision;
import com.returna.oraclepossim.model.exposure.ReservationState;
import com.returna.oraclepossim.model.identity.Customer;
import com.returna.oraclepossim.model.identity.Employee;
import com.returna.oraclepossim.model.identity.EmployeeRole;
import com.returna.oraclepossim.repository.behaviour.BehaviourEvaluationRepository;
import com.returna.oraclepossim.repository.decision.RefundDecisionRepository;
import com.returna.oraclepossim.repository.exposure.ExposureReservationRepository;
import com.returna.oraclepossim.repository.identity.CustomerRepository;
import com.returna.oraclepossim.repository.identity.EmployeeRepository;
import com.returna.oraclepossim.repository.catalog.ProductRepository;
import com.returna.oraclepossim.repository.transaction.RetailTransactionRepository;
import com.returna.oraclepossim.web.exposure.ReturnHarness;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * One shadow completion through the return API, compared with the same sequence in the harness.
 */
@SpringBootTest(properties = {
        "spring.profiles.active=test",
        "spring.datasource.url=jdbc:h2:mem:sim-parity-shadow;DB_CLOSE_DELAY=-1",
        "possim.behaviour.enforcement=shadow",
        "possim.restriction.enforcement=off",
        "possim.tender.authorization-route=local",
        "possim.exposure.zone=UTC"
})
@AutoConfigureMockMvc
class SimulationParityTest {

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
    private BehaviourEvaluationRepository evaluations;

    @Autowired
    private RefundDecisionRepository decisions;

    @Autowired
    private ExposureReservationRepository reservations;

    private ReturnHarness harness;

    @BeforeEach
    void setUp() {
        harness = new ReturnHarness(mockMvc, employees, customers, products, transactions);
    }

    @Test
    void shadowSettlementMatchesTheHarnessAndStoresThePostCompletionScore() throws Exception {
        Employee cashier = harness.employee(EmployeeRole.CASHIER);
        Customer customer = harness.customer();
        long fifth = 0;
        for (int index = 0; index < 5; index++) {
            long returnId = harness.ready(cashier, customer, "10.00", "1", "parity-" + UUID.randomUUID()).returnId();
            fifth = returnId;
            mockMvc.perform(post("/api/v1/returns/" + returnId + "/complete")
                            .with(user(cashier.getUsername()).roles("CASHIER"))
                            .with(csrf()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("COMPLETED"));
        }

        RefundDecision decision = decisions.findByReturnTransactionId(fifth).orElseThrow();
        BehaviourEvaluation stored = evaluations.findByReturnTransactionIdOrderByIdAsc(fifth).get(0);
        org.junit.jupiter.api.Assertions.assertFalse(decision.isBehaviourApplied());
        org.junit.jupiter.api.Assertions.assertEquals("APPROVE", decision.getOutcome());
        org.junit.jupiter.api.Assertions.assertEquals("SHADOW", decision.getMode());
        org.junit.jupiter.api.Assertions.assertNull(decision.getCustomerScore());
        org.junit.jupiter.api.Assertions.assertEquals(40, stored.getCustomerScore());
        org.junit.jupiter.api.Assertions.assertEquals(4, stored.getEmployeeScore());
        org.junit.jupiter.api.Assertions.assertEquals(ReservationState.SETTLED,
                reservations.findByReturnTransactionId(fifth).orElseThrow().getState());

        ReturnRecord harnessReturn = harnessSequence().get(4);
        org.junit.jupiter.api.Assertions.assertEquals(AuthorizationDecision.APPROVE, harnessReturn.unattended());
        org.junit.jupiter.api.Assertions.assertTrue(harnessReturn.settled());
        org.junit.jupiter.api.Assertions.assertEquals(stored.getCustomerScore(), harnessReturn.customerScore());
        org.junit.jupiter.api.Assertions.assertEquals(stored.getEmployeeScore(), harnessReturn.employeeScore());
        org.junit.jupiter.api.Assertions.assertEquals(stored.getTransactionScore(), harnessReturn.transactionScore());
        org.junit.jupiter.api.Assertions.assertEquals(stored.getRecommendation(), harnessReturn.recommendation());
    }

    private static List<ReturnRecord> harnessSequence() {
        List<Command> commands = new ArrayList<>();
        for (int index = 0; index < 5; index++) {
            commands.add(ReturnStep.at(T0.plus(index, ChronoUnit.MINUTES))
                    .customer(1L)
                    .employee(10L)
                    .sale(8000L + index)
                    .amount("10.00")
                    .sku("PARITY-" + index)
                    .role(GroundTruth.LEGITIMATE)
                    .build());
        }
        Scenario scenario = new Scenario("parity", "parity", "five shadow completions", Partition.CALIBRATION,
                GroundTruth.LEGITIMATE, true, "", "", "", "", commands);
        return SimulationHarness.run(scenario, PolicyProfile.CURRENT_SHADOW, new com.returna.oraclepossim.service.behaviour.BehaviourPolicy(),
                Limits.defaults()).returns();
    }
}
