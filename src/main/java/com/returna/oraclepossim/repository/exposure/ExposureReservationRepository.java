package com.returna.oraclepossim.repository.exposure;

import com.returna.oraclepossim.model.exposure.ExposureReservation;
import com.returna.oraclepossim.model.exposure.ReservationState;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface ExposureReservationRepository extends JpaRepository<ExposureReservation, Long> {

    Optional<ExposureReservation> findByReturnTransactionId(Long returnTransactionId);

    List<ExposureReservation> findByReturnTransactionIdIn(Collection<Long> returnTransactionIds);

    @Query("""
            select r from ExposureReservation r
            where r.returnTransaction.customer.id = :customerId
              and r.state in :states
            """)
    List<ExposureReservation> findForCustomer(@Param("customerId") Long customerId,
                                              @Param("states") Collection<ReservationState> states);

    @Query("""
            select r from ExposureReservation r
            where r.returnTransaction.employee.id = :employeeId
              and r.state in :states
            """)
    List<ExposureReservation> findForEmployee(@Param("employeeId") Long employeeId,
                                              @Param("states") Collection<ReservationState> states);

    @Query("""
            select l.quantity
            from RetailTransactionLine l, ExposureReservation r
            where l.originalSaleLine.id = :saleLineId
              and r.returnTransaction.id = l.transaction.id
              and r.state = com.returna.oraclepossim.model.exposure.ReservationState.RESERVED
              and l.transaction.id <> :currentReturnId
            """)
    List<BigDecimal> findReservedQuantities(@Param("saleLineId") Long saleLineId,
                                            @Param("currentReturnId") Long currentReturnId);
}
