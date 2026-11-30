package com.qrwait.queue.repository;

import com.qrwait.queue.entity.Queue;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface QueueRepository extends JpaRepository<Queue, UUID> {

    List<Queue> findByBranchIdOrderByCreatedAtAsc(UUID branchId);

    boolean existsByBranchIdAndPrefixIgnoreCase(UUID branchId, String prefix);

    @Query("SELECT q FROM Queue q JOIN FETCH q.branch b JOIN FETCH b.organization WHERE q.id = :id")
    Optional<Queue> findWithBranchById(@Param("id") UUID id);

    @Query("SELECT q FROM Queue q JOIN FETCH q.branch b JOIN FETCH b.organization WHERE q.qrToken = :qrToken")
    Optional<Queue> findWithBranchByQrToken(@Param("qrToken") String qrToken);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT q FROM Queue q JOIN FETCH q.branch b JOIN FETCH b.organization WHERE q.id = :id")
    Optional<Queue> findByIdForUpdate(@Param("id") UUID id);
}
