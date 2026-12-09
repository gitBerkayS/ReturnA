package com.returna.oraclepossim.model.transaction;

/**
 * Whether the refund is tied to a verified purchase.
 * Unavailable is a fact about the return. It is not a fraud finding.
 */
public enum PurchaseVerification {
    VERIFIED,
    UNAVAILABLE
}
