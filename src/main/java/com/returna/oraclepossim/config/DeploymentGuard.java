package com.returna.oraclepossim.config;

import com.returna.oraclepossim.service.behaviour.BehaviourPolicy;
import com.returna.oraclepossim.service.decision.BehaviourEnforcementMode;
import com.returna.oraclepossim.service.restriction.RestrictionPolicy;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Rejects deployment combinations that would enforce money or scope rules without a durable
 * store, publish the H2 console beyond this machine, or call the Returna agent without a
 * shared secret. Isolated tests opt in with {@code possim.durability.allow-ephemeral-enforcement}.
 */
@Component
public class DeploymentGuard {

    public DeploymentGuard(
            BehaviourPolicy behaviour,
            RestrictionPolicy restrictions,
            @Value("${spring.datasource.url:}") String datasourceUrl,
            @Value("${possim.durability.allow-ephemeral-enforcement:false}") boolean allowEphemeralEnforcement,
            @Value("${spring.h2.console.settings.web-allow-others:false}") boolean h2ConsoleAllowOthers,
            @Value("${possim.tender.authorization-route:local}") String authorizationRoute,
            @Value("${possim.returna.shared-secret:}") String returnaSharedSecret) {
        if (h2ConsoleAllowOthers) {
            throw new IllegalStateException(
                    "spring.h2.console.settings.web-allow-others must be false. The console is a local development tool.");
        }
        boolean enforcing = behaviour.enforcementMode() == BehaviourEnforcementMode.ENFORCE || restrictions.enabled();
        boolean memory = datasourceUrl != null && datasourceUrl.startsWith("jdbc:h2:mem:");
        if (enforcing && memory && !allowEphemeralEnforcement) {
            throw new IllegalStateException(
                    "Behaviour or restriction enforcement cannot use an in-memory database. "
                            + "Start with the durable profile, or set possim.durability.allow-ephemeral-enforcement=true "
                            + "for an isolated run that is allowed to lose its rows on exit.");
        }
        if ("returna".equals(authorizationRoute) && (returnaSharedSecret == null || returnaSharedSecret.isBlank())) {
            throw new IllegalStateException(
                    "possim.returna.shared-secret is required when possim.tender.authorization-route is returna");
        }
    }
}
