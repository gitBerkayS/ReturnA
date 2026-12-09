package com.returna.oraclepossim.web.restriction;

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
import com.returna.oraclepossim.repository.decision.RefundDecisionRepository;
import com.returna.oraclepossim.repository.exposure.ExposureReservationRepository;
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
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.util.EnumSet;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "spring.profiles.active=test",
        "spring.datasource.url=jdbc:h2:mem:returning-grant;DB_CLOSE_DELAY=-1",
        "possim.behaviour.enforcement=shadow",
        "possim.restriction.enforcement=enforce",
        "possim.restriction.authorization-ttl=PT30M",
        "possim.exposure.zone=UTC",
        "possim.tender.authorization-route=local"
})
@AutoConfigureMockMvc
@Import(ExposureTestClock.class)
class ReturningCustomerGrantTest {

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
    private RefundDecisionRepository decisions;

    @Autowired
    private ExposureReservationRepository reservations;

    @Autowired
    private PlatformTransactionManager transactionManager;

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
    void settlementConsumesTheReturningGrantAndALargerRefundDoesNot() throws Exception {
        Employee cashier = harness.employee(EmployeeRole.CASHIER);
        Employee manager = harness.employee(EmployeeRole.MANAGER);
        Customer purchaser = harness.customer();
        Customer returning = harness.customer();
        grant(manager, restrict(harness.employee(EmployeeRole.CASHIER), returning), "80.00");

        long settled = associated(cashier, purchaser, returning, "30.00");
        mockMvc.perform(post("/api/v1/returns/" + settled + "/complete")
                        .with(user(cashier.getUsername()).roles("CASHIER"))
                        .with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("COMPLETED"))
                .andExpect(jsonPath("$.originalPurchaserId").value(purchaser.getId()))
                .andExpect(jsonPath("$.returningCustomerId").value(returning.getId()));
        assertEquals(0, remaining(returning.getId()).compareTo(new BigDecimal("50.00")));
        RefundDecision decision = decisions.findByReturnTransactionId(settled).orElseThrow();
        assertEquals(purchaser.getId(), decision.getCustomerId());
        assertExposure(purchaser.getId(), returning.getId(), settled);

        long blocked = associated(cashier, purchaser, returning, "60.00");
        mockMvc.perform(post("/api/v1/returns/" + blocked + "/complete")
                        .with(user(cashier.getUsername()).roles("CASHIER"))
                        .with(csrf()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("SCOPE_RESTRICTED"))
                .andExpect(jsonPath("$.scope").value("CUSTOMER"));
        assertEquals(0, remaining(returning.getId()).compareTo(new BigDecimal("50.00")));
        assertTrue(reservations.findByReturnTransactionId(blocked).isEmpty());
        assertEquals(TransactionStatus.READY_FOR_TENDER, transactions.findById(blocked).orElseThrow().getStatus());
    }

    @Test
    void oneCustomerWhoIsBothIdentitiesIsChargedOnce() throws Exception {
        Employee cashier = harness.employee(EmployeeRole.CASHIER);
        Employee manager = harness.employee(EmployeeRole.MANAGER);
        Customer customer = harness.customer();
        grant(manager, restrict(harness.employee(EmployeeRole.CASHIER), customer), "200.00");

        long returnId = associated(cashier, customer, customer, "40.00");
        mockMvc.perform(post("/api/v1/returns/" + returnId + "/complete")
                        .with(user(cashier.getUsername()).roles("CASHIER"))
                        .with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("COMPLETED"));
        assertEquals(0, remaining(customer.getId()).compareTo(new BigDecimal("160.00")));
        assertEquals(purchaserId(returnId), customer.getId());
        long restrictionId = restrictions.findByScopeTypeAndSubjectId(RestrictionScope.CUSTOMER, customer.getId())
                .orElseThrow().getId();
        assertEquals(1, events.findByRestrictionIdOrderByIdAsc(restrictionId).stream()
                .filter(event -> event.getEventType() == RestrictionEventType.CONSUMED)
                .count());
    }

    @Test
    void aHoldAndADenialLeaveTheReturningGrantAndApprovalSpendsIt() throws Exception {
        Employee cashier = harness.employee(EmployeeRole.CASHIER);
        Employee manager = harness.employee(EmployeeRole.MANAGER);
        Customer purchaser = harness.customer();
        Customer returning = harness.customer();
        grant(manager, restrict(harness.employee(EmployeeRole.CASHIER), returning), "2000.00");

        long denied = associated(cashier, purchaser, returning, "1500.00");
        mockMvc.perform(post("/api/v1/returns/" + denied + "/complete")
                        .with(user(cashier.getUsername()).roles("CASHIER"))
                        .with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PENDING_MANAGER"));
        assertEquals(0, remaining(returning.getId()).compareTo(new BigDecimal("2000.00")));
        mockMvc.perform(post("/api/v1/returns/" + denied + "/manager-decisions")
                        .with(user(manager.getUsername()).roles("MANAGER"))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"decision\":\"DENY\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("DENIED"));
        assertEquals(0, remaining(returning.getId()).compareTo(new BigDecimal("2000.00")));
        assertEquals(ReservationState.RELEASED, reservations.findByReturnTransactionId(denied).orElseThrow().getState());

        Customer approvedPurchaser = harness.customer();
        long approved = associated(cashier, approvedPurchaser, returning, "1500.00");
        mockMvc.perform(post("/api/v1/returns/" + approved + "/complete")
                        .with(user(cashier.getUsername()).roles("CASHIER"))
                        .with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PENDING_MANAGER"));
        assertEquals(0, remaining(returning.getId()).compareTo(new BigDecimal("2000.00")));
        grant(manager, restrictions.findByScopeTypeAndSubjectId(RestrictionScope.CUSTOMER, approvedPurchaser.getId())
                .orElseThrow(), "2000.00");
        mockMvc.perform(post("/api/v1/returns/" + approved + "/manager-decisions")
                        .with(user(manager.getUsername()).roles("MANAGER"))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"decision\":\"APPROVE\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("COMPLETED"))
                .andExpect(jsonPath("$.returningCustomerId").value(returning.getId()));
        assertEquals(0, remaining(returning.getId()).compareTo(new BigDecimal("500.00")));
        assertEquals(0, remaining(approvedPurchaser.getId()).compareTo(new BigDecimal("500.00")));
        assertEquals(approvedPurchaser.getId(), decisions.findByReturnTransactionId(approved).orElseThrow().getCustomerId());
        assertExposure(approvedPurchaser.getId(), returning.getId(), approved);
    }

    @Test
    void anExpiredGrantAndALaterActiveRestrictionBlockTheReturn() throws Exception {
        Employee cashier = harness.employee(EmployeeRole.CASHIER);
        Employee manager = harness.employee(EmployeeRole.MANAGER);
        Customer purchaser = harness.customer();
        Customer returning = harness.customer();
        grant(manager, restrict(harness.employee(EmployeeRole.CASHIER), returning), "100.00");
        long expired = associated(cashier, purchaser, returning, "20.00");
        time.set(ExposureTestClock.START.plus(Duration.ofMinutes(31)));
        mockMvc.perform(post("/api/v1/returns/" + expired + "/complete")
                        .with(user(cashier.getUsername()).roles("CASHIER"))
                        .with(csrf()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("SCOPE_RESTRICTED"));
        assertEquals(0, remaining(returning.getId()).compareTo(new BigDecimal("100.00")));
        assertEquals(RestrictionState.AUTHORIZED, restrictions.findByScopeTypeAndSubjectId(
                RestrictionScope.CUSTOMER, returning.getId()).orElseThrow().getState());
        assertTrue(reservations.findByReturnTransactionId(expired).isEmpty());

        time.set(ExposureTestClock.START);
        Customer laterPurchaser = harness.customer();
        Customer laterReturning = harness.customer();
        long open = associated(cashier, laterPurchaser, laterReturning, "15.00");
        restrict(harness.employee(EmployeeRole.CASHIER), laterReturning);
        MvcResult items = mockMvc.perform(get("/api/v1/returns/" + open + "/items")
                        .with(user(cashier.getUsername()).roles("CASHIER")))
                .andExpect(status().isOk())
                .andReturn();
        Number lineId = com.jayway.jsonpath.JsonPath.read(items.getResponse().getContentAsString(), "$[0].returnItemId");
        mockMvc.perform(patch("/api/v1/returns/" + open + "/items/" + lineId.longValue())
                        .with(user(cashier.getUsername()).roles("CASHIER"))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"quantity\":1,\"reasonCode\":\"CHANGED_MIND\",\"condition\":\"NEW\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("SCOPE_RESTRICTED"));
        mockMvc.perform(post("/api/v1/returns/" + open + "/complete")
                        .with(user(cashier.getUsername()).roles("CASHIER"))
                        .with(csrf()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("SCOPE_RESTRICTED"));
        mockMvc.perform(get("/api/v1/returns/" + open).with(user(cashier.getUsername()).roles("CASHIER")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("READY_FOR_TENDER"))
                .andExpect(jsonPath("$.returningCustomerId").value(laterReturning.getId()));
        assertTrue(reservations.findByReturnTransactionId(open).isEmpty());
    }

    private void assertExposure(long purchaserId, long returningId, long returnId) {
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            assertTrue(reservations.findForCustomer(purchaserId, EnumSet.of(ReservationState.SETTLED)).stream()
                    .anyMatch(row -> row.getReturnTransaction().getId().equals(returnId)));
            assertTrue(reservations.findForCustomer(returningId, EnumSet.allOf(ReservationState.class)).stream()
                    .noneMatch(row -> row.getReturnTransaction().getId().equals(returnId)));
        });
    }

    private long purchaserId(long returnId) {
        return new TransactionTemplate(transactionManager).execute(status ->
                transactions.findById(returnId).orElseThrow().getCustomer().getId());
    }

    private long associated(Employee cashier, Customer purchaser, Customer returning, String price) throws Exception {
        long returnId = harness.ready(cashier, purchaser, price, "1", sku()).returnId();
        mockMvc.perform(patch("/api/v1/returns/" + returnId)
                        .with(user(cashier.getUsername()).roles("CASHIER"))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"returningCustomerId\":" + returning.getId() + "}"))
                .andExpect(status().isOk());
        return returnId;
    }

    private OperationalRestriction restrict(Employee cashier, Customer customer) throws Exception {
        long returnId = harness.ready(cashier, customer, "1500.00", "1", sku()).returnId();
        mockMvc.perform(post("/api/v1/returns/" + returnId + "/complete")
                        .with(user(cashier.getUsername()).roles("CASHIER"))
                        .with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PENDING_MANAGER"));
        return restrictions.findByScopeTypeAndSubjectId(RestrictionScope.CUSTOMER, customer.getId()).orElseThrow();
    }

    private void grant(Employee manager, OperationalRestriction row, String amount) throws Exception {
        mockMvc.perform(post("/api/v1/restrictions/" + row.getId() + "/decisions")
                        .with(user(manager.getUsername()).roles("MANAGER"))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"decision":"AUTHORIZE","scope":"CUSTOMER","subjectId":%d,"cycle":%d,"actionSequence":%d,"justification":"Bounded refund","authorizedAmount":%s}
                                """.formatted(row.getSubjectId(), row.getCycle(), row.getActionSequence(), amount)))
                .andExpect(status().isOk());
    }

    private BigDecimal remaining(long customerId) {
        return restrictions.findByScopeTypeAndSubjectId(RestrictionScope.CUSTOMER, customerId)
                .orElseThrow().getRemainingAmount();
    }

    private static String sku() {
        return "ret-" + UUID.randomUUID();
    }
}
