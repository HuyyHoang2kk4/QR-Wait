package com.qrwait.display.dto;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * DTO cho Module M8 (TV Display Secret Token & Bootstrap).
 */
public final class TvDisplayDtos {

    private TvDisplayDtos() {
    }

    public record ScreenTokenDto(
            UUID branchId,
            String token,
            String displayUrl,
            Instant createdAt
    ) {}

    public record ServingCardDto(
            UUID ticketId,
            String ticketNumber,
            String displayName,
            String counterName,
            Instant calledAt
    ) {}

    public record QueueQrDto(
            UUID queueId,
            String queueName,
            String prefix,
            String qrToken
    ) {}

    public record TvDisplayBootstrapDto(
            UUID branchId,
            String branchName,
            String organizationName,
            String logoUrl,
            boolean ttsEnabled,
            List<ServingCardDto> servingCards,
            List<ServingCardDto> recentCalled,
            List<QueueQrDto> queuesQr
    ) {}
}
