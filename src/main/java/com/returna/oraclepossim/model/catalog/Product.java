package com.returna.oraclepossim.model.catalog;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.math.BigDecimal;

@Entity
@Table(name = "products")
public class Product {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true, length = 64)
    private String sku;

    @Column(nullable = false, length = 512)
    private String description;

    @Column(nullable = false, precision = 19, scale = 4)
    private BigDecimal currentPrice;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private ReturnRiskCategory returnRiskCategory = ReturnRiskCategory.NORMAL;

    protected Product() {
    }

    public Product(String sku, String description, BigDecimal currentPrice) {
        this.sku = sku;
        this.description = description;
        this.currentPrice = currentPrice;
    }

    public Long getId() {
        return id;
    }

    public String getSku() {
        return sku;
    }

    public void setSku(String sku) {
        this.sku = sku;
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description;
    }

    public BigDecimal getCurrentPrice() {
        return currentPrice;
    }

    public void setCurrentPrice(BigDecimal currentPrice) {
        this.currentPrice = currentPrice;
    }

    public ReturnRiskCategory getReturnRiskCategory() {
        return returnRiskCategory;
    }

    public void setReturnRiskCategory(ReturnRiskCategory returnRiskCategory) {
        this.returnRiskCategory = returnRiskCategory == null ? ReturnRiskCategory.NORMAL : returnRiskCategory;
    }
}
