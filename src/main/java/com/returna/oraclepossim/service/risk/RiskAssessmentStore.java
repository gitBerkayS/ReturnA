package com.returna.oraclepossim.service.risk;

import com.returna.oraclepossim.authorization.AssessmentPayload;
import com.returna.oraclepossim.authorization.AuthorizationResult;
import com.returna.oraclepossim.model.risk.RiskAssessment;
import com.returna.oraclepossim.model.transaction.RetailTransaction;
import com.returna.oraclepossim.repository.risk.RiskAssessmentRepository;
import org.springframework.stereotype.Service;

import java.time.Instant;

@Service
public class RiskAssessmentStore {

    private final RiskAssessmentRepository assessments;

    public RiskAssessmentStore(RiskAssessmentRepository assessments) {
        this.assessments = assessments;
    }

    public void save(RetailTransaction returnTx, AuthorizationResult result) {
        if (result == null || result.assessment() == null || returnTx.getId() == null) {
            return;
        }
        AssessmentPayload payload = result.assessment();
        RiskAssessment assessment = assessments.findByReturnTransactionId(returnTx.getId())
                .orElseGet(() -> new RiskAssessment(returnTx));
        assessment.setPolicyVersion(payload.policyVersion() == null ? "unscored" : payload.policyVersion());
        assessment.setScore(payload.score());
        assessment.setLevel(payload.level() == null ? "MEDIUM" : payload.level());
        assessment.setDecision(result.decision().name());
        assessment.setEvaluatedAt(Instant.now());
        assessment.replaceReasons(payload.reasons());
        assessments.saveAndFlush(assessment);
    }
}
