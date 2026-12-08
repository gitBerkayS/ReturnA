package com.returna.oraclepossim.authorization;


public interface TenderAuthorizationRoute {

    String name();

    AuthorizationResult authorize(ReturnAuthorizationContext context);
}
