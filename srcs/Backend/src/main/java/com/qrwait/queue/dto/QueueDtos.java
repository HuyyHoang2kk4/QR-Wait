package com.qrwait.queue.dto;

import com.qrwait.queue.entity.*;
import jakarta.validation.constraints.*;

import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

/**
 * DTO cho Module M3 (Queues, QueueSessions & Counters).
 */
public final class QueueDtos {

    private QueueDtos() {
    }

    public record QueueDto(
            UUID id,
            UUID branchId,
            String name,
            String prefix,
            int avgServiceMinutes,
            int minPartySize,
            int maxPartySize,
            QueueStatus status,
            String qrToken,
            boolean rotateQrOnSession,
            int currentSequence,
            Instant createdAt
    ) {
        public static QueueDto from(Queue q) {
            return new QueueDto(
                    q.getId(),
                    q.getBranch().getId(),
                    q.getName(),
                    q.getPrefix(),
                    q.getAvgServiceMinutes(),
                    q.getMinPartySize(),
                    q.getMaxPartySize(),
                    q.getStatus(),
                    q.getQrToken(),
                    q.isRotateQrOnSession(),
                    q.getCurrentSequence(),
                    q.getCreatedAt()
            );
        }
    }

    public record CreateQueueRequest(
            @NotBlank @Size(min = 2, max = 100) String name,
            @NotBlank @Pattern(regexp = "^[A-Za-z]{1,3}$", message = "Tien to chi gom 1-3 chu cai A-Z.") String prefix,
            @Min(1) Integer avgServiceMinutes,
            @Min(1) Integer minPartySize,
            @Min(1) Integer maxPartySize,
            Boolean rotateQrOnSession
    ) {}

    public record UpdateQueueRequest(
            @NotBlank @Size(min = 2, max = 100) String name,
            @Min(1) Integer avgServiceMinutes,
            @Min(1) Integer minPartySize,
            @Min(1) Integer maxPartySize,
            Boolean rotateQrOnSession
    ) {}

    public record UpdateQueueStatusRequest(
            @NotNull QueueStatus status
    ) {}

    public record ResetSessionRequest(
            boolean confirmExpirePending
    ) {}

    public record QueueSessionDto(
            UUID id,
            UUID queueId,
            int sessionNumber,
            QueueSessionStatus status,
            Instant startedAt,
            Instant endedAt,
            String newQrToken
    ) {
        public static QueueSessionDto from(QueueSession s, String newQrToken) {
            return new QueueSessionDto(
                    s.getId(),
                    s.getQueue().getId(),
                    s.getSessionNumber(),
                    s.getStatus(),
                    s.getStartedAt(),
                    s.getEndedAt(),
                    newQrToken
            );
        }
    }

    public record CounterDto(
            UUID id,
            UUID branchId,
            String name,
            boolean isActive,
            List<UUID> queueIds,
            Instant createdAt
    ) {
        public static CounterDto from(Counter c) {
            List<UUID> queueIds = c.getQueues() == null
                    ? List.of()
                    : c.getQueues().stream()
                            .map(Queue::getId)
                            .sorted(Comparator.comparing(UUID::toString))
                            .toList();
            return new CounterDto(
                    c.getId(),
                    c.getBranch().getId(),
                    c.getName(),
                    c.isActive(),
                    queueIds,
                    c.getCreatedAt()
            );
        }
    }

    public record UpsertCounterRequest(
            @NotBlank @Size(min = 1, max = 50) String name,
            Boolean isActive,
            List<UUID> queueIds
    ) {}
}
