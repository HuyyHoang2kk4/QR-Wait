package com.qrwait.ticket.repository;

import com.qrwait.ticket.entity.Ticket;
import com.qrwait.ticket.entity.TicketStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface TicketRepository extends JpaRepository<Ticket, UUID> {

    Optional<Ticket> findFirstByQueueIdAndDeviceTokenAndStatusIn(
            UUID queueId, String deviceToken, Collection<TicketStatus> statuses);

    @Query("""
            SELECT t FROM Ticket t
            JOIN FETCH t.queue q
            JOIN FETCH q.branch b
            JOIN FETCH b.organization
            JOIN FETCH t.session
            LEFT JOIN FETCH t.counter
            LEFT JOIN FETCH t.staff
            WHERE t.id = :id
            """)
    Optional<Ticket> findDetailById(@Param("id") UUID id);

    long countByQueueIdAndSessionIdAndStatus(UUID queueId, UUID sessionId, TicketStatus status);

    long countByQueueIdAndSessionIdAndStatusAndRestoredTrue(UUID queueId, UUID sessionId, TicketStatus status);

    @Query("""
            SELECT COUNT(t) FROM Ticket t
            WHERE t.queue.id = :queueId
              AND t.session.id = :sessionId
              AND t.status = com.qrwait.ticket.entity.TicketStatus.WAITING
              AND t.restored = :restored
              AND (t.sequenceNumber < :seq OR (t.sequenceNumber = :seq AND t.createdAt < :createdAt))
            """)
    long countAheadWithSameRestoredFlag(
            @Param("queueId") UUID queueId,
            @Param("sessionId") UUID sessionId,
            @Param("restored") boolean restored,
            @Param("seq") int seq,
            @Param("createdAt") Instant createdAt);

    List<Ticket> findBySessionIdAndStatusIn(UUID sessionId, Collection<TicketStatus> statuses);

    @Query("""
            SELECT t FROM Ticket t
            LEFT JOIN FETCH t.counter
            WHERE t.queue.id = :queueId
              AND t.session.id = :sessionId
              AND t.status = :status
            ORDER BY t.restored DESC, t.sequenceNumber ASC, t.createdAt ASC
            """)
    List<Ticket> findQueueListByStatus(
            @Param("queueId") UUID queueId,
            @Param("sessionId") UUID sessionId,
            @Param("status") TicketStatus status);

    @Query("""
            SELECT t FROM Ticket t
            LEFT JOIN FETCH t.counter
            WHERE t.counter.id = :counterId
              AND t.status IN :statuses
            ORDER BY t.calledAt DESC
            """)
    List<Ticket> findActiveOnCounter(
            @Param("counterId") UUID counterId,
            @Param("statuses") Collection<TicketStatus> statuses);

    @Query(value = """
            SELECT * FROM tickets
            WHERE queue_id = :queueId
              AND session_id = :sessionId
              AND status = 'WAITING'
            ORDER BY is_restored DESC, sequence_number ASC, created_at ASC
            LIMIT 1
            FOR UPDATE SKIP LOCKED
            """, nativeQuery = true)
    Optional<Ticket> findNextWaitingForUpdateSkipLocked(
            @Param("queueId") UUID queueId,
            @Param("sessionId") UUID sessionId);

    @Query(value = """
            SELECT * FROM tickets
            WHERE status = 'NO_SHOW'
              AND cancel_scheduled_at <= :now
            ORDER BY cancel_scheduled_at ASC
            LIMIT 100
            FOR UPDATE SKIP LOCKED
            """, nativeQuery = true)
    List<Ticket> findExpiredNoShowBatchForUpdate(@Param("now") Instant now);
}
