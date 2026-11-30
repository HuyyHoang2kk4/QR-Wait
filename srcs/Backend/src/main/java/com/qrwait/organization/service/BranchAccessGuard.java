package com.qrwait.organization.service;

import com.qrwait.common.exception.BusinessException;
import com.qrwait.common.exception.ErrorCode;
import com.qrwait.iam.entity.UserRole;
import com.qrwait.iam.security.UserPrincipal;
import com.qrwait.organization.entity.Branch;
import com.qrwait.organization.repository.BranchRepository;
import org.springframework.stereotype.Component;

import java.util.UUID;

/**
 * Bo kiem tra quyen truy cap da tang (Multi-tenant Organization & Branch scoping) dung chung giua M2-M7.
 */
@Component
public class BranchAccessGuard {

    private final BranchRepository branchRepository;

    public BranchAccessGuard(BranchRepository branchRepository) {
        this.branchRepository = branchRepository;
    }

    public Branch requireBranchAccess(UserPrincipal actor, UUID branchId) {
        Branch branch = branchRepository.findWithOrganizationById(branchId)
                .orElseThrow(() -> new BusinessException(ErrorCode.ERR_RESOURCE_NOT_FOUND,
                        "Khong tim thay chi nhanh yeu cau."));
        verifyOrganizationAndBranch(actor, branch);
        return branch;
    }

    public void verifyOrganizationAndBranch(UserPrincipal actor, Branch branch) {
        if (actor == null) {
            throw new BusinessException(ErrorCode.ERR_FORBIDDEN);
        }
        if (actor.role() == UserRole.SUPER_ADMIN) {
            return;
        }
        UUID orgId = branch.getOrganization().getId();
        if (actor.organizationId() == null || !actor.organizationId().equals(orgId)) {
            throw new BusinessException(ErrorCode.ERR_FORBIDDEN,
                    "Ban khong co quyen truy cap chi nhanh thuoc to chuc khac.");
        }
        if (actor.role() == UserRole.OWNER) {
            return;
        }
        if (actor.branchIds() == null || !actor.branchIds().contains(branch.getId())) {
            throw new BusinessException(ErrorCode.ERR_FORBIDDEN,
                    "Ban khong duoc phan cong quan ly chi nhanh nay.");
        }
    }
}
