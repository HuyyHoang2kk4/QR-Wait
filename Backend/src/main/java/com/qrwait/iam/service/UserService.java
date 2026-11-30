package com.qrwait.iam.service;

import com.qrwait.common.config.CacheConfig;
import com.qrwait.common.exception.BusinessException;
import com.qrwait.common.exception.ErrorCode;
import com.qrwait.display.service.WebSocketBroadcaster.WsBroadcastEvent;
import com.qrwait.iam.dto.AuthDtos.*;
import com.qrwait.iam.entity.User;
import com.qrwait.iam.entity.UserRole;
import com.qrwait.iam.repository.RefreshTokenRepository;
import com.qrwait.iam.repository.UserRepository;
import com.qrwait.iam.security.UserPrincipal;
import com.qrwait.organization.entity.Branch;
import com.qrwait.organization.entity.Organization;
import com.qrwait.organization.repository.BranchRepository;
import com.qrwait.organization.repository.OrganizationRepository;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;

/**
 * Module M1: Quan ly tai khoan Nhan vien / Quan ly truc tiep khong qua email kich hoat (FR-003, FR-004).
 */
@Service
public class UserService {

    private final UserRepository userRepository;
    private final OrganizationRepository organizationRepository;
    private final BranchRepository branchRepository;
    private final RefreshTokenRepository refreshTokenRepository;
    private final PasswordEncoder passwordEncoder;
    private final CacheManager cacheManager;
    private final ApplicationEventPublisher eventPublisher;

    public UserService(
            UserRepository userRepository,
            OrganizationRepository organizationRepository,
            BranchRepository branchRepository,
            RefreshTokenRepository refreshTokenRepository,
            PasswordEncoder passwordEncoder,
            CacheManager cacheManager,
            ApplicationEventPublisher eventPublisher) {
        this.userRepository = userRepository;
        this.organizationRepository = organizationRepository;
        this.branchRepository = branchRepository;
        this.refreshTokenRepository = refreshTokenRepository;
        this.passwordEncoder = passwordEncoder;
        this.cacheManager = cacheManager;
        this.eventPublisher = eventPublisher;
    }

    @Transactional(readOnly = true)
    public List<UserSummaryDto> listUsers(UserPrincipal actor, UUID branchId) {
        if (actor.role() == UserRole.MANAGER && branchId != null
                && (actor.branchIds() == null || !actor.branchIds().contains(branchId))) {
            throw new BusinessException(ErrorCode.ERR_FORBIDDEN,
                    "Ban khong co quyen xem nhan su thuoc chi nhanh khac.");
        }

        List<User> users = userRepository.findAllWithBranchesByOrganizationId(actor.organizationId());
        return users.stream()
                .filter(u -> matchesScope(actor, u, branchId))
                .map(UserSummaryDto::from)
                .toList();
    }

    @Transactional
    public UserSummaryDto createStaffAccount(UserPrincipal actor, CreateUserRequest req) {
        if (req.role() != UserRole.MANAGER && req.role() != UserRole.STAFF) {
            throw new BusinessException(ErrorCode.ERR_FORBIDDEN,
                    "Chi duoc phep tao tai khoan vai tro MANAGER hoac STAFF.");
        }

        List<UUID> requestedBranchIds = req.branchIds() == null ? List.of() : req.branchIds();
        if (requestedBranchIds.isEmpty()) {
            throw new BusinessException(ErrorCode.ERR_INVALID_INPUT,
                    "Vui long chon it nhat 1 chi nhanh phan cong cho nhan vien.");
        }

        if (actor.role() == UserRole.MANAGER) {
            if (actor.branchIds() == null || !new HashSet<>(actor.branchIds()).containsAll(requestedBranchIds)) {
                throw new BusinessException(ErrorCode.ERR_FORBIDDEN,
                        "Ban khong the phan cong nhan vien sang chi nhanh ngoai pham vi quan ly.");
            }
        }

        String email = req.email().trim().toLowerCase();
        if (userRepository.existsByEmailIgnoreCase(email)) {
            throw new BusinessException(ErrorCode.ERR_DUPLICATE_RESOURCE,
                    "Email nay da duoc su dung trong he thong.");
        }
        AuthService.validatePasswordStrength(req.password());

        Organization org = organizationRepository.findById(actor.organizationId())
                .orElseThrow(() -> new BusinessException(ErrorCode.ERR_RESOURCE_NOT_FOUND));

        List<Branch> assignedBranches = branchRepository.findByOrganizationIdAndIdInOrderByCreatedAtAsc(
                org.getId(), requestedBranchIds);
        if (assignedBranches.size() != new HashSet<>(requestedBranchIds).size()) {
            throw new BusinessException(ErrorCode.ERR_FORBIDDEN,
                    "Danh sach chi nhanh phan cong khong hop le hoac khong thuoc to chuc.");
        }

        User user = new User();
        user.setOrganization(org);
        user.setDisplayName(req.displayName().trim());
        user.setEmail(email);
        user.setPasswordHash(passwordEncoder.encode(req.password()));
        user.setRole(req.role());
        user.setActive(true);
        user.setBranches(new HashSet<>(assignedBranches));

        return UserSummaryDto.from(userRepository.save(user));
    }

    @Transactional
    public UserSummaryDto updateUserStatus(UserPrincipal actor, UUID targetUserId, UpdateUserStatusRequest req) {
        User target = userRepository.findWithBranchesById(targetUserId)
                .orElseThrow(() -> new BusinessException(ErrorCode.ERR_RESOURCE_NOT_FOUND,
                        "Khong tim thay tai khoan nhan vien."));

        if (target.getOrganization() == null || !target.getOrganization().getId().equals(actor.organizationId())) {
            throw new BusinessException(ErrorCode.ERR_FORBIDDEN);
        }
        if (target.getId().equals(actor.userId()) || target.getRole() == UserRole.OWNER || target.getRole() == UserRole.SUPER_ADMIN) {
            throw new BusinessException(ErrorCode.ERR_FORBIDDEN,
                    "Khong the thay doi trang thai tai khoan Owner hoac chinh ban.");
        }
        if (actor.role() == UserRole.MANAGER && !sharesBranchWithActor(actor, target)) {
            throw new BusinessException(ErrorCode.ERR_FORBIDDEN,
                    "Nhan vien nay khong thuoc chi nhanh ban quan ly.");
        }

        boolean nextActive = Boolean.TRUE.equals(req.isActive());
        target.setActive(nextActive);
        userRepository.save(target);

        Cache blacklist = cacheManager.getCache(CacheConfig.CACHE_JWT_BLACKLIST);
        if (!nextActive) {
            refreshTokenRepository.deleteByUserId(targetUserId);
            if (blacklist != null) {
                blacklist.put(targetUserId.toString(), System.currentTimeMillis());
            }
            for (Branch branch : target.getBranches()) {
                eventPublisher.publishEvent(new WsBroadcastEvent(
                        "/topic/staff/" + branch.getId(),
                        Map.of("type", "STAFF_USER_REVOKED", "revokedUserId", targetUserId.toString())
                ));
            }
        } else if (blacklist != null) {
            blacklist.evict(targetUserId.toString());
        }

        return UserSummaryDto.from(target);
    }

    private static boolean matchesScope(UserPrincipal actor, User user, UUID filterBranchId) {
        if (filterBranchId != null) {
            boolean inFilteredBranch = user.getBranches().stream()
                    .anyMatch(b -> b.getId().equals(filterBranchId));
            if (!inFilteredBranch) {
                return false;
            }
        }
        if (actor.role() == UserRole.OWNER || actor.role() == UserRole.SUPER_ADMIN) {
            return true;
        }
        return sharesBranchWithActor(actor, user);
    }

    private static boolean sharesBranchWithActor(UserPrincipal actor, User target) {
        if (actor.branchIds() == null || actor.branchIds().isEmpty()) {
            return false;
        }
        Set<UUID> actorBranches = new HashSet<>(actor.branchIds());
        return target.getBranches().stream().anyMatch(b -> actorBranches.contains(b.getId()));
    }
}
