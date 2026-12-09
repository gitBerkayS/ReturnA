package com.returna.oraclepossim.repository.identity;

import com.returna.oraclepossim.model.identity.Customer;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface CustomerRepository extends JpaRepository<Customer, Long> {

    Optional<Customer> findByEmail(String email);

    Optional<Customer> findByPhone(String phone);

    List<Customer> findByNameContainingIgnoreCaseOrEmailContainingIgnoreCaseOrPhoneContaining(
            String name, String email, String phone);

    default List<Customer> search(String query) {
        return findByNameContainingIgnoreCaseOrEmailContainingIgnoreCaseOrPhoneContaining(query, query, query);
    }
}
