package com.qrwait.noshow;

import com.qrwait.ticket.entity.Ticket;
import com.qrwait.ticket.entity.TicketStatus;
import com.qrwait.ticket.repository.TicketRepository;
import com.qrwait.ticket.service.TicketEventHelper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;

/**
 * Module M7: Tien trinh chay ngam moi 15 giay quet va tu dong huy ve NO_SHOW qua 15 phut (FR-033, BRL-007).
 */
@Component
public class NoShowSchedulerJob {

    private static final Logger log = LoggerFactory.getLogger(NoShowSchedulerJob.class);
    public static final String NO_SHOW_TIMEOUT_REASON = "NO_SHOW_TIMEOUT_15MIN";

    private final TicketRepository ticketRepository;
    private final TicketEventHelper ticketEventHelper;

    public NoShowSchedulerJob(TicketRepository ticketRepository, TicketEventHelper ticketEventHelper) {
        this.ticketRepository = ticketRepository;
        this.ticketEventHelper = ticketEventHelper;
    }

    @Scheduled(fixedDelay = 15_000)
    @Transactional
    public int cancelExpiredNoShowTickets() {
        try {
            Instant now = Instant.now();
            List<Ticket> expiredTickets = ticketRepository.findExpiredNoShowBatchForUpdate(now);
            if (expiredTickets.isEmpty()) {
                return 0;
            }

            for (Ticket ticket : expiredTickets) {
                ticket.setStatus(TicketStatus.CANCELLED);
                ticket.setCancelledAt(now);
                ticket.setCancellationReason(NO_SHOW_TIMEOUT_REASON);
                ticket.setCounter(null);
                ticketRepository.save(ticket);

                ticketEventHelper.recordAudit(ticket, null, TicketStatus.NO_SHOW.name(),
                        TicketStatus.CANCELLED, NO_SHOW_TIMEOUT_REASON);
                ticketEventHelper.publishTicketEvent("TICKET_CANCELLED", ticket);
                ticketEventHelper.publishStaffQueueUpdated(
                        ticket.getQueue().getBranch().getId(),
                        ticket.getQueue().getId(),
                        ticket.getId(),
                        ticketRepository.countByQueueIdAndSessionIdAndStatus(
                                ticket.getQueue().getId(), ticket.getSession().getId(), TicketStatus.WAITING)
                );
            }
            log.info("Auto-cancelled {} expired NO_SHOW ticket(s)", expiredTickets.size());
            return expiredTickets.size();
        } catch (Exception ex) {
            log.error("Failed during NoShowSchedulerJob execution", ex);
            return 0;
        }
    }
}
