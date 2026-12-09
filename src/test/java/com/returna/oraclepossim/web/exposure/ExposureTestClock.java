package com.returna.oraclepossim.web.exposure;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;

import java.time.Clock;
import java.time.Instant;

@TestConfiguration
public class ExposureTestClock {

    public static final Instant START = Instant.parse("2026-12-08T15:00:00Z");

    @Bean
    Clock clock() {
        return new MutableClock(START);
    }
}
