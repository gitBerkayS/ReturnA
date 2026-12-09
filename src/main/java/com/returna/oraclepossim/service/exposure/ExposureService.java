package com.returna.oraclepossim.service.exposure;

import com.returna.oraclepossim.exception.returns.ReturnCompletionException;
import com.returna.oraclepossim.model.exposure.ExposureReservation;
import com.returna.oraclepossim.model.exposure.FinancialEnforcement;
import com.returna.oraclepossim.model.exposure.ReservationState;
import com.returna.oraclepossim.model.transaction.RetailTransaction;
import com.returna.oraclepossim.repository.exposure.ExposureReservationRepository;
import com.returna.oraclepossim.repository.exposure.FinancialEnforcementRepository;
import com.returna.oraclepossim.service.exposure.ExposureWindows.ExposureWindow;
import com.returna.oraclepossim.service.returns.RefundCalculator;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.EnumSet;
import java.util.List;

/**
 * Authoritative refund exposure. Activity events are not read here.
 *
 * <p>Projected exposure for a subject is eligible settled exposure, plus outstanding reservations
 * claimed before this one, plus this refund once. A reservation is claimed in the transaction that
 * moves the return to {@code PENDING_AUTHORIZATION}, before the authorization route is called, so
 * two concurrent prepares cannot both observe the same unused capacity. Later reservations do not
 * consume an earlier claim: otherwise two in-flight refunds would each see the other and neither
 * could settle. Released rows contribute nothing. A settled row counts only when its
 * {@code settledAt} is inside the subject's window. Unresolved reservations stay in the sum after
 * their claim time leaves that window, because they can still settle.
 *
 * <p>There is no cancel operation and unresolved reservations are not expired. A return left in
 * {@code PENDING_AUTHORIZATION} keeps its reservation until {@code complete} is retried, the
 * quantity check fails, or the route denies it. That stuck claim is an operational limit of the
 * current lifecycle.
 *
 * <p>Callers own the database transaction. These methods join it through the repositories, so the
 * exposure read, the reservation change, and the return-status change commit or roll back together.
 */
@Service
public class ExposureService {

    public static final String STOP_LOSS = "STOP_LOSS";

    private static final EnumSet<ReservationState> OPEN_OR_SETTLED =
            EnumSet.of(ReservationState.RESERVED, ReservationState.SETTLED);

    private final ExposureReservationRepository reservations;
    private final FinancialEnforcementRepository enforcements;
    private final ExposurePolicy policy;
    private final ExposureClock clock;

    public ExposureService(ExposureReservationRepository reservations, FinancialEnforcementRepository enforcements,
                           ExposurePolicy policy, ExposureClock clock) {
        this.reservations = reservations;
        this.enforcements = enforcements;
        this.policy = policy;
        this.clock = clock;
    }

    public ExposureReservation reserve(RetailTransaction returnTx, BigDecimal amount) {
        BigDecimal money = RefundCalculator.money(amount);
        if (money.signum() <= 0) {
            throw new ReturnCompletionException("Refund total must be greater than zero");
        }
        String currency = policy.currency();
        ExposureReservation existing = reservations.findByReturnTransactionId(returnTx.getId()).orElse(null);
        if (existing == null) {
            ExposureReservation created = new ExposureReservation(
                    returnTx, money, currency, clock.instant(), policy.version(),
                    policy.customerLimit(), policy.employeeLimit());
            return reservations.saveAndFlush(created);
        }
        if (!currency.equals(existing.getCurrency())) {
            throw currencyMismatch();
        }
        if (existing.getState() == ReservationState.SETTLED) {
            throw new ReturnCompletionException("Return exposure is already settled");
        }
        if (existing.getState() == ReservationState.RESERVED) {
            if (existing.getAmount().compareTo(money) != 0) {
                existing.setAmount(money);
            }
            return existing;
        }
        existing.reclaim(money, clock.instant(), policy.version(), policy.customerLimit(), policy.employeeLimit());
        return reservations.saveAndFlush(existing);
    }

    public void alignReservedAmount(RetailTransaction returnTx, BigDecimal amount) {
        ExposureReservation reservation = requireReserved(returnTx);
        BigDecimal money = RefundCalculator.money(amount);
        if (reservation.getAmount().compareTo(money) != 0) {
            reservation.setAmount(money);
        }
    }

    public ExposureProjection project(RetailTransaction returnTx) {
        ExposureReservation reservation = requireReserved(returnTx);
        if (!policy.currency().equals(reservation.getCurrency())) {
            throw currencyMismatch();
        }
        Instant evaluatedAt = clock.instant();
        BigDecimal current = RefundCalculator.money(reservation.getAmount());
        Long customerId = returnTx.getCustomer() == null ? null : returnTx.getCustomer().getId();
        Long employeeId = returnTx.getEmployee().getId();
        ScopeProjection customer = customerId == null
                ? null
                : scope(reservations.findForCustomer(customerId, OPEN_OR_SETTLED), reservation, current,
                        customerId, reservation.getCustomerLimit(), ExposureWindows.customer(evaluatedAt));
        ScopeProjection employee = scope(reservations.findForEmployee(employeeId, OPEN_OR_SETTLED), reservation,
                current, employeeId, reservation.getEmployeeLimit(),
                ExposureWindows.employeeDay(evaluatedAt, clock.zone()));
        return new ExposureProjection(
                customer, employee, current, reservation.getCurrency(), reservation.getPolicyVersion(), evaluatedAt);
    }

    public void recordStopLoss(RetailTransaction returnTx, ExposureProjection projection) {
        if (enforcements.findByReturnTransactionId(returnTx.getId()).isPresent()) {
            return;
        }
        FinancialEnforcement row = new FinancialEnforcement(returnTx);
        row.setCode(STOP_LOSS);
        row.setPolicyVersion(projection.policyVersion());
        row.setEvaluatedAt(projection.evaluatedAt());
        row.setCurrency(projection.currency());
        row.setAmount(projection.amount());
        ScopeProjection customer = projection.customer();
        if (customer != null) {
            row.setCustomerId(customer.subjectId());
            row.setCustomerExposure(customer.projected());
            row.setCustomerLimit(customer.limit());
            row.setCustomerExceeded(customer.exceeded());
            row.setCustomerWindowStart(customer.windowStart());
            row.setCustomerWindowEnd(customer.windowEnd());
            row.setCustomerWindowEndInclusive(customer.windowEndInclusive());
        }
        ScopeProjection employee = projection.employee();
        row.setEmployeeId(employee.subjectId());
        row.setEmployeeExposure(employee.projected());
        row.setEmployeeLimit(employee.limit());
        row.setEmployeeExceeded(employee.exceeded());
        row.setEmployeeWindowStart(employee.windowStart());
        row.setEmployeeWindowEnd(employee.windowEnd());
        row.setEmployeeWindowEndInclusive(employee.windowEndInclusive());
        enforcements.saveAndFlush(row);
    }

    /**
     * Manager approval and an in-limit route approval both land here. Approval of a held return
     * does not consult the ceiling again: the automatic ceiling already stopped unattended
     * settlement, and the approved amount still becomes settled exposure.
     */
    public void settle(RetailTransaction returnTx, BigDecimal amount) {
        BigDecimal money = RefundCalculator.money(amount);
        Instant settledAt = clock.instant();
        String currency = policy.currency();
        ExposureReservation reservation = reservations.findByReturnTransactionId(returnTx.getId()).orElse(null);
        if (reservation == null) {
            reservation = new ExposureReservation(
                    returnTx, money, currency, settledAt, policy.version(),
                    policy.customerLimit(), policy.employeeLimit());
            reservation.settle(money, settledAt);
            reservations.saveAndFlush(reservation);
        } else {
            if (!currency.equals(reservation.getCurrency())) {
                throw currencyMismatch();
            }
            if (reservation.getState() == ReservationState.RELEASED) {
                throw new ReturnCompletionException("Released exposure cannot be settled");
            }
            if (reservation.getState() != ReservationState.SETTLED) {
                reservation.settle(money, settledAt);
            }
        }
        returnTx.setSettledAt(settledAt);
    }

    public void release(RetailTransaction returnTx) {
        ExposureReservation reservation = reservations.findByReturnTransactionId(returnTx.getId()).orElse(null);
        if (reservation == null || reservation.getState() == ReservationState.RELEASED) {
            return;
        }
        if (reservation.getState() == ReservationState.SETTLED) {
            throw new ReturnCompletionException("Settled exposure cannot be released");
        }
        reservation.release(clock.instant());
    }

    private ScopeProjection scope(List<ExposureReservation> rows, ExposureReservation current, BigDecimal amount,
                                  Long subjectId, BigDecimal limit, ExposureWindow window) {
        rejectForeignOpenReservation(rows, current);
        BigDecimal settled = settled(rows, current, window);
        BigDecimal prior = priorReserved(rows, current);
        BigDecimal projected = ExposureMath.project(settled, prior, amount);
        return new ScopeProjection(
                subjectId, projected, limit, window.start(), window.end(), window.endInclusive(),
                ExposureMath.exceeds(projected, limit));
    }

    private void rejectForeignOpenReservation(List<ExposureReservation> rows, ExposureReservation current) {
        for (ExposureReservation row : rows) {
            if (row.getId().equals(current.getId())) {
                continue;
            }
            if (row.getState() == ReservationState.RESERVED && !current.getCurrency().equals(row.getCurrency())) {
                throw currencyMismatch();
            }
        }
    }

    private BigDecimal settled(List<ExposureReservation> rows, ExposureReservation current, ExposureWindow window) {
        BigDecimal sum = RefundCalculator.money(BigDecimal.ZERO);
        for (ExposureReservation row : rows) {
            if (row.getId().equals(current.getId()) || row.getState() != ReservationState.SETTLED) {
                continue;
            }
            if (!current.getCurrency().equals(row.getCurrency()) || !window.contains(row.getSettledAt())) {
                continue;
            }
            sum = RefundCalculator.money(sum.add(row.getAmount()));
        }
        return sum;
    }

    /**
     * Earlier claims are those with an earlier {@code reservedAt}, or the same instant and a
     * smaller id. Identity order covers two claims taken in one clock tick.
     */
    private BigDecimal priorReserved(List<ExposureReservation> rows, ExposureReservation current) {
        BigDecimal sum = RefundCalculator.money(BigDecimal.ZERO);
        for (ExposureReservation row : rows) {
            if (row.getId().equals(current.getId()) || row.getState() != ReservationState.RESERVED) {
                continue;
            }
            if (!isPrior(row, current)) {
                continue;
            }
            sum = RefundCalculator.money(sum.add(row.getAmount()));
        }
        return sum;
    }

    private static boolean isPrior(ExposureReservation row, ExposureReservation current) {
        int byTime = row.getReservedAt().compareTo(current.getReservedAt());
        if (byTime < 0) {
            return true;
        }
        if (byTime > 0) {
            return false;
        }
        return row.getId() < current.getId();
    }

    private ExposureReservation requireReserved(RetailTransaction returnTx) {
        ExposureReservation reservation = reservations.findByReturnTransactionId(returnTx.getId())
                .orElseThrow(() -> new ReturnCompletionException("Return exposure is not reserved"));
        if (reservation.getState() != ReservationState.RESERVED) {
            throw new ReturnCompletionException("Return exposure is not reserved");
        }
        return reservation;
    }

    private static ReturnCompletionException currencyMismatch() {
        return new ReturnCompletionException("Refund currency does not match the open exposure reservation");
    }
}
