package com.returna.oraclepossim.model.transaction;

/** How the return was opened. A missing value on an older row is a receipt return. */
public enum ReturnBasis {
    RECEIPT,
    BLIND
}
