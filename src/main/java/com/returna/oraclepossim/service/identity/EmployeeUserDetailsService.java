package com.returna.oraclepossim.service.identity;

import com.returna.oraclepossim.model.identity.Employee;
import com.returna.oraclepossim.repository.identity.EmployeeRepository;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;

@Service
public class EmployeeUserDetailsService implements UserDetailsService {

    private final EmployeeRepository employees;

    public EmployeeUserDetailsService(EmployeeRepository employees) {
        this.employees = employees;
    }

    @Override
    public UserDetails loadUserByUsername(String username) {
        Employee employee = employees.findByUsername(username)
                .orElseThrow(() -> new UsernameNotFoundException("Employee " + username + " was not found"));
        return User.withUsername(employee.getUsername())
                .password(employee.getPasswordHash())
                .roles(employee.getRole().name())
                .build();
    }
}
