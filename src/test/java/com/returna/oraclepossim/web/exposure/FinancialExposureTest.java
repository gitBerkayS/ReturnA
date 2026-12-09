package com.returna.oraclepossim.web.exposure;

import com.returna.oraclepossim.model.exposure.ExposureReservation;
import com.returna.oraclepossim.model.exposure.ReservationState;
import com.returna.oraclepossim.model.identity.Customer;
import com.returna.oraclepossim.model.identity.Employee;
import com.returna.oraclepossim.model.identity.EmployeeRole;
import com.returna.oraclepossim.model.transaction.RetailTransaction;
import com.returna.oraclepossim.model.transaction.RetailTransactionLine;
import com.returna.oraclepossim.model.transaction.TransactionStatus;
import com.returna.oraclepossim.model.transaction.TransactionType;
import com.returna.oraclepossim.repository.catalog.ProductRepository;
import com.returna.oraclepossim.repository.exposure.ExposureReservationRepository;
import com.returna.oraclepossim.repository.identity.CustomerRepository;
import com.returna.oraclepossim.repository.identity.EmployeeRepository;
import com.returna.oraclepossim.repository.transaction.RetailTransactionRepository;
import com.returna.oraclepossim.service.exposure.ExposurePolicy;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.lang.reflect.Field;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

import static org.hamcrest.Matchers.closeTo;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = "spring.profiles.active=test")
@AutoConfigureMockMvc
@Import(ExposureTestClock.class)
@TestPropertySource(properties = "possim.exposure.zone=UTC")
@Transactional
class FinancialExposureTest {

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
    private ExposureReservationRepository reservations;

    @Autowired
    private EntityManager entityManager;

    @Autowired
    private Clock clock;

    private ReturnHarness harness;
    private MutableClock time;

    @BeforeEach
    void setUp() {
        harness = new ReturnHarness(mockMvc, employees, customers, products, transactions);
        time = (MutableClock) clock;
        time.set(ExposureTestClock.START);
    }

    @Test
    void localRouteSettlesBelowAndAtTheCustomerLimitAndHoldsAboveIt() throws Exception {
        Employee cashier = harness.employee(EmployeeRole.CASHIER);
        Customer customer = harness.customer();

        long below = harness.ready(cashier, customer, "999.99", "1", sku()).returnId();
        complete(cashier, below)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("COMPLETED"))
                .andExpect(jsonPath("$.assessment").value(nullValue()))
                .andExpect(jsonPath("$.enforcement").value(nullValue()));
        assertEquals(ReservationState.SETTLED, reservation(below).getState());

        Customer exact = harness.customer();
        long sixHundred = harness.ready(cashier, exact, "600.00", "1", sku()).returnId();
        long fourHundred = harness.ready(cashier, exact, "400.00", "1", sku()).returnId();
        complete(cashier, sixHundred).andExpect(jsonPath("$.status").value("COMPLETED"));
        complete(cashier, fourHundred).andExpect(jsonPath("$.status").value("COMPLETED"));
        assertEquals(ReservationState.SETTLED, reservation(sixHundred).getState());
        assertEquals(ReservationState.SETTLED, reservation(fourHundred).getState());

        long cent = harness.ready(cashier, exact, "0.01", "1", sku()).returnId();
        complete(cashier, cent)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PENDING_MANAGER"))
                .andExpect(jsonPath("$.assessment").value(nullValue()))
                .andExpect(jsonPath("$.enforcement.code").value("STOP_LOSS"))
                .andExpect(jsonPath("$.enforcement.policyVersion").value(ExposurePolicy.DEFAULT_VERSION))
                .andExpect(jsonPath("$.enforcement.currency").value("CAD"))
                .andExpect(jsonPath("$.enforcement.retryable").value(false))
                .andExpect(jsonPath("$.enforcement.amount").value(closeTo(0.01, 0.0001)))
                .andExpect(jsonPath("$.enforcement.scopes[0].type").value("CUSTOMER"))
                .andExpect(jsonPath("$.enforcement.scopes[0].exceeded").value(true))
                .andExpect(jsonPath("$.enforcement.scopes[0].exposure").value(closeTo(1000.01, 0.0001)))
                .andExpect(jsonPath("$.enforcement.scopes[0].limit").value(closeTo(1000.00, 0.0001)))
                .andExpect(jsonPath("$.enforcement.scopes[0].windowEndInclusive").value(true))
                .andExpect(jsonPath("$.enforcement.scopes[1].type").value("EMPLOYEE"))
                .andExpect(jsonPath("$.enforcement.scopes[1].exceeded").value(false));
        assertEquals(ReservationState.RESERVED, reservation(cent).getState());

        mockMvc.perform(get("/api/v1/returns/" + cent).with(user(cashier.getUsername()).roles("CASHIER")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.enforcement.code").value("STOP_LOSS"));
        mockMvc.perform(post("/api/v1/returns/" + cent + "/complete")
                        .with(user(cashier.getUsername()).roles("CASHIER"))
                        .with(csrf()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("STOP_LOSS"))
                .andExpect(jsonPath("$.message").value("Return is waiting for manager review"))
                .andExpect(jsonPath("$.enforcement.code").value("STOP_LOSS"));
    }

    @Test
    void aSingleRefundAboveTheCustomerLimitIsHeld() throws Exception {
        Employee cashier = harness.employee(EmployeeRole.CASHIER);
        Customer customer = harness.customer();
        long returnId = harness.ready(cashier, customer, "1000.01", "1", sku()).returnId();
        complete(cashier, returnId)
                .andExpect(jsonPath("$.status").value("PENDING_MANAGER"))
                .andExpect(jsonPath("$.enforcement.scopes[0].exceeded").value(true))
                .andExpect(jsonPath("$.enforcement.scopes[1].exceeded").value(false))
                .andExpect(jsonPath("$.enforcement.scopes[0].limit").value(closeTo(1000.00, 0.0001)));
    }

    @Test
    void employeeLimitIsIndependentOfTheCustomerLimit() throws Exception {
        Employee cashier = harness.employee(EmployeeRole.CASHIER);
        Customer first = harness.customer();
        Customer second = harness.customer();
        Customer third = harness.customer();
        complete(cashier, harness.ready(cashier, first, "1000.00", "1", sku()).returnId())
                .andExpect(jsonPath("$.status").value("COMPLETED"));
        complete(cashier, harness.ready(cashier, second, "1000.00", "1", sku()).returnId())
                .andExpect(jsonPath("$.status").value("COMPLETED"));
        long held = harness.ready(cashier, third, "0.01", "1", sku()).returnId();
        complete(cashier, held)
                .andExpect(jsonPath("$.status").value("PENDING_MANAGER"))
                .andExpect(jsonPath("$.enforcement.scopes[0].type").value("CUSTOMER"))
                .andExpect(jsonPath("$.enforcement.scopes[0].exceeded").value(false))
                .andExpect(jsonPath("$.enforcement.scopes[0].exposure").value(closeTo(0.01, 0.0001)))
                .andExpect(jsonPath("$.enforcement.scopes[1].type").value("EMPLOYEE"))
                .andExpect(jsonPath("$.enforcement.scopes[1].exceeded").value(true))
                .andExpect(jsonPath("$.enforcement.scopes[1].exposure").value(closeTo(2000.01, 0.0001)))
                .andExpect(jsonPath("$.enforcement.scopes[1].limit").value(closeTo(2000.00, 0.0001)))
                .andExpect(jsonPath("$.enforcement.scopes[1].windowEndInclusive").value(false));
    }

    @Test
    void anonymousSalesAreNotPooledAndStillCountForTheEmployee() throws Exception {
        Employee cashier = harness.employee(EmployeeRole.CASHIER);
        long first = harness.ready(cashier, null, "600.00", "1", sku()).returnId();
        long second = harness.ready(cashier, null, "600.00", "1", sku()).returnId();
        complete(cashier, first).andExpect(jsonPath("$.status").value("COMPLETED"));
        complete(cashier, second)
                .andExpect(jsonPath("$.status").value("COMPLETED"))
                .andExpect(jsonPath("$.enforcement").value(nullValue()));

        Employee busy = harness.employee(EmployeeRole.CASHIER);
        complete(busy, harness.ready(busy, null, "700.00", "1", sku()).returnId())
                .andExpect(jsonPath("$.status").value("COMPLETED"));
        complete(busy, harness.ready(busy, null, "700.00", "1", sku()).returnId())
                .andExpect(jsonPath("$.status").value("COMPLETED"));
        complete(busy, harness.ready(busy, null, "700.00", "1", sku()).returnId())
                .andExpect(jsonPath("$.status").value("PENDING_MANAGER"))
                .andExpect(jsonPath("$.enforcement.scopes", hasSize(1)))
                .andExpect(jsonPath("$.enforcement.scopes[0].type").value("EMPLOYEE"))
                .andExpect(jsonPath("$.enforcement.scopes[0].exceeded").value(true))
                .andExpect(jsonPath("$.enforcement.scopes[0].exposure").value(closeTo(2100.00, 0.0001)));
    }

    @Test
    void fractionalQuantityUsesHalfUpAndCountsOnce() throws Exception {
        Employee cashier = harness.employee(EmployeeRole.CASHIER);
        Customer customer = harness.customer();
        long returnId = harness.ready(cashier, customer, "10.01", "0.5", sku()).returnId();
        complete(cashier, returnId).andExpect(jsonPath("$.status").value("COMPLETED"));
        assertEquals(0, reservation(returnId).getAmount().compareTo(new BigDecimal("5.01")));
        assertEquals(ReservationState.SETTLED, reservation(returnId).getState());
    }

    @Test
    void managerApprovalSettlesTheHeldReturnWithoutRaisingTheCeiling() throws Exception {
        Employee cashier = harness.employee(EmployeeRole.CASHIER);
        Employee manager = harness.employee(EmployeeRole.MANAGER);
        Customer customer = harness.customer();
        long held = harness.ready(cashier, customer, "1000.01", "1", sku()).returnId();
        complete(cashier, held).andExpect(jsonPath("$.status").value("PENDING_MANAGER"));

        mockMvc.perform(post("/api/v1/returns/" + held + "/manager-decisions")
                        .with(user(manager.getUsername()).roles("MANAGER"))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"decision\":\"APPROVE\",\"note\":\"Desk verified\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("COMPLETED"))
                .andExpect(jsonPath("$.assessment").value(nullValue()))
                .andExpect(jsonPath("$.enforcement.code").value("STOP_LOSS"))
                .andExpect(jsonPath("$.enforcement.scopes[0].limit").value(closeTo(1000.00, 0.0001)))
                .andExpect(jsonPath("$.managerReview.decision").value("APPROVE"));
        ExposureReservation settled = reservation(held);
        assertEquals(ReservationState.SETTLED, settled.getState());
        assertNotNull(settled.getSettledAt());
        assertNotNull(transactions.findById(held).orElseThrow().getSettledAt());

        long next = harness.ready(cashier, customer, "10.00", "1", sku()).returnId();
        complete(cashier, next)
                .andExpect(jsonPath("$.status").value("PENDING_MANAGER"))
                .andExpect(jsonPath("$.enforcement.scopes[0].exposure").value(closeTo(1010.01, 0.0001)))
                .andExpect(jsonPath("$.enforcement.scopes[0].limit").value(closeTo(1000.00, 0.0001)));
    }

    @Test
    void aManagerNoteUsesTheJustificationTrim() throws Exception {
        Employee cashier = harness.employee(EmployeeRole.CASHIER);
        Employee manager = harness.employee(EmployeeRole.MANAGER);
        long controlsOnly = harness.ready(cashier, harness.customer(), "1000.01", "1", sku()).returnId();
        complete(cashier, controlsOnly).andExpect(jsonPath("$.status").value("PENDING_MANAGER"));
        mockMvc.perform(post("/api/v1/returns/" + controlsOnly + "/manager-decisions")
                        .with(user(manager.getUsername()).roles("MANAGER"))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"decision\":\"APPROVE\",\"note\":\"" + "\\u0001".repeat(8) + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.managerReview.note").value(nullValue()));

        long padded = harness.ready(cashier, harness.customer(), "1000.01", "1", sku()).returnId();
        complete(cashier, padded).andExpect(jsonPath("$.status").value("PENDING_MANAGER"));
        mockMvc.perform(post("/api/v1/returns/" + padded + "/manager-decisions")
                        .with(user(manager.getUsername()).roles("MANAGER"))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"decision\":\"DENY\",\"note\":\"\\u0001Desk verified\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.managerReview.note").value("Desk verified"));

        long tooLong = harness.ready(cashier, harness.customer(), "1000.01", "1", sku()).returnId();
        complete(cashier, tooLong).andExpect(jsonPath("$.status").value("PENDING_MANAGER"));
        mockMvc.perform(post("/api/v1/returns/" + tooLong + "/manager-decisions")
                        .with(user(manager.getUsername()).roles("MANAGER"))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"decision\":\"DENY\",\"note\":\"" + "a".repeat(1001) + "\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Manager note must be 1000 characters or fewer"));
        assertEquals(TransactionStatus.PENDING_MANAGER, transactions.findById(tooLong).orElseThrow().getStatus());
    }

    @Test
    void managerDenialReleasesExposure() throws Exception {
        Employee cashier = harness.employee(EmployeeRole.CASHIER);
        Employee manager = harness.employee(EmployeeRole.MANAGER);
        Customer customer = harness.customer();
        long held = harness.ready(cashier, customer, "1000.01", "1", sku()).returnId();
        complete(cashier, held).andExpect(jsonPath("$.status").value("PENDING_MANAGER"));
        mockMvc.perform(post("/api/v1/returns/" + held + "/manager-decisions")
                        .with(user(manager.getUsername()).roles("MANAGER"))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"decision\":\"DENY\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("DENIED"))
                .andExpect(jsonPath("$.enforcement.code").value("STOP_LOSS"));
        assertEquals(ReservationState.RELEASED, reservation(held).getState());

        long next = harness.ready(cashier, customer, "1000.00", "1", sku()).returnId();
        complete(cashier, next).andExpect(jsonPath("$.status").value("COMPLETED"));
    }

    @Test
    void settledExposureLeavesTheRollingDayAndAnOpenReservationDoesNot() throws Exception {
        Employee cashier = harness.employee(EmployeeRole.CASHIER);
        Customer customer = harness.customer();
        time.set(Instant.parse("2026-12-01T00:00:00Z"));
        long settled = harness.ready(cashier, customer, "1000.00", "1", sku()).returnId();
        complete(cashier, settled).andExpect(jsonPath("$.status").value("COMPLETED"));

        time.set(Instant.parse("2026-12-02T00:00:00Z"));
        long stillInside = harness.ready(cashier, customer, "0.01", "1", sku()).returnId();
        complete(cashier, stillInside)
                .andExpect(jsonPath("$.status").value("PENDING_MANAGER"))
                .andExpect(jsonPath("$.enforcement.scopes[0].exposure").value(closeTo(1000.01, 0.0001)));

        time.set(Instant.parse("2026-12-02T00:00:01Z"));
        long agedOut = harness.ready(cashier, customer, "100.00", "1", sku()).returnId();
        complete(cashier, agedOut).andExpect(jsonPath("$.status").value("COMPLETED"));
        assertEquals(ReservationState.RESERVED, reservation(stillInside).getState());
    }

    @Test
    void anUnresolvedReservationStillCountsAfterItsClaimLeavesTheWindow() throws Exception {
        Employee cashier = harness.employee(EmployeeRole.CASHIER);
        Customer customer = harness.customer();
        time.set(Instant.parse("2026-12-01T00:00:00Z"));
        long held = harness.ready(cashier, customer, "900.00", "1", sku()).returnId();
        // Force a reservation that is under the ceiling by settling nothing: park 900 as reserved
        // through a stop-loss sibling, then deny it? 900 alone settles. Build the open claim by
        // holding 1000.01 and replacing is unnecessary: a 900 settlement ages out below.
        complete(cashier, held).andExpect(jsonPath("$.status").value("COMPLETED"));

        Customer parked = harness.customer();
        long open = harness.ready(cashier, parked, "1000.01", "1", sku()).returnId();
        complete(cashier, open).andExpect(jsonPath("$.status").value("PENDING_MANAGER"));
        time.set(Instant.parse("2026-12-03T00:00:00Z"));
        long next = harness.ready(cashier, parked, "10.00", "1", sku()).returnId();
        complete(cashier, next)
                .andExpect(jsonPath("$.status").value("PENDING_MANAGER"))
                .andExpect(jsonPath("$.enforcement.scopes[0].exposure").value(closeTo(1010.01, 0.0001)));
    }

    @Test
    void employeeCalendarDayResetsAtMidnightWithoutDroppingOpenReservationsFromTheFormula() throws Exception {
        Employee cashier = harness.employee(EmployeeRole.CASHIER);
        time.set(Instant.parse("2026-12-08T23:00:00Z"));
        complete(cashier, harness.ready(cashier, harness.customer(), "1000.00", "1", sku()).returnId())
                .andExpect(jsonPath("$.status").value("COMPLETED"));
        complete(cashier, harness.ready(cashier, harness.customer(), "1000.00", "1", sku()).returnId())
                .andExpect(jsonPath("$.status").value("COMPLETED"));
        complete(cashier, harness.ready(cashier, harness.customer(), "0.01", "1", sku()).returnId())
                .andExpect(jsonPath("$.status").value("PENDING_MANAGER"))
                .andExpect(jsonPath("$.enforcement.scopes[1].exceeded").value(true));

        time.set(Instant.parse("2026-12-09T00:00:00Z"));
        complete(cashier, harness.ready(cashier, harness.customer(), "1000.00", "1", sku()).returnId())
                .andExpect(jsonPath("$.status").value("COMPLETED"));
    }

    @Test
    void historicalCompletionsWithoutASettlementTimestampAreNotReconstructed() throws Exception {
        Employee cashier = harness.employee(EmployeeRole.CASHIER);
        Customer customer = harness.customer();
        RetailTransaction historical = new RetailTransaction(
                TransactionType.RETURN, TransactionStatus.COMPLETED, "001", "02",
                LocalDate.of(2026, 10, 27), cashier);
        historical.setCustomer(customer);
        historical.setOccurredAt(time.instant());
        RetailTransaction sale = new RetailTransaction(
                TransactionType.SALE, TransactionStatus.COMPLETED, "001", "02",
                LocalDate.of(2026, 10, 27), cashier);
        sale.setReceiptNumber("hist-" + UUID.randomUUID());
        sale.setCustomer(customer);
        var product = products.save(new com.returna.oraclepossim.model.catalog.Product(sku(), sku(), new BigDecimal("5000.00")));
        sale.addLine(new RetailTransactionLine(product, BigDecimal.ONE, new BigDecimal("5000.00")));
        transactions.save(sale);
        historical.setOriginalTransaction(sale);
        transactions.save(historical);

        ExposureReservation ghost = new ExposureReservation(
                historical, new BigDecimal("5000.00"), "CAD", time.instant(),
                ExposurePolicy.DEFAULT_VERSION, new BigDecimal("1000.00"), new BigDecimal("2000.00"));
        Field state = ExposureReservation.class.getDeclaredField("state");
        state.setAccessible(true);
        state.set(ghost, ReservationState.SETTLED);
        reservations.saveAndFlush(ghost);
        assertNull(ghost.getSettledAt());

        long next = harness.ready(cashier, customer, "100.00", "1", sku()).returnId();
        complete(cashier, next).andExpect(jsonPath("$.status").value("COMPLETED"));
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void aCurrencyMismatchOnAnOpenReservationDoesNotSettle() throws Exception {
        Employee cashier = harness.employee(EmployeeRole.CASHIER);
        Customer customer = harness.customer();
        long returnId = harness.ready(cashier, customer, "20.00", "1", sku()).returnId();
        RetailTransaction returnTx = transactions.findById(returnId).orElseThrow();
        reservations.saveAndFlush(new ExposureReservation(
                returnTx, new BigDecimal("20.00"), "USD", time.instant(),
                ExposurePolicy.DEFAULT_VERSION, new BigDecimal("1000.00"), new BigDecimal("2000.00")));

        MvcResult conflict = complete(cashier, returnId)
                .andExpect(status().isConflict())
                .andReturn();
        assertEquals(
                "Refund currency does not match the open exposure reservation",
                conflict.getResolvedException().getMessage());
        assertEquals(TransactionStatus.READY_FOR_TENDER, transactions.findById(returnId).orElseThrow().getStatus());
        ExposureReservation open = reservations.findByReturnTransactionId(returnId).orElseThrow();
        assertEquals(ReservationState.RESERVED, open.getState());
        assertEquals("USD", open.getCurrency());
    }

    private org.springframework.test.web.servlet.ResultActions complete(Employee cashier, long returnId) throws Exception {
        return mockMvc.perform(post("/api/v1/returns/" + returnId + "/complete")
                .with(user(cashier.getUsername()).roles("CASHIER"))
                .with(csrf()));
    }

    private ExposureReservation reservation(long returnId) {
        entityManager.flush();
        entityManager.clear();
        return reservations.findByReturnTransactionId(returnId).orElseThrow();
    }

    private static String sku() {
        return "fin-" + UUID.randomUUID();
    }
}
