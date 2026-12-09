package com.returna.oraclepossim.model.transaction;

/**
 * Where the unit price stored on a return line came from.
 * Catalogue reference is the price captured from the product row. It is not a price the customer paid.
 */
public enum PriceSource {
    ORIGINAL_PURCHASE,
    CATALOGUE_REFERENCE
}
