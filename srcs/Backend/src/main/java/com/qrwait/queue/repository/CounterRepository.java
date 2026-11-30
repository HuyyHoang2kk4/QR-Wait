package com.qrwait.queue.repository;

import com.qrwait.queue.entity.Counter;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface CounterRepository extends JpaRepository<Counter, UUID> {

    @Query("SELECT DISTINCT c FROM Counter c LEFT JOIN FETCH c.queues WHERE c.branch.id = :branchId ORDER BY c.createdAt ASC")
    List<Counter> findWithQueuesByBranchId(@Param("branchId") UUID branchId);

    @Query("SELECT c FROM Counter c JOIN FETCH c.branch b JOIN FETCH b.organization LEFT JOIN FETCH c.queues WHERE c.id = :id")
    Optional<Counter> findWithBranchAndQueuesById(@Param("id") UUID id);

    @Query("SELECT COUNT(DISTINCT c) FROM Counter c JOIN c.queues q WHERE q.id = :queueId AND c.active = true")
    long countActiveCountersForQueue(@Param("queueId") UUID queueId);
}
