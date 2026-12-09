package com.returna.oraclepossim.web.behaviour;

import com.returna.oraclepossim.model.exposure.ReservationState;
import com.returna.oraclepossim.model.identity.Customer;
import com.returna.oraclepossim.model.identity.Employee;
import com.returna.oraclepossim.model.identity.EmployeeRole;
import com.returna.oraclepossim.model.transaction.TransactionStatus;
import com.returna.oraclepossim.repository.behaviour.BehaviourEvaluationRepository;
import com.returna.oraclepossim.repository.catalog.ProductRepository;
import com.returna.oraclepossim.repository.exposure.ExposureReservationRepository;
import com.returna.oraclepossim.repository.identity.CustomerRepository;
import com.returna.oraclepossim.repository.identity.EmployeeRepository;
import com.returna.oraclepossim.repository.transaction.RetailTransactionRepository;
import com.returna.oraclepossim.service.behaviour.BehaviourMath;
import com.returna.oraclepossim.service.behaviour.BehaviourPolicy;
import com.returna.oraclepossim.service.behaviour.BehaviourShadowService;
import com.returna.oraclepossim.web.exposure.ReturnHarness;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.reset;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "spring.profiles.active=test",
        "spring.datasource.url=jdbc:h2:mem:behaviour-isolation;DB_CLOSE_DELAY=-1"
})
@AutoConfigureMockMvc
class BehaviourIsolationTest {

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
    private ExposureReservationRepository reservations;

    @Autowired
    private BehaviourShadowService shadow;

    @Autowired
    private BehaviourPolicy policy;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @MockitoSpyBean
    private BehaviourMath math;

    private ReturnHarness harness;

    @BeforeEach
    void setUp() {
        reset(math);
        harness = new ReturnHarness(mockMvc, employees, customers, products, transactions);
    }

    @Test
    void aBehaviourComputationFailureDoesNotChangeTheRefund() throws Exception {
        doThrow(new IllegalStateException("behaviour computation failed")).when(math).evaluate(any());
        Employee cashier = harness.employee(EmployeeRole.CASHIER);
        long returnId = harness.ready(cashier, harness.customer(), "40.00", "1", sku()).returnId();

        mockMvc.perform(post("/api/v1/returns/" + returnId + "/complete")
                        .with(user(cashier.getUsername()).roles("CASHIER"))
                        .with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("COMPLETED"))
                .andExpect(jsonPath("$.assessment").value(org.hamcrest.Matchers.nullValue()))
                .andExpect(jsonPath("$.enforcement").value(org.hamcrest.Matchers.nullValue()))
                .andExpect(jsonPath("$.behavioural").doesNotExist());

        assertEquals(TransactionStatus.COMPLETED, transactions.findById(returnId).orElseThrow().getStatus());
        assertEquals(ReservationState.SETTLED, reservations.findByReturnTransactionId(returnId).orElseThrow().getState());
        assertTrue(evaluations.findByReturnTransactionIdOrderByIdAsc(returnId).isEmpty());
    }

    @Test
    void aBehaviourPersistenceFailureDoesNotChangeTheRefund() throws Exception {
        Employee cashier = harness.employee(EmployeeRole.CASHIER);
        long returnId = harness.ready(cashier, harness.customer(), "40.00", "1", sku()).returnId();
        String version = policy.getPolicyVersion();
        policy.setPolicyVersion("x".repeat(80));
        try {
            mockMvc.perform(post("/api/v1/returns/" + returnId + "/complete")
                            .with(user(cashier.getUsername()).roles("CASHIER"))
                            .with(csrf()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("COMPLETED"))
                    .andExpect(jsonPath("$.assessment").value(org.hamcrest.Matchers.nullValue()))
                    .andExpect(jsonPath("$.enforcement").value(org.hamcrest.Matchers.nullValue()));
        } finally {
            policy.setPolicyVersion(version);
        }

        assertEquals(TransactionStatus.COMPLETED, transactions.findById(returnId).orElseThrow().getStatus());
        assertEquals(ReservationState.SETTLED, reservations.findByReturnTransactionId(returnId).orElseThrow().getState());
        assertTrue(evaluations.findByReturnTransactionIdOrderByIdAsc(returnId).isEmpty());
    }

    @Test
    void aShadowFailureInsideAnotherTransactionDoesNotRollThatTransactionBack() throws Exception {
        Employee cashier = harness.employee(EmployeeRole.CASHIER);
        Customer customer = harness.customer();
        long returnId = harness.ready(cashier, customer, "25.00", "1", sku()).returnId();
        mockMvc.perform(post("/api/v1/returns/" + returnId + "/complete")
                        .with(user(cashier.getUsername()).roles("CASHIER"))
                        .with(csrf()))
                .andExpect(status().isOk());
        assertEquals(1, evaluations.findByReturnTransactionIdOrderByIdAsc(returnId).size());

        String version = policy.getPolicyVersion();
        policy.setPolicyVersion("x".repeat(80));
        try {
            new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
                Customer loaded = customers.findById(customer.getId()).orElseThrow();
                loaded.setName("kept-after-shadow-failure");
                shadow.record(returnId);
            });
        } finally {
            policy.setPolicyVersion(version);
        }

        assertEquals("kept-after-shadow-failure", customers.findById(customer.getId()).orElseThrow().getName());
        assertEquals(TransactionStatus.COMPLETED, transactions.findById(returnId).orElseThrow().getStatus());
        assertEquals(ReservationState.SETTLED, reservations.findByReturnTransactionId(returnId).orElseThrow().getState());
        assertEquals(1, evaluations.findByReturnTransactionIdOrderByIdAsc(returnId).size());
    }

    private static String sku() {
        return "iso-" + UUID.randomUUID();
    }
}
