package com.returna.oraclepossim.authorization.returna;

import com.returna.oraclepossim.authorization.AssessmentPayload;
import com.returna.oraclepossim.authorization.AuthorizationDecision;
import com.returna.oraclepossim.authorization.AuthorizationResult;
import com.returna.oraclepossim.authorization.ReturnAuthorizationContext;
import com.returna.oraclepossim.authorization.TenderAuthorizationRoute;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.http.converter.json.JacksonJsonHttpMessageConverter;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.time.Duration;
import java.util.List;
import java.util.Objects;

@Component
public class ReturnaTenderAuthorizationRoute implements TenderAuthorizationRoute {

    public static final String NAME = "returna";
    static final String TOKEN_HEADER = "X-Returna-Token";

    private final RestClient client;
    private final String sharedSecret;

    public ReturnaTenderAuthorizationRoute(
            @Value("${possim.returna.base-url:http://localhost:8081}") String baseUrl,
            @Value("${possim.returna.read-timeout:2s}") Duration readTimeout,
            @Value("${possim.returna.shared-secret:}") String sharedSecret) {
        this.sharedSecret = sharedSecret == null ? "" : sharedSecret;
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(readTimeout);
        factory.setReadTimeout(readTimeout);
        String root = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
        this.client = RestClient.builder()
                .baseUrl(root)
                .requestFactory(factory)
                .configureMessageConverters(converters -> converters
                        .registerDefaults()
                        .withJsonConverter(new JacksonJsonHttpMessageConverter()))
                .build();
    }

    @Override
    public String name() {
        return NAME;
    }

    @Override
    public AuthorizationResult authorize(ReturnAuthorizationContext context) {
        if (context == null || context.returnId() == null || context.version() == null) {
            return hold("STALE_DECISION", "The return had no id or version to correlate with Returna.");
        }
        if (sharedSecret.isBlank()) {
            return hold("AGENT_UNAVAILABLE",
                    "Returna did not return a usable decision. The refund is held for a manager.");
        }
        ReturnaEvaluationResponse body;
        try {
            body = client.post()
                    .uri("/api/v1/evaluate")
                    .contentType(MediaType.APPLICATION_JSON)
                    .header(TOKEN_HEADER, sharedSecret)
                    .body(context)
                    .retrieve()
                    .body(ReturnaEvaluationResponse.class);
        } catch (RestClientException ex) {
            return hold("AGENT_UNAVAILABLE",
                    "Returna did not return a usable decision. The refund is held for a manager.");
        }
        if (body == null || body.decision() == null || body.decision().isBlank()) {
            return hold("AGENT_UNAVAILABLE",
                    "Returna did not return a usable decision. The refund is held for a manager.");
        }
        if (!Objects.equals(context.returnId(), body.returnId()) || !Objects.equals(context.version(), body.version())) {
            return hold("STALE_DECISION",
                    "Returna answered for a different return. The refund is held for a manager.");
        }
        AuthorizationDecision decision;
        try {
            decision = AuthorizationDecision.valueOf(body.decision().trim());
        } catch (IllegalArgumentException ex) {
            return hold("AGENT_UNAVAILABLE",
                    "Returna did not return a usable decision. The refund is held for a manager.");
        }
        List<AssessmentPayload.Reason> reasons = body.reasons() == null ? List.of() : body.reasons().stream()
                .filter(reason -> reason != null && reason.code() != null && !reason.code().isBlank())
                .map(reason -> new AssessmentPayload.Reason(
                        reason.code(),
                        reason.points() == null ? 0 : reason.points(),
                        reason.detail() == null ? "" : reason.detail()))
                .toList();
        AssessmentPayload assessment = new AssessmentPayload(
                body.policyVersion() == null ? "unscored" : body.policyVersion(),
                body.score() == null ? 0 : body.score(),
                body.level() == null ? "MEDIUM" : body.level(),
                reasons);
        String message = switch (decision) {
            case APPROVE -> "Returna approved the refund";
            case MANAGER_REVIEW -> "Returna held the refund for a manager";
            case DENY -> "Returna denied the refund";
        };
        return new AuthorizationResult(decision, message, assessment);
    }

    private static AuthorizationResult hold(String code, String detail) {
        AssessmentPayload assessment = new AssessmentPayload(
                "unscored",
                0,
                "MEDIUM",
                List.of(new AssessmentPayload.Reason(code, 0, detail)));
        return new AuthorizationResult(AuthorizationDecision.MANAGER_REVIEW, detail, assessment);
    }
}
