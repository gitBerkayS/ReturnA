package com.returna.oraclepossim.web.identity;

import com.returna.oraclepossim.model.identity.Employee;
import com.returna.oraclepossim.model.identity.EmployeeRole;
import com.returna.oraclepossim.repository.identity.EmployeeRepository;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = "spring.profiles.active=test")
@AutoConfigureMockMvc
@Transactional
class FrontendConnectivityTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private EmployeeRepository employees;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Test
    @DirtiesContext(methodMode = DirtiesContext.MethodMode.BEFORE_METHOD)
    void sameOriginSessionReachesAMutatingCallAndLogoutEndsIt() throws Exception {
        employees.save(new Employee("cashier", passwordEncoder.encode("dev-password"), EmployeeRole.CASHIER));
        employees.save(new Employee("manager", passwordEncoder.encode("dev-password"), EmployeeRole.MANAGER));

        MvcResult csrf = mockMvc.perform(get("/api/v1/auth/csrf"))
                .andExpect(status().isNoContent())
                .andExpect(header().exists("X-XSRF-TOKEN"))
                .andReturn();
        Cookie issued = csrf.getResponse().getCookie("XSRF-TOKEN");
        assertNotNull(issued);
        assertEquals(issued.getValue(), csrf.getResponse().getHeader("X-XSRF-TOKEN"));

        MvcResult login = mockMvc.perform(post("/api/v1/auth/login")
                        .cookie(issued)
                        .header("X-XSRF-TOKEN", issued.getValue())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"cashier\",\"password\":\"dev-password\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.role").value("CASHIER"))
                .andReturn();
        MockHttpSession session = (MockHttpSession) login.getRequest().getSession(false);
        Cookie nextToken = login.getResponse().getCookie("XSRF-TOKEN");
        String token = nextToken == null ? issued.getValue() : nextToken.getValue();

        mockMvc.perform(get("/api/v1/auth/me").session(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.username").value("cashier"));

        mockMvc.perform(post("/api/v1/pos-events")
                        .session(session)
                        .cookie(new Cookie("XSRF-TOKEN", token))
                        .header("X-XSRF-TOKEN", token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"events":[{
                                  "event":"proof_type_selected",
                                  "eventId":"evt-session",
                                  "occurredAt":"2026-12-08T18:02:11.430Z",
                                  "sequence":1,
                                  "operatorId":"2001",
                                  "actor":{"id":null,"role":"cashier","identitySource":"demo-placeholder-not-authenticated"},
                                  "register":{"organizationId":"1","storeId":"1042","workstationId":"3","businessDate":"2026-12-08","tillId":"3","transSeq":1},
                                  "intent":{"action":"PROOF_TYPE_SELECTED","entryMethod":"selected"},
                                  "screen":"proof-type",
                                  "source":"pos",
                                  "details":{"choice":"blind_return"},
                                  "persisted":true
                                }]}
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.events[0].actor.username").value("cashier"));

        mockMvc.perform(get("/api/v1/pos-events/evt-session").session(session))
                .andExpect(status().isForbidden());

        MvcResult managerLogin = mockMvc.perform(post("/api/v1/auth/login")
                        .cookie(new Cookie("XSRF-TOKEN", token))
                        .header("X-XSRF-TOKEN", token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"manager\",\"password\":\"dev-password\"}"))
                .andExpect(status().isOk())
                .andReturn();
        MockHttpSession managerSession = (MockHttpSession) managerLogin.getRequest().getSession(false);
        mockMvc.perform(get("/api/v1/pos-events/evt-session").session(managerSession))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.actor.username").value("cashier"));

        mockMvc.perform(post("/api/v1/auth/logout")
                        .session(managerSession)
                        .cookie(new Cookie("XSRF-TOKEN", token))
                        .header("X-XSRF-TOKEN", token))
                .andExpect(status().isNoContent());
        mockMvc.perform(get("/api/v1/auth/me").session(managerSession))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void anUnlistedOriginIsNotGrantedCredentialedAccess() throws Exception {
        mockMvc.perform(get("/api/v1/auth/csrf").header("Origin", "http://evil.example"))
                .andExpect(status().isNoContent())
                .andExpect(header().doesNotExist("Access-Control-Allow-Origin"));
        mockMvc.perform(post("/api/v1/returns/1/manager-decisions")
                        .with(user("cashier").roles("CASHIER"))
                        .header("Origin", "http://localhost:5173")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"decision\":\"APPROVE\"}"))
                .andExpect(status().isForbidden());
    }
}
