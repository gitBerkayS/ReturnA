package com.returna.oraclepossim.config;

import com.returna.oraclepossim.service.behaviour.BehaviourPolicy;
import com.returna.oraclepossim.service.restriction.RestrictionPolicy;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

class DeploymentGuardTest {

    @Test
    void memoryAndEnforcementRequireAnExplicitOptIn() {
        assertThrows(IllegalStateException.class, () -> guard("jdbc:h2:mem:possim", false, false, "local", ""));
        assertDoesNotThrow(() -> guard("jdbc:h2:mem:possim", true, false, "local", ""));
        assertDoesNotThrow(() -> guard("jdbc:h2:file:./data/possim", false, false, "local", ""));
    }

    @Test
    void theReturnaRouteRequiresASecretAndTheConsoleStaysLocal() {
        assertThrows(IllegalStateException.class, () -> guard("jdbc:h2:file:./data/possim", false, false, "returna", ""));
        assertThrows(IllegalStateException.class, () -> guard("jdbc:h2:file:./data/possim", false, false, "returna", " "));
        assertDoesNotThrow(() -> guard("jdbc:h2:file:./data/possim", false, false, "returna", "change-me"));
        assertThrows(IllegalStateException.class, () -> guard("jdbc:h2:mem:possim", true, true, "local", ""));
    }

    @Test
    void shadowOnMemoryIsTheShippedDefault() {
        BehaviourPolicy behaviour = new BehaviourPolicy();
        RestrictionPolicy restrictions = new RestrictionPolicy();
        assertDoesNotThrow(() -> new DeploymentGuard(
                behaviour, restrictions, "jdbc:h2:mem:possim;DB_CLOSE_DELAY=-1", false, false, "local", ""));
    }

    private static void guard(String url, boolean allowEphemeral, boolean consoleOthers, String route, String secret) {
        BehaviourPolicy behaviour = new BehaviourPolicy();
        behaviour.setEnforcement("enforce");
        RestrictionPolicy restrictions = new RestrictionPolicy();
        new DeploymentGuard(behaviour, restrictions, url, allowEphemeral, consoleOthers, route, secret);
    }
}
