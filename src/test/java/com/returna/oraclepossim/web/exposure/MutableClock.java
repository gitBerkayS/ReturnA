package com.returna.oraclepossim.web.exposure;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.concurrent.atomic.AtomicReference;

/** Test clock. Production does not define a {@link Clock} bean, so this one is used only when imported. */
public final class MutableClock extends Clock {

    private final AtomicReference<Instant> instant = new AtomicReference<>();
    private final ZoneId zone;

    public MutableClock(Instant instant) {
        this.instant.set(instant);
        this.zone = ZoneOffset.UTC;
    }

    public void set(Instant instant) {
        this.instant.set(instant);
    }

    @Override
    public Instant instant() {
        return instant.get();
    }

    @Override
    public ZoneId getZone() {
        return zone;
    }

    @Override
    public Clock withZone(ZoneId zone) {
        return Clock.fixed(instant(), zone);
    }
}
