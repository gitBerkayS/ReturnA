package com.returna.oraclepossim.web.behaviour;

import com.returna.oraclepossim.model.behaviour.BehaviourEvaluation;
import com.returna.oraclepossim.model.identity.Employee;
import com.returna.oraclepossim.model.identity.EmployeeRole;
import com.returna.oraclepossim.repository.behaviour.BehaviourEvaluationRepository;
import com.returna.oraclepossim.repository.catalog.ProductRepository;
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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "spring.profiles.active=test",
        "spring.datasource.url=jdbc:h2:mem:behaviour-policy;DB_CLOSE_DELAY=-1",
        "possim.behaviour.policy-version=returna-behaviour-test",
        "possim.behaviour.elevated-at=15",
        "possim.behaviour.manager-at=25"
})
@AutoConfigureMockMvc
class BehaviourPolicyBindingTest {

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

    private ReturnHarness harness;

    @BeforeEach
    void setUp() {
        harness = new ReturnHarness(mockMvc, employees, customers, products, transactions);
    }

    @Test
    void theStoredEvaluationUsesTheConfiguredPolicyVersionAndThresholds() throws Exception {
        Employee cashier = harness.employee(EmployeeRole.CASHIER);
        long returnId = harness.ready(cashier, harness.customer(), "12.50", "1", "policy-" + UUID.randomUUID()).returnId();
        mockMvc.perform(post("/api/v1/returns/" + returnId + "/complete")
                        .with(user(cashier.getUsername()).roles("CASHIER"))
                        .with(csrf()))
                .andExpect(status().isOk());
        BehaviourEvaluation stored = evaluations.findByReturnTransactionIdOrderByIdAsc(returnId).get(0);
        assertEquals("returna-behaviour-test", stored.getPolicyVersion());
        assertEquals(15, stored.getElevatedAt());
        assertEquals(25, stored.getManagerAt());
        assertEquals(70, stored.getHighPriorityAt());
        assertEquals(0, stored.getCustomerScore());
        assertEquals("NORMAL", stored.getRecommendation());
    }
}
