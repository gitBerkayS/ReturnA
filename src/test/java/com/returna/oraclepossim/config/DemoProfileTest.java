package com.returna.oraclepossim.config;

import com.returna.oraclepossim.service.behaviour.BehaviourPolicy;
import com.returna.oraclepossim.service.restriction.RestrictionPolicy;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.util.Properties;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DemoProfileTest {

    @Test
    void shippedDefaultsStayShadowAndInMemory() throws IOException {
        Properties shipped = load("application.properties");
        assertTrue(shipped.getProperty("spring.datasource.url").startsWith("jdbc:h2:mem:"));
        assertEquals("shadow", shipped.getProperty("possim.behaviour.enforcement"));
        assertEquals("off", shipped.getProperty("possim.restriction.enforcement"));
        assertEquals("false", shipped.getProperty("possim.durability.allow-ephemeral-enforcement"));
        assertEquals("", shipped.getProperty("possim.exposure.zone"));
    }

    @Test
    void theDemoProfileUsesItsOwnFileAndTurnsEnforcementOn() throws IOException {
        Properties demo = load("application-demo.properties");
        Properties durable = load("application-durable.properties");
        String demoUrl = demo.getProperty("spring.datasource.url");
        String durableUrl = durable.getProperty("spring.datasource.url");

        assertTrue(demoUrl.startsWith("jdbc:h2:file:./data/demo-possim"));
        assertFalse(demoUrl.startsWith("jdbc:h2:mem:"));
        assertFalse(demoUrl.equals(durableUrl));
        assertEquals("enforce", demo.getProperty("possim.behaviour.enforcement"));
        assertEquals("enforce", demo.getProperty("possim.restriction.enforcement"));
        assertEquals("UTC", demo.getProperty("possim.exposure.zone"));
        assertFalse(durable.containsKey("possim.behaviour.enforcement"));
        assertFalse(durable.containsKey("possim.restriction.enforcement"));

        BehaviourPolicy behaviour = new BehaviourPolicy();
        behaviour.setEnforcement(demo.getProperty("possim.behaviour.enforcement"));
        RestrictionPolicy restrictions = new RestrictionPolicy();
        restrictions.setEnforcement(demo.getProperty("possim.restriction.enforcement"));
        assertDoesNotThrow(() -> new DeploymentGuard(
                behaviour, restrictions, demoUrl, false, false, "local", ""));
    }

    private static Properties load(String name) throws IOException {
        Properties properties = new Properties();
        try (InputStream in = DemoProfileTest.class.getClassLoader().getResourceAsStream(name)) {
            if (in == null) {
                throw new IOException(name + " is not on the classpath");
            }
            properties.load(in);
        }
        return properties;
    }
}
