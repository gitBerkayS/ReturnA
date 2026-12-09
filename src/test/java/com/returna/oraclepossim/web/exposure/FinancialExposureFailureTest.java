package com.returna.oraclepossim.web.exposure;

import com.returna.oraclepossim.model.exposure.ReservationState;
import com.returna.oraclepossim.model.identity.EmployeeRole;
import com.returna.oraclepossim.model.transaction.TransactionStatus;
import com.returna.oraclepossim.repository.catalog.ProductRepository;
import com.returna.oraclepossim.repository.exposure.ExposureReservationRepository;
import com.returna.oraclepossim.repository.exposure.FinancialEnforcementRepository;
import com.returna.oraclepossim.repository.identity.CustomerRepository;
import com.returna.oraclepossim.repository.identity.EmployeeRepository;
import com.returna.oraclepossim.repository.transaction.RetailTransactionRepository;
import com.returna.oraclepossim.service.exposure.ExposureService;
import com.returna.oraclepossim.service.returns.TenderService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;

@SpringBootTest(properties = {
        "spring.profiles.active=test",
        "spring.datasource.url=jdbc:h2:mem:exposure-failure;DB_CLOSE_DELAY=-1"
})
@AutoConfigureMockMvc
class FinancialExposureFailureTest {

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
    private FinancialEnforcementRepository enforcements;

    @Autowired
    private TenderService tenderService;

    @MockitoSpyBean
    private ExposureService exposure;

    private ReturnHarness harness;

    @BeforeEach
    void setUp() {
        harness = new ReturnHarness(mockMvc, employees, customers, products, transactions);
    }

    @Test
    void aDatabaseFailureWhileSettlingRollsBackTheDecisionAndKeepsTheReservation() throws Exception {
        doThrow(new RuntimeException("database failure")).when(exposure).settle(any(), any());
        var cashier = harness.employee(EmployeeRole.CASHIER);
        long returnId = harness.ready(cashier, harness.customer(), "25.00", "1", "rollback-sku").returnId();
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
                cashier.getUsername(), "hash", List.of(new SimpleGrantedAuthority("ROLE_CASHIER"))));
        try {
            RuntimeException failure = assertThrows(RuntimeException.class, () -> tenderService.complete(returnId));
            assertTrue(failure.getMessage().contains("database failure"));
        } finally {
            SecurityContextHolder.clearContext();
        }
        assertEquals(TransactionStatus.PENDING_AUTHORIZATION, transactions.findById(returnId).orElseThrow().getStatus());
        var reservation = reservations.findByReturnTransactionId(returnId).orElseThrow();
        assertEquals(ReservationState.RESERVED, reservation.getState());
        assertEquals(0, enforcements.findByReturnTransactionIdIn(List.of(returnId)).size());
    }
}
