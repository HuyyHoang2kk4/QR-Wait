package com.qrwait.ticket.service;

import com.qrwait.common.exception.BusinessException;
import com.qrwait.common.exception.ErrorCode;
import com.qrwait.iam.entity.User;
import com.qrwait.iam.repository.UserRepository;
import com.qrwait.iam.security.UserPrincipal;
import com.qrwait.organization.service.BranchAccessGuard;
import com.qrwait.queue.entity.Counter;
import com.qrwait.queue.entity.Queue;
import com.qrwait.queue.entity.QueueSession;
import com.qrwait.queue.entity.QueueSessionStatus;
import com.qrwait.queue.entity.QueueStatus;
import com.qrwait.queue.repository.CounterRepository;
import com.qrwait.queue.repository.QueueRepository;
import com.qrwait.queue.repository.QueueSessionRepository;
import com.qrwait.queue.service.QueueService;
import com.qrwait.ticket.dto.TicketDtos.*;
import com.qrwait.ticket.entity.Ticket;
import com.qrwait.ticket.entity.TicketStatus;
import com.qrwait.ticket.repository.TicketRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Module M6 & M7 (Restore): Dieu phoi Staff Panel 1 cham & Khoa da tang (FR-024..030, FR-032).
 */
@Service
public class TicketStaffService {

    private static final int MAX_RECALL_COUNT = 3;
    private static final long RECALL_COOLDOWN_SECONDS = 15L;
    private static final long NOSHOW_GRACE_SECONDS = 900L;
    private static final List<TicketStatus> COUNTER_ACTIVE_STATUSES = List.of(
            TicketStatus.CALLED, TicketStatus.SERVING
    );

    private final TicketRepository ticketRepository;
    private final QueueRepository queueRepository;
    private final QueueSessionRepository queueSessionRepository;
    private final CounterRepository counterRepository;
    private final UserRepository userRepository;
    private final QueueService queueService;
    private final BranchAccessGuard branchAccessGuard;
    private final TicketEventHelper ticketEventHelper;

    public TicketStaffService(
            TicketRepository ticketRepository,
            QueueRepository queueRepository,
            QueueSessionRepository queueSessionRepository,
            CounterRepository counterRepository,
            UserRepository userRepository,
            QueueService queueService,
            BranchAccessGuard branchAccessGuard,
            TicketEventHelper ticketEventHelper) {
        this.ticketRepository = ticketRepository;
        this.queueRepository = queueRepository;
        this.queueSessionRepository = queueSessionRepository;
        this.counterRepository = counterRepository;
        this.userRepository = userRepository;
        this.queueService = queueService;
        this.branchAccessGuard = branchAccessGuard;
        this.ticketEventHelper = ticketEventHelper;
    }

    @Transactional(readOnly = true)
    public StaffQueueStateDto getStaffQueueState(UserPrincipal actor, UUID queueId, UUID counterId) {
        Queue queue = queueService.requireQueueWithAccess(actor, queueId);

        TicketStaffDto currentCounterTicket = null;
        if (counterId != null) {
            Counter counter = counterRepository.findWithBranchAndQueuesById(counterId)
                    .orElseThrow(() -> new BusinessException(ErrorCode.ERR_COUNTER_REQUIRED));
            branchAccessGuard.verifyOrganizationAndBranch(actor, counter.getBranch());
            currentCounterTicket = ticketRepository.findActiveOnCounter(counterId, COUNTER_ACTIVE_STATUSES)
                    .stream()
                    .findFirst()
                    .map(TicketStaffDto::from)
                    .orElse(null);
        }

        QueueSession session = queueSessionRepository
                .findFirstByQueueIdAndStatusOrderBySessionNumberDesc(queueId, QueueSessionStatus.ACTIVE)
                .orElse(null);

        List<TicketStaffDto> waitingList = session == null
                ? List.of()
                : ticketRepository.findQueueListByStatus(queueId, session.getId(), TicketStatus.WAITING)
                        .stream().map(TicketStaffDto::from).toList();
        List<TicketStaffDto> noshowList = session == null
                ? List.of()
                : ticketRepository.findQueueListByStatus(queueId, session.getId(), TicketStatus.NO_SHOW)
                        .stream().map(TicketStaffDto::from).toList();

        return new StaffQueueStateDto(
                queue.getId(),
                queue.getName(),
                queue.getStatus(),
                queue.getCurrentSequence(),
                currentCounterTicket,
                waitingList,
                noshowList
        );
    }

    @Transactional
    public TicketStaffDto callNext(UserPrincipal actor, UUID queueId, CallNextRequest req) {
        Queue queue = queueService.requireQueueWithAccess(actor, queueId);
        Counter counter = requireValidActiveCounterForQueue(actor, req.counterId(), queue);

        QueueSession session = queueSessionRepository
                .findFirstByQueueIdAndStatusOrderBySessionNumberDesc(queueId, QueueSessionStatus.ACTIVE)
                .orElseThrow(() -> new BusinessException(ErrorCode.ERR_NO_WAITING_TICKETS));

        Ticket ticket = ticketRepository.findNextWaitingForUpdateSkipLocked(queueId, session.getId())
                .orElseThrow(() -> new BusinessException(ErrorCode.ERR_NO_WAITING_TICKETS));

        User staff = resolveStaff(actor);
        Instant now = Instant.now();
        ticket.setStatus(TicketStatus.CALLED);
        ticket.setCounter(counter);
        ticket.setStaff(staff);
        ticket.setCalledAt(now);
        ticket.setRecallCount(0);
        ticket.setLastRecalledAt(null);
        ticket.setAcknowledged(false);
        ticket = ticketRepository.saveAndFlush(ticket);

        ticketEventHelper.recordAudit(ticket, staff, TicketStatus.WAITING.name(), TicketStatus.CALLED,
                "Goi tai " + counter.getName());
        ticketEventHelper.publishTicketEvent("TICKET_CALLED", ticket);
        ticketEventHelper.publishTvAnnouncement("TV_CALL_ANNOUNCE", ticket);
        ticketEventHelper.publishQueueProgress(queue, session.getId());

        return TicketStaffDto.from(ticket);
    }

    @Transactional
    public TicketStaffDto recall(UserPrincipal actor, UUID ticketId, TicketActionRequest req) {
        Ticket ticket = requireTicketForAction(actor, ticketId, req != null ? req.version() : null, TicketStatus.CALLED);

        if (ticket.getRecallCount() >= MAX_RECALL_COUNT) {
            throw new BusinessException(ErrorCode.ERR_RECALL_LIMIT_EXCEEDED);
        }

        Instant now = Instant.now();
        Instant lastSignal = ticket.getLastRecalledAt() != null ? ticket.getLastRecalledAt() : ticket.getCalledAt();
        if (lastSignal != null) {
            long elapsedSeconds = Duration.between(lastSignal, now).getSeconds();
            if (elapsedSeconds < RECALL_COOLDOWN_SECONDS) {
                long remaining = RECALL_COOLDOWN_SECONDS - elapsedSeconds;
                throw new BusinessException(
                        ErrorCode.ERR_RECALL_RATE_LIMITED,
                        "Vui long doi it nhat " + remaining + " giay truoc khi thuc hien goi lai.",
                        Map.of("retryAfterSeconds", remaining)
                );
            }
        }

        User staff = resolveStaff(actor);
        ticket.setRecallCount(ticket.getRecallCount() + 1);
        ticket.setLastRecalledAt(now);
        ticket = ticketRepository.saveAndFlush(ticket);

        ticketEventHelper.recordAudit(ticket, staff, TicketStatus.CALLED.name(), TicketStatus.CALLED,
                "Goi lai lan " + ticket.getRecallCount());
        ticketEventHelper.publishTicketEvent("TICKET_RECALLED", ticket);
        ticketEventHelper.publishTvAnnouncement("TV_CALL_ANNOUNCE", ticket);

        return TicketStaffDto.from(ticket);
    }

    @Transactional
    public TicketStaffDto startServing(UserPrincipal actor, UUID ticketId, TicketActionRequest req) {
        Ticket ticket = requireTicketForAction(actor, ticketId, req != null ? req.version() : null, TicketStatus.CALLED);
        User staff = resolveStaff(actor);

        ticket.setStatus(TicketStatus.SERVING);
        ticket.setStaff(staff);
        ticket.setServingAt(Instant.now());
        ticket = ticketRepository.saveAndFlush(ticket);

        ticketEventHelper.recordAudit(ticket, staff, TicketStatus.CALLED.name(), TicketStatus.SERVING, "Bat dau phuc vu");
        ticketEventHelper.publishTicketEvent("TICKET_SERVING", ticket);
        ticketEventHelper.publishTvAnnouncement("TV_STATE_SYNC", ticket);
        ticketEventHelper.publishQueueProgress(ticket.getQueue(), ticket.getSession().getId());

        return TicketStaffDto.from(ticket);
    }

    @Transactional
    public TicketStaffDto complete(UserPrincipal actor, UUID ticketId, TicketActionRequest req) {
        Ticket ticket = requireTicketForAction(actor, ticketId, req != null ? req.version() : null, TicketStatus.SERVING);
        User staff = resolveStaff(actor);

        ticket.setStatus(TicketStatus.COMPLETED);
        ticket.setStaff(staff);
        ticket.setCompletedAt(Instant.now());
        ticket = ticketRepository.saveAndFlush(ticket);

        ticketEventHelper.recordAudit(ticket, staff, TicketStatus.SERVING.name(), TicketStatus.COMPLETED, "Hoan tat phuc vu");
        ticketEventHelper.publishTicketEvent("TICKET_COMPLETED", ticket);
        ticketEventHelper.publishTvAnnouncement("TV_STATE_SYNC", ticket);
        ticketEventHelper.publishQueueProgress(ticket.getQueue(), ticket.getSession().getId());

        return TicketStaffDto.from(ticket);
    }

    @Transactional
    public TicketStaffDto markNoShow(UserPrincipal actor, UUID ticketId, TicketActionRequest req) {
        Ticket ticket = requireTicketForAction(actor, ticketId, req != null ? req.version() : null, TicketStatus.CALLED);
        User staff = resolveStaff(actor);
        Instant now = Instant.now();

        ticket.setStatus(TicketStatus.NO_SHOW);
        ticket.setStaff(staff);
        ticket.setNoshowAt(now);
        ticket.setCancelScheduledAt(now.plusSeconds(NOSHOW_GRACE_SECONDS));
        ticket.setCounter(null);
        ticket = ticketRepository.saveAndFlush(ticket);

        ticketEventHelper.recordAudit(ticket, staff, TicketStatus.CALLED.name(), TicketStatus.NO_SHOW,
                "Khach vang mat - bat dau an han 15 phut");
        ticketEventHelper.publishTicketEvent("TICKET_NOSHOW", ticket);
        ticketEventHelper.publishTvAnnouncement("TV_STATE_SYNC", ticket);
        ticketEventHelper.publishQueueProgress(ticket.getQueue(), ticket.getSession().getId());

        return TicketStaffDto.from(ticket);
    }

    @Transactional
    public TicketStaffDto restoreNoShow(UserPrincipal actor, UUID ticketId, TicketActionRequest req) {
        Ticket ticket = requireTicketForAction(actor, ticketId, req != null ? req.version() : null, TicketStatus.NO_SHOW);

        if (ticket.getCancelScheduledAt() != null && !Instant.now().isBefore(ticket.getCancelScheduledAt())) {
            throw new BusinessException(ErrorCode.ERR_NOSHOW_RESTORE_EXPIRED);
        }

        User staff = resolveStaff(actor);
        ticket.setStatus(TicketStatus.WAITING);
        ticket.setRestored(true);
        ticket.setNoshowAt(null);
        ticket.setCancelScheduledAt(null);
        ticket.setCounter(null);
        ticket.setCalledAt(null);
        ticket.setAcknowledged(false);
        ticket = ticketRepository.saveAndFlush(ticket);

        ticketEventHelper.recordAudit(ticket, staff, TicketStatus.NO_SHOW.name(), TicketStatus.WAITING,
                "Phuc hoi ve vang mat trong 15 phut");
        ticketEventHelper.publishTicketEvent("TICKET_RESTORED", ticket);
        ticketEventHelper.publishQueueProgress(ticket.getQueue(), ticket.getSession().getId());

        return TicketStaffDto.from(ticket);
    }

    @Transactional
    public TicketStaffDto transfer(UserPrincipal actor, UUID ticketId, TransferTicketRequest req) {
        Ticket ticket = requireTicketWithVersion(actor, ticketId, req.version());
        if (ticket.getStatus() != TicketStatus.CALLED && ticket.getStatus() != TicketStatus.SERVING) {
            throw new BusinessException(ErrorCode.ERR_INVALID_STATE_TRANSITION,
                    "Chi co the chuyen quay/hang cho khi ve dang CALLED hoac SERVING.");
        }

        User staff = resolveStaff(actor);
        String fromStatus = ticket.getStatus().name();
        String note = (req.reason() != null && !req.reason().isBlank()) ? req.reason().trim() : "Dieu chuyen luot";

        if (req.targetQueueId() != null && !req.targetQueueId().equals(ticket.getQueue().getId())) {
            Queue targetQueue = queueRepository.findWithBranchById(req.targetQueueId())
                    .orElseThrow(() -> new BusinessException(ErrorCode.ERR_RESOURCE_NOT_FOUND,
                            "Khong tim thay hang cho dich."));
            if (!targetQueue.getBranch().getId().equals(ticket.getQueue().getBranch().getId())) {
                throw new BusinessException(ErrorCode.ERR_FORBIDDEN,
                        "Chi duoc chuyen sang hang cho trong cung chi nhanh.");
            }
            if (targetQueue.getStatus() != QueueStatus.OPEN) {
                throw new BusinessException(ErrorCode.ERR_QUEUE_PAUSED_CLOSED);
            }
            if (ticket.getDeviceToken() != null) {
                ticketRepository.findFirstByQueueIdAndDeviceTokenAndStatusIn(
                                targetQueue.getId(), ticket.getDeviceToken(), TicketPublicService.ACTIVE_STATUSES)
                        .ifPresent(conflict -> {
                            throw new BusinessException(ErrorCode.ERR_ACTIVE_TICKET_EXISTS,
                                    ErrorCode.ERR_ACTIVE_TICKET_EXISTS.getDefaultMessage(),
                                    Map.of("activeTicketId", conflict.getId()));
                        });
            }

            Queue oldQueue = ticket.getQueue();
            QueueSession oldSession = ticket.getSession();
            QueueSession targetSession = ticketEventHelper.getOrCreateActiveSession(targetQueue);

            ticket.setQueue(targetQueue);
            ticket.setSession(targetSession);
            ticket.setStatus(TicketStatus.WAITING);
            ticket.setRestored(true);
            ticket.setCounter(null);
            ticket.setStaff(null);
            ticket.setCalledAt(null);
            ticket.setServingAt(null);
            ticket.setAcknowledged(false);
            ticket = ticketRepository.saveAndFlush(ticket);

            ticketEventHelper.recordAudit(ticket, staff, fromStatus, TicketStatus.WAITING,
                    "Chuyen sang hang cho " + targetQueue.getName() + ": " + note);
            ticketEventHelper.publishTicketEvent("TICKET_TRANSFERRED", ticket);
            ticketEventHelper.publishQueueProgress(oldQueue, oldSession.getId());
            ticketEventHelper.publishQueueProgress(targetQueue, targetSession.getId());
            ticketEventHelper.publishTvAnnouncement("TV_STATE_SYNC", ticket);
            return TicketStaffDto.from(ticket);
        }

        if (req.targetCounterId() != null) {
            Counter targetCounter = requireValidActiveCounterForQueue(actor, req.targetCounterId(), ticket.getQueue());
            ticket.setCounter(targetCounter);
            ticket = ticketRepository.saveAndFlush(ticket);

            ticketEventHelper.recordAudit(ticket, staff, fromStatus, ticket.getStatus(),
                    "Chuyen sang " + targetCounter.getName() + ": " + note);
            ticketEventHelper.publishTicketEvent("TICKET_TRANSFERRED", ticket);
            ticketEventHelper.publishTvAnnouncement("TV_STATE_SYNC", ticket);
            ticketEventHelper.publishQueueProgress(ticket.getQueue(), ticket.getSession().getId());
            return TicketStaffDto.from(ticket);
        }

        throw new BusinessException(ErrorCode.ERR_INVALID_INPUT,
                "Vui long chon quay dich hoac hang cho dich de dieu chuyen.");
    }

    @Transactional
    public TicketStaffDto createWalkin(UserPrincipal actor, UUID queueId, CreateWalkinRequest req) {
        // M9 (FR-037, FR-038): nam ngoai pham vi M1-M7 theo yeu cau hien tai
        throw new UnsupportedOperationException("TODO: Implement TicketStaffService.createWalkin (FR-037)");
    }

    private Ticket requireTicketForAction(
            UserPrincipal actor, UUID ticketId, Long expectedVersion, TicketStatus requiredStatus) {
        Ticket ticket = requireTicketWithVersion(actor, ticketId, expectedVersion);
        if (ticket.getStatus() != requiredStatus) {
            throw new BusinessException(ErrorCode.ERR_INVALID_STATE_TRANSITION,
                    "Thao tac khong hop le voi trang thai ve hien tai: " + ticket.getStatus());
        }
        return ticket;
    }

    private Ticket requireTicketWithVersion(UserPrincipal actor, UUID ticketId, Long expectedVersion) {
        if (expectedVersion == null) {
            throw new BusinessException(ErrorCode.ERR_INVALID_INPUT, "Thieu phien ban (version) cua ve.");
        }
        Ticket ticket = ticketRepository.findDetailById(ticketId)
                .orElseThrow(() -> new BusinessException(ErrorCode.ERR_RESOURCE_NOT_FOUND, "Khong tim thay ve."));
        branchAccessGuard.verifyOrganizationAndBranch(actor, ticket.getQueue().getBranch());
        if (!Objects.equals(ticket.getVersion(), expectedVersion)) {
            throw new BusinessException(ErrorCode.ERR_CONCURRENT_CONFLICT);
        }
        return ticket;
    }

    private Counter requireValidActiveCounterForQueue(UserPrincipal actor, UUID counterId, Queue queue) {
        if (counterId == null) {
            throw new BusinessException(ErrorCode.ERR_COUNTER_REQUIRED);
        }
        Counter counter = counterRepository.findWithBranchAndQueuesById(counterId)
                .orElseThrow(() -> new BusinessException(ErrorCode.ERR_COUNTER_REQUIRED));
        branchAccessGuard.verifyOrganizationAndBranch(actor, counter.getBranch());

        if (!counter.getBranch().getId().equals(queue.getBranch().getId()) || !counter.isActive()) {
            throw new BusinessException(ErrorCode.ERR_COUNTER_REQUIRED);
        }
        boolean servesQueue = counter.getQueues().stream().anyMatch(q -> q.getId().equals(queue.getId()));
        if (!servesQueue) {
            throw new BusinessException(ErrorCode.ERR_COUNTER_REQUIRED,
                    "Quay nay chua duoc cau hinh phuc vu hang cho " + queue.getName() + ".");
        }
        return counter;
    }

    private User resolveStaff(UserPrincipal actor) {
        return actor != null && actor.userId() != null
                ? userRepository.findById(actor.userId()).orElse(null)
                : null;
    }
}
