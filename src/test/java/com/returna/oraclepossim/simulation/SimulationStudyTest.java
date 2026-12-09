package com.returna.oraclepossim.simulation;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertTrue;

class SimulationStudyTest {

    @Test
    void reportIsMeasuredFromTheCatalogue() throws Exception {
        String report = SimulationStudy.report();
        Path output = Path.of("target", "simulation-report.md");
        Files.createDirectories(output.getParent());
        Files.writeString(output, report);
        assertTrue(report.contains("LEGACY_TRANSACTION"));
        assertTrue(report.contains("BEHAVIOUR_AND_EXPOSURE"));
        assertTrue(report.contains("RESTRICTIONS"));
        assertTrue(report.contains("not a production detection rate") || report.contains("not a production fraud rate"));
        assertTrue(report.contains("L9"));
        assertTrue(report.contains("H2"));
        assertTrue(report.contains("tender-base-20"));
        assertTrue(report.contains("CURRENT_SHADOW"));
        assertTrue(report.contains("Blocked before score"));
        assertTrue(report.contains("Tender validation"));
        assertTrue(report.contains("TV-P2-L"));
        assertTrue(report.contains("not a production fraud rate"));
    }
}
