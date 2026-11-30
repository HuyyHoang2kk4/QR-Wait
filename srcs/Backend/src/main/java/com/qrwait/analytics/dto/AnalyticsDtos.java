package com.qrwait.analytics.dto;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * DTO cho Module M10 (Analytics & Export CSV).
 */
public final class AnalyticsDtos {

    private AnalyticsDtos() {
    }

    public record HourlyCountDto(
            int hour,
            long totalTickets
    ) {}

    public record StaffRankingDto(
            UUID staffId,
            String staffName,
            long completedCount,
            double avgServiceMinutes
    ) {}

    public record AnalyticsOverviewDto(
            long totalTickets,
            long completedTickets,
            long noshowTickets,
            long cancelledTickets,
            double avgWaitMinutes,
            double avgServiceMinutes,
            double noshowRatePercent,
            List<HourlyCountDto> hourlyTraffic,
            Map<String, Long> statusBreakdown,
            List<StaffRankingDto> staffRanking
    ) {}
}
