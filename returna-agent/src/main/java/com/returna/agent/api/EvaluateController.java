package com.returna.agent.api;

import com.returna.agent.dto.EvaluationRequest;
import com.returna.agent.dto.EvaluationResponse;
import com.returna.agent.policy.ReturnaPolicy;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/v1")
public class EvaluateController {

    private final ReturnaPolicy policy;

    public EvaluateController(ReturnaPolicy policy) {
        this.policy = policy;
    }

    @PostMapping("/evaluate")
    public EvaluationResponse evaluate(@RequestBody EvaluationRequest request) {
        if (request == null || request.returnId() == null || request.version() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "returnId and version are required");
        }
        return policy.evaluate(request);
    }
}
