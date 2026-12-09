package com.returna.oraclepossim.web.restriction;

import com.returna.oraclepossim.model.identity.Customer;
import com.returna.oraclepossim.model.identity.Employee;
import com.returna.oraclepossim.model.identity.EmployeeRole;
import com.returna.oraclepossim.model.restriction.OperationalRestriction;
import com.returna.oraclepossim.model.restriction.RestrictionEventType;
import com.returna.oraclepossim.model.restriction.RestrictionScope;
import com.returna.oraclepossim.model.restriction.RestrictionState;
import com.returna.oraclepossim.repository.identity.CustomerRepository;
import com.returna.oraclepossim.repository.identity.EmployeeRepository;
import com.returna.oraclepossim.repository.restriction.OperationalRestrictionRepository;
import com.returna.oraclepossim.repository.restriction.RestrictionEventRepository;
import com.returna.oraclepossim.repository.transaction.RetailTransactionRepository;
import com.returna.oraclepossim.web.exposure.ExposureTestClock;
import com.returna.oraclepossim.web.exposure.MutableClock;
import com.returna.oraclepossim.web.exposure.ReturnHarness;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.time.Clock;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "spring.profiles.active=test",
        "spring.datasource.url=jdbc:h2:mem:restriction-replay;DB_CLOSE_DELAY=-1",
        "possim.behaviour.enforcement=enforce",
        "possim.behaviour.manager-at=8",
        "possim.restriction.enforcement=enforce",
        "possim.restriction.authorization-ttl=PT30M",
        "possim.exposure.zone=UTC",
        "possim.tender.authorization-route=local"
})
@AutoConfigureMockMvc
@Import(ExposureTestClock.class)
class AuthorizationReplayTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private EmployeeRepository employees;

    @Autowired
    private CustomerRepository customers;

    @Autowired
    private com.returna.oraclepossim.repository.catalog.ProductRepository products;

    @Autowired
    private RetailTransactionRepository transactions;

    @Autowired
    private OperationalRestrictionRepository restrictions;

    @Autowired
    private RestrictionEventRepository events;

    @Autowired
    private Clock clock;

    private MutableClock time;
    private ReturnHarness harness;

    @BeforeEach
    void setUp() {
        time = (MutableClock) clock;
        time.set(ExposureTestClock.START);
        harness = new ReturnHarness(mockMvc, employees, customers, products, transactions);
    }

    @Test
    void aRepeatedRequestDoesNotReplenishAnExhaustedOrExpiredGrant() throws Exception {
        Employee cashier = harness.employee(EmployeeRole.CASHIER);
        Employee manager = harness.employee(EmployeeRole.MANAGER);
        Customer customer = harness.customer();
        restrict(cashier, customer);
        OperationalRestriction row = one(customer.getId());
        String original = decision("AUTHORIZE", customer.getId(), 0, "Customer confirmed identity", "15.00");
        mockMvc.perform(post("/api/v1/restrictions/" + row.getId() + "/decisions")
                        .with(user(manager.getUsername()).roles("MANAGER"))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(original))
                .andExpect(status().isOk());
        complete(cashier, customer, "15.00", "COMPLETED");
        assertEquals(0, one(customer.getId()).getRemainingAmount().compareTo(new BigDecimal("0.00")));

        mockMvc.perform(post("/api/v1/restrictions/" + row.getId() + "/decisions")
                        .with(user(manager.getUsername()).roles("MANAGER"))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(original))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("The restriction has changed since this decision was read"));
        assertEquals(0, one(customer.getId()).getRemainingAmount().compareTo(new BigDecimal("0.00")));
        assertEquals(1, authorized(row.getId()));

        int exhausted = one(customer.getId()).getActionSequence();
        mockMvc.perform(post("/api/v1/restrictions/" + row.getId() + "/decisions")
                        .with(user(manager.getUsername()).roles("MANAGER"))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(decision("AUTHORIZE", customer.getId(), exhausted, "A new review", "12.00")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.actionSequence").value(exhausted + 1));
        assertEquals(0, one(customer.getId()).getRemainingAmount().compareTo(new BigDecimal("12.00")));
        assertEquals(2, authorized(row.getId()));

        String acceptedRenewal = decision("AUTHORIZE", customer.getId(), exhausted, "A new review", "12.00");
        time.set(one(customer.getId()).getExpiresAt());
        mockMvc.perform(post("/api/v1/restrictions/" + row.getId() + "/decisions")
                        .with(user(manager.getUsername()).roles("MANAGER"))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(acceptedRenewal))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("The restriction has changed since this decision was read"));
        assertEquals(0, one(customer.getId()).getRemainingAmount().compareTo(new BigDecimal("12.00")));
        assertEquals(time.instant(), one(customer.getId()).getExpiresAt());

        mockMvc.perform(post("/api/v1/restrictions/" + row.getId() + "/decisions")
                        .with(user(manager.getUsername()).roles("MANAGER"))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(decision("AUTHORIZE", customer.getId(), one(customer.getId()).getActionSequence(),
                                "Reviewed again after expiry", "8.00")))
                .andExpect(status().isOk());
        assertEquals(0, one(customer.getId()).getRemainingAmount().compareTo(new BigDecimal("8.00")));
        assertTrue(one(customer.getId()).getExpiresAt().isAfter(time.instant()));
        assertEquals(3, authorized(row.getId()));
    }

    @Test
    void aStaleMaintainCannotClearANewerGrantAndADifferentRequestIsNotARetry() throws Exception {
        Employee cashier = harness.employee(EmployeeRole.CASHIER);
        Employee manager = harness.employee(EmployeeRole.MANAGER);
        Employee other = harness.employee(EmployeeRole.MANAGER);
        Customer customer = harness.customer();
        restrict(cashier, customer);
        long id = one(customer.getId()).getId();
        mockMvc.perform(post("/api/v1/restrictions/" + id + "/decisions")
                        .with(user(manager.getUsername()).roles("MANAGER"))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(decision("AUTHORIZE", customer.getId(), 0, "Customer confirmed identity", "30.00")))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/v1/restrictions/" + id + "/decisions")
                        .with(user(manager.getUsername()).roles("MANAGER"))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(decision("AUTHORIZE", customer.getId(), 0, "A different note", "30.00")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("The restriction has changed since this decision was read"));
        mockMvc.perform(post("/api/v1/restrictions/" + id + "/decisions")
                        .with(user(other.getUsername()).roles("MANAGER"))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(decision("AUTHORIZE", customer.getId(), one(customer.getId()).getActionSequence(),
                                "Customer confirmed identity", "30.00")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("This restriction cycle already has an authorization"));
        mockMvc.perform(post("/api/v1/restrictions/" + id + "/decisions")
                        .with(user(manager.getUsername()).roles("MANAGER"))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(decision("MAINTAIN", customer.getId(), 0, "Keep it restricted", null)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("The restriction has changed since this decision was read"));

        OperationalRestriction live = one(customer.getId());
        assertEquals(RestrictionState.AUTHORIZED, live.getState());
        assertEquals(0, live.getRemainingAmount().compareTo(new BigDecimal("30.00")));
        assertEquals(1, authorized(id));
        assertTrue(events.findByRestrictionIdOrderByIdAsc(id).stream()
                .noneMatch(event -> event.getEventType() == RestrictionEventType.MAINTAINED));
    }

    @Test
    void aJustificationOfOnlyControlCharactersIsRejected() throws Exception {
        Employee cashier = harness.employee(EmployeeRole.CASHIER);
        Employee manager = harness.employee(EmployeeRole.MANAGER);
        Customer customer = harness.customer();
        restrict(cashier, customer);
        long id = one(customer.getId()).getId();
        decide(manager, id, customer.getId(), "\\u0001".repeat(1000));
        assertEquals(RestrictionState.ACTIVE, one(customer.getId()).getState());
        assertEquals(1, events.findByRestrictionIdOrderByIdAsc(id).size());
        assertEquals(RestrictionEventType.CREATED, events.findByRestrictionIdOrderByIdAsc(id).get(0).getEventType());
    }

    @Test
    void anAuthorizationWhoseEvidenceDoesNotFitIsRejected() throws Exception {
        Employee cashier = harness.employee(EmployeeRole.CASHIER);
        Employee manager = harness.employee(EmployeeRole.MANAGER);
        Customer customer = harness.customer();
        restrict(cashier, customer);
        long id = one(customer.getId()).getId();
        String justification = "a" + "\\u0001".repeat(998) + "a";
        mockMvc.perform(post("/api/v1/restrictions/" + id + "/decisions")
                        .with(user(manager.getUsername()).roles("MANAGER"))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"decision":"AUTHORIZE","scope":"CUSTOMER","subjectId":%d,"cycle":1,"actionSequence":0,"justification":"%s","authorizedAmount":10.00}
                                """.formatted(customer.getId(), justification)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Justification is too long to record"))
                .andExpect(jsonPath("$.status").value(400));
        assertEquals(RestrictionState.ACTIVE, one(customer.getId()).getState());
        assertEquals(1, events.findByRestrictionIdOrderByIdAsc(id).size());
        assertEquals(RestrictionEventType.CREATED, events.findByRestrictionIdOrderByIdAsc(id).get(0).getEventType());
    }

    private void decide(Employee manager, long restrictionId, long subjectId, String justification) throws Exception {
        mockMvc.perform(post("/api/v1/restrictions/" + restrictionId + "/decisions")
                        .with(user(manager.getUsername()).roles("MANAGER"))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"decision":"AUTHORIZE","scope":"CUSTOMER","subjectId":%d,"cycle":1,"actionSequence":0,"justification":"%s","authorizedAmount":10.00}
                                """.formatted(subjectId, justification)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("A justification is required"))
                .andExpect(jsonPath("$.status").value(400));
    }

    private void restrict(Employee cashier, Customer customer) throws Exception {
        complete(cashier, customer, "10.00", "COMPLETED");
        complete(cashier, customer, "10.00", "COMPLETED");
        complete(cashier, customer, "10.00", "PENDING_MANAGER");
    }

    private void complete(Employee cashier, Customer customer, String price, String expected) throws Exception {
        long returnId = harness.ready(cashier, customer, price, "1", "replay-" + UUID.randomUUID()).returnId();
        mockMvc.perform(post("/api/v1/returns/" + returnId + "/complete")
                        .with(user(cashier.getUsername()).roles("CASHIER"))
                        .with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value(expected));
    }

    private OperationalRestriction one(long customerId) {
        return restrictions.findByScopeTypeAndSubjectId(RestrictionScope.CUSTOMER, customerId).orElseThrow();
    }

    private long authorized(long restrictionId) {
        return events.findByRestrictionIdOrderByIdAsc(restrictionId).stream()
                .filter(event -> event.getEventType() == RestrictionEventType.AUTHORIZED)
                .count();
    }

    private static String decision(String name, long subjectId, int sequence, String justification, String amount) {
        String amountJson = amount == null ? "" : ",\"authorizedAmount\":" + amount;
        return """
                {"decision":"%s","scope":"CUSTOMER","subjectId":%d,"cycle":1,"actionSequence":%d,"justification":"%s"%s}
                """.formatted(name, subjectId, sequence, justification, amountJson);
    }
}
