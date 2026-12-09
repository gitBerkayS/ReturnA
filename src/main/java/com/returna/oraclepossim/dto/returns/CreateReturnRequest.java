package com.returna.oraclepossim.dto.returns;

public record CreateReturnRequest(
        Long originalTransactionId,
        String returnBasis,
        Long customerId,
        String storeId,
        String registerId
) {
    public CreateReturnRequest(Long originalTransactionId) {
        this(originalTransactionId, null, null, null, null);
    }
}
