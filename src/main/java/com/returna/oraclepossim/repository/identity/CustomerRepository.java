package com.returna.oraclepossim.repository.identity;

import com.returna.oraclepossim.model.identity.Customer;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface CustomerRepository extends JpaRepository<Customer, Long> {

    Optional<Customer> findByEmail(String email);

    Optional<Customer> findByPhone(String phone);

    @Query("""
            select c from Customer c
            where lower(c.name) like lower(concat('%', :query, '%'))
               or lower(c.email) like lower(concat('%', :query, '%'))
               or c.phone like concat('%', :query, '%')
            """)
    List<Customer> search(@Param("query") String query);
}
