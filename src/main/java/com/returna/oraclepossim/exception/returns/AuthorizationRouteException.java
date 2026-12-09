package com.returna.oraclepossim.exception.returns;

/**
 * The authorization route threw or could not be called. The return stays
 * {@code PENDING_AUTHORIZATION}. The response uses a fixed message so the route's own
 * exception text, which may contain a tender token, is not returned to the client.
 */
public class AuthorizationRouteException extends RuntimeException {

    public static final String CODE = "ROUTE_FAILED";

    public AuthorizationRouteException() {
        super("Tender authorization is unavailable");
    }
}
