package com.qrwait.iam;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.qrwait.iam.repository.UserRepository;
import com.qrwait.iam.security.GoogleTokenVerifier;
import com.qrwait.iam.security.GoogleTokenVerifier.GoogleUserInfo;
import com.qrwait.organization.repository.OrganizationRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.cache.CacheManager;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class M1AuthAndUserIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private OrganizationRepository organizationRepository;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private CacheManager cacheManager;

    @MockitoBean
    private GoogleTokenVerifier googleTokenVerifier;

    private final List<UUID> createdOrgIds = new ArrayList<>();

    @AfterEach
    void cleanup() {
        createdOrgIds.forEach(id -> organizationRepository.findById(id).ifPresent(organizationRepository::delete));
        createdOrgIds.clear();
        cacheManager.getCacheNames().forEach(name -> {
            var cache = cacheManager.getCache(name);
            if (cache != null) {
                cache.clear();
            }
        });
    }

    @Test
    void registerLoginRefreshLogoutAndBruteForceLockout() throws Exception {
        String email = "owner-" + UUID.randomUUID().toString().substring(0, 8) + "@qrwait.test";
        Map<String, Object> registerBody = Map.of(
                "email", email,
                "password", "Password123",
                "displayName", "Owner One",
                "organizationName", "Cafe M1 Test"
        );

        MvcResult regRes = mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(registerBody)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.accessToken").isNotEmpty())
                .andExpect(jsonPath("$.data.refreshToken").isNotEmpty())
                .andExpect(jsonPath("$.data.user.role").value("OWNER"))
                .andReturn();

        JsonNode regJson = objectMapper.readTree(regRes.getResponse().getContentAsString());
        UUID orgId = UUID.fromString(regJson.at("/data/user/organizationId").asText());
        createdOrgIds.add(orgId);
        String refreshToken = regJson.at("/data/refreshToken").asText();

        // Duplicate email must return 409 ERR_DUPLICATE_RESOURCE
        mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(registerBody)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("ERR_DUPLICATE_RESOURCE"));

        // Weak password (missing digits) must return 400 ERR_INVALID_INPUT
        mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "email", "weak-" + UUID.randomUUID().toString().substring(0, 6) + "@qrwait.test",
                                "password", "OnlyLetters",
                                "displayName", "Weak Pass",
                                "organizationName", "Weak Org"
                        ))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("ERR_INVALID_INPUT"));

        // Refresh token rotation (old refresh token works once, then becomes invalid)
        MvcResult refreshRes = mockMvc.perform(post("/api/v1/auth/refresh")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("refreshToken", refreshToken))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.refreshToken").isNotEmpty())
                .andReturn();

        String newAccessToken = objectMapper.readTree(refreshRes.getResponse().getContentAsString())
                .at("/data/accessToken").asText();
        String newRefreshToken = objectMapper.readTree(refreshRes.getResponse().getContentAsString())
                .at("/data/refreshToken").asText();

        mockMvc.perform(post("/api/v1/auth/refresh")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("refreshToken", refreshToken))))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.errorCode").value("ERR_INVALID_CREDENTIALS"));

        // Logout revokes newRefreshToken
        mockMvc.perform(post("/api/v1/auth/logout")
                        .header("Authorization", "Bearer " + newAccessToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("refreshToken", newRefreshToken))))
                .andExpect(status().isNoContent());

        mockMvc.perform(post("/api/v1/auth/refresh")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("refreshToken", newRefreshToken))))
                .andExpect(status().isUnauthorized());

        // Brute-force lockout after 5 failed attempts
        for (int i = 0; i < 5; i++) {
            mockMvc.perform(post("/api/v1/auth/login")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(Map.of("email", email, "password", "WrongPass1"))))
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.errorCode").value("ERR_INVALID_CREDENTIALS"));
        }

        mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("email", email, "password", "Password123"))))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.errorCode").value("ERR_TOO_MANY_LOGIN_ATTEMPTS"));
    }

    @Test
    void googleSsoAutoRegistersAndLogsInExistingUser() throws Exception {
        String ssoEmail = "sso-" + UUID.randomUUID().toString().substring(0, 8) + "@qrwait.test";
        when(googleTokenVerifier.verify("valid-google-token"))
                .thenReturn(new GoogleUserInfo(ssoEmail, "Google Owner"));

        MvcResult firstRes = mockMvc.perform(post("/api/v1/auth/google")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "idToken", "valid-google-token",
                                "organizationName", "Google Coffee"
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.user.email").value(ssoEmail))
                .andExpect(jsonPath("$.data.user.role").value("OWNER"))
                .andReturn();

        UUID orgId = UUID.fromString(objectMapper.readTree(firstRes.getResponse().getContentAsString())
                .at("/data/user/organizationId").asText());
        createdOrgIds.add(orgId);

        // Subsequent Google login keeps same organizationId
        mockMvc.perform(post("/api/v1/auth/google")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("idToken", "valid-google-token"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.user.organizationId").value(orgId.toString()));
    }

    @Test
    void staffAccountCreationScopingAndInstantRevocation() throws Exception {
        String ownerEmail = "owner-staff-" + UUID.randomUUID().toString().substring(0, 8) + "@qrwait.test";
        MvcResult regRes = mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "email", ownerEmail,
                                "password", "OwnerPass1",
                                "displayName", "Owner Boss",
                                "organizationName", "Tea House"
                        ))))
                .andExpect(status().isCreated())
                .andReturn();

        JsonNode regJson = objectMapper.readTree(regRes.getResponse().getContentAsString());
        String ownerToken = regJson.at("/data/accessToken").asText();
        createdOrgIds.add(UUID.fromString(regJson.at("/data/user/organizationId").asText()));

        // Create 2 branches
        String branch1Id = createBranch(ownerToken, "Branch Q1");
        String branch2Id = createBranch(ownerToken, "Branch Q7");

        // Owner creates Manager for Branch Q1 only
        String managerEmail = "mgr-" + UUID.randomUUID().toString().substring(0, 8) + "@qrwait.test";
        mockMvc.perform(post("/api/v1/users")
                        .header("Authorization", "Bearer " + ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "displayName", "Manager One",
                                "email", managerEmail,
                                "password", "Manager123",
                                "role", "MANAGER",
                                "branchIds", List.of(branch1Id)
                        ))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.role").value("MANAGER"));

        // Owner cannot create another OWNER directly -> 403
        mockMvc.perform(post("/api/v1/users")
                        .header("Authorization", "Bearer " + ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "displayName", "Rogue Owner",
                                "email", "rogue-" + UUID.randomUUID().toString().substring(0, 6) + "@qrwait.test",
                                "password", "Rogue1234",
                                "role", "OWNER",
                                "branchIds", List.of(branch1Id)
                        ))))
                .andExpect(status().isForbidden());

        // Login as Manager
        MvcResult mgrLogin = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("email", managerEmail, "password", "Manager123"))))
                .andExpect(status().isOk())
                .andReturn();
        String managerToken = objectMapper.readTree(mgrLogin.getResponse().getContentAsString())
                .at("/data/accessToken").asText();

        // Manager cannot assign Staff to Branch Q7 (outside their scope) -> 403
        mockMvc.perform(post("/api/v1/users")
                        .header("Authorization", "Bearer " + managerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "displayName", "Cross Branch Staff",
                                "email", "cross-" + UUID.randomUUID().toString().substring(0, 6) + "@qrwait.test",
                                "password", "Staff1234",
                                "role", "STAFF",
                                "branchIds", List.of(branch2Id)
                        ))))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("ERR_FORBIDDEN"));

        // Manager creates Staff in Branch Q1
        String staffEmail = "staff-" + UUID.randomUUID().toString().substring(0, 8) + "@qrwait.test";
        MvcResult staffRes = mockMvc.perform(post("/api/v1/users")
                        .header("Authorization", "Bearer " + managerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "displayName", "Staff One",
                                "email", staffEmail,
                                "password", "Staff1234",
                                "role", "STAFF",
                                "branchIds", List.of(branch1Id)
                        ))))
                .andExpect(status().isCreated())
                .andReturn();
        String staffId = objectMapper.readTree(staffRes.getResponse().getContentAsString()).at("/data/id").asText();

        // Staff logs in
        MvcResult staffLogin = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("email", staffEmail, "password", "Staff1234"))))
                .andExpect(status().isOk())
                .andReturn();
        String staffToken = objectMapper.readTree(staffLogin.getResponse().getContentAsString()).at("/data/accessToken").asText();
        String staffRefresh = objectMapper.readTree(staffLogin.getResponse().getContentAsString()).at("/data/refreshToken").asText();

        // Staff can access /api/v1/branches before revocation
        mockMvc.perform(get("/api/v1/branches")
                        .header("Authorization", "Bearer " + staffToken))
                .andExpect(status().isOk());

        // FR-004: Owner revokes Staff account -> instant blacklist + refresh token deletion
        mockMvc.perform(patch("/api/v1/users/" + staffId + "/status")
                        .header("Authorization", "Bearer " + ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("isActive", false))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.isActive").value(false));

        // Existing JWT is immediately rejected by JwtAuthenticationFilter -> Security blocks access
        mockMvc.perform(get("/api/v1/branches")
                        .header("Authorization", "Bearer " + staffToken))
                .andExpect(status().isForbidden());

        // Refresh token also revoked & login disabled
        mockMvc.perform(post("/api/v1/auth/refresh")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("refreshToken", staffRefresh))))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("email", staffEmail, "password", "Staff1234"))))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("ERR_ACCOUNT_DISABLED"));

        assertThat(userRepository.findByEmailIgnoreCase(staffEmail)).get().extracting("active").isEqualTo(false);
    }

    private String createBranch(String ownerToken, String name) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/v1/branches")
                        .header("Authorization", "Bearer " + ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "name", name,
                                "address", "123 Nguyen Hue",
                                "latitude", 10.7769,
                                "longitude", 106.7009
                        ))))
                .andExpect(status().isCreated())
                .andReturn();
        return objectMapper.readTree(res.getResponse().getContentAsString()).at("/data/id").asText();
    }
}
