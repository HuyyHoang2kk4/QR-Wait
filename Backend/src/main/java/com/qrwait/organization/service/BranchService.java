package com.qrwait.organization.service;

import com.qrwait.common.exception.BusinessException;
import com.qrwait.common.exception.ErrorCode;
import com.qrwait.display.service.WebSocketBroadcaster.WsBroadcastEvent;
import com.qrwait.iam.entity.UserRole;
import com.qrwait.iam.security.UserPrincipal;
import com.qrwait.organization.dto.OrgDtos.*;
import com.qrwait.organization.entity.Branch;
import com.qrwait.organization.entity.Organization;
import com.qrwait.organization.repository.BranchRepository;
import com.qrwait.organization.repository.OrganizationRepository;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Module M2: Quan ly Chi nhanh, Toa do/Ban kinh GPS (BRL-002) & Bat/Tat TTS TV Display (FR-006, FR-007, FR-036).
 */
@Service
public class BranchService {

    private final BranchRepository branchRepository;
    private final OrganizationRepository organizationRepository;
    private final BranchAccessGuard branchAccessGuard;
    private final ApplicationEventPublisher eventPublisher;

    public BranchService(
            BranchRepository branchRepository,
            OrganizationRepository organizationRepository,
            BranchAccessGuard branchAccessGuard,
            ApplicationEventPublisher eventPublisher) {
        this.branchRepository = branchRepository;
        this.organizationRepository = organizationRepository;
        this.branchAccessGuard = branchAccessGuard;
        this.eventPublisher = eventPublisher;
    }

    @Transactional(readOnly = true)
    public List<BranchDto> listBranches(UserPrincipal actor) {
        List<Branch> branches;
        if (actor.role() == UserRole.OWNER || actor.role() == UserRole.SUPER_ADMIN) {
            branches = branchRepository.findByOrganizationIdOrderByCreatedAtAsc(actor.organizationId());
        } else if (actor.branchIds() == null || actor.branchIds().isEmpty()) {
            branches = List.of();
        } else {
            branches = branchRepository.findByOrganizationIdAndIdInOrderByCreatedAtAsc(
                    actor.organizationId(), actor.branchIds());
        }
        return branches.stream().map(BranchDto::from).toList();
    }

    @Transactional
    public BranchDto createBranch(UUID orgId, UpsertBranchRequest req) {
        Organization org = organizationRepository.findById(orgId)
                .orElseThrow(() -> new BusinessException(ErrorCode.ERR_RESOURCE_NOT_FOUND,
                        "Khong tim thay to chuc."));
        Branch branch = new Branch();
        branch.setOrganization(org);
        branch.setName(req.name().trim());
        branch.setAddress(req.address().trim());
        branch.setLatitude(req.latitude());
        branch.setLongitude(req.longitude());
        branch.setGeoEnabled(false);
        branch.setGpsRadiusMeters(100);
        branch.setTtsEnabled(true);
        branch.setActive(true);
        return BranchDto.from(branchRepository.save(branch));
    }

    @Transactional
    public BranchDto updateBranch(UserPrincipal actor, UUID branchId, UpsertBranchRequest req) {
        Branch branch = branchAccessGuard.requireBranchAccess(actor, branchId);
        branch.setName(req.name().trim());
        branch.setAddress(req.address().trim());
        branch.setLatitude(req.latitude());
        branch.setLongitude(req.longitude());
        return BranchDto.from(branchRepository.save(branch));
    }

    @Transactional
    public BranchDto updateGeoConfig(UserPrincipal actor, UUID branchId, UpdateGeoConfigRequest req) {
        if (req.gpsRadiusMeters() < 30 || req.gpsRadiusMeters() > 500) {
            throw new BusinessException(ErrorCode.ERR_INVALID_INPUT,
                    "Ban kinh GPS phai nam trong khoang 30m den 500m.");
        }
        Branch branch = branchAccessGuard.requireBranchAccess(actor, branchId);
        branch.setGeoEnabled(Boolean.TRUE.equals(req.isGeoEnabled()));
        branch.setGpsRadiusMeters(req.gpsRadiusMeters());
        return BranchDto.from(branchRepository.save(branch));
    }

    @Transactional
    public boolean updateTtsConfig(UserPrincipal actor, UUID branchId, UpdateTtsConfigRequest req) {
        Branch branch = branchAccessGuard.requireBranchAccess(actor, branchId);
        boolean enabled = Boolean.TRUE.equals(req.ttsEnabled());
        branch.setTtsEnabled(enabled);
        branchRepository.save(branch);

        eventPublisher.publishEvent(new WsBroadcastEvent(
                "/topic/branch/" + branchId + "/tv",
                Map.of("type", "TV_TTS_TOGGLED", "ttsEnabled", enabled)
        ));
        return enabled;
    }
}
