package com.qrwait.queue.entity;

import com.qrwait.organization.entity.Branch;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "queues")
@Getter
@Setter
@NoArgsConstructor
public class Queue {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "branch_id", nullable = false)
    private Branch branch;

    @Column(nullable = false, length = 100)
    private String name;

    @Column(nullable = false, length = 5)
    private String prefix;

    @Column(name = "avg_service_minutes", nullable = false)
    private int avgServiceMinutes = 10;

    @Column(name = "min_party_size", nullable = false)
    private int minPartySize = 1;

    @Column(name = "max_party_size", nullable = false)
    private int maxPartySize = 20;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private QueueStatus status = QueueStatus.OPEN;

    @Column(name = "qr_token", nullable = false, unique = true, length = 64)
    private String qrToken;

    @Column(name = "rotate_qr_on_session", nullable = false)
    private boolean rotateQrOnSession = false;

    @Column(name = "current_sequence", nullable = false)
    private int currentSequence = 0;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();
}
