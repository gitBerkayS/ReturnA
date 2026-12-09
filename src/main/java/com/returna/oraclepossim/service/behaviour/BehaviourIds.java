package com.returna.oraclepossim.service.behaviour;

public final class BehaviourIds {

    public static final String TX_HIGH_VALUE = "TX_HIGH_VALUE";
    public static final String TX_SHORT_WINDOW_OPENED = "TX_SHORT_WINDOW_OPENED";
    public static final String TX_DAMAGED = "TX_DAMAGED";
    public static final String TX_WRONG_ITEM = "TX_WRONG_ITEM";
    public static final String TX_HIGH_RISK_CATEGORY = "TX_HIGH_RISK_CATEGORY";
    public static final String TX_NO_CUSTOMER = "TX_NO_CUSTOMER";

    public static final String FREQUENT_RETURN = "FREQUENT_RETURN";
    public static final String REPEAT_SKU = "REPEAT_SKU";
    public static final String AMOUNT_ANOMALY = "AMOUNT_ANOMALY";
    public static final String SPLIT_SEQUENCE = "SPLIT_SEQUENCE";
    public static final String TENDER_DIVERGENCE = "TENDER_DIVERGENCE";
    public static final String CASHIER_VELOCITY = "CASHIER_VELOCITY";
    public static final String DENIED_RETRY = "DENIED_RETRY";
    public static final String CORRELATED_HISTORY_VALUE = "CORRELATED_HISTORY_VALUE";
    public static final String CORRELATED_HISTORY_SEQUENCE = "CORRELATED_HISTORY_SEQUENCE";
    public static final String CORRELATED_TENDER_VELOCITY = "CORRELATED_TENDER_VELOCITY";

    public static final String FAMILY_TRANSACTION = "TRANSACTION";
    public static final String FAMILY_HISTORY = "HISTORY";
    public static final String FAMILY_VALUE = "VALUE";
    public static final String FAMILY_SEQUENCE = "SEQUENCE";
    public static final String FAMILY_TENDER = "TENDER";
    public static final String FAMILY_VELOCITY = "VELOCITY";
    public static final String FAMILY_ATTEMPT = "ATTEMPT";
    public static final String FAMILY_CORRELATION = "CORRELATION";

    public static final String SCOPE_TRANSACTION = "TRANSACTION";
    public static final String SCOPE_CUSTOMER = "CUSTOMER";
    public static final String SCOPE_EMPLOYEE = "EMPLOYEE";

    public static final String NORMAL = "NORMAL";
    public static final String ELEVATED = "ELEVATED";
    public static final String MANAGER_APPROVAL_RECOMMENDED = "MANAGER_APPROVAL_RECOMMENDED";
    public static final String HIGH_PRIORITY_REVIEW = "HIGH_PRIORITY_REVIEW";

    private BehaviourIds() {
    }
}
