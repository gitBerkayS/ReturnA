package com.returna.oraclepossim.service.behaviour;

import com.returna.oraclepossim.service.decision.BehaviourEnforcementMode;
import jakarta.annotation.PostConstruct;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.math.BigDecimal;
import java.util.Locale;

/**
 * Provisional weights. They are not measured fraud rates.
 * Changing a number is a policy change and should ship with a new {@code policy-version}.
 *
 * <p>{@code returna-behaviour-v1.1} keeps the v1 weights, caps, and thresholds.
 * It withdraws the four-point bonus that followed a manager approval, because an approval
 * does not establish that the earlier activity was fraudulent. The recommendation is the
 * highest independent scope band, with one step up when two scopes agree, rather than the
 * higher of the customer and employee bands alone. Scores are not added together.
 * The evaluation stores the version and the thresholds it actually used.
 *
 * <p>{@code possim.behaviour.enforcement} is {@code shadow} or {@code enforce}.
 * Shadow is the default: the score is stored and does not change settlement.
 */
@ConfigurationProperties(prefix = "possim.behaviour")
public class BehaviourPolicy {

    public static final String DEFAULT_VERSION = "returna-behaviour-v1.1";

    private String policyVersion = DEFAULT_VERSION;
    private String enforcement = "shadow";
    private int elevatedAt = 20;
    private int managerAt = 40;
    private int highPriorityAt = 70;
    private int scopeCap = 100;
    private int transactionCap = 30;

    private BigDecimal highValueAmount = new BigDecimal("200");
    private int shortWindowDays = 7;
    private int txHighValue = 8;
    private int txShortWindow = 8;
    private int txDamaged = 4;
    private int txWrongItem = 6;
    private int txHighRisk = 4;
    private int txNoCustomer = 4;

    private int historyWindowDays = 90;
    private int historyCap = 40;
    private int frequentAllowance = 2;
    private int frequentBase = 8;
    private int frequentIncrement = 6;
    private int frequentMax = 24;
    private int skuBase = 8;
    private int skuIncrement = 6;
    private int skuMax = 20;

    private int valueCap = 20;
    private int amountBase = 10;
    private int amountIncrement = 8;
    private int amountMax = 18;
    private int amountPriorMinimum = 3;
    private int amountMultiple = 2;

    private int splitBase = 24;
    private int splitIncrement = 16;
    private int splitMax = 40;
    private int splitCap = 48;
    private BigDecimal splitSum = new BigDecimal("200");
    private BigDecimal splitPieceBelow = new BigDecimal("200");
    private int splitDetectionMinutes = 30;
    private int splitLifetimeDays = 7;

    private int tenderBase = 12;
    private int tenderIncrement = 8;
    private int tenderMax = 24;
    private int tenderCap = 48;
    private int tenderWindowDays = 7;

    private int velocityAllowance = 4;
    private int velocityBase = 4;
    private int velocityIncrement = 2;
    private int velocityMax = 8;
    private int velocityCap = 12;

    private int retryBase = 12;
    private int retryIncrement = 12;
    private int retryMax = 24;
    private int retryCap = 48;
    private int retryWindowDays = 7;

    private int correlationCap = 16;
    private int correlationHistoryValue = 10;
    private int correlationHistorySequence = 8;
    private int correlationTenderVelocity = 16;

    public String getPolicyVersion() {
        return policyVersion;
    }

    public void setPolicyVersion(String policyVersion) {
        this.policyVersion = policyVersion;
    }

    public String getEnforcement() {
        return enforcement;
    }

    public void setEnforcement(String enforcement) {
        this.enforcement = enforcement;
    }

    @PostConstruct
    public void validate() {
        enforcementMode();
    }

    public BehaviourEnforcementMode enforcementMode() {
        if (enforcement == null || enforcement.isBlank()) {
            throw new IllegalStateException("possim.behaviour.enforcement is required");
        }
        return switch (enforcement.trim().toLowerCase(Locale.ROOT)) {
            case "shadow" -> BehaviourEnforcementMode.SHADOW;
            case "enforce" -> BehaviourEnforcementMode.ENFORCE;
            default -> throw new IllegalStateException("possim.behaviour.enforcement must be shadow or enforce");
        };
    }

    public int getElevatedAt() {
        return elevatedAt;
    }

    public void setElevatedAt(int elevatedAt) {
        this.elevatedAt = elevatedAt;
    }

    public int getManagerAt() {
        return managerAt;
    }

    public void setManagerAt(int managerAt) {
        this.managerAt = managerAt;
    }

    public int getHighPriorityAt() {
        return highPriorityAt;
    }

    public void setHighPriorityAt(int highPriorityAt) {
        this.highPriorityAt = highPriorityAt;
    }

    public int getScopeCap() {
        return scopeCap;
    }

    public void setScopeCap(int scopeCap) {
        this.scopeCap = scopeCap;
    }

    public int getTransactionCap() {
        return transactionCap;
    }

    public void setTransactionCap(int transactionCap) {
        this.transactionCap = transactionCap;
    }

    public BigDecimal getHighValueAmount() {
        return highValueAmount;
    }

    public void setHighValueAmount(BigDecimal highValueAmount) {
        this.highValueAmount = highValueAmount;
    }

    public int getShortWindowDays() {
        return shortWindowDays;
    }

    public void setShortWindowDays(int shortWindowDays) {
        this.shortWindowDays = shortWindowDays;
    }

    public int getTxHighValue() {
        return txHighValue;
    }

    public void setTxHighValue(int txHighValue) {
        this.txHighValue = txHighValue;
    }

    public int getTxShortWindow() {
        return txShortWindow;
    }

    public void setTxShortWindow(int txShortWindow) {
        this.txShortWindow = txShortWindow;
    }

    public int getTxDamaged() {
        return txDamaged;
    }

    public void setTxDamaged(int txDamaged) {
        this.txDamaged = txDamaged;
    }

    public int getTxWrongItem() {
        return txWrongItem;
    }

    public void setTxWrongItem(int txWrongItem) {
        this.txWrongItem = txWrongItem;
    }

    public int getTxHighRisk() {
        return txHighRisk;
    }

    public void setTxHighRisk(int txHighRisk) {
        this.txHighRisk = txHighRisk;
    }

    public int getTxNoCustomer() {
        return txNoCustomer;
    }

    public void setTxNoCustomer(int txNoCustomer) {
        this.txNoCustomer = txNoCustomer;
    }

    public int getHistoryWindowDays() {
        return historyWindowDays;
    }

    public void setHistoryWindowDays(int historyWindowDays) {
        this.historyWindowDays = historyWindowDays;
    }

    public int getHistoryCap() {
        return historyCap;
    }

    public void setHistoryCap(int historyCap) {
        this.historyCap = historyCap;
    }

    public int getFrequentAllowance() {
        return frequentAllowance;
    }

    public void setFrequentAllowance(int frequentAllowance) {
        this.frequentAllowance = frequentAllowance;
    }

    public int getFrequentBase() {
        return frequentBase;
    }

    public void setFrequentBase(int frequentBase) {
        this.frequentBase = frequentBase;
    }

    public int getFrequentIncrement() {
        return frequentIncrement;
    }

    public void setFrequentIncrement(int frequentIncrement) {
        this.frequentIncrement = frequentIncrement;
    }

    public int getFrequentMax() {
        return frequentMax;
    }

    public void setFrequentMax(int frequentMax) {
        this.frequentMax = frequentMax;
    }

    public int getSkuBase() {
        return skuBase;
    }

    public void setSkuBase(int skuBase) {
        this.skuBase = skuBase;
    }

    public int getSkuIncrement() {
        return skuIncrement;
    }

    public void setSkuIncrement(int skuIncrement) {
        this.skuIncrement = skuIncrement;
    }

    public int getSkuMax() {
        return skuMax;
    }

    public void setSkuMax(int skuMax) {
        this.skuMax = skuMax;
    }

    public int getValueCap() {
        return valueCap;
    }

    public void setValueCap(int valueCap) {
        this.valueCap = valueCap;
    }

    public int getAmountBase() {
        return amountBase;
    }

    public void setAmountBase(int amountBase) {
        this.amountBase = amountBase;
    }

    public int getAmountIncrement() {
        return amountIncrement;
    }

    public void setAmountIncrement(int amountIncrement) {
        this.amountIncrement = amountIncrement;
    }

    public int getAmountMax() {
        return amountMax;
    }

    public void setAmountMax(int amountMax) {
        this.amountMax = amountMax;
    }

    public int getAmountPriorMinimum() {
        return amountPriorMinimum;
    }

    public void setAmountPriorMinimum(int amountPriorMinimum) {
        this.amountPriorMinimum = amountPriorMinimum;
    }

    public int getAmountMultiple() {
        return amountMultiple;
    }

    public void setAmountMultiple(int amountMultiple) {
        this.amountMultiple = amountMultiple;
    }

    public int getSplitBase() {
        return splitBase;
    }

    public void setSplitBase(int splitBase) {
        this.splitBase = splitBase;
    }

    public int getSplitIncrement() {
        return splitIncrement;
    }

    public void setSplitIncrement(int splitIncrement) {
        this.splitIncrement = splitIncrement;
    }

    public int getSplitMax() {
        return splitMax;
    }

    public void setSplitMax(int splitMax) {
        this.splitMax = splitMax;
    }

    public int getSplitCap() {
        return splitCap;
    }

    public void setSplitCap(int splitCap) {
        this.splitCap = splitCap;
    }

    public BigDecimal getSplitSum() {
        return splitSum;
    }

    public void setSplitSum(BigDecimal splitSum) {
        this.splitSum = splitSum;
    }

    public BigDecimal getSplitPieceBelow() {
        return splitPieceBelow;
    }

    public void setSplitPieceBelow(BigDecimal splitPieceBelow) {
        this.splitPieceBelow = splitPieceBelow;
    }

    public int getSplitDetectionMinutes() {
        return splitDetectionMinutes;
    }

    public void setSplitDetectionMinutes(int splitDetectionMinutes) {
        this.splitDetectionMinutes = splitDetectionMinutes;
    }

    public int getSplitLifetimeDays() {
        return splitLifetimeDays;
    }

    public void setSplitLifetimeDays(int splitLifetimeDays) {
        this.splitLifetimeDays = splitLifetimeDays;
    }

    public int getTenderBase() {
        return tenderBase;
    }

    public void setTenderBase(int tenderBase) {
        this.tenderBase = tenderBase;
    }

    public int getTenderIncrement() {
        return tenderIncrement;
    }

    public void setTenderIncrement(int tenderIncrement) {
        this.tenderIncrement = tenderIncrement;
    }

    public int getTenderMax() {
        return tenderMax;
    }

    public void setTenderMax(int tenderMax) {
        this.tenderMax = tenderMax;
    }

    public int getTenderCap() {
        return tenderCap;
    }

    public void setTenderCap(int tenderCap) {
        this.tenderCap = tenderCap;
    }

    public int getTenderWindowDays() {
        return tenderWindowDays;
    }

    public void setTenderWindowDays(int tenderWindowDays) {
        this.tenderWindowDays = tenderWindowDays;
    }

    public int getVelocityAllowance() {
        return velocityAllowance;
    }

    public void setVelocityAllowance(int velocityAllowance) {
        this.velocityAllowance = velocityAllowance;
    }

    public int getVelocityBase() {
        return velocityBase;
    }

    public void setVelocityBase(int velocityBase) {
        this.velocityBase = velocityBase;
    }

    public int getVelocityIncrement() {
        return velocityIncrement;
    }

    public void setVelocityIncrement(int velocityIncrement) {
        this.velocityIncrement = velocityIncrement;
    }

    public int getVelocityMax() {
        return velocityMax;
    }

    public void setVelocityMax(int velocityMax) {
        this.velocityMax = velocityMax;
    }

    public int getVelocityCap() {
        return velocityCap;
    }

    public void setVelocityCap(int velocityCap) {
        this.velocityCap = velocityCap;
    }

    public int getRetryBase() {
        return retryBase;
    }

    public void setRetryBase(int retryBase) {
        this.retryBase = retryBase;
    }

    public int getRetryIncrement() {
        return retryIncrement;
    }

    public void setRetryIncrement(int retryIncrement) {
        this.retryIncrement = retryIncrement;
    }

    public int getRetryMax() {
        return retryMax;
    }

    public void setRetryMax(int retryMax) {
        this.retryMax = retryMax;
    }

    public int getRetryCap() {
        return retryCap;
    }

    public void setRetryCap(int retryCap) {
        this.retryCap = retryCap;
    }

    public int getRetryWindowDays() {
        return retryWindowDays;
    }

    public void setRetryWindowDays(int retryWindowDays) {
        this.retryWindowDays = retryWindowDays;
    }

    public int getCorrelationCap() {
        return correlationCap;
    }

    public void setCorrelationCap(int correlationCap) {
        this.correlationCap = correlationCap;
    }

    public int getCorrelationHistoryValue() {
        return correlationHistoryValue;
    }

    public void setCorrelationHistoryValue(int correlationHistoryValue) {
        this.correlationHistoryValue = correlationHistoryValue;
    }

    public int getCorrelationHistorySequence() {
        return correlationHistorySequence;
    }

    public void setCorrelationHistorySequence(int correlationHistorySequence) {
        this.correlationHistorySequence = correlationHistorySequence;
    }

    public int getCorrelationTenderVelocity() {
        return correlationTenderVelocity;
    }

    public void setCorrelationTenderVelocity(int correlationTenderVelocity) {
        this.correlationTenderVelocity = correlationTenderVelocity;
    }
}
