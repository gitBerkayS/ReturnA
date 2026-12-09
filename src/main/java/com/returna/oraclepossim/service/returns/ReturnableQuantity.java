package com.returna.oraclepossim.service.returns;

import com.returna.oraclepossim.model.transaction.RetailTransactionLine;
import com.returna.oraclepossim.repository.exposure.ExposureReservationRepository;
import com.returna.oraclepossim.repository.transaction.RetailTransactionLineRepository;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;

/**
 * The quantity a return is allowed to take. Purchase history calls the same methods as the
 * refund engine, so a cashier's screen and a later item add cannot disagree.
 */
@Service
public class ReturnableQuantity {

    /** No stored return uses this id. It stands in for a return that has not been opened. */
    static final long NO_OPEN_RETURN = -1L;

    private final RetailTransactionLineRepository lines;
    private final ExposureReservationRepository reservations;

    public ReturnableQuantity(RetailTransactionLineRepository lines, ExposureReservationRepository reservations) {
        this.lines = lines;
        this.reservations = reservations;
    }

    public BigDecimal remaining(RetailTransactionLine original, Long currentReturnId, Long excludeLineId) {
        BigDecimal consumed = lines.sumAppliedQuantity(original.getId(), currentReturnId, excludeLineId);
        if (currentReturnId != null) {
            consumed = consumed.add(reservedExcept(original.getId(), currentReturnId));
        }
        return original.getQuantity().subtract(consumed);
    }

    public BigDecimal completedQuantity(Long saleLineId) {
        return lines.sumAppliedQuantity(saleLineId, null, null);
    }

    public BigDecimal reservedQuantity(Long saleLineId) {
        return reservedExcept(saleLineId, NO_OPEN_RETURN);
    }

    public BigDecimal refundable(RetailTransactionLine original) {
        return remaining(original, NO_OPEN_RETURN, null);
    }

    private BigDecimal reservedExcept(Long saleLineId, Long currentReturnId) {
        return reservations.findReservedQuantities(saleLineId, currentReturnId).stream()
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }
}
