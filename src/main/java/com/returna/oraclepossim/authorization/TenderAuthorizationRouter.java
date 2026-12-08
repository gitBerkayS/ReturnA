package com.returna.oraclepossim.authorization;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

@Component
public class TenderAuthorizationRouter {

    private final Map<String, TenderAuthorizationRoute> routes;
    private final String selectedRoute;

    public TenderAuthorizationRouter(List<TenderAuthorizationRoute> routes,
                                     @Value("${possim.tender.authorization-route:local}") String selectedRoute) {
        this.routes = routes.stream().collect(Collectors.toMap(TenderAuthorizationRoute::name, Function.identity()));
        this.selectedRoute = selectedRoute;
    }

    public AuthorizationResult authorize(ReturnAuthorizationContext context) {
        TenderAuthorizationRoute route = routes.get(selectedRoute);
        if (route == null) {
            throw new IllegalStateException("Tender authorization route '" + selectedRoute + "' is not installed");
        }
        return route.authorize(context);
    }

    public String selectedRoute() {
        return selectedRoute;
    }
}
