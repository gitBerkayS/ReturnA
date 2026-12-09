package com.returna.oraclepossim.dto.returns;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonSetter;

import java.math.BigDecimal;

@JsonIgnoreProperties(ignoreUnknown = true)
public final class UpdateReturnRequest {

    private boolean returningCustomerPresent;
    private Long returningCustomerId;
    private BigDecimal actualUnitPrice;
    private BigDecimal refundTotal;

    public UpdateReturnRequest() {
    }

    public static UpdateReturnRequest returningCustomer(Long returningCustomerId) {
        UpdateReturnRequest request = new UpdateReturnRequest();
        request.setReturningCustomerId(returningCustomerId);
        return request;
    }

    @JsonSetter("returningCustomerId")
    public void setReturningCustomerId(Long returningCustomerId) {
        this.returningCustomerPresent = true;
        this.returningCustomerId = returningCustomerId;
    }

    public void setActualUnitPrice(BigDecimal actualUnitPrice) {
        this.actualUnitPrice = actualUnitPrice;
    }

    public void setRefundTotal(BigDecimal refundTotal) {
        this.refundTotal = refundTotal;
    }

    public boolean returningCustomerPresent() {
        return returningCustomerPresent;
    }

    public Long returningCustomerId() {
        return returningCustomerId;
    }

    public BigDecimal actualUnitPrice() {
        return actualUnitPrice;
    }

    public BigDecimal refundTotal() {
        return refundTotal;
    }
}
