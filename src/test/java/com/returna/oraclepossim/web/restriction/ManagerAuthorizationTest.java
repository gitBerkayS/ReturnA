package com.returna.oraclepossim.web.restriction;

import com.returna.oraclepossim.dto.restriction.RestrictionDecisionRequest;
import com.returna.oraclepossim.model.activity.ActivityEventType;
import com.returna.oraclepossim.model.decision.RefundDecision;
import com.returna.oraclepossim.model.exposure.ReservationState;
import com.returna.oraclepossim.model.identity.Customer;
import com.returna.oraclepossim.model.identity.Employee;
import com.returna.oraclepossim.model.identity.EmployeeRole;
import com.returna.oraclepossim.model.restriction.OperationalRestriction;
import com.returna.oraclepossim.model.restriction.RestrictionEventType;
import com.returna.oraclepossim.model.restriction.RestrictionScope;
import com.returna.oraclepossim.model.restriction.RestrictionState;
import com.returna.oraclepossim.model.transaction.TransactionStatus;
import com.returna.oraclepossim.repository.activity.ActivityEventRepository;
import com.returna.oraclepossim.repository.decision.RefundDecisionRepository;
import com.returna.oraclepossim.repository.exposure.ExposureReservationRepository;
import com.returna.oraclepossim.repository.identity.CustomerRepository;
import com.returna.oraclepossim.repository.identity.EmployeeRepository;
import com.returna.oraclepossim.repository.restriction.OperationalRestrictionRepository;
import com.returna.oraclepossim.repository.restriction.RestrictionEventRepository;
import com.returna.oraclepossim.repository.transaction.RetailTransactionRepository;
import com.returna.oraclepossim.service.restriction.RestrictionAuthorizationService;
import com.returna.oraclepossim.service.restriction.RestrictionReasons;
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
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Duration;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.reset;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "spring.profiles.active=test",
        "spring.datasource.url=jdbc:h2:mem:restriction-authorize;DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=30000",
        "spring.jpa.properties.jakarta.persistence.lock.timeout=15000",
        "possim.behaviour.enforcement=enforce",
        "possim.behaviour.manager-at=8",
        "possim.restriction.enforcement=enforce",
        "possim.restriction.authorization-ttl=PT30M",
        "possim.exposure.zone=UTC",
        "possim.tender.authorization-route=local"
})
@AutoConfigureMockMvc
@Import(ExposureTestClock.class)
class ManagerAuthorizationTest {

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
    private RestrictionEventRepository restrictionEvents;

    @Autowired
    private ActivityEventRepository activityEvents;

    @Autowired
    private RefundDecisionRepository decisions;

    @Autowired
    private ExposureReservationRepository reservations;

    @Autowired
    private RestrictionAuthorizationService authorizations;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private Clock clock;

    @MockitoSpyBean
    private RestrictionEventRepository eventSpy;

    private MutableClock time;
    private ReturnHarness harness;

    @BeforeEach
    void setUp() {
        reset(eventSpy);
        time = (MutableClock) clock;
        time.set(ExposureTestClock.START);
        harness = new ReturnHarness(mockMvc, employees, customers, products, transactions);
    }

    @Test
    void aManagerGrantDoesNotSettleTheHeldReturnOrClearTheOriginalEvidence() throws Exception {
        Employee cashier = harness.employee(EmployeeRole.CASHIER);
        Employee manager = harness.employee(EmployeeRole.MANAGER);
        Customer customer = harness.customer();
        long held = restrict(cashier, customer);
        OperationalRestriction row = one(customer.getId());
        String createdEvidence = restrictionEvents.findByRestrictionIdOrderByIdAsc(row.getId()).get(0).getEvidence();

        mockMvc.perform(post("/api/v1/returns/" + held + "/complete")
                        .with(user(manager.getUsername()).roles("MANAGER"))
                        .with(csrf()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("SCOPE_RESTRICTED"))
                .andExpect(jsonPath("$.state").value("ACTIVE"));
        assertEquals(RestrictionState.ACTIVE, one(customer.getId()).getState());

        mockMvc.perform(post("/api/v1/restrictions/" + row.getId() + "/decisions")
                        .with(user(cashier.getUsername()).roles("CASHIER"))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body("AUTHORIZE", customer.getId(), 1, "known", "100.00")))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/v1/restrictions/" + row.getId() + "/decisions")
                        .with(user(manager.getUsername()).roles("MANAGER"))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body("AUTHORIZE", customer.getId(), 1, "  ", "100.00")))
                .andExpect(status().isBadRequest());

        mockMvc.perform(post("/api/v1/restrictions/" + row.getId() + "/decisions")
                        .with(user(manager.getUsername()).roles("MANAGER"))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body("AUTHORIZE", customer.getId(), 1, "Customer confirmed identity", "100.00")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.state").value("AUTHORIZED"))
                .andExpect(jsonPath("$.cycle").value(1))
                .andExpect(jsonPath("$.canProceed").value(true))
                .andExpect(jsonPath("$.managerApprovalRequired").value(false))
                .andExpect(jsonPath("$.decision").value("AUTHORIZE"))
                .andExpect(jsonPath("$.actionSequence").value(1))
                .andExpect(jsonPath("$.authorizedBy").value(manager.getUsername()))
                .andExpect(jsonPath("$.behaviourScore").doesNotExist())
                .andExpect(jsonPath("$.exposure").doesNotExist());

        mockMvc.perform(get("/api/v1/restrictions/" + row.getId())
                        .with(user(manager.getUsername()).roles("MANAGER")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.canProceed").value(true))
                .andExpect(jsonPath("$.justification").value("Customer confirmed identity"));
        mockMvc.perform(get("/api/v1/restrictions/" + row.getId())
                        .with(user(cashier.getUsername()).roles("CASHIER")))
                .andExpect(status().isForbidden());

        OperationalRestriction granted = one(customer.getId());
        assertEquals(RestrictionReasons.BEHAVIOUR_MANAGER_THRESHOLD, granted.getReason());
        assertEquals(8, granted.getBehaviourScore());
        assertEquals(0, granted.getRemainingAmount().compareTo(new java.math.BigDecimal("100.00")));
        assertEquals(TransactionStatus.PENDING_MANAGER, transactions.findById(held).orElseThrow().getStatus());
        assertEquals(ReservationState.RESERVED, reservations.findByReturnTransactionId(held).orElseThrow().getState());
        assertEquals(createdEvidence, restrictionEvents.findByRestrictionIdOrderByIdAsc(granted.getId()).get(0).getEvidence());
        assertEquals(RestrictionEventType.AUTHORIZED,
                restrictionEvents.findByRestrictionIdOrderByIdAsc(granted.getId()).get(1).getEventType());
        assertTrue(activityEvents.findFirstByReturnTransactionIdAndTypeOrderByIdDesc(
                held, ActivityEventType.RESTRICTION_AUTHORIZED).isPresent());
    }

    @Test
    void theOpenerCannotApproveOrAuthorizeTheirOwnEmployeeRestriction() throws Exception {
        Employee opener = harness.employee(EmployeeRole.MANAGER);
        Employee other = harness.employee(EmployeeRole.MANAGER);
        Customer customer = harness.customer();
        long held = restrict(opener, customer);

        var selfApproval = mockMvc.perform(post("/api/v1/returns/" + held + "/manager-decisions")
                        .with(user(opener.getUsername()).roles("MANAGER"))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"decision\":\"APPROVE\",\"note\":\"mine\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("A manager cannot approve a return they opened"))
                .andExpect(jsonPath("$.status").value(409))
                .andReturn();
        assertEquals("A manager cannot approve a return they opened",
                selfApproval.getResolvedException().getMessage());
        assertEquals(TransactionStatus.PENDING_MANAGER, transactions.findById(held).orElseThrow().getStatus());

        mockMvc.perform(post("/api/v1/returns/" + held + "/manager-decisions")
                        .with(user(opener.getUsername()).roles("MANAGER"))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"decision\":\"DENY\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("DENIED"));
        assertEquals(RestrictionState.ACTIVE, one(customer.getId()).getState());

        long anonymous = complete(opener, null, "2500.00", "PENDING_MANAGER");
        OperationalRestriction employee = restrictions.findByScopeTypeAndSubjectId(
                RestrictionScope.EMPLOYEE, opener.getId()).orElseThrow();
        var selfAuthorization = mockMvc.perform(post("/api/v1/restrictions/" + employee.getId() + "/decisions")
                        .with(user(opener.getUsername()).roles("MANAGER"))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body("AUTHORIZE", "EMPLOYEE", opener.getId(), 1, "myself", "100.00")))
                .andExpect(status().isConflict())
                .andReturn();
        assertEquals("A manager cannot authorize their own employee restriction",
                selfAuthorization.getResolvedException().getMessage());
        assertEquals(RestrictionState.ACTIVE, restrictions.findByScopeTypeAndSubjectId(
                RestrictionScope.EMPLOYEE, opener.getId()).orElseThrow().getState());

        mockMvc.perform(post("/api/v1/restrictions/" + employee.getId() + "/decisions")
                        .with(user(other.getUsername()).roles("MANAGER"))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body("AUTHORIZE", "EMPLOYEE", opener.getId(), 1, "Another manager reviewed", "100.00")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.state").value("AUTHORIZED"));
        var stillBlocked = mockMvc.perform(post("/api/v1/returns/" + anonymous + "/manager-decisions")
                        .with(user(opener.getUsername()).roles("MANAGER"))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"decision\":\"APPROVE\"}"))
                .andExpect(status().isConflict())
                .andReturn();
        assertEquals("A manager cannot approve a return they opened",
                stillBlocked.getResolvedException().getMessage());
        assertEquals(TransactionStatus.PENDING_MANAGER, transactions.findById(anonymous).orElseThrow().getStatus());
        assertEquals(0, restrictions.findByScopeTypeAndSubjectId(RestrictionScope.EMPLOYEE, opener.getId())
                .orElseThrow().getRemainingAmount().compareTo(new java.math.BigDecimal("100.00")));
    }

    @Test
    void aCoveredGrantSettlesALaterRefundWithoutResettingRiskAndThenExhausts() throws Exception {
        Employee cashier = harness.employee(EmployeeRole.CASHIER);
        Employee manager = harness.employee(EmployeeRole.MANAGER);
        Customer customer = harness.customer();
        long held = restrict(cashier, customer);
        authorize(manager, one(customer.getId()), "15.00");

        long settled = complete(cashier, customer, "10.00", "COMPLETED");
        OperationalRestriction after = one(customer.getId());
        assertEquals(1, after.getCycle());
        assertEquals(RestrictionState.AUTHORIZED, after.getState());
        assertEquals(RestrictionReasons.BEHAVIOUR_MANAGER_THRESHOLD, after.currentReason());
        assertEquals(8, after.getBehaviourScore());
        assertEquals(0, after.getRemainingAmount().compareTo(new java.math.BigDecimal("5.00")));
        RefundDecision decision = decisions.findByReturnTransactionId(settled).orElseThrow();
        assertEquals("AUTHORIZATION_WITHIN_GRANT", decision.getGoverningReason());
        assertNotNull(decision.getCustomerScore());
        assertTrue(decision.getCustomerScore() >= 8);
        assertEquals(TransactionStatus.PENDING_MANAGER, transactions.findById(held).orElseThrow().getStatus());
        assertEquals(0, restrictionEvents.findByRestrictionIdOrderByIdAsc(after.getId()).stream()
                .filter(event -> event.getEventType() == RestrictionEventType.REACTIVATED).count());

        mockMvc.perform(post("/api/v1/returns")
                        .with(user(cashier.getUsername()).roles("CASHIER"))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"originalTransactionId\":" + saleOf(settled) + "}"))
                .andExpect(status().isCreated());
        long blocked = harness.ready(cashier, customer, "10.00", "1", sku()).returnId();
        mockMvc.perform(post("/api/v1/returns/" + blocked + "/complete")
                        .with(user(cashier.getUsername()).roles("CASHIER"))
                        .with(csrf()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("SCOPE_RESTRICTED"));
        mockMvc.perform(get("/api/v1/restrictions/" + after.getId())
                        .with(user(manager.getUsername()).roles("MANAGER")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.canProceed").value(true));
        assertEquals(TransactionStatus.READY_FOR_TENDER, transactions.findById(blocked).orElseThrow().getStatus());
        assertEquals(0, one(customer.getId()).getRemainingAmount().compareTo(new java.math.BigDecimal("5.00")));
        assertTrue(reservations.findByReturnTransactionId(blocked).isEmpty());

        mockMvc.perform(post("/api/v1/restrictions/" + after.getId() + "/decisions")
                        .with(user(manager.getUsername()).roles("MANAGER"))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body("AUTHORIZE", customer.getId(), 1, "Still over the line", "20.00")))
                .andExpect(status().isConflict());
        assertEquals(0, one(customer.getId()).getRemainingAmount().compareTo(new java.math.BigDecimal("5.00")));
        complete(cashier, customer, "5.00", "COMPLETED");
        assertEquals(0, one(customer.getId()).getRemainingAmount().compareTo(new java.math.BigDecimal("0.00")));
        assertEquals(RestrictionState.AUTHORIZED, one(customer.getId()).getState());

        mockMvc.perform(post("/api/v1/restrictions/" + after.getId() + "/decisions")
                        .with(user(manager.getUsername()).roles("MANAGER"))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body("AUTHORIZE", customer.getId(), 1, one(customer.getId()).getActionSequence(),
                                "Renewed after exhaustion", "12.00")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.cycle").value(1));
        assertEquals(0, one(customer.getId()).getRemainingAmount().compareTo(new java.math.BigDecimal("12.00")));
        assertEquals(1, one(customer.getId()).getCycle());
    }

    @Test
    void anExpiredGrantBlocksUntilANewDecisionReplacesIt() throws Exception {
        Employee cashier = harness.employee(EmployeeRole.CASHIER);
        Employee manager = harness.employee(EmployeeRole.MANAGER);
        Customer customer = harness.customer();
        restrict(cashier, customer);
        authorize(manager, one(customer.getId()), "40.00");
        long returnId = harness.ready(cashier, customer, "10.00", "1", sku()).returnId();
        time.set(ExposureTestClock.START.plus(Duration.ofMinutes(30)));
        mockMvc.perform(post("/api/v1/returns/" + returnId + "/complete")
                        .with(user(cashier.getUsername()).roles("CASHIER"))
                        .with(csrf()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("SCOPE_RESTRICTED"))
                .andExpect(jsonPath("$.state").value("AUTHORIZED"));
        assertEquals(RestrictionState.AUTHORIZED, one(customer.getId()).getState());
        assertEquals(0, one(customer.getId()).getRemainingAmount().compareTo(new java.math.BigDecimal("40.00")));

        mockMvc.perform(post("/api/v1/restrictions/" + one(customer.getId()).getId() + "/decisions")
                        .with(user(manager.getUsername()).roles("MANAGER"))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body("AUTHORIZE", customer.getId(), 1, one(customer.getId()).getActionSequence(),
                                "Renewed after expiry", "10.00")))
                .andExpect(status().isOk());
        assertEquals(0, one(customer.getId()).getRemainingAmount().compareTo(new java.math.BigDecimal("10.00")));
        assertTrue(one(customer.getId()).getExpiresAt().isAfter(time.instant()));
    }

    @Test
    void aNewReasonReactivatesTheSameRowAndKeepsTheFirstCycle() throws Exception {
        Employee cashier = harness.employee(EmployeeRole.CASHIER);
        Employee manager = harness.employee(EmployeeRole.MANAGER);
        Customer customer = harness.customer();
        long held = restrict(cashier, customer);
        authorize(manager, one(customer.getId()), "2000.00");
        long reactivated = complete(cashier, customer, "1500.00", "PENDING_MANAGER");

        OperationalRestriction row = one(customer.getId());
        assertEquals(2, row.getCycle());
        assertEquals(RestrictionState.ACTIVE, row.getState());
        assertEquals(RestrictionReasons.BEHAVIOUR_MANAGER_THRESHOLD, row.getReason());
        assertEquals(8, row.getBehaviourScore());
        assertNull(row.getRemainingAmount());
        assertEquals(RestrictionEventType.CREATED,
                restrictionEvents.findByRestrictionIdOrderByIdAsc(row.getId()).get(0).getEventType());
        assertTrue(restrictionEvents.findByRestrictionIdOrderByIdAsc(row.getId()).stream()
                .anyMatch(event -> event.getEventType() == RestrictionEventType.REACTIVATED));
        assertTrue(activityEvents.findByReturnTransactionIdIn(java.util.List.of(held, reactivated)).stream()
                .filter(event -> event.getType() == ActivityEventType.RESTRICTION_ACTIVATED).count() >= 2);
        assertEquals(TransactionStatus.PENDING_MANAGER, transactions.findById(reactivated).orElseThrow().getStatus());
        assertEquals(ReservationState.RESERVED, reservations.findByReturnTransactionId(reactivated).orElseThrow().getState());

        var stale = mockMvc.perform(post("/api/v1/restrictions/" + row.getId() + "/decisions")
                        .with(user(manager.getUsername()).roles("MANAGER"))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body("AUTHORIZE", customer.getId(), 1, "stale cycle", "20.00")))
                .andExpect(status().isConflict())
                .andReturn();
        assertEquals("The restriction cycle is no longer current", stale.getResolvedException().getMessage());
        assertEquals(RestrictionState.ACTIVE, one(customer.getId()).getState());
    }

    @Test
    void aDuplicateGrantDoesNotAddCapacityAndMaintainRestoresTheBlock() throws Exception {
        Employee cashier = harness.employee(EmployeeRole.CASHIER);
        Employee manager = harness.employee(EmployeeRole.MANAGER);
        Employee other = harness.employee(EmployeeRole.MANAGER);
        Customer customer = harness.customer();
        long held = restrict(cashier, customer);
        OperationalRestriction row = one(customer.getId());
        authorize(manager, row, "30.00");
        authorize(manager, row, "30.00");
        assertEquals(1, restrictionEvents.findByRestrictionIdOrderByIdAsc(row.getId()).stream()
                .filter(event -> event.getEventType() == RestrictionEventType.AUTHORIZED).count());
        assertEquals(0, one(customer.getId()).getRemainingAmount().compareTo(new java.math.BigDecimal("30.00")));

        mockMvc.perform(post("/api/v1/restrictions/" + row.getId() + "/decisions")
                        .with(user(other.getUsername()).roles("MANAGER"))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body("AUTHORIZE", customer.getId(), 1, "second manager", "30.00")))
                .andExpect(status().isConflict());
        mockMvc.perform(post("/api/v1/restrictions/" + row.getId() + "/decisions")
                        .with(user(manager.getUsername()).roles("MANAGER"))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body("AUTHORIZE", customer.getId(), 1, "different amount", "40.00")))
                .andExpect(status().isConflict());
        assertEquals(0, one(customer.getId()).getRemainingAmount().compareTo(new java.math.BigDecimal("30.00")));

        mockMvc.perform(post("/api/v1/restrictions/" + row.getId() + "/decisions")
                        .with(user(manager.getUsername()).roles("MANAGER"))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"decision":"MAINTAIN","scope":"CUSTOMER","subjectId":%d,"cycle":1,"justification":"Keep it restricted","authorizedAmount":10}
                                """.formatted(customer.getId())))
                .andExpect(status().isBadRequest());
        mockMvc.perform(post("/api/v1/restrictions/" + row.getId() + "/decisions")
                        .with(user(manager.getUsername()).roles("MANAGER"))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body("MAINTAIN", customer.getId(), 1, one(customer.getId()).getActionSequence(),
                                "Keep it restricted", null)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.state").value("ACTIVE"))
                .andExpect(jsonPath("$.canProceed").value(false));

        OperationalRestriction maintained = one(customer.getId());
        assertEquals(RestrictionReasons.BEHAVIOUR_MANAGER_THRESHOLD, maintained.getReason());
        assertNull(maintained.getRemainingAmount());
        assertEquals(3, restrictionEvents.findByRestrictionIdOrderByIdAsc(row.getId()).size());
        assertEquals(RestrictionEventType.CREATED,
                restrictionEvents.findByRestrictionIdOrderByIdAsc(row.getId()).get(0).getEventType());
        mockMvc.perform(post("/api/v1/returns")
                        .with(user(cashier.getUsername()).roles("CASHIER"))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"originalTransactionId\":" + saleOf(held) + "}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("SCOPE_RESTRICTED"))
                .andExpect(jsonPath("$.state").value("ACTIVE"));
    }

    @Test
    void aFailedAuditWriteRollsTheGrantBack() {
        Employee cashier = harness.employee(EmployeeRole.CASHIER);
        Employee manager = harness.employee(EmployeeRole.MANAGER);
        Customer customer = harness.customer();
        try {
            restrictUnchecked(cashier, customer);
        } catch (Exception ex) {
            throw new IllegalStateException(ex);
        }
        OperationalRestriction row = one(customer.getId());
        doThrow(new IllegalStateException("audit failed")).when(eventSpy).saveAndFlush(any());

        org.springframework.security.core.context.SecurityContextHolder.getContext().setAuthentication(
                new org.springframework.security.authentication.UsernamePasswordAuthenticationToken(
                        manager.getUsername(), "hash",
                        java.util.List.of(new org.springframework.security.core.authority.SimpleGrantedAuthority("ROLE_MANAGER"))));
        try {
            assertThrows(IllegalStateException.class, () -> authorizations.decide(row.getId(),
                    new RestrictionDecisionRequest("AUTHORIZE", "CUSTOMER", customer.getId(), 1,
                            "Should roll back", new java.math.BigDecimal("20.00"), 0)));
        } finally {
            org.springframework.security.core.context.SecurityContextHolder.clearContext();
        }
        OperationalRestriction reloaded = restrictions.findById(row.getId()).orElseThrow();
        assertEquals(RestrictionState.ACTIVE, reloaded.getState());
        assertNull(reloaded.getRemainingAmount());
        assertEquals(1, restrictionEvents.findByRestrictionIdOrderByIdAsc(row.getId()).size());
    }

    private void authorize(Employee manager, OperationalRestriction row, String amount) throws Exception {
        mockMvc.perform(post("/api/v1/restrictions/" + row.getId() + "/decisions")
                        .with(user(manager.getUsername()).roles("MANAGER"))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body("AUTHORIZE", row.getScopeType().name(), row.getSubjectId(), row.getCycle(),
                                row.getActionSequence(), "Customer confirmed identity", amount)))
                .andExpect(status().isOk());
    }

    private long restrict(Employee cashier, Customer customer) throws Exception {
        complete(cashier, customer, "10.00", "COMPLETED");
        complete(cashier, customer, "10.00", "COMPLETED");
        return complete(cashier, customer, "10.00", "PENDING_MANAGER");
    }

    private void restrictUnchecked(Employee cashier, Customer customer) throws Exception {
        restrict(cashier, customer);
    }

    private long complete(Employee cashier, Customer customer, String price, String expected) throws Exception {
        long returnId = harness.ready(cashier, customer, price, "1", sku()).returnId();
        mockMvc.perform(post("/api/v1/returns/" + returnId + "/complete")
                        .with(user(cashier.getUsername()).roles("CASHIER"))
                        .with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value(expected));
        return returnId;
    }

    private OperationalRestriction one(long customerId) {
        return restrictions.findByScopeTypeAndSubjectId(RestrictionScope.CUSTOMER, customerId).orElseThrow();
    }

    private long saleOf(long returnId) {
        return new TransactionTemplate(transactionManager).execute(status ->
                transactions.findById(returnId).orElseThrow().getOriginalTransaction().getId());
    }

    private static String body(String decision, long subjectId, int cycle, String justification, String amount) {
        return body(decision, "CUSTOMER", subjectId, cycle, 0, justification, amount);
    }

    private static String body(String decision, String scope, long subjectId, int cycle, String justification,
                               String amount) {
        return body(decision, scope, subjectId, cycle, 0, justification, amount);
    }

    private static String body(String decision, long subjectId, int cycle, int actionSequence,
                               String justification, String amount) {
        return body(decision, "CUSTOMER", subjectId, cycle, actionSequence, justification, amount);
    }

    private static String body(String decision, String scope, long subjectId, int cycle, int actionSequence,
                               String justification, String amount) {
        String amountJson = amount == null ? "" : ",\"authorizedAmount\":" + amount;
        return """
                {"decision":"%s","scope":"%s","subjectId":%d,"cycle":%d,"actionSequence":%d,"justification":"%s"%s}
                """.formatted(decision, scope, subjectId, cycle, actionSequence, justification, amountJson);
    }

    private static String sku() {
        return "auth-" + UUID.randomUUID();
    }
}
