package com.returna.oraclepossim.repository.catalog;

import com.returna.oraclepossim.model.catalog.Product;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface ProductRepository extends JpaRepository<Product, Long> {

    Optional<Product> findBySku(String sku);

    List<Product> findBySkuStartingWith(String prefix);
}
