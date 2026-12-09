package com.returna.oraclepossim.service.restriction;

import com.returna.oraclepossim.service.decision.BehaviourEnforcementMode;
import com.returna.oraclepossim.service.returns.RefundCalculator;
import jakarta.annotation.PostConstruct;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.Locale;

/**
 * Persistent restriction policy {@code returna-restriction-v1}.
 *
 * <p>Enforcement is {@code off} by default. {@code off} stores nothing and blocks nothing, so
 * existing settlement behaviour is unchanged. A manager grant does not turn enforcement on.
 *
 * <p>{@code enforce} does not turn on behavioural scoring. A behavioural restriction is created
 * only when this switch is {@code enforce} and {@code possim.behaviour.enforcement} is also
 * {@code enforce}. A shadow recommendation never creates one. A retained stop-loss breach can
 * still restrict the subject that exceeded its own ceiling while behaviour is in shadow.
 * That combination is valid. An unknown value is rejected at startup. Threshold numbers are
 * the behavioural policy's own {@code managerAt} and {@code highPriorityAt}; this policy does
 * not define a second score.
 */
@ConfigurationProperties(prefix = "possim.restriction")
public class RestrictionPolicy {

    public static final String DEFAULT_VERSION = "returna-restriction-v1";

    private String policyVersion = DEFAULT_VERSION;
    private String enforcement = "off";
    /** How long one grant remains usable. The manager does not choose this timestamp. */
    private Duration authorizationTtl = Duration.ofMinutes(30);
    /** One grant cannot exceed this amount. It does not change the exposure ceilings. */
    private BigDecimal authorizationMaxAmount = new BigDecimal("2000.00");

    @PostConstruct
    public void validate() {
        if (policyVersion == null || policyVersion.isBlank()) {
            throw new IllegalStateException("possim.restriction.policy-version is required");
        }
        policyVersion = policyVersion.trim();
        mode();
        if (authorizationTtl == null || authorizationTtl.isZero() || authorizationTtl.isNegative()) {
            throw new IllegalStateException("possim.restriction.authorization-ttl must be positive");
        }
        if (authorizationMaxAmount == null || authorizationMaxAmount.signum() <= 0) {
            throw new IllegalStateException("possim.restriction.authorization-max-amount must be positive");
        }
        authorizationMaxAmount = RefundCalculator.money(authorizationMaxAmount);
    }

    public RestrictionEnforcement mode() {
        if (enforcement == null || enforcement.isBlank()) {
            throw new IllegalStateException("possim.restriction.enforcement is required");
        }
        return switch (enforcement.trim().toLowerCase(Locale.ROOT)) {
            case "off" -> RestrictionEnforcement.OFF;
            case "enforce" -> RestrictionEnforcement.ENFORCE;
            default -> throw new IllegalStateException(
                    "possim.restriction.enforcement must be off or enforce");
        };
    }

    public boolean enabled() {
        return mode() == RestrictionEnforcement.ENFORCE;
    }

    /**
     * Shadow scores are not authorization inputs. Behavioural restrictions stay off until
     * transaction-level behavioural enforcement is also on.
     */
    public boolean behaviouralRestrictions(BehaviourEnforcementMode behaviourMode) {
        return enabled() && behaviourMode == BehaviourEnforcementMode.ENFORCE;
    }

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

    public Duration getAuthorizationTtl() {
        return authorizationTtl;
    }

    public void setAuthorizationTtl(Duration authorizationTtl) {
        this.authorizationTtl = authorizationTtl;
    }

    public BigDecimal getAuthorizationMaxAmount() {
        return authorizationMaxAmount;
    }

    public void setAuthorizationMaxAmount(BigDecimal authorizationMaxAmount) {
        this.authorizationMaxAmount = authorizationMaxAmount;
    }
}
