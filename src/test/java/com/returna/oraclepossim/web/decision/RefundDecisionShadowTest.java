package com.returna.oraclepossim.web.decision;

import com.returna.oraclepossim.model.behaviour.BehaviourEvaluation;
import com.returna.oraclepossim.model.exposure.ReservationState;
import com.returna.oraclepossim.model.identity.Customer;
import com.returna.oraclepossim.model.identity.Employee;
import com.returna.oraclepossim.model.identity.EmployeeRole;
import com.returna.oraclepossim.repository.behaviour.BehaviourEvaluationRepository;
import com.returna.oraclepossim.repository.catalog.ProductRepository;
import com.returna.oraclepossim.repository.decision.RefundDecisionRepository;
import com.returna.oraclepossim.repository.exposure.ExposureReservationRepository;
import com.returna.oraclepossim.repository.identity.CustomerRepository;
import com.returna.oraclepossim.repository.identity.EmployeeRepository;
import com.returna.oraclepossim.repository.transaction.RetailTransactionRepository;
import com.returna.oraclepossim.web.exposure.ReturnHarness;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;

import java.util.UUID;

import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.nullValue;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "spring.profiles.active=test",
        "spring.datasource.url=jdbc:h2:mem:refund-shadow;DB_CLOSE_DELAY=-1",
        "possim.behaviour.enforcement=shadow",
        "possim.tender.authorization-route=local"
})
@AutoConfigureMockMvc
class RefundDecisionShadowTest {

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
    void shadowModeSettlesAManagerLevelScoreWithoutUsingIt() throws Exception {
        Employee cashier = harness.employee(EmployeeRole.CASHIER);
        Customer customer = harness.customer();
        for (int index = 0; index < 4; index++) {
            complete(cashier, harness.ready(cashier, customer, "10.00", "1", sku()).returnId());
        }
        long fifth = harness.ready(cashier, customer, "10.00", "1", sku()).returnId();

        mockMvc.perform(post("/api/v1/returns/" + fifth + "/complete")
                        .with(user(cashier.getUsername()).roles("CASHIER"))
                        .with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("COMPLETED"))
                .andExpect(jsonPath("$.enforcement").value(nullValue()))
                .andExpect(jsonPath("$.decision.outcome").value("APPROVE"))
                .andExpect(jsonPath("$.decision.mode").value("SHADOW"))
                .andExpect(jsonPath("$.decision.behaviourApplied").value(false))
                .andExpect(jsonPath("$.decision.behaviourRecommendation").value(nullValue()))
                .andExpect(jsonPath("$.decision.transactionScore").value(nullValue()))
                .andExpect(jsonPath("$.decision.reasonCodes", hasItem("BEHAVIOUR_SHADOW")))
                .andExpect(jsonPath("$.decision.behaviourPolicyVersion").value("returna-behaviour-v1.1"));

        BehaviourEvaluation shadow = evaluations.findByReturnTransactionIdOrderByIdAsc(fifth).get(0);
        assertEquals(1, evaluations.findByReturnTransactionIdOrderByIdAsc(fifth).size());
        assertEquals("MANAGER_APPROVAL_RECOMMENDED", shadow.getRecommendation());
        assertFalse(decisions.findByReturnTransactionId(fifth).orElseThrow().isBehaviourApplied());
        assertNull(decisions.findByReturnTransactionId(fifth).orElseThrow().getBehaviourRecommendation());
        assertEquals(ReservationState.SETTLED, reservations.findByReturnTransactionId(fifth).orElseThrow().getState());
    }

    private void complete(Employee cashier, long returnId) throws Exception {
        mockMvc.perform(post("/api/v1/returns/" + returnId + "/complete")
                        .with(user(cashier.getUsername()).roles("CASHIER"))
                        .with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("COMPLETED"));
    }

    private static String sku() {
        return "shadow-" + UUID.randomUUID();
    }
}
