package com.qrwait.ticket.service;

import com.qrwait.common.exception.BusinessException;
import com.qrwait.common.exception.ErrorCode;
import com.qrwait.common.util.HaversineUtil;
import com.qrwait.common.util.XssSanitizer;
import com.qrwait.display.service.WebSocketBroadcaster.WsBroadcastEvent;
import com.qrwait.organization.entity.Branch;
import com.qrwait.queue.entity.Queue;
import com.qrwait.queue.entity.QueueSession;
import com.qrwait.queue.entity.QueueSessionStatus;
import com.qrwait.queue.entity.QueueStatus;
import com.qrwait.queue.repository.QueueRepository;
import com.qrwait.queue.repository.QueueSessionRepository;
import com.qrwait.ticket.dto.TicketDtos.*;
import com.qrwait.ticket.entity.Ticket;
import com.qrwait.ticket.entity.TicketStatus;
import com.qrwait.ticket.repository.TicketRepository;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Module M5: Trai nghiem khach hang quet QR lay so FIFO, Live Tracking, Xac nhan dang den & Tu huy (FR-014..023).
 */
@Service
public class TicketPublicService {

    public static final List<TicketStatus> ACTIVE_STATUSES = List.of(
            TicketStatus.WAITING, TicketStatus.CALLED, TicketStatus.SERVING, TicketStatus.NO_SHOW
    );

    private final QueueRepository queueRepository;
    private final QueueSessionRepository queueSessionRepository;
    private final TicketRepository ticketRepository;
    private final TicketEventHelper ticketEventHelper;
    private final ApplicationEventPublisher eventPublisher;

    public TicketPublicService(
            QueueRepository queueRepository,
            QueueSessionRepository queueSessionRepository,
            TicketRepository ticketRepository,
            TicketEventHelper ticketEventHelper,
            ApplicationEventPublisher eventPublisher) {
        this.queueRepository = queueRepository;
        this.queueSessionRepository = queueSessionRepository;
        this.ticketRepository = ticketRepository;
        this.ticketEventHelper = ticketEventHelper;
        this.eventPublisher = eventPublisher;
    }

    @Transactional(readOnly = true)
    public CheckinContextDto getCheckinContext(String qrToken, String deviceToken) {
        Queue queue = queueRepository.findWithBranchByQrToken(qrToken)
                .orElseThrow(() -> new BusinessException(ErrorCode.ERR_QR_CODE_REVOKED));

        UUID activeTicketId = null;
        if (deviceToken != null && !deviceToken.isBlank()) {
            activeTicketId = ticketRepository
                    .findFirstByQueueIdAndDeviceTokenAndStatusIn(queue.getId(), deviceToken.trim(), ACTIVE_STATUSES)
                    .map(Ticket::getId)
                    .orElse(null);
        }

        long waitingCount = queueSessionRepository
                .findFirstByQueueIdAndStatusOrderBySessionNumberDesc(queue.getId(), QueueSessionStatus.ACTIVE)
                .map(s -> ticketRepository.countByQueueIdAndSessionIdAndStatus(
                        queue.getId(), s.getId(), TicketStatus.WAITING))
                .orElse(0L);
        long activeCounters = ticketEventHelper.countActiveCounters(queue.getId());
        Integer estimatedWait = ticketEventHelper.estimateWaitMinutes(queue, waitingCount, activeCounters);

        Branch branch = queue.getBranch();
        return new CheckinContextDto(
                queue.getId(),
                queue.getName(),
                queue.getPrefix(),
                queue.getStatus(),
                branch.getId(),
                branch.getName(),
                branch.getAddress(),
                branch.getOrganization().getName(),
                branch.getOrganization().getLogoUrl(),
                branch.isGeoEnabled(),
                branch.getGpsRadiusMeters(),
                queue.getMinPartySize(),
                queue.getMaxPartySize(),
                waitingCount,
                activeCounters,
                estimatedWait,
                activeTicketId
        );
    }

    @Transactional
    public TicketDetailDto createPublicTicket(CreatePublicTicketRequest req) {
        String cleanName = XssSanitizer.sanitize(req.displayName());
        if (cleanName == null || cleanName.length() < 2 || cleanName.length() > 30) {
            throw new BusinessException(ErrorCode.ERR_NAME_REQUIRED,
                    "Vui long nhap ten khach hang tu 2 den 30 ky tu de lay so.");
        }
        String cleanNotes = XssSanitizer.sanitize(req.notes());
        String deviceToken = req.deviceToken().trim();

        Queue queue = queueRepository.findWithBranchByQrToken(req.qrToken().trim())
                .orElseThrow(() -> new BusinessException(ErrorCode.ERR_QR_CODE_REVOKED));
        if (queue.getStatus() != QueueStatus.OPEN) {
            throw new BusinessException(ErrorCode.ERR_QUEUE_PAUSED_CLOSED);
        }

        int partySize = req.partySize();
        if (partySize < queue.getMinPartySize() || partySize > queue.getMaxPartySize()) {
            throw new BusinessException(ErrorCode.ERR_PARTY_SIZE_INVALID,
                    "So luong nguoi phai nam trong khoang " + queue.getMinPartySize()
                            + " den " + queue.getMaxPartySize() + ".");
        }

        Branch branch = queue.getBranch();
        if (branch.isGeoEnabled()) {
            if (req.latitude() == null || req.longitude() == null) {
                throw new BusinessException(ErrorCode.ERR_GPS_PERMISSION_DENIED);
            }
            long distanceMeters = Math.round(HaversineUtil.distanceMeters(
                    branch.getLatitude(), branch.getLongitude(), req.latitude(), req.longitude()));
            if (distanceMeters > branch.getGpsRadiusMeters()) {
                throw new BusinessException(
                        ErrorCode.ERR_OUT_OF_GPS_RADIUS,
                        "Ban dang o cach cua hang " + distanceMeters + "m, ngoai pham vi lay so ("
                                + branch.getGpsRadiusMeters() + "m). Vui long den gan hon.",
                        Map.of("distanceMeters", distanceMeters, "allowedRadiusMeters", branch.getGpsRadiusMeters())
                );
            }
        }

        ticketRepository.findFirstByQueueIdAndDeviceTokenAndStatusIn(queue.getId(), deviceToken, ACTIVE_STATUSES)
                .ifPresent(existing -> {
                    throw new BusinessException(
                            ErrorCode.ERR_ACTIVE_TICKET_EXISTS,
                            ErrorCode.ERR_ACTIVE_TICKET_EXISTS.getDefaultMessage(),
                            Map.of("activeTicketId", existing.getId())
                    );
                });

        Queue lockedQueue = queueRepository.findByIdForUpdate(queue.getId())
                .orElseThrow(() -> new BusinessException(ErrorCode.ERR_RESOURCE_NOT_FOUND));
        if (lockedQueue.getStatus() != QueueStatus.OPEN) {
            throw new BusinessException(ErrorCode.ERR_QUEUE_PAUSED_CLOSED);
        }

        int nextSeq = lockedQueue.getCurrentSequence() + 1;
        lockedQueue.setCurrentSequence(nextSeq);
        queueRepository.save(lockedQueue);

        QueueSession session = ticketEventHelper.getOrCreateActiveSession(lockedQueue);

        Ticket ticket = new Ticket();
        ticket.setQueue(lockedQueue);
        ticket.setSession(session);
        ticket.setSequenceNumber(nextSeq);
        ticket.setTicketNumber(String.format("%s-%03d", lockedQueue.getPrefix(), nextSeq));
        ticket.setDisplayName(cleanName);
        ticket.setNotes(cleanNotes != null && cleanNotes.length() > 255 ? cleanNotes.substring(0, 255) : cleanNotes);
        ticket.setPartySize(partySize);
        ticket.setWalkin(false);
        ticket.setStatus(TicketStatus.WAITING);
        ticket.setDeviceToken(deviceToken);

        try {
            ticket = ticketRepository.saveAndFlush(ticket);
        } catch (DataIntegrityViolationException ex) {
            UUID activeId = ticketRepository
                    .findFirstByQueueIdAndDeviceTokenAndStatusIn(lockedQueue.getId(), deviceToken, ACTIVE_STATUSES)
                    .map(Ticket::getId)
                    .orElse(null);
            throw new BusinessException(
                    ErrorCode.ERR_ACTIVE_TICKET_EXISTS,
                    ErrorCode.ERR_ACTIVE_TICKET_EXISTS.getDefaultMessage(),
                    activeId != null ? Map.of("activeTicketId", activeId) : Map.of()
            );
        }

        ticketEventHelper.recordAudit(ticket, null, "NONE", TicketStatus.WAITING, "Khach quet QR check-in");
        ticketEventHelper.publishQueueProgress(lockedQueue, session.getId());

        return toDetailDto(ticket);
    }

    @Transactional(readOnly = true)
    public TicketDetailDto getTicketDetail(UUID ticketId, String deviceToken) {
        Ticket ticket = ticketRepository.findDetailById(ticketId)
                .orElseThrow(() -> new BusinessException(ErrorCode.ERR_RESOURCE_NOT_FOUND, "Khong tim thay ve."));
        return toDetailDto(ticket);
    }

    @Transactional
    public TicketDetailDto acknowledgeArrival(UUID ticketId, String deviceToken) {
        Ticket ticket = requireTicketWithDevice(ticketId, deviceToken);
        if (ticket.getStatus() != TicketStatus.CALLED) {
            throw new BusinessException(ErrorCode.ERR_INVALID_STATE_TRANSITION,
                    "Chi co the xac nhan dang den khi ve dang duoc goi.");
        }
        if (!ticket.isAcknowledged()) {
            ticket.setAcknowledged(true);
            ticket = ticketRepository.saveAndFlush(ticket);
            eventPublisher.publishEvent(new WsBroadcastEvent(
                    "/topic/staff/" + ticket.getQueue().getBranch().getId(),
                    Map.of(
                            "type", "STAFF_CUSTOMER_ACK",
                            "queueId", ticket.getQueue().getId().toString(),
                            "ticketId", ticket.getId().toString(),
                            "isAcknowledged", true
                    )
            ));
        }
        return toDetailDto(ticket);
    }

    @Transactional
    public TicketDetailDto cancelByCustomer(UUID ticketId, String deviceToken, CancelTicketRequest req) {
        Ticket ticket = requireTicketWithDevice(ticketId, deviceToken);
        if (ticket.getStatus() != TicketStatus.WAITING) {
            throw new BusinessException(ErrorCode.ERR_INVALID_STATE_TRANSITION,
                    "Chi co the tu huy ve khi dang o trang thai cho (WAITING).");
        }

        String reason = req != null && req.reason() != null && !req.reason().isBlank()
                ? XssSanitizer.sanitize(req.reason())
                : "CUSTOMER_CANCELLED";
        if (reason != null && reason.length() > 50) {
            reason = reason.substring(0, 50);
        }

        ticket.setStatus(TicketStatus.CANCELLED);
        ticket.setCancelledAt(Instant.now());
        ticket.setCancellationReason(reason);
        ticket = ticketRepository.saveAndFlush(ticket);

        ticketEventHelper.recordAudit(ticket, null, TicketStatus.WAITING.name(), TicketStatus.CANCELLED, reason);
        ticketEventHelper.publishTicketEvent("TICKET_CANCELLED", ticket);
        ticketEventHelper.publishQueueProgress(ticket.getQueue(), ticket.getSession().getId());

        return toDetailDto(ticket);
    }

    private Ticket requireTicketWithDevice(UUID ticketId, String deviceToken) {
        Ticket ticket = ticketRepository.findDetailById(ticketId)
                .orElseThrow(() -> new BusinessException(ErrorCode.ERR_RESOURCE_NOT_FOUND, "Khong tim thay ve."));
        if (deviceToken == null || deviceToken.isBlank()
                || ticket.getDeviceToken() == null
                || !ticket.getDeviceToken().equals(deviceToken.trim())) {
            throw new BusinessException(ErrorCode.ERR_FORBIDDEN,
                    "Thiet bi khong khop voi ve yeu cau.");
        }
        return ticket;
    }

    private TicketDetailDto toDetailDto(Ticket ticket) {
        long aheadCount = ticketEventHelper.countAheadTickets(ticket);
        long activeCounters = ticketEventHelper.countActiveCounters(ticket.getQueue().getId());
        Integer estimatedWait = ticket.getStatus() == TicketStatus.WAITING
                ? ticketEventHelper.estimateWaitMinutes(ticket.getQueue(), aheadCount, activeCounters)
                : 0;
        if (ticket.getStatus() == TicketStatus.WAITING && activeCounters <= 0) {
            estimatedWait = null;
        }
        return new TicketDetailDto(
                ticket.getId(),
                ticket.getQueue().getId(),
                ticket.getQueue().getName(),
                ticket.getQueue().getBranch().getId(),
                ticket.getQueue().getBranch().getName(),
                ticket.getTicketNumber(),
                ticket.getSequenceNumber(),
                ticket.getDisplayName(),
                ticket.getNotes(),
                ticket.getPartySize(),
                ticket.getStatus(),
                ticket.getCounter() != null ? ticket.getCounter().getName() : null,
                ticket.getRecallCount(),
                ticket.isAcknowledged(),
                ticket.isRestored(),
                aheadCount,
                activeCounters,
                estimatedWait,
                ticket.getCreatedAt(),
                ticket.getCalledAt(),
                ticket.getServingAt(),
                ticket.getCompletedAt(),
                ticket.getNoshowAt(),
                ticket.getCancelScheduledAt(),
                ticket.getCancelledAt(),
                ticket.getCancellationReason(),
                Instant.now(),
                ticket.getVersion()
        );
    }
}
