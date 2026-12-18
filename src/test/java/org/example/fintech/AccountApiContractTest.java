package org.example.fintech;

import org.example.fintech.dto.request.RegisterRequest;
import org.example.fintech.service.AuthService;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import static org.hamcrest.Matchers.hasLength;
import static org.hamcrest.Matchers.notNullValue;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Pins the HTTP contract introduced by the restructure: request payloads on
 * POSTs, the uniform error body, and request-id correlation.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class AccountApiContractTest {

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private AuthService authService;

    private String bearer;

    @BeforeAll
    void registerUser() {
        var auth = authService.register(
                new RegisterRequest("dave", "dave@example.com", "password123", "Dave Roe"));
        bearer = "Bearer " + auth.token();
    }

    @Test
    void openAccountRequiresAPayloadAndReturnsTheNewAccount() throws Exception {
        mockMvc.perform(post("/api/v1/accounts")
                        .header("Authorization", bearer)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"accountType\":\"CURRENT\",\"nickname\":\"Bills\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.accountType").value("CURRENT"))
                .andExpect(jsonPath("$.nickname").value("Bills"))
                .andExpect(jsonPath("$.currency").value("USD"))
                .andExpect(jsonPath("$.balance").value(0))
                .andExpect(jsonPath("$.accountNumber", startsWith("AC")));
    }

    @Test
    void missingAccountTypeIsAValidationErrorWithFieldDetail() throws Exception {
        mockMvc.perform(post("/api/v1/accounts")
                        .header("Authorization", bearer)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"nickname\":\"no type\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Validation failed"))
                .andExpect(jsonPath("$.fieldErrors.accountType", notNullValue()))
                .andExpect(jsonPath("$.path").value("/api/v1/accounts"))
                .andExpect(jsonPath("$.requestId", hasLength(36)));
    }

    @Test
    void customersCannotOpenSystemAccounts() throws Exception {
        mockMvc.perform(post("/api/v1/accounts")
                        .header("Authorization", bearer)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"accountType\":\"SYSTEM\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("System accounts cannot be opened by customers"));
    }

    @Test
    void malformedJsonIsA400NotA500() throws Exception {
        mockMvc.perform(post("/api/v1/accounts")
                        .header("Authorization", bearer)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{not json"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Malformed or missing request body"));
    }

    @Test
    void suppliedRequestIdIsEchoedBackAndUsedInErrors() throws Exception {
        String rid = "trace-abc-12345";
        mockMvc.perform(get("/api/v1/accounts/AC0000000000")
                        .header("Authorization", bearer)
                        .header("X-Request-Id", rid))
                .andExpect(status().isNotFound())
                .andExpect(header().string("X-Request-Id", rid))
                .andExpect(jsonPath("$.requestId").value(rid));
    }

    @Test
    void generatedRequestIdIsPresentOnSuccess() throws Exception {
        mockMvc.perform(get("/api/v1/accounts").header("Authorization", bearer))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Request-Id", hasLength(36)))
                .andExpect(jsonPath("$[0].accountType").value("SAVINGS"))
                .andExpect(jsonPath("$[0].nickname").value("Primary"));
    }
}
