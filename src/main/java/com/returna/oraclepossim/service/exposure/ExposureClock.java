package com.returna.oraclepossim.service.exposure;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;

/**
 * Evaluation instants come from {@link Clock}. The employee day uses {@code possim.exposure.zone}
 * when that property is set, and otherwise the JVM default zone. Leave the property empty so this
 * day matches the v1 cashier-day count, which always uses the JVM default zone.
 */
@Component
public class ExposureClock {

    private final Clock clock;
    private final ZoneId zone;

    public ExposureClock(ObjectProvider<Clock> clocks, @Value("${possim.exposure.zone:}") String zoneId) {
        Clock provided = clocks.getIfAvailable();
        this.clock = provided == null ? Clock.systemUTC() : provided;
        this.zone = zoneId == null || zoneId.isBlank() ? ZoneId.systemDefault() : ZoneId.of(zoneId.trim());
    }

    public Instant instant() {
        return clock.instant();
    }

    public ZoneId zone() {
        return zone;
    }
}
