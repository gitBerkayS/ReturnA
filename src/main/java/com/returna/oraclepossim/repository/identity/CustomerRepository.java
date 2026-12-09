package com.returna.oraclepossim.repository.identity;

import com.returna.oraclepossim.model.identity.Customer;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface CustomerRepository extends JpaRepository<Customer, Long> {

    Optional<Customer> findByEmail(String email);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from Customer c where c.id = :id")
    Optional<Customer> findLockedById(@Param("id") Long id);

    Optional<Customer> findByPhone(String phone);

    @Query(
            value = """
                    select c from Customer c
                    where lower(c.name) like lower(concat('%', :pattern, '%')) escape '\\'
                       or lower(coalesce(c.email, '')) like lower(concat('%', :pattern, '%')) escape '\\'
                       or coalesce(c.phone, '') like concat('%', :pattern, '%') escape '\\'
                       or c.id = :customerId
                    """,
            countQuery = """
                    select count(c) from Customer c
                    where lower(c.name) like lower(concat('%', :pattern, '%')) escape '\\'
                       or lower(coalesce(c.email, '')) like lower(concat('%', :pattern, '%')) escape '\\'
                       or coalesce(c.phone, '') like concat('%', :pattern, '%') escape '\\'
                       or c.id = :customerId
                    """
    )
    Page<Customer> search(@Param("pattern") String pattern, @Param("customerId") Long customerId, Pageable pageable);
}
