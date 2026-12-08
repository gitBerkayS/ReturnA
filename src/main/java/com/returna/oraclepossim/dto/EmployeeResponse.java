package com.returna.oraclepossim.dto;

import com.returna.oraclepossim.model.EmployeeRole;

public record EmployeeResponse(Long employeeId, String username, EmployeeRole role) {
}
