package com.returna.oraclepossim.web.returns;

import com.returna.oraclepossim.model.catalog.Product;
import com.returna.oraclepossim.model.decision.RefundDecision;
import com.returna.oraclepossim.model.exposure.ReservationState;
import com.returna.oraclepossim.model.identity.Customer;
import com.returna.oraclepossim.model.identity.Employee;
import com.returna.oraclepossim.model.identity.EmployeeRole;
import com.returna.oraclepossim.model.restriction.OperationalRestriction;
import com.returna.oraclepossim.model.restriction.RestrictionScope;
import com.returna.oraclepossim.model.restriction.RestrictionState;
import com.returna.oraclepossim.model.transaction.TransactionStatus;
import com.returna.oraclepossim.repository.catalog.ProductRepository;
import com.returna.oraclepossim.repository.decision.RefundDecisionRepository;
import com.returna.oraclepossim.repository.exposure.ExposureReservationRepository;
import com.returna.oraclepossim.repository.identity.CustomerRepository;
import com.returna.oraclepossim.repository.identity.EmployeeRepository;
import com.returna.oraclepossim.repository.restriction.OperationalRestrictionRepository;
import com.returna.oraclepossim.repository.transaction.RetailTransactionRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.math.BigDecimal;
import java.util.UUID;

import static org.hamcrest.Matchers.hasItem;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "spring.profiles.active=test",
        "spring.datasource.url=jdbc:h2:mem:blind-restriction;DB_CLOSE_DELAY=-1",
        "possim.behaviour.enforcement=enforce",
        "possim.restriction.enforcement=enforce",
        "possim.exposure.employee-limit=10.00",
        "possim.exposure.zone=UTC",
        "possim.tender.authorization-route=local"
})
@AutoConfigureMockMvc
class BlindReturnRestrictionTest {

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
    private OperationalRestrictionRepository restrictions;

    @Autowired
    private ExposureReservationRepository reservations;

    @Autowired
    private RefundDecisionRepository decisions;

    private Employee cashier;
    private Employee manager;
    private Customer customer;
    private Product product;

    @BeforeEach
    void setUp() {
        cashier = employees.save(new Employee("cashier-" + token(), "hash", EmployeeRole.CASHIER));
        manager = employees.save(new Employee("manager-" + token(), "hash", EmployeeRole.MANAGER));
        customer = customers.save(new Customer("Ada " + token(), token() + "@example.com", "p" + token()));
        product = products.save(new Product("sku-" + token(), "Bottle", new BigDecimal("12.50")));
    }

    @Test
    void anActiveRestrictionBlocksApprovalUntilTheGrantIsConsumed() throws Exception {
        long held = ready();
        mockMvc.perform(post("/api/v1/returns/" + held + "/complete")
                        .with(user(cashier.getUsername()).roles("CASHIER"))
                        .with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PENDING_MANAGER"))
                .andExpect(jsonPath("$.decision.governingReason").value("STOP_LOSS"))
                .andExpect(jsonPath("$.decision.reasonCodes", hasItem("BLIND_RETURN_REVIEW")))
                .andExpect(jsonPath("$.decision.behaviourApplied").value(true))
                .andExpect(jsonPath("$.decision.transactionScore").value(0));
        RefundDecision decision = decisions.findByReturnTransactionId(held).orElseThrow();
        assertEquals(customer.getId(), decision.getCustomerId());
        assertEquals(cashier.getId(), decision.getEmployeeId());
        OperationalRestriction employee = restrictions.findByScopeTypeAndSubjectId(
                RestrictionScope.EMPLOYEE, cashier.getId()).orElseThrow();
        assertEquals(RestrictionState.ACTIVE, employee.getState());
        assertTrue(restrictions.findByScopeTypeAndSubjectId(RestrictionScope.CUSTOMER, customer.getId()).isEmpty());

        mockMvc.perform(post("/api/v1/returns")
                        .with(user(cashier.getUsername()).roles("CASHIER"))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(blind(customer.getId())))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("SCOPE_RESTRICTED"))
                .andExpect(jsonPath("$.scope").value("EMPLOYEE"));
        mockMvc.perform(post("/api/v1/returns/" + held + "/manager-decisions")
                        .with(user(manager.getUsername()).roles("MANAGER"))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"decision\":\"APPROVE\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("SCOPE_RESTRICTED"));
        assertEquals(TransactionStatus.PENDING_MANAGER, transactions.findById(held).orElseThrow().getStatus());
        assertEquals(ReservationState.RESERVED, reservations.findByReturnTransactionId(held).orElseThrow().getState());

        grant(employee, "20.00");
        assertEquals(TransactionStatus.PENDING_MANAGER, transactions.findById(held).orElseThrow().getStatus());
        mockMvc.perform(post("/api/v1/returns/" + held + "/manager-decisions")
                        .with(user(manager.getUsername()).roles("MANAGER"))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"decision\":\"APPROVE\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("COMPLETED"));
        assertEquals(0, remaining(cashier.getId()).compareTo(new BigDecimal("7.50")));

        long second = ready();
        mockMvc.perform(post("/api/v1/returns/" + second + "/complete")
                        .with(user(cashier.getUsername()).roles("CASHIER"))
                        .with(csrf()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("SCOPE_RESTRICTED"));
        assertEquals(0, remaining(cashier.getId()).compareTo(new BigDecimal("7.50")));
        assertTrue(reservations.findByReturnTransactionId(second).isEmpty());
        assertEquals(TransactionStatus.READY_FOR_TENDER, transactions.findById(second).orElseThrow().getStatus());
    }

    private long ready() throws Exception {
        MvcResult created = mockMvc.perform(post("/api/v1/returns")
                        .with(user(cashier.getUsername()).roles("CASHIER"))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(blind(customer.getId())))
                .andExpect(status().isCreated())
                .andReturn();
        long returnId = ((Number) com.jayway.jsonpath.JsonPath.read(created.getResponse().getContentAsString(), "$.returnId")).longValue();
        mockMvc.perform(post("/api/v1/returns/" + returnId + "/items")
                        .with(user(cashier.getUsername()).roles("CASHIER"))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"sku":"%s","quantity":1,"reasonCode":"CHANGED_MIND","condition":"NEW"}
                                """.formatted(product.getSku())))
                .andExpect(status().isCreated());
        mockMvc.perform(put("/api/v1/returns/" + returnId + "/tender")
                        .with(user(cashier.getUsername()).roles("CASHIER"))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"tenderType\":\"STORE_CREDIT\"}"))
                .andExpect(status().isOk());
        return returnId;
    }

    private void grant(OperationalRestriction row, String amount) throws Exception {
        mockMvc.perform(post("/api/v1/restrictions/" + row.getId() + "/decisions")
                        .with(user(manager.getUsername()).roles("MANAGER"))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"decision":"AUTHORIZE","scope":"EMPLOYEE","subjectId":%d,"cycle":%d,"actionSequence":%d,"justification":"One blind refund","authorizedAmount":%s}
                                """.formatted(row.getSubjectId(), row.getCycle(), row.getActionSequence(), amount)))
                .andExpect(status().isOk());
    }

    private BigDecimal remaining(long employeeId) {
        return restrictions.findByScopeTypeAndSubjectId(RestrictionScope.EMPLOYEE, employeeId)
                .orElseThrow().getRemainingAmount();
    }

    private static String blind(long customerId) {
        return """
                {"returnBasis":"BLIND","customerId":%d,"storeId":"001","registerId":"02"}
                """.formatted(customerId);
    }

    private static String token() {
        return UUID.randomUUID().toString().substring(0, 8);
    }
}
