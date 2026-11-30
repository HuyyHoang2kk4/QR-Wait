package com.qrwait.queue.service;

import com.qrwait.common.exception.BusinessException;
import com.qrwait.common.exception.ErrorCode;
import com.qrwait.common.util.TokenGenerator;
import com.qrwait.display.service.WebSocketBroadcaster.WsBroadcastEvent;
import com.qrwait.iam.entity.User;
import com.qrwait.iam.repository.UserRepository;
import com.qrwait.iam.security.UserPrincipal;
import com.qrwait.organization.entity.Branch;
import com.qrwait.organization.service.BranchAccessGuard;
import com.qrwait.queue.dto.QueueDtos.*;
import com.qrwait.queue.entity.Queue;
import com.qrwait.queue.entity.QueueSession;
import com.qrwait.queue.entity.QueueSessionStatus;
import com.qrwait.queue.entity.QueueStatus;
import com.qrwait.queue.repository.QueueRepository;
import com.qrwait.queue.repository.QueueSessionRepository;
import com.qrwait.ticket.entity.Ticket;
import com.qrwait.ticket.entity.TicketStatus;
import com.qrwait.ticket.repository.TicketRepository;
import com.qrwait.ticket.service.TicketEventHelper;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Module M3: Quan ly Hang cho, Trang thai OPEN/PAUSED/CLOSED & Mo Phien moi Reset 001 (FR-008..010).
 */
@Service
public class QueueService {

    private static final List<TicketStatus> NON_TERMINAL_STATUSES = List.of(
            TicketStatus.WAITING, TicketStatus.CALLED, TicketStatus.SERVING, TicketStatus.NO_SHOW
    );

    private final QueueRepository queueRepository;
    private final QueueSessionRepository queueSessionRepository;
    private final TicketRepository ticketRepository;
    private final UserRepository userRepository;
    private final BranchAccessGuard branchAccessGuard;
    private final TicketEventHelper ticketEventHelper;
    private final ApplicationEventPublisher eventPublisher;

    public QueueService(
            QueueRepository queueRepository,
            QueueSessionRepository queueSessionRepository,
            TicketRepository ticketRepository,
            UserRepository userRepository,
            BranchAccessGuard branchAccessGuard,
            TicketEventHelper ticketEventHelper,
            ApplicationEventPublisher eventPublisher) {
        this.queueRepository = queueRepository;
        this.queueSessionRepository = queueSessionRepository;
        this.ticketRepository = ticketRepository;
        this.userRepository = userRepository;
        this.branchAccessGuard = branchAccessGuard;
        this.ticketEventHelper = ticketEventHelper;
        this.eventPublisher = eventPublisher;
    }

    @Transactional(readOnly = true)
    public List<QueueDto> listQueues(UserPrincipal actor, UUID branchId) {
        branchAccessGuard.requireBranchAccess(actor, branchId);
        return queueRepository.findByBranchIdOrderByCreatedAtAsc(branchId).stream()
                .map(QueueDto::from)
                .toList();
    }

    @Transactional
    public QueueDto createQueue(UserPrincipal actor, UUID branchId, CreateQueueRequest req) {
        Branch branch = branchAccessGuard.requireBranchAccess(actor, branchId);
        String prefix = req.prefix().trim().toUpperCase();
        if (!prefix.matches("^[A-Z]{1,3}$")) {
            throw new BusinessException(ErrorCode.ERR_INVALID_INPUT,
                    "Tien to chi gom 1-3 chu cai in hoa A-Z.");
        }
        if (queueRepository.existsByBranchIdAndPrefixIgnoreCase(branchId, prefix)) {
            throw new BusinessException(ErrorCode.ERR_DUPLICATE_RESOURCE,
                    "Tien to '" + prefix + "' da ton tai trong chi nhanh nay.");
        }

        int minParty = req.minPartySize() != null ? req.minPartySize() : 1;
        int maxParty = req.maxPartySize() != null ? req.maxPartySize() : 20;
        validatePartySizeRange(minParty, maxParty);

        Queue queue = new Queue();
        queue.setBranch(branch);
        queue.setName(req.name().trim());
        queue.setPrefix(prefix);
        queue.setAvgServiceMinutes(req.avgServiceMinutes() != null ? req.avgServiceMinutes() : 10);
        queue.setMinPartySize(minParty);
        queue.setMaxPartySize(maxParty);
        queue.setStatus(QueueStatus.OPEN);
        queue.setQrToken(TokenGenerator.nextHexToken(16));
        queue.setRotateQrOnSession(Boolean.TRUE.equals(req.rotateQrOnSession()));
        queue.setCurrentSequence(0);
        queue = queueRepository.save(queue);

        QueueSession session = new QueueSession();
        session.setQueue(queue);
        session.setSessionNumber(1);
        session.setStatus(QueueSessionStatus.ACTIVE);
        queueSessionRepository.save(session);

        return QueueDto.from(queue);
    }

    @Transactional
    public QueueDto updateQueue(UserPrincipal actor, UUID queueId, UpdateQueueRequest req) {
        Queue queue = requireQueueWithAccess(actor, queueId);
        int minParty = req.minPartySize() != null ? req.minPartySize() : queue.getMinPartySize();
        int maxParty = req.maxPartySize() != null ? req.maxPartySize() : queue.getMaxPartySize();
        validatePartySizeRange(minParty, maxParty);

        queue.setName(req.name().trim());
        if (req.avgServiceMinutes() != null) {
            queue.setAvgServiceMinutes(req.avgServiceMinutes());
        }
        queue.setMinPartySize(minParty);
        queue.setMaxPartySize(maxParty);
        if (req.rotateQrOnSession() != null) {
            queue.setRotateQrOnSession(req.rotateQrOnSession());
        }
        return QueueDto.from(queueRepository.save(queue));
    }

    @Transactional
    public QueueDto updateQueueStatus(UserPrincipal actor, UUID queueId, UpdateQueueStatusRequest req) {
        Queue queue = requireQueueWithAccess(actor, queueId);
        queue.setStatus(req.status());
        queue = queueRepository.save(queue);

        eventPublisher.publishEvent(new WsBroadcastEvent(
                "/topic/queue/" + queue.getId(),
                Map.of(
                        "type", "QUEUE_STATUS_CHANGED",
                        "queueId", queue.getId().toString(),
                        "queueStatus", queue.getStatus().name()
                )
        ));
        eventPublisher.publishEvent(new WsBroadcastEvent(
                "/topic/staff/" + queue.getBranch().getId(),
                Map.of(
                        "type", "STAFF_QUEUE_UPDATED",
                        "queueId", queue.getId().toString(),
                        "queueStatus", queue.getStatus().name()
                )
        ));
        return QueueDto.from(queue);
    }

    @Transactional
    public QueueSessionDto startNewSession(UserPrincipal actor, UUID queueId, ResetSessionRequest req) {
        if (req != null && !req.confirmExpirePending()) {
            throw new BusinessException(ErrorCode.ERR_INVALID_INPUT,
                    "Vui long xac nhan het han cac ve ton dong truoc khi mo phien moi.");
        }

        Queue queue = queueRepository.findByIdForUpdate(queueId)
                .orElseThrow(() -> new BusinessException(ErrorCode.ERR_RESOURCE_NOT_FOUND,
                        "Khong tim thay hang cho."));
        branchAccessGuard.verifyOrganizationAndBranch(actor, queue.getBranch());

        User actorUser = actor.userId() != null
                ? userRepository.findById(actor.userId()).orElse(null)
                : null;

        Instant now = Instant.now();
        int nextSessionNumber = 1;
        QueueSession activeSession = queueSessionRepository
                .findFirstByQueueIdAndStatusOrderBySessionNumberDesc(queueId, QueueSessionStatus.ACTIVE)
                .orElse(null);

        if (activeSession != null) {
            activeSession.setStatus(QueueSessionStatus.CLOSED);
            activeSession.setEndedAt(now);
            queueSessionRepository.save(activeSession);
            nextSessionNumber = activeSession.getSessionNumber() + 1;

            List<Ticket> pendingTickets = ticketRepository.findBySessionIdAndStatusIn(
                    activeSession.getId(), NON_TERMINAL_STATUSES);
            for (Ticket ticket : pendingTickets) {
                String fromStatus = ticket.getStatus().name();
                ticket.setStatus(TicketStatus.EXPIRED);
                ticket.setCounter(null);
                ticket.setCancelScheduledAt(null);
                ticket.setCancellationReason("SESSION_RESET");
                ticketRepository.save(ticket);
                ticketEventHelper.recordAudit(ticket, actorUser, fromStatus, TicketStatus.EXPIRED,
                        "Mo phien moi reset 001");
                ticketEventHelper.publishTicketEvent("TICKET_EXPIRED", ticket);
            }
        } else {
            nextSessionNumber = queueSessionRepository.findTopByQueueIdOrderBySessionNumberDesc(queueId)
                    .map(s -> s.getSessionNumber() + 1)
                    .orElse(1);
        }

        QueueSession newSession = new QueueSession();
        newSession.setQueue(queue);
        newSession.setSessionNumber(nextSessionNumber);
        newSession.setStartedAt(now);
        newSession.setStatus(QueueSessionStatus.ACTIVE);
        newSession = queueSessionRepository.save(newSession);

        queue.setCurrentSequence(0);
        String newQrToken = null;
        if (queue.isRotateQrOnSession()) {
            newQrToken = TokenGenerator.nextHexToken(16);
            queue.setQrToken(newQrToken);
            eventPublisher.publishEvent(new WsBroadcastEvent(
                    "/topic/branch/" + queue.getBranch().getId() + "/tv",
                    Map.of(
                            "type", "TV_QR_ROTATED",
                            "qrQueueId", queue.getId().toString(),
                            "qrToken", newQrToken
                    )
            ));
        }
        queueRepository.save(queue);

        eventPublisher.publishEvent(new WsBroadcastEvent(
                "/topic/queue/" + queue.getId(),
                Map.of(
                        "type", "QUEUE_SESSION_RESET",
                        "queueId", queue.getId().toString(),
                        "queueStatus", queue.getStatus().name(),
                        "waitingCount", 0,
                        "currentServingSeq", 0
                )
        ));
        ticketEventHelper.publishStaffQueueUpdated(queue.getBranch().getId(), queue.getId(), null, 0);

        return QueueSessionDto.from(newSession, newQrToken);
    }

    public Queue requireQueueWithAccess(UserPrincipal actor, UUID queueId) {
        Queue queue = queueRepository.findWithBranchById(queueId)
                .orElseThrow(() -> new BusinessException(ErrorCode.ERR_RESOURCE_NOT_FOUND,
                        "Khong tim thay hang cho yeu cau."));
        branchAccessGuard.verifyOrganizationAndBranch(actor, queue.getBranch());
        return queue;
    }

    private static void validatePartySizeRange(int minParty, int maxParty) {
        if (minParty < 1 || maxParty < minParty) {
            throw new BusinessException(ErrorCode.ERR_PARTY_SIZE_INVALID,
                    "Quy mo nhom khong hop le (maxPartySize phai >= minPartySize >= 1).");
        }
    }
}
