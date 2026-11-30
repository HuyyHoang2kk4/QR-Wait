package com.qrwait.ticket.dto;

import com.qrwait.queue.entity.QueueStatus;
import com.qrwait.ticket.entity.Ticket;
import com.qrwait.ticket.entity.TicketStatus;
import jakarta.validation.constraints.*;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * DTO cho Module M5, M6, M7 & M9 (Tickets).
 */
public final class TicketDtos {

    private TicketDtos() {
    }

    public record CheckinContextDto(
            UUID queueId,
            String queueName,
            String queuePrefix,
            QueueStatus queueStatus,
            UUID branchId,
            String branchName,
            String branchAddress,
            String organizationName,
            String logoUrl,
            boolean isGeoEnabled,
            int gpsRadiusMeters,
            int minPartySize,
            int maxPartySize,
            long waitingCount,
            long activeCountersCount,
            Integer estimatedWaitMinutes,
            UUID activeTicketId
    ) {}

    public record CreatePublicTicketRequest(
            @NotBlank String qrToken,
            @NotBlank @Size(max = 50) String displayName,
            @Size(max = 255) String notes,
            @NotNull @Min(1) Integer partySize,
            @NotBlank @Size(max = 64) String deviceToken,
            @DecimalMin("-90.0") @DecimalMax("90.0") Double latitude,
            @DecimalMin("-180.0") @DecimalMax("180.0") Double longitude
    ) {}

    public record CancelTicketRequest(
            @Size(max = 50) String reason
    ) {}

    public record TicketDetailDto(
            UUID id,
            UUID queueId,
            String queueName,
            UUID branchId,
            String branchName,
            String ticketNumber,
            int sequenceNumber,
            String displayName,
            String notes,
            int partySize,
            TicketStatus status,
            String counterName,
            int recallCount,
            boolean isAcknowledged,
            boolean isRestored,
            long aheadCount,
            long activeCountersCount,
            Integer estimatedWaitMinutes,
            Instant createdAt,
            Instant calledAt,
            Instant servingAt,
            Instant completedAt,
            Instant noshowAt,
            Instant cancelScheduledAt,
            Instant cancelledAt,
            String cancellationReason,
            Instant serverNow,
            Long version
    ) {}

    public record CallNextRequest(
            @NotNull UUID counterId
    ) {}

    public record TicketActionRequest(
            Long version
    ) {}

    public record TransferTicketRequest(
            UUID targetCounterId,
            UUID targetQueueId,
            @Size(max = 255) String reason,
            Long version
    ) {}

    public record CreateWalkinRequest(
            @NotBlank @Size(min = 2, max = 50) String displayName,
            @NotNull @Min(1) Integer partySize,
            @Size(max = 255) String notes
    ) {}

    public record TicketStaffDto(
            UUID id,
            UUID queueId,
            String ticketNumber,
            int sequenceNumber,
            String displayName,
            String notes,
            int partySize,
            boolean isWalkin,
            TicketStatus status,
            UUID counterId,
            String counterName,
            int recallCount,
            Instant lastRecalledAt,
            boolean isAcknowledged,
            boolean isRestored,
            Instant createdAt,
            Instant calledAt,
            Instant servingAt,
            Instant noshowAt,
            Instant cancelScheduledAt,
            Instant serverNow,
            Long version
    ) {
        public static TicketStaffDto from(Ticket t) {
            return new TicketStaffDto(
                    t.getId(),
                    t.getQueue().getId(),
                    t.getTicketNumber(),
                    t.getSequenceNumber(),
                    t.getDisplayName(),
                    t.getNotes(),
                    t.getPartySize(),
                    t.isWalkin(),
                    t.getStatus(),
                    t.getCounter() != null ? t.getCounter().getId() : null,
                    t.getCounter() != null ? t.getCounter().getName() : null,
                    t.getRecallCount(),
                    t.getLastRecalledAt(),
                    t.isAcknowledged(),
                    t.isRestored(),
                    t.getCreatedAt(),
                    t.getCalledAt(),
                    t.getServingAt(),
                    t.getNoshowAt(),
                    t.getCancelScheduledAt(),
                    Instant.now(),
                    t.getVersion()
            );
        }
    }

    public record StaffQueueStateDto(
            UUID queueId,
            String queueName,
            QueueStatus queueStatus,
            int currentSequence,
            TicketStaffDto currentCounterTicket,
            List<TicketStaffDto> waitingList,
            List<TicketStaffDto> noshowList
    ) {}
}
