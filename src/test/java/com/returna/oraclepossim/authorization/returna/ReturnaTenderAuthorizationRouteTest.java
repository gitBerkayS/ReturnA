package com.returna.oraclepossim.authorization.returna;

import com.returna.oraclepossim.authorization.AuthorizationDecision;
import com.returna.oraclepossim.authorization.AuthorizationResult;
import com.returna.oraclepossim.authorization.ReturnAuthorizationContext;
import com.returna.oraclepossim.authorization.ReturnHistorySnapshot;
import com.returna.oraclepossim.authorization.ReturnLineContext;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ReturnaTenderAuthorizationRouteTest {

    @Test
    void mismatchedCorrelationIsHeldAsStale() throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/api/v1/evaluate", exchange -> {
            byte[] body = """
                    {"returnId":999,"version":1,"score":0,"level":"LOW","decision":"APPROVE","policyVersion":"returna-policy-v1","reasons":[]}
                    """.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();
        try {
            ReturnaTenderAuthorizationRoute route = route("http://127.0.0.1:" + server.getAddress().getPort());
            AuthorizationResult result = route.authorize(context(1L, 1L));
            assertEquals(AuthorizationDecision.MANAGER_REVIEW, result.decision());
            assertEquals("STALE_DECISION", result.assessment().reasons().get(0).code());
        } finally {
            server.stop(0);
        }
    }

    @Test
    void connectionFailureIsHeldAsUnavailable() {
        ReturnaTenderAuthorizationRoute route = route("http://127.0.0.1:9");
        AuthorizationResult result = route.authorize(context(4L, 2L));
        assertEquals(AuthorizationDecision.MANAGER_REVIEW, result.decision());
        assertEquals("AGENT_UNAVAILABLE", result.assessment().reasons().get(0).code());
        assertEquals(0, result.assessment().score());
        assertTrue(result.assessment().reasons().get(0).detail().contains("manager"));
    }

    @Test
    void aRejectedTokenIsHeldAndIsNotAppliedAsApproval() throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/api/v1/evaluate", exchange -> {
            String token = exchange.getRequestHeaders().getFirst("X-Returna-Token");
            int status = "route-secret".equals(token) ? 200 : 401;
            byte[] body = status == 200
                    ? """
                    {"returnId":4,"version":2,"score":0,"level":"LOW","decision":"APPROVE","policyVersion":"returna-policy-v1","reasons":[]}
                    """.getBytes(StandardCharsets.UTF_8)
                    : new byte[0];
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(status, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();
        try {
            ReturnaTenderAuthorizationRoute unsigned = new ReturnaTenderAuthorizationRoute(
                    "http://127.0.0.1:" + server.getAddress().getPort(), Duration.ofMillis(500), "other-secret");
            AuthorizationResult rejected = unsigned.authorize(context(4L, 2L));
            assertEquals(AuthorizationDecision.MANAGER_REVIEW, rejected.decision());
            assertEquals("AGENT_UNAVAILABLE", rejected.assessment().reasons().get(0).code());

            ReturnaTenderAuthorizationRoute signed = route("http://127.0.0.1:" + server.getAddress().getPort());
            AuthorizationResult approved = signed.authorize(context(4L, 2L));
            assertEquals(AuthorizationDecision.APPROVE, approved.decision());
        } finally {
            server.stop(0);
        }
    }

    private static ReturnaTenderAuthorizationRoute route(String baseUrl) {
        return new ReturnaTenderAuthorizationRoute(baseUrl, Duration.ofMillis(500), "route-secret");
    }

    private static ReturnAuthorizationContext context(Long returnId, Long version) {
        return new ReturnAuthorizationContext(
                returnId,
                version,
                10L,
                Instant.parse("2026-10-01T12:00:00Z"),
                Instant.parse("2026-12-07T12:00:00Z"),
                3L,
                "001",
                "cashier",
                new BigDecimal("12.50"),
                "CAD",
                "CASH",
                List.of(new ReturnLineContext(
                        1L, 2L, "BOTTLE-003", BigDecimal.ONE, new BigDecimal("12.50"), new BigDecimal("12.50"),
                        new BigDecimal("12.50"), "CHANGED_MIND", "NEW", "NORMAL")),
                new ReturnHistorySnapshot(0, 0, 0, null, 0));
    }
}
