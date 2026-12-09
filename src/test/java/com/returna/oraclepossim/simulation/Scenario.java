package com.returna.oraclepossim.simulation;

import com.returna.oraclepossim.authorization.AuthorizationDecision;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

public record Scenario(
        String id,
        String family,
        String title,
        Partition partition,
        GroundTruth label,
        boolean separable,
        String evidence,
        String exposureNote,
        String alternative,
        String operations,
        List<Command> commands
) {
    public Scenario {
        commands = List.copyOf(commands);
        if (id == null || family == null || commands.isEmpty()) {
            throw new IllegalArgumentException("scenario needs an id, family, and commands");
        }
    }
}

record ReturnRecord(
        long returnId,
        GroundTruth role,
        Instant at,
        BigDecimal amount,
        boolean scored,
        boolean quantityRejected,
        boolean blockedBeforeScore,
        boolean inFlight,
        AuthorizationDecision unattended,
        String governingReason,
        boolean settled,
        boolean managerApproved,
        boolean managerDenied,
        boolean managerBlocked,
        int transactionScore,
        Integer customerScore,
        int employeeScore,
        String recommendation,
        int legacyScore,
        String legacyDecision,
        boolean customerExceeded,
        boolean employeeExceeded,
        BigDecimal customerExposure,
        BigDecimal employeeExposure,
        String contributions,
        String restrictionsCreated
) {
}

record ScenarioRun(
        Scenario scenario,
        PolicyProfile profile,
        String behaviourVersion,
        Limits limits,
        List<ReturnRecord> returns,
        List<String> trace,
        List<String> restrictionStates,
        int grantsAccepted,
        int managerApprovals,
        int managerDenials,
        int managerBlocked
) {
    ScenarioRun {
        returns = List.copyOf(returns);
        trace = List.copyOf(trace);
        restrictionStates = List.copyOf(restrictionStates);
    }
}
