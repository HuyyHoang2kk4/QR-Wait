package com.qrwait.queue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.qrwait.organization.repository.OrganizationRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
class M2M3M4OrgQueueCounterQrIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private OrganizationRepository organizationRepository;

    private final List<UUID> createdOrgIds = new ArrayList<>();
    private final List<Path> uploadedFiles = new ArrayList<>();

    @AfterEach
    void cleanup() throws Exception {
        createdOrgIds.forEach(id -> organizationRepository.findById(id).ifPresent(organizationRepository::delete));
        createdOrgIds.clear();
        for (Path path : uploadedFiles) {
            Files.deleteIfExists(path);
        }
        uploadedFiles.clear();
    }

    @Test
    void orgProfileLogoBranchGeoTtsAndQueueCounterQrPosterFlow() throws Exception {
        // Register Owner
        String ownerEmail = "m234-" + UUID.randomUUID().toString().substring(0, 8) + "@qrwait.test";
        MvcResult regRes = mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "email", ownerEmail,
                                "password", "OwnerPass1",
                                "displayName", "M234 Owner",
                                "organizationName", "Highlands Demo"
                        ))))
                .andExpect(status().isCreated())
                .andReturn();
        JsonNode regJson = objectMapper.readTree(regRes.getResponse().getContentAsString());
        String token = regJson.at("/data/accessToken").asText();
        createdOrgIds.add(UUID.fromString(regJson.at("/data/user/organizationId").asText()));

        // FR-005: Get & update Organization + invalid timezone rejection + logo upload
        mockMvc.perform(get("/api/v1/organization").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.name").value("Highlands Demo"));

        mockMvc.perform(put("/api/v1/organization")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "name", "Highlands Flagship",
                                "timezone", "Invalid/Zone"
                        ))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("ERR_INVALID_INPUT"));

        mockMvc.perform(put("/api/v1/organization")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "name", "Highlands Flagship",
                                "timezone", "Asia/Ho_Chi_Minh"
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.name").value("Highlands Flagship"));

        MockMultipartFile logoFile = new MockMultipartFile(
                "file", "brand.png", "image/png", new byte[]{1, 2, 3, 4, 5});
        MvcResult logoRes = mockMvc.perform(multipart("/api/v1/organization/logo")
                        .file(logoFile)
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.logoUrl").isNotEmpty())
                .andReturn();
        String logoUrl = objectMapper.readTree(logoRes.getResponse().getContentAsString())
                .at("/data/logoUrl").asText();
        String logoFilename = logoUrl.substring(logoUrl.lastIndexOf('/') + 1);
        uploadedFiles.add(Path.of("uploads", "logos", logoFilename));

        // FR-006, FR-007, FR-036: Create Branch + Geo Radius + TTS Toggle
        MvcResult branchRes = mockMvc.perform(post("/api/v1/branches")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "name", "Chi nhanh Nguyen Hue",
                                "address", "42 Nguyen Hue, Q1",
                                "latitude", 10.7745,
                                "longitude", 106.7035
                        ))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.gpsRadiusMeters").value(100))
                .andExpect(jsonPath("$.data.ttsEnabled").value(true))
                .andReturn();
        String branchId = objectMapper.readTree(branchRes.getResponse().getContentAsString()).at("/data/id").asText();

        // Out-of-range GPS radius (20m < 30m) -> 400
        mockMvc.perform(patch("/api/v1/branches/" + branchId + "/geo")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "isGeoEnabled", true,
                                "gpsRadiusMeters", 20
                        ))))
                .andExpect(status().isBadRequest());

        mockMvc.perform(patch("/api/v1/branches/" + branchId + "/geo")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "isGeoEnabled", true,
                                "gpsRadiusMeters", 150
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.isGeoEnabled").value(true))
                .andExpect(jsonPath("$.data.gpsRadiusMeters").value(150));

        mockMvc.perform(patch("/api/v1/branches/" + branchId + "/tts")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("ttsEnabled", false))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.ttsEnabled").value(false));

        // FR-008: Create Queue + Duplicate prefix check + Party size check
        MvcResult queueRes = mockMvc.perform(post("/api/v1/branches/" + branchId + "/queues")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "name", "Ban nho 1-4 nguoi",
                                "prefix", "a",
                                "avgServiceMinutes", 8,
                                "minPartySize", 1,
                                "maxPartySize", 4,
                                "rotateQrOnSession", true
                        ))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.prefix").value("A"))
                .andExpect(jsonPath("$.data.status").value("OPEN"))
                .andExpect(jsonPath("$.data.qrToken").isNotEmpty())
                .andReturn();

        JsonNode qJson = objectMapper.readTree(queueRes.getResponse().getContentAsString());
        String queueId = qJson.at("/data/id").asText();
        String initialQrToken = qJson.at("/data/qrToken").asText();

        // Duplicate prefix "A" -> 409
        mockMvc.perform(post("/api/v1/branches/" + branchId + "/queues")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "name", "Duplicate Queue",
                                "prefix", "A"
                        ))))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("ERR_DUPLICATE_RESOURCE"));

        // Invalid party size min > max -> 400 ERR_PARTY_SIZE_INVALID
        mockMvc.perform(post("/api/v1/branches/" + branchId + "/queues")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "name", "Bad Size Queue",
                                "prefix", "B",
                                "minPartySize", 6,
                                "maxPartySize", 2
                        ))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("ERR_PARTY_SIZE_INVALID"));

        // FR-011: Create Counter linked to queue
        mockMvc.perform(post("/api/v1/branches/" + branchId + "/counters")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "name", "Quay 01",
                                "isActive", true,
                                "queueIds", List.of(queueId)
                        ))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.queueIds[0]").value(queueId));

        // FR-009: Pause and reopen queue
        mockMvc.perform(patch("/api/v1/queues/" + queueId + "/status")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("status", "PAUSED"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("PAUSED"));

        mockMvc.perform(patch("/api/v1/queues/" + queueId + "/status")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("status", "OPEN"))))
                .andExpect(status().isOk());

        // FR-012: Poster PDF and PNG generation
        MvcResult pdfRes = mockMvc.perform(get("/api/v1/queues/" + queueId + "/qr/poster")
                        .param("format", "pdf")
                        .param("paper", "A4")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.APPLICATION_PDF))
                .andReturn();
        byte[] pdfBytes = pdfRes.getResponse().getContentAsByteArray();
        assertThat(new String(pdfBytes, 0, 5, StandardCharsets.US_ASCII)).isEqualTo("%PDF-");

        MvcResult pngRes = mockMvc.perform(get("/api/v1/queues/" + queueId + "/qr/poster")
                        .param("format", "png")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.IMAGE_PNG))
                .andReturn();
        byte[] pngBytes = pngRes.getResponse().getContentAsByteArray();
        assertThat(pngBytes).hasSizeGreaterThan(100);

        // FR-013 & FR-015: Rotate QR token & verify old QR returns 410 ERR_QR_CODE_REVOKED
        MvcResult rotateRes = mockMvc.perform(post("/api/v1/queues/" + queueId + "/qr/rotate")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.qrToken").isNotEmpty())
                .andReturn();
        String rotatedToken = objectMapper.readTree(rotateRes.getResponse().getContentAsString())
                .at("/data/qrToken").asText();
        assertThat(rotatedToken).isNotEqualTo(initialQrToken);

        mockMvc.perform(get("/api/v1/public/checkin/" + initialQrToken))
                .andExpect(status().isGone())
                .andExpect(jsonPath("$.errorCode").value("ERR_QR_CODE_REVOKED"));

        mockMvc.perform(get("/api/v1/public/checkin/" + rotatedToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.queueId").value(queueId));

        // FR-010: Start new session (since rotateQrOnSession=true, QR rotates again)
        MvcResult resetRes = mockMvc.perform(post("/api/v1/queues/" + queueId + "/sessions/reset")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("confirmExpirePending", true))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.sessionNumber").value(2))
                .andExpect(jsonPath("$.data.newQrToken").isNotEmpty())
                .andReturn();
        String sessionQr = objectMapper.readTree(resetRes.getResponse().getContentAsString())
                .at("/data/newQrToken").asText();
        assertThat(sessionQr).isNotEqualTo(rotatedToken);
    }
}
