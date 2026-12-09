package com.returna.oraclepossim.web.restriction;

import com.returna.oraclepossim.authorization.AuthorizationDecision;
import com.returna.oraclepossim.dto.returns.AddReturnItemRequest;
import com.returna.oraclepossim.dto.returns.CreateReturnRequest;
import com.returna.oraclepossim.dto.returns.SelectTenderRequest;
import com.returna.oraclepossim.exception.restriction.ScopeRestrictedException;
import com.returna.oraclepossim.model.activity.ActivityEventType;
import com.returna.oraclepossim.model.catalog.Product;
import com.returna.oraclepossim.model.decision.RefundDecision;
import com.returna.oraclepossim.model.exposure.ReservationState;
import com.returna.oraclepossim.model.identity.Customer;
import com.returna.oraclepossim.model.identity.Employee;
import com.returna.oraclepossim.model.identity.EmployeeRole;
import com.returna.oraclepossim.model.restriction.OperationalRestriction;
import com.returna.oraclepossim.model.restriction.RestrictionEventType;
import com.returna.oraclepossim.model.restriction.RestrictionScope;
import com.returna.oraclepossim.model.restriction.RestrictionState;
import com.returna.oraclepossim.model.transaction.RetailTransaction;
import com.returna.oraclepossim.model.transaction.RetailTransactionLine;
import com.returna.oraclepossim.model.transaction.TenderLine;
import com.returna.oraclepossim.model.transaction.TenderType;
import com.returna.oraclepossim.model.transaction.TransactionStatus;
import com.returna.oraclepossim.model.transaction.TransactionType;
import com.returna.oraclepossim.repository.activity.ActivityEventRepository;
import com.returna.oraclepossim.repository.catalog.ProductRepository;
import com.returna.oraclepossim.repository.decision.RefundDecisionRepository;
import com.returna.oraclepossim.repository.exposure.ExposureReservationRepository;
import com.returna.oraclepossim.repository.identity.CustomerRepository;
import com.returna.oraclepossim.repository.identity.EmployeeRepository;
import com.returna.oraclepossim.repository.restriction.OperationalRestrictionRepository;
import com.returna.oraclepossim.repository.restriction.RestrictionEventRepository;
import com.returna.oraclepossim.repository.transaction.RetailTransactionRepository;
import com.returna.oraclepossim.service.behaviour.BehaviourIds;
import com.returna.oraclepossim.service.decision.DecisionReasons;
import com.returna.oraclepossim.service.restriction.RestrictionPolicyEngine;
import com.returna.oraclepossim.service.restriction.RestrictionPolicyEngine.Subject;
import com.returna.oraclepossim.service.restriction.RestrictionReasons;
import com.returna.oraclepossim.service.restriction.RestrictionService;
import com.returna.oraclepossim.service.returns.ReturnService;
import com.returna.oraclepossim.service.returns.TenderService;
import com.returna.oraclepossim.web.exposure.ReturnHarness;
import jakarta.servlet.ServletException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.reset;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "spring.profiles.active=test",
        "spring.datasource.url=jdbc:h2:mem:restriction-enforce;DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=30000",
        "spring.jpa.properties.jakarta.persistence.lock.timeout=15000",
        "possim.behaviour.enforcement=enforce",
        "possim.behaviour.manager-at=8",
        "possim.exposure.zone=UTC",
        "possim.restriction.enforcement=enforce",
        "possim.tender.authorization-route=local"
})
@AutoConfigureMockMvc
class RestrictionEnforcementTest {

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
    private RestrictionEventRepository restrictionEvents;

    @Autowired
    private RefundDecisionRepository decisions;

    @Autowired
    private ExposureReservationRepository reservations;

    @Autowired
    private ActivityEventRepository activityEvents;

    @Autowired
    private ReturnService returnService;

    @Autowired
    private TenderService tenderService;

    @Autowired
    private RestrictionService restrictionService;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @MockitoSpyBean
    private OperationalRestrictionRepository restrictionSpy;

    private ReturnHarness harness;

    @BeforeEach
    void setUp() {
        reset(restrictionSpy);
        harness = new ReturnHarness(mockMvc, employees, customers, products, transactions);
    }

    @Test
    void aCustomerAtTheManagerLineIsRestrictedAndTheReturnIsHeld() throws Exception {
        Employee cashier = harness.employee(EmployeeRole.CASHIER);
        Customer customer = harness.customer();
        finish(cashier, customer, "10.00", "COMPLETED");
        finish(cashier, customer, "10.00", "COMPLETED");
        long held = finish(cashier, customer, "10.00", "PENDING_MANAGER");

        OperationalRestriction restriction = one(RestrictionScope.CUSTOMER, customer.getId());
        assertEquals(RestrictionReasons.BEHAVIOUR_MANAGER_THRESHOLD, restriction.getReason());
        assertEquals(RestrictionState.ACTIVE, restriction.getState());
        assertEquals(8, restriction.getBehaviourScore());
        assertEquals(8, restriction.getManagerAt());
        assertEquals(70, restriction.getHighPriorityAt());
        assertEquals("returna-behaviour-v1.1", restriction.getBehaviourPolicyVersion());
        assertEquals("returna-exposure-v1", restriction.getExposurePolicyVersion());
        assertEquals("returna-restriction-v1", restriction.getRestrictionPolicyVersion());
        assertEquals(held, returnId(restriction));
        assertFalse(restrictions.findByScopeTypeAndSubjectId(RestrictionScope.EMPLOYEE, cashier.getId()).isPresent());
        assertEquals(ReservationState.RESERVED, reservations.findByReturnTransactionId(held).orElseThrow().getState());
        assertEquals(AuthorizationDecision.MANAGER_REVIEW.name(), decision(held).getOutcome());
        assertEquals(DecisionReasons.BEHAVIOUR_MANAGER_APPROVAL_RECOMMENDED, decision(held).getGoverningReason());
        assertEquals(1, restrictionEvents.findByRestrictionIdOrderByIdAsc(restriction.getId()).size());
        assertEquals(RestrictionEventType.CREATED,
                restrictionEvents.findByRestrictionIdOrderByIdAsc(restriction.getId()).get(0).getEventType());
        assertTrue(activityEvents.findFirstByReturnTransactionIdAndTypeOrderByIdDesc(
                held, ActivityEventType.RESTRICTION_ACTIVATED).isPresent());
    }

    @Test
    void aLowerScoreDoesNotClearTheRestrictionAndLaterMutationsAreBlocked() throws Exception {
        Employee cashier = harness.employee(EmployeeRole.CASHIER);
        Employee other = harness.employee(EmployeeRole.CASHIER);
        Customer customer = harness.customer();
        OpenReturn open = openReturn(cashier, customer);
        restrictCustomer(cashier, customer);

        assertTrue(RestrictionPolicyEngine.triggers(new RestrictionPolicyEngine.Input(
                true, true, AuthorizationDecision.APPROVE,
                new Subject(customer.getId(), 0, BehaviourIds.NORMAL, new BigDecimal("1.00"),
                        new BigDecimal("1000.00"), false),
                new Subject(cashier.getId(), 0, BehaviourIds.NORMAL, new BigDecimal("1.00"),
                        new BigDecimal("2000.00"), false),
                8, 70, "returna-behaviour-v1.1", "returna-exposure-v1", "CAD")).isEmpty());
        OperationalRestriction restriction = one(RestrictionScope.CUSTOMER, customer.getId());
        assertEquals(RestrictionState.ACTIVE, restriction.getState());
        assertEquals(1, restrictionEvents.findByRestrictionIdOrderByIdAsc(restriction.getId()).size());

        mockMvc.perform(post("/api/v1/returns")
                        .with(user(other.getUsername()).roles("CASHIER"))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"originalTransactionId\":" + open.saleId() + "}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("SCOPE_RESTRICTED"))
                .andExpect(jsonPath("$.managerApprovalRequired").value(true))
                .andExpect(jsonPath("$.retryable").value(false))
                .andExpect(jsonPath("$.scope").value("CUSTOMER"))
                .andExpect(jsonPath("$.state").value("ACTIVE"))
                .andExpect(jsonPath("$.restrictionId").doesNotExist());
        mockMvc.perform(post("/api/v1/returns/" + open.returnId() + "/items")
                        .with(user(cashier.getUsername()).roles("CASHIER"))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"originalSaleLineId":%d,"quantity":1,"reasonCode":"CHANGED_MIND","condition":"NEW"}
                                """.formatted(open.secondLineId())))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("SCOPE_RESTRICTED"));
        mockMvc.perform(patch("/api/v1/returns/" + open.returnId() + "/items/" + open.itemId())
                        .with(user(cashier.getUsername()).roles("CASHIER"))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"quantity\":1}"))
                .andExpect(status().isConflict());
        mockMvc.perform(delete("/api/v1/returns/" + open.returnId() + "/items/" + open.itemId())
                        .with(user(other.getUsername()).roles("CASHIER"))
                        .with(csrf()))
                .andExpect(status().isConflict());
        mockMvc.perform(put("/api/v1/returns/" + open.returnId() + "/tender")
                        .with(user(cashier.getUsername()).roles("CASHIER"))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"tenderType\":\"CASH\"}"))
                .andExpect(status().isConflict());
        mockMvc.perform(post("/api/v1/returns/" + open.returnId() + "/complete")
                        .with(user(cashier.getUsername()).roles("CASHIER"))
                        .with(csrf()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("SCOPE_RESTRICTED"));

        assertEquals(TransactionStatus.READY_FOR_TENDER, transactions.findById(open.returnId()).orElseThrow().getStatus());
        assertTrue(reservations.findByReturnTransactionId(open.returnId()).isEmpty());
        mockMvc.perform(get("/api/v1/returns/" + open.returnId())
                        .with(user(cashier.getUsername()).roles("CASHIER")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("READY_FOR_TENDER"));
        mockMvc.perform(get("/api/v1/returns/" + open.returnId() + "/items")
                        .with(user(other.getUsername()).roles("CASHIER")))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/health").with(user(cashier.getUsername()).roles("CASHIER")))
                .andExpect(status().isNotImplemented());
        mockMvc.perform(get("/api/v1/transactions/" + open.saleId()))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/transactions/" + open.saleId())
                        .with(user(cashier.getUsername()).roles("CASHIER")))
                .andExpect(status().isOk());

        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
                other.getUsername(), "hash", List.of(new SimpleGrantedAuthority("ROLE_CASHIER"))));
        try {
            assertThrows(ScopeRestrictedException.class, () -> returnService.addItem(open.returnId(),
                    new AddReturnItemRequest(open.secondLineId(), BigDecimal.ONE, "CHANGED_MIND", "NEW", null, null)));
            assertThrows(ScopeRestrictedException.class, () -> tenderService.selectTender(
                    open.returnId(), new SelectTenderRequest(TenderType.CASH, null)));
            assertThrows(ScopeRestrictedException.class, () -> tenderService.complete(open.returnId()));
            assertThrows(ScopeRestrictedException.class,
                    () -> returnService.create(new CreateReturnRequest(open.saleId())));
        } finally {
            SecurityContextHolder.clearContext();
        }
        assertEquals(1, restrictionEvents.findByRestrictionIdOrderByIdAsc(restriction.getId()).size());
    }

    @Test
    void anEmployeeThresholdDoesNotRestrictTheCustomer() throws Exception {
        Employee cashier = harness.employee(EmployeeRole.CASHIER);
        Employee other = harness.employee(EmployeeRole.CASHIER);
        Customer bystander = harness.customer();
        long held = divergentAnonymous(cashier);

        OperationalRestriction restriction = one(RestrictionScope.EMPLOYEE, cashier.getId());
        assertEquals(RestrictionReasons.BEHAVIOUR_MANAGER_THRESHOLD, restriction.getReason());
        assertEquals(12, restriction.getBehaviourScore());
        assertFalse(restriction.isExposureExceeded());
        assertEquals(TransactionStatus.PENDING_MANAGER, transactions.findById(held).orElseThrow().getStatus());

        ReturnHarness.ReadyReturn otherReady = harness.ready(other, bystander, "12.50", "1", sku());
        mockMvc.perform(post("/api/v1/returns/" + otherReady.returnId() + "/complete")
                        .with(user(other.getUsername()).roles("CASHIER"))
                        .with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("COMPLETED"));
        mockMvc.perform(post("/api/v1/returns")
                        .with(user(cashier.getUsername()).roles("CASHIER"))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"originalTransactionId\":" + otherReady.saleId() + "}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.scope").value("EMPLOYEE"));
    }

    @Test
    void anotherEmployeeCannotFinishARestrictedEmployeesOpenReturn() throws Exception {
        Employee opener = harness.employee(EmployeeRole.CASHIER);
        Employee other = harness.employee(EmployeeRole.CASHIER);
        Customer customer = harness.customer();
        long returnId = harness.ready(opener, customer, "15.00", "1", sku()).returnId();
        divergentAnonymous(opener);

        mockMvc.perform(post("/api/v1/returns/" + returnId + "/complete")
                        .with(user(other.getUsername()).roles("CASHIER"))
                        .with(csrf()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.scope").value("EMPLOYEE"))
                .andExpect(jsonPath("$.code").value("SCOPE_RESTRICTED"));
        assertEquals(TransactionStatus.READY_FOR_TENDER, transactions.findById(returnId).orElseThrow().getStatus());
        assertTrue(reservations.findByReturnTransactionId(returnId).isEmpty());
    }

    @Test
    void bothScopesAreRestrictedWhenEachScoreReachesTheManagerLine() throws Exception {
        Employee cashier = harness.employee(EmployeeRole.CASHIER);
        Customer customer = harness.customer();
        finish(cashier, customer, "10.00", "COMPLETED");
        finish(cashier, customer, "10.00", "COMPLETED");
        long held = divergent(cashier, customer, "10.00");

        assertEquals(RestrictionReasons.BEHAVIOUR_MANAGER_THRESHOLD,
                one(RestrictionScope.CUSTOMER, customer.getId()).getReason());
        assertEquals(RestrictionReasons.BEHAVIOUR_MANAGER_THRESHOLD,
                one(RestrictionScope.EMPLOYEE, cashier.getId()).getReason());
        assertEquals(DecisionReasons.BEHAVIOUR_HIGH_PRIORITY_REVIEW, decision(held).getGoverningReason());
        assertEquals("HIGH", decision(held).getReviewPriority());
    }

    @Test
    void stopLossAndBehaviourTogetherRestrictTheCustomerOnly() throws Exception {
        Employee cashier = harness.employee(EmployeeRole.CASHIER);
        Customer customer = harness.customer();
        finish(cashier, customer, "10.00", "COMPLETED");
        finish(cashier, customer, "10.00", "COMPLETED");
        long held = finish(cashier, customer, "1000.01", "PENDING_MANAGER");

        OperationalRestriction restriction = one(RestrictionScope.CUSTOMER, customer.getId());
        assertEquals(RestrictionReasons.BEHAVIOUR_AND_STOP_LOSS, restriction.getReason());
        assertTrue(restriction.isExposureExceeded());
        assertEquals(8, restriction.getBehaviourScore());
        assertFalse(restrictions.findByScopeTypeAndSubjectId(RestrictionScope.EMPLOYEE, cashier.getId()).isPresent());
        assertEquals(DecisionReasons.STOP_LOSS, decision(held).getGoverningReason());
        assertEquals(AuthorizationDecision.MANAGER_REVIEW.name(), decision(held).getOutcome());
    }

    @Test
    void managerApprovalDoesNotUnlockAndDenialReleasesTheReservation() throws Exception {
        Employee cashier = harness.employee(EmployeeRole.CASHIER);
        Employee manager = harness.employee(EmployeeRole.MANAGER);
        Customer customer = harness.customer();
        finish(cashier, customer, "10.00", "COMPLETED");
        finish(cashier, customer, "10.00", "COMPLETED");
        long held = finish(cashier, customer, "10.00", "PENDING_MANAGER");
        OperationalRestriction restriction = one(RestrictionScope.CUSTOMER, customer.getId());

        mockMvc.perform(post("/api/v1/returns/" + held + "/manager-decisions")
                        .with(user(manager.getUsername()).roles("MANAGER"))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"decision\":\"APPROVE\",\"note\":\"known customer\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("SCOPE_RESTRICTED"))
                .andExpect(jsonPath("$.managerApprovalRequired").value(true))
                .andExpect(jsonPath("$.retryable").value(false))
                .andExpect(jsonPath("$.restrictionId").value(restriction.getId()));
        assertEquals(TransactionStatus.PENDING_MANAGER, transactions.findById(held).orElseThrow().getStatus());
        assertEquals(ReservationState.RESERVED, reservations.findByReturnTransactionId(held).orElseThrow().getState());

        mockMvc.perform(post("/api/v1/returns/" + held + "/manager-decisions")
                        .with(user(manager.getUsername()).roles("MANAGER"))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"decision\":\"DENY\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("DENIED"));
        assertEquals(ReservationState.RELEASED, reservations.findByReturnTransactionId(held).orElseThrow().getState());
        assertEquals(RestrictionState.ACTIVE, one(RestrictionScope.CUSTOMER, customer.getId()).getState());
        mockMvc.perform(post("/api/v1/returns/" + held + "/complete")
                        .with(user(cashier.getUsername()).roles("CASHIER"))
                        .with(csrf()))
                .andExpect(status().isConflict());
        assertEquals(1, restrictionEvents.findByRestrictionIdOrderByIdAsc(restriction.getId()).size());
    }

    @Test
    void restrictionStatusIsManagerOnlyAndOmitsScores() throws Exception {
        Employee cashier = harness.employee(EmployeeRole.CASHIER);
        Employee manager = harness.employee(EmployeeRole.MANAGER);
        Customer customer = harness.customer();
        restrictCustomer(cashier, customer);
        OperationalRestriction restriction = one(RestrictionScope.CUSTOMER, customer.getId());

        mockMvc.perform(get("/api/v1/restrictions")
                        .param("scope", "CUSTOMER")
                        .param("subjectId", customer.getId().toString()))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/restrictions")
                        .param("scope", "CUSTOMER")
                        .param("subjectId", customer.getId().toString())
                        .with(user(cashier.getUsername()).roles("CASHIER")))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/v1/restrictions")
                        .param("scope", "CUSTOMER")
                        .param("subjectId", customer.getId().toString())
                        .with(user(manager.getUsername()).roles("MANAGER")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.restricted").value(true))
                .andExpect(jsonPath("$.restrictionId").value(restriction.getId()))
                .andExpect(jsonPath("$.scope").value("CUSTOMER"))
                .andExpect(jsonPath("$.subjectId").value(customer.getId()))
                .andExpect(jsonPath("$.state").value("ACTIVE"))
                .andExpect(jsonPath("$.reason").value(RestrictionReasons.BEHAVIOUR_MANAGER_THRESHOLD))
                .andExpect(jsonPath("$.managerApprovalRequired").value(true))
                .andExpect(jsonPath("$.retryable").value(false))
                .andExpect(jsonPath("$.policyVersion").value("returna-restriction-v1"))
                .andExpect(jsonPath("$.behaviourScore").doesNotExist())
                .andExpect(jsonPath("$.exposure").doesNotExist());
        mockMvc.perform(get("/api/v1/restrictions")
                        .param("scope", "EMPLOYEE")
                        .param("subjectId", cashier.getId().toString())
                        .with(user(manager.getUsername()).roles("MANAGER")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.restricted").value(false))
                .andExpect(jsonPath("$.managerApprovalRequired").value(false))
                .andExpect(jsonPath("$.retryable").value(true));
        mockMvc.perform(get("/api/v1/restrictions")
                        .param("scope", "STORE")
                        .param("subjectId", "1")
                        .with(user(manager.getUsername()).roles("MANAGER")))
                .andExpect(status().isBadRequest());
    }

    @Test
    void aValidationFailureDoesNotCreateARestriction() throws Exception {
        Employee cashier = harness.employee(EmployeeRole.CASHIER);
        Customer customer = harness.customer();
        ReturnHarness.ReadyReturn ready = harness.ready(cashier, customer, "10.00", "1", sku());
        long returnId = ready.returnId();
        long saleLineId = ready.saleLineId();

        mockMvc.perform(post("/api/v1/returns/" + returnId + "/items")
                        .with(user(cashier.getUsername()).roles("CASHIER"))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"originalSaleLineId":%d,"quantity":0,"reasonCode":"CHANGED_MIND","condition":"NEW"}
                                """.formatted(saleLineId)))
                .andExpect(status().isBadRequest());
        assertFalse(restrictions.findByScopeTypeAndSubjectId(RestrictionScope.CUSTOMER, customer.getId()).isPresent());
        assertFalse(restrictions.findByScopeTypeAndSubjectId(RestrictionScope.EMPLOYEE, cashier.getId()).isPresent());
    }

    @Test
    void aFailedRestrictionWriteRollsTheSettlementBack() throws Exception {
        Employee cashier = harness.employee(EmployeeRole.CASHIER);
        Customer customer = harness.customer();
        finish(cashier, customer, "10.00", "COMPLETED");
        finish(cashier, customer, "10.00", "COMPLETED");
        long returnId = harness.ready(cashier, customer, "10.00", "1", sku()).returnId();
        doThrow(new IllegalStateException("restriction store failed")).when(restrictionSpy).saveAndFlush(any());

        mockMvc.perform(post("/api/v1/returns/" + returnId + "/complete")
                        .with(user(cashier.getUsername()).roles("CASHIER"))
                        .with(csrf()))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.code").value("RESTRICTION_PERSISTENCE_FAILED"))
                .andExpect(jsonPath("$.message").value("The operational restriction could not be stored"))
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.not(
                        org.hamcrest.Matchers.containsString("restriction store failed"))));
        assertEquals(TransactionStatus.PENDING_AUTHORIZATION, transactions.findById(returnId).orElseThrow().getStatus());
        assertEquals(ReservationState.RESERVED, reservations.findByReturnTransactionId(returnId).orElseThrow().getState());
        assertTrue(decisions.findByReturnTransactionId(returnId).isEmpty());
        assertFalse(restrictions.findByScopeTypeAndSubjectId(RestrictionScope.CUSTOMER, customer.getId()).isPresent());
        assertTrue(activityEvents.findFirstByReturnTransactionIdAndTypeOrderByIdDesc(
                        returnId, ActivityEventType.AUTHORIZATION_FAILED).orElseThrow().getEvidence()
                .contains("RESTRICTION_PERSISTENCE_FAILED"));

        reset(restrictionSpy);
        mockMvc.perform(post("/api/v1/returns/" + returnId + "/complete")
                        .with(user(cashier.getUsername()).roles("CASHIER"))
                        .with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PENDING_MANAGER"));
        assertEquals(RestrictionState.ACTIVE, one(RestrictionScope.CUSTOMER, customer.getId()).getState());
    }

    @Test
    void activatingTheSameScopeAgainDoesNotOpenASecondRestriction() throws Exception {
        Employee cashier = harness.employee(EmployeeRole.CASHIER);
        Customer customer = harness.customer();
        restrictCustomer(cashier, customer);
        OperationalRestriction existing = one(RestrictionScope.CUSTOMER, customer.getId());
        long restrictedReturnId = returnId(existing);
        RefundDecision decision = decision(restrictedReturnId);

        new TransactionTemplate(transactionManager).executeWithoutResult(status -> restrictionService.activate(
                transactions.findById(restrictedReturnId).orElseThrow(),
                decision,
                employees.findById(cashier.getId()).orElseThrow(),
                List.of(new RestrictionPolicyEngine.Trigger(
                        RestrictionScope.CUSTOMER,
                        customer.getId(),
                        RestrictionReasons.BEHAVIOUR_HIGH_PRIORITY,
                        70,
                        BehaviourIds.HIGH_PRIORITY_REVIEW,
                        new BigDecimal("10.00"),
                        new BigDecimal("1000.00"),
                        false,
                        "CAD",
                        "returna-behaviour-v1.1",
                        "returna-exposure-v1",
                        8,
                        70))));

        OperationalRestriction reloaded = one(RestrictionScope.CUSTOMER, customer.getId());
        assertEquals(existing.getId(), reloaded.getId());
        assertEquals(RestrictionReasons.BEHAVIOUR_MANAGER_THRESHOLD, reloaded.getReason());
        assertEquals(RestrictionState.ACTIVE, reloaded.getState());
        assertEquals(1, restrictionEvents.findByRestrictionIdOrderByIdAsc(reloaded.getId()).size());
    }

    private void restrictCustomer(Employee cashier, Customer customer) throws Exception {
        finish(cashier, customer, "10.00", "COMPLETED");
        finish(cashier, customer, "10.00", "COMPLETED");
        finish(cashier, customer, "10.00", "PENDING_MANAGER");
    }

    private long finish(Employee cashier, Customer customer, String price, String expected) throws Exception {
        long returnId = harness.ready(cashier, customer, price, "1", sku()).returnId();
        mockMvc.perform(post("/api/v1/returns/" + returnId + "/complete")
                        .with(user(cashier.getUsername()).roles("CASHIER"))
                        .with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value(expected));
        return returnId;
    }

    private long divergent(Employee cashier, Customer customer, String price) throws Exception {
        ReturnHarness.ReadyReturn ready = harness.ready(cashier, customer, price, "1", sku());
        cardSale(ready.saleId());
        mockMvc.perform(post("/api/v1/returns/" + ready.returnId() + "/complete")
                        .with(user(cashier.getUsername()).roles("CASHIER"))
                        .with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PENDING_MANAGER"));
        return ready.returnId();
    }

    private long divergentAnonymous(Employee cashier) throws Exception {
        return divergent(cashier, null, "12.50");
    }

    private void cardSale(long saleId) {
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            RetailTransaction sale = transactions.findById(saleId).orElseThrow();
            if (sale.getTenderLines().isEmpty()) {
                sale.addTenderLine(new TenderLine(TenderType.ORIGINAL_CARD, new BigDecimal("12.50")));
            }
        });
    }

    private OpenReturn openReturn(Employee cashier, Customer customer) throws Exception {
        Product first = products.save(new Product(sku(), "first", new BigDecimal("10.00")));
        Product second = products.save(new Product(sku(), "second", new BigDecimal("5.00")));
        RetailTransaction sale = new RetailTransaction(
                TransactionType.SALE, TransactionStatus.COMPLETED, "001", "02",
                LocalDate.of(2026, 10, 27), cashier);
        sale.setReceiptNumber("rcpt-" + UUID.randomUUID());
        sale.setCustomer(customer);
        RetailTransactionLine firstLine = new RetailTransactionLine(first, BigDecimal.ONE, new BigDecimal("10.00"));
        RetailTransactionLine secondLine = new RetailTransactionLine(second, BigDecimal.ONE, new BigDecimal("5.00"));
        sale.addLine(firstLine);
        sale.addLine(secondLine);
        transactions.save(sale);
        String body = mockMvc.perform(post("/api/v1/returns")
                        .with(user(cashier.getUsername()).roles("CASHIER"))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"originalTransactionId\":" + sale.getId() + "}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        Number returnId = com.jayway.jsonpath.JsonPath.read(body, "$.returnId");
        String itemBody = mockMvc.perform(post("/api/v1/returns/" + returnId.longValue() + "/items")
                        .with(user(cashier.getUsername()).roles("CASHIER"))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"originalSaleLineId":%d,"quantity":1,"reasonCode":"CHANGED_MIND","condition":"NEW"}
                                """.formatted(firstLine.getId())))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        Number itemId = com.jayway.jsonpath.JsonPath.read(itemBody, "$.returnItemId");
        return new OpenReturn(returnId.longValue(), sale.getId(), itemId.longValue(), secondLine.getId());
    }

    private OperationalRestriction one(RestrictionScope scope, long subjectId) {
        return restrictions.findByScopeTypeAndSubjectId(scope, subjectId).orElseThrow();
    }

    private long returnId(OperationalRestriction restriction) {
        return new TransactionTemplate(transactionManager).execute(status ->
                restrictions.findById(restriction.getId()).orElseThrow().getReturnTransaction().getId());
    }

    private RefundDecision decision(long returnId) {
        return decisions.findByReturnTransactionId(returnId).orElseThrow();
    }

    private static String sku() {
        return "sku-" + UUID.randomUUID();
    }

    private record OpenReturn(long returnId, long saleId, long itemId, long secondLineId) {
    }
}
