package com.returna.oraclepossim.repository.posevent;

import com.returna.oraclepossim.model.posevent.PosEvent;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface PosEventRepository extends JpaRepository<PosEvent, Long>, JpaSpecificationExecutor<PosEvent> {

    Optional<PosEvent> findByEventId(String eventId);

    @Query("""
            select e from PosEvent e
            left join e.returnTransaction returnTx
            left join returnTx.customer returnCustomer
            left join e.saleTransaction sale
            left join sale.customer saleCustomer
            where returnCustomer.id = :customerId
               or saleCustomer.id = :customerId
            order by e.occurredAt desc, e.id desc
            """)
    List<PosEvent> findLinkedToCustomer(@Param("customerId") Long customerId, Pageable pageable);

    @Query("""
            select count(e) from PosEvent e
            left join e.returnTransaction returnTx
            left join returnTx.customer returnCustomer
            left join e.saleTransaction sale
            left join sale.customer saleCustomer
            where returnCustomer.id = :customerId
               or saleCustomer.id = :customerId
            """)
    long countLinkedToCustomer(@Param("customerId") Long customerId);
}
