package com.returna.oraclepossim.model.transaction;

import com.returna.oraclepossim.model.catalog.Product;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

import java.math.BigDecimal;

@Entity
@Table(name = "retail_transaction_lines")
public class RetailTransactionLine {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "transaction_id", nullable = false)
    private RetailTransaction transaction;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "product_id", nullable = false)
    private Product product;

    @Column(nullable = false, precision = 19, scale = 4)
    private BigDecimal quantity;

    /**
     * Unit price used to calculate the refund. On a receipt line this is the price paid.
     * On a blind line it is the catalogue price captured when the item was selected.
     */
    @Column(nullable = false, precision = 19, scale = 4)
    private BigDecimal actualUnitPrice;

    /** Null on a line written before this column existed. A linked sale line is an original purchase. */
    @Enumerated(EnumType.STRING)
    @Column(name = "price_source", length = 32)
    private PriceSource priceSource;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "original_sale_line_id")
    private RetailTransactionLine originalSaleLine;

    @Column(length = 255)
    private String reason;

    @Column(length = 64)
    private String condition;

    protected RetailTransactionLine() {
    }

    public RetailTransactionLine(Product product, BigDecimal quantity, BigDecimal actualUnitPrice) {
        this.product = product;
        this.quantity = quantity;
        this.actualUnitPrice = actualUnitPrice;
    }

    public Long getId() {
        return id;
    }

    public RetailTransaction getTransaction() {
        return transaction;
    }

    public void setTransaction(RetailTransaction transaction) {
        this.transaction = transaction;
    }

    public Product getProduct() {
        return product;
    }

    public void setProduct(Product product) {
        this.product = product;
    }

    public BigDecimal getQuantity() {
        return quantity;
    }

    public void setQuantity(BigDecimal quantity) {
        this.quantity = quantity;
    }

    public BigDecimal getActualUnitPrice() {
        return actualUnitPrice;
    }

    public void setActualUnitPrice(BigDecimal actualUnitPrice) {
        this.actualUnitPrice = actualUnitPrice;
    }

    public PriceSource getPriceSource() {
        if (priceSource != null) {
            return priceSource;
        }
        return originalSaleLine == null ? null : PriceSource.ORIGINAL_PURCHASE;
    }

    public void setPriceSource(PriceSource priceSource) {
        this.priceSource = priceSource;
    }

    public RetailTransactionLine getOriginalSaleLine() {
        return originalSaleLine;
    }

    public void setOriginalSaleLine(RetailTransactionLine originalSaleLine) {
        this.originalSaleLine = originalSaleLine;
    }

    public String getReason() {
        return reason;
    }

    public void setReason(String reason) {
        this.reason = reason;
    }

    public String getCondition() {
        return condition;
    }

    public void setCondition(String condition) {
        this.condition = condition;
    }
}
