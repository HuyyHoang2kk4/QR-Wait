package com.qrwait.ticket.service;

import com.qrwait.display.service.WebSocketBroadcaster.WsBroadcastEvent;
import com.qrwait.iam.entity.User;
import com.qrwait.queue.entity.Queue;
import com.qrwait.queue.entity.QueueSession;
import com.qrwait.queue.entity.QueueSessionStatus;
import com.qrwait.queue.repository.CounterRepository;
import com.qrwait.queue.repository.QueueSessionRepository;
import com.qrwait.ticket.entity.Ticket;
import com.qrwait.ticket.entity.TicketAuditLog;
import com.qrwait.ticket.entity.TicketStatus;
import com.qrwait.ticket.repository.TicketAuditLogRepository;
import com.qrwait.ticket.repository.TicketRepository;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Helper dung chung giua QueueService, TicketPublicService, TicketStaffService va NoShowSchedulerJob
 * de ghi Audit Log, tinh thoi gian cho FIFO (BRL-004) va phat su kien WebSocket AFTER_COMMIT.
 */
@Component
public class TicketEventHelper {

    private final TicketAuditLogRepository auditLogRepository;
    private final TicketRepository ticketRepository;
    private final CounterRepository counterRepository;
    private final QueueSessionRepository queueSessionRepository;
    private final ApplicationEventPublisher eventPublisher;

    public TicketEventHelper(
            TicketAuditLogRepository auditLogRepository,
            TicketRepository ticketRepository,
            CounterRepository counterRepository,
            QueueSessionRepository queueSessionRepository,
            ApplicationEventPublisher eventPublisher) {
        this.auditLogRepository = auditLogRepository;
        this.ticketRepository = ticketRepository;
        this.counterRepository = counterRepository;
        this.queueSessionRepository = queueSessionRepository;
        this.eventPublisher = eventPublisher;
    }

    public void recordAudit(Ticket ticket, User staff, String fromStatus, TicketStatus toStatus, String note) {
        TicketAuditLog log = new TicketAuditLog();
        log.setTicket(ticket);
        log.setStaff(staff);
        log.setFromStatus(fromStatus);
        log.setToStatus(toStatus.name());
        log.setNote(note);
        auditLogRepository.save(log);
    }

    public QueueSession getOrCreateActiveSession(Queue queue) {
        return queueSessionRepository
                .findFirstByQueueIdAndStatusOrderBySessionNumberDesc(queue.getId(), QueueSessionStatus.ACTIVE)
                .orElseGet(() -> {
                    int nextNum = queueSessionRepository.findTopByQueueIdOrderBySessionNumberDesc(queue.getId())
                            .map(s -> s.getSessionNumber() + 1)
                            .orElse(1);
                    QueueSession session = new QueueSession();
                    session.setQueue(queue);
                    session.setSessionNumber(nextNum);
                    session.setStatus(QueueSessionStatus.ACTIVE);
                    return queueSessionRepository.save(session);
                });
    }

    public long countAheadTickets(Ticket ticket) {
        if (ticket.getStatus() != TicketStatus.WAITING) {
            return 0;
        }
        UUID queueId = ticket.getQueue().getId();
        UUID sessionId = ticket.getSession().getId();
        if (ticket.isRestored()) {
            return ticketRepository.countAheadWithSameRestoredFlag(
                    queueId, sessionId, true, ticket.getSequenceNumber(), ticket.getCreatedAt());
        }
        long restoredAhead = ticketRepository.countByQueueIdAndSessionIdAndStatusAndRestoredTrue(
                queueId, sessionId, TicketStatus.WAITING);
        long regularAhead = ticketRepository.countAheadWithSameRestoredFlag(
                queueId, sessionId, false, ticket.getSequenceNumber(), ticket.getCreatedAt());
        return restoredAhead + regularAhead;
    }

    public Integer estimateWaitMinutes(Queue queue, long aheadCount, long activeCountersCount) {
        if (activeCountersCount <= 0) {
            return null;
        }
        if (aheadCount <= 0) {
            return 0;
        }
        return (int) Math.ceil((double) aheadCount * queue.getAvgServiceMinutes() / activeCountersCount);
    }

    public long countActiveCounters(UUID queueId) {
        return counterRepository.countActiveCountersForQueue(queueId);
    }

    public void publishTicketEvent(String eventType, Ticket ticket) {
        Map<String, Object> payload = new HashMap<>();
        payload.put("eventId", UUID.randomUUID().toString());
        payload.put("type", eventType);
        payload.put("ticketId", ticket.getId().toString());
        payload.put("ticketNumber", ticket.getTicketNumber());
        payload.put("status", ticket.getStatus().name());
        payload.put("counterName", ticket.getCounter() != null ? ticket.getCounter().getName() : null);
        payload.put("recallCount", ticket.getRecallCount());
        payload.put("isAcknowledged", ticket.isAcknowledged());
        payload.put("cancelScheduledAt", ticket.getCancelScheduledAt() != null ? ticket.getCancelScheduledAt().toString() : null);
        payload.put("serverNow", Instant.now().toString());
        payload.put("version", ticket.getVersion());

        eventPublisher.publishEvent(new WsBroadcastEvent("/topic/ticket/" + ticket.getId(), payload));
    }

    public void publishQueueProgress(Queue queue, UUID sessionId) {
        long waitingCount = sessionId == null
                ? 0
                : ticketRepository.countByQueueIdAndSessionIdAndStatus(queue.getId(), sessionId, TicketStatus.WAITING);
        long activeCounters = counterRepository.countActiveCountersForQueue(queue.getId());

        Map<String, Object> queuePayload = new HashMap<>();
        queuePayload.put("type", "QUEUE_PROGRESS_UPDATED");
        queuePayload.put("queueId", queue.getId().toString());
        queuePayload.put("queueStatus", queue.getStatus().name());
        queuePayload.put("waitingCount", waitingCount);
        queuePayload.put("activeCountersCount", activeCounters);
        queuePayload.put("currentServingSeq", queue.getCurrentSequence());

        eventPublisher.publishEvent(new WsBroadcastEvent("/topic/queue/" + queue.getId(), queuePayload));
        publishStaffQueueUpdated(queue.getBranch().getId(), queue.getId(), null, waitingCount);
    }

    public void publishStaffQueueUpdated(UUID branchId, UUID queueId, UUID ticketId, long waitingCount) {
        Map<String, Object> staffPayload = new HashMap<>();
        staffPayload.put("type", "STAFF_QUEUE_UPDATED");
        staffPayload.put("queueId", queueId.toString());
        staffPayload.put("ticketId", ticketId != null ? ticketId.toString() : null);
        staffPayload.put("waitingCount", waitingCount);

        eventPublisher.publishEvent(new WsBroadcastEvent("/topic/staff/" + branchId, staffPayload));
    }

    public void publishTvAnnouncement(String eventType, Ticket ticket) {
        UUID branchId = ticket.getQueue().getBranch().getId();
        Map<String, Object> payload = new HashMap<>();
        payload.put("type", eventType);
        payload.put("ticketId", ticket.getId().toString());
        payload.put("ticketNumber", ticket.getTicketNumber());
        payload.put("displayName", ticket.getDisplayName());
        payload.put("counterName", ticket.getCounter() != null ? ticket.getCounter().getName() : null);
        payload.put("ttsEnabled", ticket.getQueue().getBranch().isTtsEnabled());
        payload.put("queueId", ticket.getQueue().getId().toString());

        eventPublisher.publishEvent(new WsBroadcastEvent("/topic/branch/" + branchId + "/tv", payload));
    }
}
