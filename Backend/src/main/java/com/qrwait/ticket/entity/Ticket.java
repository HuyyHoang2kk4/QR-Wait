package com.qrwait.ticket.entity;

import com.qrwait.iam.entity.User;
import com.qrwait.queue.entity.Counter;
import com.qrwait.queue.entity.Queue;
import com.qrwait.queue.entity.QueueSession;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "tickets")
@Getter
@Setter
@NoArgsConstructor
public class Ticket {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "queue_id", nullable = false)
    private Queue queue;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "session_id", nullable = false)
    private QueueSession session;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "counter_id")
    private Counter counter;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "staff_id")
    private User staff;

    @Column(name = "ticket_number", nullable = false, length = 20)
    private String ticketNumber;

    @Column(name = "sequence_number", nullable = false)
    private int sequenceNumber;

    @Column(name = "display_name", nullable = false, length = 50)
    private String displayName;

    @Column(length = 255)
    private String notes;

    @Column(name = "party_size", nullable = false)
    private int partySize;

    @Column(name = "is_walkin", nullable = false)
    private boolean walkin = false;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private TicketStatus status = TicketStatus.WAITING;

    @Column(name = "device_token", length = 64)
    private String deviceToken;

    @Column(name = "recall_count", nullable = false)
    private int recallCount = 0;

    @Column(name = "last_recalled_at")
    private Instant lastRecalledAt;

    @Column(name = "is_acknowledged", nullable = false)
    private boolean acknowledged = false;

    @Column(name = "is_restored", nullable = false)
    private boolean restored = false;

    @Version
    private Long version;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    @Column(name = "called_at")
    private Instant calledAt;

    @Column(name = "serving_at")
    private Instant servingAt;

    @Column(name = "completed_at")
    private Instant completedAt;

    @Column(name = "noshow_at")
    private Instant noshowAt;

    @Column(name = "cancel_scheduled_at")
    private Instant cancelScheduledAt;

    @Column(name = "cancelled_at")
    private Instant cancelledAt;

    @Column(name = "cancellation_reason", length = 50)
    private String cancellationReason;
}
