package com.returna.agent.api;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

/**
 * The POS and the agent share one secret. A missing or different token is rejected before the
 * policy runs. The response does not say which check failed.
 */
@Component
public class AgentTokenFilter extends OncePerRequestFilter {

    public static final String HEADER = "X-Returna-Token";

    private final String secret;

    public AgentTokenFilter(@Value("${returna.shared-secret:}") String secret) {
        if (secret == null || secret.isBlank()) {
            throw new IllegalStateException("returna.shared-secret is required");
        }
        this.secret = secret;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        if (!matches(secret, request.getHeader(HEADER))) {
            response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
            return;
        }
        chain.doFilter(request, response);
    }

    static boolean matches(String expected, String presented) {
        if (presented == null) {
            return false;
        }
        byte[] left = expected.getBytes(StandardCharsets.UTF_8);
        byte[] right = presented.getBytes(StandardCharsets.UTF_8);
        return MessageDigest.isEqual(left, right);
    }
}
