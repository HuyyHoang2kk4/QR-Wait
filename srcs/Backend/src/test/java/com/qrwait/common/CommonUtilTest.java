package com.qrwait.common;

import com.qrwait.common.util.HaversineUtil;
import com.qrwait.common.util.TokenGenerator;
import com.qrwait.common.util.XssSanitizer;
import com.qrwait.ticket.entity.TicketStatus;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class CommonUtilTest {

    @Test
    void haversineComputesExpectedDistance() {
        double samePoint = HaversineUtil.distanceMeters(21.0285, 105.8542, 21.0285, 105.8542);
        assertThat(samePoint).isZero();

        // ~111m per 0.001 degree latitude
        double north = HaversineUtil.distanceMeters(21.0285, 105.8542, 21.0295, 105.8542);
        assertThat(north).isBetween(105.0, 115.0);
    }

    @Test
    void xssSanitizerStripsHtmlTagsAndTrims() {
        assertThat(XssSanitizer.sanitize(null)).isNull();
        assertThat(XssSanitizer.sanitize("  <script>alert(1)</script>Nguyen Van A  "))
                .isEqualTo("alert(1)Nguyen Van A");
        assertThat(XssSanitizer.sanitize("<b>   </b>")).isEmpty();
    }

    @Test
    void tokenGeneratorProducesHexTokensAndDeterministicSha256() {
        String token1 = TokenGenerator.nextHexToken(16);
        String token2 = TokenGenerator.nextHexToken(16);
        assertThat(token1).hasSize(32).matches("^[0-9a-f]+$");
        assertThat(token1).isNotEqualTo(token2);

        String hashA = TokenGenerator.sha256Hex("sample-refresh-token");
        String hashB = TokenGenerator.sha256Hex("sample-refresh-token");
        assertThat(hashA).hasSize(64).isEqualTo(hashB);
    }

    @Test
    void ticketStatusActiveAndTerminalPartitionCorrectly() {
        assertThat(TicketStatus.WAITING.isActive()).isTrue();
        assertThat(TicketStatus.CALLED.isActive()).isTrue();
        assertThat(TicketStatus.SERVING.isActive()).isTrue();
        assertThat(TicketStatus.NO_SHOW.isActive()).isTrue();

        assertThat(TicketStatus.COMPLETED.isTerminal()).isTrue();
        assertThat(TicketStatus.CANCELLED.isTerminal()).isTrue();
        assertThat(TicketStatus.EXPIRED.isTerminal()).isTrue();
    }
}
