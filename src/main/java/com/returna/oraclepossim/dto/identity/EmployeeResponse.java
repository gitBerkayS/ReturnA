package com.returna.oraclepossim.dto.identity;

import com.returna.oraclepossim.model.identity.EmployeeRole;

public record EmployeeResponse(Long employeeId, String username, EmployeeRole role) {
}
