package com.returna.oraclepossim.service.identity;

import com.returna.oraclepossim.model.identity.Employee;
import com.returna.oraclepossim.repository.identity.EmployeeRepository;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

@Component
public class CurrentEmployee {

    private final EmployeeRepository employees;

    public CurrentEmployee(EmployeeRepository employees) {
        this.employees = employees;
    }

    public Employee require() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !authentication.isAuthenticated()
                || authentication instanceof AnonymousAuthenticationToken) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Employee authentication is required");
        }
        return employees.findByUsername(authentication.getName())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED,
                        "Authenticated employee was not found"));
    }
}
