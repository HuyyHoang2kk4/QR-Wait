package com.qrwait.ticket;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.qrwait.noshow.NoShowSchedulerJob;
import com.qrwait.organization.repository.OrganizationRepository;
import com.qrwait.ticket.entity.TicketStatus;
import com.qrwait.ticket.repository.TicketAuditLogRepository;
import com.qrwait.ticket.repository.TicketRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.util.*;
import java.util.concurrent.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class M5M6M7TicketFlowIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private OrganizationRepository organizationRepository;

    @Autowired
    private TicketRepository ticketRepository;

    @Autowired
    private TicketAuditLogRepository auditLogRepository;

    @Autowired
    private NoShowSchedulerJob noShowSchedulerJob;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private final List<UUID> createdOrgIds = new ArrayList<>();

    @AfterEach
    void cleanup() {
        createdOrgIds.forEach(id -> organizationRepository.findById(id).ifPresent(organizationRepository::delete));
        createdOrgIds.clear();
    }

    @Test
    void publicCheckinGpsAntiSpamSelfCancelAndAckFlow() throws Exception {
        SetupContext ctx = setupEnvironment(true);

        // GPS enabled, missing coordinates -> 403 ERR_GPS_PERMISSION_DENIED
        mockMvc.perform(post("/api/v1/public/tickets")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "qrToken", ctx.qrToken,
                                "displayName", "Khach A",
                                "partySize", 2,
                                "deviceToken", "dev-001"
                        ))))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("ERR_GPS_PERMISSION_DENIED"));

        // GPS outside radius (~1.1km north) -> 403 ERR_OUT_OF_GPS_RADIUS with distanceMeters
        mockMvc.perform(post("/api/v1/public/tickets")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "qrToken", ctx.qrToken,
                                "displayName", "Khach Xa",
                                "partySize", 2,
                                "deviceToken", "dev-001",
                                "latitude", 10.7850,
                                "longitude", 106.7035
                        ))))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("ERR_OUT_OF_GPS_RADIUS"))
                .andExpect(jsonPath("$.details.distanceMeters").isNumber());

        // Invalid party size (5 > max 4) -> 400 ERR_PARTY_SIZE_INVALID
        mockMvc.perform(post("/api/v1/public/tickets")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "qrToken", ctx.qrToken,
                                "displayName", "Nhom Dong",
                                "partySize", 5,
                                "deviceToken", "dev-001",
                                "latitude", 10.7745,
                                "longitude", 106.7035
                        ))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("ERR_PARTY_SIZE_INVALID"));

        // Valid check-in inside GPS radius + XSS sanitize
        MvcResult t1Res = mockMvc.perform(post("/api/v1/public/tickets")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "qrToken", ctx.qrToken,
                                "displayName", "<script>x</script>Minh Anh",
                                "partySize", 2,
                                "deviceToken", "dev-001",
                                "latitude", 10.7746,
                                "longitude", 106.7035
                        ))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.ticketNumber").value("A-001"))
                .andExpect(jsonPath("$.data.displayName").value("xMinh Anh"))
                .andExpect(jsonPath("$.data.aheadCount").value(0))
                .andReturn();
        String t1Id = objectMapper.readTree(t1Res.getResponse().getContentAsString()).at("/data/id").asText();

        // FR-018: Rescanning QR with same deviceToken returns activeTicketId
        mockMvc.perform(get("/api/v1/public/checkin/" + ctx.qrToken)
                        .header("X-Device-Token", "dev-001"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.activeTicketId").value(t1Id));

        // FR-019: Spam attempt with same deviceToken -> 409 ERR_ACTIVE_TICKET_EXISTS
        mockMvc.perform(post("/api/v1/public/tickets")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "qrToken", ctx.qrToken,
                                "displayName", "Spammer",
                                "partySize", 2,
                                "deviceToken", "dev-001",
                                "latitude", 10.7746,
                                "longitude", 106.7035
                        ))))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("ERR_ACTIVE_TICKET_EXISTS"))
                .andExpect(jsonPath("$.details.activeTicketId").value(t1Id));

        // Second customer checks in -> A-002 with aheadCount=1 & estimatedWaitMinutes=10 (10 min / 1 counter * 1 ahead)
        MvcResult t2Res = mockMvc.perform(post("/api/v1/public/tickets")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "qrToken", ctx.qrToken,
                                "displayName", "Khach Thu 2",
                                "partySize", 3,
                                "deviceToken", "dev-002",
                                "latitude", 10.7746,
                                "longitude", 106.7035
                        ))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.ticketNumber").value("A-002"))
                .andExpect(jsonPath("$.data.aheadCount").value(1))
                .andExpect(jsonPath("$.data.activeCountersCount").value(2))
                .andExpect(jsonPath("$.data.estimatedWaitMinutes").value(5))
                .andReturn();
        String t2Id = objectMapper.readTree(t2Res.getResponse().getContentAsString()).at("/data/id").asText();

        // FR-023: Customer 1 self-cancels WAITING ticket -> frees dev-001, Customer 2 becomes aheadCount=0
        mockMvc.perform(post("/api/v1/public/tickets/" + t1Id + "/cancel")
                        .header("X-Device-Token", "dev-001")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("reason", "Ban viec dot xuat"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("CANCELLED"));

        mockMvc.perform(get("/api/v1/public/tickets/" + t2Id))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.aheadCount").value(0));

        // dev-001 can check in again immediately after self-cancel -> A-003
        mockMvc.perform(post("/api/v1/public/tickets")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "qrToken", ctx.qrToken,
                                "displayName", "Minh Anh Quay Lai",
                                "partySize", 2,
                                "deviceToken", "dev-001",
                                "latitude", 10.7746,
                                "longitude", 106.7035
                        ))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.ticketNumber").value("A-003"));

        // Staff calls A-002 -> Customer 2 cannot self-cancel while CALLED -> 409; Customer 2 can ACK_ARRIVAL while status stays CALLED
        mockMvc.perform(post("/api/v1/staff/queues/" + ctx.queueId + "/call-next")
                        .header("Authorization", "Bearer " + ctx.ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("counterId", ctx.counter1Id))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(t2Id))
                .andExpect(jsonPath("$.data.status").value("CALLED"));

        mockMvc.perform(post("/api/v1/public/tickets/" + t2Id + "/cancel")
                        .header("X-Device-Token", "dev-002"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("ERR_INVALID_STATE_TRANSITION"));

        // FR-022: ACK_ARRIVAL sets isAcknowledged=true and keeps status=CALLED
        mockMvc.perform(post("/api/v1/public/tickets/" + t2Id + "/ack")
                        .header("X-Device-Token", "dev-002"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.isAcknowledged").value(true))
                .andExpect(jsonPath("$.data.status").value("CALLED"));
    }

    @Test
    void staffLifecycleRecallRateLimitVersionConflictAndTransfer() throws Exception {
        SetupContext ctx = setupEnvironment(false);
        String t1Id = createPublicTicket(ctx.qrToken, "Khach 01", "dev-life-1");

        // Call Next without waiting tickets on a second queue -> 400 ERR_NO_WAITING_TICKETS
        mockMvc.perform(post("/api/v1/staff/queues/" + ctx.secondQueueId + "/call-next")
                        .header("Authorization", "Bearer " + ctx.ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("counterId", ctx.counter2Id))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("ERR_NO_WAITING_TICKETS"));

        // Call Next -> CALLED
        MvcResult callRes = mockMvc.perform(post("/api/v1/staff/queues/" + ctx.queueId + "/call-next")
                        .header("Authorization", "Bearer " + ctx.ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("counterId", ctx.counter1Id))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("CALLED"))
                .andReturn();
        long version = objectMapper.readTree(callRes.getResponse().getContentAsString()).at("/data/version").asLong();

        // Stale @Version -> 409 ERR_CONCURRENT_CONFLICT
        mockMvc.perform(post("/api/v1/staff/tickets/" + t1Id + "/serve")
                        .header("Authorization", "Bearer " + ctx.ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("version", version + 99))))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("ERR_CONCURRENT_CONFLICT"));

        // Immediate Recall within 15s -> 429 ERR_RECALL_RATE_LIMITED
        mockMvc.perform(post("/api/v1/staff/tickets/" + t1Id + "/recall")
                        .header("Authorization", "Bearer " + ctx.ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("version", version))))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.errorCode").value("ERR_RECALL_RATE_LIMITED"));

        // Simulate 20s passing for up to 3 recalls, then 4th recall fails with 400 ERR_RECALL_LIMIT_EXCEEDED
        for (int i = 1; i <= 3; i++) {
            jdbcTemplate.update(
                    "UPDATE tickets SET called_at = NOW() - INTERVAL '20 seconds', last_recalled_at = COALESCE(last_recalled_at, called_at) - INTERVAL '20 seconds' WHERE id = ?",
                    UUID.fromString(t1Id)
            );
            MvcResult recallRes = mockMvc.perform(post("/api/v1/staff/tickets/" + t1Id + "/recall")
                            .header("Authorization", "Bearer " + ctx.ownerToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(Map.of("version", version))))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.recallCount").value(i))
                    .andReturn();
            version = objectMapper.readTree(recallRes.getResponse().getContentAsString()).at("/data/version").asLong();
        }

        mockMvc.perform(post("/api/v1/staff/tickets/" + t1Id + "/recall")
                        .header("Authorization", "Bearer " + ctx.ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("version", version))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("ERR_RECALL_LIMIT_EXCEEDED"));

        // FR-030: Transfer to Counter 2 (keeps number & CALLED status)
        MvcResult transferCounterRes = mockMvc.perform(post("/api/v1/staff/tickets/" + t1Id + "/transfer")
                        .header("Authorization", "Bearer " + ctx.ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "targetCounterId", ctx.counter2Id,
                                "reason", "Quay 1 dong",
                                "version", version
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.counterId").value(ctx.counter2Id.toString()))
                .andExpect(jsonPath("$.data.status").value("CALLED"))
                .andReturn();
        version = objectMapper.readTree(transferCounterRes.getResponse().getContentAsString()).at("/data/version").asLong();

        // FR-027 & FR-028: Serve -> Complete
        MvcResult serveRes = mockMvc.perform(post("/api/v1/staff/tickets/" + t1Id + "/serve")
                        .header("Authorization", "Bearer " + ctx.ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("version", version))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("SERVING"))
                .andReturn();
        version = objectMapper.readTree(serveRes.getResponse().getContentAsString()).at("/data/version").asLong();

        mockMvc.perform(post("/api/v1/staff/tickets/" + t1Id + "/complete")
                        .header("Authorization", "Bearer " + ctx.ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("version", version))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("COMPLETED"));

        // Verify Audit Trail recorded full lifecycle
        assertThat(auditLogRepository.findByTicketIdOrderByTransitionAtAsc(UUID.fromString(t1Id)))
                .hasSizeGreaterThanOrEqualTo(6);

        // Test Transfer to another Queue (CALLED -> WAITING with isRestored=true in target queue)
        String t2Id = createPublicTicket(ctx.qrToken, "Khach Doi Hang", "dev-life-2");
        MvcResult call2Res = mockMvc.perform(post("/api/v1/staff/queues/" + ctx.queueId + "/call-next")
                        .header("Authorization", "Bearer " + ctx.ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("counterId", ctx.counter1Id))))
                .andExpect(status().isOk())
                .andReturn();
        long v2 = objectMapper.readTree(call2Res.getResponse().getContentAsString()).at("/data/version").asLong();

        mockMvc.perform(post("/api/v1/staff/tickets/" + t2Id + "/transfer")
                        .header("Authorization", "Bearer " + ctx.ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "targetQueueId", ctx.secondQueueId,
                                "reason", "Di nham hang cho",
                                "version", v2
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.queueId").value(ctx.secondQueueId.toString()))
                .andExpect(jsonPath("$.data.status").value("WAITING"))
                .andExpect(jsonPath("$.data.isRestored").value(true));
    }

    @Test
    void concurrentSkipLockedCallNextNeverAssignsSameTicketTwice() throws Exception {
        SetupContext ctx = setupEnvironment(false);
        String t1Id = createPublicTicket(ctx.qrToken, "Concurrent 1", "dev-c1");
        String t2Id = createPublicTicket(ctx.qrToken, "Concurrent 2", "dev-c2");

        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);

        Callable<String> task1 = () -> {
            ready.countDown();
            start.await(5, TimeUnit.SECONDS);
            MvcResult res = mockMvc.perform(post("/api/v1/staff/queues/" + ctx.queueId + "/call-next")
                            .header("Authorization", "Bearer " + ctx.ownerToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(Map.of("counterId", ctx.counter1Id))))
                    .andExpect(status().isOk())
                    .andReturn();
            return objectMapper.readTree(res.getResponse().getContentAsString()).at("/data/id").asText();
        };
        Callable<String> task2 = () -> {
            ready.countDown();
            start.await(5, TimeUnit.SECONDS);
            MvcResult res = mockMvc.perform(post("/api/v1/staff/queues/" + ctx.queueId + "/call-next")
                            .header("Authorization", "Bearer " + ctx.ownerToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(Map.of("counterId", ctx.counter2Id))))
                    .andExpect(status().isOk())
                    .andReturn();
            return objectMapper.readTree(res.getResponse().getContentAsString()).at("/data/id").asText();
        };

        Future<String> f1 = pool.submit(task1);
        Future<String> f2 = pool.submit(task2);
        assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
        start.countDown();

        String called1 = f1.get(10, TimeUnit.SECONDS);
        String called2 = f2.get(10, TimeUnit.SECONDS);
        pool.shutdown();

        assertThat(Set.of(called1, called2)).containsExactlyInAnyOrder(t1Id, t2Id);
    }

    @Test
    void noShowRestorePriorityAndAutoCancelSchedulerJob() throws Exception {
        SetupContext ctx = setupEnvironment(false);
        String t1Id = createPublicTicket(ctx.qrToken, "Khach Vang Mat 1", "dev-ns-1");
        String t2Id = createPublicTicket(ctx.qrToken, "Khach Binh Thuong 2", "dev-ns-2");

        // Call A-001 -> Mark NO_SHOW (sets cancelScheduledAt = +15m)
        MvcResult call1 = mockMvc.perform(post("/api/v1/staff/queues/" + ctx.queueId + "/call-next")
                        .header("Authorization", "Bearer " + ctx.ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("counterId", ctx.counter1Id))))
                .andExpect(status().isOk())
                .andReturn();
        long v1 = objectMapper.readTree(call1.getResponse().getContentAsString()).at("/data/version").asLong();

        MvcResult ns1 = mockMvc.perform(post("/api/v1/staff/tickets/" + t1Id + "/noshow")
                        .header("Authorization", "Bearer " + ctx.ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("version", v1))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("NO_SHOW"))
                .andExpect(jsonPath("$.data.cancelScheduledAt").isNotEmpty())
                .andReturn();
        long ns1Version = objectMapper.readTree(ns1.getResponse().getContentAsString()).at("/data/version").asLong();

        // Call A-002 immediately (counter was freed!) -> Mark NO_SHOW too
        MvcResult call2 = mockMvc.perform(post("/api/v1/staff/queues/" + ctx.queueId + "/call-next")
                        .header("Authorization", "Bearer " + ctx.ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("counterId", ctx.counter1Id))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(t2Id))
                .andReturn();
        long v2 = objectMapper.readTree(call2.getResponse().getContentAsString()).at("/data/version").asLong();

        MvcResult ns2 = mockMvc.perform(post("/api/v1/staff/tickets/" + t2Id + "/noshow")
                        .header("Authorization", "Bearer " + ctx.ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("version", v2))))
                .andExpect(status().isOk())
                .andReturn();
        long ns2Version = objectMapper.readTree(ns2.getResponse().getContentAsString()).at("/data/version").asLong();

        // Create a third regular ticket A-003
        String t3Id = createPublicTicket(ctx.qrToken, "Khach Moi 3", "dev-ns-3");

        // FR-032: Restore t1 within grace period -> becomes WAITING with isRestored=true, prioritized BEFORE t3!
        mockMvc.perform(post("/api/v1/staff/tickets/" + t1Id + "/restore")
                        .header("Authorization", "Bearer " + ctx.ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("version", ns1Version))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("WAITING"))
                .andExpect(jsonPath("$.data.isRestored").value(true));

        // Next callNext MUST pick t1 (restored) BEFORE t3 (non-restored)
        mockMvc.perform(post("/api/v1/staff/queues/" + ctx.queueId + "/call-next")
                        .header("Authorization", "Bearer " + ctx.ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("counterId", ctx.counter1Id))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(t1Id));

        // Expire t2's grace period in DB -> restoreNoShow must reject with 410 ERR_NOSHOW_RESTORE_EXPIRED
        jdbcTemplate.update(
                "UPDATE tickets SET cancel_scheduled_at = NOW() - INTERVAL '1 minute' WHERE id = ?",
                UUID.fromString(t2Id)
        );
        mockMvc.perform(post("/api/v1/staff/tickets/" + t2Id + "/restore")
                        .header("Authorization", "Bearer " + ctx.ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("version", ns2Version))))
                .andExpect(status().isGone())
                .andExpect(jsonPath("$.errorCode").value("ERR_NOSHOW_RESTORE_EXPIRED"));

        // FR-033: Run NoShowSchedulerJob -> auto-cancels t2 & frees dev-ns-2
        int cancelledCount = noShowSchedulerJob.cancelExpiredNoShowTickets();
        assertThat(cancelledCount).isGreaterThanOrEqualTo(1);

        var t2 = ticketRepository.findById(UUID.fromString(t2Id)).orElseThrow();
        assertThat(t2.getStatus()).isEqualTo(TicketStatus.CANCELLED);
        assertThat(t2.getCancellationReason()).isEqualTo(NoShowSchedulerJob.NO_SHOW_TIMEOUT_REASON);

        // Customer dev-ns-2 can immediately take a brand new ticket!
        mockMvc.perform(post("/api/v1/public/tickets")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "qrToken", ctx.qrToken,
                                "displayName", "Khach Quay Lai Sau Huy",
                                "partySize", 2,
                                "deviceToken", "dev-ns-2"
                        ))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.ticketNumber").value("A-004"));
        assertThat(t3Id).isNotNull();
    }

    private String createPublicTicket(String qrToken, String name, String deviceToken) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/v1/public/tickets")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "qrToken", qrToken,
                                "displayName", name,
                                "partySize", 2,
                                "deviceToken", deviceToken
                        ))))
                .andExpect(status().isCreated())
                .andReturn();
        return objectMapper.readTree(res.getResponse().getContentAsString()).at("/data/id").asText();
    }

    private SetupContext setupEnvironment(boolean enableGeo) throws Exception {
        String email = "m567-" + UUID.randomUUID().toString().substring(0, 8) + "@qrwait.test";
        MvcResult regRes = mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "email", email,
                                "password", "OwnerPass1",
                                "displayName", "Ticket Owner",
                                "organizationName", "QRWait Bistro"
                        ))))
                .andExpect(status().isCreated())
                .andReturn();
        JsonNode regJson = objectMapper.readTree(regRes.getResponse().getContentAsString());
        String ownerToken = regJson.at("/data/accessToken").asText();
        createdOrgIds.add(UUID.fromString(regJson.at("/data/user/organizationId").asText()));

        MvcResult branchRes = mockMvc.perform(post("/api/v1/branches")
                        .header("Authorization", "Bearer " + ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "name", "Main Branch",
                                "address", "10 Le Loi",
                                "latitude", 10.7745,
                                "longitude", 106.7035
                        ))))
                .andExpect(status().isCreated())
                .andReturn();
        UUID branchId = UUID.fromString(objectMapper.readTree(branchRes.getResponse().getContentAsString()).at("/data/id").asText());

        if (enableGeo) {
            mockMvc.perform(patch("/api/v1/branches/" + branchId + "/geo")
                            .header("Authorization", "Bearer " + ownerToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(Map.of(
                                    "isGeoEnabled", true,
                                    "gpsRadiusMeters", 100
                            ))))
                    .andExpect(status().isOk());
        }

        MvcResult q1Res = mockMvc.perform(post("/api/v1/branches/" + branchId + "/queues")
                        .header("Authorization", "Bearer " + ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "name", "Hang A",
                                "prefix", "A",
                                "avgServiceMinutes", 10,
                                "minPartySize", 1,
                                "maxPartySize", 4
                        ))))
                .andExpect(status().isCreated())
                .andReturn();
        JsonNode q1Json = objectMapper.readTree(q1Res.getResponse().getContentAsString());
        UUID queueId = UUID.fromString(q1Json.at("/data/id").asText());
        String qrToken = q1Json.at("/data/qrToken").asText();

        MvcResult q2Res = mockMvc.perform(post("/api/v1/branches/" + branchId + "/queues")
                        .header("Authorization", "Bearer " + ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "name", "Hang B",
                                "prefix", "B",
                                "avgServiceMinutes", 12,
                                "minPartySize", 1,
                                "maxPartySize", 8
                        ))))
                .andExpect(status().isCreated())
                .andReturn();
        UUID secondQueueId = UUID.fromString(objectMapper.readTree(q2Res.getResponse().getContentAsString()).at("/data/id").asText());

        MvcResult c1Res = mockMvc.perform(post("/api/v1/branches/" + branchId + "/counters")
                        .header("Authorization", "Bearer " + ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "name", "Quay 01",
                                "isActive", true,
                                "queueIds", List.of(queueId.toString(), secondQueueId.toString())
                        ))))
                .andExpect(status().isCreated())
                .andReturn();
        UUID counter1Id = UUID.fromString(objectMapper.readTree(c1Res.getResponse().getContentAsString()).at("/data/id").asText());

        MvcResult c2Res = mockMvc.perform(post("/api/v1/branches/" + branchId + "/counters")
                        .header("Authorization", "Bearer " + ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "name", "Quay 02",
                                "isActive", true,
                                "queueIds", List.of(queueId.toString(), secondQueueId.toString())
                        ))))
                .andExpect(status().isCreated())
                .andReturn();
        UUID counter2Id = UUID.fromString(objectMapper.readTree(c2Res.getResponse().getContentAsString()).at("/data/id").asText());

        return new SetupContext(ownerToken, branchId, queueId, secondQueueId, qrToken, counter1Id, counter2Id);
    }

    private record SetupContext(
            String ownerToken,
            UUID branchId,
            UUID queueId,
            UUID secondQueueId,
            String qrToken,
            UUID counter1Id,
            UUID counter2Id
    ) {}
}
