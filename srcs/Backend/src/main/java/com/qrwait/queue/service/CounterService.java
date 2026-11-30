package com.qrwait.queue.service;

import com.qrwait.common.exception.BusinessException;
import com.qrwait.common.exception.ErrorCode;
import com.qrwait.iam.security.UserPrincipal;
import com.qrwait.organization.entity.Branch;
import com.qrwait.organization.service.BranchAccessGuard;
import com.qrwait.queue.dto.QueueDtos.*;
import com.qrwait.queue.entity.Counter;
import com.qrwait.queue.entity.Queue;
import com.qrwait.queue.repository.CounterRepository;
import com.qrwait.queue.repository.QueueRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Module M3: Quan ly Quay phuc vu vat ly va lien ket Hang cho (FR-011).
 */
@Service
public class CounterService {

    private final CounterRepository counterRepository;
    private final QueueRepository queueRepository;
    private final BranchAccessGuard branchAccessGuard;

    public CounterService(
            CounterRepository counterRepository,
            QueueRepository queueRepository,
            BranchAccessGuard branchAccessGuard) {
        this.counterRepository = counterRepository;
        this.queueRepository = queueRepository;
        this.branchAccessGuard = branchAccessGuard;
    }

    @Transactional(readOnly = true)
    public List<CounterDto> listCounters(UserPrincipal actor, UUID branchId) {
        branchAccessGuard.requireBranchAccess(actor, branchId);
        return counterRepository.findWithQueuesByBranchId(branchId).stream()
                .map(CounterDto::from)
                .toList();
    }

    @Transactional
    public CounterDto createCounter(UserPrincipal actor, UUID branchId, UpsertCounterRequest req) {
        Branch branch = branchAccessGuard.requireBranchAccess(actor, branchId);
        Counter counter = new Counter();
        counter.setBranch(branch);
        counter.setName(req.name().trim());
        counter.setActive(req.isActive() == null || req.isActive());
        counter.setQueues(resolveBranchQueues(branchId, req.queueIds()));
        return CounterDto.from(counterRepository.save(counter));
    }

    @Transactional
    public CounterDto updateCounter(UserPrincipal actor, UUID counterId, UpsertCounterRequest req) {
        Counter counter = counterRepository.findWithBranchAndQueuesById(counterId)
                .orElseThrow(() -> new BusinessException(ErrorCode.ERR_RESOURCE_NOT_FOUND,
                        "Khong tim thay quay phuc vu."));
        branchAccessGuard.verifyOrganizationAndBranch(actor, counter.getBranch());

        counter.setName(req.name().trim());
        if (req.isActive() != null) {
            counter.setActive(req.isActive());
        }
        if (req.queueIds() != null) {
            counter.setQueues(resolveBranchQueues(counter.getBranch().getId(), req.queueIds()));
        }
        return CounterDto.from(counterRepository.save(counter));
    }

    private Set<Queue> resolveBranchQueues(UUID branchId, List<UUID> queueIds) {
        if (queueIds == null || queueIds.isEmpty()) {
            return new HashSet<>();
        }
        List<Queue> queues = queueRepository.findAllById(queueIds);
        if (queues.size() != new HashSet<>(queueIds).size()) {
            throw new BusinessException(ErrorCode.ERR_RESOURCE_NOT_FOUND,
                    "Co hang cho khong ton tai trong danh sach gan quay.");
        }
        boolean sameBranch = queues.stream().allMatch(q -> q.getBranch().getId().equals(branchId));
        if (!sameBranch) {
            throw new BusinessException(ErrorCode.ERR_INVALID_INPUT,
                    "Chi duoc gan hang cho thuoc cung chi nhanh voi quay phuc vu.");
        }
        return new HashSet<>(queues);
    }
}
